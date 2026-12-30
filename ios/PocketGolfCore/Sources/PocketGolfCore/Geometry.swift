import Foundation

@inlinable public func bounded(_ x: Double, _ low: Double = 0, _ high: Double = 1) -> Double {
    min(high, max(low, x))
}

@inlinable public func smooth(_ value: Double) -> Double {
    let t = bounded(value)
    return t * t * (3 - 2 * t)
}

/// All course coordinates are metres. XY points from the tee toward the cup, Z is up.
/// A replay point stores clearance above the terrain. World points use absolute Z.
public struct Vec: Codable, Hashable, Sendable {
    public var x: Double
    public var y: Double
    public var z: Double

    public init(_ x: Double = 0, _ y: Double = 0, _ z: Double = 0) {
        self.x = x
        self.y = y
        self.z = z
    }

    public init(from decoder: Decoder) throws {
        var c = try decoder.unkeyedContainer()
        x = try c.decode(Double.self)
        y = try c.decode(Double.self)
        z = try c.decode(Double.self)
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.unkeyedContainer()
        try c.encode(x)
        try c.encode(y)
        try c.encode(z)
    }

    @inlinable public static func + (a: Vec, b: Vec) -> Vec { Vec(a.x+b.x, a.y+b.y, a.z+b.z) }
    @inlinable public static func - (a: Vec, b: Vec) -> Vec { Vec(a.x-b.x, a.y-b.y, a.z-b.z) }
    @inlinable public static func * (v: Vec, s: Double) -> Vec { Vec(v.x*s, v.y*s, v.z*s) }
    @inlinable public static func += (a: inout Vec, b: Vec) { a = a+b }
    @inlinable public static func -= (a: inout Vec, b: Vec) { a = a-b }
    @inlinable public static func *= (a: inout Vec, b: Double) { a = a*b }
    @inlinable public func dot(_ p: Vec) -> Double { x*p.x + y*p.y + z*p.z }
    @inlinable public func cross(_ p: Vec) -> Vec {
        Vec(y*p.z-z*p.y, z*p.x-x*p.z, x*p.y-y*p.x)
    }
    @inlinable public var length: Double { sqrt(dot(self)) }
    @inlinable public var unit: Vec { self * (1/max(length, 1e-8)) }
    @inlinable public func at(_ z: Double) -> Vec { Vec(x, y, z) }
    @inlinable public func lerp(to b: Vec, t: Double) -> Vec { self + (b-self)*t }
    @inlinable public var finite: Bool { x.isFinite && y.isFinite && z.isFinite }
}

public struct Rotation: Sendable {
    public let w: Double
    public let v: Vec
    public init(_ w: Double = 1, _ v: Vec = Vec()) { self.w = w; self.v = v }

    public static func * (a: Rotation, b: Rotation) -> Rotation {
        Rotation(a.w*b.w - a.v.dot(b.v), b.v*a.w + a.v*b.w + a.v.cross(b.v))
    }

    public func relative(to q: Rotation) -> Rotation {
        let d = Rotation(w, v * -1) * q
        let k = (d.w < 0 ? -1.0 : 1.0) / max(sqrt(d.w*d.w + d.v.dot(d.v)), 1e-8)
        return Rotation(d.w*k, d.v*k)
    }

    public func rotate(_ value: Vec) -> Vec {
        let twice = v.cross(value)*2
        return value + twice*w + v.cross(twice)
    }
}

public struct Route: Codable, Sendable, Equatable {
    public let points: [Vec]
    public let metres: Double
    public var steps: Int { Int(ceil(metres/0.65)) }

    public init(_ points: [Vec]) {
        self.points = points
        metres = zip(points, points.dropFirst()).reduce(0) { $0 + ($1.1-$1.0).length }
    }

    public func position(at progress: Double) -> Vec {
        var left = bounded(progress)*metres
        for (a, b) in zip(points, points.dropFirst()) {
            let span = (b-a).length
            if span > 0 && left <= span { return a.lerp(to: b, t: left/span) }
            left -= span
        }
        return points.last ?? Vec()
    }
}
