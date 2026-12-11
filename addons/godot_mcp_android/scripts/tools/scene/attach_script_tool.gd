@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "attach_script"


func get_description() -> String:
	return (
		"Attach a GDScript file from res:// to a node and verify that it "
		+ "compiles, matches the node type and is really attached. The script "
		+ "can be created in the same call by passing 'source'."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"node_path": {
				"type": "string",
				"description": "NodePath of the target node. Use '.' for the scene root.",
			},
			"script_path": {
				"type": "string",
				"description": "Project relative path or res:// path of the script, for example res://scripts/player.gd.",
			},
			"source": {
				"type": "string",
				"description": "Optional GDScript source. When present the file is written first.",
			},
			"replace_existing": {
				"type": "boolean",
				"description": "Replace a script that is already attached. Defaults to true.",
			},
			"call_ready": {
				"type": "boolean",
				"description": "Call _ready() manually after attaching. Defaults to false.",
			},
			"scan": {
				"type": "boolean",
				"description": "Refresh the editor filesystem after writing the script. Defaults to true.",
			},
		},
		"required": ["node_path", "script_path"],
		"additionalProperties": false,
	}


func execute(arguments: Dictionary) -> Dictionary:
	var node_path := String(arguments.get("node_path", "."))
	var node := resolve_scene_node(node_path)
	if node == null:
		return tool_error("node not found: %s" % node_path, {
			"available_children": child_paths(get_edited_scene_root()),
		})

	var script_path := String(arguments.get("script_path", "")).strip_edges()
	if script_path == "":
		return tool_error("script_path is required")
	if not is_safe_project_path(script_path):
		return tool_error("script_path must stay inside res://")

	var res_path := "res://%s" % normalize_project_path(script_path)

	var source = arguments.get("source", null)
	if source != null:
		var write_result := write_project_text(res_path, String(source), bool(arguments.get("scan", true)))
		if not write_result.get("ok", false):
			return write_result

	if not FileAccess.file_exists(res_path):
		return tool_error("script file not found: %s" % res_path)

	var read_result := read_project_text(res_path)
	if not read_result.get("ok", false):
		return read_result
	var script_text := String(read_result["text"])

	# Compile the source in isolation so a syntax error is reported with a
	# precise message instead of a generic loader failure. Scripts that
	# declare a class_name are skipped because the probe would clash with the
	# class that the project already registered.
	if not script_text.contains("class_name"):
		var probe := GDScript.new()
		probe.source_code = script_text
		var reload_error := probe.reload()
		if reload_error != OK:
			return tool_error("script %s does not compile (error %d). Check the Godot editor Output panel for the parse error." % [res_path, reload_error])

	var loaded := MCPValue.load_resource(res_path, "Script")
	if not loaded.get("ok", false):
		return tool_error("failed to load script %s: %s" % [res_path, loaded.get("error", "unknown error")])

	var script: Script = loaded["value"]
	var base_type := script.get_instance_base_type()
	if base_type != "" and not node.is_class(base_type):
		return tool_error("script %s extends %s but %s is a %s" % [res_path, base_type, relative_scene_path(node), node.get_class()])

	if not bool(arguments.get("replace_existing", true)) and node.get_script() != null:
		return tool_error("%s already has a script and replace_existing is false" % relative_scene_path(node))

	node.set_script(script)
	var attached = node.get_script()
	if attached == null:
		return tool_error("the editor refused to attach %s to %s" % [res_path, relative_scene_path(node)])

	var result := {
		"ok": true,
		"path": relative_scene_path(node),
		"script": res_path,
		"base_type": base_type,
		"methods": _method_names(script),
	}

	if bool(arguments.get("call_ready", false)):
		if node.has_method("_ready"):
			node.call("_ready")
			result["ready_called"] = true
		else:
			result["ready_called"] = false

	return result


func _method_names(script: Script) -> Array:
	var names: Array = []
	for method in script.get_script_method_list():
		var name := String(method.get("name", ""))
		if name == "":
			continue
		if not names.has(name):
			names.append(name)
		if names.size() >= 50:
			break
	return names
