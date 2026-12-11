@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"

const DEFAULT_MAX_NODES := 500


func get_name() -> String:
	return "get_scene_summary"


func get_description() -> String:
	return (
		"Return a flat, compact overview of the edited scene: every node path "
		+ "with its type, transform and attached script, plus the scripts and "
		+ "type counts. The result is small enough to read in one call, which "
		+ "removes the need to guess node paths."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"max_nodes": {
				"type": "number",
				"description": "Maximum number of nodes to report. Defaults to 500.",
			},
			"include_transform": {
				"type": "boolean",
				"description": "Include the transform of every node. Defaults to true.",
			},
			"include_properties": {
				"type": "boolean",
				"description": "Include the most useful properties of every node. Defaults to false.",
			},
			"filter": {
				"type": "string",
				"description": "Only report nodes whose type contains this text, for example 'Mesh'.",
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
			"nodes": [],
		}

	var max_nodes := int(arguments.get("max_nodes", DEFAULT_MAX_NODES))
	if max_nodes <= 0:
		max_nodes = DEFAULT_MAX_NODES
	var include_transform := bool(arguments.get("include_transform", true))
	var include_properties := bool(arguments.get("include_properties", false))
	var filter := String(arguments.get("filter", "")).strip_edges().to_lower()

	var nodes: Array = []
	var type_counts: Dictionary = {}
	var scripts: Array = []

	_collect(root, root, nodes, type_counts, scripts, max_nodes, include_transform, include_properties, filter)

	return {
		"ok": true,
		"scene_path": root.scene_file_path,
		"root": {
			"name": String(root.name),
			"type": root.get_class(),
		},
		"node_count": nodes.size(),
		"truncated": nodes.size() >= max_nodes,
		"nodes": nodes,
		"scripts": scripts,
		"type_counts": type_counts,
	}


func _collect(
	node: Node,
	scene_root: Node,
	nodes: Array,
	type_counts: Dictionary,
	scripts: Array,
	max_nodes: int,
	include_transform: bool,
	include_properties: bool,
	filter: String
) -> void:
	if nodes.size() >= max_nodes:
		return

	var node_type := node.get_class()
	type_counts[node_type] = int(type_counts.get(node_type, 0)) + 1

	var script_path := _script_path_of(node)
	if script_path != "" and not scripts.has(script_path):
		scripts.append(script_path)

	var matches := filter == "" or node_type.to_lower().contains(filter) or String(node.name).to_lower().contains(filter)
	if matches:
		var entry := {
			"path": "." if node == scene_root else str(scene_root.get_path_to(node)),
			"name": String(node.name),
			"type": node_type,
		}
		if script_path != "":
			entry["script"] = script_path
		if node.get_child_count() > 0:
			entry["children"] = node.get_child_count()
		if include_transform:
			_add_transform(entry, node)
		_add_type_specifics(entry, node)
		if include_properties:
			entry["properties"] = _interesting_properties(node)
		nodes.append(entry)

	for child in node.get_children():
		_collect(child, scene_root, nodes, type_counts, scripts, max_nodes, include_transform, include_properties, filter)


func _add_transform(entry: Dictionary, node: Node) -> void:
	if node is Node3D:
		var node3d: Node3D = node
		entry["position"] = MCPValue.to_json_safe(node3d.position)
		entry["rotation_degrees"] = MCPValue.to_json_safe(node3d.rotation_degrees)
		entry["scale"] = MCPValue.to_json_safe(node3d.scale)
	elif node is Node2D:
		var node2d: Node2D = node
		entry["position"] = MCPValue.to_json_safe(node2d.position)
		entry["rotation_degrees"] = MCPValue.to_json_safe(rad_to_deg(node2d.rotation))
		entry["scale"] = MCPValue.to_json_safe(node2d.scale)
	elif node is Control:
		var control: Control = node
		entry["position"] = MCPValue.to_json_safe(control.position)
		entry["size"] = MCPValue.to_json_safe(control.size)


func _add_type_specifics(entry: Dictionary, node: Node) -> void:
	if node is MeshInstance3D:
		var mesh_instance: MeshInstance3D = node
		var mesh := mesh_instance.mesh
		if mesh != null:
			entry["mesh"] = String(mesh.resource_path)
			entry["surface_count"] = mesh.get_surface_count()
		var material := mesh_instance.material_override
		if material != null:
			entry["material"] = String(material.resource_path)
	elif node is CollisionShape3D:
		var collision: CollisionShape3D = node
		if collision.shape != null:
			entry["shape"] = String(collision.shape.resource_path)
			entry["shape_type"] = collision.shape.get_class()
	elif node is CollisionShape2D:
		var collision2d: CollisionShape2D = node
		if collision2d.shape != null:
			entry["shape"] = String(collision2d.shape.resource_path)
			entry["shape_type"] = collision2d.shape.get_class()
	elif node is Light3D:
		var light: Light3D = node
		entry["light_energy"] = light.light_energy
	elif node is Camera3D:
		var camera: Camera3D = node
		entry["current"] = camera.current


func _interesting_properties(node: Node) -> Dictionary:
	var properties: Dictionary = {}
	if node is Node3D:
		properties["visible"] = (node as Node3D).visible
		properties["position"] = MCPValue.to_json_safe((node as Node3D).position)
	if node is Node2D:
		properties["visible"] = (node as Node2D).visible
	if node is CanvasItem:
		properties["visible"] = (node as CanvasItem).visible
	if node is CollisionObject3D:
		properties["collision_layer"] = (node as CollisionObject3D).collision_layer
		properties["collision_mask"] = (node as CollisionObject3D).collision_mask
	return properties


func _script_path_of(node: Node) -> String:
	var script = node.get_script()
	if script == null or not (script is Script):
		return ""
	var resource_path := String((script as Script).resource_path)
	if resource_path != "":
		return resource_path
	return "<unsaved>"
