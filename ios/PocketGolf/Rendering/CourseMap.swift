import SwiftUI
import MetalKit
import UIKit
import QuartzCore
import PocketGolfCore

enum MapGesture {
    case drag(dx: Double, dy: Double)
    case swipe(up: Bool)
    case magnify(Double)
    case rotate(Double)
    case reset
}

struct MapState {
    let hole: Hole
    let player: Vec
    var orbit: Orbit
    var forecast: Shot?
    var route: Route?
    var walkProgress: Double?
    var flight: Flight?
    var frame: Double = 0
    var lens: Lens = .cinema
    var reduced = false
    var guide = false
    var uniform = false
    var holeOnly = false
    var probe: Vec?

    func camera(_ size: Viewport, flat: Bool) -> Camera {
        if let flight {
            return flight.camera(size,frame:frame,mode:flat ? .plan : lens,reduced:reduced)
        }
        if let route, orbit.tilt == 0 || flat {
            return .walking(size,route:route,hole:hole,zoom:orbit.zoom)
        }
        var adjusted = orbit
        if flat { adjusted.tilt = 0 }
        return .inspect(size,hole:hole,ball:player,orbit:adjusted,whole:guide,uniform:uniform)
    }
}

struct CourseMap: UIViewRepresentable, Animatable {
    var state: MapState
    var interact: ((MapGesture) -> Void)?

    var animatableData: AnimatablePair<AnimatablePair<Double,Double>,AnimatablePair<Double,Double>> {
        get { .init(.init(state.orbit.tilt,state.orbit.yaw),.init(state.orbit.zoom,state.orbit.pitch)) }
        set {
            state.orbit.tilt = newValue.first.first
            state.orbit.yaw = newValue.first.second
            state.orbit.zoom = newValue.second.first
            state.orbit.pitch = newValue.second.second
        }
    }

    func makeUIView(context: Context) -> CourseHost { CourseHost(frame:.zero) }
    func updateUIView(_ view: CourseHost, context: Context) {
        view.interact = interact
        view.update(state)
    }
    static func dismantleUIView(_ view: CourseHost, coordinator: ()) { view.releaseScene() }
}

private final class PlanView: UIView {
    var inkLayer: MapInk?
    var camera: Camera? {
        didSet { if oldValue != camera { setNeedsDisplay() } }
    }

    override func draw(_ rect: CGRect) {
        guard let c = UIGraphicsGetCurrentContext(), let camera else { return }
        c.setFillColor(ink(0xd9f2f2))
        c.fill(bounds)
        inkLayer?.paint(c,camera:camera)
    }
}

/// Static vector terrain, depth-tested world and point-resolution annotations
/// are separate layers. Meter changes do not resample the course or GPU mesh.
final class CourseHost: UIView, UIGestureRecognizerDelegate {
    private let plan = PlanView()
    private let gpu = MetalViewport()
    private let marks = MapMarks()
    private let label = UILabel()
    private var loading: Task<Void,Never>?
    private var availabilityError = false
    private var state: MapState?
    private var prior: Camera?
    private var previousLens: Lens?
    private var switchStart: Double?
    private var lastDraw: Camera?
    private var panAxis = 0
    private var totalY: CGFloat = 0
    var interact: ((MapGesture) -> Void)?

    override init(frame: CGRect) {
        super.init(frame:frame)
        backgroundColor = UIColor(cgColor:ink(0xd9f2f2))
        plan.isOpaque = true
        plan.contentMode = .redraw
        marks.isOpaque = false
        marks.backgroundColor = .clear
        marks.contentMode = .redraw
        label.font = .systemFont(ofSize:12,weight:.medium)
        label.backgroundColor = UIColor.white.withAlphaComponent(0.92)
        label.textColor = UIColor(cgColor:ink(0x19422e))
        label.layer.cornerRadius = 10
        label.clipsToBounds = true
        label.isHidden = true
        label.textAlignment = .center
        for v in [plan,gpu.view,marks,label] as [UIView] {
            v.isUserInteractionEnabled = false
            addSubview(v)
        }
        let pan = UIPanGestureRecognizer(target:self,action:#selector(CourseHost.pan(_:)))
        pan.maximumNumberOfTouches = 1
        let reset = UITapGestureRecognizer(target:self,action:#selector(resetView))
        reset.numberOfTapsRequired = 2
        let pinch = UIPinchGestureRecognizer(target:self,action:#selector(CourseHost.pinch(_:)))
        let turn = UIRotationGestureRecognizer(target:self,action:#selector(CourseHost.rotate(_:)))
        for recognizer in [pan,reset,pinch,turn] as [UIGestureRecognizer] {
            recognizer.delegate = self
            addGestureRecognizer(recognizer)
        }
    }

    required init?(coder: NSCoder) { nil }

    func releaseScene() {
        loading?.cancel()
        loading = nil
        gpu.world = nil
        state = nil
        interact = nil
    }

    func update(_ next: MapState) {
        if state?.hole.id != next.hole.id {
            loading?.cancel()
            loading = nil
            gpu.world = nil
            availabilityError = false
            plan.inkLayer = MapInk(next.hole)
            plan.setNeedsDisplay()
            prior = nil
            lastDraw = nil
        }
        if next.flight != nil && previousLens != next.lens && state?.flight != nil && !next.reduced {
            prior = lastDraw
            switchStart = CACurrentMediaTime()
        } else if next.flight == nil {
            switchStart = nil
            prior = nil
        }
        previousLens = next.lens
        state = next
        if next.orbit.tilt > 0 || (!next.guide && !next.reduced && next.lens != .plan) { prepare(next.hole) }
        refresh()
    }

    private func prepare(_ hole: Hole) {
        guard gpu.world == nil, loading == nil, !availabilityError else { return }
        let task = Task.detached(priority:.userInitiated) { try MetalWorld(hole) }
        loading = Task { [weak self] in
            let result = await withTaskCancellationHandler {
                await task.result
            } onCancel: {
                task.cancel()
            }
            guard !Task.isCancelled, let self, self.state?.hole.id == hole.id else { return }
            switch result {
            case .success(let world): self.gpu.world = world
            case .failure: self.availabilityError = true
            }
            self.loading = nil
            self.refresh()
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        plan.frame = bounds
        marks.frame = bounds
        gpu.resize(to:bounds,scale:window?.screen.scale ?? traitCollection.displayScale)
        label.frame = CGRect(x:bounds.midX-81,y:bounds.height*0.12,width:162,height:26)
        refresh()
    }

    private func refresh() {
        guard let state, bounds.width > 0, bounds.height > 0 else { return }
        let size = Viewport(bounds.width,bounds.height)
        let noGPU = gpu.world == nil
        var camera = state.camera(size,flat:noGPU)
        if let t = switchStart, let prior {
            let f = (CACurrentMediaTime()-t)/0.34
            if f < 1 { camera = prior.blend(to:camera,progress:smooth(f)) }
            else { switchStart = nil; self.prior = nil }
        }
        lastDraw = camera
        let tilted = !noGPU && camera.pitch > 0.0001
        plan.isHidden = tilted
        gpu.view.isHidden = !tilted
        if tilted { gpu.camera = camera } else { plan.camera = camera; gpu.camera = nil }
        label.isHidden = !noGPU || state.orbit.tilt == 0
        if !label.isHidden { label.text = availabilityError ? "3D 暂不可用 · 俯视图" : "正在构建球道…" }
        marks.camera = camera
        marks.state = state
        marks.setNeedsDisplay()
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                           shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
        (gestureRecognizer is UIPinchGestureRecognizer || gestureRecognizer is UIRotationGestureRecognizer) &&
        (otherGestureRecognizer is UIPinchGestureRecognizer || otherGestureRecognizer is UIRotationGestureRecognizer)
    }

    @objc private func pan(_ r: UIPanGestureRecognizer) {
        let t = r.translation(in:self)
        if r.state == .began {
            panAxis = abs(t.y) > abs(t.x) ? 2 : 1
            totalY = 0
        }
        if r.state == .began || r.state == .changed {
            totalY += t.y
            if panAxis == 1 || (state?.orbit.tilt ?? 0) > 0 {
                interact?(.drag(dx:t.x/bounds.width,dy:t.y/bounds.height))
            }
            r.setTranslation(.zero,in:self)
        }
        if r.state == .ended && panAxis == 2 && abs(totalY) > bounds.height*0.21 {
            interact?(.swipe(up:totalY < 0))
        }
    }
    @objc private func resetView() { interact?(.reset) }
    @objc private func pinch(_ r: UIPinchGestureRecognizer) {
        guard r.state == .changed else { return }
        interact?(.magnify(r.scale))
        r.scale = 1
    }
    @objc private func rotate(_ r: UIRotationGestureRecognizer) {
        guard r.state == .changed else { return }
        interact?(.rotate(r.rotation))
        r.rotation = 0
    }
}
