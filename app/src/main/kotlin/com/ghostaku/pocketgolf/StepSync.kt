package com.ghostaku.pocketgolf

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import golf.StepKind
import golf.StepWindow
import java.time.ZoneId
import kotlinx.coroutines.*

internal enum class HealthState(val title:String) {
    CONNECT("同意读取步数"), LOADING("同步中…"), READY("刷新步数"), INSTALL("安装或更新 Health Connect"),
    UNAVAILABLE("暂时无法使用"), DENIED("管理步数权限"), ERROR("重新同步"),
    EMPTY("重新读取"), BASELINE("刷新步数"), ZERO("刷新步数"), CLOCK("重新同步")
}

/** All calls run on the activity's main scope. Only the saved, consented source
 * is read automatically. Browsing another source never authorizes it. */
internal class StepSync(private val activity:MainActivity,private val store:()->RoundDao) {
    val sources=listOfNotNull(ConnectSteps(activity),partnerSteps(activity),PhoneSteps(activity))
    var state by mutableStateOf(HealthState.CONNECT)
        private set
    var source by mutableStateOf<StepSource?>(null)
        private set
    private var job:Job?=null
    private var started=false
    private var pending:String?=null
    private var denied:String?=null
    private val connect=activity.registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        finishPermission("hc",stepRead in it)
    }
    private val motion=activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        finishPermission("phone",it)
    }
    private val vendor=activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val p=sources.filterIsInstance<PartnerSteps>().firstOrNull() ?: return@registerForActivityResult
        finishPermission(p.id,runCatching { p.accepted(result.data) }.getOrDefault(false))
    }
    fun requestConnect()=connect.launch(setOf(stepRead))
    fun requestMotion()=motion.launch(Manifest.permission.ACTIVITY_RECOGNITION)
    fun requestPartner(intent:Intent)=vendor.launch(intent)

    private fun finishPermission(id:String,allowed:Boolean) {
        if(pending!=id) return
        pending=null
        if(!allowed) {
            denied=id
            state=HealthState.DENIED
            return
        }
        val chosen=sources.firstOrNull { it.id==id } ?: return
        select(chosen)
    }

    fun resume() {
        started=true
        if(pending==null) refresh()
    }
    fun pause() {
        started=false
        job?.cancel()
        job=null
    }

    private fun select(chosen:StepSource?) {
        job?.cancel()
        denied=null
        source=chosen
        state=HealthState.LOADING
        // Persist consent even when the result arrives just before onResume.
        job=activity.lifecycleScope.launch {
            try {
                val account=store().selectSteps(chosen?.id.orEmpty())
                if(started) sync(account)
            } catch(e:CancellationException) { throw e }
              catch(_:SecurityException) { state=HealthState.DENIED }
              catch(_:Exception) { state=HealthState.ERROR }
        }
    }

    fun disconnect()=select(null)

    fun preview(choice:StepSource) {
        if(pending!=null) return
        job?.cancel()
        job=null
        source=choice
        denied=null
        if(choice.id==activity.wallet.selected) refresh()
        else state=availability(choice) ?: HealthState.CONNECT
    }

    private fun availability(s:StepSource)=when(s.support()) {
        Support.UNSUPPORTED -> HealthState.UNAVAILABLE
        Support.UPDATE -> HealthState.INSTALL
        Support.AVAILABLE -> null
    }

    fun refresh() {
        if(!started || job?.isActive==true || pending!=null) return
        job=activity.lifecycleScope.launch {
            state=HealthState.LOADING
            try {
                sync(store().wallet() ?: StepWallet())
            } catch(e:CancellationException) { throw e }
              catch(_:SecurityException) { state=HealthState.DENIED }
              catch(_:Exception) { state=HealthState.ERROR }
        }
    }

    private suspend fun sync(account:StepWallet) {
        val saved=sources.find { it.id==account.selected }
        val s=source?.takeIf { activity.panel==Panel.WALLET } ?: saved
            ?: sources.find { it.support()==Support.AVAILABLE } ?: sources.first()
        source=s
        availability(s)?.let { state=it; return }
        if(s.id!=account.selected) {
            state=if(denied==s.id && !s.permitted()) HealthState.DENIED else HealthState.CONNECT
            return
        }
        if(!s.permitted()) {
            if(s.id=="phone") store().clearCounter(account.revision)
            state=if(denied==s.id) HealthState.DENIED else HealthState.CONNECT
            return
        }
        val zone=ZoneId.systemDefault()
        val window=StepWindow.today(System.currentTimeMillis(),zone,account.day,account.startMs,account.syncedMs)
        if(window==null) { state=HealthState.CLOCK; return }
        val snapshot=s.read(window)
        currentCoroutineContext().ensureActive()
        if(snapshot==null) { state=HealthState.EMPTY; return }
        // Reject a reading which straddled midnight, a clock jump or a timezone change.
        if(zone!=ZoneId.systemDefault() || java.time.LocalDate.now(zone).toEpochDay()!=window.day ||
            System.currentTimeMillis()<window.endMs) { state=HealthState.CLOCK; return }
        val baseline=if(snapshot.kind==StepKind.COUNTER)
            account.day!=window.day || account.counter<0 || account.boot!=snapshot.boot
        else account.day==window.day && account.lastSource.isNotEmpty() && account.lastSource!=s.id ||
            !snapshot.windowed && window.midnightMs!=window.startMs && account.period!=window.midnightMs
        if(!store().importSteps(account.revision,window,snapshot)) { state=HealthState.ERROR; return }
        state=when {
            baseline -> HealthState.BASELINE
            snapshot.total==0L -> HealthState.ZERO
            else -> HealthState.READY
        }
    }

    fun settings() {
        try { source?.let { activity.startActivity(it.settings()) } }
        catch(_:RuntimeException) { state=HealthState.ERROR }
    }

    fun act() {
        val choice=source ?: return
        if(pending!=null || job?.isActive==true) return
        when(state) {
            HealthState.CONNECT -> {
                job=activity.lifecycleScope.launch {
                    try {
                        if(choice !is PartnerSteps && choice.permitted()) {
                            denied=null
                            state=HealthState.LOADING
                            val saved=store().selectSteps(choice.id)
                            if(started) sync(saved)
                        } else {
                            pending=choice.id
                            choice.authorize(this@StepSync)
                        }
                    } catch(e:CancellationException) { throw e }
                      catch(_:SecurityException) { pending=null; state=HealthState.DENIED }
                      catch(_:Exception) { pending=null; state=HealthState.ERROR }
                }
            }
            HealthState.INSTALL -> {
                val pkg="com.google.android.apps.healthdata"
                try { activity.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id=$pkg"))) }
                catch(_:RuntimeException) {
                    try { activity.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))) }
                    catch(_:RuntimeException) { state=HealthState.ERROR }
                }
            }
            HealthState.DENIED -> settings()
            HealthState.UNAVAILABLE,HealthState.LOADING -> Unit
            else -> refresh()
        }
    }
}
