package com.ghostaku.pocketgolf

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import golf.Bay
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Test

class BakeTest:CanvasTest() {
    // Opt-in export for the Godot build tool. The game never writes these files.
    @Test fun exportBay() {
        val dir=File(System.getenv("GOLF_BAKE") ?: return).apply { mkdirs() }
        for((index,hole) in Bay.holes.withIndex()) {
            val d=Terrain.render(hole).uploadData()
            val image=createBitmap(d.width,d.height)
            image.setPixels(d.atlas,0,d.width,0,0,d.width,d.height)
            File(dir,"$index.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) }
            image.recycle()
            File(dir,"$index.raw").outputStream().buffered().use { out ->
                fun block(size:Int,write:(ByteBuffer)->Unit) {
                    val bytes=ByteBuffer.allocate(4+4*size).order(ByteOrder.LITTLE_ENDIAN)
                    bytes.putInt(size*4)
                    write(bytes)
                    out.write(bytes.array())
                }
                for(b in d.batches) {
                    block(b.points.size) { it.asFloatBuffer().put(b.points) }
                    for(ix in listOf(b.indices,b.far)) block(ix?.size ?: 0) { if(ix!=null) it.asIntBuffer().put(ix) }
                    val trees=b.instances
                    block(trees?.size ?: 0) { if(trees!=null) it.asFloatBuffer().put(trees) }
                }
            }
        }
    }
}
