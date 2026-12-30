import Foundation

public enum Club: String, CaseIterable, Codable, Identifiable, Sendable {
    case driver = "1W", iron7 = "7i", iron9 = "9i", wedge = "SW", chip = "LW", putter = "PT"
    public var id: String { rawValue }

    public struct Profile: Sendable {
        public let name: String
        public let metres: Int
        let speed, loft, forgiveness, rpm: Double
        public let lesson: String
        init(_ name: String, _ metres: Int, _ speed: Double, _ loft: Double, _ forgiveness: Double,
             _ rpm: Double, _ lesson: String) {
            self.name = name
            self.metres = metres
            self.speed = speed
            self.loft = loft
            self.forgiveness = forgiveness
            self.rpm = rpm
            self.lesson = lesson
        }
    }

    public var profile: Profile {
        switch self {
        case .driver: return Profile("一号木",220,74,16,1.2,2600,"长洞开球。先看落点，水面太宽时选短一号的杆。")
        case .iron7: return Profile("7 号铁",140,43.5,26,1,5400,"中远距离过渡。优先把球送到下一杆有角度的位置。")
        case .iron9: return Profile("9 号铁",110,36.65,34,0.86,6900,"高弹道越过近处障碍，给落地后的滚动留些距离。")
        case .wedge: return Profile("沙坑杆",55,24.1,42,0.72,6400,"高抛短滚。在沙坑里用它翻过坑沿。")
        case .chip: return Profile("短切杆",25,15.36,43,0.65,4100,"果岭边的短距离。手臂随肩膀摆动，穿过起点。")
        case .putter: return Profile("推杆",20,7.35,0,0.7,0,"球贴地滚动。看下坡箭头，稍向上坡一侧瞄准。")
        }
    }

    public var reference: Double { self == .putter ? 0.51 : 1 }
    func efficiency(_ lie: Lie) -> Double {
        switch lie {
        case .sand: return self == .wedge ? 0.84 : (self == .chip ? 0.76 : 0.44)
        case .rough: return self == .driver ? 0.65 : 0.86
        default: return 1
        }
    }

    public static func recommend(on hole: Hole, at p: Vec) -> Club {
        let lie = hole.lie(p)
        let d = (hole.cup-p).length
        if lie == .green { return .putter }
        if lie == .sand { return .wedge }
        if hole.index == 0 && d <= 30 { return .chip }
        if lie == .tee && hole.id == "SHELL" { return .iron9 }
        if lie == .tee && hole.id == "MIRROR" { return .iron7 }
        if d <= 25.5 { return .chip }
        if d <= 56 { return .wedge }
        if d <= 113 { return .iron9 }
        if d <= 158 || lie == .rough { return .iron7 }
        return .driver
    }
}

public struct Contact: Equatable, Sendable {
    public var rate, arc, plane, attack, path, twist, miss, downMillis: Double
}

public enum Strike: Equatable, Sendable {
    case touch(power: Double)
    case motion(contact: Contact, tempo: Double)
    public var touch: Bool { if case .touch = self { return true }; return false }
}

public struct Launch: Codable, Equatable, Sendable {
    public let speed, elevation, offset, backspin, sidespin: Double
    public let limited: Bool

    /// Intentionally takes no player position, distance, hole, or cup.
    public static func make(club: Club, lie: Lie, strike: Strike) -> Launch {
        let spec = club.profile
        let gain = club.efficiency(lie)
        let putt = club == .putter
        var pace: Double
        var transfer = 1.0, heading = 0.0, delta = 0.0, axis = 0.0
        switch strike {
        case let .touch(power):
            pace = power
        case let .motion(hit,_):
            let mismatch = hit.twist-hit.path
            transfer = bounded(1-spec.forgiveness*(0.85*hit.miss + 0.2*abs(mismatch)),0.58,1)
            let face = 0.28*hit.path + 0.60*hit.twist
            heading = bounded(spec.forgiveness*face*(putt ? 0.76 : 1), -0.24,0.24)
            if putt {
                pace = hit.rate*6.15/spec.speed
            } else {
                pace = pow(max(0,hit.rate/2.65),0.72) * (0.72+0.28*sqrt(bounded(hit.arc/0.40)))
            }
            delta = 0.12*hit.plane + 0.40*bounded(hit.attack,-0.35,0.35)
            axis = bounded(mismatch*spec.forgiveness*1.6,-0.65,0.65)
        }
        let speed = spec.speed*bounded(pace)*transfer*gain
        let loft = putt ? 0 : bounded(spec.loft * .pi/180+delta,0.14,1.09)
        let spin = spec.rpm*(speed/spec.speed)*gain
        return Launch(speed:speed,elevation:loft,offset:heading,backspin:spin*cos(axis),
                      sidespin:spin*sin(axis),limited:pace >= 1)
    }
}
