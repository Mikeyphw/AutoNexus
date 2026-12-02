"""Exact reviewed editor inventory and native ownership regression fences."""
import json
import re
import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
AI=ROOT/'app/src/main/java/io/github/mikeyphw/autonexus/autoinput'

class AiEditorContract(unittest.TestCase):
    def test_closed_inventory(self):
        baseline=json.loads((ROOT/'docs/AI_F1A_EDITOR_BASELINE.json').read_text())
        original=json.loads((ROOT/'docs/AI_F0_APK_BASELINE.json').read_text())
        self.assertEqual(baseline['apk_sha256'],original['apk_sha256'])
        self.assertEqual(set(baseline['editor_classes']),set(original['editor_hierarchies']))
        self.assertEqual(len(baseline['fields']),48)
        self.assertEqual(len(baseline['methods']),4)
        self.assertEqual({m['flags'] for m in baseline['methods']},{1,4})
        for row in baseline['fields']:
            for path in row['compiled_xml']:
                self.assertTrue(any(x['key']==row['key'] and x['widget']==row['widget'] for x in original['preference_xml'][path]['keys']))
        self.assertFalse({x['key'] for x in baseline['fields']} & {'Password','EnableKeySurpressMode','KeyCode','ManualKeyCodes','KeyCodePress','automaticUnlockEnabled','CatpureAudio','PlaybackSpeed','config_protection_password','setings_direct_purchase_insert_key','inputdevices'})
        catalog=(AI/'AiEditorCatalog.kt').read_text()
        self.assertEqual(re.findall(r'Field\("([^"\n]+)", "([^"\n]+)", "([^"\n]+)"\)',catalog),[(x['key'],x['widget'],x['section']) for x in baseline['fields']])

    def test_attested_independent_registration(self):
        s=(AI/'AiHooks.kt').read_text()
        self.assertLess(s.index('PinnedTargets.exact(context,target)'),s.index('AiEditorHooks.install(load.classLoader)'))
        e=(AI/'AiEditorHooks.kt').read_text()
        for fence in ('it.classLoader === loader','it.modifiers == flags','types.size == 18','group.install(listOf(','reviewed = emptySet()','group.active.get()'):
            self.assertIn(fence,e)
        self.assertIn('EDITOR_UI_HOOKS',(AI/'AiTrace.kt').read_text())

    def test_original_value_and_callback_ownership(self):
        e=(AI/'AiEditorHooks.kt').read_text()
        for forbidden in ('getSharedPreferences(','.setText(','.setValue(','.setChecked(','.setValues(','getTaskerIntentFromValues','setResultOkAndFinish','cancelAndFinish','dispatchGesture','performAction','getRootInActiveWindow','XposedBridge.log','getExtras','ProcessBuilder','getText()'):
            self.assertNotIn(forbidden,e)
        self.assertEqual(e.count('click.invoke('),1)
        self.assertEqual(e.count('param.result = true'),1)
        self.assertIn('state.menu?.get()?.findItem(MENU_ID) !== item',e)
        self.assertIn('it.preference === entry.preference && it.screen === entry.screen',e)
        self.assertIn('pref.isEnabled && pref.isSelectable',e)

    def test_bounded_stale_ui(self):
        e=(AI/'AiEditorHooks.kt').read_text();c=(AI/'AiEditorCatalog.kt').read_text()
        for fence in ('WeakHashMap','WeakReference','IdentityHashMap','counts[it.field.key] == 1','state.resumed && !a.isFinishing && !a.isDestroyed','version == generation','a.preferenceScreen === root','depth > 16'):
            self.assertIn(fence,e)
        for fence in ('MAX_NODES = 256','PAGE_SIZE = 8','MAX_QUERY = 80'):
            self.assertIn(fence,c)

if __name__=='__main__':unittest.main()
