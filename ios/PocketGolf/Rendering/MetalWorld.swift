import Foundation
import PocketGolfCore
@preconcurrency import MetalKit

private enum RenderFailure: Error { case pipeline, allocation }

/// One immutable pipeline cache for every hole. Constructed on the mesh worker.
private final class MetalPipelines: @unchecked Sendable {
    static let shared = try? MetalPipelines()
    let device: MTLDevice
    let queue: MTLCommandQueue
    let terrain, grove: MTLRenderPipelineState
    let depth: MTLDepthStencilState

    private init() throws {
        guard let device = MTLCreateSystemDefaultDevice(), let queue = device.makeCommandQueue(),
              let library = device.makeDefaultLibrary() else { throw RenderFailure.pipeline }
        func pipeline(_ name: String) throws -> MTLRenderPipelineState {
            let descriptor = MTLRenderPipelineDescriptor()
            descriptor.vertexFunction = library.makeFunction(name:name)
            descriptor.fragmentFunction = library.makeFunction(name:"bayFragment")
            descriptor.colorAttachments[0].pixelFormat = .bgra8Unorm
            descriptor.depthAttachmentPixelFormat = .depth32Float
            return try device.makeRenderPipelineState(descriptor:descriptor)
        }
        let descriptor = MTLDepthStencilDescriptor()
        descriptor.depthCompareFunction = .less
        descriptor.isDepthWriteEnabled = true
        guard let depth = device.makeDepthStencilState(descriptor:descriptor) else { throw RenderFailure.pipeline }
        self.device = device
        self.queue = queue
        self.depth = depth
        terrain = try pipeline("bayVertex")
        grove = try pipeline("groveVertex")
    }
}

private struct Uniforms {
    let axis, focus, lens, anchor: SIMD4<Float>
    init(_ c: Camera) {
        axis = SIMD4(Float(c.ca),Float(c.sa),Float(c.cp),Float(c.sp))
        focus = SIMD4(Float(c.focus.x),Float(c.focus.y),Float(c.focus.z),Float(c.relief))
        lens = SIMD4(Float(2*c.scale/c.size.width),Float(2*c.scale/c.size.height),Float(c.lens),1/1800)
        anchor = SIMD4(Float(2*c.anchor.x/c.size.width-1),Float(1-2*c.anchor.y/c.size.height),
                       Float(c.heading),Float(pow(c.sp,5)))
    }
}

/// CPU-side mesh and diffuse image are released immediately after upload.
/// Buffer ownership is immutable, shared only between a loader and the main view.
final class MetalWorld: @unchecked Sendable {
    private struct Forest {
        let model, instances: MTLBuffer
        let count, copies: Int
    }
    private let pipeline: MetalPipelines
    private let turf: MTLTexture
    private let ground, indices, props: MTLBuffer
    private let tiles: [TerrainTile]
    private let type: MTLIndexType
    private let elementSize, offset, solidCount: Int
    private let spacing: Double
    private let forests: [Forest]
    var device: MTLDevice { pipeline.device }

    init(_ hole: Hole) throws {
        guard let gpu = MetalPipelines.shared else { throw RenderFailure.pipeline }
        pipeline = gpu
        func buffer<T>(_ a: [T]) throws -> MTLBuffer {
            try a.withUnsafeBufferPointer { p in
                guard let start = p.baseAddress, let result = gpu.device.makeBuffer(
                    bytes:start,length:p.count*MemoryLayout<T>.stride,options:.storageModeShared)
                else { throw RenderFailure.allocation }
                return result
            }
        }
        let mesh = try TerrainMesh(hole:hole)
        try Task.checkCancellation()
        ground = try buffer(mesh.vertices)
        offset = mesh.near.count
        spacing = mesh.spacing
        tiles = mesh.tiles
        if mesh.vertices.count <= 65535 {
            type = .uint16
            elementSize = 2
            indices = try buffer((mesh.near+mesh.far).map { UInt16($0) })
        } else {
            type = .uint32
            elementSize = 4
            indices = try buffer(mesh.near+mesh.far)
        }
        props = try buffer(mesh.solids)
        solidCount = mesh.solids.count
        var foliage: [Forest] = []
        for kind in [Species.pine,.cypress,.broadleaf,.orange] where hole.trees.contains(where: { $0.kind == kind }) {
            let grove = Grove(kind:kind,trees:hole.trees)
            foliage.append(Forest(model:try buffer(grove.model),instances:try buffer(grove.instances),
                                  count:grove.model.count,copies:grove.instances.count))
        }
        forests = foliage
        try Task.checkCancellation()
        guard let image = MapInk(hole).atlas() else { throw RenderFailure.allocation }
        turf = try MTKTextureLoader(device:gpu.device).newTexture(cgImage:image,options:[
            .SRGB:false, .origin:MTKTextureLoader.Origin.topLeft.rawValue, .generateMipmaps:true
        ])
    }

    @MainActor func draw(_ c: Camera, in view: MTKView, wide: inout Bool) {
        guard let descriptor = view.currentRenderPassDescriptor, let drawable = view.currentDrawable,
              let commands = pipeline.queue.makeCommandBuffer() else { return }
        descriptor.depthAttachment.storeAction = .dontCare
        guard let encoder = commands.makeRenderCommandEncoder(descriptor:descriptor) else { return }
        var constants = Uniforms(c)
        let length = MemoryLayout<Uniforms>.stride
        encoder.setVertexBytes(&constants,length:length,index:1)
        encoder.setFragmentBytes(&constants,length:length,index:1)
        encoder.setDepthStencilState(pipeline.depth)
        encoder.setRenderPipelineState(pipeline.terrain)
        encoder.setFragmentTexture(turf,index:0)
        encoder.setVertexBuffer(ground,offset:0,index:0)
        let pixels = spacing*c.scale*Double(view.drawableSize.width)/c.size.width
        wide = pixels < (wide ? 7.5 : 6)
        let startOffset = wide ? offset : 0
        func submit(_ start: Int, _ end: Int) {
            encoder.drawIndexedPrimitives(type:.triangle,indexCount:end-start,indexType:type,
                                          indexBuffer:indices,indexBufferOffset:(startOffset+start)*elementSize)
        }
        var first = -1, end = 0
        for tile in tiles {
            if tile.visible(c) {
                let r = wide ? tile.far : tile.near
                if first < 0 { first = r.lowerBound }
                end = r.upperBound
            } else if first >= 0 {
                submit(first,end)
                first = -1
            }
        }
        if first >= 0 { submit(first,end) }
        encoder.setVertexBuffer(props,offset:0,index:0)
        encoder.drawPrimitives(type:.triangle,vertexStart:0,vertexCount:solidCount)
        encoder.setRenderPipelineState(pipeline.grove)
        for forest in forests {
            encoder.setVertexBuffer(forest.model,offset:0,index:0)
            encoder.setVertexBuffer(forest.instances,offset:0,index:2)
            encoder.drawPrimitives(type:.triangle,vertexStart:0,vertexCount:forest.count,instanceCount:forest.copies)
        }
        encoder.endEncoding()
        commands.present(drawable)
        commands.commit()
    }
}

@MainActor final class MetalViewport: NSObject, MTKViewDelegate {
    let view: MTKView
    var world: MetalWorld? {
        didSet {
            if let world { view.device = world.device }
            wide = false
        }
    }
    var camera: Camera? {
        didSet { if oldValue != camera { view.setNeedsDisplay() } }
    }
    private var wide = false

    override init() {
        view = MTKView(frame:.zero,device:MTLCreateSystemDefaultDevice())
        super.init()
        view.isUserInteractionEnabled = false
        view.isPaused = true
        view.enableSetNeedsDisplay = true
        view.autoResizeDrawable = false
        view.depthStencilPixelFormat = .depth32Float
        view.colorPixelFormat = .bgra8Unorm
        view.clearColor = MTLClearColor(red:0.85,green:0.95,blue:0.95,alpha:1)
        view.delegate = self
        view.isHidden = true
    }

    func resize(to bounds: CGRect, scale: CGFloat) {
        view.frame = bounds
        let factor = min(scale,960/max(1,bounds.width))
        let size = CGSize(width:max(1,ceil(bounds.width*factor)),height:max(1,ceil(bounds.height*factor)))
        if view.drawableSize != size { view.drawableSize = size; view.setNeedsDisplay() }
    }
    func mtkView(_ view: MTKView, drawableSizeWillChange size: CGSize) { view.setNeedsDisplay() }
    func draw(in view: MTKView) {
        guard let world, let camera else { return }
        world.draw(camera,in:view,wide:&wide)
    }
}
