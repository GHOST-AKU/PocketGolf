package com.ghostaku.pocketgolf

import android.graphics.Canvas
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import golf.*
import kotlinx.coroutines.delay
import kotlin.math.*

internal val Flight.ace get()=from.shots==0 && shot.inCup
internal val Flight.longPutt get()=shot.club==Club.PUTTER && shot.distance()>=5.0
internal val Flight.chipIn get()=shot.club!=Club.PUTTER

// Keep the physical ordering of samples. Spend extra frames on the approach
// and the rim, even for a long shot whose main flight was sped up.
internal suspend fun Flight.replay(a:MainActivity,t:Animatable<Float,AnimationVector1D>) {
    val n=path.lastIndex.coerceAtLeast(1)
    suspend fun advance(index:Int,millis:Int) {
        t.animateTo(index.toFloat()/n,tween(millis,easing=LinearEasing))
    }
    if(a.reduced) advance(n,85)
    else {
        delay(305)
        val normal=shot.playbackMillis
        if(feature) {
            if(approach>0) advance(approach,(normal*approach/n).coerceAtLeast(260))
            if(contact>approach) advance(contact,(normal*(contact-approach)/n).coerceIn(690,1420))
            if(shot.cupResult!=CupResult.NONE) a.cupAudio.cue(R.raw.lip,14)
            if(shot.inCup) advance(n,if(shot.cupResult==CupResult.RIM) 565 else 280)
            else if(contact<n) advance(n,(normal*(n-contact)/n).coerceAtLeast(550))
        } else advance(n,normal)
    }
    if(shot.inCup) {
        a.cupAudio.cue(R.raw.plunk,48)
        delay(if(a.reduced) 100 else 240)
        if(!a.practice) {
            val below=from.hole().par-from.shots-1
            when {
                ace || below>=2 -> a.cupAudio.cue(R.raw.ace,32)
                below==1 || longPutt || chipIn -> a.cupAudio.cue(R.raw.birdie,22)
            }
        }
    } else if(!a.reduced) delay(if (feature) 480 else 200)
}

internal fun Canvas.burst(w:Float,h:Float,progress:Float,star:Boolean) {
    val cx=w*.5f
    val cy=h*.515f
    val n=if(star) 66 else 32
    val colors=longArrayOf(WHITE,BLUE,LIME,INK)
    val p=paint(WHITE,3f)
    for(i in 0 until n) {
        val angle=2*PI*i/n
        val speed=(i*19%17)/17f
        val distance=(70+speed*175)*progress
        val size=(22+speed*34)*(1-progress)+3
        val x=cos(angle).toFloat()
        val y=sin(angle).toFloat()
        p.color=colors[i%4].toInt()
        p.alpha=(232*(1-progress)).toInt().coerceIn(0,255)
        drawLine(cx+x*distance,cy+y*distance,cx+x*(distance+size),cy+y*(distance+size),p)
    }
}

@Composable
internal fun BoxScope.WinTitle(a:MainActivity,r:Round,h:androidx.compose.ui.unit.Dp,flight:Flight?) {
    val relative=r.shots-r.hole().par
    val title=when {
        r.shots==1 -> "ACE"
        relative<=-3 -> "ALBATROSS"
        relative == -2 -> "EAGLE"
        relative == -1 -> "BIRDIE"
        relative==0 -> "PAR"
        relative==1 -> "BOGEY"
        else -> "IN THE CUP"
    }
    val highlight=when {
        flight?.shot?.cupResult==CupResult.ASSISTED -> "近洞辅助 · 收杯"
        r.shots==1 -> "一杆进洞"
        flight?.chipIn==true -> "直接切入"
        flight?.longPutt==true -> fmt("%.1f 米长推进洞",flight.shot.distance())
        flight?.shot?.cupResult==CupResult.RIM -> "绕杯入洞"
        flight?.shot?.cupResult==CupResult.DIRECT && flight.shot.club==Club.PUTTER -> "精准推入"
        relative == -1 -> "小鸟球"
        relative == -2 -> "老鹰球"
        relative==0 -> "标准杆"
        else -> "漂亮收杆"
    }
    val bounce=remember(r.id) { Animatable(if(a.reduced) 1f else .55f) }
    LaunchedEffect(r.id) {
        if(!a.reduced) bounce.animateTo(1f,spring(.54f,280f))
    }
    Column(Modifier.align(Alignment.Center).offset(y=-h*.046f),horizontalAlignment=Alignment.CenterHorizontally) {
        Label(title,if(title.length>6) 43 else 66,Primary,-2.8f,FontWeight.Black)
        Box(Modifier.graphicsLayer { scaleX=bounce.value; scaleY=bounce.value }) {
            Label(if(relative==0) "E" else fmt("%+d",relative),if(h<740.dp) 78 else 98,Primary,-5f,FontWeight.Black)
        }
        Label(highlight,18,Primary,weight=FontWeight.Bold)
    }
}
