import SwiftUI
import PocketGolfCore

@MainActor
struct CourseBook: View {
    @EnvironmentObject private var game: Game
    @State private var orbit = Orbit()
    @State private var uniform = false
    @State private var station: Double?
    private var hole: Hole { game.course.holes[game.guideIndex] }
    private var probe: Vec? { station.map { Vec(0,hole.length*$0) } }
    private var reading: String {
        let z = hole.height(Vec())
        if let p = probe {
            let lie = hole.lie(p)
            let label = lie == .water ? "水面" : lie.rawValue
            return String(format:"%.1f m · %@ · %+.1f m",p.y,label,hole.height(p)-z)
        }
        return String(format:"攻旗直线   /   高差 %+.1f m",hole.height(hole.cup)-z)
    }
    private var opening: String {
        let direction = hole.opening == 0 ? "正前方" : "\(hole.opening < 0 ? "左" : "右") \(abs(hole.opening))°"
        return "\(Club.recommend(on:hole,at:Vec()).profile.name)  ·  \(direction)"
    }

    var body: some View {
        GeometryReader { geo in
            let short = geo.size.height < 671
            VStack(spacing:short ? 3 : 9) {
                PageHeading(text:"潮汐湾  /  18 洞",close:game.close).padding(.horizontal,19)
                HStack(alignment:.center) {
                    VStack(alignment:.leading,spacing:3) {
                        Text("\(PG.number(hole.index))  \(hole.title)")
                            .font(.system(size:short ? 29 : 39,weight:.semibold)).tracking(-0.5)
                        Text("\(hole.district) · \(hole.signature)").font(.subheadline)
                    }
                    Spacer()
                    VStack(alignment:.trailing,spacing:6) {
                        Text("\(Int(hole.length)) m  /  PAR \(hole.par)").font(.headline)
                        HStack(spacing:4) {
                            Text("难度").font(.caption)
                            ForEach(0..<5,id:\.self) { n in
                                Circle().fill(n < hole.difficulty ? PG.ink : PG.ink.opacity(0.15))
                                    .frame(width:8,height:8)
                            }
                        }.accessibilityElement(children:.ignore).accessibilityLabel("难度 \(hole.difficulty) 星")
                    }
                }.padding(.horizontal,20).lineLimit(1).minimumScaleFactor(0.65)
                map
                VStack(spacing:2) {
                    HStack {
                        Text(reading).monospacedDigit().foregroundStyle(station == nil ? PG.ink : PG.blue)
                        Spacer()
                        Text(station == nil ? "滑动看高差" : opening).foregroundStyle(PG.muted)
                    }.font(.caption.weight(.medium)).lineLimit(1).minimumScaleFactor(0.68)
                    section.frame(height:short ? 28 : 41)
                }.padding(.horizontal,20)
                Text(hole.tactic)
                    .font(.system(size:short ? 14 : 16)).lineSpacing(2)
                    .lineLimit(3).minimumScaleFactor(0.75)
                    .frame(maxWidth:.infinity,minHeight:short ? 46 : 63,alignment:.leading)
                    .padding(.horizontal,21)
                holeStrip
                ActionBar(title:"练习第 \(hole.index+1) 洞",symbol:"flag.fill") {
                    game.startSingle(hole.index)
                }.padding(.horizontal,20)
                if game.round.single {
                    Button("回到正赛 · 第 \(game.official.active.holeIndex+1) 洞") { game.resumeOfficial() }
                        .foregroundStyle(PG.blue).frame(height:41)
                } else {
                    Text("单洞练习不改正赛存档，不扣步数").font(.footnote).foregroundStyle(PG.muted)
                        .padding(.bottom,4)
                }
            }
        }.background(PG.paper.ignoresSafeArea())
    }

    private var map: some View {
        ZStack(alignment:.top) {
            CourseMap(state:MapState(hole:hole,player:Vec(),orbit:orbit,guide:true,uniform:uniform,probe:probe),
                      interact:inspect)
                .clipped()
            HStack(alignment:.top) {
                Button {
                    uniform.toggle()
                    orbit = Orbit()
                    game.feedback.tap()
                } label: {
                    VStack(spacing:3) {
                        Image(systemName:"ruler").font(.title3)
                        Text(uniform ? "统一比例" : "单洞适配").font(.caption2.bold())
                    }
                    .foregroundStyle(uniform ? Color.white : PG.ink)
                    .padding(9)
                    .background(uniform ? PG.blue : Color.white.opacity(0.94),in:RoundedRectangle(cornerRadius:16))
                }
                Spacer()
                Button { tilt(orbit.tilt == 0) } label: {
                    Text(orbit.tilt == 0 ? "3D" : "2D").font(.subheadline.bold())
                        .frame(width:44,height:44).background(.white.opacity(0.91),in:Circle())
                }
            }.padding(12)
        }
    }

    private var section: some View {
        GeometryReader { geo in
            ZStack(alignment:.leading) {
                ElevationStrip(hole:hole).equatable()
                if let station {
                    Rectangle().fill(PG.coral).frame(width:2).offset(x:station*geo.size.width-1)
                }
            }
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance:0).onChanged { event in
                station = bounded(event.location.x/max(1,geo.size.width))
            })
        }
        .accessibilityElement(children:.ignore)
        .accessibilityLabel("攻旗直线剖面")
        .accessibilityValue(reading)
        .accessibilityAdjustableAction { direction in
            station = bounded((station ?? 0) + (direction == .increment ? 0.025 : -0.025))
        }
    }

    private var holeStrip: some View {
        VStack(spacing:0) {
            ForEach(0..<2,id:\.self) { row in
                HStack(spacing:0) {
                    ForEach(0..<9,id:\.self) { column in
                        number(row*9+column)
                    }
                }
            }
        }.padding(.horizontal,11)
    }

    private func number(_ index: Int) -> some View {
        let selected = game.guideIndex == index
        let current = game.official.active.holeIndex == index
        return Button {
            guard !selected else { return }
            station = nil
            game.guideIndex = index
            orbit.zoom = 1
            game.feedback.tap()
        } label: {
            Text(PG.number(index)).font(.system(size:16,weight:.medium)).monospacedDigit()
                .foregroundStyle(selected ? Color.white : PG.ink)
                .frame(width:33,height:33)
                .background(selected ? PG.blue : Color.clear,in:Circle())
                .overlay(Circle().strokeBorder(current && !selected ? PG.blue : .clear,lineWidth:1.5))
                .frame(maxWidth:.infinity,minHeight:42)
                .contentShape(Rectangle())
        }
        .accessibilityLabel("第 \(index+1) 洞，\(game.course.holes[index].title)")
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private func tilt(_ on: Bool) {
        withAnimation(game.minimal ? nil : .easeInOut(duration:0.62)) {
            if on { orbit.tilt = 1 }
            else { orbit = Orbit() }
        }
    }

    private func inspect(_ command: MapGesture) {
        switch command {
        case let .drag(dx,dy):
            if orbit.tilt > 0 {
                orbit.yaw -= dx*3.5
                orbit.pitch = bounded(orbit.pitch+dy*1.65,0.32,1.38)
            }
        case .magnify(let ratio): orbit.zoom = bounded(orbit.zoom*ratio,0.65,7)
        case .rotate(let rad):
            if orbit.tilt == 0 { orbit.tilt = 1 }
            orbit.yaw -= rad
        case .swipe(let up): tilt(up)
        case .reset: tilt(false)
        }
    }
}

/// True tee-to-pin section. The top edge shows the surface that a roller
/// would encounter at each point of the same line selected on the map.
private struct ElevationStrip: View, Equatable {
    let hole: Hole
    static func == (lhs: Self, rhs: Self) -> Bool { lhs.hole.id == rhs.hole.id }
    var body: some View {
        Canvas { c,s in
            let profile = (0...240).map { hole.world(Vec(0,Double($0)*hole.length/240)) }
            let bottom = (profile.map(\.z).min() ?? 0)-0.8
            let span = max(3,(profile.map(\.z).max() ?? 0)-bottom)
            func point(_ i: Int) -> CGPoint {
                CGPoint(x:s.width*Double(i)/240,y:3+(s.height-3)*(1-(profile[i].z-bottom)/span))
            }
            for n in 0..<240 {
                let a = point(n), b = point(n+1)
                let lie = hole.lie(profile[n])
                let fill: Color
                switch lie {
                case .sand: fill = Color(rgb:0xffbd59)
                case .green: fill = PG.green
                case .water: fill = PG.aqua
                case .bridge: fill = Color(rgb:0xb7774c)
                default: fill = PG.lime
                }
                let y = min(a.y,b.y)
                c.fill(Path(CGRect(x:a.x,y:y,width:b.x-a.x+0.5,height:s.height-y)),with:.color(fill))
                var edge = Path()
                edge.move(to:a)
                edge.addLine(to:b)
                c.stroke(edge,with:.color(lie == .water ? PG.blue : PG.ink),
                         style:.init(lineWidth:1.4,lineCap:.round))
            }
        }
    }
}
