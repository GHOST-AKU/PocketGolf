import Foundation

/// Vertex triplets for the vertical section and the same solids the simulator
/// sweeps against. No external model files or scene runtime.
struct SolidMesh {
    var vertices: [CourseVertex] = []
    mutating func triangle(_ a: Vec, _ b: Vec, _ c: Vec, _ color: UInt32, _ normal: Vec) {
        let paint = CourseVertex.rgb(color)
        vertices.append(CourseVertex(a,normal,color:paint))
        vertices.append(CourseVertex(b,normal,color:paint))
        vertices.append(CourseVertex(c,normal,color:paint))
    }

    mutating func quad(_ a: Vec, _ b: Vec, _ c: Vec, _ d: Vec, _ color: UInt32, _ n: Vec) {
        triangle(a,b,c,color,n)
        triangle(b,d,c,color,n)
    }

    mutating func section(rim: [(Vec,Bool)], base: Double, block: CourseBlock) {
        let dry: [UInt32] = [0x196849,0x744532,0xcb7850,0xffcd84,0xa6593e,0x604843,0x353741]
        let wet: [UInt32] = [0x42e6ed,0x087faf,0xe7b26b,0xffdb9b,0xae6245,0x5e4644,0x353741]
        func layers(_ p: Vec) -> [Vec] {
            let depth = p.z-base
            let seam = 0.052*sin(p.x*0.053+p.y*0.027)+0.018*sin(p.y*0.149-p.x*0.101)
            let cap = min(depth*0.30,block.half*0.035)
            let clay = base+(depth-cap)*(0.68+seam)
            let shale = base+(depth-cap)*(0.36+0.8*seam)
            return [p,p.at(p.z-cap*0.19),p.at(p.z-cap),p.at(clay),p.at(clay-depth*0.044),
                    p.at(shale),p.at(base+block.half*0.006),p.at(base)]
        }
        var a = layers(rim[0].0)
        for i in rim.indices {
            let j = (i+1)%rim.count
            let b = layers(rim[j].0)
            let colors = rim[i].1 || rim[j].1 ? wet : dry
            let delta = b[0]-a[0]
            let n = Vec(-delta.y,delta.x).unit
            for layer in colors.indices {
                quad(a[layer],b[layer],a[layer+1],b[layer+1],colors[layer],n)
            }
            a = b
        }
        let x = block.half, y = block.top, z = -block.back
        quad(Vec(-x,z,base),Vec(x,z,base),Vec(-x,y,base),Vec(x,y,base),0x353741,Vec(0,0,-1))
    }

    mutating func building(_ b: Building) {
        for item in b.parts {
            for f in item.faces {
                let p = f.points
                for i in 2..<p.count {
                    triangle(p[0],p[i-1],p[i],item.material.color,f.normal)
                }
            }
        }
    }

    mutating func bridge(_ island: Island, hole: Hole) {
        guard let index = hole.lakes.firstIndex(where: { $0.islet != nil }) else { return }
        let w = island.halfWidth, y = island.landing.y, x0 = island.approach.x
        let dx = (island.landing.x-x0)/26
        let base = hole.waterLevel(index)-0.08
        for i in 0..<26 {
            let x = x0+dx*Double(i)
            let h = hole.deckHeight(x)+0.018, h2 = hole.deckHeight(x+dx)+0.018
            let a = Vec(x,y-w,h), b = Vec(x,y+w,h)
            let c = Vec(x+dx,y-w,h2), d = Vec(x+dx,y+w,h2)
            let wood: UInt32 = i%3 == 1 ? 0xefb769 : 0xffd58a
            quad(a,b,c,d,wood,Vec(h-h2,0,dx).unit)
            for side in [-1.0,1.0] {
                let l = side < 0 ? a : b, r = side < 0 ? c : d
                quad(l,r,l.at(h-0.26),r.at(h2-0.26),0x815137,Vec(0,side))
                if i%4 == 1 && h > base+0.32 {
                    for t in 0..<4 {
                        let theta = Double(t) * .pi/2
                        let p = Vec(x,l.y,h-0.20)+Vec(cos(theta),sin(theta))*0.20
                        let q = Vec(x,l.y,h-0.20)+Vec(-sin(theta),cos(theta))*0.20
                        quad(p,q,p.at(base),q.at(base),0x72472d,Vec(cos(theta),sin(theta)))
                    }
                }
            }
        }
    }
}

extension Material {
    public var color: UInt32 {
        switch self {
        case .plaster: return 0xfff8df
        case .tile: return 0xf54e23
        case .glass: return 0x46ddf9
        case .slate: return 0x405276
        case .rock: return 0x444866
        case .blade: return 0xfff6d4
        case .brass: return 0xffc137
        case .timber: return 0x976239
        case .canvas: return 0xfffdf1
        case .hull: return 0xd6361c
        }
    }
}

/// One small tree model per species, then an instance per actual specimen.
public struct Grove: Sendable {
    public struct Instance: Sendable {
        var position: SIMD4<Float>
        var shape: SIMD4<Float>
    }
    public let model: [CourseVertex]
    public let instances: [Instance]

    public init(kind: Species, trees: [Tree]) {
        instances = trees.filter { $0.kind == kind }.map {
            Instance(position:SIMD4(Float($0.p.x),Float($0.p.y),Float($0.p.z),1),
                     shape:SIMD4(Float($0.radius),Float($0.radius),Float($0.height),Float(0.96+0.10*sin($0.p.x))))
        }
        var result = SolidMesh()
        let count = 9
        let pine = kind == .pine || kind == .cypress
        let tint: UInt32 = kind == .orange ? 0x299942 : (pine ? 0x086146 : 0x07854e)
        func radial(_ j: Int) -> Vec {
            let a = Double(j)*2 * .pi / Double(count)
            return Vec(cos(a),sin(a))
        }
        for j in 0..<count {
            let u = radial(j), v = radial(j+1)
            result.quad((u*0.115).at(-0.03),(v*0.115).at(-0.03),(u*0.115).at(0.66),(v*0.115).at(0.66),
                        0x8a552b,(u+v).unit)
            if pine {
                for layer in 0..<3 {
                    let z = 0.20+Double(layer)*0.19
                    let r = 1-Double(layer)*0.21
                    result.triangle((u*r).at(z),(v*r).at(z),Vec(0,0,z+0.42),
                                    layer == 1 ? 0x12885a : tint,(u+v).at(1).unit)
                }
            } else {
                for l in 0..<5 {
                    func at(_ level: Int, _ unit: Vec) -> Vec {
                        let phi = Double.pi*(Double(level)/5-0.5)
                        return (unit*cos(phi)).at(0.675+0.325*sin(phi))
                    }
                    let a = at(l,u), b = at(l,v), c = at(l+1,u), d = at(l+1,v)
                    let n = (a+b+c+d-Vec(0,0,2.7)).unit
                    result.quad(a,b,c,d,tint,n)
                }
                if kind == .orange && j%2 == 0 {
                    let p = (u*0.97).at(0.72)
                    let t = Vec(-u.y,u.x)*0.11
                    result.quad(p-t,p+Vec(0,0,0.055),p-Vec(0,0,0.055),p+t,0xff8b19,u)
                }
            }
        }
        model = result.vertices
    }
}
