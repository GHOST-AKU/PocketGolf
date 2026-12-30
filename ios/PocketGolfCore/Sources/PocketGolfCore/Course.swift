import Foundation

public struct Course: Sendable {
    public let id: String
    public let version: Int
    public let holes: [Hole]
    public var metres: Int { holes.reduce(0) { $0 + Int($1.length) } }
    public var par: Int { holes.reduce(0) { $0 + $1.par } }

    public static func tideBay() throws -> Course {
        #if SWIFT_PACKAGE
        let bundle = Bundle.module
        #else
        let bundle = Bundle.main
        #endif
        guard let file = bundle.url(forResource: "TideBay", withExtension: "json") else {
            throw CourseError.missingCourse
        }
        return try decode(Data(contentsOf: file, options: .mappedIfSafe))
    }

    public static func decode(_ data: Data) throws -> Course {
        struct File: Decodable {
            let id: String
            let version: Int
            let holes: [Hole.Source]
        }
        let file = try JSONDecoder().decode(File.self, from: data)
        guard file.holes.count == 18, Set(file.holes.map(\.id)).count == 18 else { throw CourseError.missingCourse }
        return Course(id: file.id, version: file.version, holes: try file.holes.enumerated().map {
            try Hole(index: $0.offset, source: $0.element)
        })
    }
}

public enum CourseError: Error {
    case missingCourse, malformedTerrain, unreachable
}

public enum Lie: String, Codable, Sendable {
    case tee = "发球台", fairway = "球道", rough = "长草", sand = "沙坑", green = "果岭"
    case bridge = "栈桥", water = "落水", outside = "出界"
    public var penalty: Bool { self == .water || self == .outside }
    var surface: (drag: Double, bounce: Double, retention: Double) {
        switch self {
        case .tee, .fairway: return (2.6, 0.18, 0.57)
        case .rough: return (4.6, 0.10, 0.38)
        case .sand: return (8.5, 0.035, 0.15)
        case .green: return (1.35, 0.18, 0.57)
        case .bridge: return (1.8, 0.42, 0.68)
        case .water, .outside: return (0, 0, 0)
        }
    }
}

public struct Cut: Decodable, Sendable {
    public let y, center, half: Double
}

private struct Relief: Decodable, Sendable {
    let kind: String
    let values: [Double]
}

private struct Land: Sendable {
    enum Form: Sendable {
        case terrace(start: Double, end: Double, rise: Double, shear: Double)
        case dome(x: Double, y: Double, rx: Double, ry: Double, rise: Double, slant: Double)
    }
    let forms: [Form]
    let axis, bend: Vec
    init(_ features: [Relief]) throws {
        var list: [Form] = []
        var forward = Vec(1), slopes = Vec()
        for feature in features {
            let v = feature.values
            switch feature.kind {
            case "dome" where v.count == 5 || v.count == 6:
                list.append(.dome(x:v[0], y:v[1], rx:v[2], ry:v[3], rise:v[4], slant:v.count > 5 ? v[5] : 0))
            case "terrace" where v.count == 3 || v.count == 4:
                list.append(.terrace(start:v[0], end:v[1], rise:v[2], shear:v.count > 3 ? v[3] : 0))
            case "breakAt" where v.count == 3:
                let t = v[0] * .pi / 180
                forward = Vec(cos(t),sin(t))
                slopes = Vec(v[1],v[2])
            default: throw CourseError.malformedTerrain
            }
        }
        forms = list
        axis = forward
        bend = slopes
    }

    func height(_ p: Vec) -> Double {
        var z = 0.0
        for form in forms {
            switch form {
            case let .terrace(start, end, rise, shear):
                z += rise*smooth((p.y+shear*p.x-start)/(end-start))
            case let .dome(x, y, rx, ry, rise, slant):
                let u = (p.x-x+(p.y-y)*slant)/rx
                let v = (p.y-y)/ry
                let k = 1-u*u-v*v
                if k > 0 { z += rise*k*k }
            }
        }
        return z
    }

    func putting(_ p: Vec) -> Double {
        let u = axis.dot(p), v = axis.cross(p).z
        return bend.x*(sqrt(25+u*u)-5) + bend.y*(sqrt(25+v*v)-5)
    }
}

public final class Hole: Identifiable, Sendable {
    fileprivate struct Source: Decodable, Sendable {
        let id, title, signature, district, tactic: String
        let difficulty, opening, par: Int
        let length, width, margin: Double
        let wind, grade: Vec
        let green: Shore
        let cuts: [Cut]
        let lakes, traps: [Shore]
        let relief: [Relief]
        let trees: [Tree]
        let buildings: [Building]
    }
    private let source: Source
    private let land: Land
    private let pinHeight: Double
    private let waterLevels: [Double]
    private let bridge: (a: Double,b: Double,top: Double)?
    let obstacles: ObstacleIndex

    public let index: Int
    public var id: String { source.id }
    public var title: String { source.title }
    public var district: String { source.district }
    public var signature: String { source.signature }
    public var tactic: String { source.tactic }
    public var difficulty: Int { source.difficulty }
    public var opening: Int { source.opening }
    public var par: Int { source.par }
    public var length: Double { source.length }
    public var width: Double { source.width }
    public var margin: Double { source.margin }
    public var wind: Vec { source.wind }
    public var cup: Vec { Vec(0,length) }
    public var green: Shore { source.green }
    public var cuts: [Cut] { source.cuts }
    public var lakes: [Shore] { source.lakes }
    public var traps: [Shore] { source.traps }
    public var trees: [Tree] { source.trees }
    public var buildings: [Building] { source.buildings }
    public let island: Island?

    fileprivate init(index: Int, source: Source) throws {
        guard source.cuts.count >= 2, source.width > 0, source.length > 0 else { throw CourseError.malformedTerrain }
        self.index = index
        self.source = source
        let land = try Land(source.relief)
        self.land = land
        let pin = land.height(Vec(0,source.length))
        pinHeight = pin
        let levels = source.lakes.map { lake in
            let p = Vec(lake.x,lake.y)
            return lake.level ?? (land.height(p)-p.dot(source.grade)-0.9)
        }
        waterLevels = levels
        if let i = source.lakes.firstIndex(where: { $0.islet != nil }), let bridge = source.lakes[i].islet {
            let a = Self.bed(bridge.approach,source,land,pin,levels)
            let b = Self.bed(bridge.landing,source,land,pin,levels)
            self.bridge = (a,b,max(a,b,levels[i]+0.57))
            island = bridge
        } else {
            island = nil
            bridge = nil
        }
        obstacles = ObstacleIndex(trees: source.trees, buildings: source.buildings)
    }

    public func fairway(_ y: Double) -> Cut {
        guard let i = cuts.firstIndex(where: { $0.y >= y }) else { return cuts[cuts.count-1] }
        if i == 0 { return cuts[0] }
        let a = cuts[i-1], b = cuts[i]
        let t = smooth((y-a.y)/(b.y-a.y))
        return Cut(y: y, center: a.center + (b.center-a.center)*t, half: a.half + (b.half-a.half)*t)
    }

    public func lie(_ p: Vec) -> Lie {
        if abs(p.x) > width || p.y < -margin || p.y > length+margin { return .outside }
        if island?.onDeck(p) == true { return .bridge }
        if lakes.contains(where: { $0.contains(p) }) { return .water }
        if traps.contains(where: { $0.contains(p) }) { return .sand }
        if green.contains(p) { return .green }
        if abs(p.y) < min(4,length*0.06) && abs(p.x) < min(6,width*0.17) { return .tee }
        let f = fairway(p.y)
        if p.y >= cuts[0].y && p.y <= cuts[cuts.count-1].y && abs(p.x-f.center) <= f.half { return .fairway }
        return .rough
    }

    public func waterLevel(_ index: Int) -> Double { waterLevels[index] }
    public func deckHeight(_ x: Double) -> Double {
        guard let i = island, let b = bridge else { return 0 }
        let t = bounded((x-i.approach.x)/(i.landing.x-i.approach.x))
        return b.a + (b.b-b.a)*t + 4*t*(1-t)*(b.top-(b.a+b.b)*0.5)
    }

    public func height(_ p: Vec) -> Double {
        if island?.onDeck(p) == true { return deckHeight(p.x) }
        return bedHeight(p)
    }

    public func bedHeight(_ p: Vec) -> Double { Self.bed(p,source,land,pinHeight,waterLevels) }
    public func world(_ p: Vec) -> Vec { p.at(height(p)+p.z) }

    private static func bed(_ p: Vec, _ h: Source, _ land: Land, _ pin: Double, _ levels: [Double]) -> Double {
        let grade = h.grade.dot(p)
        var z = land.height(p)-grade
        let apron = h.green.bankDistance(p)
        if apron < 20 {
            let green = pin-grade + land.putting(Vec(p.x,p.y-h.length))
            z = green + (z-green)*smooth(apron/(h.id == "ISLE" ? 6 : 20))
        }
        for (i,lake) in h.lakes.enumerated() {
            let width = min(27,lake.span*0.73)
            if !lake.near(p,pad:width*2) { continue }
            let shore = lake.waterDistance(p)
            if shore <= 0 { return levels[i] }
            let inside = lake.islet != nil && lake.bankDistance(p) < 0
            let reach = inside ? 4 : width
            if shore >= reach { continue }
            let masonry = lake.style == .pan || lake.style == .quay
            let shelf = inside ? 0.54 : (masonry ? 0.68 : min(0.70, reach*0.065))
            let lip = masonry ? 0.88 : min(2.1, reach*0.4)
            let bank = levels[i] + shelf*smooth(shore/lip)
            let t = smooth(shore/reach)
            let weight = apron <= 0 ? 0 : smooth(apron/min(10,shore*1.35))
            z += (bank-z)*(1-t*t)*weight
        }
        for sand in h.traps where sand.near(p,pad:1.5) {
            let rim = sand.bankDistance(p)
            let lip = min(1.05,sand.span*0.24)
            if rim > lip { continue }
            let depth = min(1.16,0.23+0.064*sand.span)
            let face = bounded((p.y-sand.y)/sand.ry,-1,1)
            let crest = depth*0.15*(1+0.42*face)
            let cut = smooth(-rim/(sand.span*(0.56-0.17*face)))
            let bottom = depth*(0.86+0.14*smooth(-rim/sand.span))
            z += crest*(1-smooth(max(0,rim)/lip))*(1-cut) - cut*bottom
        }
        return z
    }

    public func slope(_ p: Vec) -> Vec {
        let dx = Vec(0.05), dy = Vec(0,0.05)
        return Vec((height(p-dx)-height(p+dx))*10, (height(p-dy)-height(p+dy))*10)
    }

    public func normal(_ p: Vec) -> Vec { slope(p).at(1).unit }
}
