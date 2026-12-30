import SwiftUI
import PocketGolfCore

@MainActor
struct ShotReview: View {
    @EnvironmentObject private var game: Game
    var body: some View {
        VStack(spacing:12) {
            PageHeading(text:game.practice ? "试挥复盘  /  不计杆" : "上一杆",close:game.close)
            if let replay = game.review {
                ScrollView(showsIndicators:false) {
                    report(replay)
                }
                HStack {
                    Button {
                        game.play(replay,reviewing:true)
                    } label: {
                        Label("回放",systemImage:"play.fill")
                            .font(.headline).frame(minWidth:89,minHeight:54).foregroundStyle(PG.blue)
                    }
                    if game.practice {
                        ActionBar(title:"再试一次",symbol:"arrow.clockwise") { game.prepare(practice:true) }
                    } else {
                        ActionBar(title:"回到球道",action:game.close)
                    }
                }
            }
        }
        .padding(.horizontal,21).padding(.bottom,7)
        .background(PG.paper.ignoresSafeArea())
    }

    private func report(_ replay: Flight) -> some View {
        let shot = replay.shot, launch = shot.launch
        return VStack(alignment:.leading,spacing:17) {
            HStack(alignment:.center) {
                Metric(value:PG.metres(shot.distance),unit:"m",size:72)
                Spacer()
                VStack(alignment:.trailing,spacing:6) {
                    Text(shot.club.profile.name)
                    Text(shot.description).foregroundStyle(shot.lie.penalty ? PG.coral : PG.blue)
                }.font(.headline).lineLimit(1).minimumScaleFactor(0.75)
            }
            ShotSection(flight:replay).frame(height:156)
            HStack {
                Stat(title:"飞行距离",value:"\(PG.metres(shot.carry)) m")
                Stat(title:"地面滚动",value:"\(PG.metres(shot.roll)) m")
                Stat(title:"出球速度",value:String(format:"%.1f m/s",launch.speed))
            }
            HStack {
                Stat(title:"发射角",value:degrees(launch.elevation))
                Stat(title:"偏角",value:degrees(launch.offset))
                Stat(title:"后旋",value:String(format:"%.0f rpm",launch.backspin))
            }
            Divider()
            switch shot.strike {
            case .touch(let power):
                Text("触控输入 · \(Int((power*100).rounded()))% 力度")
                    .font(.headline)
            case let .motion(hit,tempo):
                HStack {
                    Stat(title:"上杆幅度",value:degrees(hit.arc))
                    Stat(title:"下杆时间",value:String(format:"%.0f ms",hit.downMillis))
                    Stat(title:"触球角速度",value:String(format:"%.2f rad/s",hit.rate))
                }
                HStack {
                    Stat(title:"挥动方向",value:degrees(hit.path))
                    Stat(title:"手机扭转",value:degrees(hit.twist))
                    if !game.practice || game.reps <= 1 {
                        Stat(title:"上杆 / 下杆",value:String(format:"%.1f ∶ 1",tempo))
                    } else {
                        Stat(title:"连续试挥",value:"\(game.reps) 次")
                    }
                }
                Text(advice(shot,hit:hit)).font(.body).lineSpacing(3)
                Text("动作参数来自手机，球速、旋转和弹道为游戏估算。")
                    .font(.footnote).foregroundStyle(PG.muted)
            }
            if let obstacle = shot.impacts.first {
                Text("\(obstacle.label) · \(obstacle.kind.label)，速度从 \(PG.metres(obstacle.incomingSpeed)) 降至 \(PG.metres(obstacle.outgoingSpeed)) m/s。")
                    .font(.subheadline).foregroundStyle(PG.muted)
            }
        }.frame(maxWidth:.infinity,alignment:.leading).padding(.bottom,8)
    }

    private func degrees(_ rad: Double) -> String { String(format:"%.1f°",rad*180 / .pi) }
    private func advice(_ shot: Shot, hit: Contact) -> String {
        if shot.holed { return "这一杆进洞了。保持同样的回摆幅度和节奏，再试一次。" }
        if hit.miss > 0.15 { return "回摆偏离了起姿。试着让双手从准备时的位置经过，再向目标送出。" }
        if abs(hit.path-hit.twist) > 0.15 { return "触球前手机转动较多。试着让手腕和前臂一起转，观察下一杆的偏角。" }
        if shot.club == .putter { return "用双肩控制钟摆的幅度。球滚得太远时，缩短回摆，在同样的节奏下再试一次。" }
        if shot.launch.limited { return "这次已达到球杆的速度上限，可以放松一点，观察落点是否更集中。" }
        if shot.lie.penalty { return "先看蓝色瞄准线的终点。换短一号的杆或调整方向，给落地后的滚动留出位置。" }
        return "这次回摆已穿过起点。下一杆只改变上杆幅度，比较两次落点。"
    }
}
