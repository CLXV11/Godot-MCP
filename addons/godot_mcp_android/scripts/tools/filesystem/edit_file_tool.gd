@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "edit_file"


func get_description() -> String:
	return (
		"Find and replace text in a project file. The replacement is verified, "
		+ "the file is written atomically and the editor filesystem is refreshed. "
		+ "Use 'replace_all' to change every occurrence and "
		+ "'expected_replacements' to assert how many matches were expected."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"path": {
				"type": "string",
				"description": "Project relative path or res:// path to the file.",
			},
			"old_string": {
				"type": "string",
				"description": "Exact text to find. 'old' is accepted as an alias.",
			},
			"new_string": {
				"type": "string",
				"description": "Replacement text. 'new' is accepted as an alias.",
			},
			"replace_all": {
				"type": "boolean",
				"description": "Replace every occurrence instead of only the first. Defaults to false.",
			},
			"expected_replacements": {
				"type": "number",
				"description": "Fail the call when the number of replacements differs from this value.",
			},
			"scan": {
				"type": "boolean",
				"description": "Refresh the editor filesystem after writing. Defaults to true.",
			},
		},
		"required": ["path", "old_string", "new_string"],
		"additionalProperties": false,
	}


func execute(arguments: Dictionary) -> Dictionary:
	var path := String(arguments.get("path", ""))
	if path == "":
		return tool_error("path is required")
	if not is_safe_project_path(path):
		return tool_error("path must stay inside res://")

	var old_payload = first_argument(arguments, ["old_string", "old", "find"], null)
	var new_payload = first_argument(arguments, ["new_string", "new", "replace"], null)
	if old_payload == null:
		return tool_error("old_string is required")
	if new_payload == null:
		return tool_error("new_string is required")

	var old_text := String(old_payload)
	var new_text := String(new_payload)
	if old_text == "":
		return tool_error("old_string must not be empty")

	var resource_path := "res://%s" % normalize_project_path(path)
	var read_result := read_project_text(resource_path)
	if not read_result.get("ok", false):
		return read_result

	var content := String(read_result["text"])
	var bytes_before := int(read_result["bytes_read"])

	var occurrences := content.count(old_text)
	if occurrences == 0:
		return tool_error("old_string was not found in %s" % resource_path, {
			"bytes_read": bytes_before,
		})

	var replace_all := bool(arguments.get("replace_all", false))
	var updated := content
	var replacements := 0

	if replace_all:
		# Splitting on the needle and joining with the replacement rewrites
		# every occurrence in one pass.
		updated = new_text.join(content.split(old_text))
		replacements = occurrences
	else:
		var index := content.find(old_text)
		updated = content.substr(0, index) + new_text + content.substr(index + old_text.length())
		replacements = 1

	if arguments.has("expected_replacements") and arguments["expected_replacements"] != null:
		var expected := int(arguments["expected_replacements"])
		if expected != replacements:
			return tool_error("expected %d replacement(s) but performed %d" % [expected, replacements])

	var write_result := write_project_text(resource_path, updated, bool(arguments.get("scan", true)))
	if not write_result.get("ok", false):
		return write_result

	write_result["replacements"] = replacements
	write_result["occurrences_found"] = occurrences
	write_result["bytes_before"] = bytes_before
	return write_result
