@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "remove_node"


func get_description() -> String:
	return (
		"Remove a node from the edited scene. The node is removed "
		+ "immediately, so the next scene query already reflects the change."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"node_path": {
				"type": "string",
				"description": "NodePath from the edited scene root. Use '.' for the root.",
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

	var root := get_edited_scene_root()
	if node == root:
		return tool_error("cannot remove the scene root node")

	var path := relative_scene_path(node)
	var type_name := node.get_class()

	# The node is detached and freed right away. queue_free() would keep the
	# node in the tree until the end of the frame, which made a following
	# get_scene_tree call report a node that was already deleted.
	var parent := node.get_parent()
	if parent != null:
		parent.remove_child(node)
	node.free()

	return {
		"ok": true,
		"path": path,
		"type": type_name,
	}
