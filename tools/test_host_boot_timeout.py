"""Static security invariants for the reviewed boot-only adapter; behavior is separately exercised."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
BASE=ROOT/'app/src/main/java/io/github/mikeyphw/autonexus/termuxtasker'
class HostBootTimeoutContract(unittest.TestCase):
    def test_provider_checks_binder_identity_and_denies_writes(self):
        s=(BASE/'BootTimeoutSettings.kt').read_text()
        for value in ('Binder.getCallingUid()', 'callingPackage != pkg', 'getPackagesForUid(uid)?.toSet() != setOf(pkg)', 'PinnedTargets.uid(c, PinnedTargets.TASKER) != uid', 'arg != null || extras != null', 'Context.MODE_PRIVATE'):
            self.assertIn(value,s)
        for operation in ('query','insert','delete','update','getType'):
            start=s.index('override fun '+operation+'(');self.assertIn('= denied()',s[start:s.index('\n    override',start)] if '\n    override' in s[start:] else s[start:])
    def test_no_command_replay_or_framework_scope(self):
        s='\n'.join((BASE/f).read_text() for f in ('TaskerHostHooks.kt','TermuxExecutionHooks.kt','ScopedRuntimeTrace.kt','BootTimeoutSettings.kt'))
        for value in ('Runtime.getRuntime','ProcessBuilder','hookAllMethods','system_server','com.android.systemui','setResult(', 'sendBroadcast(', 'startService('):self.assertNotIn(value,s)
        self.assertIn('f.intent !== p.args.getOrNull(0)',s)
        self.assertIn('p.args[1] = plan.effectiveSeconds',s)
        self.assertIn('changed.intent.putExtra(HostTimeoutTransaction.HINTS, changed.old)',s)
    def test_exact_scope_pin_and_off_by_default(self):
        s=(BASE/'PinnedTargets.kt').read_text()
        for value in ('75a25af3cc9b7102180bf815c75a39e553ec0f86c99338577136d0800b424aae','fdd476982cd74f2f00aac12d3683b1fa260a0b2d146411b94e09d773be3a7b56','f8cd889f9987759bcaeb68b8a8ba337085b5938b97a5cd9f05a4e610d411ef5e','!app.splitSourceDirs.isNullOrEmpty()','identity(context, target) == before'):self.assertIn(value,s)
        self.assertIn('val enabled: Boolean = false',(BASE/'BootTimeoutPolicy.kt').read_text())
