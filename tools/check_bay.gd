extends SceneTree

# Exercise the Android update path with a synthetic host in the desktop GL renderer.
var sample := PackedFloat32Array([0,.831,.556,.622,.783,0,74,-4.158,1.4,0,.04,.01288,.00595,.0015,.00056,-1,.59,.783,0,2.51])
var serial := 0
var shown := -1
var reports := 0

func sequence() -> int:
    return serial

func pose() -> PackedFloat32Array:
    return sample

func present(index: int) -> void:
    shown = index

func timing(median: int, p95: int, width: int) -> void:
    assert(p95 >= median and width > 0 and width <= 900)
    reports += 1

func _initialize() -> void:
    run.call_deferred()

func run() -> void:
    var game = load("res://bay.tscn").instantiate()
    game.bridge = self
    root.add_child(game)
    for hole in 18:
        sample[0] = hole
        serial += 1
        await process_frame
        await RenderingServer.frame_post_draw
        assert(shown == hole)
        for child in game.course.get_children():
            if child is MultiMeshInstance3D:
                var forest = child.multimesh
                assert(forest.instance_count > 0)
                assert(forest.get_instance_transform(0) != Transform3D.IDENTITY)
    for j in 65:
        sample[9] += .002
        serial += 1
        await process_frame
    assert(reports > 0)
    print("18 scenes, forest transforms, pose updates and draw timing OK")
    quit()
