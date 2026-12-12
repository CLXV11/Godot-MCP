@tool
class_name MCPHttpServer
extends RefCounted

const MCPDispatcher := preload("res://addons/godot_mcp_android/scripts/protocol/mcp_dispatcher.gd")

const SETTING_BIND_HOST := "godot_mcp_android/bind_host"
const SETTING_HTTP_PORT := "godot_mcp_android/http_port"
const SETTING_HTTP_AUTH_TOKEN := "godot_mcp_android/security/http_auth_token"
const DEFAULT_BIND_HOST := "127.0.0.1"

## Hard limits that keep malformed or hostile clients from exhausting memory.
const MAX_HEADER_BYTES := 64 * 1024
const MAX_BODY_BYTES := 32 * 1024 * 1024
const MAX_ACTIVE_CLIENTS := 8
## A connection is dropped when the client stops talking for this long.
const CLIENT_IDLE_TIMEOUT := 30.0
## How long a finished response may stay in the socket before it is closed.
const CLOSE_GRACE_SECONDS := 5.0

var bind_host := DEFAULT_BIND_HOST
var port := 8765

var _editor_interface: EditorInterface
var _dispatcher: MCPDispatcher
var _server := TCPServer.new()
var _clients: Array[Dictionary] = []
var _listening := false
var _auth_token := ""


func _init(editor_interface: EditorInterface) -> void:
	_editor_interface = editor_interface
	_dispatcher = MCPDispatcher.new(_editor_interface)


func start() -> Error:
	_apply_settings()
	_clients.clear()
	if not _is_loopback_host(bind_host):
		push_error("Godot MCP HTTP server refuses non-loopback bind address: %s" % bind_host)
		return ERR_INVALID_PARAMETER
	if port < 1 or port > 65535:
		push_error("Godot MCP HTTP server refuses invalid port: %d" % port)
		return ERR_INVALID_PARAMETER
	if not _ensure_auth_token():
		push_error("Godot MCP HTTP server could not initialize its local authentication token.")
		return ERR_UNAUTHORIZED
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
	var requested_host := String(ProjectSettings.get_setting(SETTING_BIND_HOST, DEFAULT_BIND_HOST)).strip_edges()
	if _is_loopback_host(requested_host):
		bind_host = requested_host
	else:
		bind_host = DEFAULT_BIND_HOST
		push_warning("Godot MCP: non-loopback bind address rejected; using 127.0.0.1.")
	var requested_port := int(ProjectSettings.get_setting(SETTING_HTTP_PORT, port))
	port = requested_port if requested_port >= 1 and requested_port <= 65535 else 8765


func _is_loopback_host(host: String) -> bool:
	var normalized := host.strip_edges().to_lower()
	return normalized == "127.0.0.1"


func _ensure_auth_token() -> bool:
	if _editor_interface == null:
		return false
	var editor_settings := _editor_interface.get_editor_settings()
	if editor_settings == null:
		return false

	var token := ""
	if editor_settings.has_setting(SETTING_HTTP_AUTH_TOKEN):
		token = String(editor_settings.get_setting(SETTING_HTTP_AUTH_TOKEN))

	if token.length() != 64:
		var random_bytes := Crypto.new().generate_random_bytes(32)
		if random_bytes.size() != 32:
			return false
		token = random_bytes.hex_encode()
		editor_settings.set_setting(SETTING_HTTP_AUTH_TOKEN, token)

	_auth_token = token
	return true


func _is_authorized(headers: Dictionary) -> bool:
	var authorization := String(headers.get("authorization", ""))
	if not authorization.begins_with("Bearer "):
		return false
	var provided := authorization.substr(7)
	if provided.length() != _auth_token.length():
		return false
	return Crypto.new().constant_time_compare(
		_auth_token.to_utf8_buffer(),
		provided.to_utf8_buffer()
	)


func stop() -> void:
	for client in _clients:
		var peer: StreamPeerTCP = client.get("peer", null)
		if peer != null and is_instance_valid(peer):
			peer.disconnect_from_host()
	_clients.clear()
	_server.stop()
	_listening = false


## Accepts connections and answers requests. Called from the editor main loop,
## so it never blocks: every socket operation is non blocking.
func poll() -> void:
	if not _listening:
		return

	while _server.is_connection_available():
		var peer := _server.take_connection()
		if peer == null:
			break
		if _clients.size() >= MAX_ACTIVE_CLIENTS:
			peer.disconnect_from_host()
			continue
		peer.set_no_delay(true)
		_clients.append({
			"peer": peer,
			"buffer": PackedByteArray(),
			"state": "reading",
			"last_activity": _now(),
			"close_deadline": 0.0,
		})

	for index in range(_clients.size() - 1, -1, -1):
		_service_client(index)


func _service_client(index: int) -> void:
	var client: Dictionary = _clients[index]
	var peer: StreamPeerTCP = client.get("peer", null)
	if peer == null or not is_instance_valid(peer):
		_clients.remove_at(index)
		return

	var status := peer.get_status()
	if status == StreamPeerTCP.STATUS_NONE or status == StreamPeerTCP.STATUS_ERROR:
		_clients.remove_at(index)
		return

	var now := _now()

	if String(client.get("state", "reading")) == "closing":
		# Keep draining whatever the client still sends. Closing a socket that
		# still holds unread data resets the connection, which truncates the
		# response that was just written.
		var pending := peer.get_available_bytes()
		if pending > 0:
			peer.get_data(mini(pending, 64 * 1024))
		if now >= float(client.get("close_deadline", 0.0)):
			peer.disconnect_from_host()
			_clients.remove_at(index)
		return

	var available := peer.get_available_bytes()
	if available <= 0:
		if now - float(client.get("last_activity", now)) > CLIENT_IDLE_TIMEOUT:
			peer.disconnect_from_host()
			_clients.remove_at(index)
		return

	# Read in bounded chunks. This lets us authenticate immediately after headers
	# arrive, without buffering an unauthenticated request body.
	var current_buffer: PackedByteArray = client.get("buffer", PackedByteArray())
	var bytes_to_read := mini(available, 64 * 1024)
	if current_buffer.size() + bytes_to_read > MAX_HEADER_BYTES + MAX_BODY_BYTES + 4:
		_send_response(peer, 413, {"error": "request exceeds the maximum accepted size"})
		_finish_client(peer, index)
		return

	var chunk: Array = peer.get_data(bytes_to_read)
	if chunk.size() < 2 or int(chunk[0]) != OK:
		_send_response(peer, 400, {"error": "failed to read request"})
		peer.disconnect_from_host()
		_clients.remove_at(index)
		return

	var buffer: PackedByteArray = client.get("buffer", PackedByteArray())
	buffer.append_array(chunk[1])
	client["buffer"] = buffer
	client["last_activity"] = now

	var parsed := _parse_request(buffer)
	var state := String(parsed.get("state", "incomplete"))

	if state == "incomplete":
		return
	if state == "malformed":
		_send_response(peer, 400, {"error": String(parsed.get("error", "malformed request"))})
		_finish_client(peer, index)
		return

	var request: Dictionary = parsed.get("request", {})
	var rejection := _validate_request_headers(request)
	if not rejection.is_empty():
		_send_response(
			peer,
			int(rejection.get("status", 403)),
			rejection.get("body", {"error": "request rejected"}),
			String(rejection.get("origin", ""))
		)
		_finish_client(peer, index)
		return
	if state == "incomplete_body":
		return

	var headers: Dictionary = request.get("headers", {})
	var origin := String(headers.get("origin", ""))
	var routed := _route(request)
	var http_status := int(routed.get("status", 200))

	if http_status == 204:
		_send_no_content(peer, origin)
	elif http_status == 200:
		_send_response(peer, 200, routed.get("body", {}), origin)
	else:
		_send_response(peer, http_status, routed.get("body", {"error": "request failed"}), origin)

	_finish_client(peer, index)


func _validate_request_headers(request: Dictionary) -> Dictionary:
	var headers: Dictionary = request.get("headers", {})
	var origin := String(headers.get("origin", ""))
	var host_header := String(headers.get("host", ""))

	if not _is_allowed_origin(origin):
		return {
			"status": 403,
			"body": {"error": "request Origin is not allowed"},
			"origin": "",
		}
	if not _is_allowed_host_header(host_header):
		return {
			"status": 403,
			"body": {"error": "request Host is not allowed"},
			"origin": origin,
		}
	if String(request.get("method", "")) != "OPTIONS" and not _is_authorized(headers):
		return {
			"status": 401,
			"body": {"error": "MCP authentication required. Copy the authenticated HTTP URL from the Godot MCP dock and paste it into the Android app's MCP URL setting."},
			"origin": origin,
		}
	return {}


func _is_allowed_origin(origin: String) -> bool:
	if origin.is_empty():
		# Native clients do not send Origin. Browser clients are checked below.
		return true
	if origin == "null":
		return false

	var normalized := origin.to_lower()
	var scheme_end := normalized.find("://")
	if scheme_end <= 0:
		return false
	var scheme := normalized.substr(0, scheme_end)
	if scheme != "http" and scheme != "https":
		return false

	var authority := normalized.substr(scheme_end + 3)
	if authority.is_empty() or authority.contains("@") or authority.contains("/") or authority.contains("\\") or authority.contains("?") or authority.contains("#"):
		return false

	var host := authority
	if host.begins_with("["):
		var closing_bracket := host.find("]")
		if closing_bracket == -1:
			return false
		var suffix := host.substr(closing_bracket + 1)
		if not suffix.is_empty() and not _is_valid_port_suffix(suffix):
			return false
		host = host.substr(0, closing_bracket + 1)
	else:
		var colon := host.find(":")
		if colon != -1:
			var suffix := host.substr(colon)
			if not _is_valid_port_suffix(suffix):
				return false
			host = host.substr(0, colon)

	return host == "localhost" or host == "127.0.0.1" or host == "[::1]"


func _is_allowed_host_header(host_header: String) -> bool:
	if host_header.is_empty():
		# HTTP/1.0 clients may omit Host; the listener itself is still loopback-only.
		return true
	var normalized := host_header.to_lower().strip_edges()
	if normalized.contains("@") or normalized.contains("/") or normalized.contains("\\"):
		return false

	var host := normalized
	if host.begins_with("["):
		var closing_bracket := host.find("]")
		if closing_bracket == -1:
			return false
		var suffix := host.substr(closing_bracket + 1)
		if not suffix.is_empty() and not _is_valid_port_suffix(suffix):
			return false
		host = host.substr(0, closing_bracket + 1)
	else:
		var colon := host.find(":")
		if colon != -1:
			var suffix := host.substr(colon)
			if not _is_valid_port_suffix(suffix):
				return false
			host = host.substr(0, colon)

	return host == "localhost" or host == "127.0.0.1" or host == "[::1]"


func _is_valid_port_suffix(suffix: String) -> bool:
	if not suffix.begins_with(":"):
		return false
	var raw_port := suffix.substr(1)
	if raw_port.is_empty() or not raw_port.is_valid_int():
		return false
	var value := raw_port.to_int()
	return value >= 1 and value <= 65535


func _finish_client(peer: StreamPeerTCP, index: int) -> void:
	if index >= _clients.size():
		return
	var client: Dictionary = _clients[index]
	client["state"] = "closing"
	client["close_deadline"] = _now() + CLOSE_GRACE_SECONDS
	client["buffer"] = PackedByteArray()
	_clients[index] = client


# --- Request parsing --------------------------------------------------------

## Splits a raw request buffer into method, path, headers and body.
## The body is sliced by byte offset so multi byte UTF-8 payloads stay intact.
func _parse_request(buffer: PackedByteArray) -> Dictionary:
	var header_end := _find_header_end(buffer)
	if header_end == -1:
		if buffer.size() > MAX_HEADER_BYTES:
			return {"state": "malformed", "error": "request headers exceed %d bytes" % MAX_HEADER_BYTES}
		return {"state": "incomplete"}

	var header_text := buffer.slice(0, header_end).get_string_from_utf8()
	var lines := header_text.split("\r\n")
	if lines.is_empty():
		return {"state": "malformed", "error": "missing request line"}

	var request_parts := String(lines[0]).split(" ", false)
	if request_parts.size() < 2:
		return {"state": "malformed", "error": "malformed request line"}

	var method := String(request_parts[0]).to_upper()
	var path := String(request_parts[1])

	var headers: Dictionary = {}
	for line_index in range(1, lines.size()):
		var line := String(lines[line_index])
		if line.strip_edges() == "":
			continue
		var separator := line.find(":")
		if separator == -1:
			continue
		var key := line.substr(0, separator).strip_edges().to_lower()
		var value := line.substr(separator + 1).strip_edges()
		if headers.has(key):
			return {"state": "malformed", "error": "duplicate HTTP header: %s" % key}
		if key == "transfer-encoding":
			return {"state": "malformed", "error": "Transfer-Encoding is not supported"}
		headers[key] = value

	var content_length := _get_content_length(headers)
	if content_length < 0:
		return {"state": "malformed", "error": "invalid Content-Length header"}
	if content_length > MAX_BODY_BYTES:
		return {"state": "malformed", "error": "request body exceeds %d bytes" % MAX_BODY_BYTES}

	var body_start := header_end + 4
	if buffer.size() < body_start + content_length:
		return {
			"state": "incomplete_body",
			"request": {
				"method": method,
				"path": path,
				"headers": headers,
				"body": "",
			},
		}

	var body := buffer.slice(body_start, body_start + content_length).get_string_from_utf8()

	return {
		"state": "complete",
		"request": {
			"method": method,
			"path": path,
			"headers": headers,
			"body": body,
		},
	}


## Locates the end of the header block by scanning bytes instead of
## characters, so the offset stays correct for binary or UTF-8 payloads.
func _find_header_end(buffer: PackedByteArray) -> int:
	var limit := mini(buffer.size(), MAX_HEADER_BYTES)
	for index in range(limit - 3):
		if buffer[index] == 13 and buffer[index + 1] == 10 and buffer[index + 2] == 13 and buffer[index + 3] == 10:
			return index
	return -1


func _get_content_length(headers: Dictionary) -> int:
	if not headers.has("content-length"):
		return 0
	var raw := String(headers["content-length"]).strip_edges()
	if raw == "" or not raw.is_valid_int():
		return -1
	return raw.to_int()


# --- Routing ----------------------------------------------------------------

## Maps a parsed request onto a status code and a response body.
func _route(request: Dictionary) -> Dictionary:
	var method := String(request.get("method", ""))
	var raw_path := String(request.get("path", ""))
	var path := raw_path.split("?", false, 1)[0] if raw_path.contains("?") else raw_path
	if path == "":
		path = "/"

	if method == "OPTIONS":
		return {"status": 204, "body": null}

	if method == "GET" and (path == "/health" or path == "/healthz"):
		return {
			"status": 200,
			"body": {
				"ok": true,
				"name": "godot-mcp-android",
				"transport": "http-json-rpc",
				"tool_count": _dispatcher.tool_count(),
			},
		}

	if method != "POST" or (path != "/rpc" and path != "/rpc/" and path != "/"):
		return {"status": 404, "body": {"error": "use POST /, POST /rpc, or GET /health"}}

	var body := String(request.get("body", ""))
	if body.strip_edges() == "":
		return {"status": 400, "body": {"error": "request body is empty"}}

	var json := JSON.new()
	var parse_error := json.parse(body)
	if parse_error != OK:
		return {
			"status": 400,
			"body": {"error": "parse error: %s (line %d)" % [json.get_error_message(), json.get_error_line()]},
		}

	var response = _dispatcher.handle(json.data)
	if typeof(response) == TYPE_DICTIONARY and response.is_empty():
		return {"status": 204, "body": null}
	return {"status": 200, "body": response}


# --- Responses --------------------------------------------------------------

func _send_response(peer: StreamPeerTCP, status: int, body: Variant, origin: String = "") -> void:
	var body_bytes := JSON.stringify(body).to_utf8_buffer()
	var head := "HTTP/1.1 %d %s\r\n" % [status, _status_text(status)]
	head += "Content-Type: application/json; charset=utf-8\r\n"
	if not origin.is_empty() and _is_allowed_origin(origin):
		head += "Access-Control-Allow-Origin: %s\r\n" % origin
		head += "Vary: Origin\r\n"
		head += "Access-Control-Allow-Headers: Content-Type, Authorization, Accept, Mcp-Session-Id\r\n"
		head += "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n"
	head += "Cache-Control: no-store\r\n"
	head += "X-Content-Type-Options: nosniff\r\n"
	head += "Connection: close\r\n"
	head += "Content-Length: %d\r\n\r\n" % body_bytes.size()

	var response := head.to_utf8_buffer()
	response.append_array(body_bytes)
	_write(peer, response)


func _send_no_content(peer: StreamPeerTCP, origin: String = "") -> void:
	var head := "HTTP/1.1 204 No Content\r\n"
	if not origin.is_empty() and _is_allowed_origin(origin):
		head += "Access-Control-Allow-Origin: %s\r\n" % origin
		head += "Vary: Origin\r\n"
		head += "Access-Control-Allow-Headers: Content-Type, Authorization, Accept, Mcp-Session-Id\r\n"
		head += "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n"
	head += "Connection: close\r\n"
	head += "Content-Length: 0\r\n\r\n"
	_write(peer, head.to_utf8_buffer())


func _write(peer: StreamPeerTCP, payload: PackedByteArray) -> void:
	if peer == null or not is_instance_valid(peer):
		return
	var error := peer.put_data(payload)
	if error != OK:
		push_warning("Godot MCP: failed to send HTTP response (%s)" % error_string(error))


func _status_text(status: int) -> String:
	match status:
		200: return "OK"
		201: return "Created"
		204: return "No Content"
		400: return "Bad Request"
		403: return "Forbidden"
		404: return "Not Found"
		405: return "Method Not Allowed"
		413: return "Payload Too Large"
		500: return "Internal Server Error"
	return "OK" if status < 400 else "Error"


func _now() -> float:
	return float(Time.get_ticks_msec()) / 1000.0
