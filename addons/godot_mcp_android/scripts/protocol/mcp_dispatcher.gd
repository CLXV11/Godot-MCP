@tool
class_name MCPDispatcher
extends RefCounted

const MCPResponse := preload("res://addons/godot_mcp_android/scripts/protocol/mcp_response.gd")
const MCPToolRegistry := preload("res://addons/godot_mcp_android/scripts/protocol/mcp_tool_registry.gd")
const MCPValue := preload("res://addons/godot_mcp_android/scripts/protocol/mcp_value.gd")

const PROTOCOL_VERSION := "2024-11-05"
const SERVER_NAME := "godot-mcp-android"
const SETTING_ALLOW_EXECUTE_SCRIPT := "godot_mcp_android/security/allow_execute_script"

var _registry: MCPToolRegistry
var _editor_interface: EditorInterface


func _init(editor_interface: EditorInterface) -> void:
	_editor_interface = editor_interface
	_registry = MCPToolRegistry.new(_editor_interface)


## Handles a decoded JSON-RPC payload.
##
## Returns a Dictionary for a single request, an Array for a batch, or an
## empty Dictionary when nothing has to be sent back (notifications only).
func handle(payload: Variant) -> Variant:
	if typeof(payload) == TYPE_ARRAY:
		return _handle_batch(payload)
	if typeof(payload) != TYPE_DICTIONARY:
		return MCPResponse.error(null, -32600, "invalid request: expected a JSON object or a batch array")
	return _handle_single(payload)


func _handle_batch(payload: Array) -> Variant:
	if payload.is_empty():
		return MCPResponse.error(null, -32600, "invalid request: batch must not be empty")

	var responses: Array = []
	for entry in payload:
		if typeof(entry) != TYPE_DICTIONARY:
			responses.append(MCPResponse.error(null, -32600, "invalid request: batch entries must be JSON objects"))
			continue
		var response := _handle_single(entry)
		if not response.is_empty():
			responses.append(response)

	if responses.is_empty():
		return {}
	return responses


func _handle_single(request: Dictionary) -> Dictionary:
	# A request without an "id" field is a notification and must never be
	# answered, not even with an error.
	var is_notification := not request.has("id")
	var response := _dispatch(request)
	if is_notification:
		return {}
	return response


func _dispatch(request: Dictionary) -> Dictionary:
	var id = request.get("id", null)

	if request.has("jsonrpc"):
		var version := String(request.get("jsonrpc", ""))
		if version != "" and version != "2.0":
			return MCPResponse.error(id, -32600, "unsupported jsonrpc version '%s'" % version)

	if not request.has("method"):
		return MCPResponse.error(id, -32600, "request is missing the 'method' field")

	var method := String(request.get("method", ""))
	if method == "":
		return MCPResponse.error(id, -32600, "request has an empty 'method' field")

	var params = request.get("params", {})

	match method:
		"initialize":
			return MCPResponse.result(id, _build_initialize_result())
		"notifications/initialized", "initialized", "notifications/cancelled":
			return {}
		"ping":
			return MCPResponse.result(id, {})
		"tools/list":
			return MCPResponse.result(id, {"tools": _registry.list_tool_definitions()})
		"tools/call":
			return _call_tool(id, params)
		"resources/list":
			return MCPResponse.result(id, {"resources": []})
		"resources/templates/list":
			return MCPResponse.result(id, {"resourceTemplates": []})
		"prompts/list":
			return MCPResponse.result(id, {"prompts": []})
		"shutdown":
			return MCPResponse.result(id, {})
		_:
			return MCPResponse.error(id, -32601, "method not found: %s" % method)


## Number of tools the registry exposes.
func tool_count() -> int:
	return _registry.list_tool_names().size()


## Names of every registered tool.
func tool_names() -> Array:
	return _registry.list_tool_names()


func _call_tool(id, params: Variant) -> Dictionary:
	if typeof(params) != TYPE_DICTIONARY:
		return MCPResponse.error(id, -32602, "tools/call params must be an object")

	var name := String(params.get("name", ""))
	if name == "":
		return MCPResponse.error(id, -32602, "tools/call requires a 'name' field")

	if not _registry.has_tool(name):
		return MCPResponse.error(id, -32602, "unknown tool: %s. Available tools: %s" % [name, ", ".join(_registry.list_tool_names())])

	# Script execution is equivalent to executing code inside the editor.
	# Keep it disabled until the project owner explicitly enables it in the
	# Godot MCP dock. This applies to both HTTP and WebSocket transports.
	if name == "execute_script" and not _is_execute_script_allowed():
		return MCPResponse.tool_result(id, {
			"ok": false,
			"error": "execute_script is disabled. Enable 'Allow GDScript execution' in the Godot MCP dock only when you trust the connected client.",
		})

	var arguments = params.get("arguments", {})
	if typeof(arguments) == TYPE_ARRAY:
		arguments = _positional_to_named(name, arguments)
	elif arguments == null:
		arguments = {}
	elif typeof(arguments) != TYPE_DICTIONARY:
		return MCPResponse.error(id, -32602, "tool arguments must be an object")

	var tool := _registry.get_tool(name)
	var outcome = tool.execute(arguments)
	if typeof(outcome) != TYPE_DICTIONARY:
		outcome = {"ok": true, "result": MCPValue.to_json_safe(outcome)}

	return MCPResponse.tool_result(id, outcome)


func _is_execute_script_allowed() -> bool:
	if _editor_interface == null:
		return false
	var settings := _editor_interface.get_editor_settings()
	if settings == null or not settings.has_setting(SETTING_ALLOW_EXECUTE_SCRIPT):
		return false
	return bool(settings.get_setting(SETTING_ALLOW_EXECUTE_SCRIPT))


## Maps positional tool arguments onto the property order of the tool schema
## so that clients which send arrays of arguments still work.
func _positional_to_named(name: String, positional: Array) -> Dictionary:
	var tool := _registry.get_tool(name)
	if tool == null:
		return {}

	var schema := tool.get_input_schema()
	if typeof(schema) != TYPE_DICTIONARY:
		return {}

	var properties = schema.get("properties", {})
	if typeof(properties) != TYPE_DICTIONARY:
		return {}

	var names: Array = properties.keys()
	var mapped: Dictionary = {}
	for index in range(mini(names.size(), positional.size())):
		mapped[str(names[index])] = positional[index]
	return mapped


func _build_initialize_result() -> Dictionary:
	return {
		"protocolVersion": PROTOCOL_VERSION,
		"serverInfo": {
			"name": SERVER_NAME,
			"version": _read_server_version(),
		},
		"capabilities": {
			"tools": {"listChanged": false},
		},
	}


func _read_server_version() -> String:
	var config := ConfigFile.new()
	if config.load("res://addons/godot_mcp_android/plugin.cfg") != OK:
		return "0.0.0"
	return String(config.get_value("plugin", "version", "0.0.0"))
