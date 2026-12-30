import Foundation

public enum Lens: String, Codable, CaseIterable, Identifiable, Sendable {
    case cinema = "电影", tee = "球后", follow = "追球", garden = "箱庭", side = "侧看", plan = "俯视"
    public var id: String { rawValue }
    public var symbol: String {
        switch self {
        case .cinema: return "film"
        case .tee: return "flag"
        case .follow: return "scope"
        case .garden: return "cube"
        case .side: return "mountain.2"
        case .plan: return "map"
        }
    }
}

public struct Orbit: Equatable, Sendable {
    public var tilt: Double
    public var yaw: Double
    public var zoom: Double
    public var pitch: Double

    public init(tilt: Double = 0, yaw: Double = -0.54, zoom: Double = 1, pitch: Double = 0.99) {
        self.tilt = tilt
        self.yaw = yaw
        self.zoom = zoom
        self.pitch = pitch
    }
}

public struct Viewport: Sendable, Equatable {
    public let width, height: Double
    public init(_ width: Double, _ height: Double) {
        self.width = max(1,width)
        self.height = max(1,height)
    }
    public var center: Vec { Vec(width*0.5,height*0.5) }
}

/// Points and metres stay separate. At zero tilt the view is an exact
/// orthographic projection, including on the first and last replay frames.
public struct Camera: Equatable, Sendable {
    public let size: Viewport
    public let focus: Vec
    public var anchor: Vec
    public let scale, heading, pitch, lens, relief: Double
    public let ca, sa, cp, sp: Double

    public init(size: Viewport, focus: Vec, anchor: Vec, scale: Double, heading: Double = 0,
                pitch: Double = 0, lens: Double = 0, relief: Double = 1) {
        self.size = size
        self.focus = focus
        self.anchor = anchor
        self.scale = scale
        self.heading = heading
        self.pitch = pitch
        self.lens = lens
        self.relief = relief
        ca = cos(heading)
        sa = sin(heading)
        cp = cos(pitch)
        sp = sin(pitch)
    }

    /// The return Z is the homogeneous divisor. Reject annotations behind the lens.
    public func project(_ world: Vec) -> Vec {
        let d = world-focus
        let forward = sa*d.x + ca*d.y
        let z = d.z*relief
        let w = 1 + lens*(forward*sp - z*cp)
        let s = scale/max(0.075,w)
        return Vec(anchor.x + s*(d.x*ca-d.y*sa), anchor.y-s*(forward*cp+z*sp), w)
    }

    public func blend(to target: Camera, progress: Double) -> Camera {
        let f = bounded(progress)
        if f == 0 { return self }
        if f == 1 { return target }
        func mix(_ a: Double, _ b: Double) -> Double { a+(b-a)*f }
        let turn = target.heading-heading
        return Camera(size:size,focus:focus.lerp(to:target.focus,t:f),
                      anchor:anchor.lerp(to:target.anchor,t:f),
                      scale:exp(mix(log(scale),log(target.scale))),
                      heading:heading + atan2(sin(turn),cos(turn))*f,
                      pitch:mix(pitch,target.pitch),lens:mix(lens,target.lens),relief:mix(relief,target.relief))
    }

    public static func plan(_ size: Viewport, hole: Hole, ball: Vec, zoom: Double = 1) -> Camera {
        let gap = hole.cup-ball
        // While putting the ball must be visible above the large arming
        // control. Preserve a fixed clearance for the flag at the other end.
        let onGreen = hole.lie(ball) == .green || gap.length < 1.4
        let baseline = onGreen ? 0.60 : 0.82
        let scale = min(size.height*(baseline-0.15)/max(gap.length,0.46),size.width/0.84)*zoom
        return Camera(size:size,focus:hole.world(ball),anchor:Vec(size.width*0.5,size.height*baseline),
                      scale:scale,heading:atan2(gap.x,gap.y))
    }

    public static func overview(_ size: Viewport, hole: Hole, uniform: Bool = false, zoom: Double = 1) -> Camera {
        let span = uniform ? 720 : hole.length + 2*hole.margin + hole.width*0.11
        let width = uniform ? 314 : hole.width*2.11
        return Camera(size:size,focus:Vec(0,hole.length*0.5),anchor:size.center,
                      scale:min(size.height*0.95/span,size.width*0.96/width)*zoom)
    }

    public static func inspect(_ size: Viewport, hole: Hole, ball: Vec,
                               orbit: Orbit, whole: Bool = false, uniform: Bool = false) -> Camera {
        let base = whole ? overview(size,hole:hole,uniform:uniform,zoom:orbit.zoom) : plan(size,hole:hole,ball:ball,zoom:orbit.zoom)
        guard orbit.tilt > 0 else { return base }
        let gap = hole.cup-ball
        let azimuth = base.heading+orbit.yaw
        let pitch = bounded(orbit.pitch,0.32,1.38)
        let span = whole ? (uniform ? 720 : hole.length + 2*hole.margin) : max(10,gap.length)
        let breadth = whole ? (uniform ? 314 : hole.width*2.11) : max(6,span*0.24)
        let across = abs(sin(orbit.yaw))*span + abs(cos(orbit.yaw))*breadth
        let depth = (abs(cos(orbit.yaw))*span + abs(sin(orbit.yaw))*breadth)*cos(pitch)
        let ppm = min(size.width*0.87/across,size.height*0.79/max(1,depth))*orbit.zoom
        let mid = hole.world(ball.lerp(to:hole.cup,t:0.5))
        let goal = Camera(size:size,focus:mid,anchor:size.center,scale:ppm,heading:azimuth,pitch:pitch,
                          lens:0.28/max(span,size.width/ppm),relief:1.4)
        return base.blend(to:goal,progress:smooth(orbit.tilt))
    }

    public static func walking(_ size: Viewport, route: Route, hole: Hole, zoom: Double = 1) -> Camera {
        var x0 = hole.cup.x, x1 = x0, y0 = hole.cup.y, y1 = y0
        for v in route.points {
            x0 = min(x0,v.x); x1 = max(x1,v.x)
            y0 = min(y0,v.y); y1 = max(y1,v.y)
        }
        let span = max(9,y1-y0)
        let ppm = min(size.width*0.76/max(9,x1-x0),size.height*0.72/span)*zoom
        return Camera(size:size,focus:Vec((x0+x1)*0.5,(y0+y1)*0.5),anchor:size.center,scale:ppm)
    }
}

/// Derive a camera path once per confirmed stroke. Changing lenses only
/// changes the camera, never the simulation clock or the ball position.
public struct Flight: Sendable {
    public let shot: Shot
    public let hole: Hole
    public let world: [Vec]
    public let touchdown: Int
    public let duration: Double
    public let nearCup: Int?
    private let peak, side, heading, distance: Double
    private let crossing: Bool
    private let firstImpact: Int?
    private let normalTime: Double

    public init(shot: Shot, hole: Hole) {
        self.shot = shot
        self.hole = hole
        let points = shot.path.map(hole.world)
        world = points
        let last = points.count-1
        let down = shot.club == .putter ? 0 : shot.path.indices.dropFirst().first { shot.path[$0].z <= 0 } ?? last
        touchdown = down
        let delta = points[down]-points[0]
        let yaw = atan2(delta.x,delta.y)
        heading = yaw
        distance = max(6,hypot(delta.x,delta.y))
        peak = max(1,shot.path.map(\.z).max() ?? 0)
        let impact = shot.impacts.first?.index
        firstImpact = impact
        crossing = abs(delta.z) > 10 || stride(from:0,to:down,by:8).contains { hole.lie(shot.path[$0]) == .water }
        let subject = points[min(impact ?? down/2,last)]
        let right = Vec(cos(yaw),-sin(yaw))
        func blocked(_ sign: Double) -> Double {
            let axis = right*sign
            var cost = 0.0
            for t in hole.trees {
                let d = t.p-subject
                let forward = d.dot(axis)
                if forward > 0 && forward < 80 && t.p.z+t.height > subject.z+forward*0.24 {
                    cost += max(0,t.radius+4-abs(d.cross(axis).z))
                }
            }
            for b in hole.buildings {
                let d = b.p-subject
                if d.dot(axis) > 0 && b.p.z+b.height > subject.z {
                    cost += max(0,b.span+5-abs(d.cross(axis).z))
                }
            }
            return cost
        }
        side = down == 0 || blocked(1) <= blocked(-1) ? 1 : -1
        let close = shot.path.indices.first {
            $0 >= down && (shot.path[$0]-hole.cup).length < 1.4
        }
        nearCup = shot.cup != .none || (shot.end-hole.cup).length < 0.30 ? close : nil
        let entry = shot.holed ? shot.cupIndex ?? last : last
        normalTime = bounded(Double(entry)/GolfBall.hz,0.65,4.6)
        duration = normalTime + (shot.holed ? (shot.cup == .rim ? 0.67 : 0.39) : 0.16)
    }

    public func frame(at seconds: Double) -> Double {
        let last = Double(shot.path.count-1)
        let entry = shot.holed ? Double(shot.cupIndex ?? Int(last)) : last
        if seconds <= normalTime { return entry*bounded(seconds/normalTime) }
        return entry + (last-entry)*bounded((seconds-normalTime)/(duration-normalTime))
    }

    public func camera(_ size: Viewport, frame: Double, mode: Lens, reduced: Bool) -> Camera {
        let start = Camera.plan(size,hole:hole,ball:shot.start)
        let ball = shot.point(at:frame)
        let absolute = hole.world(ball)
        let last = Double(max(1,shot.path.count-1))
        let progress = bounded(frame/last)
        let travel = bounded(frame/Double(max(1,touchdown)))
        let broad = max((hole.cup-shot.start).length,shot.distance)
        let tracking = Camera(size:size,focus:absolute,anchor:size.center,
                              scale:min(size.width/max(4,broad*0.38),size.height/max(5,peak*2.8)),
                              heading:start.heading)
        var base = start.blend(to:tracking,progress:smooth(progress/0.28))
        if !reduced && mode != .plan && touchdown > 1 {
            let bank = smooth(travel/0.20) * smooth((1-travel)/0.22)
            let pan = smooth((travel-0.08)/0.50)
            let landing = smooth((travel-0.64)/0.34)
            let startGround = world[0]
            let endGround = world[touchdown]
            let middle = startGround.lerp(to:endGround,t:0.5)
            let floor = absolute.at(absolute.z-ball.z)
            let span = bounded(distance*0.55,14,88)
            var aim = floor
            var yaw = heading
            var pitch = 1.09
            var ppm = size.width/span
            switch mode {
            case .cinema:
                let wide = firstImpact != nil ? 1.10 : (crossing ? 1.42 : (distance > 130 ? 0.86 : 0.54))
                yaw -= side*(0.12+(wide-0.12)*pan+(2.04-wide)*landing)
                pitch = crossing ? 1.24 : 1.29-0.39*pan+0.31*landing
                if crossing {
                    aim = floor.lerp(to:middle,t:0.55*pan*(1-landing))
                    ppm *= 1-0.42*pan*(1-landing)
                }
                if let i = firstImpact {
                    let near = smooth(1-abs(frame-Double(i))/max(8,Double(touchdown)*0.23))
                    aim = aim.lerp(to:world[min(i,world.count-1)],t:near*0.6)
                } else { aim = aim.lerp(to:endGround,t:landing*0.6) }
                ppm *= 1+0.44*landing
            case .garden:
                yaw -= side*0.69
                pitch = 0.94
                aim = middle
                ppm = min(size.width/(distance*0.85),size.height/(distance*0.82))
            case .side:
                yaw -= side * .pi/2
                pitch = 1.31
                aim = middle
                ppm = size.width*0.84/distance
            case .tee:
                pitch = 1.31
                aim = startGround.lerp(to:floor,t:0.18)
                ppm = size.width/min(82,span)
            case .follow:
                pitch = 1.19
                aim = floor.lerp(to:absolute,t:0.35)
                ppm *= 1.25
            case .plan: break
            }
            ppm = min(ppm,size.height*0.35/max(1,ball.z,peak*0.24))
            let scene = Camera(size:size,focus:aim,anchor:Vec(size.width*0.5,size.height*0.61),scale:ppm,
                               heading:yaw,pitch:pitch,lens:0.46*ppm/size.width,relief:1.14)
            base = base.blend(to:scene,progress:bank)
        }
        if let first = nearCup, frame >= Double(first), !reduced {
            let lock = max(1,Double((shot.cupIndex ?? Int(last))-first))
            let goal = Camera(size:size,focus:hole.world(hole.cup),anchor:size.center,
                              scale:size.width/0.6,heading:start.heading)
            base = base.blend(to:goal,progress:smooth((frame-Double(first))/(lock*0.86)))
        }
        let pixel = base.project(absolute)
        base.anchor.x += bounded(pixel.x,size.width*0.13,size.width*0.87)-pixel.x
        base.anchor.y += bounded(pixel.y,size.height*0.20,size.height*0.78)-pixel.y
        return base
    }
}
