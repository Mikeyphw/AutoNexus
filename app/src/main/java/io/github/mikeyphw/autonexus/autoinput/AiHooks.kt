package io.github.mikeyphw.autonexus.autoinput

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.accessibilityservice.GestureDescription
import android.view.accessibility.AccessibilityEvent
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.mikeyphw.autonexus.termuxtasker.PinnedTargets
import io.github.mikeyphw.autonexus.termuxtasker.ScopedHookSet
import java.io.FileInputStream
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import io.github.mikeyphw.autonexus.autoinput.AiTrace.Stage
import io.github.mikeyphw.autonexus.autoinput.AiTrace.Outcome

/** Original AutoInput remains authoritative. Independent, read-only groups install only after exact attestation. */
internal object AiHooks {
    private val armed=AtomicBoolean(false)
    private val started=AtomicBoolean(false)
    private val instance=SystemClock.elapsedRealtime()
    private var sequence=0
    private val accessSamples=AtomicInteger(0)
    private val nativeResampled=AtomicBoolean(false)
    private const val EXTRA="autonexus.ai.invocation.v1"
    private const val AI="com.joaomgcd.autoinput."
    private const val COMMON="com.joaomgcd.common.tasker."
    private val target=AiIdentity.target
    private data class Call(val number:Int,val start:Long,val stage:Stage)
    private enum class ResultKind { NONE, ACTION, BOOLEAN }

    fun arm(load:XC_LoadPackage.LoadPackageParam) {
        if(load.packageName!=target.pkg || load.processName!=target.pkg || !armed.compareAndSet(false,true)) return
        try {
            XposedHelpers.findAndHookMethod(Application::class.java,"attach",Context::class.java,object:XC_MethodHook(){
                override fun afterHookedMethod(param:MethodHookParam) {
                    if(param.hasThrowable()) return
                    val context=param.args.getOrNull(0) as? Context ?: return
                    if(context.packageName!=target.pkg || !started.compareAndSet(false,true)) return
                    worker(Stage.ATTEST) {
                        if(!PinnedTargets.exact(context,target)) {
                            emit(Stage.ATTEST,Outcome.REFUSED);return@worker
                        }
                        emit(Stage.ATTEST,Outcome.VERIFIED)
                        observeNative()
                        install(load.classLoader)
                        emit(Stage.EDITOR_UI_HOOKS, if (AiEditorHooks.install(load.classLoader)) Outcome.READY else Outcome.UNAVAILABLE)
                    }
                }
            })
        } catch (_:Throwable) { emit(Stage.ATTEST,Outcome.UNAVAILABLE) }
    }
    private fun worker(failureStage:Stage,body:()->Unit) {
        try {
            Thread({try { body() } catch (_:Throwable) { emit(failureStage,Outcome.UNAVAILABLE) }},"AutoNexus-AI-observe").apply { isDaemon=true;start() }
        } catch (_:Throwable) { emit(failureStage,Outcome.UNAVAILABLE) }
    }
    private fun observeNative() {
        try { emit(Stage.NATIVE_ABI,AiNativeInspection.abi(Build.SUPPORTED_ABIS,android.os.Process.is64Bit())) }
        catch (_:Throwable) { emit(Stage.NATIVE_ABI,Outcome.UNAVAILABLE) }
        observeMappings()
    }
    private fun observeMappings() {
        val status=try { FileInputStream("/proc/self/maps").use(AiNativeInspection::mappings) } catch (_:Exception) { Outcome.UNAVAILABLE }
        emit(Stage.NATIVE_MAP,status)
    }
    /** One closed sequence and bounded log budget. No raw messages or data escape the emitter. */
    @Synchronized private fun emit(stage:Stage,outcome:Outcome,call:Call?=null):Call? {
        if(sequence>=AiTrace.MAX_EVENTS+1) return null
        return try {
            val now=SystemClock.elapsedRealtime();val n=++sequence
            val actual=if(n==AiTrace.MAX_EVENTS+1) AiTrace.Event(android.os.Process.myPid(),instance,now,n,0,0,Stage.LIMIT,Outcome.UNKNOWN)
                else AiTrace.Event(android.os.Process.myPid(),instance,now,n,if(outcome==Outcome.BEGIN)n else call?.number ?: 0,
                    if(call==null)0 else now-call.start,stage,outcome)
            if(actual.valid()) XposedBridge.log(actual.line()) else return null
            if(actual.outcome==Outcome.BEGIN) Call(n,now,stage) else null
        } catch (_:Throwable) { null }
    }
    private class ActionResultFields(val type:Class<*>,val success:Field,val cancelled:Field) {
        fun read(value:Any?):Outcome = try {
            if(value==null || value.javaClass!==type) Outcome.RESULT_UNKNOWN else {
                val s=success.getBoolean(value);val c=cancelled.getBoolean(value)
                when { s && c -> Outcome.RESULT_UNKNOWN;c -> Outcome.RESULT_CANCELLED;s -> Outcome.RESULT_SUCCESS;else -> Outcome.RESULT_FAILURE }
            }
        } catch (_:Throwable) { Outcome.RESULT_UNKNOWN }
    }
    private fun resultFields(loader:ClassLoader):ActionResultFields {
        val type=Class.forName(COMMON+"ActionFireResult",false,loader)
        fun field(name:String)=type.getDeclaredField(name).also { check(it.type==Boolean::class.javaPrimitiveType && it.modifiers==Modifier.PUBLIC) }
        return ActionResultFields(type,field("success"),field("cancelled"))
    }
    private fun callback(group:ScopedHookSet,select:(Any?)->Stage?,result:ResultKind=ResultKind.NONE,fields:ActionResultFields?=null)=object:XC_MethodHook(){
        override fun beforeHookedMethod(param:MethodHookParam) {
            try {
                if(!group.active.get()) return
                val stage=select(param.thisObject) ?: return
                if(stage==Stage.ACCESS_EVENT && accessSamples.getAndUpdate { if(it<32) it+1 else it }>=32) return
                emit(stage,Outcome.BEGIN)?.let { param.setObjectExtra(EXTRA,it) }
            } catch (_:Throwable) { }
        }
        override fun afterHookedMethod(param:MethodHookParam) {
            try {
                if(!group.active.get()) return
                val call=param.getObjectExtra(EXTRA) as? Call ?: return
                val resultCode=when {
                    param.hasThrowable() -> if(param.throwable is LinkageError) Outcome.LINK_ERROR else Outcome.THREW
                    result==ResultKind.ACTION -> fields?.read(param.result) ?: Outcome.RESULT_UNKNOWN
                    result==ResultKind.BOOLEAN -> when(param.result) { true -> Outcome.TRUE;false -> Outcome.FALSE;else -> Outcome.UNKNOWN }
                    else -> Outcome.RETURNED
                }
                emit(call.stage,resultCode,call)
                if(call.stage==Stage.SERVICE_CONNECTED && nativeResampled.compareAndSet(false,true)) worker(Stage.NATIVE_MAP,::observeMappings)
            } catch (_:Throwable) { }
        }
    }
    private fun method(owner:Class<*>,name:String,result:Class<*>,flags:Int,vararg args:Class<*>):Method =
        owner.getDeclaredMethod(name,*args).also {
            check(it.returnType==result && it.modifiers==flags && it.declaringClass===owner)
        }
    private fun group(stage:Stage,specs:(ScopedHookSet)->List<Pair<Method,XC_MethodHook>>) {
        val set=ScopedHookSet()
        try { set.install(specs(set));emit(stage,Outcome.READY) }
        catch (_:Throwable) { emit(stage,Outcome.UNAVAILABLE) }
    }
    private fun install(loader:ClassLoader) {
        fun cls(name:String)=Class.forName(name,false,loader).also { check(it.classLoader===loader) }
        fun own(type:Class<*>,stage:Stage):(Any?)->Stage? = { if(it?.javaClass===type) stage else null }
        val void=Void.TYPE;val bool=Boolean::class.javaPrimitiveType!!
        group(Stage.BOOT_HOOKS) { set ->
            val boot=cls(AI+"service.BroadcastReceiverBootCompleted")
            listOf(method(boot,"onReceive",void,Modifier.PUBLIC,Context::class.java,Intent::class.java) to callback(set,own(boot,Stage.BOOT_RECEIVER)))
        }
        group(Stage.SERVICE_HOOKS) { set ->
            val service=cls(AI+"service.ServiceAccessibilityV2")
            val specs=listOf(Triple("onCreate",Stage.SERVICE_CREATE,Modifier.PUBLIC),Triple("onServiceConnected",Stage.SERVICE_CONNECTED,Modifier.PROTECTED),
                Triple("onInterrupt",Stage.SERVICE_INTERRUPT,Modifier.PUBLIC),Triple("onDestroy",Stage.SERVICE_DESTROY,Modifier.PUBLIC))
            specs.map { (name,stage,flags)->method(service,name,void,flags) to callback(set,own(service,stage)) } +
                (method(service,"onAccessibilityEvent",void,Modifier.PUBLIC,AccessibilityEvent::class.java) to callback(set,own(service,Stage.ACCESS_EVENT)))
        }
        group(Stage.ACTION_HOOKS) { set ->
            val fields=resultFields(loader);val legacy=cls(AI+"intent.IntentPerformAction");val query=cls(AI+"intent.IntentUIQuery")
            val dynamic=cls(COMMON+"dynamic.IntentTaskerActionPluginDynamic");val v2=cls(AI+"intent.IntentActionv2");val gestures=cls(AI+"intent.IntentGestures")
            check(dynamic.isAssignableFrom(v2) && dynamic.isAssignableFrom(gestures))
            val fire=cls(COMMON+"BroadcastReceiverFire");val recvQuery=cls(COMMON+"BroadcastReceiverQuery")
            val nativeFire=cls(AI+"broadcastreceiver.BroadcastReceiverFire");val nativeQuery=cls(AI+"broadcastreceiver.BroadcastReceiverQuery")
            check(fire.isAssignableFrom(nativeFire) && recvQuery.isAssignableFrom(nativeQuery))
            listOf(method(legacy,"fire",fields.type,Modifier.PUBLIC) to callback(set,own(legacy,Stage.LEGACY_ACTION),ResultKind.ACTION,fields),
                method(query,"fire",fields.type,Modifier.PUBLIC) to callback(set,own(query,Stage.UI_QUERY),ResultKind.ACTION,fields),
                method(dynamic,"fire",fields.type,Modifier.PUBLIC) to callback(set,{ receiver -> when(receiver?.javaClass) { v2->Stage.ACTION_V2;gestures->Stage.GESTURE_ACTION;else->null } },ResultKind.ACTION,fields),
                method(fire,"onReceive",void,Modifier.PUBLIC,Context::class.java,Intent::class.java) to callback(set,own(nativeFire,Stage.FIRE_RECEIVER)),
                method(recvQuery,"onReceive",void,Modifier.PUBLIC,Context::class.java,Intent::class.java) to callback(set,own(nativeQuery,Stage.QUERY_RECEIVER)))
        }
        group(Stage.GESTURE_HOOKS) { set ->
            listOf("s2.k\$a\$a","s2.k\$b\$a",AI+"util.extensionsaccessibility.d0\$a").flatMap { name ->
                val owner=cls(name)
                check(android.accessibilityservice.AccessibilityService.GestureResultCallback::class.java.isAssignableFrom(owner))
                listOf(method(owner,"onCompleted",void,Modifier.PUBLIC,GestureDescription::class.java) to callback(set,own(owner,Stage.GESTURE_COMPLETE_CALLBACK)),
                    method(owner,"onCancelled",void,Modifier.PUBLIC,GestureDescription::class.java) to callback(set,own(owner,Stage.GESTURE_CANCEL_CALLBACK)))
            }
        }
        group(Stage.EDITOR_HOOKS) { set ->
            val editor=cls(COMMON+"PreferenceActivitySingle");val intent=cls(COMMON+"IntentTaskerPlugin")
            val editors=AiIdentity.editors.map(::cls).toSet();check(editors.all(editor::isAssignableFrom))
            fun select(stage:Stage):(Any?)->Stage? = { if(it?.javaClass in editors) stage else null }
            listOf(method(editor,"getTaskerIntentFromValues",intent,Modifier.PROTECTED) to callback(set,select(Stage.EDITOR_SERIALIZE)),
                method(editor,"setResultOkAndFinish",void,Modifier.PRIVATE,intent) to callback(set,select(Stage.EDITOR_SAVE)),
                method(editor,"cancelAndFinish",void,Modifier.PROTECTED) to callback(set,select(Stage.EDITOR_CANCEL)),
                method(editor,"finishWithTaskerIntent",bool,Modifier.PUBLIC) to callback(set,select(Stage.EDITOR_FINISH),ResultKind.BOOLEAN))
        }
    }
}
