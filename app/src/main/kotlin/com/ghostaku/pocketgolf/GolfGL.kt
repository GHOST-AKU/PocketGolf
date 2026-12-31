package com.ghostaku.pocketgolf

import android.graphics.Bitmap
import android.opengl.GLES30.*
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlin.math.abs

internal data class GolfBatch(val points:FloatArray,val indices:IntArray?=null,
    val far:IntArray?=null,val instances:FloatArray?=null,
    val tiles:Array<MeshPart>?=null,val spacing:Double=0.0)
internal data class GolfData(val atlas:Bitmap,val batches:List<GolfBatch>)
internal data class ViewFrame(val cam:MapCamera,val width:Float,val height:Float)

/** Conservative box projection in homogeneous coordinates. No divide at the
 * near plane, and no false rejection of a tile that spans the camera. */
internal class MeshPart(
    private val x:Double,private val y:Double,private val z:Double,
    private val dx:Double,private val dy:Double,private val dz:Double,
    val first:Int,val end:Int,val coarse:Int,val coarseEnd:Int
) {
    fun visible(c:MapCamera,ax:Float,ay:Float,sx:Float,sy:Float):Boolean {
        val px=x-c.eye.x
        val py=y-c.eye.y
        val pz=(z-c.eye.z)*c.relief
        val f=px*c.sa+py*c.ca
        val rf=abs(c.sa)*dx+abs(c.ca)*dy
        val rz=dz*c.relief
        val w=1.0+c.convergence*(f*c.sinPitch-pz*c.cosPitch)
        val rw=abs(c.convergence)*(rf*abs(c.sinPitch)+rz*abs(c.cosPitch))+.0001
        if(w+rw<=0) return false
        val ex=sx*(abs(c.ca)*dx+abs(c.sa)*dy)
        if(abs(ax*w+sx*(px*c.ca-py*c.sa))>w+ex+(1+abs(ax))*rw) return false
        val ey=sy*(rf*abs(c.cosPitch)+rz*abs(c.sinPitch))
        return abs(ay*w+sy*(f*c.cosPitch+pz*c.sinPitch))<=w+ey+(1+abs(ay))*rw
    }
}

// Clip coordinates are the homogeneous form of MapCamera. The same divide
// locates screen annotations, so perspective never changes shot coordinates.
internal const val COURSE_VERT="""#version 300 es
precision highp float;
layout(location=0) in vec3 pos;
layout(location=1) in vec3 normal;
layout(location=2) in vec3 tint;
layout(location=3) in vec2 uv;
layout(location=4) in vec3 offset;
layout(location=5) in vec2 sizeXY;
uniform vec4 axis;
uniform vec4 eye;
uniform vec4 lens;
uniform vec2 anchor;
uniform highp int mode;
out vec3 rgb;
out vec2 st;
out vec3 n;
out vec3 world;
out float depth;
void main(){
    if(mode==0){
        vec2 v=vec2(float((gl_VertexID<<1)&2),float(gl_VertexID&2));
        gl_Position=vec4(2.0*v-1.0,0.99,1.0);
        st=v; world=vec3(0.0); n=vec3(0.0); rgb=vec3(0.0); depth=0.0;
        return;
    }
    world=mode==3 ? offset+pos*sizeXY.xxy : pos;
    vec3 p=world-eye.xyz;
    p.z*=eye.w;
    float fwd=dot(p.xy,axis.yx);
    vec2 plane=vec2(dot(p.xy,vec2(axis.x,-axis.y)),fwd*axis.z+p.z*axis.w);
    depth=fwd*axis.w-p.z*axis.z;
    float w=1.0+lens.z*depth;
    gl_Position=vec4(anchor*w+plane*lens.xy,depth*lens.w,w);
    st=uv; rgb=tint; n=normal;
}
"""

internal const val COURSE_FRAG="""#version 300 es
precision highp float;
in vec3 rgb;
in vec2 st;
in vec3 n;
in vec3 world;
in float depth;
uniform highp int mode;
uniform sampler2D turf;
uniform vec4 sky;
uniform vec4 axis;
uniform vec4 eye;
uniform float waveTime;
uniform vec4 lens;
out vec4 pixel;
float noiseAt(vec2 p){
    vec3 q=fract(p.xyx*vec3(.1031,.1030,.0973));
    q+=dot(q,q.yzx+33.33);
    return fract((q.x+q.y)*q.z);
}
void main(){
    if(mode==0){
        float y=st.y-sky.x;
        // The diorama is on a matte support. Fade to the horizon only
        // when the shot camera is low enough to see the sea beyond it.
        vec3 paper=vec3(.851,.949,.949);
        float landscape=1.-smoothstep(1.02,1.48,sky.x);
        if(landscape<=0.) { pixel=vec4(paper,1.); return; }
        // Broken reflections below the skyline. Quantise the short wave
        // trains along y, keeping the sea calm as the camera moves.
        float strip=floor(st.y*590.);
        float ripple=noiseAt(vec2(floor(st.x*22.+.31*strip),strip));
        float wash=exp(-max(0.,-y)*9.);
        vec3 sea=mix(vec3(.024,.57,.85),vec3(.18,.79,.94),wash);
        sea+=vec3(.38,.26,.18)*smoothstep(.945,1.,ripple)*(.28+.72*wash);
        vec3 color=y<0.0 ? sea : vec3(.65,.91,1.);
        for(int i=0;i<3;i++){
            float j=float(i);
            float x=st.x+sky.y+2.*j;
            float hill=(.13-.032*j)*(.53+.24*sin(x*7.)+.18*sin(x*18.)+.09*sin(x*39.));
            if(y<0. && -y<hill*.68+ripple*.012)
                color=mix(color,vec3(.22,.67,.75),.25);
            if(y>-.008*j && y<hill-.008*j)
                color=mix(vec3(.53,.84,.87),vec3(.12,.62,.60),j*.5);
        }
        pixel=vec4(mix(paper,color,landscape),1.);
        return;
    }
    vec3 color=rgb;
    if(mode==1){
        color=texture(turf,st).rgb;
        float footprint=max(length(dFdx(world.xy)),length(dFdy(world.xy)));
        if(rgb.r>.5){
            // Recover the ray for both perspective and orthographic cameras.
            // Slopes disturb the reflection, never the level water mesh.
            vec3 delta=world-eye.xyz;
            delta.z*=eye.w;
            vec3 V=normalize(vec3(-axis.yx*axis.w,axis.z)-lens.z*delta);
            float fine=1.-smoothstep(.055,.52,footprint);
            float swell=1.-smoothstep(.35,2.2,footprint);
            vec2 p=world.xy;
            float a=sin(dot(p,vec2(.29,1.43))+.86*waveTime);
            float b=sin(dot(p,vec2(-.77,.61))-.63*waveTime+.52*a);
            float c=sin(dot(p,vec2(.7,5.6))+1.72*waveTime+a+1.7*b);
            float d=sin(dot(p,vec2(-2.1,8.3))-1.3*waveTime+1.6*b+.8*c);
            vec2 slope=vec2(.035*a-.06*b,.09*a+.046*b)*swell+
                       vec2(.021*c-.027*d,.063*c+.044*d)*fine;
            vec3 N=normalize(vec3(slope,1.));
            vec3 R=reflect(-V,N);
            float g=1.-clamp(dot(V,N),0.,1.);
            float fresnel=.035+.73*g*g*g;
            vec3 skyTint=mix(vec3(.84,.98,1.),vec3(.18,.65,.94),smoothstep(.0,.78,R.z));
            float sun=max(dot(R,vec3(-.450,.710,.541)),0.);
            float spark=smoothstep(.982,.9997,sun);
            float flash=smoothstep(.138,.179,slope.y-.45*slope.x);
            // Retain the baked bed, bridge shadow and salt dividers. Mips can
            // straddle dry grass at the waterline, so suppress only green spill.
            float shore=1.-smoothstep(.0,.22,rgb.g);
            float spill=smoothstep(.04,.32,color.g-color.b);
            color=mix(color,vec3(.18,.79,.68),shore*spill);
            color*=1.+.42*slope.y-.22*slope.x;
            color=mix(color,skyTint,fresnel);
            color+=vec3(1.,.98,.82)*(.78*spark*swell+.37*flash)*(.5+.5*sky.z);
            color*=1.-.29*(1.-smoothstep(0.,.065,rgb.g));
        }else{
            vec3 N=normalize(n);
            float grade=clamp(dot(N.xy,vec2(-1.26,.84))+(N.z-1.)*1.34,-.46,.23);
            float fine=1.-smoothstep(.06,.33,footprint);
            float grain=(noiseAt(floor(world.xy*6.))-.5)*fine;
            float sand=smoothstep(.16,.87,rgb.b);
            float nap=sin(dot(world.xy,vec2(.86,.52)))*.012;
            // Keep the grass nap off the sand. Break up the bunker face at
            // close range and fade grains before they alias on a long shot.
            float flecks=.052*grain;
            if(sand>.01){
                float micro=1.-smoothstep(.012,.085,footprint);
                float grit=noiseAt(floor(world.xy*24.))-.5;
                flecks+=sand*(.088*grain+.24*grit*micro);
                float face=clamp(length(N.xy)*1.8,0.,1.);
                color*=1.-sky.z*sand*face*vec3(.025,.088,.17);
            }
            color*=1.+sky.z*(grade*(1.-.32*sand)+flecks+nap*(1.-sand));
            color.b+=max(0.,-grade)*.086*(1.-sand);
        }
    }
    float haze=sky.z*clamp(1.-1./max(.1,1.+lens.z*depth),0.,.9);
    pixel=vec4(mix(color,vec3(.55,.89,1.),.31*haze),1.);
}
"""

// One EGL context owns one hole. Only uniforms and draw calls change during play.
internal class GolfGL(data:GolfData) {
    private fun shader(kind:Int,source:String):Int {
        val id=glCreateShader(kind)
        glShaderSource(id,source)
        glCompileShader(id)
        val ok=IntArray(1)
        glGetShaderiv(id,GL_COMPILE_STATUS,ok,0)
        check(ok[0]!=0) { glGetShaderInfoLog(id) }
        return id
    }

    private val program=glCreateProgram().also {
        glAttachShader(it,shader(GL_VERTEX_SHADER,COURSE_VERT))
        glAttachShader(it,shader(GL_FRAGMENT_SHADER,COURSE_FRAG))
        glLinkProgram(it)
        val ok=IntArray(1)
        glGetProgramiv(it,GL_LINK_STATUS,ok,0)
        check(ok[0]!=0) { glGetProgramInfoLog(it) }
        glUseProgram(it)
    }
    private fun uniform(name:String)=glGetUniformLocation(program,name)
    private val axis=uniform("axis")
    private val lens=uniform("lens")
    private val eye=uniform("eye")
    private val anchor=uniform("anchor")
    private val sky=uniform("sky")
    private val waveTime=uniform("waveTime")
    private var phase=0.0
    private var lastFrame=0L
    private val mode=uniform("mode")
    private val batches=data.batches.map(::Draw)
    private val transientBuffers=intArrayOf(GL_DEPTH)

    init {
        val tex=IntArray(1)
        glGenTextures(1,tex,0)
        glBindTexture(GL_TEXTURE_2D,tex[0])
        GLUtils.texImage2D(GL_TEXTURE_2D,0,data.atlas,0)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE)
        glGenerateMipmap(GL_TEXTURE_2D)
        glClearColor(.851f,.949f,.949f,1f)
        glEnable(GL_DEPTH_TEST)
        check(glGetError()==GL_NO_ERROR) { "Course upload failed" }
    }

    private class Draw(batch:GolfBatch) {
        private val vao=IntArray(1)
        private val near=batch.indices?.size ?: (batch.points.size/11)
        private val far=batch.far?.size ?: 0
        private val narrow=batch.points.size/11<=65535
        private val indexType=if(narrow) GL_UNSIGNED_SHORT else GL_UNSIGNED_INT
        private val elementBytes=if(narrow) 2 else 4
        private val copies=(batch.instances?.size ?: 0)/5
        private val tiles=batch.tiles
        private val spacing=batch.spacing
        private var wide=false

        private fun buffer(target:Int,count:Int)=ByteBuffer.allocateDirect(4*count)
            .order(ByteOrder.nativeOrder()).also {
                val id=IntArray(1)
                glGenBuffers(1,id,0)
                glBindBuffer(target,id[0])
            }
        // Keep world positions in metres. Normals and colour are normalized
        // bytes, texture coordinates are unsigned normalized shorts. This
        // cuts vertex fetch from 44 to 24 bytes without quantizing the terrain.
        private fun geometry(values:FloatArray) {
            val bytes=buffer(GL_ARRAY_BUFFER,values.size/11*6)
            for(k in values.indices step 11) {
                bytes.putFloat(values[k]).putFloat(values[k+1]).putFloat(values[k+2])
                for(j in 3..5) bytes.put((values[k+j]*127).roundToInt().coerceIn(-127,127).toByte())
                bytes.put(0)
                for(j in 6..8) bytes.put((values[k+j]*255).roundToInt().coerceIn(0,255).toByte())
                bytes.put(0)
                for(j in 9..10) bytes.putShort((values[k+j]*65535).roundToInt().coerceIn(0,65535).toShort())
            }
            bytes.rewind()
            glBufferData(GL_ARRAY_BUFFER,bytes.capacity(),bytes,GL_STATIC_DRAW)
            for(j in 0..3) glEnableVertexAttribArray(j)
            glVertexAttribPointer(0,3,GL_FLOAT,false,24,0)
            glVertexAttribPointer(1,3,GL_BYTE,true,24,12)
            glVertexAttribPointer(2,3,GL_UNSIGNED_BYTE,true,24,16)
            glVertexAttribPointer(3,2,GL_UNSIGNED_SHORT,true,24,20)
        }
        private fun attributes(values:FloatArray,start:Int,stride:Int,vararg sizes:Int) {
            val bytes=buffer(GL_ARRAY_BUFFER,values.size)
            bytes.asFloatBuffer().put(values)
            glBufferData(GL_ARRAY_BUFFER,bytes.capacity(),bytes,GL_STATIC_DRAW)
            var offset=0
            for((i,size) in sizes.withIndex()) {
                glEnableVertexAttribArray(start+i)
                glVertexAttribPointer(start+i,size,GL_FLOAT,false,stride*4,offset)
                if(start!=0) glVertexAttribDivisor(start+i,1)
                offset+=size*4
            }
        }
        init {
            glGenVertexArrays(1,vao,0)
            glBindVertexArray(vao[0])
            geometry(batch.points)
            batch.indices?.let {
                val bytes=buffer(GL_ELEMENT_ARRAY_BUFFER,((near+far)*elementBytes+3)/4)
                val overview=requireNotNull(batch.far)
                if(narrow) {
                    val shorts=bytes.asShortBuffer()
                    for(index in it) shorts.put(index.toShort())
                    for(index in overview) shorts.put(index.toShort())
                } else bytes.asIntBuffer().put(it).put(overview)
                glBufferData(GL_ELEMENT_ARRAY_BUFFER,bytes.capacity(),bytes,GL_STATIC_DRAW)
            }
            batch.instances?.let { attributes(it,4,5,3,2) }
            glBindVertexArray(0)
        }
        private fun range(first:Int,end:Int) {
            glDrawElements(GL_TRIANGLES,end-first,indexType,first*elementBytes)
        }
        private fun ground(frame:ViewFrame,pixelWidth:Int,playfield:Boolean) {
            val (c,w,h)=frame
            // LOD is relative to physical texels in the GL buffer, regardless
            // of the phone's UI density. Hysteresis avoids oscillation on zoom.
            val span=spacing*c.scale*pixelWidth/w
            wide=span<(if(wide) 7.5 else 6.0)
            val parts=tiles ?: return range(if(wide) near else 0,if(wide) near+far else near)
            val ax=2*c.anchorX/w-1
            // Expand the projected Y axis so that tile visibility uses
            // just the portion exposed by the paper mask, with a guard band.
            val window=if(playfield) .66f else 1f
            val ay=(1-2*c.anchorY/h)/window
            val sx=2*c.scale/w
            val sy=2*c.scale/h/window
            var first=-1
            var end=0
            for(tile in parts) {
                if(tile.visible(c,ax,ay,sx,sy)) {
                    if(first<0) first=if(wide) near+tile.coarse else tile.first
                    end=if(wide) near+tile.coarseEnd else tile.end
                } else if(first>=0) {
                    range(first,end)
                    first=-1
                }
            }
            if(first>=0) range(first,end)
        }
        fun draw(mode:Int,frame:ViewFrame,pixelWidth:Int,playfield:Boolean) {
            glBindVertexArray(vao[0])
            when {
                far>0 -> {
                    glUniform1i(mode,1)
                    glEnable(GL_CULL_FACE)
                    ground(frame,pixelWidth,playfield)
                    glDisable(GL_CULL_FACE)
                }
                copies>0 -> {
                    glUniform1i(mode,3)
                    glDrawArraysInstanced(GL_TRIANGLES,0,near,copies)
                }
                else -> {
                    glUniform1i(mode,2)
                    glDrawArrays(GL_TRIANGLES,0,near)
                }
            }
        }
    }

    fun render(frame:ViewFrame,width:Int,height:Int,playfield:Boolean) {
        val (cam,w,h)=frame
        glViewport(0,0,width,height)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        // The main map is masked by the paper above and below the curved cut.
        // The smaller course guide uses the entire texture.
        if(playfield) {
            glEnable(GL_SCISSOR_TEST)
            glScissor(0,height*16/100,width,height*64/100+2)
        }
        glUniform4f(axis,cam.ca.toFloat(),cam.sa.toFloat(),cam.cosPitch.toFloat(),cam.sinPitch.toFloat())
        glUniform4f(eye,cam.eye.x.toFloat(),cam.eye.y.toFloat(),cam.eye.z.toFloat(),cam.relief.toFloat())
        glUniform2f(anchor,2*cam.anchorX/w-1,1-2*cam.anchorY/h)
        glUniform4f(lens,2*cam.scale/w,2*cam.scale/h,cam.convergence.toFloat(),1/1800f)
        // Never request a frame for water. Pause across idle gaps and keep
        // the phase continuous while flying or dragging the camera.
        val now=android.os.SystemClock.uptimeMillis()
        val elapsed=now-lastFrame
        if(elapsed in 1L..120L) phase+=elapsed*.001
        lastFrame=now
        glUniform1f(waveTime,phase.toFloat())
        val pitch=cam.sinPitch.toFloat()
        val squared=pitch*pitch
        val horizon=1-cam.horizon/h
        glUniform4f(sky,horizon,cam.heading.toFloat(),pitch,squared*squared*pitch)
        for(batch in batches) batch.draw(mode,frame,width,playfield)
        // Draw the procedural sea and sky last so depth rejects covered fragments.
        glBindVertexArray(0)
        // Above this threshold the backdrop shader emits only the clear colour.
        if(horizon<1.48f) {
            glUniform1i(mode,0)
            glDrawArrays(GL_TRIANGLES,0,3)
        }
        if(playfield) glDisable(GL_SCISSOR_TEST)
        glInvalidateFramebuffer(GL_FRAMEBUFFER,1,transientBuffers,0)
    }
}
