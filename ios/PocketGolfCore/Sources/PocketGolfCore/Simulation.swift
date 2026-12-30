import Foundation

public enum CupResult: String, Codable, Sendable {
    case none, direct, rim, lipOut
}

public enum GolfBall {
    public static let radius = 0.021335
    public static let cupRadius = 0.054
    public static let hz = 120.0
    public static let algorithm = 103

    /// Sweep the centre along a complete time step, including tiny glancing
    /// chords. Only an outer graze can lip out, irrespective of speed.
    public static func cupContact(gap: Vec, velocity: Vec, travel: Double) -> CupResult {
        let heading = velocity.unit
        let along = gap.dot(heading)
        let closest = gap-heading*bounded(along,0,travel)
        let miss = abs(gap.cross(heading).z)
        if closest.length <= cupRadius {
            return miss <= cupRadius-radius ? .direct : .rim
        }
        if along >= 0 && along <= travel && miss < cupRadius+radius { return .lipOut }
        return .none
    }
}

public struct Shot: Sendable {
    public let club: Club
    public let aim: Double
    public let strike: Strike
    public let launch: Launch
    public let path: [Vec]
    public let lie: Lie
    public let carry, roll: Double
    public let cup: CupResult
    public let cupIndex: Int?
    public let impacts: [Impact]
    public var start: Vec { path[0] }
    public var end: Vec { path[path.count-1] }
    public var holed: Bool { cup == .direct || cup == .rim }
    public var distance: Double { (end-start).length }
    public var duration: Double { bounded(Double(path.count-1)/GolfBall.hz,0.7,4.8) }
    public var description: String {
        if holed { return cup == .rim ? "绕杯入洞" : "入洞" }
        if lie.penalty { return lie.rawValue+" · 罚一杆" }
        if cup == .lipOut { return "擦过杯沿" }
        return impacts.last?.kind.label ?? lie.rawValue
    }

    public func point(at frame: Double) -> Vec {
        let f = bounded(frame,0,Double(path.count-1))
        let i = Int(f)
        return path[i].lerp(to:path[min(i+1,path.count-1)],t:f-Double(i))
    }
}

public enum Simulation {
    public static func shoot(on hole: Hole, from p: Vec, club: Club, aim: Double, strike: Strike) -> Shot {
        var solver = Solver(hole,p,club,aim,strike)
        return solver.simulate()
    }
}

// SI units and a fixed clock. Model time is independent of display refresh.
private struct Solver {
    static let dt = 1.0/GolfBall.hz
    static let gravity = 9.81
    static let air = 0.5*1.225*Double.pi*GolfBall.radius*GolfBall.radius/0.04593
    let hole: Hole
    let club: Club
    let aim: Double
    let launch: Launch
    let strike: Strike
    let origin: Vec
    var path: [Vec]
    var p, velocity, spin: Vec
    var rolling: Bool
    var carry: Double?
    var roll = 0.0
    var cup: CupResult = .none
    var cupIndex: Int?
    var impacts: [Impact] = []

    init(_ hole: Hole, _ origin: Vec, _ club: Club, _ aim: Double, _ strike: Strike) {
        self.hole = hole
        self.club = club
        self.origin = origin
        self.aim = bounded(aim,-1.25,1.25)
        self.strike = strike
        let release = Launch.make(club:club,lie:hole.lie(origin),strike:strike)
        launch = release
        let angle = atan2(-origin.x,hole.length-origin.y) + self.aim + release.offset
        let dir = Vec(sin(angle),cos(angle))
        spin = Vec(dir.y*release.backspin,-dir.x*release.backspin,-release.sidespin)*(2*Double.pi/60)
        velocity = (dir*(release.speed*cos(release.elevation))).at(release.speed*sin(release.elevation))
        p = origin
        rolling = club == .putter
        carry = rolling ? 0 : nil
        path = [origin]
        path.reserveCapacity(640)
    }

    mutating func simulate() -> Shot {
        for _ in 0..<2400 {
            if rolling && velocity.length < 0.015 { break }
            let finished = rolling ? groundStep() : airStep()
            if finished { break }
            path.append(p)
        }
        return Shot(club:club,aim:aim,strike:strike,launch:launch,path:path,
                    lie:hole.lie(path[path.count-1]),carry:carry ?? 0,roll:roll,
                    cup:cup,cupIndex:cupIndex,impacts:impacts)
    }

    func acceleration(_ v: Vec) -> Vec {
        let relative = v-hole.wind
        let speed = relative.length
        let magnus = spin.cross(relative)
        let ratio = GolfBall.radius*magnus.length/max(speed*speed,1e-8)
        let lift = min(0.265,0.59*ratio)
        let drag = 0.205 + 0.1*min(0.55,ratio)
        return (magnus.unit*lift-relative.unit*drag)*(Self.air*speed*speed)-Vec(0,0,Self.gravity)
    }

    mutating func deflect(_ hit: Hit, _ incoming: Vec, _ at: Vec) {
        let n = hit.normal
        spin *= 0.42
        var response: Vec
        if hit.kind == .leaves {
            response = incoming*0.58 + n*(0.12*incoming.length) - Vec(0,0,1.25)
        } else {
            let normal = n*n.dot(incoming)
            let bounce: Double
            switch hit.kind {
            case .trunk: bounce = 0.34
            case .canvas: bounce = 0.11
            case .rock: bounce = 0.56
            default: bounce = 0.47
            }
            response = (incoming-normal)*0.66 - normal*bounce
            if n.z > 0.55 && response.at(0).length < 2.2 {
                response.y = at.y >= hit.origin.y ? 2.4 : -2.4
                response.z = max(1.1,response.z)
            }
        }
        velocity = rolling ? response.at(0) : response
        impacts.append(Impact(index:path.count,kind:hit.kind,label:hit.label,
                              incomingSpeed:incoming.length,outgoingSpeed:velocity.length))
    }

    private func sweep(_ a: Vec, _ b: Vec) -> Hit? {
        let radius = Vec(0,0,GolfBall.radius)
        return hole.obstacles.firstHit(a+radius,b+radius)
    }

    // Midpoint aerodynamic integration in world coordinates. Bisect the
    // crossing before resolving slip and normal restitution against the slope.
    mutating func airStep() -> Bool {
        let mid = velocity + acceleration(velocity)*(0.5*Self.dt)
        let dv = acceleration(mid)*Self.dt
        let delta = mid*Self.dt
        spin *= exp(-Self.dt/21)
        let start = hole.world(p)
        let end = start+delta
        let gap = end.z-hole.height(end)
        var hitTime = 1.0
        if gap <= 0 {
            var lo = 0.0
            for _ in 0..<12 {
                let t = (lo+hitTime)*0.5
                let q = start+delta*t
                if q.z > hole.height(q) { lo = t } else { hitTime = t }
            }
        }
        if let hit = sweep(start,end), hit.fraction < hitTime {
            let at = start+delta*hit.fraction
            deflect(hit,velocity+dv*hit.fraction,at)
            let out = at + (hit.kind == .leaves ? delta.unit : hit.normal)*0.001
            p = out.at(max(0,out.z-hole.height(out)))
            return false
        }
        if gap > 0 {
            p = end.at(gap)
            velocity += dv
            return false
        }
        p = (start+delta*hitTime).at(0)
        if carry == nil { carry = (p-origin).length }
        if (hole.cup-p).length <= GolfBall.cupRadius {
            path.append(p)
            finish(.direct,velocity.at(0))
            return true
        }
        let lie = hole.lie(p)
        if lie.penalty { path.append(p); return true }
        velocity += dv*hitTime
        let n = hole.normal(p)
        let perpendicular = n*velocity.dot(n)
        let tangent = velocity-perpendicular
        let arm = n * -GolfBall.radius
        let slip = tangent+spin.cross(arm)
        let friction = min(slip.length/3.5,0.45*(1+lie.surface.bounce)*perpendicular.length)
        let impulse = slip.unit * -friction
        let invInertia = 2.5/(GolfBall.radius*GolfBall.radius)
        spin = (spin+arm.cross(impulse)*invInertia)*lie.surface.retention
        velocity = (tangent+impulse)*lie.surface.retention - perpendicular*lie.surface.bounce
        rolling = velocity.dot(n) < 0.45
        if rolling { velocity.z = 0 }
        return false
    }

    mutating func groundStep() -> Bool {
        let prev = p
        let ground = hole.lie(prev)
        let slope = hole.slope(prev)
        velocity += slope*(Self.gravity*Self.dt/(1+slope.dot(slope)))
        velocity -= velocity.unit*min(velocity.length,Self.dt*ground.surface.drag)
        let gap = hole.cup-prev
        if ground == .green && gap.length < 0.36 {
            let speed = velocity.length
            if speed < 1.75 && velocity.dot(gap) > 0 {
                let n = velocity.unit
                let across = gap-n*gap.dot(n)
                velocity = (velocity+across*(Self.dt*17*(1-speed/1.75))).unit*speed
            }
            let contact = GolfBall.cupContact(gap:gap,velocity:velocity,travel:velocity.length*Self.dt)
            switch contact {
            case .direct, .rim:
                finish(contact,velocity)
                return true
            case .lipOut where cup == .none:
                cup = contact
                cupIndex = path.count-1
                let side = gap.cross(velocity).z > 0 ? 1.0 : -1.0
                velocity = (velocity+Vec(-velocity.y,velocity.x)*(0.41*side)).unit*(speed*0.63)
            default: break
            }
        }
        let next = prev+velocity*Self.dt
        if let hit = sweep(hole.world(prev),hole.world(next)) {
            let at = prev+velocity*(Self.dt*hit.fraction)
            deflect(hit,velocity,at)
            p = at+hit.normal.at(0)*0.001
        } else { p = next }
        roll += (p-prev).length
        if hole.lie(p).penalty { path.append(p); return true }
        return false
    }

    // Follow the incoming tangent onto the lip before the ball drops. A rim
    // entry keeps its direction of travel and spends longer circling the edge.
    mutating func finish(_ result: CupResult, _ v: Vec) {
        let heading = v.unit
        let gap = hole.cup-p
        let miss = abs(gap.cross(heading).z)
        let r = GolfBall.cupRadius
        let advance = gap.length <= r ? 0 : max(0,gap.dot(heading)-sqrt(max(0,r*r-miss*miss)))
        let entry = p+heading*advance
        if advance > 0 { appendCup(entry) }
        cupIndex = path.count-1
        cup = result
        let offset = entry-hole.cup
        let turn = offset.cross(heading).z < 0 ? -1.0 : 1.0
        let count = result == .rim ? 36 : 14
        for i in 1..<count {
            let t = Double(i)/Double(count)
            let radial: Vec
            if result == .rim {
                let theta = turn * .pi * (0.38+0.66*bounded(miss/r)+0.15*min(1,v.length/2))*t
                let fall = bounded((t-0.58)/0.42)
                let rotated = Vec(offset.x*cos(theta)-offset.y*sin(theta), offset.x*sin(theta)+offset.y*cos(theta))
                radial = rotated*(1-0.22*t-0.78*fall*fall)
            } else {
                radial = offset*(1-smooth(t)) + heading*(offset.length*1.7*t*(1-t)*(1-t))
            }
            appendCup(hole.cup+radial)
        }
        appendCup(hole.cup)
    }

    mutating func appendCup(_ q: Vec) {
        roll += (q-path[path.count-1]).length
        path.append(q)
    }
}
