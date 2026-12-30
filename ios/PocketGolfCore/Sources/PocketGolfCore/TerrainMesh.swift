import Foundation

public struct CourseBlock: Sendable {
    public let half, back, top, extent: Double
    public init(hole: Hole) {
        let border = hole.width*0.055
        half = hole.width+border
        back = hole.margin+border
        top = hole.length+back
        extent = top+back
    }
}

/// The Metal shader reads a packed_float3, two uchar4s and an ushort2.
/// Z stays in metres. Normal, surface, colour and texture coordinates use 12 bytes.
public struct CourseVertex: Sendable {
    var x, y, z: Float
    var normalAndMode, paint: UInt32
    var uv: UInt32
    var p: Vec { Vec(Double(x),Double(y),Double(z)) }

    init(_ p: Vec, _ n: Vec, mode: UInt32 = 0, color: UInt32, u: Double = 0, v: Double = 0) {
        x = Float(p.x)
        y = Float(p.y)
        z = Float(p.z)
        normalAndMode = Self.normal(n,mode)
        paint = color
        uv = UInt32((bounded(u)*65535).rounded()) | (UInt32((bounded(v)*65535).rounded()) << 16)
    }
    static func normal(_ n: Vec, _ mode: UInt32) -> UInt32 {
        let r = UInt32(bounded(n.x*127+128,0,255).rounded())
        let g = UInt32(bounded(n.y*127+128,0,255).rounded())
        let b = UInt32(bounded(n.z*127+128,0,255).rounded())
        return r | (g << 8) | (b << 16) | (mode << 24)
    }
    static func rgb(_ hex: UInt32) -> UInt32 {
        ((hex >> 16) & 255) | (hex & 0xff00) | ((hex & 255) << 16)
    }
}

public struct TerrainTile: Sendable {
    let center, radius: Vec
    public let near, far: Range<Int>

    public func visible(_ c: Camera) -> Bool {
        // Conservative homogeneous bounds. A tile straddling the near clip
        // plane remains visible, even if its centre would project behind us.
        let d = center-c.focus
        let f = c.sa*d.x+c.ca*d.y
        let rf = abs(c.sa)*radius.x + abs(c.ca)*radius.y
        let rz = radius.z*c.relief
        let w = 1 + c.lens*(f*c.sp-d.z*c.relief*c.cp)
        let rw = abs(c.lens)*(rf*abs(c.sp)+rz*abs(c.cp))+0.0001
        if w+rw <= 0 { return false }
        let ax = 2*c.anchor.x/c.size.width-1, ay = 1-2*c.anchor.y/c.size.height
        let sx = 2*c.scale/c.size.width, sy = 2*c.scale/c.size.height
        let ex = sx*(abs(c.ca)*radius.x+abs(c.sa)*radius.y)
        if abs(ax*w+sx*(d.x*c.ca-d.y*c.sa)) > w+ex+(1+abs(ax))*rw { return false }
        let ey = sy*(rf*abs(c.cp)+rz*abs(c.sp))
        return abs(ay*w+sy*(f*c.cp+d.z*c.relief*c.sp)) <= w+ey+(1+abs(ay))*rw
    }
}

public struct TerrainMesh: Sendable {
    public let vertices: [CourseVertex]
    public let near, far: [UInt32]
    public let tiles: [TerrainTile]
    public let spacing: Double
    public let solids: [CourseVertex]

    public init(hole: Hole) throws {
        let mesh = Grid(hole)
        try mesh.build()
        vertices = mesh.points
        near = mesh.near
        far = mesh.far
        tiles = mesh.tiles
        spacing = mesh.block.half*2/Double(mesh.nx)
        var props = SolidMesh()
        props.section(rim:mesh.rim,base:mesh.base,block:mesh.block)
        for b in hole.buildings { props.building(b) }
        if let bridge = hole.island { props.bridge(bridge,hole:hole) }
        solids = props.vertices
    }
}

private final class Grid {
    let hole: Hole
    let block: CourseBlock
    let nx, ny, pitch: Int
    var points: [CourseVertex] = []
    var wet: [Int]
    var fine: [Bool]
    var edges: [UInt64:Int] = [:]
    var near: [UInt32] = [], far: [UInt32] = []
    var tiles: [TerrainTile] = []
    var rim: [(Vec,Bool)] = []
    var base = Double.infinity

    init(_ hole: Hole) {
        self.hole = hole
        let block = CourseBlock(hole:hole)
        self.block = block
        nx = hole.length < 50 ? 100 : (hole.par == 3 ? 132 : 144)
        ny = Int(ceil(Double(nx)*block.extent/(4*block.half)))*2
        pitch = nx+1
        wet = [Int](repeating:-1,count:pitch*(ny+1))
        fine = [Bool](repeating:false,count:nx*ny/4)
        points.reserveCapacity(wet.count+2048)
        near.reserveCapacity(nx*ny*6+4096)
        far.reserveCapacity(nx*ny*2)
    }

    // Bias samples towards the green, the centre strip, and the bunker lips.
    private func axis(_ start: Double, _ range: Double, _ count: Int, horizontal: Bool) -> [Double] {
        let n = count*4
        var sum = [Double](repeating:0,count:n+1)
        for i in 1...n {
            let a = start+range*(Double(i)-0.5)/Double(n)
            let focus = horizontal ? 0 : hole.length
            var extra = max(0,1-abs(a-focus)/(horizontal ? hole.width : 3*hole.green.ry))
            for trap in hole.traps {
                let center = horizontal ? trap.x : trap.y
                let width = horizontal ? trap.rx : trap.ry
                extra = max(extra,1.65*(1-abs(a-center)/(2.2*width)))
            }
            sum[i] = sum[i-1]+1+extra
        }
        var k = 1
        return (0...count).map { i in
            let t = sum[n]*Double(i)/Double(count)
            while k < n && sum[k] < t { k += 1 }
            let f = Double(k-1)+(t-sum[k-1])/(sum[k]-sum[k-1])
            return start + range*f/Double(n)
        }
    }

    private func vertex(_ p: Vec, water: Bool, depth: Double = 0, sand: Double = 0) -> CourseVertex {
        let tone = UInt32(bounded(depth)*255) | (UInt32(bounded(sand)*255) << 8)
        return CourseVertex(p,Vec(0,0,1),mode:water ? 2 : 1,color:tone,
                            u:0.5+p.x/(2*block.half),v:(block.top-p.y)/block.extent)
    }

    func build() throws {
        let xs = axis(-block.half,2*block.half,nx,horizontal:true)
        let ys = axis(block.top,-block.extent,ny,horizontal:false)
        for j in 0...ny {
            try Task.checkCancellation()
            for i in 0...nx {
                let k = j*pitch+i
                let p = Vec(xs[i],ys[j])
                var depth = 0.0, sand = 0.0
                for (n,lake) in hole.lakes.enumerated() where lake.near(p,pad:1) {
                    let d = lake.waterDistance(p)
                    if d >= 0 { continue }
                    wet[k] = n
                    depth = -d/min(10,lake.span*0.44)
                    break
                }
                if wet[k] < 0 {
                    for trap in hole.traps where trap.near(p,pad:1.5) {
                        sand = max(sand,0.5-trap.bankDistance(p)*0.8)
                    }
                }
                let z = wet[k] < 0 ? hole.bedHeight(p) : hole.waterLevel(wet[k])
                base = min(base,z)
                points.append(vertex(p.at(z),water:wet[k] >= 0,depth:depth,sand:sand))
            }
        }
        base -= max(2.2,block.half*0.088)
        for j in 0...ny {
            for i in 0...nx {
                let k = j*pitch+i
                if wet[k] >= 0 { continue }
                let l = points[i > 0 ? k-1 : k].p, r = points[i < nx ? k+1 : k].p
                let u = points[j > 0 ? k-pitch : k].p, d = points[j < ny ? k+pitch : k].p
                let n = Vec((l.z-r.z)/(r.x-l.x),(d.z-u.z)/(u.y-d.y),1).unit
                points[k].normalAndMode = CourseVertex.normal(n,1)
            }
        }
        for j in stride(from:0,to:ny,by:2) {
            for i in stride(from:0,to:nx,by:2) {
                let k = j*pitch+i, b = j/2*(nx/2)+i/2
                for v in 0...2 {
                    for u in 0...2 {
                        let p = k+v*pitch+u
                        if wet[p] != wet[k] || points[p].paint & 0xff00 != 0 { fine[b] = true }
                    }
                }
            }
        }
        for j in stride(from:0,to:ny,by:24) {
            try Task.checkCancellation()
            for i in stride(from:0,to:nx,by:24) {
                let i1 = min(nx,i+24), j1 = min(ny,j+24)
                let a = near.count, b = far.count
                var low = Double.infinity, high = -Double.infinity
                for v in j...j1 {
                    for u in i...i1 {
                        let z = Double(points[v*pitch+u].z)
                        low = min(low,z)
                        high = max(high,z)
                    }
                }
                triangulate(i,j,i1,j1)
                let center = Vec(xs[i]+xs[i1],ys[j]+ys[j1],high+low)*0.5
                let radius = Vec(xs[i1]-xs[i],ys[j]-ys[j1],high-low)*0.5
                tiles.append(TerrainTile(center:center,radius:radius,near:a..<near.count,far:b..<far.count))
            }
        }
        for i in 0..<nx { border(i,i+1) }
        for j in 0..<ny { border(j*pitch+nx,(j+1)*pitch+nx) }
        for i in stride(from:nx,to:0,by:-1) { border(ny*pitch+i,ny*pitch+i-1) }
        for j in stride(from:ny,to:0,by:-1) { border(j*pitch,(j-1)*pitch) }
    }

    private func border(_ a: Int, _ b: Int) {
        rim.append((points[a].p,wet[a] >= 0))
        if (wet[a] < 0) != (wet[b] < 0) {
            let edge = bank(a,b)
            rim.append((points[edge].p,false))
        }
    }

    private func bank(_ a: Int, _ b: Int) -> Int {
        let land = wet[a] < 0 ? a : b, water = wet[a] < 0 ? b : a
        let key = (UInt64(land) << 32) | UInt64(water)
        if let index = edges[key] { return index }
        let basin = hole.lakes[wet[water]]
        let start = points[land].p, end = points[water].p
        var lo = 0.0, hi = 1.0
        for _ in 0..<10 {
            let t = (lo+hi)*0.5
            if basin.waterDistance(start.lerp(to:end,t:t)) < 0 { hi = t } else { lo = t }
        }
        let p = start.lerp(to:end,t:(lo+hi)*0.5).at(end.z)
        let k = points.count
        points.append(vertex(p,water:false))
        points.append(vertex(p,water:true))
        edges[key] = k
        return k
    }

    private func face(_ a: Int, _ b: Int, _ c: Int) {
        near.append(UInt32(a)); near.append(UInt32(b)); near.append(UInt32(c))
    }

    private func split(_ tip: Int, _ b: Int, _ c: Int, _ wetTip: Bool) {
        let x = bank(tip,b), y = bank(tip,c)
        let t = wetTip ? 1 : 0
        face(tip,x+t,y+t)
        face(b,c,y+1-t)
        face(b,y+1-t,x+1-t)
    }

    private func cut(_ a: Int, _ b: Int, _ c: Int) {
        let wa = wet[a] >= 0, wb = wet[b] >= 0, wc = wet[c] >= 0
        if wa == wb && wa == wc { face(a,b,c) }
        else if wa == wb { split(c,a,b,wc) }
        else if wb == wc { split(a,b,c,wa) }
        else { split(b,c,a,wb) }
    }

    private func coarse(_ a: Int, _ b: Int, _ c: Int) {
        far.append(UInt32(a)); far.append(UInt32(b)); far.append(UInt32(c))
    }

    private func stitch(_ a: Int, _ b: Int, _ center: Int, _ detailed: Bool) {
        if detailed {
            coarse(a,(a+b)/2,center)
            coarse((a+b)/2,b,center)
        } else { coarse(a,b,center) }
    }

    private func triangulate(_ x0: Int, _ y0: Int, _ x1: Int, _ y1: Int) {
        let columns = nx/2
        for j in stride(from:y0,to:y1,by:2) {
            for i in stride(from:x0,to:x1,by:2) {
                let k = j*pitch+i, b = j/2*columns+i/2, start = near.count
                for v in 0..<2 {
                    for u in 0..<2 {
                        let p = k+v*pitch+u
                        cut(p,p+pitch,p+1)
                        cut(p+1,p+pitch,p+pitch+1)
                    }
                }
                if fine[b] {
                    far.append(contentsOf: near[start...])
                    continue
                }
                let top = j == 0 || fine[b-columns], bottom = j == ny-2 || fine[b+columns]
                let left = i == 0 || fine[b-1], right = i == nx-2 || fine[b+1]
                let c = k+2*pitch
                if !top && !bottom && !left && !right {
                    coarse(k,c,k+2)
                    coarse(k+2,c,c+2)
                } else {
                    let mid = k+pitch+1
                    stitch(k,c,mid,left)
                    stitch(c,c+2,mid,bottom)
                    stitch(c+2,k+2,mid,right)
                    stitch(k+2,k,mid,top)
                }
            }
        }
    }
}
