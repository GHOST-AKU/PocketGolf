import SwiftUI
import PocketGolfCore

enum PG {
    static let paper = Color(rgb:0xf7f8f2)
    static let ink = Color(rgb:0x101410)
    static let black = Color(rgb:0x090e0c)
    static let muted = Color(rgb:0x4b554e)
    static let blue = Color(rgb:0x154dff)
    static let coral = Color(rgb:0xff3c14)
    static let green = Color(rgb:0x3af67a)
    static let lime = Color(rgb:0xd6ff49)
    static let aqua = Color(rgb:0xa8eeff)
    static func metres(_ value: Double) -> String {
        String(format:value >= 100 ? "%.0f" : (value < 1 ? "%.2f" : "%.1f"),value)
    }
    static func number(_ index: Int) -> String { String(format:"%02d",index+1) }
    static func score(_ shots: Int) -> String { shots > 0 ? "+\(shots)" : (shots == 0 ? "E" : "\(shots)") }
}

extension Color {
    init(rgb value: Int) {
        self.init(.sRGB,red:Double((value >> 16) & 255)/255,
                  green:Double((value >> 8) & 255)/255,blue:Double(value & 255)/255,opacity:1)
    }
}

struct Pennant: View {
    var body: some View {
        Canvas { c,s in
            c.scaleBy(x:s.width/48,y:s.height/48)
            var p = Path()
            p.move(to:.init(x:20,y:8))
            p.addLine(to:.init(x:41,y:15))
            p.addLine(to:.init(x:16,y:24))
            p.closeSubpath()
            c.fill(p,with:.color(PG.coral))
            c.fill(Path(ellipseIn:.init(x:11,y:26,width:12,height:12)),with:.color(PG.ink))
        }.aspectRatio(1,contentMode:.fit).accessibilityHidden(true)
    }
}

struct Metric: View {
    let value: String
    let unit: String
    let size: CGFloat
    var body: some View {
        HStack(alignment:.firstTextBaseline,spacing:size*0.07) {
            Text(verbatim:value)
                .font(.system(size:size,weight:.medium))
                .kerning(-size*0.058)
            Text(unit).font(.system(size:size*0.37,weight:.semibold))
        }
        .lineLimit(1).minimumScaleFactor(0.48)
        .accessibilityElement(children:.combine)
    }
}

/// The concave map window follows the same curve in either orientation of
/// the camera. Only the course is clipped. Controls remain 44 pt touch targets.
struct CoastWindow: Shape {
    func path(in r: CGRect) -> Path {
        let a = min(r.height*0.059,31), w = r.width, h = r.height
        var p = Path()
        p.move(to:CGPoint(x:0,y:a*1.65))
        p.addCurve(to:CGPoint(x:w,y:a*0.85),
                   control1:CGPoint(x:w*0.35,y:a*1.82),control2:CGPoint(x:w*0.54,y:-a*1.13))
        p.addLine(to:CGPoint(x:w,y:h-a*1.8))
        p.addCurve(to:CGPoint(x:0,y:h-a),
                   control1:CGPoint(x:w*0.54,y:h+a*1.1),control2:CGPoint(x:w*0.38,y:h+a*0.49))
        p.closeSubpath()
        return p
    }
}

struct OrbButton: View {
    let symbol: String
    let label: String
    var background: Color = .white
    var tint: Color = PG.ink
    let action: () -> Void
    var body: some View {
        Button(action:action) {
            Image(systemName:symbol).font(.system(size:16,weight:.semibold))
                .frame(width:44,height:44)
                .foregroundStyle(tint)
                .background(background,in:Circle())
                .overlay(Circle().strokeBorder(tint.opacity(0.09)))
        }
        .accessibilityLabel(label)
    }
}

struct ActionBar: View {
    let title: String
    var symbol = "arrow.right"
    var fill = PG.ink
    var tint = Color.white
    let action: () -> Void
    @Environment(\.isEnabled) private var enabled
    var body: some View {
        Button(action:action) {
            HStack(spacing:12) {
                Text(title).lineLimit(1).minimumScaleFactor(0.7)
                Spacer(minLength:2)
                Image(systemName:symbol)
            }
            .font(.system(size:18,weight:.semibold))
            .padding(.horizontal,23).frame(height:57)
            .foregroundStyle(tint)
            .background(fill,in:Capsule())
            .opacity(enabled ? 1 : 0.43)
        }
    }
}

struct PageHeading: View {
    let text: String
    var dark = false
    let close: () -> Void
    var body: some View {
        HStack {
            Text(text).font(.title2.weight(.semibold)).tracking(-0.4)
                .foregroundStyle(dark ? Color.white : PG.ink)
            Spacer()
            OrbButton(symbol:"xmark",label:"关闭",background:dark ? .white.opacity(0.14) : .white,
                      tint:dark ? .white : PG.ink,action:close)
        }
        .padding(.top,4)
    }
}

/// A small, fixed-size vector drawing is shared by the tee and the arming dial.
/// Stagger the dimples and squash them tangentially near the silhouette.
struct BallArt: View {
    var body: some View {
        Canvas { c,size in
            let r = min(size.width,size.height)/2
            c.translateBy(x:size.width/2,y:size.height/2)
            c.scaleBy(x:r,y:r)
            c.fill(Path(ellipseIn:CGRect(x:-1,y:-1,width:2,height:2)),with:
                .radialGradient(Gradient(colors:[.white,Color(rgb:0xf9fcff),Color(rgb:0xc4cfd7),.white]),
                                center:CGPoint(x:-0.29,y:-0.35),startRadius:0.04,endRadius:1.56))
            for row in -7...7 {
                for col in -7...7 {
                    let x = Double(col)*0.151+(row%2 == 0 ? 0 : 0.0755)
                    let y = Double(row)*0.133
                    let d = hypot(x,y)
                    guard d < 0.958 else { continue }
                    var cell = c
                    cell.translateBy(x:x,y:y)
                    cell.rotate(by:.radians(atan2(y,x)))
                    cell.scaleBy(x:sqrt(1-d*d),y:1)
                    cell.rotate(by:.radians(-atan2(y,x)))
                    cell.fill(Path(ellipseIn:CGRect(x:-0.057,y:-0.057,width:0.114,height:0.114)),
                              with:.linearGradient(Gradient(colors:[Color(rgb:0x5e6979).opacity(0.32),.white.opacity(0.89)]),
                                                   startPoint:.init(x:-0.026,y:-0.049),endPoint:.init(x:0.03,y:0.05)))
                }
            }
        }
        .aspectRatio(1,contentMode:.fit)
        .shadow(color:PG.black.opacity(0.23),radius:5,x:1,y:5)
        .accessibilityHidden(true)
    }
}

struct DialMarks: View {
    var color: Color
    var full = false
    var body: some View {
        Canvas { c,s in
            let r = min(s.width,s.height)*0.49
            c.translateBy(x:s.width*0.5,y:s.height*0.5)
            for i in (full ? -60 : -30)..<(full ? 60 : 31) {
                let major = i%10 == 0
                var line = Path()
                line.move(to:CGPoint(x:0,y:-r))
                let len = major ? 0.145 : (i%5 == 0 ? 0.096 : 0.05)
                line.addLine(to:CGPoint(x:0,y:-r*(1-len)))
                var stroke = c
                stroke.rotate(by:.degrees(Double(i)*3))
                stroke.stroke(line,with:.color(color.opacity(major ? 1 : 0.53)),lineWidth:major ? 1.7 : 0.9)
            }
        }
        .aspectRatio(1,contentMode:.fit).accessibilityHidden(true).allowsHitTesting(false)
    }
}

struct Stat: View {
    let title: String
    let value: String
    var body: some View {
        VStack(alignment:.leading,spacing:4) {
            Text(title).font(.footnote).opacity(0.72)
            Text(verbatim:value).font(.title3.weight(.medium)).monospacedDigit()
        }
        .lineLimit(1).minimumScaleFactor(0.68)
        .frame(maxWidth:.infinity,alignment:.leading)
        .accessibilityElement(children:.combine)
    }
}
