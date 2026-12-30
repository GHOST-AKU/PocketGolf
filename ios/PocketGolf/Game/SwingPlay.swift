import Foundation
import SwiftUI
import QuartzCore
import PocketGolfCore

extension Game {
    func prepare(practice drill: Bool) {
        guard round.stage == .playing, !locked else { return }
        practice = drill
        if !touch && canSwing && !UserDefaults.standard.bool(forKey:lessonKey) {
            lessonDrill = drill
            panel = .lesson
        } else { beginSwing() }
    }

    func finishLesson(asTouch: Bool) {
        guard panel == .lesson else { return }
        practice = lessonDrill
        touch = asTouch || !canSwing
        if !touch { UserDefaults.standard.set(true,forKey:lessonKey) }
        beginSwing()
    }

    func beginSwing() {
        guard !locked, active, round.stage == .playing else { return }
        motionToken &+= 1
        let token = motionToken
        holdTimer?.cancel()
        motion.stop()
        feedback.prepare()
        meter = Meter()
        power = 0
        hint = nil
        reps = 0
        lastDrill = nil
        trace.removeAll(keepingCapacity:true)
        if touch || !canSwing {
            touch = true
            panel = .touch
            meter.phase = .aligning
            meter.x = left ? 0.95 : -0.95
            meter.y = 0.32
            return
        }
        panel = .sensor
        motion.start(putt:club == .putter,left:left,practice:practice) { [weak self] reading in
            guard let self, self.panel == .sensor, self.motionToken == token else { return }
            self.receive(reading)
        }
    }

    private func receive(_ next: Meter) {
        let old = meter.phase
        meter = next
        if showReadout {
            if trace.count >= 132 { trace.removeFirst() }
            trace.append(next.rate)
        }
        if next.phase == .ready && (old == .still || old == .aligning) { feedback.ready() }
        if next.phase == .rejected {
            motion.stop()
            feedback.failed()
            if practice && reps > 0 { endDrill() }
            return
        }
        guard let strike = next.result else { return }
        if practice {
            reps += 1
            let iteration = reps, token = motionToken
            lastDrill = nil
            let h = hole, p = position, club = self.club, a = aim
            feedback.strike()
            Task {
                let result = await Task.detached(priority:.userInitiated) {
                    Simulation.shoot(on:h,from:p,club:club,aim:a,strike:strike)
                }.value
                guard token == motionToken, iteration == reps, panel == .sensor else { return }
                lastDrill = result
                if meter.phase == .rejected { endDrill() }
            }
        } else { score(strike) }
    }

    func endDrill() {
        guard practice, panel == .sensor, let shot = lastDrill else { return }
        motion.stop()
        motionToken &+= 1
        play(Flight(shot:shot,hole:hole),reviewing:true)
    }

    func cancelSwing() {
        motionToken &+= 1
        holdTimer?.cancel()
        holdTimer = nil
        motion.stop()
        power = 0
        practice = false
        panel = .map
    }

    func moveRing(x: Double, y: Double) {
        guard panel == .touch, meter.phase == .aligning, !locked else { return }
        meter.x = bounded(x,-1.4,1.4)
        meter.y = bounded(y,-1.4,1.4)
        if hypot(x,y) > 0.24 {
            holdTimer?.cancel()
            holdTimer = nil
            meter.progress = 0
        } else if holdTimer == nil {
            holdTimer = Task { [weak self] in
                for frame in 1...28 {
                    do { try await Task.sleep(nanoseconds:22_000_000) } catch { return }
                    self?.meter.progress = Double(frame)/28
                }
                guard let self, self.panel == .touch else { return }
                self.meter.phase = .ready
                self.meter.x = 0
                self.meter.y = 0
                self.feedback.ready()
                do { try await Task.sleep(nanoseconds:16_000_000_000) } catch { return }
                if self.panel == .touch { self.cancelSwing(); self.notify("已退出准备，点球重新开始") }
            }
        }
    }

    func pull(_ amount: Double) {
        guard panel == .touch && meter.phase == .ready else { return }
        power = bounded(amount)
    }

    func release(tap: Bool) {
        guard panel == .touch && meter.phase == .ready else { return }
        if !tap && power < 0.015 { power = 0; return }
        score(.touch(power:tap ? club.reference : power))
    }

    private func score(_ strike: Strike) {
        guard !locked, panel == .sensor || panel == .touch, round.stage == .playing else { return }
        // Close the detector before launching any asynchronous work. Queued
        // sensor samples and late touch releases cannot create a second event.
        working = true
        motionToken &+= 1
        motion.stop()
        holdTimer?.cancel()
        feedback.strike()
        let h = hole, selected = club, target = aim, r = round, drill = practice
        let id = UUID(), date = Date(), uptime = ProcessInfo.processInfo.systemUptime
        Task {
            let (replay,next) = await Task.detached(priority:.userInitiated) { [course,available] in
                let shot = Simulation.shoot(on:h,from:r.ball,club:selected,aim:target,strike:strike)
                let replay = Flight(shot:shot,hole:h)
                var save = r
                if !drill {
                    let receipt = r.confirm(shot,id:id,now:date,uptime:uptime)
                    do { try save.record(receipt,on:course,balance:available) }
                    catch { return (replay,Optional<Round>.none) }
                }
                return (replay,Optional(save))
            }.value
            do {
                guard let next else { throw GameError.stale }
                if !drill { try await persist(next) }
                working = false
                if active { play(replay,reviewing:drill) }
                else { panel = .map; refreshForecast() }
            } catch {
                working = false
                cancelSwing()
                notify("这一杆未能保存，球位没有改变")
            }
        }
    }

    func play(_ replay: Flight, reviewing: Bool) {
        wasReview = reviewing
        flight = replay
        shotStart = CACurrentMediaTime()
        playing = true
        panel = .replay
        let duration = replay.duration
        replayTimer?.cancel()
        replayTimer = Task { [weak self] in
            do { try await Task.sleep(nanoseconds:UInt64(duration*1e9)) } catch { return }
            self?.finishFlight()
        }
    }

    func finishFlight(silent: Bool = false) {
        guard let f = flight, playing else { return }
        replayTimer?.cancel()
        playing = false
        flight = nil
        review = f
        if !silent { feedback.finish(f.shot,strokes:practice ? 0 : round.strokes,par:hole.par) }
        if wasReview {
            panel = .review
            return
        }
        remember(f)
        panel = .map
        aim = 0
        orbit = Orbit()
        forecast = nil
        if round.stage == .walking { refreshSteps() }
        if round.stage == .playing {
            if f.shot.lie.penalty { notify(f.shot.description+"，从原球位重打") }
            if !f.shot.lie.penalty { club = suggested }
            refreshForecast()
        }
    }
}
