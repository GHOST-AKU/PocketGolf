package com.ghostaku.pocketgolf

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import golf.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun StepBalance(a:MainActivity,r:Round) {
    val account=a.wallet
    val sameDay=account.day==LocalDate.now().toEpochDay()
    val used=if(sameDay) account.used else 0L
    val today=if(sameDay) account.today else 0L
    val balance=account.available
    val total=balance+used
    val health=a.health
    val price=remember(r) { if(r.stage==Stage.WALK) r.leg().remaining else 0 }
    Column(Modifier.fillMaxSize().background(Paper).clickable(enabled=false){}.systemBarsPadding()
        .verticalScroll(rememberScrollState()).padding(horizontal=22.dp,vertical=8.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Label("健康步数",23,weight=FontWeight.Bold)
            Action("返回",a::cancel,Primary)
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth(.87f).aspectRatio(1f),contentAlignment=Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val weight=size.width*.045f
                val offset=androidx.compose.ui.geometry.Offset(weight,weight)
                val bounds=androidx.compose.ui.geometry.Size(size.width-2*weight,size.height-2*weight)
                drawArc(Color(0xffe0e6dc),-90f,360f,false,offset,bounds,style=Stroke(weight))
                drawArc(Accent,-90f,360f*balance/total.coerceAtLeast(1),false,offset,bounds,style=Stroke(weight,cap=StrokeCap.Round))
                if(price>0 && total>0) drawArc(Color(LOCK),-90f,360f*price.coerceAtMost(balance.toInt())/total,false,offset,bounds,style=Stroke(weight))
            }
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Label("可用步数",16,Accent,weight=FontWeight.Bold)
                Label(fmt("%,d",balance),if(balance<100000) 52 else 35,Primary,-2f,FontWeight.Bold)
                Label(fmt("可走 %.2f km",balance*.00065),15,Muted)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
            for ((label,n) in listOf("先前结余" to (if(sameDay) account.carried else balance),"今日同步" to today,"今日已用" to used)) {
                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    Label(label,14,Muted)
                    Label(if(account.syncedMs==0L || (label=="今日同步" && !sameDay)) "—" else fmt("%,d",n),21,weight=FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        if (price>0) Label("前往当前球位需要 $price 步",16,weight=FontWeight.Bold)
        if (account.syncedMs>0) Label("上次同步  "+Instant.ofEpochMilli(account.syncedMs).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("MM/dd  HH:mm")),13,Muted)
        Spacer(Modifier.height(14.dp))
        Label(when(health) {
            HealthState.UNAVAILABLE -> "此设备无法使用 Health Connect。可以在球道选择辅助移动。"
            HealthState.INSTALL -> "此设备需要安装或更新 Health Connect，再允许读取步数。"
            HealthState.DENIED -> "请在 Health Connect 的应用权限中允许 Pocket Golf 读取步数。"
            HealthState.ERROR -> "同步失败，原有余额已保留。请检查健康服务后重试。"
            HealthState.READY -> if(today==0L) "今日暂无记录。请确认运动健康应用正在向 Health Connect 写入步数。" else healthMessage
            else -> healthMessage
        },15,Muted)
        Spacer(Modifier.height(16.dp))
        if(health!=HealthState.UNAVAILABLE)
            Box(Modifier.fillMaxWidth(.9f).height(54.dp).background(Accent,CircleShape)
                .clickable(enabled=health!=HealthState.LOADING) { a.connect() },contentAlignment=Alignment.Center) {
                Label(health.title,17,Color.White,weight=FontWeight.Bold)
            }
        Row {
            if (health==HealthState.READY || health==HealthState.ERROR) Action("健康设置",a::healthSettings)
            Action("步数与隐私",a::privacy,Muted)
        }
        if(price>0 && price<=balance) Action("回球道使用 $price 步",a::cancel,Primary)
    }
}
