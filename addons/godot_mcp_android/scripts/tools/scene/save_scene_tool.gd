@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "save_scene"


func get_description() -> String:
	return (
		"Save the scene that is currently open in the editor. An optional "
		+ "'path' saves the scene to a different location instead."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"path": {
				"type": "string",
				"description": "Optional project relative path or res:// path to save the scene to.",
			},
		},
		"additionalProperties": false,
	}


func execute(arguments: Dictionary) -> Dictionary:
	if editor_interface == null:
		return tool_error("editor interface is unavailable")

	var root := get_edited_scene_root()
	if root == null:
		return tool_error("no scene is currently open in the editor")

	var path := String(arguments.get("path", "")).strip_edges()
	if path == "":
		if root.scene_file_path == "":
			return tool_error("the edited scene has not been saved yet; pass 'path' such as res://scenes/main.tscn")
		var error := editor_interface.save_scene()
		if error != OK:
			return tool_error("failed to save scene: %s" % error_string(error), {"path": root.scene_file_path})
		return {
			"ok": true,
			"path": root.scene_file_path,
		}

	if not is_safe_project_path(path):
		return tool_error("path must stay inside res://")

	var res_path := "res://%s" % normalize_project_path(path)
	var parent_dir := ProjectSettings.globalize_path(res_path).get_base_dir()
	if parent_dir != "" and not DirAccess.dir_exists_absolute(parent_dir):
		var mkdir_err := DirAccess.make_dir_recursive_absolute(parent_dir)
		if mkdir_err != OK:
			return tool_error("failed to create directory '%s': %s" % [parent_dir, error_string(mkdir_err)])

	# save_scene_as() does not return a status, so the file is verified instead.
	editor_interface.save_scene_as(res_path, true)
	var saved := FileAccess.file_exists(res_path)
	if not saved:
		return tool_error("the scene was not written to %s" % res_path, {"path": res_path})
	return {
		"ok": true,
		"path": res_path,
	}
