extends Node3D

# Static geometry and tree instances live in the packed scenes. The host sends
# only a camera and hole number, with at most one outstanding update.
const SURFACE := preload("res://course.gdshader")
var bridge: Object
var course: Node3D
var active := -1
var layers: Array[ShaderMaterial] = []
var drawn := -1
var pending := false
var previous_us := 0
var gaps: Array[int] = []
var pixel_limit := 900
var smooth_windows := 0
var last_serial := -1

func layer() -> ShaderMaterial:
    var mat := ShaderMaterial.new()
    mat.shader = SURFACE
    layers.append(mat)
    return mat

func _ready() -> void:
    var sky := MeshInstance3D.new()
    var quad := QuadMesh.new()
    quad.size = Vector2(2,2)
    sky.mesh = quad
    sky.custom_aabb = AABB(Vector3(-2,-2,-4), Vector3(4,4,8))
    sky.material_override = layer()
    layers[0].set_shader_parameter("backdrop",true)
    add_child(sky)
    layer().set_shader_parameter("ground",true)
    layer()
    if OS.has_feature("android") or bridge != null:
        fit_viewport()
        get_viewport().size_changed.connect(fit_viewport)
        RenderingServer.frame_post_draw.connect(after_draw)
        if Engine.has_singleton("GolfHost"):
            bridge = Engine.get_singleton("GolfHost")
    else:
        set_process(false)
        demo()

func switch_hole(index: int) -> bool:
    var base := "res://bay/%d" % index
    var scene := load(base + ".scn") as PackedScene
    var atlas := Image.new()
    if not scene or atlas.load_png_from_buffer(FileAccess.get_file_as_bytes(base + ".turf")) != OK:
        return false
    atlas.generate_mipmaps()
    layers[1].set_shader_parameter("turf",ImageTexture.create_from_image(atlas))
    if course:
        course.free()
    course = scene.instantiate()
    for child in course.get_children():
        child.material_override = layers[1 if child.name in [&"Terrain",&"Overview"] else 2]
    add_child(course)
    active = index
    return true

func project(p: PackedFloat32Array) -> bool:
    if active != int(p[0]) and not switch_hole(int(p[0])):
        return false
    course.get_node("Terrain").visible = p[19] >= 1.12
    course.get_node("Overview").visible = p[19] < 1.12
    for mat in layers:
        mat.set_shader_parameter("axis",Vector4(p[1],p[2],p[3],p[4]))
        mat.set_shader_parameter("eye",Vector4(p[5],p[6],p[7],p[8]))
        mat.set_shader_parameter("anchor",Vector2(p[9],p[10]))
        mat.set_shader_parameter("lens",Vector4(p[11],p[12],p[13],p[14]))
        mat.set_shader_parameter("horizon",Vector4(p[15],p[16],p[17],p[18]))
    return true

func _process(_dt: float) -> void:
    if bridge == null:
        if not Engine.has_singleton("GolfHost"):
            return
        bridge = Engine.get_singleton("GolfHost")
    var serial: int = bridge.sequence()
    if serial == last_serial:
        return
    var p: PackedFloat32Array = bridge.pose()
    if p.size() != 20:
        return
    last_serial = serial
    if not project(p):
        bridge.present(-1)
        return
    pending = true

func fit_viewport() -> void:
    var vp := get_viewport()
    var width := maxf(1., vp.get_visible_rect().size.x)
    vp.scaling_3d_scale = minf(1., pixel_limit / width)

# Count only frames with a new pose. Exclude the gap between gestures. These
# are engine draw intervals, not Android display presentation timestamps.
func after_draw() -> void:
    if not pending:
        return
    pending = false
    var now := Time.get_ticks_usec()
    var gap := now - previous_us
    previous_us = now
    if drawn != active:
        drawn = active
        bridge.present(active)
        gaps.clear()
        return
    if gap > 250000:
        gaps.clear()
        return
    gaps.append(gap)
    if gaps.size() < 30:
        return
    gaps.sort()
    var median := gaps[15]
    var width := get_viewport().get_visible_rect().size.x
    bridge.timing(roundi(median * .001), roundi(gaps[28] * .001), mini(pixel_limit, roundi(width)))
    gaps.clear()
    # Prefer consistent frame times. Only restore detail after 120 fast frames.
    smooth_windows = smooth_windows + 1 if median < 19000 else 0
    var next := pixel_limit
    if median > 25000:
        next = maxi(600, pixel_limit - 150)
    elif smooth_windows >= 4:
        next = mini(900, pixel_limit + 150)
        smooth_windows = 0
    if next != pixel_limit:
        pixel_limit = next
        fit_viewport()

# Desktop inspection of the same resources using exported camera uniforms.
func demo() -> void:
    var args := OS.get_cmdline_user_args()
    if args.is_empty():
        project(PackedFloat32Array([5,.831,.556,.622,.783,0,74,-4.158,1.4,0,.04,.01288,.00595,.0015,.00056,-1,.59,.783,0,2.51]))
        return
    var folder := args[0]
    for index in 18:
        var file := folder.path_join("%d.txt" % index)
        var lines := FileAccess.get_file_as_string(file).strip_edges().split("\n") if FileAccess.file_exists(file) else PackedStringArray([".831 .556 .622 .783 0 110 0 1.4 0 .04 .005 .00231 .0006 .00056 -1 .59 .783 0 1"])
        for k in lines.size():
            var values := lines[k].split_floats(" ")
            values.insert(0, index)
            if not project(PackedFloat32Array(Array(values))):
                get_tree().quit(1)
                return
            await RenderingServer.frame_post_draw
            if FileAccess.file_exists(file):
                get_viewport().get_texture().get_image().save_png(folder.path_join("view-%d-%d.png" % [index,k]))
        print("COURSE ", index+1, " OK")
    get_tree().quit()
