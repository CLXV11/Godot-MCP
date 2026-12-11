@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "get_scene_tree"


func get_description() -> String:
	return (
		"Return the edited scene tree with node paths, types, transforms and "
		+ "attached scripts. Use get_scene_summary for a flat, compact listing "
		+ "that fits into a small context window."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"max_depth": {
				"type": "number",
				"description": "Maximum depth to descend. 0 means unlimited. Defaults to 0.",
			},
			"include_transform": {
				"type": "boolean",
				"description": "Include the local transform of every node. Defaults to true.",
			},
		},
		"additionalProperties": false,
	}


func execute(arguments: Dictionary) -> Dictionary:
	var root := get_edited_scene_root()
	if root == null:
		return {
			"ok": false,
			"error": "no scene is currently open in the editor",
			"root": null,
		}

	var max_depth := int(arguments.get("max_depth", 0))
	var include_transform := bool(arguments.get("include_transform", true))

	return {
		"ok": true,
		"scene_path": root.scene_file_path,
		"root": _serialize_node(root, root, 1, max_depth, include_transform),
	}


func _serialize_node(node: Node, scene_root: Node, depth: int, max_depth: int, include_transform: bool) -> Dictionary:
	var children: Array = []
	if max_depth <= 0 or depth < max_depth:
		for child in node.get_children():
			if child is Node:
				children.append(_serialize_node(child, scene_root, depth + 1, max_depth, include_transform))

	var entry := {
		"name": String(node.name),
		"type": node.get_class(),
		"path": "." if node == scene_root else str(scene_root.get_path_to(node)),
		"child_count": node.get_child_count(),
		"children": children,
	}

	var script_path := _script_path_of(node)
	if script_path != "":
		entry["script"] = script_path

	if include_transform:
		if node is Node3D or node is Node2D:
			var transform_data := MCPValue.to_json_safe(node.transform)
			if typeof(transform_data) == TYPE_DICTIONARY and not transform_data.is_empty():
				entry["transform"] = transform_data
		elif node is Control:
			var control_node: Control = node
			entry["transform"] = {
				"position": MCPValue.to_json_safe(control_node.position),
				"size": MCPValue.to_json_safe(control_node.size),
				"rotation": control_node.rotation,
			}

	return entry


func _script_path_of(node: Node) -> String:
	var script = node.get_script()
	if script == null or not (script is Script):
		return ""
	var resource_path := String((script as Script).resource_path)
	if resource_path != "":
		return resource_path
	return "<unsaved>"
