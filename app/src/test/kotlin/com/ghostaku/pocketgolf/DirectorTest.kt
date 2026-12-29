package com.ghostaku.pocketgolf

import golf.*
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import kotlin.math.*

private fun plan(h:Hole)=MapCamera(h.world(V()),195f,622.872f,349.416f/lensFor(h.length).toFloat(),0.0,0.0)
private fun replay(i:Int):Flight {
    val r=Round(1,holeIndex=i)
    return Flight(r,SimulationCore.shoot(r,SwingResult(true,power=1.0),0.0,true,r.defaultClub()))
}

class DirectorTest {
    @Test fun selectableCamerasShareTheReplayAndReturnToTheSamePlan() {
        for((i,h) in Bay.holes.withIndex()) {
            val start=plan(h)
            val f=replay(i)
            for(mode in CameraMode.entries) {
                for(j in f.path.indices) {
                    val bank=f.bank(j.toFloat())
                    val cam=mode.view(start,h,Orbit(),0f,f,j.toFloat(),f.path[j],bank,390f,844f)
                    if(bank==0f || mode==CameraMode.TOP) {
                        assertEquals(start,cam)
                        continue
                    }
                    val p=f.world[j]
                    assertTrue("$mode $i $j",cam.x(p) in 49f..341f && cam.y(p) in 260f..615f)
                    assertTrue(cam.depth(p)*cam.convergence>-.9)
                }
            }
            val apex=f.path.indices.maxBy { f.path[it].z }
            if(f.bank(apex.toFloat())>.5f) {
                assertEquals(6,CameraMode.entries.map {
                    it.view(start,h,Orbit(),0f,f,apex.toFloat(),f.path[apex],f.bank(apex.toFloat()),390f,844f)
                }.distinct().size)
            }
        }
    }

    @Test fun orbitAndFlightKeepThePlayingLineInFrame() {
        val types=mutableSetOf<SequenceType>()
        for((i,h) in Bay.holes.withIndex()) {
            val view=plan(h)
            val model=view.table(h,1f,390f,844f,Orbit())
            assertTrue(model.x(h.world(h.cup))<175)
            assertTrue(model.x(view.eye)>215)
            assertTrue(model.y(h.world(h.cup)) in 236f..525f)
            val f=replay(i)
            types+=f.direction.type
            for(j in f.path.indices) {
                val bank=f.bank(j.toFloat())
                if(bank==0f) continue
                val cam=f.direction.film(f,view,j.toFloat(),f.path[j],bank,390f,844f)
                assertTrue(cam.x(f.world[j]) in 60f..330f)
                assertTrue(cam.y(f.world[j]) in 270f..600f)
                assertTrue(cam.depth(f.world[j])*cam.convergence>-.90)
            }
        }
        assertTrue(SequenceType.LANDMARK in types)
        assertTrue(SequenceType.CROSSING in types)
        assertTrue(SequenceType.DRIVE in types)
        assertTrue(SequenceType.APPROACH in types)
    }
}

class UploadTest:CanvasTest() {
    @Test fun packedMeshAndInstancesMatchThePlayingModel() {
        val out=System.getenv("GOLF_GL_DUMP")?.let { File(it).apply { mkdirs() } }
        for(i in listOf(0,5,7,13,16)) {
            val h=Bay.holes[i]
            val d=Terrain.render(h).uploadData()
            assertTrue(d.atlas.width>0 && d.atlas.height>0)
            val ground=d.batches.first()
            val points=ground.points
            val indices=ground.indices!!
            // Shoreline and section edges deliberately stay detailed at both LODs.
            assertTrue(ground.far!!.size in 3 until indices.size)
            for(level in listOf(indices,requireNotNull(ground.far))) {
                for(k in level.indices step 3) {
                    val a=level[k]*11
                    val b=level[k+1]*11
                    val c=level[k+2]*11
                    assertEquals(points[a+6],points[b+6],0f)
                    assertEquals(points[a+6],points[c+6],0f)
                    if(points[a+6]>0f) {
                        assertEquals(points[a+2],points[b+2],0f)
                        assertEquals(points[a+2],points[c+2],0f)
                    }
                }
            }
            assertTrue(indices.all { it in 0 until points.size/11 })
            assertTrue(requireNotNull(ground.far).all { it in 0 until points.size/11 })
            for(j in points.indices step 11) {
                assertTrue(points[j+5]>0f)
                assertEquals(1f,points[j+3].pow(2)+points[j+4].pow(2)+points[j+5].pow(2),.001f)
            }
            assertEquals(h.scenery.objects.count { it is Tree },d.batches.sumOf { (it.instances?.size ?: 0)/5 })
            if(out!=null) dump(out,i,d)
            d.atlas.recycle()
        }
    }

    private fun dump(out:File,i:Int,d:GolfData) {
        DataOutputStream(File(out,"$i.bin").outputStream().buffered()).use { stream ->
            with(stream) {
                val w=d.atlas.width
                val height=d.atlas.height
                writeInt(w); writeInt(height)
                val pixels=IntArray(w*height)
                d.atlas.getPixels(pixels,0,w,0,0,w,height)
                pixels.forEach(::writeInt)
                writeInt(d.batches.size)
                for(b in d.batches) {
                    writeInt(b.points.size)
                    b.points.forEach(::writeFloat)
                    for(x in listOf(b.indices,b.far)) {
                        writeInt(x?.size ?: 0)
                        x?.forEach(::writeInt)
                    }
                    writeInt(b.instances?.size ?: 0)
                    b.instances?.forEach(::writeFloat)
                }
            }
        }
        val h=Bay.holes[i]
        val f=replay(i)
        val view=plan(h)
        val cameras=listOf(view.table(h,1f,390f,844f,Orbit()))+
            listOf(.29,.54,.89).map {
                val frame=(it*f.touchdown).toInt()
                f.direction.film(f,view,frame.toFloat(),f.path[frame],f.bank(frame.toFloat()),390f,844f)
            }
        File(out,"$i.txt").printWriter().use { p ->
            for(c in cameras) with(c) {
                p.println(listOf(ca,sa,cosPitch,sinPitch,eye.x,eye.y,eye.z,relief,
                    2*anchorX/390-1,1-2*anchorY/844,2*scale/390,2*scale/844,convergence,
                    1/1800f,1-horizon/844,heading,sinPitch,0,scale).joinToString(" "))
            }
        }
    }
}
