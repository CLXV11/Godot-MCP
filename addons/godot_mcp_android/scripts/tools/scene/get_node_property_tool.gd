@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "get_node_property"


func get_description() -> String:
	return (
		"Get one property, or every property, of a node in the edited scene. "
		+ "Engine types are returned as readable objects such as "
		+ "{x, y, z} or {r, g, b, a} instead of opaque strings."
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
				"description": "Name of the property. Use '*' to read every stored property.",
			},
		},
		"required": ["node_path"],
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

	if property_name == "" or property_name == "*":
		return {
			"ok": true,
			"path": relative_scene_path(node),
			"type": node.get_class(),
			"properties": _read_all_properties(node),
		}

	var info := MCPValue.describe_property(node, property_name)
	if not info.get("found", false):
		return tool_error("'%s' has no property named '%s'" % [node.get_class(), property_name], {
			"suggestions": MCPValue.suggest_property_names(node, property_name),
		})

	var value = node.get(property_name)
	return {
		"ok": true,
		"path": relative_scene_path(node),
		"property": property_name,
		"type": MCPValue.type_name_of(int(info.get("type", TYPE_NIL))),
		"value": MCPValue.to_json_safe(value),
	}


## Reads every property that is worth persisting, skipping editor only
## bookkeeping entries so the payload stays readable.
func _read_all_properties(node: Node) -> Dictionary:
	var properties: Dictionary = {}
	for entry in node.get_property_list():
		var usage := int(entry.get("usage", 0))
		if usage & PROPERTY_USAGE_CATEGORY:
			continue
		if usage & PROPERTY_USAGE_GROUP:
			continue
		if usage & PROPERTY_USAGE_SUBGROUP:
			continue
		if not (usage & PROPERTY_USAGE_STORAGE):
			continue
		var name := String(entry.get("name", ""))
		if name == "":
			continue
		properties[name] = MCPValue.to_json_safe(node.get(name))
	return properties
