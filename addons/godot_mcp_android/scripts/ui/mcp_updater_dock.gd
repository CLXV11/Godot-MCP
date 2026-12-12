@tool
class_name MCPUpdaterDock
extends VBoxContainer

const PLUGIN_DIR := "addons/godot_mcp_android"
const GITHUB_OWNER := "CLXV11"
const GITHUB_REPO := "Godot-MCP"
const LATEST_RELEASE_URL := "https://api.github.com/repos/CLXV11/Godot-MCP/releases/latest"
const SETTING_BIND_HOST := "godot_mcp_android/bind_host"
const SETTING_HTTP_PORT := "godot_mcp_android/http_port"
const SETTING_WS_PORT := "godot_mcp_android/ws_port"
const SETTING_ALLOW_EXECUTE_SCRIPT := "godot_mcp_android/security/allow_execute_script"
const SETTING_ENABLE_WEBSOCKET := "godot_mcp_android/security/enable_websocket"
const SETTING_HTTP_AUTH_TOKEN := "godot_mcp_android/security/http_auth_token"
const DEFAULT_BIND_HOST := "127.0.0.1"
const DEFAULT_HTTP_PORT := 8765
const DEFAULT_WS_PORT := 8766
const MAX_PLUGIN_FILE_BYTES := 16 * 1024 * 1024
const MAX_PLUGIN_FILES := 512
const MAX_TOTAL_PLUGIN_BYTES := 64 * 1024 * 1024

signal settings_changed(host: String, http_port: int, ws_port: int)
signal focus_restored()

var _check_button: Button
var _install_button: Button
var _status_label: Label
var _release_request: HTTPRequest
var _download_request: HTTPRequest
var _latest_version := ""
var _latest_zip_url := ""
var _latest_zip_sha256 := ""
var _download_path := ""
var _copy_url_button: Button
var _manual_install_button: Button
var _file_dialog: FileDialog
var _host_input: LineEdit
var _http_port_spin: SpinBox
var _ws_port_spin: SpinBox
var _apply_button: Button


func _init() -> void:
	name = "Godot MCP"


func _ready() -> void:
	_build_ui()


func _build_ui() -> void:
	custom_minimum_size = Vector2(280, 0)

	var title := Label.new()
	title.text = "Godot MCP Android"
	title.add_theme_font_size_override("font_size", 16)
	add_child(title)

	var version := Label.new()
	version.text = "Installed: %s" % _get_installed_version()
	add_child(version)

	_check_button = Button.new()
	_check_button.text = "Check Plugin Update"
	_check_button.pressed.connect(_on_check_update_pressed)
	add_child(_check_button)

	_install_button = Button.new()
	_install_button.text = "Install Latest Release"
	_install_button.disabled = true
	_install_button.pressed.connect(_on_install_update_pressed)
	add_child(_install_button)

	_copy_url_button = Button.new()
	_copy_url_button.text = "Copy Download URL"
	_copy_url_button.disabled = true
	_copy_url_button.pressed.connect(_on_copy_url_pressed)
	add_child(_copy_url_button)

	_manual_install_button = Button.new()
	_manual_install_button.text = "Manual Install..."
	_manual_install_button.pressed.connect(_on_manual_install_pressed)
	add_child(_manual_install_button)

	_status_label = Label.new()
	_status_label.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	_status_label.text = "Ready."
	add_child(_status_label)

	_release_request = HTTPRequest.new()
	_release_request.request_completed.connect(_on_release_request_completed)
	add_child(_release_request)

	_download_request = HTTPRequest.new()
	_download_request.request_completed.connect(_on_download_request_completed)
	add_child(_download_request)

	_file_dialog = FileDialog.new()
	_file_dialog.file_mode = FileDialog.FILE_MODE_OPEN_FILE
	_file_dialog.access = FileDialog.ACCESS_FILESYSTEM
	_file_dialog.title = "Select downloaded plugin zip"
	_file_dialog.add_filter("*.zip", "ZIP Archive")
	_file_dialog.file_selected.connect(_on_zip_file_selected)
	add_child(_file_dialog)

	var separator := HSeparator.new()
	add_child(separator)

	var security_title := Label.new()
	security_title.text = "Security"
	security_title.add_theme_font_size_override("font_size", 14)
	add_child(security_title)

	var editor_settings := EditorInterface.get_editor_settings()
	var execute_script_enabled := false
	if editor_settings.has_setting(SETTING_ALLOW_EXECUTE_SCRIPT):
		execute_script_enabled = bool(editor_settings.get_setting(SETTING_ALLOW_EXECUTE_SCRIPT))

	var execute_script_toggle := CheckButton.new()
	execute_script_toggle.text = "Allow GDScript execution through MCP"
	execute_script_toggle.button_pressed = execute_script_enabled
	execute_script_toggle.tooltip_text = "High risk: lets a connected MCP client execute GDScript inside the Godot editor. Keep this OFF unless you fully trust the client."
	execute_script_toggle.toggled.connect(_on_execute_script_toggled)
	add_child(execute_script_toggle)

	var execute_script_hint := Label.new()
	execute_script_hint.text = "Recommended: OFF. This permission is stored in editor settings, not in the project."
	execute_script_hint.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	add_child(execute_script_hint)

	var websocket_enabled := false
	if editor_settings.has_setting(SETTING_ENABLE_WEBSOCKET):
		websocket_enabled = bool(editor_settings.get_setting(SETTING_ENABLE_WEBSOCKET))
	var websocket_toggle := CheckButton.new()
	websocket_toggle.text = "Enable WebSocket transport (unauthenticated)"
	websocket_toggle.button_pressed = websocket_enabled
	websocket_toggle.tooltip_text = "WebSocket currently has no token or Origin authentication. Leave OFF unless you need it for a trusted local non-browser client."
	websocket_toggle.toggled.connect(_on_websocket_toggled)
	add_child(websocket_toggle)

	var websocket_hint := Label.new()
	websocket_hint.text = "Warning: an enabled localhost WebSocket endpoint can be reached by browser pages. Keep it OFF for normal use."
	websocket_hint.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	add_child(websocket_hint)

	var copy_connection_button := Button.new()
	copy_connection_button.text = "Copy Authenticated HTTP URL"
	copy_connection_button.pressed.connect(_on_copy_connection_url_pressed)
	add_child(copy_connection_button)

	var auth_hint := Label.new()
	auth_hint.text = "Paste the copied URL into Android app Settings > MCP URL. It contains a local secret: do not share it or add it to project files."
	auth_hint.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	add_child(auth_hint)

	var settings_title := Label.new()
	settings_title.text = "Local Server Settings"
	settings_title.add_theme_font_size_override("font_size", 14)
	add_child(settings_title)

	var host_row := HBoxContainer.new()
	var host_label := Label.new()
	host_label.text = "Loopback:"
	host_label.custom_minimum_size = Vector2(80, 0)
	host_row.add_child(host_label)
	_host_input = LineEdit.new()
	var configured_host := String(ProjectSettings.get_setting(SETTING_BIND_HOST, DEFAULT_BIND_HOST)).strip_edges().to_lower()
	_host_input.text = configured_host if configured_host == "127.0.0.1" or configured_host == "::1" else DEFAULT_BIND_HOST
	_host_input.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	_host_input.placeholder_text = "127.0.0.1"
	host_row.add_child(_host_input)
	add_child(host_row)

	var host_hint := Label.new()
	host_hint.text = "Only 127.0.0.1 or ::1 is accepted. LAN / public bind addresses are blocked."
	host_hint.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	add_child(host_hint)

	var http_port_row := HBoxContainer.new()
	var http_port_label := Label.new()
	http_port_label.text = "HTTP Port:"
	http_port_label.custom_minimum_size = Vector2(80, 0)
	http_port_row.add_child(http_port_label)
	_http_port_spin = SpinBox.new()
	_http_port_spin.min_value = 1
	_http_port_spin.max_value = 65535
	_http_port_spin.step = 1
	_http_port_spin.value = ProjectSettings.get_setting(SETTING_HTTP_PORT, DEFAULT_HTTP_PORT)
	_http_port_spin.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	http_port_row.add_child(_http_port_spin)
	add_child(http_port_row)

	var ws_port_row := HBoxContainer.new()
	var ws_port_label := Label.new()
	ws_port_label.text = "WS Port:"
	ws_port_label.custom_minimum_size = Vector2(80, 0)
	ws_port_row.add_child(ws_port_label)
	_ws_port_spin = SpinBox.new()
	_ws_port_spin.min_value = 1
	_ws_port_spin.max_value = 65535
	_ws_port_spin.step = 1
	_ws_port_spin.value = ProjectSettings.get_setting(SETTING_WS_PORT, DEFAULT_WS_PORT)
	_ws_port_spin.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	ws_port_row.add_child(_ws_port_spin)
	add_child(ws_port_row)

	_apply_button = Button.new()
	_apply_button.text = "Apply & Restart Servers"
	_apply_button.pressed.connect(_on_apply_settings_pressed)
	add_child(_apply_button)


func _notification(what: int) -> void:
	if what == NOTIFICATION_APPLICATION_FOCUS_IN:
		focus_restored.emit()


func _on_execute_script_toggled(enabled: bool) -> void:
	var editor_settings := EditorInterface.get_editor_settings()
	editor_settings.set_setting(SETTING_ALLOW_EXECUTE_SCRIPT, enabled)
	_set_status("GDScript execution through MCP %s." % ("ENABLED" if enabled else "disabled"))


func _on_copy_connection_url_pressed() -> void:
	var editor_settings := EditorInterface.get_editor_settings()
	if not editor_settings.has_setting(SETTING_HTTP_AUTH_TOKEN):
		_set_status("HTTP authentication token is not initialized. Restart the Godot MCP plugin.")
		return
	var token := String(editor_settings.get_setting(SETTING_HTTP_AUTH_TOKEN))
	if token.length() != 64:
		_set_status("HTTP authentication token is invalid. Restart the Godot MCP plugin.")
		return
	var host := String(ProjectSettings.get_setting(SETTING_BIND_HOST, DEFAULT_BIND_HOST))
	var url_host := "[::1]" if host == "::1" else "127.0.0.1"
	var port := int(ProjectSettings.get_setting(SETTING_HTTP_PORT, DEFAULT_HTTP_PORT))
	DisplayServer.clipboard_set("http://%s:%d#mcp-token=%s" % [url_host, port, token])
	_set_status("Authenticated MCP URL copied. Paste it into Android Settings > MCP URL. Keep it secret.")


func _on_websocket_toggled(enabled: bool) -> void:
	EditorInterface.get_editor_settings().set_setting(SETTING_ENABLE_WEBSOCKET, enabled)
	var host := _host_input.text.strip_edges()
	var http_port := int(_http_port_spin.value)
	var ws_port := int(_ws_port_spin.value)
	settings_changed.emit(host, http_port, ws_port)
	_set_status("Unauthenticated WebSocket transport %s." % ("enabled" if enabled else "disabled"))


func _on_check_update_pressed() -> void:
	_set_busy(true)
	_install_button.disabled = true
	_copy_url_button.disabled = true
	_latest_version = ""
	_latest_zip_url = ""
	_latest_zip_sha256 = ""
	_set_status("Checking latest GitHub release...")

	var error := _release_request.request(
		LATEST_RELEASE_URL,
		[
			"Accept: application/vnd.github+json",
			"User-Agent: Godot-MCP-Android",
		]
	)
	if error != OK:
		_set_busy(false)
		_set_status("Failed to start release request: %s" % error_string(error))


func _on_install_update_pressed() -> void:
	if _latest_zip_url == "" or _latest_zip_sha256 == "":
		_set_status("No verified plugin ZIP is available.")
		return

	_set_busy(true)
	_install_button.disabled = true
	_download_path = "user://godot_mcp_android_latest.zip"
	_download_request.download_file = _download_path
	_set_status("Downloading %s..." % _latest_version)

	var error := _download_request.request(
		_latest_zip_url,
		[
			"Accept: application/octet-stream",
			"User-Agent: Godot-MCP-Android",
		]
	)
	if error != OK:
		_set_busy(false)
		_set_status("Failed to start download: %s" % error_string(error))


func _on_release_request_completed(result: int, response_code: int, _headers: PackedStringArray, body: PackedByteArray) -> void:
	_set_busy(false)
	if result != HTTPRequest.RESULT_SUCCESS:
		_set_status("Release request failed: %s (code %d)" % [_http_result_name(result), result])
		return
	if response_code == 404:
		_set_status("No GitHub release found yet for %s/%s (HTTP 404)." % [GITHUB_OWNER, GITHUB_REPO])
		return
	if response_code != 200:
		_set_status("GitHub release request returned HTTP %d." % response_code)
		return

	var parsed = JSON.parse_string(body.get_string_from_utf8())
	if typeof(parsed) != TYPE_DICTIONARY:
		_set_status("GitHub release response was not a JSON object.")
		return

	var tag_name := String(parsed.get("tag_name", ""))
	var asset := _find_release_zip_asset(parsed)
	var download_url := String(asset.get("url", ""))
	var digest := String(asset.get("digest", "")).to_lower()

	if not download_url.begins_with("https://github.com/CLXV11/Godot-MCP/releases/download/"):
		_set_status("The release ZIP URL is missing or does not point to the official HTTPS release host.")
		return
	if not digest.begins_with("sha256:") or digest.length() != 71:
		_set_status("The release ZIP has no valid SHA-256 digest. Refusing an unverifiable update.")
		return
	for character in digest.substr(7):
		if not "0123456789abcdef".contains(character):
			_set_status("The release ZIP SHA-256 digest is malformed.")
			return

	_latest_zip_url = download_url
	_latest_zip_sha256 = digest.substr(7)
	_latest_version = _extract_plugin_version(String(asset.get("name", "")), tag_name)
	_install_button.disabled = false
	_copy_url_button.disabled = false
	var installed := _get_installed_version()
	if installed == _latest_version:
		_set_status("Latest release is already installed: %s" % installed)
	else:
		_set_status("Verified release available: %s. Tap install to update." % _latest_version)


func _on_download_request_completed(result: int, response_code: int, _headers: PackedStringArray, _body: PackedByteArray) -> void:
	_set_busy(false)
	if result != HTTPRequest.RESULT_SUCCESS:
		_set_status("Download failed: %s (code %d)" % [_http_result_name(result), result])
		return
	if response_code < 200 or response_code >= 300:
		_set_status("Download returned HTTP %d." % response_code)
		return

	var downloaded_sha256 := FileAccess.get_sha256(_download_path).to_lower()
	if downloaded_sha256.is_empty() or downloaded_sha256 != _latest_zip_sha256:
		DirAccess.remove_absolute(ProjectSettings.globalize_path(_download_path))
		_set_status("SHA-256 verification failed. The downloaded archive was deleted and not installed.")
		return

	var error := _install_zip(_download_path)
	if error != OK:
		_set_status("Install failed: %s" % error_string(error))
		return

	_set_status("Verified update installed. Restart Godot Editor to reload the plugin.")


func _on_apply_settings_pressed() -> void:
	var host := _host_input.text.strip_edges().to_lower()
	if host != "127.0.0.1" and host != "::1":
		_set_status("Unsafe bind address rejected. Use 127.0.0.1 or ::1 only.")
		_host_input.text = DEFAULT_BIND_HOST
		return

	var http_port := int(_http_port_spin.value)
	var ws_port := int(_ws_port_spin.value)

	ProjectSettings.set_setting(SETTING_BIND_HOST, host)
	ProjectSettings.set_setting(SETTING_HTTP_PORT, http_port)
	ProjectSettings.set_setting(SETTING_WS_PORT, ws_port)
	ProjectSettings.save()

	settings_changed.emit(host, http_port, ws_port)
	_set_status("Local servers restarting on %s (HTTP:%d, WS:%d)..." % [host, http_port, ws_port])


func _find_release_zip_asset(release_data: Dictionary) -> Dictionary:
	var assets = release_data.get("assets", [])
	if typeof(assets) != TYPE_ARRAY:
		return {}

	for asset in assets:
		if typeof(asset) != TYPE_DICTIONARY:
			continue
		var asset_name := String(asset.get("name", ""))
		var lowered := asset_name.to_lower()
		if lowered.ends_with(".zip") and lowered.contains("godot_mcp_android"):
			return {
				"name": asset_name,
				"url": String(asset.get("browser_download_url", "")),
				"digest": String(asset.get("digest", "")),
			}

	return {}


func _extract_plugin_version(asset_name: String, tag_name: String) -> String:
	var regex := RegEx.new()
	if regex.compile("(v?\\d+\\.\\d+\\.\\d+(?:[-+][A-Za-z0-9.]+)?)") == OK:
		var found_match := regex.search(asset_name)
		if found_match != null:
			var version_str := found_match.get_string(1)
			return version_str if version_str.begins_with("v") else "v%s" % version_str
	return tag_name


func _install_zip(zip_path: String) -> Error:
	var reader := ZIPReader.new()
	var error := reader.open(zip_path)
	if error != OK:
		return error

	var install_paths: Array[String] = []
	for file_path in reader.get_files():
		var archive_path := String(file_path)
		var path_to_check := archive_path.trim_suffix("/")
		if not _is_safe_archive_path(path_to_check):
			reader.close()
			push_error("Godot MCP updater rejected unsafe ZIP path: %s" % archive_path)
			return ERR_INVALID_DATA
		if archive_path.ends_with("/"):
			continue
		if archive_path.begins_with("%s/" % PLUGIN_DIR):
			install_paths.append(archive_path)
			if install_paths.size() > MAX_PLUGIN_FILES:
				reader.close()
				return ERR_INVALID_DATA

	if install_paths.is_empty():
		reader.close()
		return ERR_FILE_NOT_FOUND

	# Read and validate every target file before touching the installed plugin.
	var staged_files: Array[Dictionary] = []
	var total_bytes := 0
	for file_path in install_paths:
		var bytes := reader.read_file(file_path)
		if bytes.size() > MAX_PLUGIN_FILE_BYTES:
			reader.close()
			return ERR_INVALID_DATA
		total_bytes += bytes.size()
		if total_bytes > MAX_TOTAL_PLUGIN_BYTES:
			reader.close()
			return ERR_INVALID_DATA
		staged_files.append({
			"path": file_path,
			"bytes": bytes,
		})
	reader.close()

	var project_root := ProjectSettings.globalize_path("res://")
	for staged in staged_files:
		var relative_path := String(staged["path"])
		var target_path := project_root.path_join(relative_path)
		error = _ensure_parent_dir(target_path)
		if error != OK:
			return error

		var temporary_path := "%s.mcp_update_tmp" % target_path
		var file := FileAccess.open(temporary_path, FileAccess.WRITE)
		if file == null:
			return FileAccess.get_open_error()
		var bytes: PackedByteArray = staged["bytes"]
		file.store_buffer(bytes)
		file.flush()
		var written := file.get_position()
		file.close()
		if written != bytes.size():
			DirAccess.remove_absolute(temporary_path)
			return ERR_FILE_CANT_WRITE

		var rename_error := DirAccess.rename_absolute(temporary_path, target_path)
		if rename_error != OK and FileAccess.file_exists(target_path):
			# Preserve the old file on platforms where rename cannot replace it.
			var backup_path := "%s.mcp_update_backup" % target_path
			if FileAccess.file_exists(backup_path):
				DirAccess.remove_absolute(temporary_path)
				return ERR_ALREADY_EXISTS
			var backup_error := DirAccess.rename_absolute(target_path, backup_path)
			if backup_error != OK:
				DirAccess.remove_absolute(temporary_path)
				return backup_error
			rename_error = DirAccess.rename_absolute(temporary_path, target_path)
			if rename_error != OK:
				DirAccess.rename_absolute(backup_path, target_path)
				DirAccess.remove_absolute(temporary_path)
				return rename_error
			DirAccess.remove_absolute(backup_path)
		if rename_error != OK:
			DirAccess.remove_absolute(temporary_path)
			return rename_error

	return OK


func _is_safe_archive_path(path: String) -> bool:
	if path.is_empty() or path.begins_with("/") or path.contains("\\") or path.contains(":") or path.contains(String.chr(0)):
		return false
	var normalized := path.simplify_path()
	if normalized != path or normalized == "." or normalized == ".." or normalized.begins_with("../"):
		return false
	for segment in path.split("/"):
		if segment.is_empty() or segment == "." or segment == "..":
			return false
	return true


func _ensure_parent_dir(file_path: String) -> Error:
	var parent_dir := file_path.get_base_dir()
	if DirAccess.dir_exists_absolute(parent_dir):
		return OK
	return DirAccess.make_dir_recursive_absolute(parent_dir)


func _get_installed_version() -> String:
	var config := ConfigFile.new()
	var error := config.load("res://addons/godot_mcp_android/plugin.cfg")
	if error != OK:
		return "unknown"
	return String(config.get_value("plugin", "version", "unknown"))


func _on_copy_url_pressed() -> void:
	if _latest_zip_url.is_empty():
		return
	DisplayServer.clipboard_set(_latest_zip_url)
	_set_status("Download URL copied to clipboard!")


func _on_manual_install_pressed() -> void:
	_file_dialog.popup_centered(Vector2i(600, 400))


func _on_zip_file_selected(path: String) -> void:
	var error := _install_zip(path)
	if error != OK:
		_set_status("Install failed: %s" % error_string(error))
		return
	_set_status("Plugin installed from file. Restart Godot Editor to reload the plugin.")


static func _http_result_name(result: int) -> String:
	match result:
		HTTPRequest.RESULT_SUCCESS:
			return "SUCCESS"
		HTTPRequest.RESULT_CHUNKED_BODY_SIZE_MISMATCH:
			return "CHUNKED_BODY_SIZE_MISMATCH"
		HTTPRequest.RESULT_CANT_CONNECT:
			return "CANT_CONNECT"
		HTTPRequest.RESULT_CANT_RESOLVE:
			return "CANT_RESOLVE"
		HTTPRequest.RESULT_CONNECTION_ERROR:
			return "CONNECTION_ERROR"
		HTTPRequest.RESULT_TLS_HANDSHAKE_ERROR:
			return "TLS_HANDSHAKE_ERROR"
		HTTPRequest.RESULT_NO_RESPONSE:
			return "NO_RESPONSE"
		HTTPRequest.RESULT_BODY_SIZE_LIMIT_EXCEEDED:
			return "BODY_SIZE_LIMIT_EXCEEDED"
		HTTPRequest.RESULT_REQUEST_FAILED:
			return "REQUEST_FAILED"
		HTTPRequest.RESULT_DOWNLOAD_FILE_CANT_OPEN:
			return "DOWNLOAD_FILE_CANT_OPEN"
		HTTPRequest.RESULT_DOWNLOAD_FILE_WRITE_ERROR:
			return "DOWNLOAD_FILE_WRITE_ERROR"
		HTTPRequest.RESULT_REDIRECT_LIMIT_REACHED:
			return "REDIRECT_LIMIT_REACHED"
		HTTPRequest.RESULT_TIMEOUT:
			return "TIMEOUT"
	return "UNKNOWN(%d)" % result


func _set_busy(is_busy: bool) -> void:
	_check_button.disabled = is_busy
	if is_busy:
		_install_button.disabled = true


func _set_status(message: String) -> void:
	_status_label.text = message
