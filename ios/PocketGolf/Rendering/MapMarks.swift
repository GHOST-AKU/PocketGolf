import UIKit
import PocketGolfCore

/// Point-resolution overlay. The ball, target, guide and walk all go through
/// the same projection as the GPU, including any perspective divide.
final class MapMarks: UIView {
    var camera: Camera?
    var state: MapState?
    private let white = ink(0xffffff)
    private let dark = ink(0x101410)
    private let blue = ink(0x154dff)
    private let red = ink(0xff3c14)

    override func draw(_ rect: CGRect) {
        guard let c = UIGraphicsGetCurrentContext(), let s = state, let cam = camera else { return }
        c.setLineCap(.round)
        c.setLineJoin(.round)
        let h = s.hole
        let point = s.flight?.shot.point(at:s.frame) ?? s.player
        let ball = cam.project(h.world(point))
        let cup = cam.project(h.world(h.cup))
        let close = (point-h.cup).length < 0.75
        let smallest: Double = s.guide ? 1.55 : 3.7
        let ballScale = max(smallest/GolfBall.radius,cam.scale/max(0.08,ball.z))
        let cupScale = close ? ballScale : max(smallest/GolfBall.radius,cam.scale/max(0.08,cup.z))
        let ballR = CGFloat(ballScale*GolfBall.radius)
        let cupR = CGFloat(cupScale*GolfBall.cupRadius)

        if !s.guide && s.flight == nil && s.route == nil && h.lie(s.player) == .green && cam.pitch < 0.5 {
            greenGrid(c,h,cam)
        }

        if let route = s.route {
            drawRoute(c,route:route,hole:h,cam:cam,progress:s.walkProgress ?? 0)
        } else if let shot = s.forecast, s.flight == nil && !s.guide {
            forecast(c,shot,h,cam)
        } else if let flight = s.flight {
            trail(c,flight,cam,s.frame)
        }

        if cup.z > 0.08 && bounds.insetBy(dx:-100,dy:-100).contains(cup.cg) {
            flag(c,cup.cg,r:cupR,tilt:cam.cp,small:s.guide,close:close && cam.scale > 125)
        }
        if ball.z > 0.08 {
            if let flight = s.flight, point.z > 0.12 {
                let shadow = cam.project(h.world(point.at(0)))
                if shadow.z > 0.08 {
                    c.dot(shadow.cg,ballR+min(6,point.z*0.21),ink(0x10250d,0.26),aspect:0.62)
                }
                if let hit = flight.shot.impacts.last(where: { Double($0.index) <= s.frame }),
                   s.frame-Double(hit.index) < 26 {
                    let center = cam.project(flight.world[min(hit.index,flight.world.count-1)])
                    let t = (s.frame-Double(hit.index))/26
                    c.setStrokeColor(ink(0xffffff,1-t))
                    c.setLineWidth(2)
                    c.strokeEllipse(in:circle(center.cg,8+23*t))
                }
            }
            let drop: Double
            if let f = s.flight, f.shot.holed, let i = f.shot.cupIndex {
                drop = bounded((s.frame-Double(i))/Double(max(1,f.shot.path.count-1-i)))
            } else { drop = s.holeOnly ? 1 : 0 }
            drawBall(c,at:ball.cg,r:ballR,drop:drop,cup:cup.cg,cupR:cupR,tilt:cam.cp)
        }
        if let station = s.probe {
            let mark = cam.project(h.world(station))
            if mark.z > 0.08 {
                c.dot(mark.cg,10,white)
                c.dot(mark.cg,7,red)
                c.dot(mark.cg,2,white)
            }
        }
        let local = cam.scale/max(0.15,ball.z)
        if !s.holeOnly && bounds.width > 140 { ruler(c,local,small:s.guide) }
    }

    private func circle(_ p: CGPoint, _ r: CGFloat, _ aspect: CGFloat = 1) -> CGRect {
        CGRect(x:p.x-r,y:p.y-r*aspect,width:2*r,height:2*r*aspect)
    }

    private func forecast(_ c: CGContext, _ shot: Shot, _ h: Hole, _ cam: Camera) {
        let line = CGMutablePath()
        let step = max(1,shot.path.count/140)
        var started = false
        for i in stride(from:0,to:shot.path.count,by:step) {
            let p = shot.path[i].at(0)
            let xy = cam.project(cam.pitch == 0 ? p : h.world(p))
            if xy.z < 0.09 { started = false; continue }
            if !started { line.move(to:xy.cg); started = true } else { line.addLine(to:xy.cg) }
        }
        let target = cam.project(h.world(shot.end))
        if started && target.z > 0.09 { line.addLine(to:target.cg) }
        let color = shot.lie.penalty || !shot.impacts.isEmpty ? red : blue
        c.outline(line,ink(0xffffff,0.86),3)
        c.setLineDash(phase:0,lengths:[4,5])
        c.outline(line,color,1.65)
        c.setLineDash(phase:0,lengths:[])
        if target.z > 0.09 {
            c.setStrokeColor(color)
            c.setLineWidth(1.6)
            c.strokeEllipse(in:circle(target.cg,11))
            c.dot(target.cg,4,white)
            c.dot(target.cg,2.6,color)
        }
    }

    private func drawRoute(_ c: CGContext, route: Route, hole: Hole, cam: Camera, progress: Double) {
        let path = CGMutablePath()
        var started = false
        for p in route.points {
            let v = cam.project(hole.world(p))
            if v.z < 0.08 { started = false; continue }
            if !started { path.move(to:v.cg); started = true } else { path.addLine(to:v.cg) }
        }
        c.outline(path,white,5)
        c.setLineDash(phase:0,lengths:[2,6])
        c.outline(path,blue,2.5)
        c.setLineDash(phase:0,lengths:[])
        let p = cam.project(hole.world(route.position(at:progress)))
        if p.z < 0.08 { return }
        c.dot(p.cg,16,ink(0x154dff,0.20))
        c.dot(p.cg,8.5,white)
        c.dot(p.cg,6,blue)
    }

    private func trail(_ c: CGContext, _ flight: Flight, _ cam: Camera, _ frame: Double) {
        let end = min(Int(frame),flight.world.count-1)
        let begin = max(0,end-62)
        guard end > begin else { return }
        let trail = CGMutablePath()
        var started = false
        for i in begin...end {
            let v = cam.project(flight.world[i])
            if v.z < 0.09 { started = false; continue }
            if started { trail.addLine(to:v.cg) }
            else { trail.move(to:v.cg); started = true }
        }
        c.outline(trail,ink(0x11240e,0.24),3.2)
        c.outline(trail,ink(0xffffff,0.93),1.65)
    }

    private func flag(_ c: CGContext, _ p: CGPoint, r: CGFloat, tilt: CGFloat, small: Bool, close: Bool) {
        let f = max(0.28,tilt)
        if !close {
            c.setLineWidth(1)
            c.setStrokeColor(ink(0xffffff,0.62))
            for radius in [r+5,r+12] { c.strokeEllipse(in:circle(p,radius,f)) }
        }
        c.dot(p,r+0.95,ink(0xffffff,0.92),aspect:f)
        c.dot(p,r,ink(0x182010),aspect:f)
        if close {
            c.dot(CGPoint(x:p.x,y:p.y+r*0.10),r*0.87,ink(0x050704),aspect:f)
            return
        }
        let height: CGFloat = small ? 22 : min(max(17,p.y-bounds.height*0.072),min(66,max(41,r*5.1)))
        let top = CGPoint(x:p.x,y:p.y-height)
        c.line(p,CGPoint(x:p.x+0.65*height,y:p.y+0.13*height),ink(0x1d310f,0.25),2)
        let banner = CGMutablePath()
        banner.move(to:top)
        banner.addLine(to:CGPoint(x:p.x+height*0.69,y:top.y+height*0.21))
        banner.addLine(to:CGPoint(x:p.x,y:top.y+height*0.43))
        banner.closeSubpath()
        c.coat(banner,red)
        c.line(p,top,dark,small ? 1.5 : 2.1)
    }

    private func drawBall(_ c: CGContext, at p: CGPoint, r: CGFloat, drop: Double, cup: CGPoint, cupR: CGFloat, tilt: CGFloat) {
        if drop >= 1 { return }
        c.saveGState()
        defer { c.restoreGState() }
        let sink = CGFloat(smooth((drop-0.48)/0.52))
        if sink > 0 {
            c.addEllipse(in:circle(cup,cupR,max(0.28,tilt)))
            c.clip()
        }
        let center = CGPoint(x:p.x,y:p.y+sink*cupR*1.65)
        c.dot(CGPoint(x:center.x+r*0.18,y:center.y+r*0.35),r*1.12,ink(0x132814,0.38),aspect:0.82)
        c.dot(center,r+0.55,ink(0x083324,0.33))
        c.dot(center,r,white)
        if r > 6 {
            c.setStrokeColor(ink(0xacbaba,0.68))
            c.setLineWidth(r*0.12)
            c.addArc(center:center,radius:r*0.91,startAngle:0.15,endAngle:2.55,clockwise:false)
            c.strokePath()
        }
        if sink > 0 { c.dot(center,r,ink(0x0d150f,0.82*sink)) }
    }

    private func greenGrid(_ c: CGContext, _ h: Hole, _ cam: Camera) {
        let spacing = max(0.1,min(3.0,48/cam.scale))
        let at = cam.focus
        let x = (at.x/spacing).rounded()*spacing, y = (at.y/spacing).rounded()*spacing
        let nx = min(10,Int(ceil(cam.size.width/(cam.scale*spacing))))+1
        let ny = min(14,Int(ceil(cam.size.height/(cam.scale*spacing))))+1
        let color = ink(0x395d11,0.42)
        for i in -nx...nx {
            for j in -ny...ny {
                let p = Vec(x+Double(i)*spacing,y+Double(j)*spacing)
                if !h.green.contains(p) { continue }
                let xy = cam.project(h.world(p))
                if !bounds.contains(xy.cg) { continue }
                let slope = h.slope(p)
                let strength = bounded(slope.length*42,0.23,1)
                let toward = cam.project(h.world(p+slope.unit*spacing))
                let dir = (toward-xy).at(0).unit
                let normal = Vec(-dir.y,dir.x)
                let tip = xy+dir*(4+6*strength)
                c.line((xy-dir*4).cg,tip.cg,color,1)
                c.line((tip-dir*3+normal*2).cg,tip.cg,color,1)
                c.line((tip-dir*3-normal*2).cg,tip.cg,color,1)
            }
        }
    }

    private func ruler(_ c: CGContext, _ ppm: Double, small: Bool) {
        guard ppm > 0, ppm.isFinite else { return }
        let target = (small ? 44.0 : 66.0)/ppm
        let magnitude = pow(10.0,floor(log10(target)))
        let amount = target/magnitude
        let metres = magnitude*(amount < 1.5 ? 1 : (amount < 3.5 ? 2 : (amount < 7.5 ? 5 : 10)))
        let width = CGFloat(metres*ppm)
        let x: CGFloat = 22, y = bounds.height*(small ? 0.91 : 0.79)
        let box = CGRect(x:x-7,y:y-24,width:width+14,height:31)
        c.coat(CGPath(roundedRect:box,cornerWidth:7,cornerHeight:7,transform:nil),ink(0xffffff,0.85))
        let caption = metres >= 1 ? String(format:"%.0f m",metres) : String(format:"%.0f cm",metres*100)
        (caption as NSString).draw(at:CGPoint(x:x,y:y-22),withAttributes:[
            .font:UIFont.monospacedDigitSystemFont(ofSize:11,weight:.medium),
            .foregroundColor:UIColor(cgColor:dark)
        ])
        c.line(CGPoint(x:x,y:y),CGPoint(x:x+width,y:y),dark,1.45)
        for i in 0...4 {
            let tx = x+width*CGFloat(i)/4
            c.line(CGPoint(x:tx,y:y),CGPoint(x:tx,y:y-(i%4 == 0 ? 5 : 2)),dark,1.25)
        }
    }
}
