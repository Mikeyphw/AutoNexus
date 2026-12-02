import android.app.Application
import android.content.*
import android.content.pm.*
import android.os.SystemClock
import de.robv.android.xposed.*
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.mikeyphw.autonexus.autoinput.*
import io.github.mikeyphw.autonexus.autoinput.AiTrace.Stage
import io.github.mikeyphw.autonexus.autoinput.AiTrace.Outcome
import java.io.File
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.lang.reflect.Method
import java.lang.reflect.InvocationTargetException

private const val AI="com.joaomgcd.autoinput."
private const val COMMON="com.joaomgcd.common.tasker."
private fun events()=synchronized(XposedBridge.logs){XposedBridge.logs.mapNotNull(AiTrace::parse)}
private fun waitFor(test:()->Boolean) {
    val end=System.nanoTime()+5_000_000_000L
    while(!test() && System.nanoTime()<end) Thread.sleep(10)
    check(test()) {"fixture did not finish: ${events()}"}
}
private fun clazz(name:String)=Class.forName(name)
private fun obj(name:String)=clazz(name).getConstructor().newInstance()
private fun method(owner:String,name:String,vararg args:Class<*>)=clazz(owner).getDeclaredMethod(name,*args).also { it.isAccessible=true }
private fun call(method:Method,receiver:Any?,args:Array<Any?> = emptyArray(),body:(()->Any?)?=null):XC_MethodHook.MethodHookParam {
    val callback=XposedBridge.hooks[method] ?: error("unhooked ${method.name}")
    val p=XC_MethodHook.MethodHookParam(receiver,args)
    val originalArgs=p.args.copyOf()
    callback.beforeHookedMethod(p)
    SystemClock.time+=7
    try { p.result=if(body!=null)body() else method.invoke(receiver,*args) }
    catch(e:InvocationTargetException) {p.throwable=e.cause}
    catch(e:Throwable) {p.throwable=e}
    val originalResult=p.result;val originalError=p.throwable
    callback.afterHookedMethod(p)
    check(p.result===originalResult && p.throwable===originalError && p.args.indices.all { p.args[it]===originalArgs[it] })
    return p
}
private fun model() {
    fun e(seq:Int,call:Int,stage:Stage,outcome:Outcome,duration:Long=0,uptime:Long=1000+seq.toLong())=AiTrace.Event(123,1000,uptime,seq,call,duration,stage,outcome)
    val a=e(1,0,Stage.ATTEST,Outcome.VERIFIED);val b=e(2,2,Stage.UI_QUERY,Outcome.BEGIN);val c=e(3,2,Stage.UI_QUERY,Outcome.RESULT_SUCCESS,1)
    check(listOf(a,b,c).all { it.valid() && AiTrace.parse("prefix "+it.line())==it })
    check(AiTrace.parse(c.line()+" value=SECRET_NOT_LOGGED")==null)
    check(AiTrace.parse(b.copy(stage=Stage.ACTION_V2).line())?.stage==Stage.ACTION_V2)
    check(!e(2,2,Stage.NATIVE_MAP,Outcome.BEGIN).valid())
    check(!e(3,2,Stage.UI_QUERY,Outcome.RETURNED).valid())
    check(!e(3,2,Stage.EDITOR_SAVE,Outcome.RESULT_SUCCESS).valid())
    check(!e(3,3,Stage.EDITOR_FINISH,Outcome.TRUE).valid())
    check(!e(1,0,Stage.LIMIT,Outcome.UNKNOWN).valid())
    fun review(vararg lines:String)=AiTrace.review(ByteArrayInputStream(lines.joinToString("\n").toByteArray()))
    val good=review(a.line(),b.line(),c.line(),c.line(),"arbitrary SECRET_NOT_LOGGED")
    check(good.events.size==3 && good.duplicates==1 && good.matchedCalls==1 && !good.incomplete)
    check("SECRET_NOT_LOGGED" !in good.report())
    val conflict=review(a.line(),b.line(),c.line(),c.copy(outcome=Outcome.RESULT_FAILURE).line())
    check(conflict.conflicts==1 && conflict.unpairedCalls==1 && conflict.incomplete)
    check(review(a.line(),c.line()).incomplete)
    check(review(a.line(),b.line(),c.copy(duration=0).line()).unpairedCalls==1)
    check(review(a.line(),b.line(),c.line()+" SECRET_NOT_LOGGED").rejected==1)
    val zip=ByteArrayOutputStream();ZipOutputStream(zip).use { out->
        for(name in listOf("log/modules_1.log","log.old/verbose_2.log")) {out.putNextEntry(ZipEntry(name));out.write((listOf(a,b,c).joinToString("\n"){it.line()}+"\n").toByteArray());out.closeEntry()}
        out.putNextEntry(ZipEntry("../ignored.txt"));out.write("SECRET_NOT_LOGGED".toByteArray());out.closeEntry()
    }
    val z=AiTrace.review(ByteArrayInputStream(zip.toByteArray()));check(z.events.size==3 && z.duplicates==3 && !z.incomplete)
    check(AiTrace.review(ByteArrayInputStream(("a".repeat(AiTrace.MAX_BYTES)+c.line()).toByteArray())).incomplete)
    check(AiNativeInspection.abi(arrayOf("arm64-v8a"),true)==Outcome.ABI_PRESENT)
    check(AiNativeInspection.abi(arrayOf("arm64-v8a"),false)==Outcome.ABI_UNREVIEWED)
    check(AiNativeInspection.abi(arrayOf("unknown"),true)==Outcome.ABI_UNREVIEWED)
    fun maps(s:String)=AiNativeInspection.mappings(ByteArrayInputStream(s.toByteArray()))
    check(maps("1234-5678 r-xp 00000000 00:00 1 /data/app/test/lib/arm64/libautoinput.so\n")==Outcome.MAPPED_NAME_ONLY)
    check(maps("1234-5678 r-xp 00000000 00:00 1 /data/app/base.apk\n")==Outcome.NOT_OBSERVED)
    check(maps("1234-5678 r-xp 00000000 00:00 1 /data/app/libautoinput.so.backup\n")==Outcome.NOT_OBSERVED)
    check(maps("a".repeat(4097)+"\n")==Outcome.UNAVAILABLE)
    check(maps("incomplete")==Outcome.UNAVAILABLE)
    check(maps("a".repeat(AiNativeInspection.MAX_MAP_BYTES))==Outcome.UNAVAILABLE)
    println("AI_F0_TRACE_MODEL_IMPORT_NATIVE_ABI_PASS")
}
fun main(args:Array<String>) {
    if(args[0]=="model") { model();return }
    val mode=args[2];val target=AiIdentity.target
    val cert=File(args[1]).readBytes();val apk=args[0]
    val ctx=object:Context(){
        override val packageName=target.pkg
        override val packageManager=object:PackageManager(){
            override fun getPackageInfo(p:String,f:Int)=PackageInfo(target.pkg,target.name,if(mode=="wrong-version")999 else target.code,
                target.code.toInt(),SigningInfo(arrayOf(Signature(if(mode=="wrong-cert")byteArrayOf(0) else cert))),null,
                ApplicationInfo(100,apk,if(mode=="split")arrayOf("unreviewed-split") else null),1)
        }
    }
    val pkg=if(mode=="foreign")"foreign.pkg" else target.pkg
    val load=XC_LoadPackage.LoadPackageParam(pkg,if(mode=="secondary")target.pkg+":other" else pkg,AiIdentity::class.java.classLoader!!)
    XposedBridge.failAt=when(mode){"rollback-service"->5;"rollback-action"->10;"rollback-gesture"->15;"rollback-editor"->21;"rollback-editor-ui"->25;else->0}
    AiHooks.arm(load);AiHooks.arm(load)
    if(mode in setOf("foreign","secondary")){check(XposedBridge.hooks.isEmpty() && events().isEmpty());println("AI_F0_SCOPE_REFUSAL_PASS $mode");return}
    check(XposedBridge.hooks.size==1)
    val attach=Application::class.java.getDeclaredMethod("attach",Context::class.java)
    val cb=XposedBridge.hooks[attach]!!;val param=XC_MethodHook.MethodHookParam(Application(),arrayOf(ctx));cb.afterHookedMethod(param);cb.afterHookedMethod(param)
    if(mode in setOf("wrong-version","wrong-cert","split","wrong-bytes")){
        waitFor{events().any{it.stage==Stage.ATTEST && it.outcome==Outcome.REFUSED}}
        check(XposedBridge.hooks.size==1 && events().count{it.stage==Stage.ATTEST}==1);println("AI_F0_IDENTITY_REFUSAL_PASS $mode");return
    }
    waitFor{events().count{it.stage in setOf(Stage.BOOT_HOOKS,Stage.SERVICE_HOOKS,Stage.ACTION_HOOKS,Stage.GESTURE_HOOKS,Stage.EDITOR_HOOKS,Stage.EDITOR_UI_HOOKS)}==6}
    val bad=when(mode){"rollback-service"->Stage.SERVICE_HOOKS;"rollback-action","bad-abi"->Stage.ACTION_HOOKS;"rollback-gesture"->Stage.GESTURE_HOOKS;"rollback-editor"->Stage.EDITOR_HOOKS;"rollback-editor-ui"->Stage.EDITOR_UI_HOOKS;else->null}
    if(bad!=null){
        val count=when(bad){Stage.SERVICE_HOOKS,Stage.ACTION_HOOKS->5;Stage.GESTURE_HOOKS->6;Stage.EDITOR_HOOKS,Stage.EDITOR_UI_HOOKS->4;else->error("unexpected")}
        check(XposedBridge.hooks.size==26-count && events().single{it.stage==bad}.outcome==Outcome.UNAVAILABLE)
        check(events().count{it.outcome==Outcome.READY}==5);println("AI_F0_INDEPENDENT_HOOK_REFUSAL_PASS $mode");return
    }
    check(XposedBridge.hooks.size==26 && events().count{it.outcome==Outcome.READY}==6)
    val native=AI+"service.ServiceAccessibilityV2";val service=obj(native)
    for(n in listOf("onCreate","onServiceConnected","onInterrupt","onDestroy")) call(method(native,n),service)
    // Drain the single off-thread native mapping resample before testing precise counts.
    waitFor{events().count{it.stage==Stage.NATIVE_MAP}==2}
    val eventType=clazz("android.view.accessibility.AccessibilityEvent");val event=obj(eventType.name)
    repeat(40){call(method(native,"onAccessibilityEvent",eventType),service,arrayOf(event))}
    check(events().count{it.stage==Stage.ACCESS_EVENT}==64)
    val recvArgs=arrayOf<Class<*>>(Context::class.java,Intent::class.java);val original=Intent("SECRET_NOT_LOGGED")
    for(n in listOf("BroadcastReceiverFire","BroadcastReceiverQuery")){
        val m=method(COMMON+n,"onReceive",*recvArgs);val before=events().size
        call(m,obj(COMMON+n),arrayOf(ctx,original));check(events().size==before)
        call(m,obj(AI+"broadcastreceiver."+n),arrayOf(ctx,original))
    }
    call(method(AI+"service.BroadcastReceiverBootCompleted","onReceive",*recvArgs),obj(AI+"service.BroadcastReceiverBootCompleted"),arrayOf(ctx,original))
    val dynamic=method(COMMON+"dynamic.IntentTaskerActionPluginDynamic","fire")
    val before=events().size;call(dynamic,obj(AI+"intent.UnreviewedIntent"));check(events().size==before)
    val resultClass=clazz(COMMON+"ActionFireResult")
    for((name,m,stage) in listOf(Triple("IntentActionv2",dynamic,Stage.ACTION_V2),Triple("IntentGestures",dynamic,Stage.GESTURE_ACTION),Triple("IntentPerformAction",method(AI+"intent.IntentPerformAction","fire"),Stage.LEGACY_ACTION),Triple("IntentUIQuery",method(AI+"intent.IntentUIQuery","fire"),Stage.UI_QUERY))){
        val receiver=obj(AI+"intent."+name)
        for((s,c,out) in listOf(Triple(true,false,Outcome.RESULT_SUCCESS),Triple(false,false,Outcome.RESULT_FAILURE),Triple(false,true,Outcome.RESULT_CANCELLED),Triple(true,true,Outcome.RESULT_UNKNOWN))){
            val r=resultClass.getConstructor().newInstance();resultClass.getField("success").setBoolean(r,s);resultClass.getField("cancelled").setBoolean(r,c)
            check(call(m,receiver){r}.result===r);check(events().last{it.stage==stage}.outcome==out)
        }
        call(m,receiver){null};check(events().last{it.stage==stage}.outcome==Outcome.RESULT_UNKNOWN)
        val err=UnsatisfiedLinkError("SECRET_NOT_LOGGED");check(call(m,receiver){throw err}.throwable===err);check(events().last{it.stage==stage}.outcome==Outcome.LINK_ERROR)
    }
    val gesture=clazz("android.accessibilityservice.GestureDescription")
    for(n in listOf("s2.k\$a\$a","s2.k\$b\$a",AI+"util.extensionsaccessibility.d0\$a")) for(m in listOf("onCompleted","onCancelled")) call(method(n,m,gesture),obj(n),arrayOf(obj(gesture.name)))
    val editor=COMMON+"PreferenceActivitySingle";val serial=method(editor,"getTaskerIntentFromValues");val save=method(editor,"setResultOkAndFinish",clazz(COMMON+"IntentTaskerPlugin"))
    for(name in AiIdentity.editors){
        val a=obj(name);val value=clazz(editor).getField("original").get(a)
        check(call(serial,a).result===value);call(save,a,arrayOf(value));check(call(method(editor,"finishWithTaskerIntent"),a).result==true);call(method(editor,"cancelAndFinish"),a)
    }
    val old=events().size;call(serial,obj(editor));check(events().size==old)
    runAiEditorQualification()
    runAiActionStudioQualification()
    repeat(300){call(dynamic,obj(AI+"intent.IntentActionv2"))}
    check(events().size==AiTrace.MAX_EVENTS+1 && events().last().stage==Stage.LIMIT)
    check(synchronized(XposedBridge.logs){XposedBridge.logs.all { AiTrace.parse(it)!=null && "SECRET_NOT_LOGGED" !in it }})
    println("AI_F0_NATIVE_ACTION_EDITOR_SCOPE_NONMUTATION_PASS")
}
