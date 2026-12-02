"""Static ABI, ownership and bounded Action Studio regression fences."""
import json
import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
AI=ROOT/'app/src/main/java/io/github/mikeyphw/autonexus/autoinput'

class ActionStudioContract(unittest.TestCase):
    def test_exact_apk_abi(self):
        a=json.loads((ROOT/'docs/AI_F1B_ACTION_BASELINE.json').read_text())
        b=json.loads((ROOT/'docs/AI_F0_APK_BASELINE.json').read_text())
        self.assertEqual(a['apk_sha256'],b['apk_sha256'])
        self.assertEqual(len(a['methods']),11)
        self.assertEqual(len({m['method'] for m in a['methods']}),11)
        self.assertEqual(sum(m['code_sha256'] is None for m in a['methods']),3)
        self.assertTrue(all((m['flags']==0x401)==(m['code_sha256'] is None) for m in a['methods']))

    def test_original_write_and_execution_boundary(self):
        s=(AI/'AiActionStudio.kt').read_text()
        self.assertEqual(s.count('original.text = candidate'),1)
        self.assertEqual(s.count('change.invoke(original, candidate)'),1)
        self.assertLess(s.index('change.invoke(original, candidate)'),s.index('original.text = candidate'))
        for fence in ('original.text == originalText','nativeField(activity, root) === original','activity.preferenceScreen !== root','owned(dialog)','verified(draft, kinds)','pending.isNotBlank()','dialog.isShowing','sameKey == 1','isSaveEnabled = false','generation++','it.classLoader === loader'):
            self.assertIn(fence,s)
        for forbidden in ('performActions(', 'dispatchGesture(', 'getRootInActiveWindow(', 'getSharedPreferences(', 'getTaskerIntentFromValues(', 'setResultOkAndFinish(', 'XposedBridge.log(', 'Runtime.getRuntime(', 'ProcessBuilder('):
            self.assertNotIn(forbidden,s)

    def test_native_target_and_parser_gate(self):
        s=(AI/'AiActionStudio.kt').read_text();d=(AI/'AiActionDraft.kt').read_text()
        for fence in ('descriptor.minimum..64','parameters[0] !in registry.targetNames','it.zip(separate)','a.same(b)','seen.size >= 256','Native parser did not confirm every step','optionLookup.invoke(activity, spec.name, type)','counts[key] != 1'):
            self.assertIn(fence,s)
        for fence in ('MAX_TEXT = 8192','MAX_STEPS = 64','MAX_STEP = 2048','MAX_UNDO = 12','if (!dirty) baseline','if (depth > 16)'):
            self.assertIn(fence,d)

    def test_editor_group_fallback(self):
        e=(AI/'AiEditorHooks.kt').read_text()
        self.assertIn('AiActionStudio.resolve(loader)',e)
        self.assertIn('actionStudio.available(a)',e)
        self.assertIn('state.dialog?.get() === current',e)
        self.assertEqual(e.count('click.invoke('),1)

if __name__=='__main__':unittest.main()
