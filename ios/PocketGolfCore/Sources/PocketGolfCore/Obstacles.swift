import Foundation

public enum ImpactKind: String, Codable, Sendable {
    case leaves = "LEAVES", trunk = "TRUNK", rock = "ROCK", wall = "WALL", roof = "ROOF"
    case blade = "SAIL", canvas = "CANVAS"

    public var label: String {
        switch self {
        case .leaves: return "穿过树冠"
        case .trunk: return "撞到树干"
        case .rock: return "礁石反弹"
        case .wall: return "墙面反弹"
        case .roof: return "屋顶反弹"
        case .blade: return "碰到风车叶片"
        case .canvas: return "碰到船帆"
        }
    }
}

public struct Impact: Codable, Sendable, Equatable {
    public let index: Int
    public let kind: ImpactKind
    public let label: String
    public let incomingSpeed, outgoingSpeed: Double
}

struct Hit {
    let fraction: Double
    let normal: Vec
    let kind: ImpactKind
    let origin: Vec
    let label: String
}

public enum Species: String, Decodable, Sendable {
    case pine = "PINE", orange = "ORANGE", cypress = "CYPRESS", broadleaf = "BROADLEAF"
}

public struct Tree: Decodable, Sendable {
    public let kind: Species
    public let p: Vec
    public let radius, height: Double
    public var trunk: Double { radius*0.115 }
    public var crownHeight: Double { height*(kind == .pine || kind == .cypress ? 0.4 : 0.325) }
    public var crown: Vec { p + Vec(0,0,height-crownHeight) }

    // Sweep a sphere against the trunk and the ellipsoid of foliage. Charging
    // only on entry avoids repeated energy loss while inside a crown.
    func sweep(_ a: Vec, _ b: Vec) -> Hit? {
        let r = GolfBall.radius
        if min(a.z,b.z) > p.z+height+r { return nil }
        let d = b-a
        func entry(_ u: Vec, _ aspect: Double, _ radius: Double) -> Double? {
            let aa = d.x*d.x + d.y*d.y + d.z*d.z*aspect
            let ab = u.x*d.x + u.y*d.y + u.z*d.z*aspect
            let cc = u.x*u.x + u.y*u.y + u.z*u.z*aspect - radius*radius
            if aa < 1e-12 || ab >= 0 || cc < -1e-8 { return nil }
            let disc = ab*ab-aa*cc
            if disc < 0 { return nil }
            let t = (-ab-sqrt(disc))/aa
            return (0...1).contains(t) ? t : nil
        }
        let ratio = (radius+r)/(crownHeight+r)
        let leaf = entry(a-crown,ratio*ratio,radius+r)
        let label = kind == .orange ? "橘树" : (kind == .pine ? "松树" : "树木")
        if let t = entry(a-p,0,trunk+r), a.z+d.z*t < crown.z, t <= (leaf ?? 1) {
            return Hit(fraction:t, normal:(a+d*t-p).at(0).unit, kind:.trunk, origin:p, label:label)
        }
        guard let t = leaf else { return nil }
        let h = a+d*t-crown
        return Hit(fraction:t, normal:h.at(h.z*ratio*ratio).unit, kind:.leaves, origin:p, label:label)
    }
}

public enum Material: String, Decodable, Sendable {
    case plaster = "PLASTER", tile = "TILE", glass = "GLASS", slate = "SLATE"
    case rock = "ROCK", blade = "BLADE", brass = "BRASS", timber = "TIMBER"
    case canvas = "CANVAS", hull = "HULL"
}

public struct Face: Sendable {
    public let points: [Vec]
    public let normal: Vec
    let offset: Double

    init(_ points: [Vec], _ inside: Vec) {
        let a = points[0]
        let n = (points[1]-a).cross(points[2]-a).unit
        normal = n.dot(a-inside) < 0 ? n * -1 : n
        offset = normal.dot(a)
        self.points = points
    }
}

public struct Solid: Decodable, Sendable {
    public let material: Material
    public let impact: ImpactKind
    public let faces: [Face]
    public init(from decoder: Decoder) throws {
        struct Shell: Decodable {
            let material: Material
            let impact: ImpactKind
            let lower, upper: [Vec]
        }
        let s = try Shell(from: decoder)
        let a = s.lower, b = s.upper
        guard a.count == b.count, a.count >= 3 else { throw CourseError.malformedTerrain }
        let center = (a+b).reduce(Vec(), +) * (0.5/Double(a.count))
        var list = [Face(a,center),Face(b,center)]
        for i in a.indices {
            let j = (i+1) % a.count
            list.append(Face([a[i],a[j],b[j],b[i]],center))
        }
        faces = list
        material = s.material
        impact = s.impact
    }

    func sweep(_ a: Vec, _ b: Vec, _ owner: Building) -> Hit? {
        var enter = -1.0, exit = 1.0
        var contact: Vec?
        for f in faces {
            let from = f.normal.dot(a)-f.offset-GolfBall.radius
            let to = f.normal.dot(b)-f.offset-GolfBall.radius
            if from > 0 && to > 0 { return nil }
            if from <= 0 && to <= 0 { continue }
            let t = from/(from-to)
            if from > 0 {
                if t > enter { enter = t; contact = f.normal }
            } else { exit = min(exit,t) }
            if enter > exit { return nil }
        }
        guard let n = contact else { return nil }
        return Hit(fraction:enter,normal:n,kind:impact,origin:owner.p,label:owner.label)
    }
}

public struct Building: Decodable, Sendable {
    public let p: Vec
    public let halfX, halfY, height, span: Double
    public let parts: [Solid]
    public let label: String

    func sweep(_ a: Vec, _ b: Vec) -> Hit? {
        if min(a.z,b.z) > p.z+height+GolfBall.radius { return nil }
        var first: Hit?
        for part in parts {
            if let hit = part.sweep(a,b,self), hit.fraction < (first?.fraction ?? 2) { first = hit }
        }
        return first
    }

    func blocksWalk(_ a: Vec, _ b: Vec) -> Bool {
        if max(a.x,b.x) < p.x-halfX-0.2 || min(a.x,b.x) > p.x+halfX+0.2 ||
            max(a.y,b.y) < p.y-halfY-0.2 || min(a.y,b.y) > p.y+halfY+0.2 { return false }
        guard let corners = parts.first?.faces.first?.points else { return false }
        func distance(_ point: Vec, _ i: Int) -> Double {
            let edge = corners[(i+1)%corners.count]-corners[i]
            return (point-corners[i]).dot(Vec(edge.y,-edge.x).unit)
        }
        // Let a player leave a wall even if the ball lies inside the usual clearance.
        var d1 = -Double.infinity, d2 = d1
        for i in corners.indices {
            d1 = max(d1, distance(a,i))
            d2 = max(d2, distance(b,i))
        }
        let inset = min(0.12,min(d1,d2)-1e-5)
        var lo = 0.0, hi = 1.0
        for i in corners.indices {
            let u = distance(a,i)-inset, v = distance(b,i)-inset
            if u > 0 && v > 0 { return false }
            if u <= 0 && v <= 0 { continue }
            if u > 0 { lo = max(lo,u/(u-v)) } else { hi = min(hi,u/(u-v)) }
            if lo > hi { return false }
        }
        return true
    }
}

struct ObstacleIndex: Sendable {
    private enum Object: Sendable { case tree(Tree), building(Building) }
    private let bins: [Int:[Object]]
    private static func cell(_ x: Double) -> Int { Int(floor(x/18)) }
    private static func key(_ x: Int, _ y: Int) -> Int { x + 4096*y }

    init(trees: [Tree], buildings: [Building]) {
        var index: [Int:[Object]] = [:]
        func insert(_ object: Object, _ p: Vec, _ span: Double) {
            let w = span+1.5
            for j in Self.cell(p.y-w)...Self.cell(p.y+w) {
                for i in Self.cell(p.x-w)...Self.cell(p.x+w) {
                    index[Self.key(i,j),default:[]].append(object)
                }
            }
        }
        for b in buildings { insert(.building(b),b.p,b.span) }
        for t in trees { insert(.tree(t),t.p,t.radius) }
        bins = index
    }

    func firstHit(_ a: Vec, _ b: Vec) -> Hit? {
        guard let list = bins[Self.key(Self.cell(a.x),Self.cell(a.y))] else { return nil }
        var first: Hit?
        for obj in list {
            let hit: Hit?
            switch obj {
            case let .tree(t): hit = t.sweep(a,b)
            case let .building(s): hit = s.sweep(a,b)
            }
            if let h = hit, h.fraction < (first?.fraction ?? 2) { first = h }
        }
        return first
    }
}

extension Hole {
    /// Route and wallet use the same horizontal polyline. No real-world directions.
    public func route(from a: Vec, to b: Vec) throws -> Route {
        func clear(_ p: Vec, _ q: Vec) -> Bool {
            !lakes.contains { $0.crosses(p,q) } && !buildings.contains { $0.blocksWalk(p,q) }
        }
        if clear(a,b) { return Route([a,b]) }
        var nodes = [a,b]
        if let island { nodes += [island.approach,island.landing] }
        for item in buildings {
            for x in [-1.0,1.0] {
                for y in [-1.0,1.0] {
                    let v = Vec(item.p.x+x*(item.halfX+1), item.p.y+y*(item.halfY+1))
                    if !lie(v).penalty { nodes.append(v) }
                }
            }
        }
        for lake in lakes {
            for i in 0..<32 {
                let p = lake.point(Double(i) * .pi/16, scale:1.065)
                let q = Vec(bounded(p.x,-width,width),bounded(p.y,-margin,length+margin))
                if !lie(q).penalty { nodes.append(q) }
            }
        }
        var cost = [Double](repeating:.infinity,count:nodes.count)
        var parent = [Int](repeating:-1,count:nodes.count)
        var visited = [Bool](repeating:false,count:nodes.count)
        cost[0] = 0
        while let i = nodes.indices.filter({ !visited[$0] }).min(by: { cost[$0] < cost[$1] }) {
            if i == 1 || !cost[i].isFinite { break }
            visited[i] = true
            for j in nodes.indices where !visited[j] {
                let candidate = cost[i] + (nodes[i]-nodes[j]).length
                if candidate < cost[j] && clear(nodes[i],nodes[j]) {
                    cost[j] = candidate
                    parent[j] = i
                }
            }
        }
        guard parent[1] >= 0 else { throw CourseError.unreachable }
        var result: [Vec] = []
        var i = 1
        while i >= 0 { result.append(nodes[i]); i = parent[i] }
        return Route(result.reversed())
    }
}
