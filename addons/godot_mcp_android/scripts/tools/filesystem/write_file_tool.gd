@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "write_file"


func get_description() -> String:
	return (
		"Write or overwrite a UTF-8 text file inside the project (res://). "
		+ "The body may be passed as 'text' or 'content'. Missing parent "
		+ "directories are created, the result is verified byte for byte and the "
		+ "editor filesystem is refreshed so the file is picked up immediately. "
		+ "Use this for .gd, .tscn, .tres, .json and any other text resource."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"path": {
				"type": "string",
				"description": "Project relative path or res:// path, for example res://scripts/player.gd.",
			},
			"text": {
				"type": "string",
				"description": "Full file content. 'content' is accepted as an alias.",
			},
			"content": {
				"type": "string",
				"description": "Alias for 'text'.",
			},
			"append": {
				"type": "boolean",
				"description": "Append to the file instead of overwriting it. Defaults to false.",
			},
			"scan": {
				"type": "boolean",
				"description": "Refresh the editor filesystem after writing. Defaults to true.",
			},
		},
		"required": ["path"],
		"additionalProperties": false,
	}


func execute(arguments: Dictionary) -> Dictionary:
	var path := String(arguments.get("path", ""))
	if path == "":
		return tool_error("path is required")
	if not is_safe_project_path(path):
		return tool_error("path must stay inside res://")

	# The body is accepted under several names. Without this lookup a client
	# that sends "content" silently produced an empty file, which was the
	# reason for "bytes_written: 0" results.
	var payload = first_argument(arguments, ["text", "content", "contents", "data"], null)
	if payload == null:
		return tool_error("missing file content: pass the file body as 'text' (or 'content')")

	var text := String(payload)
	var resource_path := "res://%s" % normalize_project_path(path)
	var append_mode := bool(arguments.get("append", false))
	var trigger_scan := bool(arguments.get("scan", true))

	if append_mode and FileAccess.file_exists(resource_path):
		var existing := read_project_text(resource_path)
		if not existing.get("ok", false):
			return existing
		text = String(existing["text"]) + text

	var result := write_project_text(resource_path, text, trigger_scan)
	if not result.get("ok", false):
		return result

	result["appended"] = append_mode
	result["characters"] = text.length()
	result["content_empty"] = text.is_empty()
	return result
