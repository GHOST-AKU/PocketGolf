package com.ghostaku.pocketgolf

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import golf.Club

@Composable
internal fun Lesson(a:MainActivity) {
    val putt=a.club==Club.PUTTER
    val lead=if (a.left) "右" else "左"
    val trail=if (a.left) "左" else "右"
    val titles=if (putt) listOf("眼睛对着球","双肩像钟摆","摆回到起点","沿目标线送出")
        else listOf("站到球的侧面","用肩带动上杆","髋先转，手跟上","把重心送过去")
    val captions=if (putt) listOf(
        "两脚比肩略窄，从髋部前倾。想象球在眼睛正下方，双手用舒服的姿势握住手机。",
        "手腕保持角度，让${lead}肩往下沉。双手随肩向${trail}后摆，推短球就少摆一点。",
        "让${trail}肩往下沉，双手一起回到身前。下半身保持安静，别用手腕去敲球。",
        "经过球位后，双手继续朝${lead}边的目标送出。保持结束姿势，再抬头看球。"
    ) else listOf(
        "${lead}肩朝目标，双脚与肩同宽，屈膝、髋后坐。手机横竖都行。双手自然握住，停在身前作为起点。",
        "胸口向${trail}转，${lead}肩往下巴靠。双手随身体移到${trail}腿旁，让手机跟着手臂转动。",
        "先把压力移到${lead}脚，髋部转向目标。让手臂跟着落下，加速挥过身前的起点。",
        "经过球位后继续转胸，双手送向${lead}边，${trail}脚跟自然抬起。重心落在${lead}脚，能站稳就好。"
    )
    var selected by remember { mutableIntStateOf(if(a.reduced) 0 else -1) }
    val phaseNames=if(putt) listOf("站位","后摆","推球","送杆") else listOf("站位","上杆","下杆","收杆")
    val normal=selected == -2
    val clock=key(selected) {
        if (a.reduced) null else rememberInfiniteTransition(label="lesson").animateFloat(
            initialValue=0f,targetValue=1f,animationSpec=infiniteRepeatable(tween(
                if (normal) 2700 else if (selected<0) 12800 else 3200,easing=LinearEasing)),label="golfer")
    }
    // Continuous playback has a short transition and accelerates through the ball.
    val motion=if (normal) {
        val ms=(clock?.value?:0f)*2700
        when {
            ms<650 -> 0f
            ms<1320 -> 1+(ms-650)/670
            ms<1620 -> 2+(ms-1320)/300
            else -> 3+((ms-1620)/470).coerceAtMost(.999f)
        }
    } else (clock?.value?:0f)*4
    val stage=if(selected>=0) selected else motion.toInt().coerceAtMost(3)
    Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding().verticalScroll(rememberScrollState())
        .padding(horizontal=18.dp,vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            Action("返回",a::cancel,Primary)
            Label(if(putt) "推杆跟练" else "挥杆跟练",17,Primary,weight=FontWeight.Bold)
            Action(if(a.left) "左手 ⇄" else "右手 ⇄",a::toggleHand)
        }
        Spacer(Modifier.height(10.dp))
        Label((if(normal) "连贯挥杆" else "0${stage+1}   /   04")+"     镜像示范  ·  向${lead}打",14,Accent,weight=FontWeight.Bold)
        Label(if(normal) (if(putt) "肩膀带着手臂摆" else "转肩，转髋，挥过球") else titles[stage],30,Primary,-1f,FontWeight.Bold)
        Canvas(Modifier.fillMaxWidth().height(274.dp)) {
            val f=clock?.value ?: .95f
            val part=when {
                a.reduced -> if(stage==2) .68f else .95f
                selected>=0 -> f
                else -> (motion-stage).coerceIn(0f,1f)
            }
            drawIntoCanvas { it.nativeCanvas.golfLesson(size.width,size.height,stage,part,putt,a.left) }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
            phaseNames.forEachIndexed { i,name ->
                Column(Modifier.weight(1f).clickable(role=Role.Button) { selected=i }.padding(vertical=7.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth(.92f).height(3.dp).background(if(stage==i) Accent else Primary.copy(.13f)))
                    Spacer(Modifier.height(7.dp))
                    Label(name,16,if(stage==i) Accent else Primary,weight=FontWeight.Bold)
                }
            }
        }
        Box(Modifier.fillMaxWidth().heightIn(min=86.dp).padding(horizontal=8.dp,vertical=6.dp),contentAlignment=Alignment.Center) {
            Label(if(normal) (if(putt) "保持下半身不动，双肩带动握着手机的双手，从球位后方摆过起点。"
                else "上杆转肩，下杆转髋，挥过身前。上下杆可以走不同弧线。") else captions[stage],16)
        }
        if(a.reduced) Action("下一步",{selected=(stage+1)%4})
        else Action(if(normal) "慢动作分解" else "看正常速度 ▶",{ selected=if(normal) -1 else -2 },Accent)
        Label(if(a.practice) "绿屏后可来回挥。点结束并回放查看最后一球。" else "屏幕朝向不限。绿屏后按自己的节奏挥过起点。",13,Muted)
        Spacer(Modifier.height(12.dp))
        if (!a.canSwing) {
            Label("这台设备可以观看示范，击球请用触控。",14,Muted)
            Action("返回球场",a::cancel)
            return@Column
        }
        Box(Modifier.fillMaxWidth(.86f).height(54.dp).background(Accent,CircleShape)
            .clickable(role=Role.Button) { a.action() },contentAlignment=Alignment.Center) {
            Label(if(a.practice) "连续试挥  ·  不计杆" else "开始体感击球",18,Color.White,weight=FontWeight.Bold)
        }
        if (!a.practice) Action("先连续试挥  ·  不计杆",a::startPractice,Primary,16)
        Label("站稳、握牢，确认周围有空间。",13,Muted)
        Action("使用触控",{ if (a.touch) a.cancel() else a.switchMode() },Muted,14)
    }
}
