"""Preserve AN-F0's exact scope and observation-only boundary in the hosted gate."""
import json
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
P = 'app/src/main/java/io/github/mikeyphw/autonexus/'


def read(path):
    return (ROOT / path).read_text(encoding='utf-8')


class AnFoundationContract(unittest.TestCase):
    def test_exact_identity_and_abi_inventory(self):
        baseline = json.loads(read('docs/AN_F0_APK_BASELINE.json'))
        self.assertEqual(baseline['version_code'], 182)
        self.assertEqual(baseline['version'], '4.3.14')
        self.assertEqual(baseline['package'], 'com.joaomgcd.autonotification')
        identity = read(P+'autonotification/AnIdentity.kt')
        for key in ('apk_sha256', 'certificate_sha256'):
            self.assertRegex(baseline[key], r'^[a-f0-9]{64}$')
            self.assertIn(baseline[key], identity)
        self.assertIn('7446814L', identity)
        self.assertEqual(len(baseline['methods']), 12)
        self.assertEqual(len({m['method'] for m in baseline['methods']}), 12)
        for method in baseline['methods']:
            self.assertRegex(method['code_sha256'], r'^[a-f0-9]{64}$')
            self.assertIn(method['dex'], ('classes.dex', 'classes2.dex'))
        maps = baseline['default_configuration_preferences']
        self.assertEqual(len(maps), 19)
        self.assertEqual(len(maps['config_notify']['keys']), 124)
        self.assertEqual(len(maps['config_notify_buttons']['keys']), 28)
        for layout in maps.values():
            self.assertRegex(layout['sha256'], r'^[a-f0-9]{64}$')
            for item in layout['keys']:
                self.assertIn('key', item)
                self.assertFalse(item.get('unresolved', False))
                self.assertNotIn('value', item)

    def test_scope_attestation_before_any_runtime_observation_hooks(self):
        s = read(P+'autonotification/AnHooks.kt')
        self.assertIn('load.packageName != target.pkg || load.processName != target.pkg', s)
        self.assertIn('!armed.compareAndSet(false, true)', s)
        self.assertIn('!started.compareAndSet(false, true)', s)
        self.assertIn('PinnedTargets.exact(context, target)', s)
        self.assertLess(s.index('PinnedTargets.exact(context, target)'), s.index('install(load.classLoader)'))
        self.assertIn('hooks.install(listOf(', s)
        self.assertIn('it.returnType == result && Modifier.isStatic(it.modifiers) == static', s)
        self.assertIn('if (domain == Domain.AUTO_NOTIFICATION) AnHooks.arm(lpparam)', read(P+'hooks/AutoNexusEntry.kt'))
        self.assertIn('if (domain == Domain.TERMUX_TASKER) ReadOnlyTraceHooks.arm(lpparam)', read(P+'hooks/AutoNexusEntry.kt'))

    def test_no_target_mutations_or_private_content_logging(self):
        s = read(P+'autonotification/AnHooks.kt')
        for forbidden in ('param.setResult(', 'param.setThrowable(', 'param.result =', 'param.throwable =',
                          'invokeOriginalMethod(', '.notify(', '.cancel(', '.requestRebind(', '.sendBroadcast(',
                          'getActiveNotifications(', 'getNotification()', 'getNotification().', 'param.args[',
                          'Runtime.getRuntime', 'ProcessBuilder(', 'getSharedPreferences(', 'getSpans(',
                          'getStringExtra(', '.getExtras(', 'ClipboardManager', 'com.android.systemui'):
            # getSpans is mentioned only in the explanation of avoiding array allocation.
            code = '\n'.join(line for line in s.splitlines() if not line.lstrip().startswith('//'))
            self.assertNotIn(forbidden, code)
        self.assertEqual(s.count('XposedBridge.log('), 1)
        self.assertIn('XposedBridge.log(e.line())', s)
        self.assertIn('val group = current.get() ?: return', s)
        self.assertIn('private val listenerEvents = Budget(64)', s)
        self.assertIn('current.remove()', s)
        self.assertIn('param.thisObject?.javaClass?.name !in editorClasses', s)

    def test_import_is_explicit_bounded_and_redacted(self):
        s = read(P+'autonotification/AnPanel.kt')
        t = read(P+'autonotification/AnTrace.kt')
        self.assertIn('ActivityResultContracts.OpenDocument()', s)
        self.assertIn('ActivityResultContracts.CreateDocument("text/plain")', s)
        self.assertIn('AnEvidenceInput::review', s)
        self.assertIn('AnTrace.MAX_BYTES - total', read(P+'autonotification/AnEvidenceInput.kt'))
        self.assertIn('withContext(Dispatchers.IO)', s)
        self.assertIn('review?.report()', s)
        self.assertIn('pattern.matchEntire', t)
        self.assertIn('events.forEach { appendLine(it.line()) }', t)
        self.assertIn('const val MAX_EVENTS = 512', t)
        self.assertIn('const val MAX_BYTES = 512 * 1024', t)
        self.assertIn('const val MAX_LINES = 12000', t)
        self.assertNotIn('AnHooks.', s)  # Companion does not initialize Xposed classes.
        self.assertNotIn('ClipboardManager', s)
        self.assertIn('AnPanel()', read(P+'MainActivity.kt'))


if __name__ == '__main__':
    unittest.main()
