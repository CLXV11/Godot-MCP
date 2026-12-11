@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "create_platform_or_floor"


func get_description() -> String:
	return (
		"Create a complete 3D floor or platform in one call: a StaticBody3D, "
		+ "RigidBody3D or Node3D with a MeshInstance3D that carries a BoxMesh or "
		+ "PlaneMesh, a matching CollisionShape3D, an optional "
		+ "StandardMaterial3D and an optional GDScript behaviour that can be "
		+ "written and attached in the same request."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"node_path": {
				"type": "string",
				"description": "Parent node path. Defaults to the scene root.",
			},
			"name": {
				"type": "string",
				"description": "Name of the new platform node. Defaults to 'Platform'.",
			},
			"shape": {
				"type": "string",
				"enum": ["box", "plane"],
				"description": "Shape of the platform. Defaults to 'box'.",
			},
			"size": {
				"description": "Size as [x, y, z] for a box or [x, z] for a plane. Defaults to [4, 0.5, 4] and [10, 10].",
			},
			"position": {
				"description": "World position as [x, y, z]. Defaults to [0, 0, 0].",
			},
			"rotation": {
				"description": "Rotation in degrees as [x, y, z]. Defaults to [0, 0, 0].",
			},
			"color": {
				"description": "Albedo colour as '#RRGGBB', [r, g, b] or {r, g, b, a}.",
			},
			"roughness": {
				"type": "number",
				"description": "Material roughness. Defaults to 0.8.",
			},
			"metallic": {
				"type": "number",
				"description": "Material metallic. Defaults to 0.0.",
			},
			"collision": {
				"type": "boolean",
				"description": "Add a matching CollisionShape3D. Defaults to true.",
			},
			"collision_height": {
				"type": "number",
				"description": "Thickness of the collision box of a plane shape. Defaults to 0.1.",
			},
			"physics_body": {
				"type": "string",
				"enum": ["static", "rigid", "none"],
				"description": "Body type of the platform. Defaults to 'static'.",
			},
			"align_top": {
				"type": "boolean",
				"description": "Place the top surface on the node origin. Defaults to false.",
			},
			"script_path": {
				"type": "string",
				"description": "Optional res:// path of a GDScript that is attached to the platform.",
			},
			"script_source": {
				"type": "string",
				"description": "Optional GDScript source. The file is written before it is attached.",
			},
			"save_material_to": {
				"type": "string",
				"description": "Optional res:// path to store the material as a .tres file.",
			},
		},
		"required": [],
		"additionalProperties": false,
	}


func execute(arguments: Dictionary) -> Dictionary:
	var root := get_edited_scene_root()
	if root == null:
		return tool_error("no scene is currently open in the editor")

	var parent_path := String(arguments.get("node_path", "."))
	var parent := resolve_scene_node(parent_path)
	if parent == null:
		return tool_error("parent node not found: %s" % parent_path, {
			"available_children": child_paths(root),
		})
	if not (parent is Node3D):
		return tool_error("parent must be a Node3D, but %s is a %s" % [parent_path, parent.get_class()])

	var shape := String(arguments.get("shape", "box")).strip_edges().to_lower()
	if shape != "box" and shape != "plane":
		return tool_error("shape must be 'box' or 'plane', got '%s'" % shape)

	var physics_body := String(arguments.get("physics_body", "static")).strip_edges().to_lower()
	if physics_body != "static" and physics_body != "rigid" and physics_body != "none":
		return tool_error("physics_body must be 'static', 'rigid' or 'none', got '%s'" % physics_body)

	var size_values := _as_float_array(arguments.get("size", null))
	var box_size := Vector3(4.0, 0.5, 4.0)
	var plane_size := Vector2(10.0, 10.0)
	if shape == "box":
		if size_values.size() == 3:
			box_size = Vector3(size_values[0], size_values[1], size_values[2])
		elif size_values.size() == 2:
			box_size = Vector3(size_values[0], 0.5, size_values[1])
		elif not size_values.is_empty():
			return tool_error("size of a box needs two or three numbers, for example [8, 0.5, 8]")
	else:
		if size_values.size() >= 2:
			plane_size = Vector2(size_values[0], size_values[1])
		elif not size_values.is_empty():
			return tool_error("size of a plane needs two numbers, for example [20, 20]")

	var position_values := _as_float_array(arguments.get("position", null))
	var node_position := Vector3.ZERO
	if position_values.size() >= 3:
		node_position = Vector3(position_values[0], position_values[1], position_values[2])
	elif not position_values.is_empty():
		return tool_error("position needs three numbers, for example [0, 0, 0]")

	var rotation_values := _as_float_array(arguments.get("rotation", null))
	var node_rotation := Vector3.ZERO
	if rotation_values.size() >= 3:
		node_rotation = Vector3(rotation_values[0], rotation_values[1], rotation_values[2])
	elif not rotation_values.is_empty():
		return tool_error("rotation needs three numbers, for example [0, 45, 0]")

	var collision_height = MCPValue.to_number(first_argument(arguments, ["collision_height"], 0.1))
	if collision_height == null:
		return tool_error("collision_height must be a number")

	# The script is prepared first so a broken script never leaves a half
	# built platform behind.
	var script_path := String(arguments.get("script_path", "")).strip_edges()
	var script_source = arguments.get("script_source", null)
	var prepared_script: Script = null

	if script_source != null and String(script_source) != "":
		if script_path == "":
			return tool_error("script_path is required when script_source is provided")
		var write_result := write_project_text(script_path, String(script_source), true)
		if not write_result.get("ok", false):
			return write_result

	if script_path != "":
		if not is_safe_project_path(script_path):
			return tool_error("script_path must stay inside res://")
		var res_script_path := "res://%s" % normalize_project_path(script_path)
		if not FileAccess.file_exists(res_script_path):
			return tool_error("script file not found: %s" % res_script_path)
		var loaded := MCPValue.load_resource(res_script_path, "Script")
		if not loaded.get("ok", false):
			return tool_error("failed to load script %s: %s" % [res_script_path, loaded.get("error", "unknown error")])
		prepared_script = loaded["value"]

	var requested_name := String(arguments.get("name", "Platform")).strip_edges()
	if requested_name == "":
		requested_name = "Platform"
	# Resolved before the node is added, because Godot replaces a duplicate
	# name with an unreadable serial name.
	var node_name := unique_child_name(parent, requested_name)

	var platform: Node3D
	match physics_body:
		"rigid":
			platform = RigidBody3D.new()
		"none":
			platform = Node3D.new()
		_:
			platform = StaticBody3D.new()

	platform.name = node_name
	parent.add_child(platform)
	platform.owner = root
	platform.position = node_position
	platform.rotation_degrees = node_rotation

	var mesh_instance := MeshInstance3D.new()
	mesh_instance.name = unique_child_name(platform, "MeshInstance3D")

	var align_top := bool(arguments.get("align_top", false))

	if shape == "box":
		var box_mesh := BoxMesh.new()
		box_mesh.size = box_size
		mesh_instance.mesh = box_mesh
	else:
		var plane_mesh := PlaneMesh.new()
		plane_mesh.size = plane_size
		mesh_instance.mesh = plane_mesh

	var material_path := ""
	var save_material_to := String(arguments.get("save_material_to", "")).strip_edges()
	if save_material_to != "":
		if not is_safe_project_path(save_material_to):
			return tool_error("save_material_to must stay inside res://")
		material_path = "res://%s" % normalize_project_path(save_material_to)

	var color_payload = arguments.get("color", null)
	if color_payload != null:
		var albedo := _to_color(color_payload)
		if albedo == null:
			return tool_error("color is not a valid colour: %s" % MCPValue.describe_value(color_payload))

		var material := StandardMaterial3D.new()
		material.set("albedo_color", albedo)

		var roughness = MCPValue.to_number(first_argument(arguments, ["roughness"], 0.8))
		material.set("roughness", float(roughness) if roughness != null else 0.8)

		var metallic = MCPValue.to_number(first_argument(arguments, ["metallic"], 0.0))
		material.set("metallic", float(metallic) if metallic != null else 0.0)

		if material_path != "":
			var save_error := ResourceSaver.save(material, material_path)
			if save_error != OK:
				return tool_error("failed to save the material: %s" % error_string(save_error))

		mesh_instance.material_override = material

	if align_top:
		if shape == "box":
			mesh_instance.position = Vector3(0.0, -box_size.y * 0.5, 0.0)
		else:
			mesh_instance.position = Vector3.ZERO

	platform.add_child(mesh_instance)
	mesh_instance.owner = root

	var collision_path := ""
	if bool(arguments.get("collision", true)):
		var collision_shape := CollisionShape3D.new()
		collision_shape.name = unique_child_name(platform, "CollisionShape3D")

		var box_shape := BoxShape3D.new()
		if shape == "box":
			box_shape.size = box_size
			if align_top:
				collision_shape.position = Vector3(0.0, -box_size.y * 0.5, 0.0)
		else:
			box_shape.size = Vector3(plane_size.x, float(collision_height), plane_size.y)
			if align_top:
				collision_shape.position = Vector3(0.0, -float(collision_height) * 0.5, 0.0)
		collision_shape.shape = box_shape

		platform.add_child(collision_shape)
		collision_shape.owner = root
		collision_path = relative_scene_path(collision_shape)

	var script_result := ""
	if prepared_script != null:
		var base_type := prepared_script.get_instance_base_type()
		if base_type != "" and not platform.is_class(base_type):
			_remove_platform(platform)
			return tool_error("script %s extends %s but the platform is a %s" % [script_path, base_type, platform.get_class()])
		platform.set_script(prepared_script)
		if platform.get_script() == null:
			_remove_platform(platform)
			return tool_error("the editor refused to attach %s" % script_path)
		script_result = script_path

	return {
		"ok": true,
		"path": relative_scene_path(platform),
		"name": String(platform.name),
		"requested_name": requested_name,
		"name_adjusted": String(platform.name) != requested_name,
		"type": platform.get_class(),
		"mesh_path": relative_scene_path(mesh_instance),
		"collision_path": collision_path,
		"shape": shape,
		"size": MCPValue.to_json_safe(box_size if shape == "box" else plane_size),
		"position": MCPValue.to_json_safe(node_position),
		"rotation_degrees": MCPValue.to_json_safe(node_rotation),
		"material_path": material_path,
		"script": script_result,
	}


func _remove_platform(platform: Node3D) -> void:
	if platform == null:
		return
	var parent := platform.get_parent()
	if parent != null:
		parent.remove_child(platform)
	platform.queue_free()


func _as_float_array(value: Variant) -> Array:
	var numbers: Array = []
	if value == null:
		return numbers
	if typeof(value) == TYPE_ARRAY:
		for item in value:
			var number = MCPValue.to_number(item)
			if number == null:
				return []
			numbers.append(number)
		return numbers
	if typeof(value) == TYPE_VECTOR2:
		var vector2: Vector2 = value
		return [vector2.x, vector2.y]
	if typeof(value) == TYPE_VECTOR3:
		var vector3: Vector3 = value
		return [vector3.x, vector3.y, vector3.z]
	var single = MCPValue.to_number(value)
	if single == null:
		return []
	numbers.append(single)
	return numbers


func _to_color(value: Variant) -> Variant:
	if value == null:
		return null
	var converted := MCPValue.convert_for_property(value, {"type": TYPE_COLOR})
	if not converted.get("ok", false):
		return null
	return converted["value"]
