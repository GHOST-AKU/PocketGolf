import SwiftUI
import UIKit
import PocketGolfSteps

@MainActor
struct StepWallet: View {
    @EnvironmentObject private var game: Game
    @Environment(\.openURL) private var openURL
    @State private var selection: StepSource?
    private var source: StepSource? { game.balance?.source }
    private var viewSource: StepSource {
        if let selection { return selection }
        if let source { return source }
        return StepSource.phone.available || !StepSource.healthKit.available ? .phone : .healthKit
    }
    private var connects: Bool { viewSource != source }

    var body: some View {
        VStack(spacing:5) {
            PageHeading(text:"步数余额",close:game.close)
            ScrollView(showsIndicators:false) {
                VStack(alignment:.leading,spacing:18) {
                    wallet
                    HStack {
                        Stat(title:"今天入账",value:(game.balance?.earnedToday ?? 0).formatted())
                        Stat(title:"今天已用",value:(game.balance?.spentToday ?? 0).formatted())
                        Stat(title:"上次同步",value:lastSync)
                    }
                    Divider()
                    sourceChoices
                    if let message = game.stepMessage, !game.stepBusy {
                        Text(message).font(.subheadline.weight(.medium)).foregroundStyle(PG.blue)
                    }
                    if game.wallet == nil {
                        Text("钱包暂时无法打开。可以返回球道，选择辅助移动。")
                            .foregroundStyle(PG.muted)
                    } else {
                        ActionBar(title:actionTitle,symbol:connects ? "arrow.right" : "arrow.clockwise") {
                            if connects { game.refreshSteps(choosing:viewSource) }
                            else { game.refreshSteps() }
                        }.disabled(!viewSource.available || game.stepBusy)
                    }
                    HStack {
                        if source != nil {
                            Button("停止同步") {
                                game.stopSteps()
                            }.disabled(game.stepBusy).frame(minHeight:44)
                        }
                        Spacer()
                        Button("系统设置") {
                            if let settings = URL(string:UIApplication.openSettingsURLString) { openURL(settings) }
                        }.frame(minHeight:44)
                    }.foregroundStyle(PG.blue).font(.subheadline.weight(.medium))
                    Text("步数只保存在这台 iPhone 上。停止同步后余额仍在，系统授权可在“设置”或“健康”中撤销。无需定位或后台运行，未授权也能辅助移动。")
                        .font(.footnote).foregroundStyle(PG.muted).lineSpacing(3)
                }
                .padding(.vertical,7)
            }
        }.padding(.horizontal,21).background(PG.paper.ignoresSafeArea())
    }

    private var lastSync: String {
        guard let read = game.balance?.lastRead else { return "—" }
        return Calendar.current.isDateInToday(read) ? read.formatted(date:.omitted,time:.shortened)
            : read.formatted(.dateTime.month().day())
    }
    private var actionTitle: String {
        if game.stepBusy { return "正在同步…" }
        if !viewSource.available { return "此来源暂不可用" }
        if !connects { return "同步今日步数" }
        return source == nil ? "同意并读取今日步数" : "切换到\(viewSource.title)"
    }
    private var wallet: some View {
        VStack(alignment:.leading,spacing:7) {
            HStack {
                Text("当前可用").font(.subheadline.weight(.semibold))
                Spacer()
                Image(systemName:"figure.walk").font(.title2)
            }
            Metric(value:game.available.formatted(),unit:"步",size:82)
            if let need = game.round.walk?.price {
                let fill = min(1,Double(game.available)/Double(max(1,need)))
                GeometryReader { geo in
                    ZStack(alignment:.leading) {
                        Capsule().fill(PG.ink.opacity(0.12))
                        Capsule().fill(PG.ink).frame(width:geo.size.width*fill)
                    }
                }.frame(height:7)
                Text("这段需要 \(need) 步 · " + (fill < 1 ? "还差 \(Int64(need)-game.available) 步" : "可以前往球位"))
                    .font(.subheadline)
            } else {
                Text("每步折合 0.65 米，余额跨天、跨局保留。").font(.footnote)
            }
        }.padding(21).frame(maxWidth:.infinity,alignment:.leading)
            .background(PG.lime,in:RoundedRectangle(cornerRadius:27,style:.continuous))
    }

    private var sourceChoices: some View {
        VStack(alignment:.leading,spacing:10) {
            Text("步数来源").font(.headline)
            HStack(spacing:5) {
                option(.phone)
                if StepSource.healthKit.available || source == .healthKit { option(.healthKit) }
            }
            Text(viewSource == .phone ?
                 "读取 iPhone 今天从午夜起记录的步数。打开游戏或主动同步时，只存入新增步数。" :
                 "只读“健康”里今天的步数合计，可包含已同步的 Apple Watch。两种来源不会叠加，也不会写入健康数据。")
                .font(.subheadline).lineSpacing(3)
            if connects && source != nil {
                Text("当天换来源只记新起点，后续超过已记最高值的步数才能入账。")
                    .font(.footnote).foregroundStyle(PG.muted)
            }
        }
    }

    private func option(_ choice: StepSource) -> some View {
        let selected = choice == viewSource
        return Button { selection = choice } label: {
            HStack(spacing:4) {
                if source == choice { Image(systemName:"checkmark").font(.footnote.bold()) }
                Text(choice.title).font(.subheadline.weight(.medium)).lineLimit(1).minimumScaleFactor(0.7)
            }
            .frame(maxWidth:.infinity,minHeight:47)
            .foregroundStyle(selected ? .white : PG.ink)
            .background(selected ? PG.blue : .white,in:Capsule())
        }.disabled(game.stepBusy).accessibilityAddTraits(selected ? .isSelected : [])
    }
}
