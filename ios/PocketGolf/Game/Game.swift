import Foundation
import SwiftUI
import PocketGolfCore
import PocketGolfSteps

enum Panel: Equatable { case map, pause, bag, guide, lesson, sensor, touch, replay, review, steps }

struct LoadedGame: Sendable {
    let course: Course
    let store: RoundStore
    let snapshot: RoundStore.Snapshot
    let wallet: StepAccount?
    static func open() async throws -> LoadedGame {
        let course = try Course.tideBay()
        let store = try RoundStore()
        let snapshot = try await store.open(course:course)
        return LoadedGame(course:course,store:store,snapshot:snapshot,wallet:try? StepAccount())
    }
}

// High-rate sampling invalidates just the dial, not the course underneath it.
@MainActor final class Readings: ObservableObject {
    @Published var meter = Meter()
    @Published var power = 0.0
    @Published var trace: [Double] = []
}

@MainActor final class Game: ObservableObject {
    let readings = Readings()
    let course: Course
    let store: RoundStore
    let wallet: StepAccount?
    let motion: MotionInput
    let feedback = Feedback()
    private let defaults = UserDefaults.standard
    var official: RoundStore.Snapshot
    @Published var round: Round
    @Published var panel = Panel.map
    @Published var club: Club
    @Published var aim = 0.0
    @Published var orbit = Orbit()
    @Published var lens: Lens { didSet { defaults.set(lens.rawValue,forKey:"lens") } }
    @Published var touch: Bool { didSet { defaults.set(touch,forKey:"touch") } }
    @Published var left: Bool { didSet { defaults.set(left,forKey:"left") } }
    @Published var reduced: Bool { didSet { defaults.set(reduced,forKey:"reduced") } }
    @Published var sound: Bool {
        didSet {
            defaults.set(sound,forKey:"sound")
            feedback.sound = sound
            if !sound { feedback.stopAudio() }
        }
    }
    @Published var vibrate: Bool {
        didSet { defaults.set(vibrate,forKey:"vibrate"); feedback.vibrate = vibrate }
    }
    @Published var systemReduced = false
    var minimal: Bool { reduced || systemReduced }
    @Published var practice = false
    @Published var guideIndex: Int
    var meter: Meter { get { readings.meter } set { readings.meter = newValue } }
    var power: Double { get { readings.power } set { readings.power = newValue } }
    @Published var reps = 0
    @Published var lastDrill: Shot?
    @Published var showReadout = false
    var trace: [Double] { get { readings.trace } set { readings.trace = newValue } }
    @Published var forecast: Shot?
    @Published var flight: Flight?
    @Published var review: Flight?
    private(set) var latest: Flight?
    @Published var playing = false
    @Published var working = false
    @Published var hint: String?
    @Published var balance: StepBalance?
    @Published var stepBusy = false
    @Published var stepMessage: String?
    @Published var walkPlayback: Route?
    var stepTask: Task<Void,Never>?
    var replayTimer: Task<Void,Never>?
    var holdTimer: Task<Void,Never>?
    var routeTimer: Task<Void,Never>?
    private var previewTask: Task<Void,Never>?
    private var pendingPreview: ReferenceShot?
    private struct ReferenceShot: Sendable {
        let hole: Hole
        let position: Vec
        let club: Club
        let aim: Double
    }
    private var toastTask: Task<Void,Never>?
    var shotStart = 0.0
    var walkStart = 0.0
    var motionToken = 0
    var active = true
    var guideFromPause = false
    var lessonDrill = false
    var wasReview = false
    var hole: Hole { course.holes[round.holeIndex] }
    var position: Vec { round.ball }
    var distance: Double { (hole.cup-position).length }
    var lie: Lie { hole.lie(position) }
    var suggested: Club { Club.recommend(on:hole,at:position) }
    var available: Int64 { balance?.available ?? 0 }
    var canSwing: Bool { motion.available }
    var lessonKey: String { club == .putter ? "puttingLesson" : "swingLesson" }
    var locked: Bool { working || playing || walkPlayback != nil }
    private static func slot(_ round: Round) -> String {
        [round.id.uuidString,String(round.holeIndex),String(round.strokes)].joined(separator:".")
    }
    private var clubKey: String { Self.slot(round) }

    init(_ load: LoadedGame) {
        let input = MotionInput()
        motion = input
        course = load.course
        store = load.store
        official = load.snapshot
        wallet = load.wallet
        let r = load.snapshot.active
        round = r
        guideIndex = r.holeIndex
        let d = UserDefaults.standard
        let current = load.course.holes[r.holeIndex]
        let saved = d.string(forKey:"clubSlot") == Self.slot(r)
        club = saved ? Club(rawValue:d.string(forKey:"club") ?? "") ?? .chip :
            Club.recommend(on:current,at:r.ball)
        lens = Lens(rawValue:d.string(forKey:"lens") ?? "") ?? .cinema
        left = d.bool(forKey:"left")
        reduced = d.bool(forKey:"reduced")
        sound = d.object(forKey:"sound") as? Bool ?? true
        vibrate = d.object(forKey:"vibrate") as? Bool ?? true
        touch = d.bool(forKey:"touch") || !input.available
        feedback.vibrate = vibrate
        feedback.sound = sound
    }

    func open() async {
        if let wallet { balance = await wallet.balance() }
        await recoverPayment()
        refreshSteps()
        refreshForecast()
    }

    func notify(_ message: String) {
        toastTask?.cancel()
        hint = message
        toastTask = Task { [weak self] in
            do { try await Task.sleep(nanoseconds:3_600_000_000) } catch { return }
            self?.hint = nil
        }
    }

    func onScene(_ phase: ScenePhase) {
        active = phase == .active
        if active {
            if round.walk?.method == .paying && !working { Task { await self.recoverPayment() } }
            refreshSteps()
            return
        }
        if panel == .sensor || panel == .touch { cancelSwing() }
        if phase == .background {
            stepTask?.cancel()
            if playing { finishFlight(silent:true) }
            routeTimer?.cancel()
            walkPlayback = nil
            feedback.stopAudio()
        }
    }

    func show(_ next: Panel) {
        guard !locked else { return }
        if next == .guide { guideIndex = round.holeIndex; guideFromPause = panel == .pause }
        if next == .lesson { lessonDrill = false }
        if next == .steps { refreshSteps() }
        panel = next
    }

    func close() {
        if panel == .sensor || panel == .touch { cancelSwing(); return }
        if panel == .review { practice = false }
        panel = panel == .guide && guideFromPause ? .pause : .map
    }

    func select(_ club: Club) {
        guard round.stage == .playing, !locked else { return }
        self.club = club
        forecast = nil
        if !round.single {
            defaults.set(club.rawValue,forKey:"club")
            defaults.set(clubKey,forKey:"clubSlot")
        }
        hint = nil
        panel = .map
        feedback.tap()
        refreshForecast()
    }

    func setLens(_ selection: Lens) {
        lens = selection
        feedback.tap()
        guard panel == .map else { return }
        withAnimation(minimal ? nil : .easeInOut(duration:0.60)) {
            if selection == .plan { orbit = Orbit() }
            else if selection == .garden { orbit = Orbit(tilt:1,yaw: -0.61,pitch:1.02) }
            else if selection == .side { orbit = Orbit(tilt:1,yaw: -.pi/2,pitch:1.27) }
            else if selection == .tee { orbit = Orbit(tilt:1,yaw:0,pitch:1.19) }
        }
    }

    func setTilt(_ on: Bool) {
        guard !locked, panel == .map, round.stage != .won else { return }
        withAnimation(minimal ? nil : .easeInOut(duration:0.64)) {
            if on { orbit = Orbit(tilt:1,yaw:orbit.yaw,zoom:1,pitch:orbit.pitch) }
            else { orbit = Orbit() }
        }
        feedback.tap()
    }

    func changeAim(_ value: Double) {
        guard panel == .map, round.stage == .playing, !locked else { return }
        aim = bounded(value,-1.25,1.25)
        refreshForecast()
    }

    /// Keep one simulation in progress and one pending angle. A continuous
    /// drag still gets new landing points without queuing every finger event.
    func refreshForecast() {
        guard round.stage == .playing else {
            pendingPreview = nil
            forecast = nil
            return
        }
        pendingPreview = ReferenceShot(hole:hole,position:position,club:club,aim:aim)
        guard previewTask == nil else { return }
        previewTask = Task { [weak self] in
            guard let self else { return }
            defer { self.previewTask = nil }
            while let request = self.pendingPreview {
                self.pendingPreview = nil
                let result = await Task.detached(priority:.userInitiated) {
                    Simulation.shoot(on:request.hole,from:request.position,club:request.club,
                                     aim:request.aim,strike:.touch(power:request.club.reference))
                }.value
                if self.round.stage == .playing, self.hole.id == request.hole.id,
                   self.position == request.position, self.club == request.club {
                    self.forecast = result
                }
                if self.pendingPreview != nil {
                    try? await Task.sleep(nanoseconds:12_000_000)
                }
            }
        }
    }

    func persist(_ next: Round) async throws {
        if next.single { round = next; return }
        let saved = try await store.save(next,revision:official.revision)
        official = saved
        round = saved.active
    }

    private func load(_ next: Round) {
        cancelSwing()
        round = next
        aim = 0
        orbit = Orbit()
        practice = false
        review = nil
        latest = nil
        forecast = nil
        hint = nil
        let saved = !next.single && defaults.string(forKey:"clubSlot") == clubKey
        club = saved ? Club(rawValue:defaults.string(forKey:"club") ?? "") ?? suggested : suggested
        panel = .map
        refreshForecast()
    }

    func remember(_ replay: Flight) { latest = replay }

    func inspectLastShot() {
        guard !locked, let latest else { return }
        practice = false
        review = latest
        panel = .review
    }

    func startSingle(_ index: Int) {
        guard course.holes.indices.contains(index), !locked else { return }
        load(Round(course:course,singleHole:index))
    }

    func resumeOfficial() {
        guard !locked else { return }
        load(official.active)
    }

    func restart() {
        guard !locked else { return }
        if round.single { startSingle(round.holeIndex); return }
        working = true
        Task {
            defer { working = false }
            do {
                official = try await store.restart(course:course,revision:official.revision)
                load(official.active)
            } catch { notify("没能重新开局，原存档已保留") }
        }
    }

    func primary() {
        guard !locked, panel == .map else { return }
        switch round.stage {
        case .playing: prepare(practice:false)
        case .walking:
            if let cost = round.walk?.price, Int64(cost) <= available { travel(useBalance:true) }
            else { show(.steps) }
        case .arrived, .won:
            if round.closed { restart(); return }
            working = true
            Task {
                defer { working = false }
                do {
                    let wasHole = round.stage == .won
                    var next = round
                    try next.advance()
                    try await persist(next)
                    if wasHole { load(next) }
                    else {
                        orbit = Orbit()
                        aim = 0
                        club = suggested
                        refreshForecast()
                    }
                } catch { notify("暂时无法保存，请再试一次") }
            }
        }
    }
}
