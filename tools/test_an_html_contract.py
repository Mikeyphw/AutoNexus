"""AN-F1 HTML: scope, privacy, import and exact supplied ROM contract."""
import json
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
AN = ROOT / 'app/src/main/java/io/github/mikeyphw/autonexus/autonotification'
NS = '{http://schemas.android.com/apk/res/android}'


class ShadeContract(unittest.TestCase):
    def test_exact_identity_and_abi(self):
        data = json.loads((ROOT / 'docs/AN_HTML_SYSTEMUI_BASELINE.json').read_text())
        self.assertEqual(sum('field' in x for x in data['abi']), 23)
        self.assertEqual(sum('method' in x for x in data['abi']), 5)
        text = (AN / 'AnSystemIdentity.kt').read_text()
        self.assertIn('8e2d9452ca0e2473ff1574deefb610d40b94b1ecf7810a1efcb05745df720ee9', text)
        self.assertIn('3588c2294a04b91f631895d1349bba5946b731c1daf7854d063d23d0c358e52b', text)
        hook = (AN / 'AnShadeHooks.kt').read_text()
        self.assertIn('PinnedTargets.exact(context, target)', hook)
        self.assertIn('getDeclaredMethod(name)', hook)
        self.assertIn('getDeclaredField(name)', hook)
        for item in data['abi']:
            name = (item.get('method') or item['field']).split('->')[1].split('(')[0].split(':')[0]
            self.assertIn(name.replace('$', '\\$'), hook)

    def test_explicit_recommended_scope_and_boolean_provider(self):
        scope = (ROOT / 'app/src/main/res/values/arrays.xml').read_text()
        self.assertEqual(scope.count('<item>com.android.systemui</item>'), 1)
        self.assertNotIn('<item>android</item>', scope)
        self.assertNotIn('<item>system_server</item>', scope)
        manifest = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml')
        providers = [p for p in manifest.findall('.//provider') if 'AnRestoreSettingsProvider' in p.attrib[NS+'name']]
        self.assertEqual(len(providers), 1)
        self.assertEqual(providers[0].attrib[NS+'exported'], 'true')
        self.assertEqual(providers[0].attrib[NS+'grantUriPermissions'], 'false')
        p = (AN / 'AnRestoreSettings.kt').read_text()
        for guard in ('getPackagesForUid(uid)', 'callingPackage != target.pkg', 'PinnedTargets.uid(c, target) != uid', 'extras != null', 'read(context) != null', 'MODE_PRIVATE'):
            self.assertIn(guard, p)
        self.assertIn('if (p.isEmpty()) false', p)

    def test_only_identical_visible_private_shade_text(self):
        hook = (AN / 'AnShadeHooks.kt').read_text()
        for guard in ('sbn.uid != p.uid', 'sbn.user != Process.myUserHandle()', 'a.publicLayout.get(row) === content', 'a.sensitive.getBoolean(row)', 'a.hiddenHeight.getBoolean(row)', 'a.groupChild.getBoolean(content)', 'a.bundle.getBoolean(row)', 'a.getSbn.invoke(entry) !== sbn', 'a.getState.invoke(bar) != 0', 'permit !== p', 'view.text !== current', 'MAX_ERRORS = 3'):
            self.assertIn(guard, hook)
        self.assertEqual(hook.count('view.text = change.text'), 1)
        self.assertEqual(hook.count('XposedBridge.log('), 1)
        model = (AN / 'AnSpanRestore.kt').read_text()
        self.assertIn('source.toString().contentEquals(visible)', model)
        self.assertIn('value.javaClass == SpannableStringBuilder::class.java', model)
        self.assertIn('getSpans(0, value.length, Any::class.java).size <= MAX_SPANS', model)
        self.assertIn('!change.text.toString().contentEquals(view.text)', hook)
        self.assertIn('Reason.POLICY_STALE', hook)
        self.assertIn('s.javaClass != type', model)
        self.assertIn('>= 4.5', model)
        self.assertNotIn('URLSpan(', model)

    def test_archive_streaming_and_dedup(self):
        source = (AN.parent / 'diagnostics/BoundedTraceInput.kt').read_text() + (AN / 'AnEvidenceInput.kt').read_text()
        for guard in ('ZipInputStream(source)', 'ZIP_COMPRESSED_MAX', 'ZIP_EXPANDED_MAX', 'ZIP_LOG_MAX', 'ZIP_ENTRY_MAX', 'ZIP_LINE_MAX', 'Duplicate log member', 'allowExactDuplicates = scan.zip'):
            self.assertIn(guard, source)
        self.assertNotIn('FileOutputStream', source)
        self.assertNotIn('extractTo', source)
        trace = (AN / 'AnTrace.kt').read_text()
        self.assertIn('allowExactDuplicates && prior == e', trace)
        self.assertIn('else rejected++', trace)
