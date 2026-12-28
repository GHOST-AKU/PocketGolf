shader_type spatial;
render_mode unshaded, cull_disabled, skip_vertex_transform, fog_disabled;

uniform vec4 axis;
uniform vec4 eye;
uniform vec2 anchor;
uniform vec4 lens;
uniform vec4 horizon;
uniform sampler2D turf : source_color, filter_linear_mipmap, repeat_disable;
uniform bool backdrop = false;
uniform bool ground = false;
varying vec3 world;
varying vec3 grade;
varying float distance_m;

void vertex() {
    world = (MODEL_MATRIX * vec4(VERTEX,1.0)).xyz;
    vec3 p = world - eye.xyz;
    p.z *= eye.w;
    float forward_m = dot(p.xy,axis.yx);
    distance_m = forward_m*axis.w - p.z*axis.z;
    float w = 1.0 + lens.z*distance_m;
    vec2 plane = vec2(dot(p.xy,vec2(axis.x,-axis.y)),forward_m*axis.z+p.z*axis.w);
    // Compatibility renderer uses reversed Z. Kotlin uses a downward screen Y axis.
    POSITION = backdrop ? vec4(VERTEX.xy,-.999,1.) :
        vec4(anchor*w+plane*lens.xy,-distance_m*lens.w,w);
    POSITION.y *= sign(PROJECTION_MATRIX[1][1]);
    grade = NORMAL;
}

float hash21(vec2 p) {
    vec3 q=fract(p.xyx*vec3(.1031,.1030,.0973));
    q+=dot(q,q.yzx+33.33);
    return fract((q.x+q.y)*q.z);
}

void fragment() {
    vec3 rgb = COLOR.rgb;
    if (backdrop) {
        float y = 1.-UV.y-horizon.x;
        float strip=floor(UV.y*540.);
        float ripple=hash21(vec2(floor(UV.x*22.+.31*strip),strip));
        float wash=exp(-max(0.,-y)*9.);
        vec3 sea=mix(vec3(.024,.57,.85),vec3(.18,.79,.94),wash);
        sea+=vec3(.38,.26,.18)*smoothstep(.945,1.,ripple)*(.28+.72*wash);
        rgb=y<0. ? sea : vec3(.65,.91,1.);
        for(int i=0;i<3;i++){
            float j=float(i);
            float x=UV.x+horizon.y+2.*j;
            float hill=(.13-.032*j)*(.53+.24*sin(x*7.)+.18*sin(x*18.)+.09*sin(x*39.));
            if(y<0. && -y<hill*.68+ripple*.012)
                rgb=mix(rgb,vec3(.22,.67,.75),.25);
            if(y>-.008*j && y<hill-.008*j)
                rgb=mix(vec3(.53,.84,.87),vec3(.12,.62,.60),j*.5);
        }
    } else {
        if(ground){
            rgb=texture(turf,UV).rgb;
            vec3 n=normalize(grade);
            float light=clamp(dot(n.xy,vec2(-1.34,.86))+(n.z-1.)*1.5,-.52,.25);
            float footprint=fwidth(world.y);
            if(rgb.b>rgb.g*.91 && rgb.b>rgb.r+.26){
                float glint=sin(world.y*2.8+sin(world.x*.83)+horizon.y)+sin(world.y*5.6-world.x*.43);
                float shine=.08+.22*pow(clamp(horizon.z,0.,1.),5.)+.32*(1.-smoothstep(.2,1.3,footprint))*smoothstep(1.4,2.,glint);
                rgb=mix(rgb,vec3(.55,.94,1.),shine);
            } else {
                float grain=(hash21(floor(world.xy*7.))-.5)*.046;
                rgb*=1.+horizon.z*(light+grain*(1.-smoothstep(.04,.3,footprint)));
                rgb.b+=max(0.,-light)*.082;
            }
        }
        float haze=horizon.z*clamp(1.-1./max(.1,1.+lens.z*distance_m),0.,.9);
        rgb=mix(rgb,vec3(.55,.89,1.),.31*haze);
    }
    ALBEDO=rgb;
}
