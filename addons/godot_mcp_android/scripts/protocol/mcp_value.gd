@tool
class_name MCPValue
extends RefCounted

## Conversion helpers shared by every MCP tool.
##
## The MCP protocol transports JSON, so every value that reaches Godot arrives as
## a loosely typed JSON primitive (number, string, bool, array, object). Godot
## expects strongly typed Variants for most engine properties. This class
## bridges the two and reports precise errors instead of letting Object.set()
## fail silently inside the engine.
##
## Two entry points matter:
## [method convert_for_property] converts a JSON value for a specific target
## property, and [method to_json_safe] turns arbitrary engine Variants back
## into JSON-safe payloads so that tool responses never contain opaque
## strings such as "(1, 2, 3)".


# --- Result helpers ---------------------------------------------------------

static func _ok(value: Variant) -> Dictionary:
	return {"ok": true, "value": value, "error": ""}


static func _fail(message: String) -> Dictionary:
	return {"ok": false, "value": null, "error": message}


# --- JSON-safe serialisation ------------------------------------------------

## Converts an arbitrary Variant into a structure that JSON.stringify() can
## represent faithfully. Engine types such as Vector3 or Color are expanded
## into named fields so an agent can read them without guessing.
static func to_json_safe(value: Variant) -> Variant:
	if value == null:
		return null

	match typeof(value):
		TYPE_NIL, TYPE_BOOL, TYPE_INT, TYPE_FLOAT, TYPE_STRING:
			return value
		TYPE_STRING_NAME:
			return String(value)
		TYPE_VECTOR2:
			var v2: Vector2 = value
			return {"x": v2.x, "y": v2.y}
		TYPE_VECTOR2I:
			var v2i: Vector2i = value
			return {"x": v2i.x, "y": v2i.y}
		TYPE_VECTOR3:
			var v3: Vector3 = value
			return {"x": v3.x, "y": v3.y, "z": v3.z}
		TYPE_VECTOR3I:
			var v3i: Vector3i = value
			return {"x": v3i.x, "y": v3i.y, "z": v3i.z}
		TYPE_VECTOR4:
			var v4: Vector4 = value
			return {"x": v4.x, "y": v4.y, "z": v4.z, "w": v4.w}
		TYPE_VECTOR4I:
			var v4i: Vector4i = value
			return {"x": v4i.x, "y": v4i.y, "z": v4i.z, "w": v4i.w}
		TYPE_COLOR:
			var color: Color = value
			return {
				"r": color.r,
				"g": color.g,
				"b": color.b,
				"a": color.a,
				"hex": color.to_html(false),
			}
		TYPE_RECT2:
			var rect: Rect2 = value
			return {
				"position": to_json_safe(rect.position),
				"size": to_json_safe(rect.size),
			}
		TYPE_RECT2I:
			var recti: Rect2i = value
			return {
				"position": to_json_safe(recti.position),
				"size": to_json_safe(recti.size),
			}
		TYPE_PLANE:
			var plane: Plane = value
			return {
				"normal": to_json_safe(plane.normal),
				"d": plane.d,
			}
		TYPE_QUATERNION:
			var quat: Quaternion = value
			return {"x": quat.x, "y": quat.y, "z": quat.z, "w": quat.w}
		TYPE_AABB:
			var aabb: AABB = value
			return {
				"position": to_json_safe(aabb.position),
				"size": to_json_safe(aabb.size),
			}
		TYPE_BASIS:
			var basis: Basis = value
			return {
				"x": to_json_safe(basis.x),
				"y": to_json_safe(basis.y),
				"z": to_json_safe(basis.z),
			}
		TYPE_TRANSFORM2D:
			var t2d: Transform2D = value
			return {
				"origin": to_json_safe(t2d.origin),
				"rotation": t2d.get_rotation(),
				"scale": to_json_safe(t2d.get_scale()),
			}
		TYPE_TRANSFORM3D:
			var t3d: Transform3D = value
			return {
				"origin": to_json_safe(t3d.origin),
				"basis": to_json_safe(t3d.basis),
			}
		TYPE_NODE_PATH:
			return String(value)
		TYPE_ARRAY:
			var array_out: Array = []
			for item in value:
				array_out.append(to_json_safe(item))
			return array_out
		TYPE_PACKED_BYTE_ARRAY, TYPE_PACKED_INT32_ARRAY, TYPE_PACKED_INT64_ARRAY, \
		TYPE_PACKED_FLOAT32_ARRAY, TYPE_PACKED_FLOAT64_ARRAY, TYPE_PACKED_STRING_ARRAY, \
		TYPE_PACKED_VECTOR2_ARRAY, TYPE_PACKED_VECTOR3_ARRAY, TYPE_PACKED_COLOR_ARRAY:
			var packed_out: Array = []
			for item in value:
				packed_out.append(to_json_safe(item))
			return packed_out
		TYPE_DICTIONARY:
			var dict_out: Dictionary = {}
			for key in value:
				dict_out[str(key)] = to_json_safe(value[key])
			return dict_out
		TYPE_OBJECT:
			var object: Object = value
			if not is_instance_valid(object):
				return null
			if object is Resource:
				var resource: Resource = object
				return {
					"type": resource.get_class(),
					"resource_path": resource.resource_path,
				}
			if object is Node:
				var node: Node = object
				return {
					"type": node.get_class(),
					"name": String(node.name),
				}
			return {"type": object.get_class()}
		_:
			return str(value)


## Human readable name for a Variant type id.
static func type_name_of(type_id: int) -> String:
	match type_id:
		TYPE_NIL: return "null"
		TYPE_BOOL: return "bool"
		TYPE_INT: return "int"
		TYPE_FLOAT: return "float"
		TYPE_STRING: return "String"
		TYPE_STRING_NAME: return "StringName"
		TYPE_VECTOR2: return "Vector2"
		TYPE_VECTOR2I: return "Vector2i"
		TYPE_VECTOR3: return "Vector3"
		TYPE_VECTOR3I: return "Vector3i"
		TYPE_VECTOR4: return "Vector4"
		TYPE_VECTOR4I: return "Vector4i"
		TYPE_COLOR: return "Color"
		TYPE_RECT2: return "Rect2"
		TYPE_RECT2I: return "Rect2i"
		TYPE_PLANE: return "Plane"
		TYPE_QUATERNION: return "Quaternion"
		TYPE_AABB: return "AABB"
		TYPE_BASIS: return "Basis"
		TYPE_TRANSFORM2D: return "Transform2D"
		TYPE_TRANSFORM3D: return "Transform3D"
		TYPE_NODE_PATH: return "NodePath"
		TYPE_OBJECT: return "Object"
		TYPE_DICTIONARY: return "Dictionary"
		TYPE_ARRAY: return "Array"
	return "Variant"


## Best-effort, compact rendering of any Variant for error messages.
static func describe_value(value: Variant) -> String:
	if value == null:
		return "null"
	if typeof(value) == TYPE_STRING:
		return '"%s"' % String(value)
	if typeof(value) == TYPE_OBJECT:
		var object: Object = value
		if not is_instance_valid(object):
			return "<freed object>"
		if object is Resource:
			var resource: Resource = object
			if resource.resource_path != "":
				return "%s(%s)" % [resource.get_class(), resource.resource_path]
		return object.get_class()
	return str(value)


# --- Property introspection -------------------------------------------------

## Describes a property of any Object (Node or Resource) using its property list.
## Returns a dictionary with "found", "type", "class_name", "hint",
## "hint_string" and "usage" keys.
static func describe_property(owner_object: Object, property_name: String) -> Dictionary:
	var info := {
		"found": false,
		"name": property_name,
		"type": TYPE_NIL,
		"class_name": "",
		"hint": 0,
		"hint_string": "",
		"usage": 0,
	}
	if owner_object == null or not is_instance_valid(owner_object):
		return info

	for entry in owner_object.get_property_list():
		if String(entry.get("name", "")) != property_name:
			continue
		info["found"] = true
		info["type"] = int(entry.get("type", TYPE_NIL))
		info["class_name"] = String(entry.get("class_name", ""))
		info["hint"] = int(entry.get("hint", 0))
		info["hint_string"] = String(entry.get("hint_string", ""))
		info["usage"] = int(entry.get("usage", 0))
		return info

	return info


## Suggests property names that look similar to the requested one, so a failed
## set_node_property call can tell the agent what the real name is.
static func suggest_property_names(owner_object: Object, property_name: String, limit: int = 5) -> Array:
	var suggestions: Array = []
	if owner_object == null or not is_instance_valid(owner_object):
		return suggestions

	var wanted := property_name.strip_edges().to_lower()
	for entry in owner_object.get_property_list():
		var candidate := String(entry.get("name", ""))
		if candidate == "":
			continue
		if int(entry.get("usage", 0)) & PROPERTY_USAGE_CATEGORY:
			continue
		if int(entry.get("usage", 0)) & PROPERTY_USAGE_GROUP:
			continue
		var lowered := candidate.to_lower()
		if lowered == wanted:
			continue
		if lowered.contains(wanted) or wanted.contains(lowered):
			suggestions.append(candidate)
		elif _edit_distance(lowered, wanted) <= 2:
			suggestions.append(candidate)

	suggestions.sort()
	return suggestions.slice(0, maxi(0, limit))


static func _edit_distance(a: String, b: String) -> int:
	if a == b:
		return 0
	if a.length() == 0:
		return b.length()
	if b.length() == 0:
		return a.length()

	var previous := PackedInt32Array()
	previous.resize(b.length() + 1)
	for j in range(b.length() + 1):
		previous[j] = j

	for i in range(1, a.length() + 1):
		var current := PackedInt32Array()
		current.resize(b.length() + 1)
		current[0] = i
		for j in range(1, b.length() + 1):
			var cost := 0 if a[i - 1] == b[j - 1] else 1
			current[j] = mini(current[j - 1] + 1, mini(previous[j] + 1, previous[j - 1] + cost))
		previous = current

	return previous[b.length()]


# --- Scalar conversions -----------------------------------------------------

## Public helper: converts a loosely typed value into a float, or null
## when the value is not numeric.
static func to_number(value: Variant) -> Variant:
	return _to_float(value)


static func _to_float(value: Variant) -> Variant:
	match typeof(value):
		TYPE_INT, TYPE_FLOAT:
			return float(value)
		TYPE_BOOL:
			return 1.0 if bool(value) else 0.0
		TYPE_STRING:
			var text := String(value).strip_edges()
			if text.is_valid_float():
				return text.to_float()
	return null


static func _to_bool(value: Variant) -> Variant:
	match typeof(value):
		TYPE_BOOL:
			return bool(value)
		TYPE_INT, TYPE_FLOAT:
			return float(value) != 0.0
		TYPE_STRING:
			var text := String(value).strip_edges().to_lower()
			if text in ["true", "yes", "on", "1"]:
				return true
			if text in ["false", "no", "off", "0"]:
				return false
	return null


static func _to_int(value: Variant) -> Variant:
	match typeof(value):
		TYPE_INT:
			return int(value)
		TYPE_FLOAT:
			return int(value)
		TYPE_BOOL:
			return 1 if bool(value) else 0
		TYPE_STRING:
			var text := String(value).strip_edges()
			if text.is_valid_int():
				return text.to_int()
	return null


static func _to_string_value(value: Variant) -> String:
	match typeof(value):
		TYPE_STRING:
			return String(value)
		TYPE_STRING_NAME:
			return String(value)
		TYPE_NODE_PATH:
			return String(value)
		TYPE_BOOL:
			return "true" if bool(value) else "false"
		TYPE_INT, TYPE_FLOAT:
			return str(value)
	return str(value)


static func _numbers_from(value: Variant, expected: int) -> Array:
	var numbers: Array = []
	if typeof(value) == TYPE_ARRAY:
		for item in value:
			var number := _to_float(item)
			if number == null:
				return []
			numbers.append(number)
	elif typeof(value) == TYPE_DICTIONARY:
		var keys := ["x", "y", "z", "w"]
		for index in range(expected):
			if not value.has(keys[index]):
				return []
			var number := _to_float(value[keys[index]])
			if number == null:
				return []
			numbers.append(number)
	elif typeof(value) == TYPE_STRING:
		for part in String(value).split(",", true):
			var number := _to_float(part)
			if number == null:
				return []
			numbers.append(number)
	else:
		return []

	if numbers.size() < expected:
		return []
	return numbers


# --- Vector / quaternion / transform conversions ----------------------------

static func _convert_vector2(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_VECTOR2:
		return _ok(value)
	if typeof(value) == TYPE_VECTOR2I:
		var source: Vector2i = value
		return _ok(Vector2(source))
	var numbers := _numbers_from(value, 2)
	if numbers.is_empty():
		return _fail("expected a Vector2 such as [x, y], {\"x\": .., \"y\": ..} or \"x, y\"")
	return _ok(Vector2(numbers[0], numbers[1]))


static func _convert_vector2i(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_VECTOR2I:
		return _ok(value)
	var numbers := _numbers_from(value, 2)
	if numbers.is_empty():
		return _fail("expected a Vector2i such as [x, y]")
	return _ok(Vector2i(int(numbers[0]), int(numbers[1])))


static func _convert_vector3(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_VECTOR3:
		return _ok(value)
	if typeof(value) == TYPE_VECTOR3I:
		var source: Vector3i = value
		return _ok(Vector3(source))
	var numbers := _numbers_from(value, 3)
	if numbers.is_empty():
		return _fail("expected a Vector3 such as [x, y, z], {\"x\": .., \"y\": .., \"z\": ..} or \"x, y, z\"")
	return _ok(Vector3(numbers[0], numbers[1], numbers[2]))


static func _convert_vector3i(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_VECTOR3I:
		return _ok(value)
	var numbers := _numbers_from(value, 3)
	if numbers.is_empty():
		return _fail("expected a Vector3i such as [x, y, z]")
	return _ok(Vector3i(int(numbers[0]), int(numbers[1]), int(numbers[2])))


static func _convert_vector4(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_VECTOR4:
		return _ok(value)
	var numbers := _numbers_from(value, 4)
	if numbers.is_empty():
		return _fail("expected a Vector4 such as [x, y, z, w]")
	return _ok(Vector4(numbers[0], numbers[1], numbers[2], numbers[3]))


static func _convert_quaternion(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_QUATERNION:
		return _ok(value)
	var numbers := _numbers_from(value, 4)
	if numbers.is_empty():
		return _fail("expected a Quaternion such as [x, y, z, w]")
	return _ok(Quaternion(numbers[0], numbers[1], numbers[2], numbers[3]))


static func _convert_plane(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_PLANE:
		return _ok(value)
	var numbers := _numbers_from(value, 4)
	if numbers.is_empty():
		return _fail("expected a Plane such as [normal_x, normal_y, normal_z, d]")
	return _ok(Plane(Vector3(numbers[0], numbers[1], numbers[2]), numbers[3]))


static func _convert_rect2(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_RECT2:
		return _ok(value)
	var numbers := _numbers_from(value, 4)
	if numbers.is_empty():
		return _fail("expected a Rect2 such as [x, y, width, height]")
	return _ok(Rect2(numbers[0], numbers[1], numbers[2], numbers[3]))


static func _convert_basis(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_BASIS:
		return _ok(value)
	if typeof(value) == TYPE_ARRAY and (value as Array).size() == 3:
		var rows: Array = value
		var axes: Array = []
		for row in rows:
			if typeof(row) != TYPE_ARRAY or (row as Array).size() != 3:
				return _fail("expected a Basis as three [x, y, z] rows")
			var numbers := _numbers_from(row, 3)
			if numbers.is_empty():
				return _fail("expected a Basis as three [x, y, z] rows")
			axes.append(Vector3(numbers[0], numbers[1], numbers[2]))
		return _ok(Basis(axes[0], axes[1], axes[2]))
	return _fail("expected a Basis as three [x, y, z] rows")


static func _convert_transform3d(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_TRANSFORM3D:
		return _ok(value)
	if typeof(value) == TYPE_DICTIONARY:
		var origin := Vector3.ZERO
		if value.has("origin"):
			var converted_origin := _convert_vector3(value["origin"])
			if not converted_origin["ok"]:
				return _fail("transform origin: %s" % converted_origin["error"])
			origin = converted_origin["value"]
		var basis := Basis.IDENTITY
		if value.has("basis"):
			var converted_basis := _convert_basis(value["basis"])
			if not converted_basis["ok"]:
				return _fail("transform basis: %s" % converted_basis["error"])
			basis = converted_basis["value"]
		return _ok(Transform3D(basis, origin))
	if typeof(value) == TYPE_ARRAY and (value as Array).size() == 12:
		var numbers := _numbers_from(value, 12)
		if numbers.is_empty():
			return _fail("expected a Transform3D as 12 numbers")
		var basis := Basis(
			Vector3(numbers[0], numbers[1], numbers[2]),
			Vector3(numbers[3], numbers[4], numbers[5]),
			Vector3(numbers[6], numbers[7], numbers[8])
		)
		return _ok(Transform3D(basis, Vector3(numbers[9], numbers[10], numbers[11])))
	return _fail("expected a Transform3D such as {\"origin\": [x, y, z], \"basis\": [[..], [..], [..]]}")


static func _convert_transform2d(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_TRANSFORM2D:
		return _ok(value)
	if typeof(value) == TYPE_DICTIONARY:
		var origin := Vector2.ZERO
		if value.has("origin") or value.has("position"):
			var raw_origin: Variant = value["origin"] if value.has("origin") else value["position"]
			var converted_origin := _convert_vector2(raw_origin)
			if not converted_origin["ok"]:
				return _fail("transform origin: %s" % converted_origin["error"])
			origin = converted_origin["value"]
		return _ok(Transform2D(0.0, origin))
	return _fail("expected a Transform2D such as {\"origin\": [x, y]}")


static func _convert_color(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_COLOR:
		return _ok(value)
	if typeof(value) == TYPE_ARRAY:
		var items: Array = value
		if items.size() < 3 or items.size() > 4:
			return _fail("expected a Color as [r, g, b] or [r, g, b, a]")
		var channels: Array = []
		for item in items:
			var channel = _to_float(item)
			if channel == null:
				return _fail("color channels must be numbers")
			channels.append(channel)
		var alpha := 1.0
		if channels.size() == 4:
			alpha = channels[3]
		return _ok(Color(channels[0], channels[1], channels[2], alpha))
	if typeof(value) == TYPE_DICTIONARY:
		var channels := {"r": 0.0, "g": 0.0, "b": 0.0, "a": 1.0}
		for key in channels:
			if not value.has(key):
				continue
			var number := _to_float(value[key])
			if number == null:
				return _fail("color channel '%s' is not a number" % key)
			channels[key] = number
		return _ok(Color(channels["r"], channels["g"], channels["b"], channels["a"]))
	if typeof(value) == TYPE_STRING:
		var text := String(value).strip_edges()
		if text == "":
			return _fail("color string is empty")
		var hex := text
		if not hex.begins_with("#"):
			hex = "#" + hex
		if hex.length() != 7 and hex.length() != 9:
			return _fail("color string must look like #RRGGBB or #RRGGBBAA")
		var parsed := Color.html(hex)
		if parsed.a < 0.0:
			return _fail("invalid hex color '%s'" % text)
		return _ok(parsed)
	return _fail("expected a Color such as \"#ff8800\", [r, g, b] or {\"r\": .., \"g\": .., \"b\": ..}")


static func _convert_node_path(value: Variant) -> Dictionary:
	if typeof(value) == TYPE_NODE_PATH:
		return _ok(value)
	if typeof(value) == TYPE_STRING:
		return _ok(NodePath(String(value)))
	return _fail("expected a NodePath such as \"../Other/Node\"")


# --- Resource handling ------------------------------------------------------

## Builds a Resource from a JSON object specification.
## The specification may carry a "type" key (class name); without it the type
## is inferred for the common material case.
static func build_resource_from_spec(spec: Dictionary) -> Dictionary:
	var working := spec.duplicate(true)
	var class_hint := String(working.get("type", working.get("class_name", "")))
	working.erase("type")
	working.erase("class_name")

	if class_hint == "":
		class_hint = _guess_resource_class(working)
	if class_hint == "":
		return _fail("cannot infer a resource type from the specification; add a 'type' key such as \"StandardMaterial3D\"")

	if not ClassDB.class_exists(class_hint):
		return _fail("unknown resource class '%s'" % class_hint)
	if not ClassDB.can_instantiate(class_hint):
		return _fail("resource class '%s' cannot be instantiated" % class_hint)

	var instance: Variant = ClassDB.instantiate(class_hint)
	if instance == null or not (instance is Resource):
		return _fail("'%s' is not a Resource class" % class_hint)

	var resource: Resource = instance
	for key in working:
		var property_info := describe_property(resource, String(key))
		if not property_info["found"]:
			return _fail("'%s' has no property named '%s'" % [class_hint, key])
		var converted := convert_for_property(working[key], property_info)
		if not converted["ok"]:
			return _fail("property '%s' of %s: %s" % [key, class_hint, converted["error"]])
		resource.set(String(key), converted["value"])

	return _ok(resource)


static func _guess_resource_class(spec: Dictionary) -> String:
	var material_keys := ["albedo_color", "albedo_texture", "metallic", "roughness", "emission", "emission_energy_multiplier"]
	for key in material_keys:
		if spec.has(key):
			return "StandardMaterial3D"
	return ""


## Loads a resource from a project path and validates its type.
static func load_resource(path: String, expected_class: String = "") -> Dictionary:
	var resource_path := path.strip_edges()
	if resource_path == "":
		return _fail("resource path is empty")
	if not resource_path.begins_with("res://") and not resource_path.begins_with("uid://"):
		resource_path = "res://" + resource_path

	if not ResourceLoader.exists(resource_path):
		return _fail("resource not found: %s" % resource_path)

	var resource: Resource = ResourceLoader.load(resource_path, "", ResourceLoader.CACHE_MODE_REPLACE)
	if resource == null:
		return _fail("failed to load resource: %s" % resource_path)

	if expected_class != "" and not resource.is_class(expected_class):
		return _fail("resource %s is a %s, expected %s" % [resource_path, resource.get_class(), expected_class])

	return _ok(resource)


# --- Property aware conversion ----------------------------------------------

## Converts a JSON value into a Variant that can be assigned to the property
## described by [param info] (as produced by [method describe_property]).
## Returns {ok, value, error}.
static func convert_for_property(value: Variant, info: Dictionary) -> Dictionary:
	var target_type := int(info.get("type", TYPE_NIL))
	var target_class := String(info.get("class_name", ""))
	var hint_string := String(info.get("hint_string", ""))

	if target_type == TYPE_OBJECT:
		return _convert_object_value(value, target_class, hint_string)

	match target_type:
		TYPE_NIL:
			if typeof(value) == TYPE_DICTIONARY:
				var built := build_resource_from_spec(value)
				if built["ok"]:
					return built
			if typeof(value) == TYPE_ARRAY:
				var numbers := _numbers_from(value, 3)
				if numbers.size() == 3:
					return _ok(Vector3(numbers[0], numbers[1], numbers[2]))
			return _ok(value)
		TYPE_BOOL:
			var as_bool := _to_bool(value)
			if as_bool == null:
				return _fail("expected a bool, got %s" % describe_value(value))
			return _ok(as_bool)
		TYPE_INT:
			var as_int := _to_int(value)
			if as_int == null:
				return _fail("expected an int, got %s" % describe_value(value))
			return _ok(as_int)
		TYPE_FLOAT:
			var as_float := _to_float(value)
			if as_float == null:
				return _fail("expected a float, got %s" % describe_value(value))
			return _ok(as_float)
		TYPE_STRING, TYPE_STRING_NAME:
			return _ok(_to_string_value(value))
		TYPE_VECTOR2:
			return _convert_vector2(value)
		TYPE_VECTOR2I:
			return _convert_vector2i(value)
		TYPE_VECTOR3:
			return _convert_vector3(value)
		TYPE_VECTOR3I:
			return _convert_vector3i(value)
		TYPE_VECTOR4:
			return _convert_vector4(value)
		TYPE_QUATERNION:
			return _convert_quaternion(value)
		TYPE_PLANE:
			return _convert_plane(value)
		TYPE_RECT2, TYPE_RECT2I:
			return _convert_rect2(value)
		TYPE_BASIS:
			return _convert_basis(value)
		TYPE_TRANSFORM3D:
			return _convert_transform3d(value)
		TYPE_TRANSFORM2D:
			return _convert_transform2d(value)
		TYPE_COLOR:
			return _convert_color(value)
		TYPE_NODE_PATH:
			return _convert_node_path(value)
		TYPE_ARRAY:
			if typeof(value) == TYPE_ARRAY:
				return _ok(value)
			return _fail("expected an array, got %s" % describe_value(value))
		TYPE_DICTIONARY:
			if typeof(value) == TYPE_DICTIONARY:
				return _ok(value)
			return _fail("expected an object, got %s" % describe_value(value))
		TYPE_PACKED_BYTE_ARRAY, TYPE_PACKED_INT32_ARRAY, TYPE_PACKED_INT64_ARRAY, \
		TYPE_PACKED_FLOAT32_ARRAY, TYPE_PACKED_FLOAT64_ARRAY, TYPE_PACKED_STRING_ARRAY, \
		TYPE_PACKED_VECTOR2_ARRAY, TYPE_PACKED_VECTOR3_ARRAY, TYPE_PACKED_COLOR_ARRAY:
			return _convert_packed_array(value, target_type)

	return _fail("property type %s cannot be assigned from JSON" % type_name_of(target_type))


static func _convert_packed_array(value: Variant, target_type: int) -> Dictionary:
	if typeof(value) != TYPE_ARRAY:
		return _fail("expected an array for %s, got %s" % [type_name_of(target_type), describe_value(value)])

	var items: Array = value
	match target_type:
		TYPE_PACKED_STRING_ARRAY:
			var out_str := PackedStringArray()
			for item in items:
				out_str.append(_to_string_value(item))
			return _ok(out_str)
		TYPE_PACKED_BYTE_ARRAY:
			var out_bytes := PackedByteArray()
			for item in items:
				var b := _to_int(item)
				if b == null:
					return _fail("expected integer entries for PackedByteArray")
				out_bytes.append(clampi(int(b), 0, 255))
			return _ok(out_bytes)
		TYPE_PACKED_INT32_ARRAY:
			var out_i32 := PackedInt32Array()
			for item in items:
				var n := _to_int(item)
				if n == null:
					return _fail("expected integer entries for PackedInt32Array")
				out_i32.append(int(n))
			return _ok(out_i32)
		TYPE_PACKED_INT64_ARRAY:
			var out_i64 := PackedInt64Array()
			for item in items:
				var n := _to_int(item)
				if n == null:
					return _fail("expected integer entries for PackedInt64Array")
				out_i64.append(int(n))
			return _ok(out_i64)
		TYPE_PACKED_FLOAT64_ARRAY:
			var out_f64 := PackedFloat64Array()
			for item in items:
				var f := _to_float(item)
				if f == null:
					return _fail("expected numeric entries for PackedFloat64Array")
				out_f64.append(float(f))
			return _ok(out_f64)
		TYPE_PACKED_VECTOR2_ARRAY:
			var out_v2 := PackedVector2Array()
			for item in items:
				var converted := _convert_vector2(item)
				if not converted["ok"]:
					return _fail("PackedVector2Array entry: %s" % converted["error"])
				out_v2.append(converted["value"])
			return _ok(out_v2)
		TYPE_PACKED_VECTOR3_ARRAY:
			var out_v3 := PackedVector3Array()
			for item in items:
				var converted := _convert_vector3(item)
				if not converted["ok"]:
					return _fail("PackedVector3Array entry: %s" % converted["error"])
				out_v3.append(converted["value"])
			return _ok(out_v3)
		TYPE_PACKED_COLOR_ARRAY:
			var out_col := PackedColorArray()
			for item in items:
				var converted := _convert_color(item)
				if not converted["ok"]:
					return _fail("PackedColorArray entry: %s" % converted["error"])
				out_col.append(converted["value"])
			return _ok(out_col)
		_:
			var out_f32 := PackedFloat32Array()
			for item in items:
				var f := _to_float(item)
				if f == null:
					return _fail("expected numeric entries for PackedFloat32Array")
				out_f32.append(float(f))
			return _ok(out_f32)


static func _convert_object_value(value: Variant, target_class: String, hint_string: String) -> Dictionary:
	if typeof(value) == TYPE_OBJECT and value != null:
		var object: Object = value
		if not is_instance_valid(object):
			return _fail("the supplied object is no longer valid")
		if target_class != "" and not object.is_class(target_class):
			var allowed := _class_allowed(object.get_class(), hint_string)
			if not allowed:
				return _fail("expected a %s, got %s" % [target_class, object.get_class()])
		return _ok(object)

	if typeof(value) == TYPE_STRING:
		return load_resource(String(value), target_class)

	if typeof(value) == TYPE_DICTIONARY:
		var built := build_resource_from_spec(value)
		if not built["ok"]:
			return _fail(built["error"])
		var resource: Resource = built["value"]
		if target_class != "" and not resource.is_class(target_class):
			var allowed := _class_allowed(resource.get_class(), hint_string)
			if not allowed:
				return _fail("expected a %s, got %s" % [target_class, resource.get_class()])
		return _ok(resource)

	return _fail("expected a %s, got %s" % [target_class if target_class != "" else "Resource", describe_value(value)])


static func _class_allowed(concrete_class: String, hint_string: String) -> bool:
	if hint_string == "":
		return false
	for candidate in hint_string.split(",", true):
		if candidate.strip_edges() == concrete_class:
			return true
	return false


# --- Comparison -------------------------------------------------------------

## Compares two values with a small floating point tolerance so that a write
## can be verified even when the engine normalises the stored value.
static func values_match(a: Variant, b: Variant) -> bool:
	if typeof(a) == TYPE_FLOAT or typeof(b) == TYPE_FLOAT:
		var fa := _to_float(a)
		var fb := _to_float(b)
		if fa == null or fb == null:
			return false
		return absf(fa - fb) <= 0.0001
	return to_json_safe(a) == to_json_safe(b)
