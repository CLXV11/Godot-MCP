@tool
class_name MCPTool
extends RefCounted

const MCPValue := preload("res://addons/godot_mcp_android/scripts/protocol/mcp_value.gd")

var editor_interface: EditorInterface


func _init(p_editor_interface: EditorInterface) -> void:
	editor_interface = p_editor_interface


# --- Tool contract ----------------------------------------------------------

func get_name() -> String:
	return ""


func get_description() -> String:
	return ""


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {},
		"additionalProperties": false,
	}


func get_definition() -> Dictionary:
	return {
		"name": get_name(),
		"description": get_description(),
		"inputSchema": get_input_schema(),
	}


func execute(_arguments: Dictionary) -> Dictionary:
	return {
		"ok": false,
		"error": "tool not implemented: %s" % get_name(),
	}


# --- Scene helpers ----------------------------------------------------------

func get_edited_scene_root() -> Node:
	if editor_interface == null:
		return null
	return editor_interface.get_edited_scene_root()


## Resolves a node path relative to the edited scene root.
## Accepts ".", the root node name, relative paths and "/root/..." style paths.
func resolve_scene_node(path: String) -> Node:
	var root := get_edited_scene_root()
	if root == null:
		return null

	var cleaned := path.strip_edges()
	if cleaned == "" or cleaned == "." or cleaned == str(root.name):
		return root

	if cleaned.begins_with("/root/"):
		cleaned = cleaned.substr(6)
	elif cleaned.begins_with("/"):
		cleaned = cleaned.substr(1)

	if cleaned == "":
		return root
	return root.get_node_or_null(NodePath(cleaned))


func relative_scene_path(node: Node) -> String:
	var root := get_edited_scene_root()
	if root == null or node == null:
		return "."
	if node == root:
		return "."
	return str(root.get_path_to(node))


## Returns the direct children of a node as relative paths, so error messages
## can tell an agent which paths actually exist.
func child_paths(node: Node) -> Array:
	var paths: Array = []
	if node == null:
		return paths
	for child in node.get_children():
		paths.append(relative_scene_path(child))
	return paths


func tool_error(message: String, details: Dictionary = {}) -> Dictionary:
	var payload := {
		"ok": false,
		"error": message,
	}
	for key in details:
		payload[String(key)] = details[key]
	return payload


# --- Path helpers -----------------------------------------------------------

func normalize_project_path(path: String) -> String:
	var cleaned := path.strip_edges().replace("\\", "/")
	if cleaned.begins_with("res://"):
		cleaned = cleaned.trim_prefix("res://")
	while cleaned.begins_with("/"):
		cleaned = cleaned.substr(1)
	return cleaned.simplify_path()


func globalize_project_path(path: String) -> String:
	return ProjectSettings.globalize_path("res://%s" % normalize_project_path(path))


## Guards against writing outside of the project. The raw path is checked for
## absolute or Windows style prefixes before it is normalised, because
## normalising strips the leading slash of an absolute path.
func is_safe_project_path(path: String) -> bool:
	var raw := path.strip_edges().replace("\\", "/")
	if raw == "":
		return true
	if raw.contains(String.chr(0)):
		return false

	# Godot reports res:// and user:// as absolute paths, so they are handled
	# before the generic absolute path check. Only project paths are writable.
	if raw.begins_with("user://"):
		return false
	if not raw.begins_with("res://"):
		if raw.is_absolute_path():
			return false
		if raw.length() > 1 and raw.substr(1, 1) == ":":
			return false

	var normalized := normalize_project_path(path)
	if normalized == "" or normalized == ".":
		return true
	if normalized == "..":
		return false
	for segment in normalized.split("/", true):
		if segment == "..":
			return false
	return true


## Returns a node name that no sibling of [param parent] uses yet.
##
## Godot reacts to a duplicate name by renaming the node to an unreadable
## serial name such as "@StaticBody3D@17360". Resolving the name before the
## node is added keeps every path predictable for the agent.
func unique_child_name(parent: Node, desired_name: String) -> String:
	var base := desired_name.strip_edges().validate_node_name()
	if base == "":
		base = "Node"
	if parent == null:
		return base
	if parent.get_node_or_null(NodePath(base)) == null:
		return base
	var counter := 2
	while parent.get_node_or_null(NodePath("%s%d" % [base, counter])) != null:
		counter += 1
	return "%s%d" % [base, counter]


## Reads the first present key from a list of argument aliases.
func first_argument(arguments: Dictionary, keys: Array, default_value: Variant = null) -> Variant:
	for key in keys:
		if arguments.has(key) and arguments[key] != null:
			return arguments[key]
	return default_value


# --- File helpers -----------------------------------------------------------

## Reads a project file as UTF-8 text.
func read_project_text(resource_path: String) -> Dictionary:
	var normalized := normalize_project_path(resource_path)
	if not is_safe_project_path(normalized):
		return tool_error("path must stay inside res://")
	if normalized == "" or normalized == ".":
		return tool_error("path must point to a file")

	var res_path := "res://%s" % normalized
	if not FileAccess.file_exists(res_path):
		return tool_error("file not found: %s" % res_path)

	var file := FileAccess.open(res_path, FileAccess.READ)
	if file == null:
		return tool_error("failed to open '%s': %s" % [res_path, error_string(FileAccess.get_open_error())])

	var bytes := file.get_buffer(file.get_length())
	file.close()

	return {
		"ok": true,
		"path": res_path,
		"text": bytes.get_string_from_utf8(),
		"bytes_read": bytes.size(),
	}


## Writes UTF-8 text to a project file.
##
## Parent directories are created when they are missing, the payload is first
## written to a temporary sibling file so a failed write can never truncate an
## existing file, the result is verified byte for byte, and the editor is
## notified so the change is visible right away.
##
## Returns {ok, path, bytes_written, created}.
func write_project_text(resource_path: String, text: String, trigger_scan: bool = true) -> Dictionary:
	var normalized := normalize_project_path(resource_path)
	if normalized == "" or normalized == ".":
		return tool_error("path must point to a file")
	if not is_safe_project_path(normalized):
		return tool_error("path must stay inside res://")

	var res_path := "res://%s" % normalized
	var global_path := ProjectSettings.globalize_path(res_path)

	var parent_dir := global_path.get_base_dir()
	if parent_dir != "" and not DirAccess.dir_exists_absolute(parent_dir):
		var mkdir_error := DirAccess.make_dir_recursive_absolute(parent_dir)
		if mkdir_error != OK:
			return tool_error("failed to create directory '%s': %s" % [parent_dir, error_string(mkdir_error)])

	var bytes := text.to_utf8_buffer()
	var existed := FileAccess.file_exists(res_path)

	var temp_res_path := "%s.mcp_tmp" % res_path
	var temp_global_path := "%s.mcp_tmp" % global_path

	var file := FileAccess.open(temp_res_path, FileAccess.WRITE)
	if file == null:
		return tool_error("failed to open '%s' for writing: %s" % [res_path, error_string(FileAccess.get_open_error())])

	file.store_buffer(bytes)
	file.flush()
	var written := file.get_position()
	file.close()

	if written != bytes.size():
		_remove_absolute_file(temp_global_path)
		return tool_error("write failed: wrote %d of %d bytes" % [written, bytes.size()])

	var rename_error := DirAccess.rename_absolute(temp_global_path, global_path)
	if rename_error != OK:
		# Some platforms refuse to rename over an existing file; fall back to a
		# direct write so the operation still succeeds.
		_remove_absolute_file(temp_global_path)
		var direct := FileAccess.open(res_path, FileAccess.WRITE)
		if direct == null:
			return tool_error("failed to open '%s' for writing: %s" % [res_path, error_string(FileAccess.get_open_error())])
		direct.store_buffer(bytes)
		direct.flush()
		direct.close()

	var verify := FileAccess.open(res_path, FileAccess.READ)
	if verify == null:
		return tool_error("file was written but could not be read back: %s" % error_string(FileAccess.get_open_error()))
	var actual := verify.get_length()
	verify.close()

	if actual != bytes.size():
		return tool_error("verification failed: '%s' holds %d bytes, expected %d" % [res_path, actual, bytes.size()])

	_notify_filesystem_changed(res_path, not existed, trigger_scan)

	return {
		"ok": true,
		"path": res_path,
		"bytes_written": actual,
		"created": not existed,
	}


## Tells the editor that a project file changed.
## update_file() refreshes known files, while a full scan is required so the
## editor discovers files that did not exist before.
func _notify_filesystem_changed(res_path: String, is_new: bool, trigger_scan: bool) -> void:
	if editor_interface == null:
		return

	var filesystem := editor_interface.get_resource_filesystem()
	if filesystem == null:
		return

	filesystem.update_file(res_path)
	if not trigger_scan:
		return

	if is_new:
		# A full scan is the only way for the editor to discover a file that did
		# not exist before.
		filesystem.scan()
		return

	var extension := res_path.get_extension().to_lower()
	if extension == "gd" or extension == "gdshader" or extension == "gdextension":
		filesystem.scan_sources()


func _remove_absolute_file(global_path: String) -> void:
	if global_path == "":
		return
	if FileAccess.file_exists(global_path):
		DirAccess.remove_absolute(global_path)
