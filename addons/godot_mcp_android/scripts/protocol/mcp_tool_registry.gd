@tool
class_name MCPToolRegistry
extends RefCounted

# Every bundled tool is registered explicitly so the plugin keeps working even
# when the automatic discovery below cannot run yet, for example right after a
# fresh copy into a project.
const PingTool := preload("res://addons/godot_mcp_android/scripts/tools/system/ping_tool.gd")
const ExecuteScriptTool := preload("res://addons/godot_mcp_android/scripts/tools/system/execute_script_tool.gd")
const GetSceneTreeTool := preload("res://addons/godot_mcp_android/scripts/tools/scene/get_scene_tree_tool.gd")
const GetSceneSummaryTool := preload("res://addons/godot_mcp_android/scripts/tools/scene/get_scene_summary_tool.gd")
const AddNodeTool := preload("res://addons/godot_mcp_android/scripts/tools/scene/add_node_tool.gd")
const SetNodePropertyTool := preload("res://addons/godot_mcp_android/scripts/tools/scene/set_node_property_tool.gd")
const GetNodePropertyTool := preload("res://addons/godot_mcp_android/scripts/tools/scene/get_node_property_tool.gd")
const RemoveNodeTool := preload("res://addons/godot_mcp_android/scripts/tools/scene/remove_node_tool.gd")
const SaveSceneTool := preload("res://addons/godot_mcp_android/scripts/tools/scene/save_scene_tool.gd")
const SetMaterialColorTool := preload("res://addons/godot_mcp_android/scripts/tools/scene/set_material_color_tool.gd")
const CreatePlatformOrFloorTool := preload("res://addons/godot_mcp_android/scripts/tools/scene/create_platform_or_floor_tool.gd")
const AttachScriptTool := preload("res://addons/godot_mcp_android/scripts/tools/scene/attach_script_tool.gd")
const GetProjectInfoTool := preload("res://addons/godot_mcp_android/scripts/tools/editor/get_project_info_tool.gd")
const ListFilesTool := preload("res://addons/godot_mcp_android/scripts/tools/filesystem/list_files_tool.gd")
const ReadFileTool := preload("res://addons/godot_mcp_android/scripts/tools/filesystem/read_file_tool.gd")
const WriteFileTool := preload("res://addons/godot_mcp_android/scripts/tools/filesystem/write_file_tool.gd")
const EditFileTool := preload("res://addons/godot_mcp_android/scripts/tools/filesystem/edit_file_tool.gd")
const GrepTool := preload("res://addons/godot_mcp_android/scripts/tools/filesystem/grep_tool.gd")
const ScanFilesystemTool := preload("res://addons/godot_mcp_android/scripts/tools/diagnostics/scan_filesystem_tool.gd")
const GetResourceUidTool := preload("res://addons/godot_mcp_android/scripts/tools/diagnostics/get_resource_uid_tool.gd")
const ValidateResourceTool := preload("res://addons/godot_mcp_android/scripts/tools/diagnostics/validate_resource_tool.gd")
const GetEditorLogTool := preload("res://addons/godot_mcp_android/scripts/tools/diagnostics/get_editor_log_tool.gd")

## The base class is preloaded by path so the registry never depends on the
## global script class cache being up to date.
const MCPToolBase := preload("res://addons/godot_mcp_android/scripts/protocol/mcp_tool.gd")

## Folder that is scanned for additional tools.
const TOOLS_ROOT := "res://addons/godot_mcp_android/scripts/tools"

var _tools: Dictionary = {}
var _tool_order: Array[String] = []
var _registered_paths: Array[String] = []


func _init(editor_interface: EditorInterface) -> void:
	register(PingTool.new(editor_interface))
	register(ExecuteScriptTool.new(editor_interface))
	register(GetSceneTreeTool.new(editor_interface))
	register(GetSceneSummaryTool.new(editor_interface))
	register(AddNodeTool.new(editor_interface))
	register(SetNodePropertyTool.new(editor_interface))
	register(GetNodePropertyTool.new(editor_interface))
	register(RemoveNodeTool.new(editor_interface))
	register(SaveSceneTool.new(editor_interface))
	register(SetMaterialColorTool.new(editor_interface))
	register(CreatePlatformOrFloorTool.new(editor_interface))
	register(AttachScriptTool.new(editor_interface))
	register(GetProjectInfoTool.new(editor_interface))
	register(ListFilesTool.new(editor_interface))
	register(ReadFileTool.new(editor_interface))
	register(WriteFileTool.new(editor_interface))
	register(EditFileTool.new(editor_interface))
	register(GrepTool.new(editor_interface))
	register(ScanFilesystemTool.new(editor_interface))
	register(GetResourceUidTool.new(editor_interface))
	register(ValidateResourceTool.new(editor_interface))
	register(GetEditorLogTool.new(editor_interface))

	_discover_tools(editor_interface)


## Registers a tool. Tools with a name that is already taken replace the
## previous entry but keep their position in the tool list.
func register(tool: MCPToolBase) -> void:
	var tool_name := tool.get_name()
	if tool_name == "":
		push_warning("Godot MCP Android: ignoring a tool without a name")
		return

	if not _tools.has(tool_name):
		_tool_order.append(tool_name)
	_tools[tool_name] = tool


## Picks up every *_tool.gd file below [constant TOOLS_ROOT].
##
## This is the auto registration path: dropping a new tool script into the
## tools folder is enough to expose it over MCP, no registry change needed.
## The explicit registrations above always win, so a broken extra script can
## never take a bundled tool down.
func _discover_tools(editor_interface: EditorInterface) -> void:
	var scripts := _collect_tool_scripts(TOOLS_ROOT)
	scripts.sort()

	for path in scripts:
		if _registered_paths.has(path):
			continue
		_registered_paths.append(path)

		var script: Script = load(path)
		if script == null:
			push_warning("Godot MCP Android: could not load tool script %s" % path)
			continue
		if not script.can_instantiate():
			continue

		var instance: Variant = script.new(editor_interface)
		if instance == null or not (instance is MCPToolBase):
			continue

		var tool: MCPToolBase = instance
		var tool_name := tool.get_name()
		if tool_name == "" or _tools.has(tool_name):
			continue

		register(tool)


func _collect_tool_scripts(dir_path: String) -> Array:
	var found: Array = []
	var dir := DirAccess.open(dir_path)
	if dir == null:
		return found

	dir.list_dir_begin()
	var name := dir.get_next()
	while name != "":
		if name != "." and name != "..":
			var child_path := dir_path.path_join(name)
			if dir.current_is_dir():
				found.append_array(_collect_tool_scripts(child_path))
			elif name.ends_with("_tool.gd"):
				found.append(child_path)
		name = dir.get_next()
	dir.list_dir_end()
	return found


func has_tool(name: String) -> bool:
	return _tools.has(name)


func get_tool(name: String) -> MCPToolBase:
	return _tools.get(name)


func list_tool_names() -> Array:
	return _tool_order.duplicate()


func list_tool_definitions() -> Array:
	var definitions: Array = []
	for tool_name in _tool_order:
		var tool := _tools.get(tool_name)
		if tool == null:
			continue
		definitions.append(tool.get_definition())
	return definitions
