"""Compile the actual scoped SystemUI callback against isolated platform boundaries."""
import argparse, hashlib, subprocess, tempfile
from pathlib import Path
from an_hook_fixture import EXTRA, certificate
from an_shade_apk_evidence import inventory, CERT
from an_apk_evidence import inventory as an_inventory
from host_hook_fixture import STUBS, U, Q, lp, seq

def system_cert(apk):
    b=apk.read_bytes();end=b.rfind(b'PK\x05\x06',max(0,len(b)-65557));cd=U(b,end+16);p=cd-Q(b,cd-24)
    while p<cd-24:
        n=Q(b,p);p+=8
        if U(b,p)==0x7109871a:
            signers,rest=lp(b[p+4:p+n]);signed,_=lp(list(seq(signers))[0]);_,remaining=lp(signed);certs,_=lp(remaining);der=list(seq(certs))[0]
            if rest or hashlib.sha256(der).hexdigest()!=CERT:raise ValueError('Wrong signer')
            return der
        p+=n
    raise ValueError('No v2 signer')
SPANS='''package android.text
interface Spanned:CharSequence {fun nextSpanTransition(start:Int,limit:Int,type:Class<*>?):Int;fun <T> getSpans(start:Int,end:Int,type:Class<T>):Array<T>;fun getSpanStart(s:Any):Int;fun getSpanEnd(s:Any):Int;companion object{const val SPAN_EXCLUSIVE_EXCLUSIVE=33}}
open class BaseSpanned(private val value:String):Spanned{
 data class Record(val span:Any,val start:Int,val end:Int,val flags:Int)
 protected val records=ArrayList<Record>();override val length get()=value.length;override fun get(index:Int)=value[index];override fun subSequence(startIndex:Int,endIndex:Int)=value.subSequence(startIndex,endIndex);override fun toString()=value
 override fun nextSpanTransition(start:Int,limit:Int,type:Class<*>?):Int=records.filter{type==null||type.isInstance(it.span)}.flatMap{listOf(it.start,it.end)}.filter{it>start&&it<limit}.minOrNull()?:limit
 @Suppress("UNCHECKED_CAST") override fun <T> getSpans(start:Int,end:Int,type:Class<T>):Array<T>{val found=records.filter{it.end>start&&it.start<end&&type.isInstance(it.span)};val a=java.lang.reflect.Array.newInstance(type,found.size) as Array<T>;for((i,r)in found.withIndex())a[i]=type.cast(r.span);return a}
 override fun getSpanStart(s:Any)=records.firstOrNull{it.span===s}?.start?:-1;override fun getSpanEnd(s:Any)=records.firstOrNull{it.span===s}?.end?:-1
 fun copyFrom(value:CharSequence){if(value is BaseSpanned)records.addAll(value.records)}
}
class SpannableString(value:CharSequence):BaseSpanned(value.toString()){init{copyFrom(value)};fun setSpan(s:Any,start:Int,end:Int,flags:Int){require(start>=0&&end<=length&&start<end);records.add(Record(s,start,end,flags))}}
class SpannedString(value:CharSequence):BaseSpanned(value.toString()){init{copyFrom(value)}}
class PrecomputedText(value:CharSequence):BaseSpanned(value.toString()){init{copyFrom(value)}}
class SpannableStringBuilder(value:CharSequence):BaseSpanned(value.toString()){init{copyFrom(value)};fun setSpan(s:Any,start:Int,end:Int,flags:Int){require(start>=0&&end<=length&&start<end);records.add(Record(s,start,end,flags))}}
'''
ROW='''package com.android.systemui.statusbar.notification.row
import android.service.notification.StatusBarNotification
import android.view.View
import com.android.systemui.statusbar.notification.row.wrapper.NotificationViewWrapper
import com.android.systemui.statusbar.notification.collection.EntryAdapter
import com.android.systemui.plugins.statusbar.StatusBarStateController
open class ActivatableNotificationView:View(){@JvmField var mCurrentBackgroundTint=0xff000000.toInt();fun isBackgroundOpaque()=true}
class ExpandableNotificationRow:ActivatableNotificationView(){@JvmField var mPrivateLayout:NotificationContentView?=null;@JvmField var mPublicLayout:NotificationContentView?=null;@JvmField var mSensitive=false;@JvmField var mSensitiveHiddenInGeneral=false;@JvmField var mShowingPublic=false;@JvmField var mHideSensitiveForIntrinsicHeight=false;@JvmField var mIsSummaryWithChildren=false;@JvmField var mIsBundle=false;@JvmField var mShowNoBackground=false;@JvmField var mEntryAdapter:EntryAdapter?=null;@JvmField var mStatusBarStateController=StatusBarStateController(0);fun usesTransparentBackground()=false}
class NotificationContentView:View(){@JvmField var mSbn:StatusBarNotification?=null;@JvmField var mContainingNotification:ExpandableNotificationRow?=null;@JvmField var mIsChildInGroup=false;@JvmField var mContractedWrapper:NotificationViewWrapper?=null;@JvmField var mExpandedWrapper:NotificationViewWrapper?=null;@JvmField var mContractedChild:View?=null;@JvmField var mExpandedChild:View?=null;fun `onNotificationUpdated$1`(){} }
'''
WRAPPERS='''package com.android.systemui.statusbar.notification.row.wrapper
import android.view.View
import android.widget.TextView
import com.android.internal.widget.ImageFloatingTextView
open class NotificationViewWrapper(@JvmField val mView:View)
open class NotificationTemplateViewWrapper(root:View):NotificationViewWrapper(root){@JvmField var mText=TextView("");@JvmField var mTitle=TextView("")}
class NotificationBigTextTemplateViewWrapper(root:View):NotificationTemplateViewWrapper(root){@JvmField var mBigtext=ImageFloatingTextView("")}
'''
def main():
    p=argparse.ArgumentParser();p.add_argument('--systemui',type=Path);p.add_argument('--apk',type=Path);p.add_argument('--vector',type=Path);p.add_argument('--compile-only',action='store_true',help='Compile source and isolated stubs only; no APK identity or callback qualification');p.add_argument('--output',type=Path,required=True);p.add_argument('--evidence',type=Path);p.add_argument('--hf02-evidence',type=Path);a=p.parse_args()
    if a.hf02_evidence and not a.evidence: raise ValueError('HF02 requires historical evidence too')
    if not __debug__:raise ValueError('Assertions required')
    if a.compile_only:
        if any((a.systemui,a.apk,a.vector,a.evidence,a.hf02_evidence)):p.error('compile-only cannot accept evidence inputs')
    else:
        if not all((a.systemui,a.apk,a.vector)):p.error('full fixture requires systemui, apk and vector')
        inventory(a.systemui);an_inventory(a.apk)
    src=Path(__file__).resolve().parents[2]/'app/src/main/java/io/github/mikeyphw/autonexus'
    files=[src/'diagnostics'/'BoundedTraceInput.kt']+[src/'autonotification'/n for n in ('AnIdentity.kt','AnTrace.kt','AnEvidenceInput.kt','AnSpanRestore.kt','AnSystemIdentity.kt','AnEditorPolicy.kt','AnRestoreSettings.kt','AnShadeHooks.kt')]+[src/'termuxtasker'/n for n in ('PinnedTargets.kt','ScopedRuntimeTrace.kt','TraceProtocol.kt','ResultLengthObservation.kt')]+[Path(__file__).with_name('AnShadeQualification.kt')]
    if a.output.exists():raise ValueError('Fresh output required')
    with tempfile.TemporaryDirectory(prefix='autonexus-an-shade-') as directory:
        tmp=Path(directory);stubs={n:STUBS[n] for n in ('callbacks.kt','content.kt','db.kt','net.kt','os.kt','pm.kt')}
        stubs['os.kt']=stubs['os.kt'].replace('fun putInt(k:String,v:Int)','fun putCharSequence(k:String,v:CharSequence?){m[k]=v};fun getCharSequence(k:String)=m[k] as? CharSequence;fun putString(k:String,v:String?){m[k]=v};fun getString(k:String)=m[k] as? String;fun putInt(k:String,v:Int)').replace('object Build { object VERSION { const val SDK_INT=36 } }','object Build { var ID="BP4A.251205.006";var FINGERPRINT="POCO/rosemary_p_global/rosemary:13/TP1A.220624.014/V14.0.17.0.TFFMIXM:user/release-keys";object VERSION{const val SDK_INT=36;const val INCREMENTAL="1784975749"} }').replace('fun myPid()=123','fun myPid()=123;fun myUserHandle()=UserHandle(0)')+'\ndata class UserHandle(val id:Int)\nobject Looper{fun myLooper()=this;fun getMainLooper()=this}\n'
        stubs.update({'app.kt':EXTRA['app.kt'],'xposed.kt':EXTRA['xposed.kt'],'spanned.kt':SPANS,'styles.kt':'package android.text.style\nclass StyleSpan(val style:Int)\nclass ForegroundColorSpan(val foregroundColor:Int)\nclass UnderlineSpan\nclass StrikethroughSpan\nclass URLSpan\n','typeface.kt':'package android.graphics\nobject Typeface{const val BOLD=1;const val ITALIC=2;const val BOLD_ITALIC=3}\n','view.kt':'package android.view\nopen class View {var parent:Any?=null}\n','textview.kt':'package android.widget\nopen class TextView(var text:CharSequence):android.view.View()\n','floating.kt':'package com.android.internal.widget\nclass ImageFloatingTextView(text:CharSequence):android.widget.TextView(text)\n','sbn.kt':'package android.service.notification\nclass StatusBarNotification(val packageName:String,val uid:Int,val user:android.os.UserHandle,val notification:android.app.Notification)\n','entry.kt':'package com.android.systemui.statusbar.notification.collection\nclass EntryAdapter(private val sbn:android.service.notification.StatusBarNotification){fun getSbn()=sbn}\n','bar.kt':'package com.android.systemui.plugins.statusbar\nclass StatusBarStateController(private val state:Int){fun getState()=state}\n','row.kt':ROW,'wrappers.kt':WRAPPERS})
        for name,source in stubs.items():
            path=tmp/name;path.write_text(source);files.append(path)
        subprocess.run(['kotlinc',*map(str,files),'-jvm-target','17','-include-runtime','-d',str(a.output)],check=True,timeout=240)
        if a.compile_only:
            print('AN_HTML_COMPILE_ONLY_PASS; SIGNED_APK_AND_CALLBACKS_NOT_RUN')
            return
        sd=tmp/'system.der';sd.write_bytes(system_cert(a.systemui));ad=tmp/'plugin.der';ad.write_bytes(certificate(a.apk));bad=tmp/'bad.apk';b=a.systemui.read_bytes();bad.write_bytes(b[:-1]+bytes([b[-1]^1]))
        subprocess.run(['java','-jar',str(a.output),'model',str(a.vector),*([str(a.evidence)] if a.evidence else []),*([str(a.hf02_evidence)] if a.hf02_evidence else [])],check=True,timeout=60)
        for mode in ('wrong-build','wrong-cert','wrong-bytes','missing-abi','disabled','spoof-provider','provider-error','supported'):
            subprocess.run(['java','-jar',str(a.output),mode,str(bad if mode=='wrong-bytes' else a.systemui),str(sd),str(a.apk),str(ad)],check=True,timeout=35)
    print('AN_HTML_ACTUAL_HOOK_FIXTURE_PASS')
if __name__=='__main__':main()
