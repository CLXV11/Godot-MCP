@tool
class_name MCPWebSocketServer
extends RefCounted

const MCPDispatcher := preload("res://addons/godot_mcp_android/scripts/protocol/mcp_dispatcher.gd")

const SETTING_BIND_HOST := "godot_mcp_android/bind_host"
const SETTING_WS_PORT := "godot_mcp_android/ws_port"

## Upper bound for a single inbound message.
const MAX_MESSAGE_BYTES := 32 * 1024 * 1024

var bind_host := "127.0.0.1"
var port := 8766

var _editor_interface: EditorInterface
var _dispatcher: MCPDispatcher
var _server := TCPServer.new()
var _clients: Array[WebSocketPeer] = []
var _listening := false


func _init(editor_interface: EditorInterface) -> void:
	_editor_interface = editor_interface
	_dispatcher = MCPDispatcher.new(_editor_interface)


func start() -> Error:
	_apply_settings()
	_clients.clear()
	var error := _server.listen(port, bind_host)
	_listening = error == OK
	return error


func configure(host: String, p_port: int) -> void:
	bind_host = host
	port = p_port


func restart() -> Error:
	stop()
	return start()


func is_listening() -> bool:
	return _listening


func _apply_settings() -> void:
	bind_host = String(ProjectSettings.get_setting(SETTING_BIND_HOST, bind_host))
	port = int(ProjectSettings.get_setting(SETTING_WS_PORT, port))


func stop() -> void:
	for websocket in _clients:
		if websocket != null and is_instance_valid(websocket):
			websocket.close(1001, "server shutting down")
	_clients.clear()
	_server.stop()
	_listening = false


## Accepts connections and answers messages. Runs on the editor main loop and
## never blocks.
func poll() -> void:
	if not _listening:
		return

	while _server.is_connection_available():
		var stream := _server.take_connection()
		if stream == null:
			break
		stream.set_no_delay(true)

		var websocket := WebSocketPeer.new()
		var error := websocket.accept_stream(stream)
		if error != OK:
			stream.disconnect_from_host()
			continue

		_clients.append(websocket)

	for index in range(_clients.size() - 1, -1, -1):
		var websocket: WebSocketPeer = _clients[index]
		if websocket == null or not is_instance_valid(websocket):
			_clients.remove_at(index)
			continue

		websocket.poll()

		var state := websocket.get_ready_state()
		if state == WebSocketPeer.STATE_CLOSED:
			_clients.remove_at(index)
			continue

		if state != WebSocketPeer.STATE_OPEN:
			continue

		while websocket.get_available_packet_count() > 0:
			var packet := websocket.get_packet()
			if packet.size() > MAX_MESSAGE_BYTES:
				_send(websocket, {
					"jsonrpc": "2.0",
					"id": null,
					"error": {
						"code": -32600,
						"message": "message exceeds %d bytes" % MAX_MESSAGE_BYTES,
					},
				})
				continue

			var request_text := packet.get_string_from_utf8()
			var response = _handle_message(request_text)
			if response == null:
				continue
			_send(websocket, response)


func _send(websocket: WebSocketPeer, payload: Variant) -> void:
	if websocket == null or not is_instance_valid(websocket):
		return
	var error := websocket.send_text(JSON.stringify(payload))
	if error != OK:
		push_warning("Godot MCP Android: failed to send WebSocket message (%s)" % error_string(error))


## Handles one decoded message. Returns null when nothing has to be sent
## back, which is the case for notifications.
func _handle_message(request_text: Variant) -> Variant:
	var parsed = null
	if typeof(request_text) == TYPE_PACKED_BYTE_ARRAY:
		parsed = JSON.parse_string(request_text.get_string_from_utf8())
	elif typeof(request_text) == TYPE_STRING:
		parsed = JSON.parse_string(String(request_text))
	else:
		return {
			"jsonrpc": "2.0",
			"id": null,
			"error": {
				"code": -32700,
				"message": "parse error: unsupported payload type",
			},
		}

	if parsed == null:
		return {
			"jsonrpc": "2.0",
			"id": null,
			"error": {
				"code": -32700,
				"message": "parse error: request message must be a JSON object",
			},
		}

	var response = _dispatcher.handle(parsed)
	if typeof(response) == TYPE_DICTIONARY and response.is_empty():
		return null
	return response
