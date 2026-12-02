"""Actual production AI-F0 observer, exact APK identity, isolated JVM boundaries."""
import argparse
import subprocess
import tempfile
from pathlib import Path
from ai_apk_evidence import inspect
from an_hook_fixture import APP, XPOSED, certificate
from host_hook_fixture import STUBS
from ai_editor_fixture_stubs import UI


def fixture_classes(baseline):
    out={}
    def add(pkg,name,body,parent=''):
        out[pkg.replace('.','/')+'/'+name+'.java']=f'package {pkg}; public class {name}{" extends "+parent if parent else ""} {{ {body} }}\n'
    common='com.joaomgcd.common.tasker';ai='com.joaomgcd.autoinput';result=common+'.ActionFireResult'
    add(common,'ActionFireResult','public boolean success; public boolean cancelled; public String errorMessage="SECRET_NOT_LOGGED";')
    add(common,'IntentTaskerPlugin','public final String value="SECRET_NOT_LOGGED";')
    add(common,'PreferenceActivitySingle','public final IntentTaskerPlugin original=new IntentTaskerPlugin(); protected IntentTaskerPlugin getTaskerIntentFromValues(){return original;} private void setResultOkAndFinish(IntentTaskerPlugin p){if(p!=original) throw new IllegalStateException();} protected void cancelAndFinish(){} public boolean finishWithTaskerIntent(){return true;} protected void onResume(){} protected void onPause(){}','android.preference.PreferenceActivity')
    add('com.joaomgcd.common.billing','PreferenceActivitySingleInAppFullVersion','public boolean onCreateOptionsMenu(android.view.Menu m){return true;} public boolean onOptionsItemSelected(android.view.MenuItem i){return false;}',common+'.PreferenceActivitySingle')
    for c in ('BroadcastReceiverFire','BroadcastReceiverQuery'):
        add(common,c,'public void onReceive(android.content.Context c, android.content.Intent i){}');add(ai+'.broadcastreceiver',c,'',common+'.'+c)
    add(ai+'.service','BroadcastReceiverBootCompleted','public void onReceive(android.content.Context c, android.content.Intent i){}')
    add(ai+'.service','ServiceAccessibilityV2','public void onCreate(){} protected void onServiceConnected(){} public void onDestroy(){} public void onInterrupt(){} public void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent e){}')
    action=f'public {result} fire(){{return new {result}();}}'
    for c in ('IntentPerformAction','IntentUIQuery'):add(ai+'.intent',c,action)
    add(common+'.dynamic','IntentTaskerActionPluginDynamic',action)
    for c in ('IntentActionv2','IntentGestures','UnreviewedIntent'):add(ai+'.intent',c,'',common+'.dynamic.IntentTaskerActionPluginDynamic')
    for descriptor in baseline['editor_hierarchies']:
        pkg,name=descriptor[1:-1].replace('/','.').rsplit('.',1);add(pkg,name,'','com.joaomgcd.common.billing.PreferenceActivitySingleInAppFullVersion')
    for pkg,name in [('s2','k$a$a'),('s2','k$b$a'),(ai+'.util.extensionsaccessibility','d0$a')]:
        add(pkg,name,'public void onCompleted(android.accessibilityservice.GestureDescription g){} public void onCancelled(android.accessibilityservice.GestureDescription g){}','android.accessibilityservice.AccessibilityService.GestureResultCallback')
    return out


def main():
    p=argparse.ArgumentParser();p.add_argument('--apk',required=True,type=Path);p.add_argument('--output',required=True,type=Path);a=p.parse_args()
    if not __debug__:raise RuntimeError('APK signature verifier requires assertions')
    baseline=inspect(a.apk);root=Path(__file__).resolve().parents[2];src=root/'app/src/main/java/io/github/mikeyphw/autonexus'
    if a.output.exists():raise ValueError('fresh fixture output required')
    files=[src/'autoinput'/n for n in ('AiIdentity.kt','AiTrace.kt','AiNativeInspection.kt','AiHooks.kt','AiEditorCatalog.kt','AiEditorHooks.kt')]
    files += [src/'termuxtasker'/n for n in ('PinnedTargets.kt','ScopedRuntimeTrace.kt','TraceProtocol.kt','ResultLengthObservation.kt')]
    files += [src/'diagnostics/BoundedTraceInput.kt',Path(__file__).with_name('AiHookQualification.kt'),Path(__file__).with_name('AiEditorQualification.kt')]
    with tempfile.TemporaryDirectory(prefix='autonexus-ai-f0-') as td:
        tmp=Path(td);stubs={n:STUBS[n] for n in ('callbacks.kt','content.kt','db.kt','net.kt','os.kt','pm.kt')}
        stubs['os.kt']=stubs['os.kt'].replace('object Build {','object Build { val SUPPORTED_ABIS=arrayOf("arm64-v8a","armeabi-v7a");').replace('object Process {','object Process { fun is64Bit()=true;')
        stubs['app.kt']=APP;stubs['xposed.kt']=XPOSED
        stubs.update(UI)
        stubs['gesture.kt']='package android.accessibilityservice\nclass GestureDescription\nopen class AccessibilityService { open class GestureResultCallback { open fun onCompleted(g:GestureDescription){}; open fun onCancelled(g:GestureDescription){} } }\n'
        stubs['event.kt']='package android.view.accessibility\nclass AccessibilityEvent\n'
        for n,s in stubs.items():f=tmp/n;f.write_text(s);files.append(f)
        der=tmp/'cert.der';der.write_bytes(certificate(a.apk));bad=tmp/'bad.apk';data=a.apk.read_bytes();bad.write_bytes(data[:-1]+bytes([data[-1]^1]))
        subprocess.run(['kotlinc',*map(str,files),'-jvm-target','17','-include-runtime','-d',str(a.output)],check=True,timeout=180)
        java=[]
        for n,s in fixture_classes(baseline).items():f=tmp/'java'/n;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(s);java.append(f)
        classes=tmp/'classes';classes.mkdir()
        subprocess.run(['javac','-cp',str(a.output),'-d',str(classes),*map(str,java)],check=True,timeout=60)
        subprocess.run(['jar','uf',str(a.output),'-C',str(classes),'.'],check=True,timeout=30)
        subprocess.run(['java','-jar',str(a.output),'model'],check=True,timeout=30)
        for mode in ('foreign','secondary','wrong-version','wrong-cert','split','wrong-bytes','rollback-service','rollback-action','rollback-gesture','rollback-editor','rollback-editor-ui','supported'):
            subprocess.run(['java','-jar',str(a.output),str(bad if mode=='wrong-bytes' else a.apk),str(der),mode],check=True,timeout=30)
        badclass=tmp/'java/com/joaomgcd/common/tasker/ActionFireResult.java';badclass.write_text('package com.joaomgcd.common.tasker; public class ActionFireResult { public int success; public boolean cancelled; }')
        alt=tmp/'bad-abi.jar';alt.write_bytes(a.output.read_bytes())
        subprocess.run(['javac','-cp',str(a.output),'-d',str(classes),str(badclass)],check=True,timeout=30)
        subprocess.run(['jar','uf',str(alt),'-C',str(classes),'com/joaomgcd/common/tasker/ActionFireResult.class'],check=True,timeout=30)
        subprocess.run(['java','-jar',str(alt),str(a.apk),str(der),'bad-abi'],check=True,timeout=30)
    print('AI_F0_ACTUAL_HOOK_FIXTURE_PASS; ANDROID_DEVICE_NOT_TESTED')

if __name__=='__main__':main()
