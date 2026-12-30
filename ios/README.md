# Pocket Golf · iPhone

打开 [PocketGolf.xcodeproj](PocketGolf.xcodeproj) 即可编辑。应用使用 SwiftUI，俯视图由 Core Graphics 绘制，立体球场由 Metal 渲染。最低系统为 iOS 16，界面为简体中文竖屏。球场、游戏规则、声音和两个本地 Swift Package 都在这个目录里。编译游戏无需启动 Android 工程、下载引擎或连接游戏服务器。

## 在 Mac 上打开

1. 使用支持目标 iPhone 系统的 Xcode，最低 Xcode 15。解压后保留整个 `ios` 目录的相对结构，打开 `ios/PocketGolf.xcodeproj`。
2. 选择 `PocketGolf` target 的 **Signing & Capabilities**，选择自己的 Team。默认 Bundle ID 是 `com.ghostaku.pocketgolf`。若 Team 无法注册这个标识，给本地调试版本指定自己可用的唯一标识。仓库不含证书或开发者账号。
3. 选择下表中的一个共享 Scheme，再选择连接的 iPhone。首次连接可能需要在设备上信任开发者并启用开发者模式。
4. 在 Xcode 中用 Product → Run 构建、签名并安装。模拟器可编辑界面和使用触控，体感、振动以及步数来源需要真机确认。

| Scheme | 步数来源 | 签名与权限 |
| --- | --- | --- |
| **Pocket Golf Motion** | iPhone 计步 | 无需 HealthKit capability，适合先在个人设备装机。 |
| **Pocket Golf** | iPhone 计步或 Apple 健康 | 签名配置须包含 HealthKit，仅读取步数。 |

两个方案使用同一个 target、桌面名和默认 Bundle ID。同一团队使用同一标识时在设备上互相覆盖。换标识会有新的数据容器。Motion 构建会禁用健康来源，不会擅自把之前选用的健康来源切成手机计步。

## 第一洞

- 点左上角进入 18 洞球道册，可看各洞的高差、打法和统一比例地图。拖动剖面查看发球台至旗杆直线上的地表和高差。点“练习第几洞”随时单独开洞，返回正赛会恢复原球位。
- 俯视时横拖瞄准，点偏角回正。捏合缩放，上滑或点 3D 进入立体视图。单指环绕、双指旋转，下滑或双击复位。右上角可以选电影、球后、追球、箱庭、侧看和俯视。飞行中切镜头只改变相机。
- 左下角打开球包。蓝线按所选球杆的参考力度计算，遇到碰撞或罚杆风险时改为红色。右下角试挥不计杆，也不扣步数。
- 点白球进入准备。首次体感挥杆和推杆各有镜像教学。双手握牢，保持舒服的起姿约 0.8 秒。变绿后转肩上杆，回摆穿过起点，继续送杆。推杆用双肩带动双臂小幅摆动。点体感页左上角可以显示采样频率和角速度曲线。
- 触控时拖动蓝圈对准白球，或点球对准。变绿后再向下拉，松手出杆。第二次轻点采用参考力度，推杆为 51%，其余球杆为 100%。拉动推杆时可查看预计滚动距离。
- 正赛在落球后显示路线和所需步数。每步折合 0.65 虚拟米，按路线总长向上取整。可使用已存步数，也可选辅助移动。抵达后点“准备第几杆”回到球道。暂停页可切换操作方式、惯用手和声音，也可查看记分卡。

## 代码入口

| 位置 | 负责内容 |
| --- | --- |
| [PocketGolf/PocketGolfApp.swift](PocketGolf/PocketGolfApp.swift) | 打开球场和本地球局、切换页面、处理前后台。 |
| [PocketGolf/Play](PocketGolf/Play) | 球道、仪表、教学、球包、步数、复盘和记分卡。 |
| [PocketGolf/Motion](PocketGolf/Motion) | 只在明确进入准备时开启 Core Motion，目标采样率 100 Hz。 |
| [PocketGolf/Game](PocketGolf/Game) | 击球确认、回放、步数结算、声音和触感。 |
| [PocketGolf/Rendering](PocketGolf/Rendering) | 共享地图投影、矢量绘制、Metal 缓冲与着色器。 |
| [PocketGolfCore](PocketGolfCore/Sources/PocketGolfCore) | 纯 Swift 球场、挥杆识别、物理、路线、相机、三维网格和本地球局。 |
| [PocketGolfSteps](PocketGolfSteps/Sources/PocketGolfSteps) | CMPedometer、HealthKit 和本机步数账本。 |

### 版本与单位

球场沿用 Android 0.10.3 的潮汐湾，18 洞、6205 米、标准杆 72。球场标识为 `tide-bay`，数据及击球算法版本均为 103。保存的是游戏自身的数据，Android 与 iOS 目前不互导进度。地图数据取自 Kotlin 球场，包括每座湖、树、建筑和高程参数。更改 Android 球场后，可在完整仓库根目录用 JDK 17 重新导出，纯 iOS 开发无需执行。

```sh
./gradlew :core:jar
java -cp "core/build/libs/core.jar:$KOTLIN_STDLIB" ios/Tools/ExportBay.java
```

`KOTLIN_STDLIB` 指向与工程匹配的 kotlin-stdlib JAR。导出物为 [TideBay.json](PocketGolfCore/Sources/PocketGolfCore/Resources/TideBay.json)。Swift 与 Kotlin 的算法分别维护，尚无两平台逐杆一致性的实机证据。

游戏坐标采用米，正 Y 指向旗杆，正 Z 向上。模拟以 120 Hz 固定步长计算飞行和滚动。出球只读取球杆、球位地表和动作。推杆从地面滚动开始，保留果岭上的近杯慢推辅助。以球心运动线段和半径 54 毫米的杯口判定入洞。手机估算动作参数，真实杆头速度、杆面角度和运动消耗均无法由这套模型直接测得。

### 步数、隐私和恢复

采用当前的步数余额玩法。主动选择后，前台从本地自然日开始读取单一来源的合计。只给超过已入账高水位的部分记账，当天换来源先建立基线。首次读到今天已有的步数可直接用于后续多杆。健康未返回数据时保留已有余额，不推断用户拒绝了授权。停止同步与撤销系统权限是两个独立操作。

球局和钱包存放在受保护、排除备份的 Application Support 目录下。一次击球在回放前保存。扣步前先记录本段移动的 ID，重启时按相同 ID 核对钱包收据，已付的移动不会再次扣款。最近 12 轮有击球的历史局保存在本机。没有后台计步、GPS、健康写权限、账号或云端同步。原始挥杆帧不入存档，卸载会移除本机数据。

### 交付状态

本次交付为源码。Linux 环境中用 Swift 6.0.3 的 Swift 5 模式编译了核心模块，解析了应用和步数模块 Swift 源码，并检查了两个包清单。未在 Xcode 编译或签名应用，未编译 Metal 着色器，未运行游戏或测试。iPhone 上的动作识别、镜头、帧率、权限和实际步数留给设备持有者验收。若要上架，需另行核实开发者团队的 HealthKit 能力和 Apple 对相关数据用途的要求。
