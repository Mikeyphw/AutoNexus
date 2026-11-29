"""Compile production AN-F0 hooks against isolated platform boundaries and exact APK bytes."""
import argparse
import hashlib
import subprocess
import tempfile
from pathlib import Path

from an_apk_evidence import inventory, CERT_SHA
from host_hook_fixture import STUBS, lp, seq, U, Q

APP = '''package android.app
import android.content.Context
import android.os.Bundle
class Application { fun attach(c:Context){} }
class Notification {
    var extras:Bundle?=Bundle()
    class Builder {
        fun setContentTitle(s:CharSequence?):Builder=this
        fun setContentText(s:CharSequence?):Builder=this
        fun setSubText(s:CharSequence?):Builder=this
        fun setContentInfo(s:CharSequence?):Builder=this
    }
    class BigTextStyle {
        fun setBigContentTitle(s:CharSequence?):BigTextStyle=this
        fun bigText(s:CharSequence?):BigTextStyle=this
    }
    companion object {
        const val EXTRA_TITLE="android.title"
        const val EXTRA_TEXT="android.text"
        const val EXTRA_TITLE_BIG="android.title.big"
        const val EXTRA_BIG_TEXT="android.bigText"
        const val EXTRA_SUB_TEXT="android.subText"
        const val EXTRA_INFO_TEXT="android.infoText"
    }
}
'''
XPOSED = '''package de.robv.android.xposed
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.Collections
open class XC_MethodHook(val priority:Int=0) {
    open fun beforeHookedMethod(param:MethodHookParam){}
    open fun afterHookedMethod(param:MethodHookParam){}
    class MethodHookParam(val thisObject:Any?,val args:Array<Any?>) {
        var throwable:Throwable?=null;var result:Any?=null
        private val extras=HashMap<String,Any?>()
        fun hasThrowable()=throwable!=null
        fun setObjectExtra(k:String,v:Any?){extras[k]=v}
        fun getObjectExtra(k:String)=extras[k]
    }
    class Unhook(val method:Method){fun unhook(){XposedBridge.hooks.remove(method)}}
}
object XposedBridge {
    val hooks=ConcurrentHashMap<Method,XC_MethodHook>()
    val logs=Collections.synchronizedList(ArrayList<String>())
    val registrations=AtomicInteger();var failAt=0
    fun log(s:String){logs+=s}
    fun hookMethod(m:Method,c:XC_MethodHook):XC_MethodHook.Unhook {
        check(registrations.incrementAndGet()!=failAt){"injected hook registration failure"}
        hooks[m]=c;return XC_MethodHook.Unhook(m)
    }
}
object XposedHelpers {
    fun findAndHookMethod(owner:Class<*>,name:String,vararg a:Any?):XC_MethodHook.Unhook {
        val args=a.dropLast(1).map{it as Class<*>}.toTypedArray()
        return XposedBridge.hookMethod(owner.getDeclaredMethod(name,*args),a.last() as XC_MethodHook)
    }
}
'''
EXTRA = {
    'app.kt': APP, 'xposed.kt': XPOSED,
    'notification.kt': '''package android.service.notification
class StatusBarNotification
class NotificationListenerService {class RankingMap}
''',
    'spanned.kt': '''package android.text
interface Spanned:CharSequence { fun nextSpanTransition(start:Int,limit:Int,type:Class<*>?):Int }
''',
    'styles.kt': 'package android.text.style\n' + '\n'.join('class ' + n for n in ('StyleSpan','UnderlineSpan','StrikethroughSpan','ForegroundColorSpan','BackgroundColorSpan','RelativeSizeSpan','AbsoluteSizeSpan','TypefaceSpan','URLSpan')),
    'notificationinfo.kt': '''package com.joaomgcd.common8
import android.app.Notification
class NotificationInfo {
    private fun Q(b:Boolean):Notification=Notification()
    private fun K(i:Int,n:Notification,b:Boolean):Notification=n
    companion object {@JvmStatic fun html(b:Boolean,s:String?):CharSequence?=s}
}
''',
    'listener.kt': '''package com.joaomgcd.autonotification.service
import android.service.notification.*
class ServiceNotificationIntercept {
    fun onListenerConnected(){};fun onListenerDisconnected(){}
    fun onNotificationPosted(n:StatusBarNotification){}
    fun onNotificationRemoved(n:StatusBarNotification){}
    fun onNotificationRemoved(n:StatusBarNotification,m:NotificationListenerService.RankingMap,i:Int){}
}
''',
    'editorbase.kt': '''package com.joaomgcd.common.tasker
class IntentTaskerPlugin
open class PreferenceActivitySingle {
    protected fun getTaskerIntentFromValues():IntentTaskerPlugin=IntentTaskerPlugin()
    private fun setResultOkAndFinish(p:IntentTaskerPlugin){}
}
''',
    'editoractivity.kt': '''package com.joaomgcd.autonotification.activity
class ActivityConfigNotify:com.joaomgcd.common.tasker.PreferenceActivitySingle()
''',
}


def certificate(apk):
    b = apk.read_bytes(); end = b.rfind(b'PK\x05\x06', max(0, len(b) - 65557)); cd = U(b, end + 16)
    p = cd - Q(b, cd - 24)
    while p < cd - 24:
        n = Q(b, p); p += 8
        if U(b, p) == 0x7109871a:
            signers, rest = lp(b[p + 4:p + n]); signer = list(seq(signers))[0]
            signed, _ = lp(signer); _, remaining = lp(signed); certs, _ = lp(remaining)
            der = list(seq(certs))[0]
            if rest or hashlib.sha256(der).hexdigest() != CERT_SHA:
                raise ValueError('wrong exact certificate')
            return der
        p += n
    raise ValueError('verified v2 signer missing')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--apk', type=Path, default=__import__('os').environ.get('AUTONEXUS_AN_FIXTURE_APK'))
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.apk is None:
        parser.error("--apk or AUTONEXUS_AN_FIXTURE_APK required")
    if not __debug__:
        raise RuntimeError('assertions required for APK signature verifier')
    inventory(args.apk)
    root = Path(__file__).resolve().parents[2]
    src = root/'app/src/main/java/io/github/mikeyphw/autonexus'
    files = [src/'autonotification'/name for name in ('AnIdentity.kt','AnTrace.kt','AnHooks.kt')]
    files += [src/'termuxtasker'/name for name in ('PinnedTargets.kt','ScopedRuntimeTrace.kt','TraceProtocol.kt','ResultLengthObservation.kt')]
    files += [Path(__file__).with_name('AnHookQualification.kt')]
    if args.output.exists():
        raise ValueError('fresh output required')
    with tempfile.TemporaryDirectory(prefix='autonexus-an-f0-') as td:
        tmp = Path(td)
        stubs = {n: STUBS[n] for n in ('callbacks.kt','content.kt','db.kt','net.kt','os.kt','pm.kt')}
        stubs['os.kt'] = stubs['os.kt'].replace('fun putInt(k:String,v:Int)', 'fun putCharSequence(k:String,v:CharSequence?){m[k]=v};fun getCharSequence(k:String)=m[k] as? CharSequence;fun putInt(k:String,v:Int)')
        stubs.update(EXTRA)
        for name, text in stubs.items():
            path = tmp/name; path.write_text(text); files.append(path)
        der = tmp/'cert.der'; der.write_bytes(certificate(args.apk))
        bad = tmp/'bad.apk'; data = args.apk.read_bytes(); bad.write_bytes(data[:-1]+bytes([data[-1]^1]))
        subprocess.run(['kotlinc',*map(str,files),'-jvm-target','17','-include-runtime','-d',str(args.output)],check=True,timeout=240)
        subprocess.run(['java','-jar',str(args.output),'model'],check=True,timeout=45)
        for mode in ('wrong-version','wrong-cert','split','wrong-bytes','missing-abi','rollback','supported'):
            subprocess.run(['java','-jar',str(args.output),str(bad if mode=='wrong-bytes' else args.apk),str(der),mode],check=True,timeout=45)
    print('AN_F0_ACTUAL_HOOK_FIXTURE_PASS')

if __name__ == '__main__':
    main()
