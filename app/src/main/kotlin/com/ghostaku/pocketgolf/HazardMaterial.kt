package com.ghostaku.pocketgolf

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import golf.Bank
import golf.Oval
import golf.Site
import kotlin.math.*

/**
 * Only low-frequency colour lives in this field. The vector boundary, contact
 * shadows, wavelets and rake marks are drawn at the current camera resolution.
 * Coordinates are tee-relative metres for both the plan and the GL atlas.
 */
internal object HazardMaterial {
    private data class Key(val site:Site,val o:Oval,val sand:Boolean)
    // The GL upload worker and the plan use independent Paints over immutable pixels.
    private val recent=object:LruCache<Key,Bitmap>(1024*1024) {
        override fun sizeOf(key:Key,value:Bitmap)=value.byteCount
    }

    fun paint(site:Site,o:Oval,bounds:RectF,sand:Boolean,overview:Boolean):Paint {
        val key=Key(site,o,sand)
        val image=if(overview) bake(key,bounds,true) else recent.get(key) ?:
            bake(key,bounds,false).also { recent.put(key,it) }
        val map=Matrix().apply {
            setScale(bounds.width()/image.width,bounds.height()/image.height)
            postTranslate(bounds.left,bounds.top)
        }
        return Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader=BitmapShader(image,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply { setLocalMatrix(map) }
        }
    }

    private fun tint(a:Int,b:Int,amount:Double):Int {
        val t=amount.coerceIn(0.0,1.0)
        fun lane(s:Int):Int {
            val n=(a shr s) and 255
            return (n+(((b shr s) and 255)-n)*t+.5).toInt() shl s
        }
        return (255 shl 24) or lane(16) or lane(8) or lane(0)
    }

    private fun bake(key:Key,bounds:RectF,overview:Boolean):Bitmap {
        val (site,o,sand)=key
        val side=when {
            overview -> if(sand) 20 else 48
            sand -> 72
            o.islet!=null -> 152
            else -> 120
        }
        val scale=side/max(bounds.width(),bounds.height())
        val w=max(12,(bounds.width()*scale).roundToInt())
        val h=max(12,(bounds.height()*scale).roundToInt())
        val pixels=IntArray(w*h)
        val masonry=o.style==Bank.QUAY || o.style==Bank.PAN
        val span=min(o.rx,o.ry)
        val shelf=if(masonry) min(5.0,span*.15) else min(22.0,span*.44)
        val deep=when {
            o.style==Bank.PAN -> 0x078a9f
            site==Site.MIRROR -> 0x084a72
            site==Site.CLIFF -> 0x073b8a
            site==Site.ISLE -> 0x024b92
            else -> 0x005586
        }
        // A shallow shelf reaches farther on the sheltered side. It stops at
        // the island's own bank too. Optical depth never enters ball physics.
        for(j in 0 until h) {
            val y=bounds.top+(j+.5)*bounds.height()/h
            val v=(y-o.y)/o.ry
            val bend=sin(v*4.7+o.x)*.43
            for(i in 0 until w) {
                val x=bounds.left+(i+.5)*bounds.width()/w
                val u=(x-o.x)/o.rx
                val swell=sin(u*4.3+v*2.1+bend)*.56+cos(v*8.1-u*5.3+bend)*.29+
                    sin(19*u+v*11+3*bend)*.15
                val d=-o.waterDistance(x,y)
                pixels[j*w+i]=if(sand) {
                    // The high face towards the pin is steeper. Sample the lip
                    // towards the light to separate cast shadow from sunlit sand.
                    val reach=span*(.56-.17*v)
                    val floor=(d/reach).coerceIn(0.0,1.0)
                    val shadow=(.46+o.bankDistance(x-span*.115,y+span*.16)/(.21*span)).coerceIn(0.0,1.0)
                    val base=tint(0xe9ac5b,0xffedbd,.38+.6*floor+.13*swell)
                    val warm=tint(base,0xfff6d5,(u-v)*.25+.08*swell)
                    tint(warm,0x8b4c2e,.78*shadow+.27*(1-d/(.12*span)).coerceIn(0.0,1.0))
                } else {
                    val depth=max(0.0,d/shelf)*(if(masonry) 1.0 else 1.04+.36*swell+.22*u)
                    val shallows=tint(0xb4f4ce,0x10cfc3,depth*4.2)
                    val channel=tint(shallows,0x008faf,(depth-.23)*2.0)
                    val pool=tint(channel,deep,(depth-.66)*1.1)
                    val shade=tint(pool,0x032e68,min(.32,(depth-1.6)*.13)+.12*swell)
                    tint(shade,0x52f5de,(.14-.055*depth)*(.5-.5*swell))
                }
            }
        }
        return Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888)
    }
}
