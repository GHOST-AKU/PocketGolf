import Foundation

public enum BankStyle: String, Decodable, Sendable {
    case cove = "COVE", pan = "PAN", quay = "QUAY", shell = "SHELL"
    case crescent = "CRESCENT", lagoon = "LAGOON", bunker = "BUNKER"
}

public struct Island: Decodable, Sendable {
    public let bank: Shore
    public let approach, landing: Vec
    public let halfWidth: Double

    public func onDeck(_ p: Vec) -> Bool {
        p.x >= approach.x && p.x <= landing.x && abs(p.y-landing.y) <= halfWidth
    }
}

/// The shape is evaluated in local metres for lie classification, terrain,
/// shoreline splitting and the vector artwork. A pier never drains the water beneath it.
public final class Shore: Decodable, Sendable {
    private struct Profile: Decodable, Sendable {
        let x, y, rx, ry, bend: Double
        let style: BankStyle
        let level: Double?
        let islet: Island?
    }
    private let profile: Profile
    private let skew, aspect, bay, hand: Double
    public let outline: [Vec]
    public let lower, upper: Vec
    public var x: Double { profile.x }
    public var y: Double { profile.y }
    public var rx: Double { profile.rx }
    public var ry: Double { profile.ry }
    public var bend: Double { profile.bend }
    public var style: BankStyle { profile.style }
    public var level: Double? { profile.level }
    public var islet: Island? { profile.islet }
    public var span: Double { min(rx,ry) }

    public init(from decoder: Decoder) throws {
        let p = try Profile(from: decoder)
        profile = p
        let skew: Double
        switch p.style {
        case .cove: skew = 1.25*p.bend
        case .lagoon: skew = 1.55*p.bend
        case .bunker: skew = 0.88*p.bend
        default: skew = 0
        }
        let a = sin(p.x*0.171 + p.y*0.077)
        let b = cos(p.y*0.051 - p.x*0.147)
        let sign = p.bend < 0 ? -1.0 : 1.0
        self.skew = skew
        aspect = a
        bay = b
        hand = sign
        var points: [Vec] = []
        for i in 0...96 {
            let t = Double(i % 96) * .pi/48
            let r = Self.radius(p, a, b, sign, cos(t), sin(t))
            points.append(Self.evaluate(p, skew, t, r))
        }
        outline = points
        lower = Vec(points.map(\.x).min()!, points.map(\.y).min()!)
        upper = Vec(points.map(\.x).max()!, points.map(\.y).max()!)
    }

    private static func radius(_ p: Profile, _ a: Double, _ b: Double, _ h: Double,
                               _ c: Double, _ s: Double) -> Double {
        let ss = s*s
        switch p.style {
        case .lagoon:
            let r = 1 + 0.071*a*(1-2*ss) + 0.092*h*(3-4*ss)*s
            return r + 0.053*b*(1-8*ss+8*ss*ss) + 0.025*c*(1-12*ss+16*ss*ss)
        case .bunker:
            let r = 1 + (0.105+0.046*a)*h*c*(1-4*ss)
            return r + 0.068*b*(3-4*ss)*s - 0.055*(1-8*ss+8*ss*ss) + 0.045*s
        case .crescent: return 1
        case .cove:
            return 1 + p.bend*(3-4*ss)*s + abs(p.bend)*0.41*(5-20*ss+16*ss*ss)*s
        case .pan: return pow(pow(c,10) + pow(s,10), -0.1)
        case .quay: return pow(pow(c,6) + pow(s,6), -1.0/6)*(1+p.bend*s)
        case .shell: return 1 + 0.11*cos(7*atan2(s,c)) + 0.12*s
        }
    }

    private static func evaluate(_ p: Profile, _ skew: Double, _ t: Double, _ r: Double) -> Vec {
        let s = sin(t)
        let warp = p.style == .crescent ? p.bend*r*r*s*s : 0
        return Vec(p.x + p.rx*(r*(cos(t)+skew*s)+warp), p.y + p.ry*r*s)
    }

    public func point(_ t: Double, scale: Double = 1) -> Vec {
        let r = Self.radius(profile, aspect, bay, hand, cos(t), sin(t))
        return Self.evaluate(profile, skew, t, r*scale)
    }

    public func near(_ p: Vec, pad: Double = 0) -> Bool {
        p.x >= lower.x-pad && p.x <= upper.x+pad && p.y >= lower.y-pad && p.y <= upper.y+pad
    }

    public func bankDistance(_ p: Vec) -> Double {
        let s = (p.y-y)/ry
        let c = (p.x-x)/rx - skew*s - (style == .crescent ? bend*s*s : 0)
        let r = sqrt(s*s+c*c)
        if r < 1e-8 { return -span }
        if (r-1.6)*span > 32 { return 33 }
        return (r/Self.radius(profile,aspect,bay,hand,c/r,s/r)-1)*span
    }

    public func waterDistance(_ p: Vec) -> Double {
        let d = bankDistance(p)
        guard let island = islet else { return d }
        return max(d, -island.bank.bankDistance(p))
    }

    public func contains(_ p: Vec) -> Bool {
        near(p, pad: 0.01*max(rx,ry)) && islet?.onDeck(p) != true && waterDistance(p) < 0
    }

    func crosses(_ a: Vec, _ b: Vec) -> Bool {
        if max(a.x,b.x) < lower.x || min(a.x,b.x) > upper.x ||
            max(a.y,b.y) < lower.y || min(a.y,b.y) > upper.y { return false }
        if let island = islet {
            if island.onDeck(a) && island.onDeck(b) { return false }
            let start = island.bank.contains(a), end = island.bank.contains(b)
            if start || end { return !(start && end) }
            if a.x > island.approach.x && island.onDeck(a) ||
                b.x > island.approach.x && island.onDeck(b) { return true }
        }
        func side(_ p: Vec, _ q: Vec, _ r: Vec) -> Double { (q-p).cross(r-p).z }
        for i in 1..<outline.count {
            let p = outline[i-1], q = outline[i]
            if side(a,b,p)*side(a,b,q) <= 0 && side(p,q,a)*side(p,q,b) <= 0 { return true }
        }
        return contains(a)
    }
}
