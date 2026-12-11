@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "set_material_color"


func get_description() -> String:
	return (
		"Create or update a StandardMaterial3D on a MeshInstance3D. The colour "
		+ "accepts a hex string such as '#4d7cff', an [r, g, b] array or a "
		+ "{r, g, b, a} object. With 'recursive' the material is applied to "
		+ "every mesh below the node. Optionally store the material as a .tres "
		+ "file so it can be reused by other objects."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"node_path": {
				"type": "string",
				"description": "NodePath of a MeshInstance3D, or of a parent whose meshes should be coloured.",
			},
			"color": {
				"description": "Albedo colour as '#RRGGBB', [r, g, b] or {r, g, b, a}.",
			},
			"roughness": {
				"type": "number",
				"description": "0 is a mirror, 1 is fully rough. Defaults to 0.8.",
			},
			"metallic": {
				"type": "number",
				"description": "0 is dielectric, 1 is metal. Defaults to 0.0.",
			},
			"emission": {
				"description": "Optional emissive colour using the same format as 'color'.",
			},
			"emission_energy": {
				"type": "number",
				"description": "Strength of the emission. Defaults to 0.0.",
			},
			"transparent": {
				"type": "boolean",
				"description": "Enable alpha transparency. Defaults to false.",
			},
			"recursive": {
				"type": "boolean",
				"description": "Apply the material to every mesh below the node. Defaults to false.",
			},
			"reuse_existing": {
				"type": "boolean",
				"description": "Update the material that is already assigned instead of creating a new one. Defaults to false.",
			},
			"surface": {
				"type": "number",
				"description": "Optional surface index. When set, only that surface is changed.",
			},
			"save_path": {
				"type": "string",
				"description": "Optional res:// path to store the material as a .tres file.",
			},
		},
		"required": ["node_path", "color"],
		"additionalProperties": false,
	}


func execute(arguments: Dictionary) -> Dictionary:
	var node_path := String(arguments.get("node_path", "."))
	var node := resolve_scene_node(node_path)
	if node == null:
		return tool_error("node not found: %s" % node_path, {
			"available_children": child_paths(get_edited_scene_root()),
		})

	var recursive := bool(arguments.get("recursive", false))
	var meshes := _collect_meshes(node, recursive)
	if meshes.is_empty():
		return tool_error("no MeshInstance3D found at %s%s" % [
			node_path,
			"" if recursive else ". Use recursive=true to colour the meshes below it.",
		])

	var settings: Dictionary = {}
	var albedo := _to_color(arguments.get("color", null))
	if albedo == null:
		return tool_error("color is missing or invalid: %s" % MCPValue.describe_value(arguments.get("color", null)))
	settings["albedo_color"] = albedo

	var roughness = MCPValue.to_number(first_argument(arguments, ["roughness"], 0.8))
	if roughness == null:
		return tool_error("roughness must be a number")
	settings["roughness"] = float(roughness)

	var metallic = MCPValue.to_number(first_argument(arguments, ["metallic"], 0.0))
	if metallic == null:
		return tool_error("metallic must be a number")
	settings["metallic"] = float(metallic)

	var emission_payload = arguments.get("emission", null)
	if emission_payload != null:
		var emission := _to_color(emission_payload)
		if emission == null:
			return tool_error("emission is not a valid colour: %s" % MCPValue.describe_value(emission_payload))
		settings["emission"] = emission

	var emission_energy = MCPValue.to_number(first_argument(arguments, ["emission_energy"], 0.0))
	if emission_energy == null:
		return tool_error("emission_energy must be a number")
	settings["emission_energy_multiplier"] = float(emission_energy)

	if bool(arguments.get("transparent", false)):
		settings["transparency"] = BaseMaterial3D.TRANSPARENCY_ALPHA

	var reuse_existing := bool(arguments.get("reuse_existing", false))
	var surface := -1
	if arguments.has("surface") and arguments["surface"] != null:
		surface = int(arguments["surface"])

	var saved_path := ""
	var save_path := String(arguments.get("save_path", "")).strip_edges()
	if save_path != "":
		if not is_safe_project_path(save_path):
			return tool_error("save_path must stay inside res://")
		saved_path = "res://%s" % normalize_project_path(save_path)

	var updated: Array = []
	var last_error := ""

	for mesh_node in meshes:
		var mesh_instance: MeshInstance3D = mesh_node
		var material := _resolve_material(mesh_instance, reuse_existing, surface)

		var apply_error := _apply_settings(material, settings)
		if apply_error != "":
			last_error = apply_error
			continue

		if saved_path != "":
			var save_error := ResourceSaver.save(material, saved_path)
			if save_error != OK:
				last_error = "failed to save the material: %s" % error_string(save_error)
				continue

		if surface >= 0:
			mesh_instance.set_surface_override_material(surface, material)
		else:
			mesh_instance.material_override = material

		updated.append({
			"path": relative_scene_path(mesh_instance),
			"surface_count": mesh_instance.mesh.get_surface_count() if mesh_instance.mesh != null else 0,
			"assignment": "surface_override" if surface >= 0 else "material_override",
			"material_path": String(material.resource_path),
		})

	if updated.is_empty():
		return tool_error("no material could be applied: %s" % (last_error if last_error != "" else "unknown error"))

	return {
		"ok": true,
		"meshes_updated": updated.size(),
		"meshes": updated,
		"material": {
			"albedo_color": MCPValue.to_json_safe(settings["albedo_color"]),
			"roughness": settings["roughness"],
			"metallic": settings["metallic"],
		},
		"material_path": saved_path,
	}


func _collect_meshes(node: Node, recursive: bool) -> Array:
	var meshes: Array = []
	if node is MeshInstance3D:
		meshes.append(node)
	if recursive:
		for child in node.get_children():
			meshes.append_array(_collect_meshes(child, true))
	return meshes


func _resolve_material(mesh_instance: MeshInstance3D, reuse_existing: bool, surface: int) -> StandardMaterial3D:
	if reuse_existing:
		var existing := mesh_instance.material_override
		if existing is StandardMaterial3D:
			return existing
		if surface >= 0:
			var surface_material := mesh_instance.get_surface_override_material(surface)
			if surface_material is StandardMaterial3D:
				return surface_material
	return StandardMaterial3D.new()


func _apply_settings(material: StandardMaterial3D, settings: Dictionary) -> String:
	var last_error := ""
	for key in settings:
		var info := MCPValue.describe_property(material, key)
		if not info.get("found", false):
			last_error = "StandardMaterial3D has no property named '%s'" % key
			continue
		var converted := MCPValue.convert_for_property(settings[key], info)
		if not converted.get("ok", false):
			last_error = converted.get("error", "")
			continue
		material.set(key, converted["value"])
	return last_error


func _to_color(value: Variant) -> Variant:
	if value == null:
		return null
	var converted := MCPValue.convert_for_property(value, {"type": TYPE_COLOR})
	if not converted.get("ok", false):
		return null
	return converted["value"]
