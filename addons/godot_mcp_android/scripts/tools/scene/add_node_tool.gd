@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "add_node"


func get_description() -> String:
	return (
		"Add a node to the edited scene. The node type is validated against "
		+ "ClassDB, the node is owned by the scene root so it is saved, and "
		+ "initial properties and a script can be applied in the same call."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"parent_path": {
				"type": "string",
				"description": "NodePath of the parent. Use '.' for the scene root.",
			},
			"type": {
				"type": "string",
				"description": "Godot class name, for example Node3D, MeshInstance3D or CharacterBody3D.",
			},
			"name": {
				"type": "string",
				"description": "Name of the new node. Defaults to the class name.",
			},
			"properties": {
				"type": "object",
				"description": "Optional initial property values, for example {\"position\": [0, 1, 0]}.",
			},
			"script_path": {
				"type": "string",
				"description": "Optional res:// path of a GDScript that is attached to the new node.",
			},
		},
		"required": ["parent_path", "type"],
		"additionalProperties": false,
	}


func execute(arguments: Dictionary) -> Dictionary:
	var root := get_edited_scene_root()
	if root == null:
		return tool_error("no scene is currently open in the editor")

	var parent_path := String(arguments.get("parent_path", "."))
	var parent := resolve_scene_node(parent_path)
	if parent == null:
		return tool_error("parent node not found: %s" % parent_path, {
			"available_children": child_paths(root),
		})

	var type_name := String(arguments.get("type", "Node")).strip_edges()
	if type_name == "":
		return tool_error("type is required")
	if not ClassDB.class_exists(type_name):
		return tool_error("unknown node type '%s'. Use a ClassDB name such as Node3D, MeshInstance3D or CharacterBody3D." % type_name)
	if not ClassDB.can_instantiate(type_name):
		return tool_error("node type '%s' cannot be instantiated" % type_name)

	var instance: Variant = ClassDB.instantiate(type_name)
	if instance == null or not (instance is Node):
		return tool_error("cannot instantiate node type: %s" % type_name)

	var node: Node = instance
	var requested_name := String(arguments.get("name", type_name)).strip_edges()
	if requested_name == "":
		requested_name = type_name
	# Resolved before the node is added, because Godot replaces a duplicate
	# name with an unreadable serial name.
	node.name = unique_child_name(parent, requested_name)

	parent.add_child(node)
	# The owner makes the editor store the node inside the scene file.
	node.owner = root

	var applied: Dictionary = {}
	var properties = arguments.get("properties", null)
	if properties != null and typeof(properties) != TYPE_DICTIONARY:
		return tool_error("properties must be an object")
	if typeof(properties) == TYPE_DICTIONARY:
		for key in properties:
			var property_name := String(key)
			var info := MCPValue.describe_property(node, property_name)
			if not info.get("found", false):
				return tool_error("'%s' has no property named '%s'" % [type_name, property_name])
			var converted := MCPValue.convert_for_property(properties[key], info)
			if not converted.get("ok", false):
				return tool_error("cannot set '%s': %s" % [property_name, converted.get("error", "invalid value")])
			node.set(property_name, converted["value"])
			applied[property_name] = MCPValue.to_json_safe(node.get(property_name))

	var script_path := String(arguments.get("script_path", "")).strip_edges()
	if script_path != "":
		if not is_safe_project_path(script_path):
			return tool_error("script_path must stay inside res://")
		var res_script_path := "res://%s" % normalize_project_path(script_path)
		var loaded := MCPValue.load_resource(res_script_path, "Script")
		if not loaded.get("ok", false):
			return tool_error("failed to load script %s: %s" % [res_script_path, loaded.get("error", "unknown error")])
		node.set_script(loaded["value"])
		if node.get_script() == null:
			return tool_error("the editor refused to attach %s" % res_script_path)

	return {
		"ok": true,
		"path": relative_scene_path(node),
		"name": String(node.name),
		"requested_name": requested_name,
		"name_adjusted": String(node.name) != requested_name,
		"type": node.get_class(),
		"properties_applied": applied,
		"script": script_path,
	}
