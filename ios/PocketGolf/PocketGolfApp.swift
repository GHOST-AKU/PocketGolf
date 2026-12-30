import SwiftUI
import UIKit
import PocketGolfCore

@main
struct PocketGolfApp: App {
    var body: some Scene {
        WindowGroup {
            TeeOff()
                .preferredColorScheme(.light)
                .tint(PG.blue)
                .buttonStyle(.plain)
        }
    }
}

@MainActor
private struct TeeOff: View {
    @State private var loaded: Game?
    @State private var failed = false
    @State private var attempt = 0
    var body: some View {
        ZStack {
            PG.paper.ignoresSafeArea()
            if let loaded {
                RoundScreen(game:loaded).environmentObject(loaded)
            } else {
                VStack(spacing:20) {
                    Pennant().frame(width:104,height:104)
                    Text("Pocket Golf").font(.largeTitle.weight(.bold)).tracking(-1)
                    if failed {
                        Text("球场或本地球局暂时无法打开。请解锁 iPhone 后重试，已有记录会保留。")
                            .multilineTextAlignment(.center).foregroundStyle(PG.muted)
                        Button("重新打开") { attempt += 1 }.foregroundStyle(PG.blue).padding()
                    }
                }.padding(32)
            }
        }
        .task(id:attempt) {
            guard loaded == nil else { return }
            failed = false
            do {
                let load = try await LoadedGame.open()
                guard !Task.isCancelled else { return }
                let game = Game(load)
                await game.open()
                loaded = game
            } catch { failed = true }
        }
    }
}

@MainActor
private struct RoundScreen: View {
    @ObservedObject var game: Game
    @Environment(\.scenePhase) private var scene
    @Environment(\.accessibilityReduceMotion) private var reduced
    private var instrument: Bool { game.panel == .sensor || game.panel == .touch }
    private var onField: Bool { game.panel == .map || game.panel == .replay }

    var body: some View {
        ZStack {
            Field()
                .allowsHitTesting(onField)
                .accessibilityHidden(!onField)
            switch game.panel {
            case .map, .replay: EmptyView()
            case .sensor, .touch: Instrument(readings:game.readings)
            case .bag: ClubRoom()
            case .guide: CourseBook()
            case .steps: StepWallet()
            case .lesson: SwingLesson()
            case .pause: Scorecard()
            case .review: ShotReview()
            }
            if let hint = game.hint {
                VStack {
                    Text(hint).font(.subheadline.weight(.semibold)).multilineTextAlignment(.center)
                        .foregroundStyle(.white).padding(.horizontal,21).padding(.vertical,14)
                        .background(PG.ink.opacity(0.94),in:Capsule()).padding(.horizontal,16)
                    Spacer()
                }
                .padding(.top,54).allowsHitTesting(false)
            }
        }
        .foregroundStyle(PG.ink)
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
        .statusBarHidden(instrument || game.playing)
        .onAppear {
            game.systemReduced = reduced
            if scene != .active { game.onScene(scene) }
        }
        .onChange(of:scene) { game.onScene($0) }
        .onChange(of:reduced) { game.systemReduced = $0 }
        .onChange(of:game.hint) { message in
            if let message { UIAccessibility.post(notification:.announcement,argument:message) }
        }
    }
}
