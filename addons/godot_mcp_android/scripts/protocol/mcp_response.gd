@tool
class_name MCPResponse
extends RefCounted

const MCPValue := preload("res://addons/godot_mcp_android/scripts/protocol/mcp_value.gd")


static func result(id, result: Variant) -> Dictionary:
	return {
		"jsonrpc": "2.0",
		"id": id,
		"result": result,
	}


static func error(id, code: int, message: String, data: Variant = null) -> Dictionary:
	var payload := {
		"code": code,
		"message": message,
	}
	if data != null:
		payload["data"] = MCPValue.to_json_safe(data)
	return {
		"jsonrpc": "2.0",
		"id": id,
		"error": payload,
	}


## Builds the JSON-RPC result of a tools/call request.
##
## The payload is sanitised first so engine types such as Vector3 or Color
## survive JSON.stringify() instead of collapsing into opaque strings such as
## "(1, 2, 3)". When the tool reports a failure the result also carries
## "isError": true, as required by the MCP specification.
static func tool_result(id, payload: Variant) -> Dictionary:
	var safe_payload := MCPValue.to_json_safe(payload)
	var is_error := false
	if typeof(safe_payload) == TYPE_DICTIONARY and safe_payload.has("ok"):
		is_error = not bool(safe_payload.get("ok", true))

	var body := {
		"content": [
			{
				"type": "text",
				"text": JSON.stringify(safe_payload),
			}
		],
	}
	if is_error:
		body["isError"] = true
	return result(id, body)
