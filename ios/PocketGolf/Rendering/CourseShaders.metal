#include <metal_stdlib>
using namespace metal;

// Mirrors CourseVertex (24 bytes) and Grove.Instance (32 bytes) in the core package.
struct Vertex {
    packed_float3 position;
    uchar4 normalMode;
    uchar4 tint;
    ushort2 uv;
};
struct Instance { float4 position, scale; };
struct View {
    float4 axis;       // cos heading, sin heading, cos tilt, sin tilt
    float4 focus;      // world XYZ, relief
    float4 lens;       // NDC scale XY, perspective coefficient, depth coefficient
    float4 anchor;     // NDC offset XY, heading, grazing
};
struct Varying {
    float4 clip [[position]];
    float2 uv;
    float3 world;
    half3 normal;
    half3 color;
    float depth;
    uint mode [[flat]];
};

static Varying place(Vertex v, float3 p, half light, constant View &view) {
    float3 d = p-view.focus.xyz;
    d.z *= view.focus.w;
    float forward = dot(d.xy,view.axis.yx);
    float2 plane = float2(dot(d.xy,float2(view.axis.x,-view.axis.y)),
                          forward*view.axis.z+d.z*view.axis.w);
    float depth = forward*view.axis.w-d.z*view.axis.z;
    float w = 1.0 + depth*view.lens.z;
    Varying out;
    // Metal's clip-depth interval is [0,w]. The projection used by the
    // overlay is identical up to this Z remapping.
    out.clip = float4(view.anchor.xy*w+plane*view.lens.xy,0.5*(w+depth*view.lens.w),w);
    out.uv = float2(v.uv)/65535.0;
    out.world = p;
    out.normal = (half3(v.normalMode.xyz)-half3(128.0h))/127.0h;
    out.color = half3(v.tint.xyz)*(light/255.0h);
    out.mode = v.normalMode.w;
    out.depth = depth;
    return out;
}

vertex Varying bayVertex(uint id [[vertex_id]], device const Vertex *vertices [[buffer(0)]],
                         constant View &view [[buffer(1)]]) {
    Vertex v = vertices[id];
    return place(v,float3(v.position),1.0h,view);
}

vertex Varying groveVertex(uint id [[vertex_id]], uint iid [[instance_id]],
                           device const Vertex *vertices [[buffer(0)]],
                           constant View &view [[buffer(1)]],
                           device const Instance *items [[buffer(2)]]) {
    Vertex v = vertices[id];
    Instance tree = items[iid];
    return place(v,tree.position.xyz+float3(v.position)*tree.scale.xyz,half(tree.scale.w),view);
}

static float grain(float2 xy) {
    float3 p = fract(xy.xyx*float3(0.1031,0.1030,0.0973));
    p += dot(p,p.yzx+33.33);
    return fract((p.x+p.y)*p.z);
}

fragment half4 bayFragment(Varying v [[stage_in]], texture2d<half> turf [[texture(0)]],
                           constant View &view [[buffer(1)]]) {
    constexpr sampler sampleTurf(coord::normalized,address::clamp_to_edge,
                                  filter::linear,mip_filter::linear);
    half3 color = v.color;
    if (v.mode == 0) {
        half light = 0.88h+0.19h*dot(v.normal,half3(-0.55h,0.34h,0.75h));
        color *= light;
    } else {
        color = turf.sample(sampleTurf,v.uv).rgb;
        float footprint = max(length(dfdx(v.world.xy)),length(dfdy(v.world.xy)));
        if (v.mode == 2) {
            // Level water has its own normals. Shimmer is keyed to world
            // metres and view direction so it stays fixed when zooming.
            float clear = 1.0-smoothstep(0.09,1.15,footprint);
            float wave = sin(dot(v.world.xy,float2(0.31,2.7))+sin(v.world.x*0.67)+view.anchor.z);
            float crest = wave+sin(dot(v.world.xy,float2(-0.37,4.8))+0.6*wave);
            float glint = smoothstep(1.44,1.97,crest)*clear;
            half coast = 1.0h-smoothstep(0.0h,0.50h,v.color.r);
            half3 shelf = mix(half3(0.04h,0.52h,0.85h),half3(0.13h,0.89h,0.87h),coast);
            color = mix(color,shelf,0.12h+0.36h*coast);
            color = mix(color,half3(0.72h,0.97h,1.0h),half(0.23*view.anchor.w+0.34*glint));
        } else {
            half3 n = normalize(v.normal);
            half grade = clamp(dot(n.xy,half2(-1.26h,0.84h))+(n.z-1.0h)*1.34h,-0.46h,0.23h);
            float fine = 1.0-smoothstep(0.06,0.33,footprint);
            half fleck = half((grain(floor(v.world.xy*6.0))-0.5)*fine);
            half sand = smoothstep(0.16h,0.87h,v.color.g);
            half nap = half(sin(dot(v.world.xy,float2(0.86,0.52)))*0.012);
            color *= 1.0h+half(view.axis.w)*(grade+mix(0.052h,0.112h,sand)*fleck+nap*(1.0h-sand));
            color.b += max(0.0h,-grade)*0.086h;
        }
    }
    float haze = view.axis.w*clamp(1.0-1.0/max(0.1,1.0+view.lens.z*v.depth),0.0,0.90);
    return half4(mix(color,half3(0.55h,0.89h,1.0h),half(0.31*haze)),1.0h);
}
