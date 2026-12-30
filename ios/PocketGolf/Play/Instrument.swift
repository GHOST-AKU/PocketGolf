import SwiftUI
import UIKit
import PocketGolfCore

@MainActor
struct Instrument: View {
    @EnvironmentObject private var game: Game
    @ObservedObject var readings: Readings
    @State private var startPhase: SwingPhase?
    @State private var selectedPower: Double?
    @State private var roll: Shot?
    private var percent: Int {
        guard touching, putt, armed else { return -1 }
        return Int(((readings.power > 0 ? readings.power : game.club.reference)*100).rounded())
    }
    private var meter: Meter { readings.meter }
    private var touching: Bool { game.panel == .touch }
    private var putt: Bool { game.club == .putter }
    private var armed: Bool {
        switch meter.phase {
        case .ready, .back, .down, .impact, .follow, .valid: return true
        default: return false
        }
    }
    private var foreground: Color { armed ? PG.black : .white }
    private var title: String {
        switch meter.phase {
        case .still: return "握稳手机"
        case .aligning: return touching ? "两圈重合" : "保持起姿"
        case .ready:
            if touching {
                return readings.power > 0 ? "\(Int((readings.power*100).rounded()))%" : "下拉蓄力"
            }
            if game.practice && game.reps > 0 { return "第 \(game.reps+1) 次" }
            return putt ? "可以推杆" : "可以挥杆"
        case .back: return putt ? "轻轻回摆" : "转肩上杆"
        case .down: return "穿过起点"
        case .impact, .follow: return "继续送杆"
        case .valid: return "击中"
        case .rejected: return "再来一次"
        }
    }
    private var caption: String {
        if touching {
            return armed ? "松手击球。轻点白球使用 \(Int(game.club.reference*100))% 力度。" :
                "拖动蓝圈到白球上，或直接点白球。"
        }
        switch meter.phase {
        case .still, .aligning: return "双手在身前握住手机，停一下。绿屏后再动。"
        case .ready:
            return putt ? "手腕固定，双肩轻摆。向后带一点，再送过中线。" :
                "肩带动手臂绕身上杆，回摆穿过起点，顺势送出。"
        case .back: return "下身先回转，让双手自然落到身前。"
        case .down, .impact, .follow, .valid: return "顺着球的方向自然收杆。"
        case .rejected: return meter.reason ?? "未识别到完整的回摆，可以重新准备。"
        }
    }

    var body: some View {
        GeometryReader { geo in
            let size = min(geo.size.width*0.93,geo.size.height*0.52)
            VStack(spacing:0) {
                HStack {
                    Button {
                        if !touching { game.showReadout.toggle() }
                    } label: {
                        VStack(alignment:.leading,spacing:5) {
                            Text("\(game.club.profile.name)  /  \(game.practice ? "试挥" : "第 \(game.round.strokes+1) 杆")")
                                .font(.title3.weight(.semibold))
                            Text(touching ? "触控" : (game.left ? "体感 · 左手" : "体感 · 右手"))
                                .font(.footnote.weight(.medium)).opacity(0.77)
                        }
                        .frame(minHeight:52)
                    }.accessibilityHint(touching ? "" : "切换传感器曲线")
                    Spacer()
                    OrbButton(symbol:"xmark",label:"退出准备",background:foreground.opacity(0.12),tint:foreground) {
                        game.cancelSwing()
                    }.disabled(game.working)
                }
                .padding(.horizontal,22).padding(.top,7)
                Spacer(minLength:0)
                if game.showReadout && !touching {
                    SensorTrace(readings:readings,color:foreground)
                        .frame(height:44).padding(.horizontal,24)
                }
                dial(size:size)
                Spacer(minLength:0)
                VStack(spacing:8) {
                    Text(title).font(.system(size:min(48,geo.size.width*0.118),weight:.semibold))
                        .tracking(-1).monospacedDigit().lineLimit(1).minimumScaleFactor(0.67)
                    Text(caption).font(.body.weight(.medium))
                        .multilineTextAlignment(.center)
                        .lineLimit(3).minimumScaleFactor(0.73).frame(minHeight:46)
                }.padding(.horizontal,23)
                Spacer(minLength:6)
                footer.frame(minHeight:60).padding(.horizontal,21)
            }
            .frame(width:geo.size.width,height:geo.size.height)
            .foregroundStyle(foreground)
        }
        .background((armed ? PG.green : PG.black).ignoresSafeArea())
        .task(id:percent) {
            guard percent > 0 else { roll = nil; return }
            let power = Double(percent)/100
            let h = game.hole, p = game.position, a = game.aim
            let result = await Task.detached(priority:.userInitiated) {
                Simulation.shoot(on:h,from:p,club:.putter,aim:a,strike:.touch(power:power))
            }.value
            if !Task.isCancelled { roll = result }
        }
        .onChange(of:armed) { green in
            if green { UIAccessibility.post(notification:.announcement,argument:title) }
        }
    }

    private func dial(size: CGFloat) -> some View {
        let ring = size*0.41
        let alignment = !armed && meter.phase != .rejected
        let raw = touching ? readings.power : (meter.phase == .ready ? 0 : meter.progress)
        let side = game.left ? -1.0 : 1.0
        let sweep = (touching ? 0 : 94*side*raw)
        let arc = alignment ? meter.progress : abs(raw)
        return ZStack {
            DialMarks(color:foreground,full:true)
            Circle().stroke(foreground.opacity(0.18),lineWidth:1).padding(size*0.097)
            Circle().trim(from:0,to:bounded(arc))
                .stroke(armed ? PG.ink : PG.green,style:StrokeStyle(lineWidth:4,lineCap:.round))
                .padding(size*0.097).rotationEffect(.degrees(-90))
            Circle().strokeBorder(foreground.opacity(0.75),lineWidth:1.3).frame(width:ring,height:ring)
            if alignment {
                Circle().strokeBorder(touching ? PG.blue : PG.green,lineWidth:3.2)
                    .frame(width:ring,height:ring)
                    .offset(x:meter.x*size*0.218,y:meter.y*size*0.218)
            } else if armed {
                Capsule().fill(PG.ink).frame(width:6,height:24).offset(y:-size*0.427)
                    .rotationEffect(.degrees(sweep))
                if touching {
                    Image(systemName:"chevron.compact.down").font(.system(size:31,weight:.medium))
                        .offset(y:size*0.30)
                }
            }
            BallArt().frame(width:size*0.314,height:size*0.314)
                .offset(y:touching ? readings.power*size*0.18 : 0)
            if meter.phase == .rejected {
                Button { game.beginSwing() } label: {
                    Image(systemName:"arrow.clockwise").font(.system(size:size*0.096,weight:.bold))
                        .frame(width:ring,height:ring).foregroundStyle(PG.ink)
                }.accessibilityLabel("重新准备")
            }
        }
        .frame(width:size,height:size)
        .contentShape(Rectangle())
        .gesture(pullGesture(size),including:touching ? .gesture : .subviews)
        .accessibilityElement(children:touching ? .ignore : .contain)
        .accessibilityLabel(touching ? (armed ? "击球力度" : "对齐白球") : title)
        .accessibilityValue(touching && armed ? "\(Int((selectedPower ?? game.club.reference)*100))%" : "")
        .accessibilityAdjustableAction { direction in
            guard touching && armed else { return }
            let p = bounded((selectedPower ?? game.club.reference)+(direction == .increment ? 0.05 : -0.05),0.02,1)
            selectedPower = p
            game.pull(p)
        }
        .accessibilityAction {
            guard touching else {
                if meter.phase == .rejected { game.beginSwing() }
                return
            }
            if armed { game.release(tap:selectedPower == nil) }
            else { game.moveRing(x:0,y:0) }
        }
    }

    private func pullGesture(_ size: CGFloat) -> some Gesture {
        DragGesture(minimumDistance:0)
            .onChanged { event in
                if startPhase == nil { startPhase = meter.phase }
                if startPhase == .aligning {
                    let contact = event.location
                    let x = (contact.x/size-0.5)/0.218
                    let y = (contact.y/size-0.5)/0.218
                    if hypot(x,y) < 0.59 { game.moveRing(x:0,y:0) }
                    else { game.moveRing(x:x,y:y) }
                } else if startPhase == .ready {
                    game.pull(event.translation.height/(size*0.39))
                }
            }
            .onEnded { event in
                defer { startPhase = nil }
                // A gesture that aligned the rings can never also fire.
                guard startPhase == .ready else { return }
                let d = event.translation
                game.release(tap:hypot(d.width,d.height) < 5)
            }
    }

    @ViewBuilder private var footer: some View {
        if meter.phase == .rejected {
            HStack {
                Button("改用触控") { game.touch = true; game.beginSwing() }.frame(minHeight:48)
                Spacer()
                Button("看示范") {
                    let drill = game.practice
                    game.cancelSwing()
                    game.lessonDrill = drill
                    game.panel = .lesson
                }.frame(minHeight:48)
                Spacer()
                Button("重新准备") { game.beginSwing() }.fontWeight(.semibold).frame(minHeight:48)
            }
        } else if let roll, touching && putt && armed {
            HStack {
                Text("预计滚动 \(PG.metres(roll.roll)) m").fontWeight(.semibold)
                Spacer()
                Text("距洞 \(PG.metres(game.distance)) m")
            }.lineLimit(1).minimumScaleFactor(0.74)
        } else if game.practice, !touching, let last = game.lastDrill {
            HStack {
                VStack(alignment:.leading,spacing:4) {
                    Text("已试挥 \(game.reps) 次").font(.footnote)
                    Text("\(PG.metres(last.distance)) m · \(last.description)").font(.headline)
                }
                Spacer()
                Button("查看上一杆") { game.endDrill() }
                    .padding(.horizontal,16).frame(height:46)
                    .background(PG.ink,in:Capsule()).foregroundStyle(.white)
            }.lineLimit(1).minimumScaleFactor(0.65)
        } else {
            HStack(spacing:6) {
                Image(systemName:touching ? "hand.draw" : "gyroscope")
                Text(game.practice ? "试挥不计杆，不扣步数" : "距洞 \(PG.metres(game.distance)) m · \(game.lie.rawValue)")
            }.font(.subheadline).opacity(0.78)
        }
    }
}

@MainActor
private struct SensorTrace: View {
    @ObservedObject var readings: Readings
    let color: Color
    var body: some View {
        HStack(spacing:12) {
            Canvas { c,s in
                var line = Path()
                for (i,v) in readings.trace.enumerated() {
                    let point = CGPoint(x:Double(i)*s.width/132,y:(1-bounded(v/8))*s.height)
                    if i == 0 { line.move(to:point) } else { line.addLine(to:point) }
                }
                c.stroke(line,with:.color(color),lineWidth:1.2)
            }
            VStack(alignment:.trailing,spacing:1) {
                Text(String(format:"%.0f Hz",readings.meter.hz))
                Text(String(format:"%.2f rad/s",readings.meter.rate))
            }.font(.system(size:12,weight:.medium,design:.monospaced))
        }
    }
}
