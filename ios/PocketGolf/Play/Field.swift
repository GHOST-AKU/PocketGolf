import SwiftUI
import QuartzCore
import PocketGolfCore

@MainActor
struct Field: View {
    @EnvironmentObject private var game: Game
    private var walking: Bool { game.round.stage == .walking || game.walkPlayback != nil }
    private var celebrating: Bool {
        !game.playing && game.walkPlayback == nil && (game.round.stage == .arrived || game.round.stage == .won)
    }

    var body: some View {
        GeometryReader { geo in
            let compact = geo.size.height < 670
            let margin = max(16,min(28,geo.size.width*0.056))
            let clockRunning = game.playing || game.walkPlayback != nil
            VStack(spacing:0) {
                topBar.padding(.horizontal,margin).padding(.top,compact ? 0 : 4)
                    .frame(height:game.playing ? 0 : (compact ? 44 : 54))
                    .opacity(game.playing ? 0 : 1).clipped()
                    .accessibilityHidden(game.playing)
                TimelineView(.animation(minimumInterval:1.0/60,paused:!clockRunning)) { _ in
                    let now = CACurrentMediaTime()
                    let frame = game.flight?.frame(at:now-game.shotStart) ?? 0
                    let progress = game.walkPlayback == nil ? nil : smooth((now-game.walkStart)/1.42)
                    VStack(spacing:0) {
                        if !game.playing {
                            headline(size:min(geo.size.width*0.216,geo.size.height*0.125),progress:progress)
                                .padding(.horizontal,margin)
                        }
                        terrain(frame:frame,progress:progress,compact:compact)
                    }
                }
                if !game.playing {
                    if walking {
                        WalletAction().padding(.horizontal,margin)
                    } else {
                        Controls().padding(.horizontal,margin)
                    }
                }
            }
            .background(PG.paper.ignoresSafeArea())
            if celebrating { Completion() }
        }
    }

    private var topBar: some View {
        HStack(spacing:11) {
            Button { game.show(.guide) } label: {
                HStack(spacing:5) {
                    Pennant().frame(width:35,height:35).padding(.leading,-9)
                    Text(game.round.single ? "单洞练习" : "潮汐湾").font(.title3.weight(.semibold))
                    Image(systemName:"chevron.down").font(.caption.weight(.bold))
                }
                .frame(minHeight:44)
            }
            .accessibilityLabel("潮汐湾，选择球道")
            Spacer(minLength:3)
            if game.round.single {
                Button("回到正赛") { game.resumeOfficial() }
                    .font(.subheadline.weight(.medium)).foregroundStyle(PG.blue).frame(minHeight:44)
            } else {
                Button { game.show(.steps) } label: {
                    HStack(spacing:4) {
                        Text(game.balance?.source == nil && game.available == 0 ? "连接步数" : "\(game.available.formatted()) 步")
                        Image(systemName:"chevron.right").font(.caption2.weight(.bold))
                    }.font(.headline.weight(.medium)).foregroundStyle(PG.blue).frame(minHeight:44)
                }
            }
            OrbButton(symbol:"pause.fill",label:"暂停与记分卡") { game.show(.pause) }
        }
        .disabled(game.locked).lineLimit(1).minimumScaleFactor(0.65)
    }

    private func headline(size: CGFloat, progress: Double?) -> some View {
        let cost = game.walkPlayback?.steps ?? game.round.walk?.price
        let steps = walking && cost != nil
        let value = steps ? String(Int(ceil(Double(cost ?? 0)*(1-(progress ?? 0))))) : PG.metres(game.distance)
        return HStack(alignment:.center,spacing:9) {
            Metric(value:value,unit:steps ? "步" : "m",size:size)
                .accessibilityLabel(steps ? "到球位还需 \(value) 步" : "距洞 \(value) 米")
            Spacer(minLength:1)
            VStack(alignment:.trailing,spacing:3) {
                Text("\(PG.number(game.hole.index))  \(game.hole.title)")
                    .font(.headline.weight(.medium))
                Text(walking ? "\(game.lie.rawValue)  ·  距洞 \(PG.metres(game.distance)) m" :
                        "PAR \(game.hole.par)  ·  第 \(game.round.strokes+1) 杆")
                    .font(.subheadline).foregroundStyle(PG.muted)
            }
            .frame(maxWidth:152,alignment:.trailing).lineLimit(1)
            .minimumScaleFactor(0.61)
        }
        .frame(height:size*1.13)
    }

    private func terrain(frame: Double, progress: Double?, compact: Bool) -> some View {
        let flight = game.flight
        let route = game.walkPlayback ?? (game.playing ? nil : game.round.walk?.route)
        let forecast = game.round.stage == .playing && !game.playing ? game.forecast : nil
        let state = MapState(hole:game.hole,player:flight?.shot.start ?? game.position,orbit:game.orbit,
                             forecast:forecast,route:route,walkProgress:progress,flight:flight,
                             frame:frame,lens:game.lens,reduced:game.minimal,holeOnly:celebrating)
        return GeometryReader { screen in
            ZStack {
                CourseMap(state:state,interact:gesture)
                    .clipShape(AnimatedWindow(full:game.playing))
                    .accessibilityLabel("第 \(game.hole.index+1) 洞，\(game.hole.title)")
                    .accessibilityHint("横拖瞄准，上滑切换立体球道，双击复位")
                if let flight {
                    FlightHUD(flight:flight,frame:frame)
                } else {
                    VStack {
                        HStack {
                            if !walking || route != nil {
                                Button { game.setTilt(game.orbit.tilt == 0) } label: {
                                    Text(game.orbit.tilt > 0 ? "2D" : "3D")
                                        .font(.system(size:14,weight:.bold))
                                        .frame(width:45,height:44)
                                        .background(.white.opacity(0.91),in:Circle())
                                }
                                .accessibilityLabel(game.orbit.tilt > 0 ? "切换俯视" : "查看立体地图")
                            }
                            Spacer(minLength:4)
                            if !walking && abs(game.aim) > 0.0001 {
                                Button { game.changeAim(0); game.feedback.tap() } label: {
                                    let side = game.aim < 0 ? "左" : "右"
                                    Label(String(format:"%@ %.1f°",side,abs(game.aim)*180 / .pi),systemImage:"arrow.uturn.backward")
                                        .font(.footnote.weight(.semibold)).monospacedDigit()
                                        .frame(minHeight:44).padding(.horizontal,11)
                                        .foregroundStyle(.white).background(PG.blue,in:Capsule())
                                }.accessibilityHint("轻点回正")
                                Spacer(minLength:4)
                            }
                            if !walking { CameraMenu() }
                        }.padding(.horizontal,16)
                        Spacer()
                    }.padding(.top,min(screen.size.height*0.122,63))
                    if game.round.stage == .playing {
                        let separate = game.lie == .green || game.distance < 1.4 || game.orbit.tilt > 0
                        let d = min(compact ? 73.0 : 94.0,screen.size.height*0.274)
                        AimControl(diameter:separate ? d*0.74 : d)
                            .position(x:screen.size.width*0.5,y:screen.size.height*(separate ? 0.85 : 0.82))
                    }
                }
            }
        }
    }

    private func gesture(_ command: MapGesture) {
        guard !game.locked, game.panel == .map else { return }
        var orbit = game.orbit
        switch command {
        case let .drag(dx,dy):
            if orbit.tilt > 0 {
                orbit.yaw -= dx*3.4
                orbit.pitch = bounded(orbit.pitch+dy*1.65,0.32,1.38)
            } else {
                game.changeAim(game.aim+dx*(game.lie == .green ? 0.43 : 1.32))
                return
            }
        case .swipe(let up): game.setTilt(up); return
        case .magnify(let factor): orbit.zoom = bounded(orbit.zoom*factor,0.45,6)
        case .rotate(let turn):
            if orbit.tilt == 0 { game.changeAim(game.aim+turn); return }
            orbit.yaw -= turn
        case .reset:
            game.changeAim(0)
            game.setTilt(false)
            return
        }
        game.orbit = orbit
    }
}

private struct AnimatedWindow: Shape {
    let full: Bool
    func path(in r: CGRect) -> Path { full ? Path(r) : CoastWindow().path(in:r) }
}

@MainActor
private struct CameraMenu: View {
    @EnvironmentObject private var game: Game
    var body: some View {
        Menu {
            ForEach(Lens.allCases) { lens in
                Button { game.setLens(lens) } label: {
                    Label(lens.rawValue,systemImage:game.lens == lens ? "checkmark" : lens.symbol)
                }
            }
        } label: {
            Label(game.lens.rawValue,systemImage:game.lens.symbol)
                .font(.system(size:14,weight:.medium)).padding(.horizontal,12).frame(height:44)
                .foregroundStyle(PG.ink).background(.white.opacity(0.91),in:Capsule())
        }
        .accessibilityLabel("飞行镜头，\(game.lens.rawValue)")
    }
}

@MainActor
private struct FlightHUD: View {
    @EnvironmentObject private var game: Game
    let flight: Flight
    let frame: Double
    var body: some View {
        let p = flight.shot.point(at:frame)
        let travel = hypot(p.x-flight.shot.start.x,p.y-flight.shot.start.y)
        VStack {
            HStack {
                CameraMenu()
                Spacer()
                Button { game.finishFlight() } label: {
                    Label("跳过",systemImage:"forward.end.fill").font(.subheadline.weight(.medium))
                        .padding(.horizontal,14).frame(height:44).background(.white.opacity(0.91),in:Capsule())
                }
            }
            Spacer()
            HStack {
                Metric(value:PG.metres(travel),unit:"m",size:47)
                Spacer()
                VStack(alignment:.trailing,spacing:3) {
                    Text(game.practice ? "试挥  /  不计杆" : flight.shot.club.profile.name)
                    Text(p.z > 0.08 ? "腾空 \(PG.metres(p.z)) m" : "贴地")
                }.font(.footnote.weight(.medium))
            }
            .foregroundStyle(.white).padding(.horizontal,20).padding(.vertical,10)
            .background(PG.ink.opacity(0.87),in:RoundedRectangle(cornerRadius:25,style:.continuous))
        }
        .padding(18)
    }
}

@MainActor
private struct AimControl: View {
    @EnvironmentObject private var game: Game
    let diameter: CGFloat
    @State private var initial: Double?
    var body: some View {
        ZStack {
            DialMarks(color:PG.ink).frame(width:diameter*1.86,height:diameter*1.86)
                .rotationEffect(.radians(game.aim))
            Capsule().fill(PG.coral).frame(width:3,height:13)
                .offset(y:-diameter*0.85).rotationEffect(.radians(game.aim))
            Color.clear.contentShape(Rectangle()).frame(width:diameter*2.5,height:diameter*1.05)
                .gesture(DragGesture(minimumDistance:2).onChanged { value in
                    if initial == nil { initial = game.aim }
                    game.changeAim((initial ?? 0)+Double(value.translation.width)*0.0025)
                }.onEnded { _ in initial = nil })
                .accessibilityHidden(true)
            Button { game.primary() } label: {
                ZStack {
                    Circle().fill(.white.opacity(0.31))
                    Circle().strokeBorder(.white.opacity(0.91),lineWidth:1.2)
                    BallArt().frame(width:diameter*0.70,height:diameter*0.70)
                }.frame(width:diameter,height:diameter)
            }
            .accessibilityLabel("轻触白球准备")
            .accessibilityValue(String(format:"瞄准偏角 %+.1f 度",game.aim*180 / .pi))
            .accessibilityAdjustableAction { direction in
                game.changeAim(game.aim+(direction == .increment ? 1 : -1)*Double.pi/360)
            }
        }
    }
}

@MainActor
private struct Controls: View {
    @EnvironmentObject private var game: Game
    private var wind: String {
        let w = game.hole.wind
        if game.club == .putter { return "地面滚动" }
        if w.length < 0.05 { return "无风" }
        let gap = game.hole.cup-game.position
        let angle = atan2(w.x,w.y)-atan2(gap.x,gap.y)
        let arrow = ["↑","↗","→","↘","↓","↙","←","↖"][(Int((angle*4 / .pi).rounded())+16)%8]
        return String(format:"风 %@ %.1f m/s",arrow,w.length)
    }

    var body: some View {
        VStack(spacing:3) {
            Button { game.primary() } label: {
                Text(game.touch ? "轻触白球准备 · 触控" : "轻触白球准备")
                    .font(.title3.weight(.semibold)).frame(minHeight:33)
            }
            HStack(spacing:7) {
                Text(wind)
                Text("/").opacity(0.42)
                if let shot = game.forecast {
                    Text("\(Int(game.club.reference*100))% · \(PG.metres(shot.distance)) m · \(shot.description)")
                        .foregroundStyle(shot.lie.penalty || !shot.impacts.isEmpty ? PG.coral : PG.muted)
                } else { Text("计算落点…") }
            }.font(.subheadline).foregroundStyle(PG.muted)
            HStack(spacing:8) {
                Button { game.show(.bag) } label: {
                    HStack(spacing:5) {
                        Image(systemName:"figure.golf").foregroundStyle(PG.ink)
                        Text(game.club.profile.name)
                        Image(systemName:"chevron.up").font(.caption2.bold())
                    }.frame(minHeight:48)
                }.foregroundStyle(PG.blue)
                Spacer(minLength:1)
                Button("挥杆教学") { game.show(.lesson) }.frame(minHeight:48)
                Spacer(minLength:1)
                Button("试挥 · 不计杆") { game.prepare(practice:true) }
                    .foregroundStyle(PG.blue).frame(minHeight:48)
            }
            .font(.system(size:16,weight:.medium)).padding(.top,5)
        }
        .lineLimit(1).minimumScaleFactor(0.65).disabled(game.locked)
    }
}
