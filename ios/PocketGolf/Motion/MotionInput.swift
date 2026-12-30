import Foundation
import CoreMotion
import PocketGolfCore

/// CMDeviceMotion is delivered serially. Only a reduced meter crosses over to
/// SwiftUI, never the raw frame stream. Cancelling invalidates queued callbacks.
@MainActor final class MotionInput {
    private let manager = CMMotionManager()
    private let worker: OperationQueue = {
        let q = OperationQueue()
        q.name = "PocketGolf.Motion"
        q.maxConcurrentOperationCount = 1
        q.qualityOfService = .userInteractive
        return q
    }()
    private var generation = 0
    private var timeout: Task<Void,Never>?
    var available: Bool { manager.isDeviceMotionAvailable }

    func stop() {
        generation &+= 1
        timeout?.cancel()
        timeout = nil
        manager.stopDeviceMotionUpdates()
        worker.cancelAllOperations()
    }

    func start(putt: Bool, left: Bool, practice: Bool, report: @escaping @MainActor (Meter) -> Void) {
        stop()
        let token = generation
        guard available else { report(Self.failure("此设备没有融合姿态数据，可使用触控")); return }
        let stream = Stream(putt:putt,left:left,practice:practice)
        manager.deviceMotionUpdateInterval = 0.01
        manager.startDeviceMotionUpdates(using:.xArbitraryZVertical,to:worker) { [weak self] data,error in
            guard let frame = stream.next(data,error:error) else { return }
            Task { @MainActor [weak self] in
                guard let self, self.generation == token else { return }
                report(frame)
            }
        }
        timeout = Task { [weak self] in
            do { try await Task.sleep(nanoseconds:23_000_000_000) } catch { return }
            guard let self, self.generation == token else { return }
            self.stop()
            report(Self.failure("暂时没有动作数据，请检查运动权限或改用触控"))
        }
    }

    nonisolated private static func failure(_ message: String) -> Meter {
        var meter = Meter()
        meter.phase = .rejected
        meter.reason = message
        return meter
    }

    private final class Stream: @unchecked Sendable {
        private var detector: SwingDetector
        private var transposed: Bool?
        private var last = 0.0
        private var phase: SwingPhase?
        private var done = false
        private let practice: Bool

        init(putt: Bool, left: Bool, practice: Bool) {
            self.practice = practice
            detector = SwingDetector(putt:putt,leftHanded:left,continuous:practice)
        }

        func next(_ data: CMDeviceMotion?, error: Error?) -> Meter? {
            if done { return nil }
            guard let data, error == nil else {
                done = true
                return MotionInput.failure("姿态传感器中断，可以点球重试或改用触控")
            }
            let a = data.attitude.quaternion, g = data.gravity
            let v = data.rotationRate, u = data.userAcceleration
            let q = Rotation(a.w,Vec(a.x,a.y,a.z))
            let conjugate = Rotation(q.w,q.v * -1)
            let down = Vec(g.x,g.y,g.z)
            // Align Apple's rotation convention to the device-to-reference
            // convention used by the detector. The reference Z is vertical.
            if transposed == nil {
                let z = q.rotate(down).z
                let other = conjugate.rotate(down).z
                if abs(z-other) > 0.005 { transposed = other < z }
            }
            let sample = MotionSample(time:data.timestamp,pose:transposed == true ? conjugate : q,
                                      gravity:down,rate:Vec(v.x,v.y,v.z),
                                      acceleration:9.80665*Vec(u.x,u.y,u.z).length)
            let meter = detector.feed(sample)
            done = meter.phase == .rejected || (meter.phase == .valid && !practice)
            guard meter.phase != phase || data.timestamp-last >= 1.0/45 || meter.result != nil else { return nil }
            last = data.timestamp
            phase = meter.phase
            return meter
        }
    }
}
