@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "execute_script"


func get_description() -> String:
	return (
		"Execute GDScript inside the editor and return the result. A single "
		+ "expression is evaluated directly. Code with statements is wrapped "
		+ "into a function, so 'var', 'if', 'for' and 'return' all work and "
		+ "'return' passes the value back. The bindings scene_root and "
		+ "get_edited_scene_root both point at the root node of the edited "
		+ "scene and are used directly, for example "
		+ "scene_root.get_children(). The global functions print, load, "
		+ "push_error and push_warning are available as well."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"script": {
				"type": "string",
				"description": "GDScript expression or statement block to execute. Use return to pass a value back.",
			},
		},
		"required": ["script"],
		"additionalProperties": false,
	}


func execute(arguments: Dictionary) -> Dictionary:
	var source := String(arguments.get("script", ""))
	if source == "":
		return tool_error("script is required")

	var scene_root: Node = null
	if editor_interface != null:
		scene_root = editor_interface.get_edited_scene_root()

	if _is_single_expression(source):
		return _execute_expression(source, scene_root)
	return _execute_statements(source, scene_root)


# --- Single expression ------------------------------------------------------

func _execute_expression(source: String, scene_root: Node) -> Dictionary:
	# Only plain values are bound. Global functions such as print, load,
	# push_error and push_warning are available inside GDScript on their own,
	# and binding a name that also exists as a global would make calls
	# ambiguous.
	var names := PackedStringArray([
		"editor_interface",
		"get_edited_scene_root",
		"scene_root",
	])

	var expression := Expression.new()
	var error := expression.parse(source, names)
	if error != OK:
		return tool_error("parse error: %s" % expression.get_error_text())

	var result = expression.execute(
		_binding_values(scene_root),
		scene_root,
		true
	)

	if expression.has_execute_failed():
		return tool_error("runtime error: %s" % expression.get_error_text())

	return {
		"ok": true,
		"mode": "expression",
		"result": MCPValue.to_json_safe(result),
	}


# --- Statement block --------------------------------------------------------

## Compiles the source into a small wrapper function so that statements and a
## return value are supported. Runtime errors of the user code are reported by
## Godot in the editor output, the call itself then returns null.
func _execute_statements(source: String, scene_root: Node) -> Dictionary:
	var wrapper := _build_wrapper(source)

	var script := GDScript.new()
	script.source_code = wrapper
	var reload_error := script.reload()
	if reload_error != OK:
		return tool_error("parse error (error %d). Check the Godot editor Output panel for the details." % reload_error)

	var instance: Variant = script.new()
	if instance == null:
		return tool_error("the script runner could not be created")

	instance.set("scene_root", scene_root)
	instance.set("get_edited_scene_root", scene_root)
	instance.set("editor_interface", editor_interface)

	var result = instance.call("mcp_run")
	return {
		"ok": true,
		"mode": "statements",
		"result": MCPValue.to_json_safe(result),
	}


func _build_wrapper(source: String) -> String:
	var unit := _indent_unit(source)
	var body := ""
	for line in source.split("\n"):
		if line.strip_edges() == "":
			body += "\n"
			continue
		body += unit + line + "\n"

	var wrapper := "extends RefCounted\n"
	wrapper += "var scene_root\n"
	wrapper += "var get_edited_scene_root\n"
	wrapper += "var editor_interface\n"
	wrapper += "func mcp_run():\n"
	wrapper += body
	return wrapper


## Detects the indentation style of the source so the wrapper does not mix
## tabs and spaces.
func _indent_unit(source: String) -> String:
	for line in source.split("\n"):
		if line.strip_edges() == "":
			continue
		if not (line.begins_with(" ") or line.begins_with("\t")):
			continue
		if line.begins_with("    "):
			return "    "
		if line.begins_with("  "):
			return "  "
		return "\t"
	return "\t"


## Detects whether the source is a single expression. Expressions are evaluated
## with Expression so that runtime errors are reported properly.
func _is_single_expression(source: String) -> bool:
	var trimmed := source.strip_edges()
	if trimmed == "":
		return false
	if trimmed.contains("\n"):
		return false

	var lowered := trimmed.to_lower()
	var keywords := [
		"var ", "const ", "if ", "elif ", "else", "for ", "while ", "match ",
		"func ", "class ", "extends ", "return ", "break", "continue", "pass",
		"await ", "signal ", "enum ", "static ",
	]
	for keyword in keywords:
		if lowered.begins_with(keyword):
			return false
	return true


func _binding_values(scene_root: Node) -> Array:
	return [
		editor_interface,
		scene_root,
		scene_root,
	]
