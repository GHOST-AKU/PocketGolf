extends SceneTree

# Run with the same Godot version as the Android library. Bake the exact
# vertices, normals and per-tree transforms from the Kotlin landscape.
func _init() -> void:
    # The headless dummy renderer drops all MultiMesh transforms when saving.
    if DisplayServer.get_name() == "headless":
        push_error("Bake with a real GL context (Xvfb + Mesa works)")
        quit(1)
        return
    var args := OS.get_cmdline_user_args()
    assert(args.size() == 1)
    var source := args[0]
    DirAccess.make_dir_recursive_absolute("res://bay")
    for i in 18:
        var path := source.path_join(str(i))
        var file := FileAccess.open(path + ".raw", FileAccess.READ)
        assert(file, path)
        var root := Node3D.new()
        root.name = "Course"
        while file.get_position() < file.get_length():
            var points := block(file).to_float32_array()
            var near := block(file).to_int32_array()
            var far := block(file).to_int32_array()
            var trees := block(file).to_float32_array()
            var data := unpack(points)
            if near.size() > 0:
                data[Mesh.ARRAY_INDEX] = near
                attach(root, "Terrain", data, trees)
                data[Mesh.ARRAY_INDEX] = far
                attach(root, "Overview", data, trees)
            else:
                attach(root, "Forest" if trees.size() else "Structures", data, trees)
        var scene := PackedScene.new()
        assert(scene.pack(root) == OK)
        var output := "res://bay/%d" % i
        assert(ResourceSaver.save(scene, output + ".scn", ResourceSaver.FLAG_COMPRESS) == OK)
        var image := FileAccess.open(output + ".turf", FileAccess.WRITE)
        image.store_buffer(FileAccess.get_file_as_bytes(path + ".png"))
        image.close()
        root.free()
        print("Baked ", i + 1)
    quit()

func block(file: FileAccess) -> PackedByteArray:
    var count := file.get_32()
    return file.get_buffer(count) if count > 0 else PackedByteArray()

func unpack(p: PackedFloat32Array) -> Array:
    var vertices := PackedVector3Array()
    var normals := PackedVector3Array()
    var colours := PackedColorArray()
    var uv := PackedVector2Array()
    for j in range(0, p.size(), 11):
        vertices.append(Vector3(p[j],p[j+1],p[j+2]))
        var normal := Vector3(p[j+3],p[j+4],p[j+5])
        normals.append(normal if normal.z > 0 else Vector3.BACK)
        colours.append(Color(p[j+6],p[j+7],p[j+8]))
        uv.append(Vector2(p[j+9],p[j+10]))
    var data := []
    data.resize(Mesh.ARRAY_MAX)
    data[Mesh.ARRAY_VERTEX] = vertices
    data[Mesh.ARRAY_NORMAL] = normals
    data[Mesh.ARRAY_COLOR] = colours
    data[Mesh.ARRAY_TEX_UV] = uv
    return data

func attach(root: Node3D, label: String, data: Array, trees: PackedFloat32Array) -> void:
    var mesh := ArrayMesh.new()
    mesh.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, data)
    var item: GeometryInstance3D
    if trees.is_empty():
        var obj := MeshInstance3D.new()
        obj.mesh = mesh
        item = obj
    else:
        var forest := MultiMesh.new()
        forest.transform_format = MultiMesh.TRANSFORM_3D
        forest.mesh = mesh
        forest.instance_count = trees.size() / 5
        for idx in forest.instance_count:
            var k := idx * 5
            var b := Basis.from_scale(Vector3(trees[k+3], trees[k+3], trees[k+4]))
            forest.set_instance_transform(idx, Transform3D(b, Vector3(trees[k],trees[k+1],trees[k+2])))
        var row := MultiMeshInstance3D.new()
        row.multimesh = forest
        item = row
    item.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
    item.custom_aabb = AABB(Vector3(-1024,-1024,-1024),Vector3.ONE*2048)
    item.name = label
    root.add_child(item,true)
    item.owner = root
