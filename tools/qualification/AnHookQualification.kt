import android.app.Application
import android.app.Notification
import android.content.Context
import android.content.pm.*
import android.service.notification.StatusBarNotification
import android.text.Spanned
import android.text.style.StyleSpan
import de.robv.android.xposed.*
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.mikeyphw.autonexus.autonotification.*
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Stage
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Field
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Shape
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Input
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Outcome
import com.joaomgcd.common8.NotificationInfo
import com.joaomgcd.common.tasker.PreferenceActivitySingle
import com.joaomgcd.common.tasker.IntentTaskerPlugin
import com.joaomgcd.autonotification.activity.ActivityConfigNotify
import com.joaomgcd.autonotification.service.ServiceNotificationIntercept
import java.io.File
import java.lang.reflect.Method

/** Real production callback logic with simulated platform boundaries, not physical acceptance. */
fun main(args: Array<String>) {
    if (args.contentEquals(arrayOf("model"))) {
        val event = AnTrace.Event(100, 12, 15, 1, 1, Stage.HTML, Outcome.RETURNED, Field.HTML, Shape.SPANNED, 9, Input.MARKUP)
        check(AnTrace.parse("LSPosed marker " + event.line()) == event)
        check(listOf(event.copy(mask=512),event.copy(shape=Shape.PLAIN),event.copy(group=0),event.copy(field=Field.TITLE),event.copy(outcome=Outcome.OBSERVED),event.copy(instance=16)).all { AnTrace.parse(it.line()) == null })
        check(AnTrace.parse(event.line()+" secret=private") == null)
        check(AnTrace.parse(event.line().replace("schema=1","schema=2")) == null)
        check(AnTrace.parse("x".repeat(AnTrace.MAX_LINE)+event.line()) == null)
        val report = AnTrace.review(sequenceOf("private value",event.line(),event.line(),event.line()+" secret=123"),true)
        check(report.events.size==1 && report.rejected==2 && report.incomplete)
        check(!report.report().contains("private value") && !report.report().contains("secret=123"))
        check(AnTrace.review(generateSequence { "ignored" }.take(AnTrace.MAX_LINES+1)).incomplete)
        check(AnTrace.review(sequenceOf(event.copy(seq=2).line())).incomplete)
        check(!AnTrace.review(sequenceOf(event.copy(seq=2).line(),event.line())).incomplete)
        check(!AnTrace.review(sequenceOf(event.line())).incomplete && AnTrace.review(emptySequence()).incomplete)
        val terminal = AnTrace.Event(100,12,16,AnTrace.MAX_EVENTS+1,0,Stage.LIMIT,Outcome.UNKNOWN)
        check(AnTrace.review(sequenceOf(terminal.line())).incomplete && AnTrace.parse(terminal.copy(seq=1).line())==null)
        check(AnTrace.input(true,"<b>fixture</b>")==Input.MARKUP && AnTrace.input(false,"<b>fixture</b>")==Input.DISABLED)
        check(AnTrace.input(true,"fixture")==Input.PLAIN && AnTrace.input(true,"x".repeat(AnTrace.MAX_TEXT+1))==Input.OVERSIZE && AnTrace.input(true,null)==Input.UNKNOWN)
        val budget=AnTrace.Budget(512); val values=java.util.Collections.synchronizedList(mutableListOf<Int>())
        val workers=List(8){Thread{repeat(200){budget.next()?.let(values::add)}}};workers.forEach{it.start()};workers.forEach{it.join()}
        check(values.sorted()==(1..512).toList() && budget.exhausted() && budget.next()==null)
        println("AN_F0_MODEL_PASS closed-schema-bounds-privacy-concurrency")
        return
    }
    val target = AnIdentity.target
    val apk = File(args[0]); val cert = File(args[1]).readBytes(); val mode = args[2]
    val manager = object : PackageManager() {
        override fun getPackageInfo(p: String, f: Int): PackageInfo = PackageInfo(target.pkg,
            if (mode == "wrong-version") "4.3.15" else target.name, target.code, target.code.toInt(),
            SigningInfo(arrayOf(Signature(if (mode == "wrong-cert") byteArrayOf(0) else cert))), null,
            ApplicationInfo(100, apk.path, if (mode == "split") arrayOf("split.apk") else null), 1)
    }
    val ctx = object : Context() { override val packageName = target.pkg; override val packageManager = manager }
    val loader = AnQualificationMarker::class.java.classLoader
    AnHooks.arm(XC_LoadPackage.LoadPackageParam("foreign.package", "foreign.package", loader))
    AnHooks.arm(XC_LoadPackage.LoadPackageParam(target.pkg, target.pkg + ":other", loader))
    check(XposedBridge.hooks.isEmpty())
    val brokenLoader = object : ClassLoader(loader) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (name == "com.joaomgcd.common8.NotificationInfo") throw ClassNotFoundException(name)
            return super.loadClass(name, resolve)
        }
    }
    if (mode == "rollback") XposedBridge.failAt = 5
    val load = XC_LoadPackage.LoadPackageParam(target.pkg, target.pkg, if (mode == "missing-abi") brokenLoader else loader)
    AnHooks.arm(load); AnHooks.arm(load)
    check(XposedBridge.hooks.size == 1)
    val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
    val contextArg = XC_MethodHook.MethodHookParam(Application(), arrayOf(ctx))
    XposedBridge.hooks.getValue(attach).afterHookedMethod(contextArg)
    XposedBridge.hooks.getValue(attach).afterHookedMethod(contextArg)
    val deadline = System.nanoTime() + 10_000_000_000L
    while (XposedBridge.logs.isEmpty() && System.nanoTime() < deadline) Thread.sleep(10)
    check(XposedBridge.logs.isNotEmpty())
    val ready = AnTrace.parse(XposedBridge.logs.single()) ?: error("not a closed record")
    when (mode) {
        "wrong-version", "wrong-cert", "split", "wrong-bytes" -> {
            check(ready.stage == Stage.INCOMPATIBLE && XposedBridge.hooks.size == 1)
            println("AN_F0_HOOK_PASS $mode"); return
        }
        "rollback", "missing-abi" -> {
            check(ready.stage == Stage.UNAVAILABLE && XposedBridge.hooks.size == 1)
            println("AN_F0_HOOK_PASS $mode"); return
        }
    }
    check(mode == "supported" && ready.stage == Stage.READY && XposedBridge.hooks.size == 17)
    fun before(method: Method, instance: Any?, vararg values: Any?): XC_MethodHook.MethodHookParam =
        XC_MethodHook.MethodHookParam(instance, arrayOf(*values)).also { XposedBridge.hooks.getValue(method).beforeHookedMethod(it) }
    fun after(method: Method, p: XC_MethodHook.MethodHookParam) = XposedBridge.hooks.getValue(method).afterHookedMethod(p)
    fun run(method: Method, instance: Any?, result: Any?, vararg values: Any?) {
        val p = before(method, instance, *values); p.result = result; after(method, p)
        check(p.result === result && p.throwable == null && p.args.contentEquals(values))
    }
    fun records() = XposedBridge.logs.map { AnTrace.parse(it) ?: error("malformed log") }
    val info = NotificationInfo()
    val bool = Boolean::class.javaPrimitiveType!!; val int = Int::class.javaPrimitiveType!!
    val q = info.javaClass.getDeclaredMethod("Q", bool)
    val k = info.javaClass.getDeclaredMethod("K", int, Notification::class.java, bool)
    val html = info.javaClass.getDeclaredMethod("html", bool, String::class.java)
    val title = Notification.Builder::class.java.getDeclaredMethod("setContentTitle", CharSequence::class.java)
    val body = Notification.Builder::class.java.getDeclaredMethod("setContentText", CharSequence::class.java)
    val builder = Notification.Builder()
    val styled = object : Spanned {
        override val length = 9
        override fun get(index: Int): Char = error("content read")
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = error("content read")
        override fun nextSpanTransition(start: Int, limit: Int, type: Class<*>?): Int = if (type == StyleSpan::class.java) length else limit
    }
    val n = Notification().apply { extras!!.putCharSequence(Notification.EXTRA_TITLE, styled); extras!!.putCharSequence(Notification.EXTRA_TEXT, "private plain text") }
    run(title, builder, builder, styled); check(records().size == 1)
    val outer = before(q, info, true)
    run(html, null, styled, true, "<b>private body</b>"); run(title, builder, builder, styled); run(body, builder, builder, "private text")
    val inner = before(q, info, false)
    run(html, null, "secret", false, "secret"); inner.result = n; after(q, inner)
    run(html, null, styled, true, "<b>secret</b>"); outer.result = n; after(q, outer)
    check(outer.result === n && outer.args[0] == true)
    val htmls = records().filter { it.stage == Stage.HTML }
    check(htmls.size == 3 && htmls[0].group == htmls[2].group && htmls[1].group != htmls[0].group)
    check(htmls[0].mask == 1 && htmls[0].input == Input.MARKUP && htmls[1].input == Input.DISABLED)
    val group = htmls[0].group
    check(records().any { it.group == group && it.stage == Stage.BUILDER_INPUT && it.field == Field.TITLE && it.mask == 1 })
    check(records().any { it.group == group && it.stage == Stage.BUILD && it.field == Field.TITLE && it.mask == 1 })
    check(records().any { it.group == group && it.stage == Stage.BUILD && it.field == Field.TEXT && it.shape == Shape.PLAIN })
    val count = records().size; run(title, builder, builder, styled); check(records().size == count)
    run(k, info, n, 7, n, true)
    check(records().filter { it.stage == Stage.POST && it.field == Field.TITLE }.map { it.outcome } == listOf(Outcome.OBSERVED, Outcome.RETURNED))
    val ex = IllegalArgumentException("private exception text")
    val thrown = before(html, null, true, "<b>secret</b>"); thrown.throwable = ex; after(html, thrown)
    check(thrown.throwable === ex && records().last().outcome == Outcome.THREW && records().last().shape == Shape.UNKNOWN)
    println("AN_F0_HOOK_PASS html-builder-extras-post-and-nesting")
    val editor = PreferenceActivitySingle::class.java
    val serialize = editor.getDeclaredMethod("getTaskerIntentFromValues")
    val finish = editor.getDeclaredMethod("setResultOkAndFinish", IntentTaskerPlugin::class.java)
    val intent = IntentTaskerPlugin(); val stock = ActivityConfigNotify()
    val beforeEditor = records().size; run(serialize, PreferenceActivitySingle(), intent); check(records().size == beforeEditor)
    run(serialize, stock, intent); run(finish, stock, null, intent)
    check(records().takeLast(2).map { it.stage } == listOf(Stage.EDITOR_SERIALIZE, Stage.EDITOR_RESULT))
    val svc = ServiceNotificationIntercept(); val service = svc.javaClass
    run(service.getDeclaredMethod("onListenerConnected"), svc, null)
    val posted = service.getDeclaredMethod("onNotificationPosted", StatusBarNotification::class.java)
    repeat(100) { run(posted, svc, null, StatusBarNotification()) }
    run(service.getDeclaredMethod("onListenerDisconnected"), svc, null)
    check(records().count { it.stage == Stage.LISTENER_POSTED } == 64 && records().last().stage == Stage.LISTENER_DISCONNECTED)
    check(XposedBridge.logs.none { it.contains("private") || it.contains("secret") })
    println("AN_F0_HOOK_PASS editor-listener-redaction-and-sampling")
    repeat(700) { run(html, null, styled, true, "<b>secret</b>") }
    val rs = records()
    check(rs.size == AnTrace.MAX_EVENTS + 1 && rs.last().stage == Stage.LIMIT && rs.map { it.seq }.toSet().size == rs.size)
    check(AnTrace.review(XposedBridge.logs.asSequence()).incomplete)
    println("AN_F0_HOOK_PASS saturation-and-original-results")
}
private object AnQualificationMarker
