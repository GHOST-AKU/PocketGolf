# Pocket Golf

Android 原生单洞原型。打开就是 30 米教学洞，离线运行，无需登录、定位或 Google 服务。支持 Android 8.0 及以上手机，中文竖屏。

![球场、对准、准备和步行四个全屏状态](docs/preview.jpg)

预览为 Android 界面测试渲染，使用合成姿态与计步事件。画面采用统一的左对齐数字、平涂球道和钴蓝方向提示，对准和到达时整屏变绿。

## 打一洞

1. 左右滑动瞄准，轻触白球确认周围安全。首次体感使用需完成三次校准，每次点球后握稳，依箭头轻转手机，让两个圆环重合。
2. 屏幕变绿后，双手握牢手机，向惯用手一侧轻转身体再转回来。坐稳也可以，不要甩手机、用力扭腕或模拟完整挥杆。示范不计入杆数。校准后再点一次白球开始第一杆。
3. 落地后按需授予身体活动权限，收起手机，按自己的路线安全步行。地图显示的是虚拟球位，与现实方向无关。每步推进 0.65 米。到达后停稳再点球，果岭使用更小幅度的推杆。
4. 暂停页可以切换左右手、体感或触控，控制声音、振动和动效。没有所需传感器时自动使用触控。拖动白球对准，等到屏幕变绿再向下拉、松开。也可点白球自动对准，再点一次击球。辅助移动不增加步数。

## 构建与检查

需要 JDK 17、Android SDK 35 和 Build Tools 35.0.0。配置 `ANDROID_HOME` 或 `local.properties` 后运行：

```sh
./gradlew :core:test :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Robolectric 首次需要下载 Android 15 框架。已缓存时可追加 `-Drobolectric.dependency.dir=/path/to/sdk-jars`。界面测试输出到 `app/build/screens/`。可用以下命令导出传感器合成测试的无声演示，步行时间经过压缩：

```sh
export GOLF_FRAMES="$PWD/app/build/motion-frames"
./gradlew :app:testDebugUnitTest --tests '*motionToCup*' --rerun
ffmpeg -framerate 25 -i "$GOLF_FRAMES/%d.jpg" -c:v libx264 -pix_fmt yuv420p -movflags +faststart demo.mp4
```

## 范围与限制

- 只包含一个无风、无障碍的短洞，自动切换挖起杆与推杆。球场外围水面和沙地是景观。手势只控制游戏，不代表真实球杆测量。
- Room 保存当前球局，下一洞替换本洞。原始动作样本不落盘。校准参数及偏好仅保存在本地。
- 仅在明确开始的步行段使用计步服务，首选累计计步器，缺失时使用单步检测。暂停、进程被杀和重启可能造成缺步。重新注册时重建基准，不补算未观测的区间。
- 调试版长按左上角标志查看采样信息。真机验收请参阅 [测试手册](docs/DEVICE_TEST.zh-CN.md) 和 [验收目标](docs/TESTING.md)。
