# 0.10.1 · Godot 球场渲染实验

主线通过 [PR #8](https://github.com/GHOST-AKU/PocketGolf/pull/8) 固定到 0.10.0。本分支验证在同一 Android 应用内使用 [Godot 4.7.2](https://godotengine.org/license/) 渲染主球场。安装时看清包名，原先地图测试版和主包各自保有独立的数据库。已进行中的 0.8 局保留旧坐标，地形可能已改变，比较不同版本时推荐使用单洞练习。

## 渲染分工

- Kotlin 继续运行物理、碰撞、挥杆识别、辅助、钱包、相机和回放时钟。切换机位只读同一条球路，贴地推杆和进杯特写保留俯视。0.9 的球后视角和跟随算法见 `ViewModes.kt`。
- 俯视使用 Android 矢量路径。主球场倾斜后由内嵌 Godot 渲染地形、树、建筑和海天。Compose 按相同投影在上层绘制球、旗、轨迹和文字。攻略页小窗仍使用原来的独立渲染器。
- 每洞预生成一份压缩场景和一幅地表图。Godot 只保留当前洞，使用 ArrayMesh 两档地形与 MultiMesh 树林。镜头改变时 Kotlin 只发布最新的 20 个浮点数，Godot 渲染线程按序号拉取，避免帧队列堆积。切洞时等首帧回报再显示。若初始化失败、载入失败或等待超过 8 秒，尝试原生渲染路径。
- 3D 内部渲染宽度初始上限 900 像素。每 30 个连续变化的绘制间隔评估一次，若中位值超过 25 ms，降低上限 150 像素，最低 600。连续四组低于 19 ms 才升一档。文字、球和二维地图不随之缩放。视口缩放的实际成本受设备驱动影响。
- Godot 场景和工具以同一版引擎生成。引擎许可证位于 `app/src/main/assets/godot-license.txt`。引入原生库和 18 份场景会增加包体与首次启动开销。

## 手机复测

长按左上角旗标打开调试层。先确认显示 Godot，再在第 6 洞连续转动箱庭，打同一杆比较球后、追球与电影。第 8 洞观察风车遮挡和撞击时球旗是否漂移，第 17 洞检查越过高脊的运镜。测试应用切到后台再返回、快速换洞和连续五次击球。

调试层显示最近一组有镜头更新的 Godot 绘制间隔，间隔超过 250 ms 重新采样。P95 表示该组第 95 百分位。数值包含主线程提交节奏，静止时保留上一组，不能代替屏幕实际呈现帧率。真机比较需固定型号、温度、刷新率和触控力度，并用 Perfetto 的 FrameTimeline 检查主窗口和 SurfaceView。桌面 Mesa 与 Robolectric 无法据此判断手机上的帧率提升。

以下命令切到原生渲染对照组，再恢复默认 Godot。先结束正在进行的单洞，强停会清除未保存的练习。

```sh
adb shell am start -S -n com.ghostaku.pocketgolf/.MainActivity --ez nativeRenderer true
adb shell am start -S -n com.ghostaku.pocketgolf/.MainActivity
```

## 更新地图资源

普通构建直接使用仓库内的场景。改变球道、地表或树木时，先导出 Kotlin 渲染数据，再在有 OpenGL 上下文的 Godot 中重新打包。Linux 可用 Xvfb 配合 Mesa。避免用 headless 模式生成场景，空渲染驱动无法保存实例变换。

```sh
export GOLF_BAKE="$PWD/app/build/bake"
./gradlew :app:testDebugUnitTest --tests '*BakeTest' --rerun
godot --path app/src/main/assets --audio-driver Dummy --script "$PWD/tools/bake_bay.gd" -- "$GOLF_BAKE"
godot --path app/src/main/assets --audio-driver Dummy --script "$PWD/tools/check_bay.gd"
```

导出全部机位的桌面检查图，共 18 × 6 张。每洞取首落时间的 55%，序号对应电影、球后、追球、箱庭、侧看、俯视。

```sh
export GOLF_GODOT_VIEWS="$PWD/app/build/godot-views"
./gradlew :app:testDebugUnitTest --tests '*DirectorTest' --rerun
godot --path app/src/main/assets --audio-driver Dummy --resolution 520x1126 -- "$GOLF_GODOT_VIEWS"
```
