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
internal fun StepBalance(a:MainActivity,price:Int) {
    val account=a.wallet
    val sameDay=account.day==LocalDate.now().toEpochDay()
    val used=if(sameDay) account.used else 0L
    val today=if(sameDay) account.today else 0L
    val balance=account.available
    val total=balance+used
    val health=a.health
    Column(Modifier.fillMaxSize().background(Paper).clickable(enabled=false){}.systemBarsPadding()
        .verticalScroll(rememberScrollState()).padding(horizontal=22.dp,vertical=8.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Label("健康步数",23,weight=FontWeight.Bold)
            Action("返回",a::cancel,Primary)
        }
        val sync=a.steps
        val current=sync.source
        // Let players find the offline option before scrolling past the balance.
        val choices=remember(current,health,account.selected) {
            sync.sources.filter { it.support()==Support.AVAILABLE || it==current || it.id==account.selected }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
            choices.forEach { s ->
                val chosen=s==current
                Column(Modifier.clickable { sync.preview(s) }.padding(vertical=8.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    Label(s.name,15,if(chosen) Accent else Muted,weight=FontWeight.Bold)
                    Label(if(s.id=="phone") "本机增量" else "今日汇总",12,Muted)
                    Spacer(Modifier.height(5.dp))
                    if(chosen) Box(Modifier.width(34.dp).height(3.dp).background(Accent))
                }
            }
        }
        if(choices.none { it.id=="phone" }) Label("系统未提供手机计步器",13,Muted)
        if(current?.id=="phone" && health!=HealthState.CONNECT)
            Label("无需 Google 服务，首次读取只记起点。",13,Muted)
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
        val toTee=a.round?.teeWalk()!=null
        if (price>0) Label(if(toTee) "前往下一洞发球台需要 $price 步" else "前往当前球位需要 $price 步",16,weight=FontWeight.Bold)
        if (account.syncedMs>0) Label("上次同步  "+Instant.ofEpochMilli(account.syncedMs).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("MM/dd  HH:mm")),13,Muted)
        Spacer(Modifier.height(14.dp))
        Label(when(health) {
            HealthState.UNAVAILABLE -> "此来源暂不可用。原余额不变，也可以在球道选择辅助移动。"
            HealthState.INSTALL -> "安装或更新 Health Connect 后可读取今天的步数。"
            HealthState.DENIED -> "没有读取权限。可前往设置管理权限，或继续免授权游玩。"
            HealthState.ERROR -> "同步失败，余额已保留。请检查健康服务后重试。"
            HealthState.CLOCK -> "当前日期或时间发生变化，暂缓入账。请确认系统时间再刷新。"
            HealthState.EMPTY -> if(current?.id=="phone") "还没收到读数，试着在刷新时走几步。" else "健康服务还没有返回步数。请先在来源应用中同步。"
            HealthState.ZERO -> "已同步，来源记录今天为 0 步。"
            HealthState.BASELINE -> "已记下起点。前面的步数不再补发，继续走动后刷新。"
            HealthState.READY -> healthMessage
            HealthState.LOADING -> if(current?.id=="phone") "正在读取计步器，可以走几步。" else "正在同步…"
            HealthState.CONNECT -> current?.detail ?: healthMessage
        },15,Muted)
        if(health==HealthState.CONNECT) {
            Spacer(Modifier.height(6.dp))
            Label(if(sameDay && account.lastSource!="" && account.lastSource!=current?.id)
                "切换后从新起点计算，今天已记入的步数不会重复领取。" else healthMessage,13,Muted)
        }
        Spacer(Modifier.height(14.dp))
        if(health!=HealthState.UNAVAILABLE)
            Box(Modifier.fillMaxWidth(.9f).height(54.dp).background(Accent,CircleShape)
                .clickable(enabled=health!=HealthState.LOADING) { sync.act() },contentAlignment=Alignment.Center) {
                Label(health.title,17,Color.White,weight=FontWeight.Bold)
            }
        Row {
            if(account.selected.isNotEmpty()) {
                if(current?.id==account.selected) Action("管理权限",sync::settings,Muted,14)
                Action("停止同步",sync::disconnect,Muted,14)
            }
            Action("步数与隐私",a::privacy,Muted,14)
        }
        if(price>0 && price<=balance) Action(if(toTee) "返回球场" else "回球道使用 $price 步",a::cancel,Primary)
    }
}
