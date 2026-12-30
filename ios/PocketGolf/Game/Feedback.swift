import UIKit
import AVFoundation
import PocketGolfCore

@MainActor final class Feedback {
    private var players: [String:AVAudioPlayer] = [:]
    private let contact = UIImpactFeedbackGenerator(style:.rigid)
    private let soft = UIImpactFeedbackGenerator(style:.soft)
    private let notice = UINotificationFeedbackGenerator()
    var vibrate = true
    var sound = true

    func prepare() {
        guard vibrate else { return }
        contact.prepare()
        soft.prepare()
        notice.prepare()
    }

    func ready() {
        if vibrate { notice.notificationOccurred(.success) }
    }
    func strike() {
        if vibrate { contact.impactOccurred(intensity:0.92) }
    }
    func tap() {
        if vibrate { soft.impactOccurred(intensity:0.76) }
    }
    func failed() {
        if vibrate { notice.notificationOccurred(.warning) }
    }
    func stopAudio() { for player in players.values { player.stop() } }

    func finish(_ shot: Shot, strokes: Int, par: Int) {
        if shot.holed { ready() } else if shot.lie.penalty { failed() } else { tap() }
        guard sound else { return }
        let cue: String
        if shot.holed { cue = strokes == 1 ? "ace" : (strokes < par ? "birdie" : "plunk") }
        else if shot.cup == .lipOut { cue = "lip" }
        else { return }
        if players[cue] == nil, let url = Bundle.main.url(forResource:cue,withExtension:"m4a") {
            players[cue] = try? AVAudioPlayer(contentsOf:url)
        }
        players[cue]?.currentTime = 0
        players[cue]?.play()
    }
}
