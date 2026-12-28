package com.ghostaku.pocketgolf

import android.graphics.Bitmap
import android.opengl.GLES30.*
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder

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
        pixel=vec4(color,1.);
        return;
    }
    vec3 color=rgb;
    if(mode==1){
        color=texture(turf,st).rgb;
        vec3 N=normalize(n);
        vec2 edge=min(st,1.-st);
        float border=min(edge.x,edge.y);
        color*=.87+.13*smoothstep(.002,.026,border);
        float grade=clamp(dot(N.xy,vec2(-1.34,.86))+(N.z-1.)*1.5,-.52,.25);
        if(color.b>color.g*.91 && color.b>color.r+.26){
            float glint=sin(world.y*2.8+sin(world.x*.83)+sky.y)+sin(world.y*5.6-world.x*.43);
            float visible=1.-smoothstep(.2,1.3,fwidth(world.y));
            float grazing=pow(clamp(sky.z,0.,1.),5.);
            float reflection=clamp(.08+.22*grazing+.32*visible*smoothstep(1.4,2.,glint),0.,.68);
            color=mix(color,vec3(.55,.94,1.),reflection);
        }else{
            float grain=(noiseAt(floor(world.xy*7.))-.5)*.046;
            color*=1.+sky.z*(grade+grain*(1.-smoothstep(.04,.3,fwidth(world.y))));
            color.b+=max(0.,-grade)*.082;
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
        private val copies=(batch.instances?.size ?: 0)/5

        private fun buffer(target:Int,count:Int)=ByteBuffer.allocateDirect(4*count)
            .order(ByteOrder.nativeOrder()).also {
                val id=IntArray(1)
                glGenBuffers(1,id,0)
                glBindBuffer(target,id[0])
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
            attributes(batch.points,0,11,3,3,3,2)
            batch.indices?.let {
                val bytes=buffer(GL_ELEMENT_ARRAY_BUFFER,near+far)
                bytes.asIntBuffer().put(it).put(requireNotNull(batch.far))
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
                    glDrawElements(GL_TRIANGLES,if(wide) far else near,GL_UNSIGNED_INT,if(wide) near*4 else 0)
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
    }
}
