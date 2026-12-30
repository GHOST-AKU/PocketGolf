import SwiftUI
import PocketGolfCore

@MainActor
struct Scorecard: View {
    @EnvironmentObject private var game: Game
    @State private var confirming = false
    @State private var history = 0
    private var displayed: Round {
        history == 0 ? game.round : game.official.recent[history-1]
    }

    var body: some View {
        VStack(spacing:9) {
            PageHeading(text:"记分卡",close:game.close)
            ScrollView(showsIndicators:false) {
                VStack(alignment:.leading,spacing:19) {
                    score
                    if history == 0 {
                        HStack {
                            Button { game.show(.guide) } label: {
                                Label("选择球道",systemImage:"map").frame(minHeight:44)
                            }
                            Spacer()
                            if game.latest != nil {
                                Button { game.inspectLastShot() } label: {
                                    Label("上一杆",systemImage:"play.circle").frame(minHeight:44)
                                }
                            }
                        }.font(.headline).foregroundStyle(PG.blue)
                    }
                    preferences
                    if game.round.single {
                        Button("返回正赛 · 第 \(game.official.active.holeIndex+1) 洞") {
                            game.resumeOfficial()
                        }.foregroundStyle(PG.blue).frame(minHeight:44)
                    }
                    Button(game.round.single ? "重打这洞" : "重新开局") {
                        if game.round.single || game.round.closed { game.restart() }
                        else { confirming = true }
                    }.foregroundStyle(PG.coral).frame(minHeight:44)
                        .disabled(game.round.walk?.method == .paying)
                }.padding(.top,7)
            }
            ActionBar(title:"继续",symbol:"play.fill",action:game.close)
                .padding(.bottom,6).disabled(game.working)
        }
        .padding(.horizontal,20)
        .background(PG.paper.ignoresSafeArea())
        .confirmationDialog("放弃当前正式局？",isPresented:$confirming,titleVisibility:.visible) {
            Button("从第一洞重新开始",role:.destructive) { game.restart() }
            Button("取消",role:.cancel) {}
        } message: {
            Text("目前成绩会作为未完成球局保留。重新开局不会退回或清空步数余额。")
        }
    }

    private var score: some View {
        VStack(alignment:.leading,spacing:14) {
            HStack {
                VStack(alignment:.leading,spacing:5) {
                    Text(history == 0 ? (displayed.single ? "单洞练习" : "当前球局") :
                            (displayed.completed == nil ? "未完成" : "已完成"))
                        .font(.headline)
                    Text(displayed.started.formatted(date:.abbreviated,time:.shortened))
                        .font(.caption).opacity(0.74)
                }
                Spacer()
                if !game.official.recent.isEmpty {
                    HStack(spacing:4) {
                        OrbButton(symbol:"chevron.left",label:"更早的球局",background:.white.opacity(0.42)) {
                            history += 1
                        }.disabled(history == game.official.recent.count)
                        OrbButton(symbol:"chevron.right",label:"更近的球局",background:.white.opacity(0.42)) {
                            history -= 1
                        }.disabled(history == 0)
                    }
                }
            }
            HStack {
                Stat(title:"合计",value:"\(displayed.total) 杆")
                Stat(title:"已完洞差",value:PG.score(displayed.relative))
                Stat(title:"已用步数",value:displayed.steps.formatted())
            }
            ForEach(0..<2,id:\.self) { row in
                HStack(spacing:3) {
                    ForEach(0..<9,id:\.self) { slot in
                        holeScore(row*9+slot)
                    }
                }
            }
            Text("已完成 \(displayed.scores.count) 洞  ·  罚杆 \(displayed.receipts.filter { $0.lie.penalty }.count)  ·  辅助 \(displayed.walks.filter { $0.method == .assisted }.count) 次")
                .font(.footnote.weight(.medium)).lineLimit(1).minimumScaleFactor(0.78)
        }
        .padding(17).background(PG.lime,in:RoundedRectangle(cornerRadius:25,style:.continuous))
    }

    private func holeScore(_ index: Int) -> some View {
        let entry = displayed.scores.first { $0.holeIndex == index }
        let playing = displayed.holeIndex == index && entry == nil
        let count = entry?.strokes ?? (playing ? displayed.strokes : 0)
        let value = count == 0 ? "–" : String(count)
        return VStack(spacing:4) {
            Text(PG.number(index)).font(.caption2.monospacedDigit()).opacity(0.76)
            Text(value).font(.system(size:16,weight:.medium))
                .foregroundStyle(playing ? Color.white : PG.ink)
                .frame(maxWidth:.infinity,minHeight:26)
                .background(playing ? PG.ink : Color.white.opacity(entry == nil ? 0.2 : 0.82),in:Capsule())
        }.lineLimit(1).minimumScaleFactor(0.64).accessibilityElement(children:.combine)
    }

    private var preferences: some View {
        VStack(alignment:.leading,spacing:12) {
            Text("挥杆方式").font(.headline)
            Picker("输入方式",selection:$game.touch) {
                Text("体感").tag(false)
                Text("触控").tag(true)
            }.pickerStyle(.segmented).disabled(!game.canSwing)
            if !game.canSwing {
                Text("设备没有可用的姿态数据，已切换到触控。").font(.footnote).foregroundStyle(PG.muted)
            }
            Picker("惯用手",selection:$game.left) {
                Text("右手").tag(false)
                Text("左手").tag(true)
            }.pickerStyle(.segmented)
            HStack(spacing:9) {
                preference("声音",symbol:game.sound ? "speaker.wave.2" : "speaker.slash",enabled:$game.sound)
                preference("振动",symbol:"waveform",enabled:$game.vibrate)
                preference("减弱动效",symbol:"camera.metering.center.weighted",enabled:$game.reduced)
            }
            if game.systemReduced {
                Text("正在使用系统的减弱动态效果设置。").font(.footnote).foregroundStyle(PG.muted)
            }
        }
    }

    private func preference(_ name: String, symbol: String, enabled: Binding<Bool>) -> some View {
        let on = enabled.wrappedValue
        return Button { enabled.wrappedValue.toggle() } label: {
            VStack(spacing:7) {
                Image(systemName:symbol).font(.title3)
                Text(name).font(.footnote.weight(.medium))
            }
            .foregroundStyle(on ? .white : PG.muted).frame(maxWidth:.infinity,minHeight:71)
            .background(on ? PG.ink : Color.white,in:RoundedRectangle(cornerRadius:19,style:.continuous))
        }.accessibilityValue(on ? "已开启" : "已关闭")
    }
}
