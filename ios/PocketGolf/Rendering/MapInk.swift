import CoreGraphics
import Foundation
import PocketGolfCore

extension Vec {
    var cg: CGPoint { CGPoint(x:x,y:y) }
}

func ink(_ rgb: UInt32, _ opacity: CGFloat = 1) -> CGColor {
    CGColor(red:CGFloat((rgb >> 16) & 255)/255,green:CGFloat((rgb >> 8) & 255)/255,
            blue:CGFloat(rgb & 255)/255,alpha:opacity)
}

extension CGContext {
    func coat(_ path: CGPath, _ color: CGColor) {
        addPath(path)
        setFillColor(color)
        fillPath(using:.evenOdd)
    }

    func outline(_ path: CGPath, _ color: CGColor, _ width: CGFloat) {
        addPath(path)
        setStrokeColor(color)
        setLineWidth(width)
        strokePath()
    }

    func dot(_ p: CGPoint, _ r: CGFloat, _ color: CGColor, aspect: CGFloat = 1) {
        setFillColor(color)
        fillEllipse(in:CGRect(x:p.x-r,y:p.y-r*aspect,width:r*2,height:r*2*aspect))
    }

    func line(_ p: CGPoint, _ q: CGPoint, _ color: CGColor, _ width: CGFloat) {
        setStrokeColor(color)
        setLineWidth(width)
        move(to:p)
        addLine(to:q)
        strokePath()
    }
}

extension CGMutablePath {
    func polygon(_ vertices: [Vec]) {
        guard let first = vertices.first else { return }
        move(to:first.cg)
        for p in vertices.dropFirst() { addLine(to:p.cg) }
        closeSubpath()
    }
}

extension Camera {
    var planTransform: CGAffineTransform {
        let p = project(Vec())
        return CGAffineTransform(a:ca*scale,b: -sa*scale,c: -sa*scale,d: -ca*scale,tx:p.x,ty:p.y)
    }
}

private struct Palette {
    let rough, fringe, cut, stripe: CGColor
    init(_ id: String) {
        let tones: [UInt32]
        switch id {
        case "TIDE","CRESCENT","REEFS": tones = [0x0cc47b,0x54e937,0xb1fa46,0x96f044]
        case "PINES","MILL": tones = [0x00ae69,0x49db55,0x9ef548,0x81ee45]
        case "GROVE": tones = [0x20c96a,0x92e534,0xc6fa49,0xacf33c]
        case "ISLE","MIRROR": tones = [0x11ca83,0x5ee949,0xacfa46,0x8af139]
        case "SHELL","SPIT","SALT": tones = [0x62d386,0x7dec38,0xc2f547,0xabf338]
        case "CLIFF","BEACON": tones = [0x00b790,0x39df6d,0x9af349,0x78eb49]
        default: tones = [0x10cb81,0x64ee58,0xb5fa54,0x96f246]
        }
        rough = ink(tones[0])
        fringe = ink(tones[1])
        cut = ink(tones[2])
        stripe = ink(tones[3])
    }
}

private struct Basin {
    let shore: Shore
    let edge = CGMutablePath()
    let lines = CGMutablePath()
    let light = CGMutablePath()

    init(_ shore: Shore, seed: Int, water: Bool) {
        self.shore = shore
        edge.polygon(shore.outline)
        if let island = shore.islet { edge.polygon(island.bank.outline) }
        let bounds = edge.boundingBoxOfPath
        var rng = UInt64(seed+1)
        func unit() -> CGFloat {
            rng = rng &* 6364136223846793005 &+ 1442695040888963407
            return CGFloat(rng >> 40)/16777216
        }
        if water {
            let u = CGFloat(bounded(shore.span*0.092,0.54,4.8))
            var y = bounds.minY
            while y < bounds.maxY {
                var x = bounds.minX+unit()*u*2
                while x < bounds.maxX {
                    let length = u*(0.47+unit()*2.15)
                    let line = unit() < 0.24 ? light : lines
                    let dy = y+unit()*u*0.26
                    line.move(to:CGPoint(x:x,y:dy))
                    line.addQuadCurve(to:CGPoint(x:x+length,y:dy+u*(unit()-0.5)*0.1),
                                      control:CGPoint(x:x+length*0.55,y:dy+u*0.08))
                    x += length+u*(0.85+unit()*3.4)
                }
                y += u*0.84
            }
        } else {
            let span = CGFloat(shore.span)
            let sign: CGFloat = shore.bend < 0 ? 1 : -1
            var y = bounds.minY-span
            while y < bounds.maxY+span {
                lines.move(to:CGPoint(x:bounds.minX,y:y))
                lines.addCurve(to:CGPoint(x:bounds.maxX,y:y+sign*span*0.14),
                               control1:CGPoint(x:bounds.minX+bounds.width*0.35,y:y+sign*span*0.63),
                               control2:CGPoint(x:bounds.midX,y:y-sign*span*0.5))
                y += max(0.24,span*0.105)
            }
        }
    }

    func fill(_ context: CGContext, water: Bool, id: String, ppm: CGFloat, atlas: Bool) {
        let span = CGFloat(shore.span)
        let masonry = shore.style == .pan || shore.style == .quay
        let lip: CGFloat = water ? (masonry ? 0.74 : min(span*0.06,1.25)) : min(0.87,span*0.21)
        context.outline(edge, water ? (masonry ? ink(0xffd492) : ink(0x16724c)) : ink(0x236833,0.65),
                        lip*(water ? 2 : 0.62))
        let deep: UInt32 = shore.style == .pan ? 0x1fbfd4 : (id == "ISLE" ? 0x097bda : 0x078bd9)
        context.coat(edge,ink(water ? deep : 0xffe5a2))
        context.saveGState()
        context.addPath(edge)
        context.clip(using:.evenOdd)
        if water {
            let shallow = masonry ? 2.85 : min(13,max(1.4,span*0.29))
            for i in 1...5 {
                context.outline(edge,ink(0x1beadb,0.26),2*shallow*CGFloat(6-i)/5)
            }
            context.outline(edge,ink(0x8affef,0.66),lip*1.5)
            context.saveGState()
            context.translateBy(x: -lip*0.48,y:lip*0.83)
            context.outline(edge,ink(0x005175,0.4),lip*1.38)
            context.restoreGState()
            if atlas || span*ppm > 17 {
                let w = min(0.24,max(0.053,span*0.0054))
                context.outline(lines,ink(0x11ccef,0.38),w)
                context.outline(light,ink(0xcaffff,0.75),w*1.22)
            }
            if shore.style == .pan {
                for i in -1...1 {
                    let x = shore.x+Double(i)*shore.rx*0.48
                    context.line(Vec(x,shore.lower.y).cg,Vec(x,shore.upper.y).cg,ink(0xf3ffff,0.8),0.62)
                }
            }
        } else {
            context.outline(edge,ink(0xedac56,0.4),lip*2.8)
            context.saveGState()
            context.translateBy(x: -lip*0.48,y:lip*0.62)
            context.outline(edge,ink(0x9b592e,0.58),lip*1.26)
            context.restoreGState()
            context.outline(edge,ink(0xbf833c),lip*0.45)
            if atlas || span*ppm > 13 { context.outline(lines,ink(0xc78845,0.32),max(0.04,span*0.031)) }
        }
        context.restoreGState()
    }
}

/// Immutable metre-space artwork. The vector plan and the Metal diffuse atlas
/// are painted from the same paths. Transforms are applied only at draw time.
final class MapInk {
    private let hole: Hole
    private let block: CourseBlock
    private let palette: Palette
    private let fairway = CGMutablePath()
    private let firstCut = CGMutablePath()
    private let stripes = CGMutablePath()
    private let green = CGMutablePath()
    private let island = CGMutablePath()
    private let tee: CGRect
    private let pits, water: [Basin]
    private let markers = CGMutablePath()
    private let unit: CGFloat

    init(_ h: Hole) {
        hole = h
        block = CourseBlock(hole:h)
        palette = Palette(h.id)
        let u = bounded(h.length/235,0.13,1)
        unit = u
        let tx = min(6,h.width*0.17), ty = min(4,h.length*0.06)
        tee = CGRect(x: -tx,y: -ty,width:2*tx,height:2*ty)
        pits = h.traps.map { Basin($0,seed:h.index,water:false) }
        water = h.lakes.enumerated().map { Basin($0.element,seed:h.index*1337+33+$0.offset,water:true) }
        green.polygon(h.green.outline)
        if let isle = h.island { island.polygon(isle.bank.outline) }
        let start = h.cuts[0].y, finish = h.cuts[h.cuts.count-1].y
        let count = Int(ceil((finish-start)/(h.length < 50 ? 2.7 : 11)))
        let step = (finish-start)/Double(count)
        let phase = Double(h.index)*2.37
        var blade: [Vec] = [], outer: [Vec] = []
        func edge(_ y: Double, _ sign: Double) -> Vec {
            let c = h.fairway(y)
            return Vec(c.center+sign*c.half,y)
        }
        func stripe(_ i: Int) -> [Vec] {
            var line: [Vec] = []
            let shift = h.index%2 == 0 ? 0.64 : -0.64
            for j in 0...16 {
                let f = Double(j)/16
                let y = start+Double(i)*step + (i == 0 || i == count ? 0 : shift*step*(f-0.5))
                let c = h.fairway(y)
                line.append(Vec(c.center+c.half*(2*f-1),y))
            }
            return line
        }
        for sign in [-1.0,1.0] {
            for j in 0...count*6 {
                let y = start+Double(sign < 0 ? j : count*6-j)*step/6
                blade.append(edge(y,sign))
            }
            for j in 0...108 {
                let t = Double(sign < 0 ? j : 108-j)/108
                let y = -h.margin*0.6+t*(h.length+h.margin*1.2)
                let gap = u*(24+8*cos(y*0.093+phase)+5*sin(y*0.157))
                outer.append(edge(y,sign)+Vec(sign*gap))
            }
            for j in 0...Int(ceil((h.length+2*h.margin)/(14*u))) {
                let p = Vec(sign*h.width, -h.margin+Double(j)*14*u)
                if p.y <= h.length+h.margin && !h.lakes.contains(where: { $0.contains(p) }) {
                    markers.addEllipse(in:CGRect(x:p.x-u,y:p.y-u,width:u*2,height:u*2))
                }
            }
        }
        firstCut.polygon(outer)
        fairway.polygon(blade)
        for i in stride(from:0,to:count,by:2) {
            let a = stripe(i), b = stripe(i+1)
            var poly = a
            for j in 1..<6 { poly.append(edge(a[16].lerp(to:b[16],t:Double(j)/6).y,1)) }
            poly.append(contentsOf:b.reversed())
            for j in 1..<6 { poly.append(edge(b[0].lerp(to:a[0],t:Double(j)/6).y,-1)) }
            stripes.polygon(poly)
        }
    }

    func paint(_ c: CGContext, camera: Camera, atlas: Bool = false) {
        c.saveGState()
        defer { c.restoreGState() }
        let ppm = CGFloat(camera.scale)
        c.concatenate(camera.planTransform)
        let rect = CGRect(x: -block.half,y: -block.back,width:block.half*2,height:block.extent)
        c.clip(to:rect)
        c.setLineCap(.round)
        c.setLineJoin(.round)
        c.setFillColor(palette.rough)
        c.fill(rect)
        c.coat(firstCut,ink(0x89ff76,0.17))
        c.outline(fairway,palette.fringe,7*unit)
        c.coat(fairway,palette.cut)
        c.coat(stripes,palette.stripe)
        c.coat(island,palette.cut)
        c.outline(green,ink(0x76eb36),6*unit)
        c.coat(green,ink(0xd6ff49))
        for item in pits { item.fill(c,water:false,id:hole.id,ppm:ppm,atlas:atlas) }
        for item in water { item.fill(c,water:true,id:hole.id,ppm:ppm,atlas:atlas) }
        c.setStrokeColor(ink(0x42d365))
        c.setLineWidth(unit)
        c.stroke(tee)
        c.setFillColor(ink(0x6be945))
        c.fill(tee)
        c.dot(CGPoint(x:tee.minX*0.82,y:0),unit,ink(0xffffff))
        c.dot(CGPoint(x:tee.maxX*0.82,y:0),unit,ink(0xffffff))
        c.coat(markers,ink(0xffffff))
        if let deck = hole.island { drawDeck(c,deck,atlas:atlas) }
        scenery(c,atlas:atlas)
    }

    private func drawDeck(_ c: CGContext, _ deck: Island, atlas: Bool) {
        let x = deck.approach.x
        let w = deck.halfWidth
        let y = deck.approach.y-w
        let d = deck.landing.x-x
        c.setFillColor(ink(0x023744,0.36))
        c.fill(CGRect(x:x+0.6,y:y-0.8,width:d,height:w*2))
        if atlas { return }
        c.setFillColor(ink(0x754424))
        c.fill(CGRect(x:x,y:y,width:d,height:w*2))
        let stride = d/26
        for j in 0..<26 {
            c.setFillColor(ink(j%3 == 1 ? 0xefb769 : 0xffd58a))
            c.fill(CGRect(x:x+Double(j)*stride+0.045,y:y+0.11,width:stride-0.09,height:w*2-0.22))
        }
    }

    private func scenery(_ c: CGContext, atlas: Bool) {
        let visible = c.boundingBoxOfClipPath
        let shadow = ink(0x064737,0.32)
        for t in hole.trees {
            let r = CGFloat(t.radius)
            if !visible.insetBy(dx: -r*4,dy: -r*4).contains(t.p.cg) { continue }
            let p = t.p.cg
            c.dot(CGPoint(x:p.x+r*0.78,y:p.y-r*0.62),r*1.14,shadow,aspect:0.88)
            if atlas { continue }
            let orange = t.kind == .orange
            let pine = t.kind == .pine || t.kind == .cypress
            c.dot(p,r,ink(orange ? 0x117947 : 0x005344))
            c.dot(CGPoint(x:p.x-r*0.09,y:p.y+r*0.08),r*0.78,ink(pine ? 0x087955 : 0x008d60))
            c.dot(CGPoint(x:p.x-r*0.22,y:p.y+r*0.18),r*0.53,ink(orange ? 0x5bba41 : 0x10ac71))
            if orange {
                c.dot(CGPoint(x:p.x-r*0.27,y:p.y+r*0.26),r*0.16,ink(0xff9221))
                c.dot(CGPoint(x:p.x+r*0.34,y:p.y-r*0.15),r*0.14,ink(0xffbb2d))
            }
        }
        for b in hole.buildings {
            if let floor = b.parts.first?.faces.first {
                let path = CGMutablePath()
                path.polygon(floor.points)
                c.saveGState()
                c.translateBy(x:b.height*0.18,y: -b.height*0.14)
                c.coat(path,shadow)
                c.restoreGState()
            }
            if atlas { continue }
            for item in b.parts {
                for face in item.faces where face.normal.z > 0.001 {
                    let path = CGMutablePath()
                    path.polygon(face.points)
                    c.coat(path,ink(item.material.color))
                    c.outline(path,ink(0x122a32,0.35),0.17)
                }
            }
        }
    }

    func atlas() -> CGImage? {
        let factor = min(1280/(2*block.half),2048/block.extent)
        let width = Int(ceil(2*block.half*factor)), height = Int(ceil(block.extent*factor))
        let bits = CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue
        guard let c = CGContext(data:nil,width:width,height:height,bitsPerComponent:8,bytesPerRow:width*4,
                                space:CGColorSpaceCreateDeviceRGB(),bitmapInfo:bits) else { return nil }
        c.translateBy(x:0,y:CGFloat(height))
        c.scaleBy(x:1,y: -1)
        let size = Viewport(Double(width),Double(height))
        let camera = Camera(size:size,focus:Vec(-block.half,block.top),anchor:Vec(),scale:factor)
        paint(c,camera:camera,atlas:true)
        return c.makeImage()
    }
}
