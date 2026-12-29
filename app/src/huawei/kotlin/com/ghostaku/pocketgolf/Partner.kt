package com.ghostaku.pocketgolf

import android.content.Intent
import com.huawei.hmf.tasks.Task
import com.huawei.hms.hihealth.HuaweiHiHealth
import com.huawei.hms.hihealth.data.DataType
import com.huawei.hms.hihealth.data.Field
import com.huawei.hms.hihealth.data.Scopes
import golf.StepSnapshot
import golf.StepWindow
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

internal fun partnerSteps(activity:MainActivity):PartnerSteps=HuaweiSteps(activity)

private suspend fun <T> Task<T>.resultOrThrow():T=suspendCancellableCoroutine { receiver ->
    addOnSuccessListener { if(receiver.isActive) receiver.resume(it) }
    addOnFailureListener { if(receiver.isActive) receiver.resumeWithException(it) }
    addOnCanceledListener { if(receiver.isActive) receiver.cancel() }
}

private class HuaweiSteps(private val activity:MainActivity):PartnerSteps {
    override val id="hms"
    override val name="华为运动健康"
    override val detail="需登录华为账号并开通运动健康服务。只读当天步数合计。"
    override fun support()=if(activity.packageManager.getLaunchIntentForPackage("com.huawei.health")!=null)
        Support.AVAILABLE else Support.UNSUPPORTED
    private fun access()=HuaweiHiHealth.getSettingController(activity)
    override fun consent():Intent=access().requestAuthorizationIntent(arrayOf(Scopes.HEALTHKIT_STEP_READ),true)
    override fun accepted(data:Intent?)=data!=null && access().parseHealthKitAuthResultFromIntent(data)?.isSuccess==true
    override fun settings()=requireNotNull(activity.packageManager.getLaunchIntentForPackage("com.huawei.health"))
    override suspend fun permitted()=withTimeoutOrNull(8000) {
        access().getHealthAppAuthorization().resultOrThrow()
    } ?: false
    override suspend fun read(w:StepWindow):StepSnapshot?=withTimeoutOrNull(8000) {
        val set=HuaweiHiHealth.getDataController(activity)
            .readTodaySummation(DataType.DT_CONTINUOUS_STEPS_DELTA).resultOrThrow()
        val point=set.samplePoints.singleOrNull() ?: return@withTimeoutOrNull null
        val value=point.getFieldValue(Field.FIELD_STEPS) ?: return@withTimeoutOrNull null
        StepSnapshot(id,value.asIntValue().toLong(),windowed=false)
    }
}
