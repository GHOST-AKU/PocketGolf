import SwiftUI
import PocketGolfCore

@MainActor
struct WalletAction: View {
    @EnvironmentObject private var game: Game
    private var walk: Walk? { game.round.walk }
    private var cost: Int { walk?.price ?? 0 }
    private var canPay: Bool { cost > 0 && Int64(cost) <= game.available }
    private var title: String {
        if walk?.method == .paying { return "恢复移动" }
        if canPay { return "用 \(cost) 步走到球位" }
        if cost == 0 { return "辅助移动到球位" }
        if game.balance?.source == nil { return "连接步数" }
        return "还差 \(Int64(cost)-game.available) 步 · 同步步数"
    }
    var body: some View {
        VStack(spacing:5) {
            if game.walkPlayback != nil {
                Text("正在前往球位").font(.headline).frame(height:104)
            } else {
                if let route = walk?.route {
                    Text("路线 \(PG.metres(route.metres)) m   /   余额 \(game.available.formatted()) 步")
                } else {
                    Text("没有可步行的路线，本段可免费移动")
                }
                ActionBar(title:title,symbol:"figure.walk",fill:canPay ? PG.blue : PG.ink) {
                    if walk?.method == .paying || canPay { game.travel(useBalance:true) }
                    else if cost == 0 { game.travel(useBalance:false) }
                    else { game.show(.steps) }
                }
                if cost > 0 && walk?.method != .paying {
                    Button("辅助移动 · 不扣步数") { game.travel(useBalance:false) }
                        .foregroundStyle(PG.blue).frame(minHeight:44)
                }
            }
        }
        .font(.subheadline.weight(.medium)).lineLimit(1).minimumScaleFactor(0.69)
        .disabled(game.locked).padding(.bottom,3)
    }
}

/// Ripples expand from the flag once on arrival. The screen
/// stays green until an explicit tap so it also works as a glanceable cue.
@MainActor
struct Completion: View {
    @EnvironmentObject private var game: Game
    @State private var revealed = false
    private var won: Bool { game.round.stage == .won }
    private var single: Bool { game.round.single }
    private var finale: Bool { !single && game.round.closed }
    private var heading: String {
        if !won { return "已到球位" }
        if game.round.strokes == 1 { return "一杆进洞" }
        switch game.round.strokes-game.hole.par {
        case ...(-3): return "信天翁"
        case -2: return "老鹰球"
        case -1: return "小鸟球"
        case 0: return "标准杆"
        case 1: return "柏忌"
        case 2: return "双柏忌"
        default: return "完成本洞"
        }
    }
    private var next: String {
        if !won { return "准备第 \(game.round.strokes+1) 杆" }
        if single { return "再打一次" }
        if finale { return "开始新一轮" }
        let h = game.course.holes[game.round.holeIndex+1]
        return "下一洞   \(PG.number(h.index))  \(h.title)"
    }
    var body: some View {
        GeometryReader { geo in
            let side = min(geo.size.height*0.405,geo.size.width*0.86)
            ZStack {
                (won ? PG.lime : PG.green).ignoresSafeArea()
                VStack(alignment:.leading,spacing:4) {
                    HStack {
                        Text(single ? "单洞练习" : (finale ? "潮汐湾  /  全场完成" : "潮汐湾"))
                            .font(.title2.weight(.medium))
                        Spacer()
                        OrbButton(symbol:"pause.fill",label:"记分卡",background:.white.opacity(0.52)) {
                            game.show(.pause)
                        }
                    }
                    Text("\(PG.number(game.hole.index))  \(game.hole.title)   /   PAR \(game.hole.par)")
                        .font(.headline.weight(.medium))
                    Spacer()
                    ZStack {
                        ForEach(1...5,id:\.self) { n in
                            Circle().stroke(PG.ink.opacity(0.18),lineWidth:1)
                                .scaleEffect(0.3+CGFloat(n)*(revealed ? 0.17 : 0.026))
                        }
                        if won {
                            Pennant().frame(width:side*0.89,height:side*0.89).offset(x:-side*0.032)
                        } else {
                            BallArt().frame(width:side*0.42,height:side*0.42)
                        }
                    }.frame(width:side,height:side)
                        .frame(maxWidth:.infinity)
                        .allowsHitTesting(false)
                    Spacer()
                    Text(heading).font(.system(size:geo.size.width*0.148,weight:.semibold))
                        .tracking(-1).lineLimit(1).minimumScaleFactor(0.7)
                    summary.padding(.top,7)
                    Spacer()
                    ActionBar(title:next) { game.primary() }.disabled(game.locked)
                    if single {
                        HStack {
                            Button("另选球道") { game.show(.guide) }
                            Spacer()
                            Button("回到正赛") { game.resumeOfficial() }
                        }.font(.headline).frame(height:46)
                    }
                }.padding(.horizontal,23).padding(.vertical,10)
            }
        }
        .onAppear {
            withAnimation(game.minimal ? nil : .easeOut(duration:0.82)) { revealed = true }
        }
    }

    @ViewBuilder private var summary: some View {
        if won {
            HStack {
                Stat(title:"本洞",value:"\(game.round.strokes) 杆")
                Stat(title:finale ? "全场" : "累计",value:"\(game.round.total) 杆")
                Stat(title:"相对标准杆",value:PG.score(game.round.relative))
            }
        } else {
            HStack {
                Stat(title:"距洞",value:"\(PG.metres(game.distance)) m")
                Stat(title:"球位",value:game.lie.rawValue)
                Stat(title:"本段已用",value:"\(game.round.walks.last?.debit ?? 0) 步")
            }
        }
    }
}
