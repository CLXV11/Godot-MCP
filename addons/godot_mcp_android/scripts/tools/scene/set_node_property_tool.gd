@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "set_node_property"


func get_description() -> String:
	return (
		"Set one property on a node of the edited scene. JSON values are "
		+ "converted into the exact type the property expects (Vector2, Vector3, "
		+ "Color, NodePath, bool, int, float, String, Resource paths and "
		+ "material dictionaries). Rotations are given in degrees unless "
		+ "'rotation_unit' is set to radians. The stored value is read back and "
		+ "reported so a rejected write is never silent."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"node_path": {
				"type": "string",
				"description": "NodePath from the edited scene root. Use '.' for the root.",
			},
			"property": {
				"type": "string",
				"description": "Name of the property to set, for example 'position' or 'mesh'.",
			},
			"value": {
				"description": "New value. Numbers, strings, booleans, arrays and objects are converted to the property type.",
			},
			"rotation_unit": {
				"type": "string",
				"enum": ["degrees", "radians"],
				"description": "Unit used for rotation properties. Defaults to degrees.",
			},
		},
		"required": ["node_path", "property", "value"],
		"additionalProperties": false,
	}


func execute(arguments: Dictionary) -> Dictionary:
	var node_path := String(arguments.get("node_path", "."))
	var node := resolve_scene_node(node_path)
	if node == null:
		return tool_error("node not found: %s" % node_path, {
			"available_children": child_paths(get_edited_scene_root()),
		})

	var property_name := String(arguments.get("property", ""))
	if property_name == "":
		return tool_error("property is required")

	if not arguments.has("value"):
		return tool_error("value is required")
	var raw_value = arguments["value"]

	var info := MCPValue.describe_property(node, property_name)
	if not info.get("found", false):
		return tool_error("'%s' has no property named '%s'" % [node.get_class(), property_name], {
			"suggestions": MCPValue.suggest_property_names(node, property_name),
		})

	var previous_value = node.get(property_name)

	# The script property needs dedicated handling: it carries a resource and
	# may be cleared with null.
	if property_name == "script":
		return _set_script(node, raw_value)

	var value: Variant = raw_value
	if property_name == "owner" and typeof(raw_value) == TYPE_STRING:
		var owner_node := resolve_scene_node(String(raw_value))
		if owner_node == null:
			return tool_error("owner node not found: %s" % String(raw_value))
		value = owner_node

	if property_name == "rotation":
		var rotation := _rotation_in_radians(raw_value, String(arguments.get("rotation_unit", "degrees")))
		if not rotation.get("ok", false):
			return tool_error("cannot set 'rotation': %s" % rotation.get("error", "invalid rotation"))
		value = rotation["value"]
	elif property_name == "rotation_degrees":
		var degrees := _rotation_in_degrees(raw_value)
		if not degrees.get("ok", false):
			return tool_error("cannot set 'rotation_degrees': %s" % degrees.get("error", "invalid rotation"))
		value = degrees["value"]

	var converted := MCPValue.convert_for_property(value, info)
	if not converted.get("ok", false):
		return tool_error("cannot set '%s': %s" % [property_name, converted.get("error", "invalid value")], {
			"expected_type": MCPValue.type_name_of(int(info.get("type", TYPE_NIL))),
			"received": MCPValue.describe_value(raw_value),
		})

	var requested = converted["value"]
	node.set(property_name, requested)

	var stored = node.get(property_name)
	if MCPValue.values_match(stored, requested):
		return {
			"ok": true,
			"path": relative_scene_path(node),
			"property": property_name,
			"value": MCPValue.to_json_safe(stored),
		}

	if MCPValue.values_match(stored, previous_value):
		return tool_error("'%s' did not accept the value on %s" % [property_name, relative_scene_path(node)], {
			"expected": MCPValue.to_json_safe(requested),
			"stored": MCPValue.to_json_safe(stored),
			"note": "the property is most likely read only",
		})

	# The engine accepted the value but normalised it, for example by
	# clamping it into a valid range.
	return {
		"ok": true,
		"path": relative_scene_path(node),
		"property": property_name,
		"value": MCPValue.to_json_safe(stored),
		"warning": "the engine normalised the value",
		"requested": MCPValue.to_json_safe(requested),
	}


func _set_script(node: Node, raw_value: Variant) -> Dictionary:
	if raw_value == null:
		node.set_script(null)
		return {
			"ok": true,
			"path": relative_scene_path(node),
			"property": "script",
			"value": null,
		}

	var script: Variant = raw_value
	if typeof(raw_value) == TYPE_STRING:
		var loaded := MCPValue.load_resource(String(raw_value), "Script")
		if not loaded.get("ok", false):
			return tool_error("cannot attach script: %s" % loaded.get("error", "script not found"))
		script = loaded["value"]

	if not (script is Script):
		return tool_error("cannot attach script: expected a script resource, got %s" % MCPValue.describe_value(raw_value))

	node.set_script(script)
	var attached = node.get_script()
	if attached == null:
		return tool_error("the editor refused to attach the script to %s" % relative_scene_path(node))

	return {
		"ok": true,
		"path": relative_scene_path(node),
		"property": "script",
		"value": MCPValue.to_json_safe(attached),
		"note": "the script is attached but only runs for instances created after the scene is reloaded",
	}


## Rotations are stored in radians but shown in degrees in the inspector, so
## degrees are accepted by default.
func _rotation_in_radians(raw_value: Variant, unit: String) -> Dictionary:
	if unit.strip_edges().to_lower() == "radians":
		return {"ok": true, "value": raw_value}

	var components := _rotation_components(raw_value)
	if components.is_empty():
		return {"ok": false, "error": "expected a rotation as a number or a list of up to three numbers"}

	var radians: Array = []
	for component in components:
		radians.append(deg_to_rad(component))

	if radians.size() == 3:
		return {"ok": true, "value": Vector3(radians[0], radians[1], radians[2])}
	return {"ok": true, "value": radians[0]}


func _rotation_in_degrees(raw_value: Variant) -> Dictionary:
	var components := _rotation_components(raw_value)
	if components.is_empty():
		return {"ok": false, "error": "expected a rotation as a number or a list of up to three numbers"}
	if components.size() == 3:
		return {"ok": true, "value": Vector3(components[0], components[1], components[2])}
	return {"ok": true, "value": components[0]}


func _rotation_components(raw_value: Variant) -> Array:
	var numbers: Array = []
	if typeof(raw_value) == TYPE_ARRAY:
		for item in raw_value:
			var number = MCPValue.to_number(item)
			if number == null:
				return []
			numbers.append(number)
	elif typeof(raw_value) == TYPE_DICTIONARY:
		for key in ["x", "y", "z"]:
			if not raw_value.has(key):
				continue
			var number = MCPValue.to_number(raw_value[key])
			if number == null:
				return []
			numbers.append(number)
	elif typeof(raw_value) == TYPE_STRING:
		for part in String(raw_value).split(",", true):
			var number = MCPValue.to_number(part)
			if number == null:
				return []
			numbers.append(number)
	else:
		var number = MCPValue.to_number(raw_value)
		if number == null:
			return []
		numbers.append(number)

	if numbers.size() > 3:
		return []
	return numbers
