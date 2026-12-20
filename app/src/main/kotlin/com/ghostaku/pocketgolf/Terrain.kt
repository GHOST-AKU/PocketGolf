package com.ghostaku.pocketgolf

import android.graphics.*
import androidx.core.graphics.PathParser
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import kotlin.math.*

internal fun path(d: String): Path = PathParser.createPathFromPathData(d)
internal fun paint(c: Long, stroke: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = c.toInt()
    if (stroke > 0) { style = Paint.Style.STROKE; strokeWidth = stroke }
}

internal const val INK = 0xff101410
internal const val PAPER = 0xfff7f8f2
internal const val WHITE = 0xffffffff
internal const val BLUE = 0xff154dff
internal const val RED = 0xffff3c14
internal const val LOCK = 0xff3af67a
internal const val LIME = 0xffd6ff49

// A map printed in flat colours. The tee is (195,622), the pin (195,262), 12 units/m.
object Terrain {
    private const val ROUGH = 0xff17cf72
    private const val EDGE = 0xff7bee38
    private const val FAIRWAY = 0xffa6f73b
    private const val FOREST = 0xff008956
    private const val PINE = 0xff005639

    private val fairway = """M197 151 C273 144 333 213 318 285
        C307 338 248 349 247 415 C246 462 281 495 318 535
        C369 591 359 684 344 722 L16 765 C28 652 85 602 95 522
        C104 457 61 446 74 366 C85 304 108 324 99 259
        C91 202 134 157 197 151Z"""
    private val green = """M218 168 C268 168 312 215 296 268
        C281 317 223 343 181 334 C126 322 109 285 119 243
        C129 193 165 168 218 168Z"""
    private val lake = """M650 184 C520 232 462 304 376 332
        C308 354 273 389 299 445 C325 500 410 475 435 542
        Q509 740 655 672Z"""

    fun render(): Bitmap {
        val bitmap = androidx.core.graphics.createBitmap(1440,1944)
        val c = Canvas(bitmap)
        c.scale(2f,2f)
        c.translate(165f,64f)
        c.drawColor(ROUGH.toInt())
        c.drawPath(path("M-180 94 Q124 154 5 357 T31 591 Q66 638 -122 856Z"),paint(FOREST))
        c.drawPath(path("M250 63 Q490 195 340 304 T530 657 L620 83Z"),paint(0xff06b762))
        val turf = path(fairway)
        c.drawPath(turf,paint(EDGE,40f))
        c.drawPath(turf,paint(FAIRWAY))
        c.withClip(turf) {
            rotate(-26f,195f,420f)
            val stripe = paint(0xffb4fb43)
            for (i in -3..14) drawRect(-140f,i*54f,550f,i*54f+27,stripe)
        }
        val putting = path(green)
        c.drawPath(putting,paint(0xff90e736,13f))
        c.drawPath(putting,paint(LIME))
        val water = path(lake)
        c.drawPath(water,paint(0xff008f67,9f))
        c.drawPath(water,paint(0xff118dff))
        c.withClip(water) {
            translate(24f,11f)
            drawPath(water,paint(0xff1365ff))
            val ripple = paint(0x85c5fbff,1.5f).apply { strokeCap = Paint.Cap.ROUND }
            for (i in 0..13) {
                val x = 281f + (i * 37)%118
                val y = 332f + i*12
                drawLine(x,y,x+12+i%3*5,y,ripple)
            }
        }
        for (curve in listOf(
            "M65 260 C85 252 97 289 79 316 Q48 360 32 342 C16 322 49 311 51 288 Q53 265 65 260Z",
            "M267 339 C296 332 317 285 339 296 C356 306 328 329 319 330 C290 336 275 370 261 362 Q245 350 267 339Z",
            "M56 476 C76 464 94 518 65 550 C36 579 18 552 42 527 C57 509 37 483 56 476Z"
        )) {
            val bunker = path(curve)
            c.drawPath(bunker,paint(0xff079853,8f))
            c.drawPath(bunker,paint(0xffffbe40))
            c.withClip(bunker) {
                translate(2f,5f)
                drawPath(bunker,paint(0xffffed98))
            }
        }

        // Each crown has a cut-paper shadow pointing in the same direction as the flag.
        fun tree(x: Int,y: Int,r: Int) = c.withTranslation(x.toFloat(),y.toFloat()) {
            val radius = r.toFloat()
            val shadow = paint(0x3e004335,2*radius).apply { strokeCap = Paint.Cap.ROUND }
            drawLine(0f,0f,radius*0.8f,radius*1.35f,shadow)
            drawCircle(0f,0f,radius,paint(PINE))
            drawArc(-radius,-radius,radius,radius,150f,180f,true,paint(FOREST))
        }
        tree(-12,245,23); tree(20,265,11); tree(8,288,14)
        tree(322,242,11); tree(351,238,16); tree(359,268,9); tree(383,260,12)
        tree(23,376,17); tree(3,403,21); tree(45,412,12); tree(27,445,9)
        tree(303,504,10); tree(332,519,15); tree(366,503,11)
        tree(364,567,23); tree(399,556,14); tree(339,603,12)
        tree(3,579,18); tree(39,594,12); tree(18,616,21); tree(52,627,8)
        return bitmap
    }
}
