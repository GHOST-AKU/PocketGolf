package com.ghostaku.pocketgolf

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import golf.*
import kotlin.math.abs

internal fun elevationLabel(h:Hole,p:V=V()):String {
    val delta=h.height(h.cup)-h.height(p)
    return when {
        abs(delta)<.25 -> "旗位近乎等高"
        delta>0 -> fmt("旗位 ↑ %.1f m",delta)
        else -> fmt("旗位 ↓ %.1f m",-delta)
    }
}

internal fun Impact.message()=when(kind) {
    ImpactKind.LEAVES -> "穿过树冠 · 减速"
    ImpactKind.TRUNK -> "树干反弹"
    ImpactKind.SAIL,ImpactKind.ROCK,ImpactKind.CANVAS -> kind.label
    else -> name+" · "+kind.label
}
internal fun Impact.warning()=when(kind) {
    ImpactKind.LEAVES -> "将穿过树冠 · 滑动避开"
    ImpactKind.TRUNK -> "前方有树干 · 滑动避开"
    ImpactKind.SAIL -> "前方有风车叶片"
    else -> "预计撞到"+name+" · 滑动避开"
}

@Composable
internal fun ViewSwitch(angled:Boolean,modifier:Modifier,toggle:()->Unit) {
    val tint=if(angled) Color.White else Primary
    Box(modifier.heightIn(min=48.dp).semantics {
        contentDescription=if(angled) "切换到二维俯视" else "切换到三维视图"
    }.clickable(role=Role.Button,onClick=toggle),contentAlignment=Alignment.Center) {
        Row(Modifier.background(if(angled) Accent else Paper.copy(alpha=.94f),CircleShape)
            .padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Canvas(Modifier.size(17.dp)) {
                val u=size.width/18
                fun edge(x:Int,y:Int,a:Int,b:Int)=drawLine(tint,Offset(x*u,y*u),Offset(a*u,b*u),u*1.52f)
                if(angled) {
                    edge(2,4,16,4);edge(16,4,16,14);edge(16,14,2,14);edge(2,14,2,4)
                    edge(6,4,6,14);edge(12,4,12,14)
                } else {
                    edge(1,5,9,1);edge(9,1,17,5);edge(17,5,9,9);edge(9,9,1,5)
                    edge(1,5,1,13);edge(1,13,9,17);edge(9,17,17,13);edge(17,13,17,5);edge(9,9,9,17)
                }
            }
            Spacer(Modifier.width(6.dp))
            Label(if(angled) "2D" else "3D",15,tint,weight=FontWeight.Bold)
        }
    }
}

@Composable
internal fun CourseCharacter(h:Hole) {
    Row(horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
        Label(h.site.signature,14,Primary,weight=FontWeight.Bold)
        val difficulty=h.site.difficulty
        Canvas(Modifier.size(34.dp,15.dp).semantics { contentDescription="难度 $difficulty / 5" }) {
            val unit=size.width/7
            for(i in 0..4) {
                val x=(i*1.5f+.5f)*unit
                val y=size.height*(.65f-i*.15f)
                drawLine(if(i<difficulty) Accent else Primary.copy(alpha=.15f),Offset(x,y),Offset(x,size.height),unit)
            }
        }
        Label(listOf("入门","轻松","进阶","挑战","高手")[difficulty-1],14,Accent)
    }
}
