import SwiftUI
import PocketGolfCore

@MainActor
struct SwingLesson: View {
    @EnvironmentObject private var game: Game
    @State private var segment = 0
    @State private var start = Date()
    private var putt: Bool { game.club == .putter }
    private var lead: String { game.left ? "右" : "左" }
    private var trail: String { game.left ? "左" : "右" }
    private var titles: [String] {
        putt ? ["站好，眼睛看向球","双肩小幅后摆","推过中线","沿目标送出","完整推杆"] :
               ["站好，双手自然垂下","转肩带动上杆","重心转移，下杆","顺势送杆","完整挥杆"]
    }
    private var detail: String {
        switch segment {
        case 0:
            return "\(lead)肩朝目标。两脚与肩同宽，屈膝、从髋部前倾。双手握牢手机，横竖都可以。"
        case 1:
            return putt ? "脚和髋保持不动。让双肩像钟摆一样带着手向\(trail)侧摆一点，手腕保持稳定。" :
                "胸口转向\(trail)侧，双臂绕身体向上带。手机跟前臂一起改变角度，避免只平移双手。"
        case 2:
            return putt ? "按原节奏摆回，手腕别翻。让手机经过身前起点，球会贴着果岭滚动。" :
                "重心移向\(lead)脚，髋先转回。双手从上方自然落下，扫过身前握稳手机时的位置。"
        case 3:
            return putt ? "穿过起点后，向\(lead)侧再送出一小段。调节回摆幅度和节奏，练习推多远。" :
                "胸口转向目标，手臂随身体送向\(lead)侧。自然收住，练习时可直接回摆再来一杆。"
        default:
            return "停稳约 0.8 秒，绿屏轻震后连贯摆动。按舒服的节奏来，手机握姿不限定。"
        }
    }

    var body: some View {
        GeometryReader { geo in
            let short = geo.size.height < 680
            VStack(alignment:.leading,spacing:short ? 5 : 11) {
                HStack {
                    Button {
                        game.left.toggle()
                        game.feedback.tap()
                    } label: {
                        Label(game.left ? "左手 · 镜像" : "右手 · 镜像",systemImage:"arrow.left.arrow.right")
                            .font(.headline.weight(.medium)).frame(minHeight:44)
                    }
                    Spacer()
                    OrbButton(symbol:"xmark",label:"关闭教学",action:game.close)
                }
                TimelineView(.animation(minimumInterval:1.0/30,paused:game.minimal || segment == 0)) { context in
                    let elapsed = max(0,context.date.timeIntervalSince(start))
                    let t = swingProgress(elapsed)
                    SwingDrawing(phase:t,putt:putt,mirrored:game.left)
                }
                .frame(maxWidth:.infinity,maxHeight:.infinity)
                .contentShape(Rectangle())
                .gesture(DragGesture(minimumDistance:24).onEnded { value in
                    let amount = value.translation.width
                    if abs(amount) > 24 { choose(min(4,max(0,segment+(amount < 0 ? 1 : -1)))) }
                })
                .accessibilityLabel(detail)
                HStack(spacing:4) {
                    ForEach(0..<5,id:\.self) { n in
                        Button { choose(n) } label: {
                            Text(n == 4 ? "连贯" : "0\(n+1)")
                                .font(.system(size:15,weight:.semibold))
                                .foregroundStyle(segment == n ? .white : PG.ink)
                                .frame(maxWidth:.infinity,minHeight:44)
                                .background(segment == n ? PG.ink : .white.opacity(0.42),in:Capsule())
                        }.accessibilityLabel(titles[n])
                    }
                }
                VStack(alignment:.leading,spacing:6) {
                    Text(titles[segment]).font(.title.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7)
                    Text(detail).font(.body).lineSpacing(2)
                        .frame(maxWidth:.infinity,minHeight:short ? 55 : 78,alignment:.topLeading)
                        .lineLimit(4).minimumScaleFactor(0.7)
                }
                if segment < 4 {
                    ActionBar(title:segment == 3 ? "看连贯动作" : "下一步") { choose(segment+1) }
                } else {
                    ActionBar(title:game.canSwing ? "先连续试挥 · 不计杆" : "触控试挥 · 不计杆") {
                        game.lessonDrill = true
                        game.finishLesson(asTouch:!game.canSwing)
                    }
                }
                HStack {
                    if game.canSwing {
                        Button(game.lessonDrill ? "直接试挥" : "直接准备击球") { game.finishLesson(asTouch:false) }
                        Spacer()
                    }
                    Button("改用触控") { game.finishLesson(asTouch:true) }
                }
                .font(.subheadline.weight(.medium)).frame(minHeight:43)
            }.padding(.horizontal,21).padding(.top,4)
        }.background(PG.aqua.ignoresSafeArea())
    }

    private func choose(_ n: Int) {
        segment = n
        start = Date()
        game.feedback.tap()
    }

    private func swingProgress(_ seconds: Double) -> Double {
        if game.minimal { return [0.0,1.0,0.32,-1.0,-0.43][segment] }
        let step = seconds.truncatingRemainder(dividingBy:2.45)
        let f = smooth((step-0.15)/1.48)
        switch segment {
        case 0: return 0
        case 1: return f
        case 2: return 1-f
        case 3: return -f
        default:
            let t = seconds.truncatingRemainder(dividingBy:3.25)
            if t < 1.36 { return smooth((t-0.35)/1.01) }
            if t < 2.15 { return cos((t-1.36)*Double.pi/0.79) }
            return -1+smooth((t-2.62)/0.63)
        }
    }
}

/// Articulated demonstration in centimetres, projected slightly from above.
/// The phone follows the hand line. The thin extension is an imaginary club.
private struct Pose {
    let grip, head, neck, hip, shoulder, hipAxis, club: Vec
    let tilt, load: Double
    init(_ phase: Double, putt: Bool) {
        let a = phase*(putt ? 0.18 : 1.04)
        let turn = putt ? 0 : phase*1.08
        let transfer = max(-phase,0)*(putt ? 0 : 1)
        load = transfer
        hip = Vec(-9*transfer,-7,86+5*transfer)
        hipAxis = Vec(cos(turn*0.52),-sin(turn*0.52))
        neck = Vec(4*sin(turn)-6*transfer,15,136+4*transfer)
        shoulder = Vec(cos(turn),-sin(turn),sin(a)*0.32).unit
        head = neck+Vec(-4*transfer,8,18)
        grip = Vec(68*sin(a),36-22*(1-cos(a)),77+72*(1-cos(a)))+Vec(-6*transfer,0,0)
        tilt = a*(putt ? 1 : 1.42)
        club = grip+Vec(89*sin(tilt),44.5*cos(tilt),-77*cos(tilt))
    }

    func elbow(side: Double) -> Vec {
        let start = neck+shoulder*(side*18)
        let end = grip+Vec(0,0,-side*4)
        let arm = end-start
        let length = min(34,max(31,arm.length/2))
        let bend = sqrt(max(0,length*length-arm.dot(arm)*0.25))
        let direction = Vec(side*0.48,-0.68,-1)
        let normal = (direction-arm.unit*direction.dot(arm.unit)).unit
        return start.lerp(to:end,t:0.5)+normal*bend
    }
}

private struct SwingDrawing: View {
    let phase: Double
    let putt, mirrored: Bool

    var body: some View {
        Canvas { context,s in
            let scale = min(s.width/338,s.height/218)
            context.translateBy(x:s.width*0.5,y:s.height*0.5+scale*71)
            context.scaleBy(x:mirrored ? -scale : scale,y:scale)
            draw(&context)
        }
    }

    private func draw(_ c: inout GraphicsContext) {
        let p = Pose(phase,putt:putt)
        let skin = Color(rgb:0x9b5437)
        let shade = Color(rgb:0x103ec7)
        func xy(_ v: Vec) -> CGPoint {
            CGPoint(x:v.x-0.09*v.y,y:0.29*v.y-0.963*v.z)
        }
        func segment(_ a: Vec, _ b: Vec, width: Double, color: Color) {
            var line = Path()
            line.move(to:xy(a))
            line.addLine(to:xy(b))
            c.stroke(line,with:.color(color),style:.init(lineWidth:width,lineCap:.round))
        }
        func ball(_ v: Vec,_ r: Double,_ color: Color) {
            let point = xy(v)
            c.fill(Path(ellipseIn:.init(x:point.x-r,y:point.y-r,width:r*2,height:r*2)),with:.color(color))
        }
        let origin = Pose(0,putt:putt).club
        c.fill(Path(ellipseIn:.init(x:-72,y:-7,width:144,height:20)),with:.color(PG.ink.opacity(0.09)))
        segment(origin+Vec(-130),origin+Vec(118),width:1,color:PG.ink.opacity(0.38))
        segment(origin+Vec(-130),origin+Vec(-120,0,6),width:2,color:PG.ink)
        segment(origin+Vec(-130),origin+Vec(-120,0,-6),width:2,color:PG.ink)

        for side in [-1.0,1.0] {
            let foot = Vec(side*23,0,5+(side > 0 ? 8*p.load : 0))
            let knee = Vec(18*side-13*p.load,10,44)
            let top = p.hip+p.hipAxis*(side*10)
            segment(top,knee,width:19,color:PG.ink)
            segment(knee,foot,width:14,color:PG.ink)
            segment(foot,Vec(25*side,16,4),width:10,color:.white)
        }
        segment(p.neck,p.hip,width:34,color:PG.blue)
        segment(p.neck-p.shoulder*14,p.neck+p.shoulder*14,width:25,color:PG.blue)
        segment(p.neck,p.head,width:11,color:skin)
        ball(p.head,13,skin)
        segment(p.head+Vec(-9,1,9),p.head+Vec(9,1,9),width:12,color:.white)
        segment(p.head+Vec(-12,4,7),p.head+Vec(13,7,7),width:4,color:.white)
        segment(p.head+Vec(-7,11,3),p.head+Vec(6,11,3),width:4,color:PG.ink)
        for side in [-1.0,1.0] {
            let start = p.neck+p.shoulder*(18*side)
            let elbow = p.elbow(side:side)
            segment(start,elbow,width:11,color:skin)
            segment(start,start.lerp(to:elbow,t:0.58),width:17,color:side < 0 ? shade : PG.blue)
            segment(elbow,p.grip,width:9,color:skin)
        }
        var trace = Path()
        for i in (-40)...40 {
            let v = Pose(Double(i)/40,putt:putt).club
            if i == -40 { trace.move(to:xy(v)) } else { trace.addLine(to:xy(v)) }
        }
        c.stroke(trace,with:.color(PG.coral),style:.init(lineWidth:2.2,lineCap:.round,dash:[2,6]))
        segment(p.grip,p.club,width:2,color:PG.ink.opacity(0.63))
        segment(p.club,p.club+Vec(7,0,3),width:5,color:PG.ink)
        ball(origin+Vec(phase < 0 ? phase*105 : 0,0,4),5,.white)
        var phone = c
        phone.translateBy(x:xy(p.grip).x,y:xy(p.grip).y)
        phone.rotate(by:.radians(-p.tilt))
        phone.fill(Path(roundedRect:.init(x:-8,y:-14,width:16,height:28),cornerRadius:3),with:.color(PG.ink))
        phone.fill(Path(roundedRect:.init(x:-6,y:-12,width:12,height:23),cornerRadius:2),with:.color(PG.green))
        phone.fill(Path(ellipseIn:.init(x:-3,y:-3,width:6,height:6)),with:.color(.white))
        ball(p.grip+Vec(-8,0,3),4,skin)
        ball(p.grip+Vec(8,0,-3),4,skin)
    }
}
