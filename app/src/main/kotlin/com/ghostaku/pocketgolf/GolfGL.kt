package com.ghostaku.pocketgolf

import android.graphics.Bitmap
import android.opengl.GLES30.*
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

internal data class GolfBatch(val points:FloatArray,val indices:IntArray?=null,
    val far:IntArray?=null,val instances:FloatArray?=null)
internal data class GolfData(val atlas:Bitmap,val batches:List<GolfBatch>)
internal data class ViewFrame(val cam:MapCamera,val width:Float,val height:Float)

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
            // Wet vertices have independent normals. A single reflection
            // direction follows the camera, with no coloured rings at the coast.
            float clear=1.-smoothstep(.09,1.15,footprint);
            float wave=sin(dot(world.xy,vec2(.31,2.7))+sin(world.x*.67)+sky.y);
            float streak=wave+sin(dot(world.xy,vec2(-.37,4.8))+.6*wave);
            float glint=smoothstep(1.44,1.97,streak)*clear;
            float grazing=pow(clamp(sky.z,0.,1.),5.);
            float coast=1.-smoothstep(.0,.45,rgb.g);
            color=mix(color,vec3(.09,.85,.86),.21*coast);
            color=mix(color,vec3(.72,.97,1.),.23*grazing+.34*glint);
        }else{
            vec3 N=normalize(n);
            float grade=clamp(dot(N.xy,vec2(-1.26,.84))+(N.z-1.)*1.34,-.46,.23);
            float fine=1.-smoothstep(.06,.33,footprint);
            float grain=(noiseAt(floor(world.xy*6.))-.5)*fine;
            float sand=smoothstep(.16,.87,rgb.b);
            float nap=sin(dot(world.xy,vec2(.86,.52)))*.012;
            float flecks=mix(.052,.112,sand)*grain;
            color*=1.+sky.z*(grade+flecks+nap*(1.-sand));
            color.b+=max(0.,-grade)*.086;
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
        fun draw(mode:Int,wide:Boolean) {
            glBindVertexArray(vao[0])
            when {
                far>0 -> {
                    glUniform1i(mode,1)
                    glDrawElements(GL_TRIANGLES,if(wide) far else near,indexType,if(wide) near*elementBytes else 0)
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
            glScissor(0,height/8,width,3*height/4+1)
        }
        glUniform4f(axis,cam.ca.toFloat(),cam.sa.toFloat(),cam.cosPitch.toFloat(),cam.sinPitch.toFloat())
        glUniform4f(eye,cam.eye.x.toFloat(),cam.eye.y.toFloat(),cam.eye.z.toFloat(),cam.relief.toFloat())
        glUniform2f(anchor,2*cam.anchorX/w-1,1-2*cam.anchorY/h)
        glUniform4f(lens,2*cam.scale/w,2*cam.scale/h,cam.convergence.toFloat(),1/1800f)
        glUniform4f(sky,1-cam.horizon/h,cam.heading.toFloat(),cam.sinPitch.toFloat(),0f)
        for(batch in batches) batch.draw(mode,cam.scale<1.12f)
        // Draw the procedural sea and sky last so depth rejects covered fragments.
        glBindVertexArray(0)
        glUniform1i(mode,0)
        glDrawArrays(GL_TRIANGLES,0,3)
        if(playfield) glDisable(GL_SCISSOR_TEST)
        glInvalidateFramebuffer(GL_FRAMEBUFFER,1,transientBuffers,0)
    }
}
