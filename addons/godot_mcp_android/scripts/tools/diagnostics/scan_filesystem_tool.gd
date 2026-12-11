@tool
extends "res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd"


func get_name() -> String:
	return "scan_filesystem"


func get_description() -> String:
	return (
		"Ask the Godot editor resource filesystem to rescan project files. "
		+ "Use 'sources_only' to rescan only scripts, which is much faster."
	)


func get_input_schema() -> Dictionary:
	return {
		"type": "object",
		"properties": {
			"sources_only": {
				"type": "boolean",
				"description": "Only rescan source files such as GDScript. Defaults to false.",
			},
		},
		"additionalProperties": false,
	}


func execute(arguments: Dictionary) -> Dictionary:
	if editor_interface == null:
		return tool_error("editor interface is unavailable")

	var resource_filesystem := editor_interface.get_resource_filesystem()
	if resource_filesystem == null:
		return tool_error("editor resource filesystem is unavailable")

	if bool(arguments.get("sources_only", false)):
		resource_filesystem.scan_sources()
		return {
			"ok": true,
			"message": "resource filesystem source scan requested",
		}

	resource_filesystem.scan()
	return {
		"ok": true,
		"message": "resource filesystem scan requested",
	}
