package com.ghostaku.pocketgolf

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.withSave
import kotlin.math.*

// Discrete lenses give equally distant objects a stable on-screen size.
// The preview and selected club never participate in choosing the lens.
private val lenses=doubleArrayOf(.45,.7,1.0,1.5,2.0,3.0,4.0,5.5,7.5,10.0,15.0,20.0,30.0,40.0,55.0,75.0,100.0,140.0,180.0,240.0,300.0,360.0,420.0,480.0,560.0,660.0,800.0)
internal fun lensFor(d:Double)=lenses.firstOrNull { it>=d-.0001 } ?: d
internal fun rulerUnit(pixels:Float):Float {
    val raw=87f/pixels
    val decade=10.0.pow(floor(log10(raw.toDouble()))).toFloat()
    return decade*when {
        raw/decade<1.55f -> 1f
        raw/decade<3.6f -> 2f
        raw/decade<7.35f -> 5f
        else -> 10f
    }
}

internal fun Canvas.ruler(x:Float,y:Float,scale:Float,u:Float=1f) {
    val metres=rulerUnit(scale/u)
    val label=if (metres<.999f) "${(metres*100).roundToInt()} cm" else "${metres.roundToInt()} m"
    val width=metres*scale/u
    withSave {
        translate(x,y)
        scale(u,u)
        val ink=paint(INK).apply { textSize=11.5f; typeface=Typeface.DEFAULT_BOLD }
        val left=-width/2
        drawRoundRect(left-9,-23f,-left+9,9f,8f,8f,paint(0xeafffff9))
        drawText(label,left,-8f,ink)
        drawRect(left,0f,-left,1.4f,ink)
        for(i in 0..4) {
            val px=left+width*i/4
            drawRect(px-.65f,if(i%4==0) -4f else -2f,px+.65f,2f,ink)
        }
    }
}
