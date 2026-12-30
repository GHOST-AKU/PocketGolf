import SwiftUI
import PocketGolfCore

@MainActor
struct ClubRoom: View {
    @EnvironmentObject private var game: Game
    @State private var picked: Club?
    @State private var preview: Flight?
    private var club: Club { picked ?? game.club }

    var body: some View {
        GeometryReader { geo in
            let short = geo.size.height < 680
            VStack(alignment:.leading,spacing:short ? 6 : 14) {
                PageHeading(text:"球包   /   \(game.lie.rawValue)",close:game.close)
                HStack {
                    Text(club.profile.name).font(.system(size:short ? 32 : 42,weight:.semibold))
                    Spacer()
                    Button { select(game.suggested) } label: {
                        Text(game.suggested == club ? "当前推荐" : "推荐 \(game.suggested.rawValue)")
                            .font(.subheadline.weight(.medium)).foregroundStyle(PG.blue)
                            .frame(minHeight:44)
                    }
                }.lineLimit(1).minimumScaleFactor(0.72)
                HStack {
                    Stat(title:"距洞",value:"\(PG.metres(game.distance)) m")
                    Stat(title:"标称距离",value:"\(club.profile.metres) m")
                    Stat(title:"参考力度",value:"\(Int(club.reference*100))%")
                }
                ZStack {
                    if let preview, preview.shot.club == club {
                        ShotSection(flight:preview)
                    } else { ProgressView() }
                }
                .frame(maxWidth:.infinity,maxHeight:.infinity)
                .contentShape(Rectangle())
                .gesture(DragGesture(minimumDistance:26).onEnded { e in
                    let i = Club.allCases.firstIndex(of:club) ?? 0
                    let n = i+(e.translation.width < 0 ? 1 : -1)
                    if Club.allCases.indices.contains(n) { select(Club.allCases[n]) }
                })
                if let preview, preview.shot.club == club {
                    let s = preview.shot
                    Text("预计 \(PG.metres(s.distance)) m · \(s.description)")
                        .font(.headline).foregroundStyle(s.lie.penalty ? PG.coral : PG.ink)
                } else { Text("计算落点…").font(.headline) }
                Text(club.profile.lesson)
                    .font(.body).foregroundStyle(PG.muted)
                    .frame(maxWidth:.infinity,minHeight:51,alignment:.topLeading)
                    .lineLimit(3).minimumScaleFactor(0.7)
                bag.frame(height:short ? 89 : 115)
                ActionBar(title:"使用\(club.profile.name)") { game.select(club) }.padding(.bottom,6)
            }.padding(.horizontal,20)
        }
        .background(PG.paper.ignoresSafeArea())
        .task(id:club) {
            let h = game.hole, p = game.position, selection = club, aim = game.aim
            let shot = await Task.detached(priority:.userInitiated) {
                let trial = Simulation.shoot(on:h,from:p,club:selection,aim:aim,strike:.touch(power:selection.reference))
                return Flight(shot:trial,hole:h)
            }.value
            if !Task.isCancelled { preview = shot }
        }
    }

    private func select(_ next: Club) {
        guard next != club else { return }
        game.feedback.tap()
        picked = next
    }

    private var bag: some View {
        HStack(spacing:4) {
            ForEach(Club.allCases) { item in
                let chosen = item == club
                Button { select(item) } label: {
                    VStack(spacing:4) {
                        ClubHead(club:item,selected:chosen)
                        Text(item.rawValue).font(.system(size:15,weight:.semibold))
                            .foregroundStyle(chosen ? .white : PG.ink)
                    }
                    .padding(.vertical,11)
                    .frame(maxWidth:.infinity,maxHeight:.infinity)
                    .background(chosen ? PG.ink : .clear,in:Capsule())
                    .contentShape(Rectangle())
                }
                .accessibilityLabel(item.profile.name)
                .accessibilityAddTraits(chosen ? .isSelected : [])
            }
        }
    }
}

private struct ClubHead: View {
    let club: Club
    let selected: Bool
    var body: some View {
        Canvas { c,s in
            let k = min(s.width/42,s.height/76)
            c.translateBy(x:s.width*0.5,y:s.height)
            c.scaleBy(x:k,y:k)
            let color = selected ? PG.lime : PG.ink
            let h = min(72,44+Double(club.profile.metres)*0.14)
            var shaft = Path()
            shaft.move(to:CGPoint(x:11,y:-h))
            shaft.addLine(to:CGPoint(x:-2,y:-6))
            c.stroke(shaft,with:.color(color),lineWidth:2.1)
            switch club {
            case .driver:
                c.fill(Path(roundedRect:.init(x:-17,y:-19,width:24,height:19),cornerRadius:8),with:.color(color))
            case .putter:
                c.fill(Path(roundedRect:.init(x:-16,y:-8,width:29,height:8),cornerRadius:2.5),with:.color(color))
            default:
                var face = Path()
                let rise: Double = club == .iron7 ? 9 : (club == .iron9 ? 12 : (club == .wedge ? 16 : 18))
                face.move(to:.init(x:-16,y:-rise))
                face.addQuadCurve(to:.init(x:-1,y:-9),control:.init(x:-8,y:-rise))
                face.addLine(to:.init(x:2,y:-1))
                face.addQuadCurve(to:.init(x:-16,y:-rise),control:.init(x:-22,y:3))
                c.fill(face,with:.color(color))
            }
        }.accessibilityHidden(true)
    }
}

/// The vertical profile samples the same flight as the on-course camera.
/// Horizontal coordinates are travel distance, so a deflection never folds
/// the ground polygon back through itself.
struct ShotSection: View {
    let flight: Flight

    var body: some View {
        Canvas { c,s in
            let samples = flight.world
            guard samples.count > 1, s.width > 32, s.height > 30 else { return }
            var distance = [0.0], total = 0.0
            var bottom = Double.infinity, top = -Double.infinity
            for i in samples.indices {
                if i > 0 {
                    let step = samples[i]-samples[i-1]
                    total += hypot(step.x,step.y)
                    distance.append(total)
                }
                top = max(top,samples[i].z)
                bottom = min(bottom,samples[i].z-flight.shot.path[i].z)
            }
            let left = 14.0, baseline = s.height-14.0
            let dx = (s.width-2*left)/max(0.1,total)
            let dy = (s.height-35)/max(1,top-bottom)
            func point(_ index: Int, ground: Bool = false) -> CGPoint {
                let z = samples[index].z-(ground ? flight.shot.path[index].z : 0)
                return CGPoint(x:left+distance[index]*dx,y:baseline-(z-bottom)*dy)
            }
            var ground = Path(), path = Path()
            ground.move(to:CGPoint(x:0,y:s.height))
            ground.addLine(to:.init(x:0,y:point(0,ground:true).y))
            path.move(to:point(0))
            for i in samples.indices {
                ground.addLine(to:point(i,ground:true))
                path.addLine(to:point(i))
            }
            let last = samples.count-1
            ground.addLine(to:CGPoint(x:s.width,y:point(last,ground:true).y))
            ground.addLine(to:CGPoint(x:s.width,y:s.height))
            ground.closeSubpath()
            c.fill(ground,with:.color(PG.green))
            for i in 1...4 {
                let x = s.width*Double(i)/5
                var tick = Path()
                tick.move(to:CGPoint(x:x,y:4))
                tick.addLine(to:CGPoint(x:x,y:s.height))
                c.stroke(tick,with:.color(PG.ink.opacity(0.2)),style:StrokeStyle(lineWidth:0.8,dash:[3,5]))
            }
            c.stroke(path,with:.color(PG.blue),style:StrokeStyle(lineWidth:2.4,lineCap:.round,lineJoin:.round))
            for hit in flight.shot.impacts {
                let v = point(min(last,hit.index))
                c.fill(Path(ellipseIn:.init(x:v.x-4,y:v.y-4,width:8,height:8)),with:.color(PG.coral))
            }
            for i in [0,last] {
                let pos = point(i)
                let dot = Path(ellipseIn:.init(x:pos.x-6,y:pos.y-6,width:12,height:12))
                c.fill(dot,with:.color(.white))
                c.stroke(dot,with:.color(PG.blue),lineWidth:1.6)
            }
        }
        .background(PG.aqua.opacity(0.58))
        .clipShape(RoundedRectangle(cornerRadius:22,style:.continuous))
        .accessibilityLabel(flight.shot.club == .putter ? "地面推杆剖面" : "模拟弹道剖面")
    }
}
