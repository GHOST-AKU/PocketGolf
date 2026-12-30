import Foundation

/// Device-to-reference quaternion, device-frame gravity and angular speed,
/// acceleration in m/s². Seconds come from the monotonic motion clock.
public struct MotionSample: Sendable {
    public let time: Double
    public let pose: Rotation
    public let gravity, rate: Vec
    public let acceleration: Double
    public init(time: Double, pose: Rotation, gravity: Vec, rate: Vec, acceleration: Double) {
        self.time = time
        self.pose = pose
        self.gravity = gravity
        self.rate = rate
        self.acceleration = acceleration
    }
}

public enum SwingPhase: Sendable {
    case still, aligning, ready, back, down, impact, follow, valid, rejected
}

public struct Meter: Sendable {
    public var phase: SwingPhase = .still
    public var x = 0.0, y = 0.0, progress = 0.0, hz = 0.0, rate = 0.0
    public var result: Strike?
    public var reason: String?
    public init() {}
}

/// One detector per explicit arming window. A regular stroke latches exactly
/// once. Practice may reuse the same address on subsequent return passes.
public struct SwingDetector: Sendable {
    private let putt, continuous: Bool
    private let hand, minArc, minSpeed: Double
    private var meter = Meter()
    private var start = -1.0, stable = -1.0, armed = 0.0, back = 0.0, top = 0.0, impact = 0.0
    private var origin = Rotation(), previousPose = Rotation()
    private var shaft = Vec(0,-1), previousHead = Vec(0,-1)
    private var bias = Vec(), filtered = Vec(), outbound = Vec(), axis = Vec()
    private var span = 0.0, through = 0.0, previousTime = 0.0
    private var tiltTravel = 0.0, sweepTravel = 0.0
    private var frames = 0, rising = 0
    private var contact: Contact?
    private var recent: [(time: Double, speed: Vec, dt: Double)] = []
    private var contactVelocity = Vec()
    private var weight = 0.0

    public init(putt: Bool, leftHanded: Bool, continuous: Bool = false) {
        self.putt = putt
        self.continuous = continuous
        hand = leftHanded ? -1 : 1
        minArc = putt ? 0.024 : 0.080
        minSpeed = putt ? 0.065 : 0.14
    }

    private mutating func reject(_ reason: String) -> Meter {
        meter.reason = reason
        meter.phase = .rejected
        return meter
    }

    private mutating func observe(_ v: Vec, _ dt: Double, _ proximity: Double) {
        let w = dt*bounded(proximity)
        contactVelocity += v*w
        weight += w
    }

    private mutating func takeAway(_ time: Double, _ radial: Vec) {
        back = time
        rising = 0
        span = 0
        axis = radial.unit
        tiltTravel = 0
        sweepTravel = 0
        recent.removeAll(keepingCapacity:true)
        contactVelocity = Vec()
        weight = 0
        contact = nil
        meter.phase = .back
    }

    public mutating func feed(_ s: MotionSample) -> Meter {
        if meter.phase == .valid && continuous {
            back = 0
            span = 0
            armed = s.time
            meter.result = nil
            meter.phase = .ready
        }
        if meter.phase == .valid || meter.phase == .rejected { return meter }
        let t = s.time
        guard s.rate.finite, s.pose.w.isFinite, s.pose.v.finite, s.gravity.finite, s.acceleration.isFinite,
              t.isFinite, s.gravity.length > 0.5 else { return reject("未取得稳定的重力方向，点球重试") }
        if start < 0 { start = t; origin = s.pose; shaft = s.gravity.unit }
        let dt = frames == 0 ? 0.01 : t-previousTime
        if !(0.00001...0.08).contains(dt) { return reject("动作采样中断，请重新准备") }
        if s.acceleration > 80 { return reject("检测到异常冲击，握稳后重试") }
        if t-start > 22 { return reject("准备时间已结束，点球重试") }
        let hz = t > start ? Double(frames)/(t-start) : 0
        frames += 1
        let cutoff = 12 + 14*bounded((s.rate.length-1.5)/4)
        filtered += (s.rate-bias-filtered)*(1-exp(-2*Double.pi*cutoff*dt))
        let q = origin.relative(to:s.pose)
        let head = q.rotate(shaft)
        meter.hz = hz
        meter.rate = filtered.length
        let lastTime = previousTime
        previousTime = t

        if meter.phase == .still || meter.phase == .aligning {
            if filtered.length >= 0.21 || s.acceleration >= 1.6 || q.w < 0.998 {
                stable = -1
                origin = s.pose
                shaft = s.gravity.unit
                meter.phase = .still
                meter.progress = 0
                meter.x = 0
                meter.y = 0
                return meter
            }
            if stable < 0 { stable = t; origin = s.pose }
            bias += (s.rate-bias)*0.04
            let f = bounded((t-stable)/0.8)
            meter.phase = f < 0.32 ? .still : .aligning
            meter.progress = f
            meter.x = (head.x-shaft.x)*5-hand*0.68*(1-f)
            meter.y = ((head.z-shaft.z)+(head.y-shaft.y))*5
            if f >= 1 {
                if hz < 24.5 { return reject("采样频率不足，可改用触控") }
                origin = s.pose
                shaft = s.gravity.unit
                previousHead = shaft
                previousPose = Rotation()
                armed = t
                meter.phase = .ready
                meter.x = 0
                meter.y = 0
            }
            return meter
        }

        if back == 0 && t-armed > 12 { return reject("转肩上杆时，让手机随前臂一起转动") }
        if back != 0 && t-back > 4 {
            return reject(meter.phase == .back ? "已经上杆，让双手摆回身前" : "经过起点后，继续摆向目标")
        }
        let lastHead = previousHead, lastPose = previousPose
        previousHead = head
        previousPose = q
        let vertical = head.dot(shaft)
        let radial = head-shaft*vertical
        let arc = atan2(radial.length,vertical)
        let velocity = q.rotate(filtered.cross(shaft))
        if meter.phase == .ready {
            if arc < minArc*0.55 || velocity.length < minSpeed { return meter }
            takeAway(t,radial)
        }
        // Allow a short rehearsal pump to turn into a fresh backswing.
        if meter.phase == .down && velocity.dot(outbound) > minSpeed && head.dot(outbound) > 0.25*span {
            takeAway(t,radial)
        }
        if meter.phase == .back && arc >= span {
            tiltTravel += abs(filtered.dot(shaft))*dt
            sweepTravel += velocity.length*dt
            if arc > span { rising += 1 }
            span = arc
            top = t
            axis += (radial.unit-axis)*(1-exp(-dt/0.04))
            outbound = axis.unit
        }
        let along = head.dot(outbound)
        let forward = -velocity.dot(outbound)
        let angle = atan2(along,vertical)
        meter.progress = bounded(angle/(putt ? 0.19 : 0.46),-1,1)
        if meter.phase == .back && span-angle >= minArc*0.25 && forward > minSpeed*0.5 {
            if span < minArc || rising < 2 {
                back = 0
                span = 0
                meter.phase = .ready
                meter.progress = 0
                return meter
            }
            meter.phase = .down
        }
        // Reversal and the crossing may occur between the same two samples.
        switch meter.phase {
        case .down:
            while let s = recent.first, t-s.time >= 0.045 { recent.removeFirst() }
            if forward > 0 { recent.append((t,velocity,dt)) }
            if along <= 0 && forward > minSpeed*0.5 {
                let side = shaft.cross(outbound).unit
                let before = lastHead.dot(outbound)
                let f = before > 0 ? before/(before-along) : 1
                let atBall = lastHead.lerp(to:head,t:f).unit
                let pose = Rotation(lastPose.w*(1-f)+q.w*f,lastPose.v.lerp(to:q.v,t:f))
                impact = lastTime+(t-lastTime)*f
                contact = Contact(rate:velocity.length,arc:span,plane:atan2(tiltTravel,sweepTravel),
                                  attack:asin(bounded(-velocity.unit.dot(shaft),-1,1)),
                                  path:atan2(velocity.dot(side),forward),
                                  twist:2*atan2(-pose.v.dot(shaft),pose.w),miss:abs(atBall.dot(side)),
                                  downMillis:(impact-top)*1000)
                for item in recent { observe(item.speed,item.dt,1-abs(impact-item.time)/0.045) }
                if weight <= 1e-9 { observe(velocity,dt,1) }
                through = angle
                meter.phase = .impact
            }
        case .impact, .follow:
            if forward > 0 { observe(velocity,dt,1-(t-impact)/0.045) }
            through = min(through,angle)
            meter.phase = .follow
            if t-impact >= 0.045, var hit = contact {
                if through > -minArc*0.1 {
                    if t-impact > 0.320 { return reject("已到球位，经过起点再送一小段") }
                    return meter
                }
                if hz < 24.5 { return reject("采样频率不足，可改用触控") }
                let average = contactVelocity*(1/weight)
                let side = shaft.cross(outbound).unit
                hit.rate = average.length
                hit.path = atan2(average.dot(side),-average.dot(outbound))
                let tempo = (top-back)/max(1e-9,impact-top)
                meter.result = .motion(contact:hit,tempo:tempo)
                meter.phase = .valid
            }
        default: break
        }
        return meter
    }
}
