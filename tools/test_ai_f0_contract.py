"""Static source regressions for the AI-F0 observer; exact APK and JVM hooks tested separately."""
import json
import re
import unittest
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
PACKAGE=ROOT/'app/src/main/java/io/github/mikeyphw/autonexus'
AI=PACKAGE/'autoinput'

class AiFoundationContract(unittest.TestCase):
    def test_exact_identity_and_baseline(self):
        baseline=json.loads((ROOT/'docs/AI_F0_APK_BASELINE.json').read_text())
        identity=(AI/'AiIdentity.kt').read_text()
        for key in ('apk_sha256','certificate_sha256'):
            self.assertRegex(baseline[key],r'^[a-f0-9]{64}$');self.assertIn(baseline[key],identity)
        self.assertIn('5823894L',identity)
        self.assertEqual(len(baseline['methods']),21)
        self.assertEqual(len({m['method'] for m in baseline['methods']}),21)
        self.assertEqual({f['name']:f['type'] for f in baseline['result_fields']},{'success':'Z','cancelled':'Z'})
        for row in baseline['methods']:self.assertRegex(row['code_sha256'],r'^[a-f0-9]{64}$')
        self.assertEqual(len(baseline['editor_hierarchies']),18)
        for cls in baseline['editor_hierarchies']:self.assertIn('"'+cls.split('ActivityConfig')[1][:-1]+'"',identity)
        self.assertEqual(len(baseline['preference_xml']),20)
        self.assertEqual(set(baseline['native_libraries']),{'arm64-v8a','armeabi-v7a','x86','x86_64'})
        self.assertEqual(len(baseline['native_declarations']),7)
        self.assertTrue(all(not x['code_present'] for x in baseline['native_declarations']))

    def test_scope_and_attestation(self):
        s=(AI/'AiHooks.kt').read_text()
        for fence in ('load.packageName!=target.pkg || load.processName!=target.pkg','!armed.compareAndSet(false,true)',
                      'context.packageName!=target.pkg || !started.compareAndSet(false,true)','PinnedTargets.exact(context,target)',
                      'it.classLoader===loader','it.returnType==result && it.modifiers==flags','it.declaringClass===owner',
                      'set.install(specs(set))','group.active.get()'):
            self.assertIn(fence,s)
        self.assertLess(s.index('PinnedTargets.exact(context,target)'),s.index('install(load.classLoader)'))
        self.assertIn('if (domain == Domain.AUTO_INPUT) AiHooks.arm(lpparam)',(PACKAGE/'hooks/AutoNexusEntry.kt').read_text())
        for stage in ('BOOT','SERVICE','ACTION','GESTURE','EDITOR'):self.assertIn('group(Stage.'+stage+'_HOOKS)',s)

    def test_observer_does_not_read_action_payload_or_write_target(self):
        s=(AI/'AiHooks.kt').read_text();code='\n'.join(line for line in s.splitlines() if not line.lstrip().startswith('//'))
        for forbidden in ('param.result =','param.throwable =','setResult(','setThrowable(','getText(','getSource(','getKeyCode(',
                          'getPackageName(','getStringExtra(','getExtras(','getRootInActiveWindow(','getActiveWindow(',
                          'dispatchGesture(','performAction(','invokeOriginalMethod(','invoke(','sendBroadcast(','getSharedPreferences(',
                          'System.load','ProcessBuilder(','Runtime.getRuntime','android.util.Log','com.android.systemui','stringFromJNI'):
            self.assertNotIn(forbidden,code)
        self.assertEqual(code.count('param.args'),1);self.assertIn('param.args.getOrNull(0) as? Context',code)
        self.assertIn('value.javaClass!==type',code);self.assertIn('getDeclaredField(name)',code)
        self.assertIn('field("success"),field("cancelled")',code)
        self.assertEqual(code.count('XposedBridge.log('),1)
        self.assertIn('if(it<32) it+1 else it',code)

    def test_bounded_trace_parser_and_native_observation(self):
        trace=(AI/'AiTrace.kt').read_text();native=(AI/'AiNativeInspection.kt').read_text()
        for text in ('const val MAX_EVENTS = 512','const val MAX_IMPORTED = 2048','BoundedTraceInput.scan','pattern.matchEntire','conflictKeys','b.duration==b.uptime-a.uptime'):
            self.assertIn(text,trace)
        self.assertIn('stage=([A-Z0-9_]+)',trace)
        for text in ('MAX_MAP_BYTES=1024*1024','MAPPED_NAME_ONLY','Outcome.NOT_OBSERVED','Outcome.UNAVAILABLE'):
            self.assertIn(text,native)
        self.assertNotIn('System.loadLibrary(',native)
        self.assertNotIn('ProcessBuilder(',native)

    def test_companion_scope_and_export(self):
        panel=(AI/'AiPanel.kt').read_text()
        for text in ('ActivityResultContracts.OpenDocument()','ActivityResultContracts.CreateDocument("text/plain")','withContext(Dispatchers.IO)',
                     'AiTrace::review','review?.report()','PinnedTargets.exact(context,AiIdentity.target)'):
            self.assertIn(text,panel)
        self.assertNotIn('AiHooks.',panel);self.assertNotIn('ClipboardManager',panel)
        self.assertIn('AiPanel()',(PACKAGE/'MainActivity.kt').read_text())
        self.assertIn('Physical device and unchanged Tasker bundles remain separate checks.',(AI/'AiTrace.kt').read_text())

if __name__=='__main__':unittest.main()
