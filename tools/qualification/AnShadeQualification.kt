import android.app.Notification
import android.content.*
import android.content.pm.*
import android.graphics.Typeface
import android.os.*
import android.net.Uri
import android.service.notification.StatusBarNotification
import android.text.*
import android.text.style.*
import android.view.View
import android.widget.TextView
import com.android.internal.widget.ImageFloatingTextView
import com.android.systemui.statusbar.notification.row.*
import com.android.systemui.statusbar.notification.row.wrapper.*
import com.android.systemui.statusbar.notification.collection.EntryAdapter
import com.android.systemui.plugins.statusbar.StatusBarStateController
import de.robv.android.xposed.*
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.mikeyphw.autonexus.autonotification.*
import java.io.*
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val TEXT="bold italic underline strike color"
private fun rich()=SpannedString(SpannableString(TEXT).apply {
    setSpan(StyleSpan(Typeface.BOLD),0,4,33);setSpan(StyleSpan(Typeface.ITALIC),5,11,33)
    setSpan(UnderlineSpan(),12,21,33);setSpan(StrikethroughSpan(),22,28,33)
    setSpan(ForegroundColorSpan(0xffff0000.toInt()),29,34,33);setSpan(URLSpan(),0,4,33)
})
private fun waitFor(message:String, cond:()->Boolean){val start=System.nanoTime();while(!cond()){check(System.nanoTime()-start<12_000_000_000L){message};Thread.sleep(20)}}
private fun zip(vararg entries:Pair<String,String>)=ByteArrayOutputStream().also{out->ZipOutputStream(out).use{z->for((name,value)in entries){z.putNextEntry(ZipEntry(name));z.write(value.toByteArray());z.closeEntry()}}}.toByteArray()
private fun models(vector:String,evidence:String?,hf02:String?){
    val source=rich();val result=AnSpanRestore.restore(source,TEXT,0xff000000.toInt())?:error("No restore")
    val styled=result.text as Spanned
    check(styled.toString()==TEXT && result.restoredMask==15)
    check(styled.getSpans(0,TEXT.length,URLSpan::class.java).isEmpty())
    check(styled.getSpans(0,TEXT.length,StyleSpan::class.java).map{it.style}.toSet()==setOf(1,2))
    check(AnSpanRestore.restore(source,styled,0xff000000.toInt())==null)
    check(AnSpanRestore.restore(source,"different",0xff000000.toInt())==null)
    check(AnSpanRestore.restore(source,TEXT,null)!!.restoredMask==7)
    val color=AnSpanRestore.contrastColor(0xffff0000.toInt(),0xffffffff.toInt())!!
    check(AnSpanRestore.safeColor(color,0xffffffff.toInt())&&color!=0xffff0000.toInt())
    check(AnSpanRestore.contrastColor(0x80ff0000.toInt(),0xffffffff.toInt())==null)
    check(AnSpanRestore.plan(listOf(AnSpanRestore.Style(2,0,TEXT.length+1)),0,TEXT.length,null).isEmpty())
    check(AnSpanRestore.plan(List(129){AnSpanRestore.Style(2,0,1)},0,TEXT.length,null).isEmpty())
    val mutable = SpannableStringBuilder(source)
    val buffer = SpannableStringBuilder(TEXT)
    check(AnSpanRestore.evaluate(mutable,buffer,0xff000000.toInt()).change?.restoredMask==15)
    check(AnSpanRestore.mask(buffer)==0 && AnSpanRestore.mask(mutable)==15)
    check(AnSpanRestore.evaluate(mutable,"different",null).reason==AnTrace.Reason.TEXT_MISMATCH)
    check(AnSpanRestore.evaluate(mutable, StringBuilder(TEXT),null).reason==AnTrace.Reason.VISIBLE_TYPE)
    check(AnSpanRestore.evaluate(TEXT,buffer,null).reason==AnTrace.Reason.SOURCE_NOT_SPANNED)
    check(AnSpanRestore.evaluate(mutable,buffer,null).reason==AnTrace.Reason.COLOR_DEFERRED)
    check(AnSpanRestore.evaluate(mutable,styled,null).reason==AnTrace.Reason.ALREADY_STYLED)
    check(AnSpanRestore.evaluate(mutable,PrecomputedText(TEXT),0xff000000.toInt()).change?.restoredMask==15)
    check(AnSpanRestore.visibleRepresentation(PrecomputedText(TEXT))=="android.text.PrecomputedText")
    val crowded=SpannableStringBuilder(TEXT).apply { repeat(129){setSpan(UnderlineSpan(),0,1,33)} }
    check(AnSpanRestore.evaluate(crowded,buffer,null).reason==AnTrace.Reason.SPAN_LIMIT_OR_RANGE)
    val crowdedVisible=SpannableStringBuilder(TEXT).apply { repeat(128){setSpan(URLSpan(),0,1,33)} }
    check(AnSpanRestore.evaluate(mutable,crowdedVisible,null).reason==AnTrace.Reason.SPAN_LIMIT_OR_RANGE)
    val redOnly=SpannableStringBuilder(TEXT).apply{setSpan(ForegroundColorSpan(0xffff0000.toInt()),0,1,33)}
    check(AnSpanRestore.evaluate(redOnly,buffer,null).reason==AnTrace.Reason.COLOR_UNSAFE)
    println("AN_HTML_HF01_MUTABLE_BUFFER_PASS")
    println("AN_HTML_SPAN_MODEL_PASS")
    val e=AnTrace.Event(123,1,2,1,1,AnTrace.Stage.SYSTEM_RECEIVED,AnTrace.Outcome.OBSERVED,AnTrace.Field.TEXT,AnTrace.Shape.SPANNED,15)
    val decision=e.copy(stage=AnTrace.Stage.SHADE_SKIPPED,outcome=AnTrace.Outcome.UNKNOWN,reason=AnTrace.Reason.TEXT_MISMATCH)
    check(AnTrace.parse(decision.line())==decision && decision.line().contains("schema=2"))
    check(AnTrace.parse(decision.line().replace("schema=2","schema=1"))==null)
    check(AnTrace.parse(decision.line().replace("TEXT_MISMATCH","NONE"))==null)
    check(AnTrace.parse(e.line()+" reason=TEXT_MISMATCH")==null)
    check(!e.copy(reason=AnTrace.Reason.TEXT_MISMATCH).valid())
    check(AnTrace.parse(e.line())==e)
    val representation=e.copy(stage=AnTrace.Stage.SHADE_BEFORE, representation="android.text.PrecomputedText")
    check(AnTrace.parse(representation.line())==representation)
    check(AnTrace.parse(representation.line().replace("android.text.PrecomputedText","untrusted.Class"))==null)
    check(AnTrace.parse(representation.line().replace("SHADE_BEFORE","SYSTEM_RECEIVED"))==null)
    check(AnTrace.parse(representation.line().replace("schema=3","schema=2"))==null)
    println("AN_HTML_HF02_FRAMEWORK_AND_SCHEMA_PASS")
    println("AN_HTML_HF01_REASON_SCHEMA_PASS")
    val good=e.line();val invalid=good+" secret=private";val other=e.copy(mask=1).line()
    val archive=zip("log/verbose_a.log" to "prefix $good\n","log/modules_b.log" to good,"tombstones/x" to invalid,"../log/verbose_bad.log" to invalid)
    val report=AnEvidenceInput.review(ByteArrayInputStream(archive));check(report.events==listOf(e));check(report.duplicates==1&&report.rejected==0&&!report.incomplete)
    val conflicting=AnEvidenceInput.review(ByteArrayInputStream(zip("log/verbose_a.log" to good,"log/modules_b.log" to other)));check(conflicting.rejected==1&&conflicting.incomplete)
    val malformed=AnEvidenceInput.review(ByteArrayInputStream(zip("log/verbose_a.log" to "$good\n$invalid")));check(malformed.rejected==1&&malformed.incomplete&&!malformed.report().contains("secret"))
    check(AnEvidenceInput.review(ByteArrayInputStream(zip("log/verbose_a.log" to "x".repeat(5000)+good))).incomplete)
    check(AnEvidenceInput.review(ByteArrayInputStream(archive.copyOf(24))).incomplete)
    check(AnEvidenceInput.review(ByteArrayInputStream(zip(*Array(257){"skip/$it" to ""}))).incomplete)
    check(AnEvidenceInput.review(ByteArrayInputStream(zip("log/verbose_a.log" to "x".repeat(8*1024*1024+1)))).incomplete)
    check(AnEvidenceInput.review(ByteArrayInputStream((good+"\n"+good).toByteArray())).rejected==1)
    val actual=File(vector).inputStream().use(AnEvidenceInput::review)
    println("AN_HTML_VECTOR_ACTUAL accepted=${actual.events.size} duplicates=${actual.duplicates} rejected=${actual.rejected} incomplete=${actual.incomplete}")
    check(actual.events.size==67 && actual.duplicates>=67 && actual.events.any{it.stage==AnTrace.Stage.POST&&it.mask==11})
    println("AN_HTML_ARCHIVE_MODEL_PASS")
    if(hf02!=null) {
        val report=File(hf02).inputStream().use(AnEvidenceInput::review)
        check(report.events.size==260 && report.rejected==0 && !report.incomplete)
        check(report.events.filter{it.reason==AnTrace.Reason.VISIBLE_TYPE}.map{it.field}.toSet()==setOf(AnTrace.Field.TEXT,AnTrace.Field.BIG_TEXT))
        check(report.events.none{it.stage==AnTrace.Stage.SHADE_AFTER})
        println("AN_HTML_HF02_OWNER_EVIDENCE_PASS 260 VISIBLE_TYPE")
    }
    if(evidence!=null) {
        val report=File(evidence).inputStream().use(AnEvidenceInput::review)
        check(report.events.size==212 && report.rejected==0 && report.duplicates==0 && !report.incomplete)
        check(report.events.count{it.stage==AnTrace.Stage.SYSTEM_RECEIVED&&it.mask==11&&it.field in setOf(AnTrace.Field.TEXT,AnTrace.Field.BIG_TEXT)}==6)
        check(report.events.count{it.stage==AnTrace.Stage.SHADE_BEFORE&&it.mask==0}==12)
        check(report.events.count{it.stage==AnTrace.Stage.SHADE_SKIPPED}==8)
        check(report.events.none{it.stage==AnTrace.Stage.SHADE_AFTER})
        println("AN_HTML_HF01_OWNER_EVIDENCE_PASS 212 6 12 8 0")
    }
}
fun main(args:Array<String>){
    if(args[0]=="model"){models(args[1],args.getOrNull(2),args.getOrNull(3));return}
    val mode=args[0];val system=AnSystemIdentity.target;val plugin=AnIdentity.target
    var callerPackages=arrayOf(system.pkg);var systemCert=File(args[2]).readBytes();val pluginCert=File(args[4]).readBytes()
    val pm=object:PackageManager(){
        override fun getPackageInfo(p:String,f:Int):PackageInfo{
            val t=if(p==system.pkg)system else if(p==plugin.pkg)plugin else error("Unknown")
            val cert=if(t==system)systemCert else pluginCert;val path=if(t==system)args[1] else args[3]
            return PackageInfo(t.pkg,t.name,t.code,t.code.toInt(),SigningInfo(arrayOf(Signature(cert))),null,ApplicationInfo(if(t==system)200 else 300,path),1)
        }
        override fun getPackagesForUid(uid:Int)=callerPackages
        override fun resolveContentProvider(a:String,f:Int)=ProviderInfo(if(mode=="spoof-provider")"other" else AnRestoreSettings.MODULE,true)
    }
    val module=object:Context(){override val packageManager=pm;override val packageName=AnRestoreSettings.MODULE}
    val provider=AnRestoreSettingsProvider().apply{context=module;callingPackage=system.pkg};Binder.uid=200
    check(AnRestoreSettings.read(module)==false);check(AnRestoreSettings.decode(provider.call(AnRestoreSettings.METHOD,null,null))==false)
    fun deny(block:()->Any?){check(runCatching(block).exceptionOrNull() is SecurityException)}
    deny{provider.call("wrong",null,null)};deny{provider.call(AnRestoreSettings.METHOD,"arg",null)};deny{provider.call(AnRestoreSettings.METHOD,null,Bundle())}
    callerPackages=arrayOf(system.pkg,"other");deny{provider.call(AnRestoreSettings.METHOD,null,null)};callerPackages=arrayOf(system.pkg)
    provider.callingPackage="other";deny{provider.call(AnRestoreSettings.METHOD,null,null)};provider.callingPackage=system.pkg
    Binder.uid=300;deny{provider.call(AnRestoreSettings.METHOD,null,null)};Binder.uid=200
    deny{provider.insert(Uri.parse("content://x"),null)};deny{provider.update(Uri.parse("content://x"),null,null,null)};deny{provider.delete(Uri.parse("content://x"),null,null)};deny{provider.query(Uri.parse("content://x"),null,null,null,null)}
    check(AnRestoreSettings.write(module,mode!="disabled"))
    val resolver=object:ContentResolver(){override fun call(u:Uri,m:String,a:String?,b:Bundle?):Bundle?{if(mode=="provider-error")error("unavailable");return provider.call(m,a,b)}}
    val ctx=object:Context(){override val packageManager=pm;override val packageName=system.pkg;override val contentResolver=resolver}
    if(mode=="wrong-cert")systemCert=byteArrayOf(1);if(mode=="wrong-build")Build.ID="wrong"
    val loader=if(mode=="missing-abi")object:ClassLoader(AnShadeHooks.javaClass.classLoader){override fun loadClass(name:String):Class<*>{if(name.endsWith("NotificationContentView"))throw ClassNotFoundException(name);return super.loadClass(name)}}else AnShadeHooks.javaClass.classLoader
    AnShadeHooks.arm(XC_LoadPackage.LoadPackageParam(system.pkg,system.pkg,loader))
    if(mode=="wrong-build"){check(XposedBridge.logs.any{it.contains("SHADE_UNAVAILABLE")});check(XposedBridge.hooks.isEmpty());println("AN_HTML_HOOK_PASS $mode");return}
    val attach=android.app.Application::class.java.getDeclaredMethod("attach",Context::class.java)
    XposedBridge.hooks[attach]!!.afterHookedMethod(XC_MethodHook.MethodHookParam(android.app.Application(),arrayOf(ctx)))
    waitFor("attest"){XposedBridge.logs.any{it.contains("SHADE_READY")||it.contains("SHADE_UNAVAILABLE")}}
    val update=NotificationContentView::class.java.getDeclaredMethod("onNotificationUpdated\$1")
    if(mode in setOf("wrong-cert","wrong-bytes","missing-abi")){check(!XposedBridge.hooks.containsKey(update));check(XposedBridge.logs.any{it.contains("SHADE_UNAVAILABLE")});println("AN_HTML_HOOK_PASS $mode");return}
    val hook=XposedBridge.hooks[update]?:error("hook missing")
    val permitField=AnShadeHooks.javaClass.getDeclaredField("permit").apply{isAccessible=true};waitFor("permit"){permitField.get(AnShadeHooks)!=null}
    fun row(pkg:String=plugin.pkg,uid:Int=300,source:CharSequence=rich(),visible:CharSequence=TEXT):Pair<ExpandableNotificationRow,NotificationContentView>{
        val n=Notification();n.extras!!.putCharSequence(Notification.EXTRA_TITLE,"Title");n.extras!!.putCharSequence(Notification.EXTRA_TEXT,source);n.extras!!.putCharSequence(Notification.EXTRA_BIG_TEXT,source)
        val sbn=StatusBarNotification(pkg,uid,UserHandle(0),n);val r=ExpandableNotificationRow();val c=NotificationContentView();r.mPrivateLayout=c;r.mPublicLayout=NotificationContentView();r.mEntryAdapter=EntryAdapter(sbn);c.mContainingNotification=r;c.mSbn=sbn
        val root=View();val expanded=View();c.mContractedChild=root;c.mExpandedChild=expanded
        c.mContractedWrapper=NotificationTemplateViewWrapper(root).apply{mTitle=TextView("Title").apply{parent=root};mText=TextView(visible).apply{parent=root}}
        c.mExpandedWrapper=NotificationBigTextTemplateViewWrapper(expanded).apply{mTitle=TextView("Title").apply{parent=expanded};mBigtext=ImageFloatingTextView(visible).apply{parent=expanded}}
        return r to c
    }
    fun run(c:NotificationContentView){val p=XC_MethodHook.MethodHookParam(c,emptyArray());val result=Any();p.result=result;hook.afterHookedMethod(p);check(p.result===result&&!p.hasThrowable())}
    fun visible(c:NotificationContentView)=(c.mContractedWrapper as NotificationTemplateViewWrapper).mText.text
    val (_,c)=row();run(c);check(XposedBridge.logs.any{it.contains("SYSTEM_RECEIVED")&&it.contains("mask=15")});check(XposedBridge.logs.any{it.contains("SHADE_BEFORE")&&it.contains("mask=0")})
    if(mode in setOf("disabled","spoof-provider","provider-error")){check(visible(c)==TEXT);check(XposedBridge.logs.none{it.contains("SHADE_AFTER")});check(XposedBridge.logs.any{it.contains("reason=POLICY_DISABLED")});println("AN_HTML_HOOK_PASS $mode");return}
    check(visible(c).toString()==TEXT&&AnSpanRestore.mask(visible(c))==15);check(AnSpanRestore.mask((c.mExpandedWrapper as NotificationBigTextTemplateViewWrapper).mBigtext.text)==15)
    check(XposedBridge.logs.any{it.contains("SHADE_AFTER")&&it.contains("mask=15")});val before=visible(c);run(c);check(visible(c)===before)
    fun negative(setup:(ExpandableNotificationRow,NotificationContentView)->Unit){val(r,cc)=row();setup(r,cc);run(cc);check(visible(cc)==TEXT)}
    negative{r,_->r.mSensitive=true};negative{r,_->r.mSensitiveHiddenInGeneral=true};negative{r,_->r.mShowingPublic=true};negative{r,_->r.mHideSensitiveForIntrinsicHeight=true};negative{r,cc->r.mPublicLayout=cc};negative{r,_->r.mStatusBarStateController=StatusBarStateController(1)};negative{r,_->r.mIsSummaryWithChildren=true};negative{_,cc->cc.mIsChildInGroup=true};negative{r,_->r.mIsBundle=true}
    negative{r,_->r.mEntryAdapter=EntryAdapter(StatusBarNotification(plugin.pkg,300,UserHandle(0),Notification()))};negative{_,cc->cc.mSbn!!.notification.extras!!.putString("android.template","custom")};negative{_,cc->(cc.mContractedWrapper as NotificationTemplateViewWrapper).mText.parent=View()};negative{_,cc->cc.mContractedChild=View()}
    val(_,wrong)=row(pkg="other");run(wrong);check(visible(wrong)==TEXT);val(_,wrongUid)=row(uid=301);run(wrongUid);check(visible(wrongUid)==TEXT)
    val(_,mutableRow)=row(source=SpannableStringBuilder(rich()),visible=SpannableStringBuilder(TEXT));run(mutableRow)
    check(AnSpanRestore.mask(visible(mutableRow))==15)
    check(AnSpanRestore.mask((mutableRow.mExpandedWrapper as NotificationBigTextTemplateViewWrapper).mBigtext.text)==15)
    val framework=PrecomputedText(TEXT); val(_,frameworkRow)=row(visible=framework);run(frameworkRow)
    check(AnSpanRestore.mask(visible(frameworkRow))==15)
    check(AnSpanRestore.mask((frameworkRow.mExpandedWrapper as NotificationBigTextTemplateViewWrapper).mBigtext.text)==15)
    check(AnSpanRestore.mask(framework)==0 && XposedBridge.logs.any{it.contains("representation=android.text.PrecomputedText")})
    val(_,different)=row(visible="redacted");run(different);check(visible(different)=="redacted")
    check(XposedBridge.logs.any{it.contains("reason=TEXT_MISMATCH")})
    val(_,plain)=row(source=TEXT);run(plain);check(visible(plain)==TEXT)
    val(bg,cc)=row();bg.mShowNoBackground=true;run(cc);check(AnSpanRestore.mask(visible(cc))==7);check(XposedBridge.logs.any{it.contains("reason=COLOR_DEFERRED")})
    SystemClock.time+=8000;val(_,expired)=row();run(expired);check(visible(expired)==TEXT)
    check(XposedBridge.logs.none{it.contains(TEXT)||it.contains("redacted")});println("AN_HTML_HOOK_PASS supported-and-negatives")
}
