# 运动步数接入与使用边界

对应 [#7](https://github.com/GHOST-AKU/PocketGolf/issues/7)。本页记录 Android 0.10.5 的实现和平台条件。没有进行设备、账号或商店验收。

## 在这一版里

Android 通用包保留 Health Connect，增加无需 GMS 的手机计步器。打开步数页可预览来源，同意后才保存选定项并读取。已有用户沿用原来授权且成功同步过的 Health Connect。前台恢复、打开步数页、击球进入步行、主动刷新时同步。来源不可用时不替用户换源。停止同步后不再读数，在系统或运动健康应用中撤销授权。此前余额不受影响。没有任何来源时可单洞练习、使用辅助移动。

* 当地自然日窗口从当地午夜开始，跨区时同一天保持原窗口，下一天不早于上次同步。日期或时间回拨时暂停入账。只支持整日汇总的接口遇到重叠时先建立基线。
* Health Connect 只请求 READ_STEPS，用 COUNT_TOTAL 聚合整个时间窗口，不按手机和手表分组求和。日内只发超过高水位的部分。切换来源后先记录起点，切回也不能重复领取。读数下调、空结果和权限丢失不扣余额。重复或过期的回调由来源、选择版本和同步时间共同过滤。
* 手机计步器只读取一次 TYPE_STEP_COUNTER 和当次系统启动次数。首次、重启、跨日、权限中断或换源后的读数只作基线。监听在读到值、超时、离开前台时停止。手机没有全天保留计步记录的保证，因而无法补领首次读取前的步数。不能将开机以来的总数发到余额里。Android 10 及以上需要 ACTIVITY_RECOGNITION。
* 一个真实的零步会显示 0。尚无汇总、读取失败、未授权和服务不可用各有单独提示。游戏不读取位置、心率、原始步行记录或长期设备标识，不申请后台权限，不运行后台服务。余额和球局仅保存到本机，卸载或清除数据会一同删除。

参考 [Health Connect 可用性](https://developer.android.com/health-and-fitness/health-connect/availability)、[聚合数据](https://developer.android.com/health-and-fitness/health-connect/aggregate-data)、[Android 计步器](https://developer.android.com/develop/sensors-and-location/sensors/sensors_motion#sensors-motion-stepcounter)。

## 厂商渠道

通用 APK 不包含厂商 SDK、账户或密钥。可选构建使用同一个包名和账本，不能在未开通服务时向玩家显示不可完成的授权。以下选项是接入说明，不是已通过审核或真机验证的清单。

| 渠道 | 地区、账号和应用 | 接入状态与待确认条件 |
| --- | --- | --- |
| [小米端侧接入](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2332) | 文档限中国大陆、HyperOS 4.0 及以上并有 com.xiaomi.healthkit。需登录小米账号，同意运动健康隐私协议。 | 申请服务并登记包名、App ID 和签名，只申请 HEALTHKIT_STEPS_READ。已写独立渠道代码。未拿到合作 SDK、应用授权和游戏用途批复，尚需用实际 AAR 对齐授权结果、汇总字段和混淆规则。 |
| [华为 Android](https://developer.huawei.com/consumer/en/doc/hmscore-guides/apply-kitservice-0000001050071707) | 受[地区清单](https://developer.huawei.com/consumer/en/doc/hmscore-guides/countries_and_regions-0000001470884353)和开发者站点约束。需华为账号、HMS Core 和华为运动健康服务。 | 先申请账号服务，再提交场景、资质和 HEALTHKIT_STEP_READ。高级数据另有企业资质限制。已写 HMS Android 可选适配，缺平台授权和签名绑定。HarmonyOS NEXT 需独立原生实现，不能复用 Android AAR。 |
| [Samsung Health Data SDK](https://developer.samsung.com/health/data/faq.html) | Android 10 及以上，三星和非三星手机均需受支持的 Samsung Health。目标地区、账号登录和可穿戴设备同步条件仍须按发行市场确认。 | [分发须合作审批](https://developer.samsung.com/health/data/process.html)，登记包名和 SHA-256。未确认游戏用途获批。开发者模式不能用于分发。优先使用玩家已同步到 Health Connect 的汇总。 |
| [OPPO / 欢太](https://www.heythings-iot.com/health) | 公布了应用本地同步和云端合作方式。地区、欢太账号及伴侣应用最低版本尚无可依赖的公开承诺。 | 需申请合作与用户授权。优先询问本地只读步数、游戏用途和主体资质，没有集成非公开接口。 |
| [vivo 健康](https://developers.vivo.com/doc/d/bb71c60ceaf645b7af51a4365a5676bb) | 基于 vivo 账号授权，官方介绍为云端 API。地区、伴侣应用依赖和端侧接口需确认。 | [申请流程](https://developers.vivo.com/doc/d/fe1c4a7379334f508fcbc5345db88493)要求注册认证、资质及权限审核。游戏资格未确认。当前离线应用不内置 App Secret 或接入云端。 |
| [荣耀运动健康](https://developer.honor.com/cn/tg/page/tg2022110110100004) | 基于荣耀账号授权，公布了历史数据能力。支持地区、运动健康应用与穿戴设备最低要求待确认。 | 须向平台确认合作主体、聚合步数权限和游戏场景能否获批。没有把华为权限作为荣耀授权。 |

已获批的开发环境可以给 Gradle 传入下列参数。签名和凭据留在本机，仓库不保存 SDK 或账号资料。

* 小米使用 `-PstepPartner=xiaomi -PstepPartnerAppId=<XMS应用ID> -PmiHealthAar=<官方SDK绝对路径>`。按[接口定义](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2330)调用 readTodaySummation，读取[汇总步数](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2331)。仅该构建从 AAR 解析公开类型名。授权回调与数值访问器仍须按获批 SDK 版本确认。
* 华为使用 `-PstepPartner=huawei -PstepPartnerAppId=<华为应用ID>`。只向该构建添加 [HMS 依赖](https://developer.huawei.com/consumer/cn/doc/HMSCore-Guides/integrating-sdk-0000001050069724)。通过[平台授权](https://developer.huawei.com/consumer/en/doc/hmscore-guides/add-permissions-0000001050069726)后查询今日汇总。

## 小米运动健康申请准备

通用包的「手机计步器」来自 Android 系统，不需要小米开发者账号。它不能追溯首次读数之前的步数。要做到玩家午后首次打开游戏就能读取当天早上的记录，需要能返回日汇总的来源，且该来源必须已经记录或同步了这些步数。

优先考虑[端侧 SDK](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2332)。目前没有可用于此包的已获批 App ID 和正式 SDK。公开文档没有确认个人开发者或此类游戏一定能获得授权。申请前向小米确认主体资格、游戏用途、支持机型和正式发布条件。

1. 在小米开发者平台注册 Android 应用 Pocket Golf，包名为 `com.ghostaku.pocketgolf`。先申请小米账号服务，再申请小米运动健康服务。登记 XMS App ID 及实际安装包的签名证书指纹，测试和正式签名分别登记。
2. 仅申请[读步数](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2330) `HEALTHKIT_STEPS_READ`，对应 `com.xiaomi.steps.delta.read`。准备授权页、游戏步数页、消耗确认页、停止同步入口和隐私说明。以下文案可作申请用途说明。

   > 用户可主动选择将本人今日步数用于单人高尔夫游戏中的虚拟步行。在应用前台按需读取今日步数汇总，将新增步数记入本机余额。用户确认后才消耗余额，前往球位或下一洞发球台。余额可跨天使用，无现金价值，不参与广告、交易或排名。仅在本机保存步数汇总、同步状态、余额与游戏行程，不上传原始运动记录。玩家可以停止同步、撤销授权，或使用无授权的辅助移动。

3. 获取官方 SDK 后核对应用授权回调、混淆配置和 `readTodaySummation` 返回的[累计步数字段](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2331)。当前客户端指南要求中国大陆、HyperOS 4.0 及以上，设备具备 `com.xiaomi.healthkit`，实际以系统开放范围为准。玩家须登录小米账号、同意小米运动健康隐私协议，再授权本应用读取步数。
4. [服务端方案](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2333) 也要求开通服务和审批权限。线上读步数 scope_id 为 `200016`。按[接入 FAQ](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2381)，首次接入 OAuth 细粒度授权时，测试阶段仅白名单账号可授权，读取历史数据还需单独的历史权限。这些条件针对 OAuth，不能直接套到端侧当日汇总。该路径需要管理令牌、云同步和服务端数据，不在通用包中使用。

## iPhone

本仓库提供 iOS 15 起的本地 Swift Package，位于 `ios/PocketGolfSteps`。它是宿主接入代码，尚无 iPhone 游戏包。宿主只维护一个 StepAccount 实例。在玩家点选后调用 connect，进入前台或手动刷新时调用 refresh。离开前台时取消调用任务。扣款重试复用同一个 walkSessionId。停止同步调用 disconnect，系统授权在设置或健康中管理。

* 默认使用 [CMPedometer](https://developer.apple.com/documentation/coremotion/cmpedometer/querypedometerdata(from:to:withhandler:))，系统最多可提供近七天历史，本产品只取当日。添加 NSMotionUsageDescription，建议说明“读取今天的手机步数，用来前往下一处球位。也可免授权游玩。”
* 选择手表来源时启用 HealthKit capability 和 NSHealthShareUsageDescription，说明“只读健康中的步数合计，供你在球场步行使用。” 仅请求 [stepCount](https://developer.apple.com/documentation/healthkit/hkquantitytypeidentifier/stepcount) 读取权限，用 HKStatisticsQuery 取得系统累计值，不能将手机和手表另行相加。HealthKit 不披露读授权的具体拒绝状态，不把没有可读数据标成真实零步。
* 账本原子写入受文件保护的应用支持目录并排除备份。不需要后台投递、写权限或 iCloud。

## 发行前

[Google Play 健康权限政策](https://support.google.com/googleplay/android-developer/answer/12991134?hl=en)列出与运动挂钩的游戏用途，仍须提交健康应用声明、数据安全申报和可访问的隐私政策，按功能最小化权限。[Apple 审核指南 5.1.3](https://developer.apple.com/app-store/review/guidelines/)限制运动健康数据用途、披露与 iCloud 存储。上架前必须核实各平台是否接受以步行运动为核心的玩法、地区、资质和授权说明。未批准的平台保留免授权玩法。不得用于广告、画像或转售。

交由玩家验收的余额例子为首次 10,000 步，扣 1,200 后反复刷新仍为 8,800。当日总数增至 12,000 后余额 10,800，次日新增 2,000 后余额 12,800。此例针对按日汇总来源。实际步数准确性、离线重启、手表与手机混合记录以及跨时区行为仍需真机确认。
