package com.ghostaku.pocketgolf

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp

@Composable
private fun LensGlyph(mode:CameraMode,tint:Color,width:Dp) {
    Canvas(Modifier.size(width,width*.75f)) {
        val unit=size.width/32
        fun p(x:Int,y:Int)=Offset(x*unit,y*unit)
        fun edge(x:Int,y:Int,u:Int,v:Int)=drawLine(tint,p(x,y),p(u,v),unit*1.85f)
        fun dot(x:Int,y:Int)=drawCircle(tint,unit*2.55f,p(x,y))
        when(mode) {
            CameraMode.CHASE -> {
                for(x in listOf(8,24)) for(y in listOf(6,18)) {
                    drawCircle(tint,unit*4.2f,p(x,y),style=Stroke(unit*1.8f))
                    edge(x,y,16,12)
                }
                dot(16,12)
            }
            CameraMode.TEE -> {
                edge(4,22,11,8); edge(28,22,21,8); edge(16,13,16,2)
                edge(16,3,23,5); edge(23,5,16,7); dot(16,19)
            }
            CameraMode.AUTO -> {
                for(x in listOf(3,29)) for(y in listOf(3,21)) {
                    edge(x,y,x,if(y==3) 9 else 15)
                    edge(x,y,if(x==3) 10 else 22,y)
                }
                drawCircle(tint,unit*5,p(16,12),style=Stroke(2*unit))
            }
            CameraMode.TABLE -> {
                edge(2,9,16,3); edge(16,3,30,9); edge(30,9,16,15); edge(16,15,2,9)
                edge(2,9,2,15); edge(30,9,30,15); edge(16,15,16,21)
                edge(2,15,16,21); edge(30,15,16,21)
            }
            CameraMode.SIDE -> {
                val flight=Path().apply { moveTo(3*unit,18*unit); quadraticTo(16*unit,-6*unit,29*unit,18*unit) }
                drawPath(flight,tint,style=Stroke(unit*1.7f))
                edge(2,21,30,21); dot(20,7)
            }
            CameraMode.TOP -> {
                drawCircle(tint,unit*8,p(16,12),style=Stroke(1.9f*unit))
                edge(4,12,10,12); edge(22,12,28,12); edge(16,1,16,6); edge(16,18,16,23)
                dot(16,12)
            }
        }
    }
}

@Composable
internal fun BoxScope.CameraShelf(current:CameraMode,h:Dp,preview:Boolean,angled:Boolean,
                                 toggle:()->Unit,select:(CameraMode)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    if(expanded) {
        BackHandler { expanded=false }
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() },null,
            onClickLabel="关闭镜头选择") { expanded=false })
    }
    Row(Modifier.align(Alignment.TopEnd).offset(x=(-13).dp,y=h*.632f)
        .background(Paper.copy(alpha=.96f),CircleShape),verticalAlignment=Alignment.CenterVertically) {
        if(preview) {
            Box(Modifier.size(44.dp).semantics { contentDescription=if(angled) "回到俯视" else "展开三维球场" }
                .clickable(role=Role.Button) { expanded=false; toggle() },contentAlignment=Alignment.Center) {
                Label(if(angled) "2D" else "3D",15,Accent,weight=FontWeight.Bold)
            }
            Box(Modifier.width(1.dp).height(19.dp).background(Primary.copy(alpha=.16f)))
        }
        Row(Modifier.height(44.dp).semantics { contentDescription="选择镜头，当前"+current.label }
            .clickable(role=Role.Button) { expanded=!expanded }.padding(horizontal=10.dp),
            verticalAlignment=Alignment.CenterVertically) {
            LensGlyph(current,Primary,21.dp)
            Spacer(Modifier.width(6.dp))
            Label(current.label,14,Primary,weight=FontWeight.SemiBold)
        }
    }
    if(expanded) {
        Column(Modifier.align(Alignment.TopCenter).offset(y=h*.28f).padding(horizontal=12.dp)
            .fillMaxWidth().widthIn(max=480.dp).background(Paper,RoundedCornerShape(24.dp))
            .padding(horizontal=8.dp,vertical=10.dp),
            horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth()) {
                for(choice in CameraMode.entries) {
                    val active=choice==current
                    val ink=if(active) Color.White else Primary
                    Column(Modifier.weight(1f).background(if(active) Accent else Paper,RoundedCornerShape(16.dp))
                        .semantics { selected=active }
                        .clickable(role=Role.RadioButton) { expanded=false; select(choice) }.padding(vertical=9.dp),
                        horizontalAlignment=Alignment.CenterHorizontally) {
                        LensGlyph(choice,ink,27.dp)
                        Spacer(Modifier.height(4.dp))
                        Label(choice.label,13,ink,weight=FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Label(current.framing,13,Muted)
        }
    }
}
