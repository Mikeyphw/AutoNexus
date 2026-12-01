"""New editor scope, exact ABI and privacy boundary checks; runtime fixture separate."""
import json
from pathlib import Path
import re
import sqlite3
import ast
import unittest

ROOT=Path(__file__).resolve().parents[1]
AN=ROOT/'app/src/main/java/io/github/mikeyphw/autonexus/autonotification'

class AnFoundationContract(unittest.TestCase):
    def test_open_field_dispatch_is_not_nested_under_recent_visit(self):
        # Hosted Android Lint SuspiciousIndentation in PR #6 (run 46562136410).
        # Recording a recent field is optional; dispatch is a separate statement.
        ui=(AN/'AnEnhancedEditor.kt').read_text()
        body=ui.split('        fun openField(entry: Entry) {',1)[1].split('        fun field(entry: Entry)',1)[0]
        visit=next(line for line in body.splitlines() if 'drafts.visitField(entry.key)' in line)
        dispatch=next(line for line in body.splitlines() if 'if (pref is EditTextPreference && liveText().containsKey(entry.key)' in line)
        fallback=next(line for line in body.splitlines() if 'else native(entry)' in line)
        self.assertEqual(len(visit)-len(visit.lstrip()),12)
        self.assertEqual(len(dispatch)-len(dispatch.lstrip()),12)
        self.assertEqual(len(fallback)-len(fallback.lstrip()),12)
        self.assertLess(body.index(visit),body.index(dispatch))

    def test_r21_confirmed_transaction_history_is_not_discarded(self):
        model=(AN/'AnEditorModel.kt').read_text();ui=(AN/'AnEnhancedEditor.kt').read_text()
        self.assertIn('val original = if (prior != null) prior.original else change.original',model)
        self.assertIn('fun requestTransactionRestoration',model)
        self.assertIn('prior.draft != original',model)
        self.assertIn('drafts.transactionPlan()',ui)
        self.assertIn('storedLinkedText(activity, plan)?.let(plan::ready)',ui)
        self.assertIn('Restore whole transaction',ui)
        self.assertIn('MAGIC_TRANSACTION',(AN/'AnDraftRecovery.kt').read_text())

    def test_private_presets_are_companion_owned(self):
        store=(AN/'AnPresetStore.kt').read_text()
        self.assertIn('context.packageName == AnEditorPolicy.MODULE',store)
        self.assertIn('AtomicFile(base)',store)
        self.assertIn('readFile(base) != expected',store)
        self.assertIn('readFile(base) == next',store)
        self.assertIn('AnPresetPanel()', (AN/'AnPanel.kt').read_text())
        self.assertNotIn('AnPresetStore', (AN/'AnRestoreSettings.kt').read_text())
        for forbidden in ('ClipboardManager','setPrimaryClip','contentResolver.call','getSharedPreferences'):
            self.assertNotIn(forbidden, store+(AN/'AnPresetPanel.kt').read_text())
    def test_document_transfer_ownership_and_bounds(self):
        source=(AN/'AnPresetTransfer.kt').read_text()
        for guard in ('Intent.ACTION_OPEN_DOCUMENT','Intent.CATEGORY_OPENABLE','Intent.FLAG_GRANT_READ_URI_PERMISSION',
                      'ticket.owner.get() !== a','request != ticket.request','ticket.state != State.PICKING',
                      'nextRequest > LAST_REQUEST','uri?.scheme != "content"','worker.compareAndSet(false, true)',
                      'CodingErrorAction.REPORT','MAX_BYTES + 1 - out.size()','postDelayed(timeout, 5000)'):
            self.assertIn(guard,source)
        for forbidden in ('takePersistableUriPermission','ClipboardManager','openOutputStream','XposedBridge.log','getSharedPreferences'):
            self.assertNotIn(forbidden,source)
        hooks=(AN/'AnFullHooks.kt').read_text()
        self.assertIn('if (AnPresetTransfer.result(a, request, result,',hooks)
        self.assertIn('presetTransferHooks.install',hooks)
        self.assertIn('AnPresetTransfer.discard(activity)',(AN/'AnDraftLifecycle.kt').read_text())
    def test_user_run_fixture_observation_not_dispatch(self):
        source=(AN/'AnNativeTest.kt').read_text()
        for guard in ('skipPost != false','nativeId != f.id','!exactTitle(notification,f)','e.attempts >= LIMIT',
                      'e.attempts == 0','sbn.packageName != AnIdentity.target.pkg','sbn.id != e.fixture.androidId',
                      'e.fixture !== ticket.fixture','ticket.done','TTL = 15 * 60_000L'):
            self.assertIn(guard,source)
        for forbidden in ('PendingIntent','fire(', 'notify(', 'EXTRA_TEXT', 'XposedBridge.log'):
            self.assertNotIn(forbidden,source)
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        self.assertEqual(baseline['native_test_id_helper']['method'],'Lcom/joaomgcd/common8/NotificationInfo;->getIdInt(Ljava/lang/String;)Ljava/lang/Integer;')
        self.assertEqual(baseline['native_test_id_helper']['flags'],9)
        hooks=(AN/'AnFullHooks.kt').read_text().split('private fun installTest(',1)[1].split('private fun installHealth(',1)[0]
        self.assertIn('testHooks.install',hooks)
        observer=hooks.split('private fun installTestTag(',1)[0]
        self.assertNotIn('param.result =',observer)
        self.assertNotIn('param.args[',hooks)
        self.assertEqual(re.findall(r'\.cancel\(([^)]*)\)',source),['lease.tag, lease.fixture.androidId'])
        self.assertIn('current.postTime != postTime',source)
        self.assertIn('frame.owner !== owner',source)
        self.assertIn('timeout != null',source)
        self.assertIn('result !== lease.notification.get()',source)
        self.assertEqual(len(baseline['r21_tag_methods']),3)
    def test_typed_native_and_fixture_ownership_fences(self):
        ui=(AN/'AnEnhancedEditor.kt').read_text()
        native=(AN/'AnNativeTest.kt').read_text()
        recovery=(AN/'AnDraftRecovery.kt').read_text()
        for token in ('transaction.readySave(nativeTransactionSnapshot(activity))', 'transaction.changedKeys().all(roster::containsKey)', 'guardNativeCancel', 'AnNativeTest.canStage', 'fixtureOwner(activity, drafts)', 'nativeSaveFingerprint(activity)!=baseline', 'drafts.stageLinked('):
            self.assertIn(token,ui)
        self.assertIn('stagingOwner?.get() === owner',native)
        self.assertIn('tableResult?.get() !== owner',native)
        self.assertIn('MAGIC_NATIVE',recovery)
        self.assertNotIn('getSharedPreferences',native)

    def test_notify_composer_exact_text_roster(self):
        original=json.loads((ROOT/'docs/AN_F0_APK_BASELINE.json').read_text())['default_configuration_preferences']['config_notify']['keys']
        expected={x['key'] for x in original if x['widget']=='EditTextPreference'}
        model=(AN/'AnEditorModel.kt').read_text().split('val notifySections = linkedMapOf(',1)[1].split('    data class NativeControl',1)[0]
        groups=re.findall(r'"([^"]+)" to listOf\((.*?)\)',model,re.S)
        fields=[key for _,group in groups for key in re.findall(r'"([^"]+)"',group)]
        self.assertEqual(len(fields),78)
        self.assertEqual(set(fields),expected)
        self.assertEqual(len(groups),5)
    def test_notify_native_control_roster(self):
        original=json.loads((ROOT/'docs/AN_F0_APK_BASELINE.json').read_text())['default_configuration_preferences']['config_notify']['keys']
        expected={(x['key'],x['widget']) for x in original if x['widget'] not in ('EditTextPreference','PreferenceCategory','PreferenceScreen')}
        source=(AN/'AnEditorModel.kt').read_text().split('val notifyNativeSections = linkedMapOf(',1)[1].split('/** Exact legacy XML leaf rosters',1)[0]
        actual=[(key,widget) for widget,raw in re.findall(r'controls\("([^"\n]+)",([^)]*)\)',source,re.S) for key in re.findall(r'"([^"]+)"',raw)]
        self.assertEqual(len(actual),36)
        self.assertEqual(set(actual),expected)
    def test_standalone_buttons_roster(self):
        original=json.loads((ROOT/'docs/AN_F0_APK_BASELINE.json').read_text())['default_configuration_preferences']['config_notify_buttons']['keys']
        source=(AN/'AnEditorModel.kt').read_text()
        raw=source.split('val buttonTextFields = listOf(',1)[1].split('val buttonNativeControls',1)[0]
        self.assertEqual(re.findall(r'"([^"]+)"',raw),[x['key'] for x in original if x['widget']=='EditTextPreference'])
        raw=source.split('val buttonNativeControls =',1)[1].split('val indexedActionFields',1)[0]
        controls=[(key,widget) for widget,group in re.findall(r'controls\("([^"\n]+)",([^)]*)\)',raw,re.S) for key in re.findall(r'"([^"]+)"',group)]
        self.assertEqual(set(controls),{(x['key'],x['widget']) for x in original if x['widget']!='EditTextPreference'})
        self.assertEqual(len(controls),7)
    def test_native_result_boundary_identity(self):
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        flags={m['method'].split('->')[1].split('(')[0]:m['flags'] for m in baseline['methods']}
        self.assertEqual(flags['getTaskerIntentFromValues'],4)
        self.assertEqual(flags['setResultOkAndFinish'],2)
        lifecycle=(AN/'AnDraftLifecycle.kt').read_text()
        self.assertIn('fence.result?.get() === result',lifecycle)
        self.assertIn('fingerprint == fence.fingerprint',lifecycle)
    def test_exact_native_serializer_storage_boundary(self):
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        rows=baseline['serializer_input_methods']
        self.assertEqual(len(rows),12)
        self.assertEqual(len({m['method'] for m in rows}),12)
        self.assertEqual(sum(m['flags']==9 for m in rows),5)
        self.assertEqual(sum(m['flags']==1 for m in rows),6)
        for m in rows: self.assertRegex(m['code_sha256'],r'^[a-f0-9]{64}$')
        ui=(AN/'AnEnhancedEditor.kt').read_text()
        storage=ui.split('private fun storedLinkedText',1)[1].split('/** Guard the final native result',1)[0]
        for witness in ('PreferenceManager.getDefaultSharedPreferences(activity)','prefs.getString(entry.key, null)',
                        'prefs.getBoolean(entry.key, false)','prefs.getStringSet(entry.key, emptySet())',
                        'RingtonePreference::class.java','com.joaomgcd.systemicons.SystemIconPreference',
                        'storedLinkedText(activity, plan)?.let(plan::ready)','storedLinkedText(activity, plan)?.let(plan::unchanged)'):
            self.assertIn(witness,storage)
        for forbidden in ('.getAll()', '.edit()', '.putString(', '.commit()', '.apply()'):
            self.assertNotIn(forbidden,storage)
        self.assertIn('existing(activity)?.hasEdited()', (AN/'AnDraftLifecycle.kt').read_text())
    def test_native_linked_output_boundary(self):
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        rows=baseline['serializer_output_methods']
        self.assertEqual(len(rows),8)
        self.assertEqual(len({m['method'] for m in rows}),8)
        for m in rows: self.assertRegex(m['code_sha256'],r'^[a-f0-9]{64}$')
        ui=(AN/'AnEnhancedEditor.kt').read_text()
        output=ui.split('fun nativeResultMatchesPlan',1)[1].split('/** Guard the final native result',1)[0]
        for witness in ('getBundleExtra("com.twofortyfouram.locale.intent.extra.BUNDLE")','bundle.containsKey(key)','bundle.get(key)','value == actual','plan.witnesses'):
            self.assertIn(witness,output)
        for forbidden in ('getExtraBundle()', '.keySet()', '.putString(', '.putExtra('):
            self.assertNotIn(forbidden,output)
        self.assertIn('!nativeResultMatchesPlan(activity, result)',ui)
        self.assertIn('AnEnhancedEditor.nativeResultMatchesPlan(a, it)',(AN/'AnFullHooks.kt').read_text())
    def test_native_typed_output_boundary(self):
        ui=(AN/'AnEnhancedEditor.kt').read_text()
        output=ui.split('fun nativeOutputFingerprint',1)[1].split('/** Read only',1)[0]
        for witness in ('nativeOutputFields(activity, result)', 'identity.get() === pref', 'bundle.containsKey(key)',
                        'actual is Boolean', 'actual.javaClass == Array<String>::class.java', 'values.toSet() == expected',
                        'values.forEach(::add)', 'linked.witnesses.keys'):
            self.assertIn(witness,output)
        for forbidden in ('.getAll()', '.keySet()', '.edit()', '.putString(', '.putExtra('):
            self.assertNotIn(forbidden,output)
        hooks=(AN/'AnFullHooks.kt').read_text()
        self.assertIn('param.args.getOrNull(0)?.javaClass != saveCallback',hooks)
        self.assertIn('AnDraftLifecycle.noteNativePreference',hooks)
        self.assertIn('outputFingerprint == fence.outputFingerprint',(AN/'AnDraftLifecycle.kt').read_text())
    def test_filter_editor_rosters(self):
        original=json.loads((ROOT/'docs/AN_F0_APK_BASELINE.json').read_text())['default_configuration_preferences']
        pairs={'Intercept':'config_intercept_notification','Intercept event':'config_intercept_notification_event',
               'Actions':'config_notification_intercept_actions','Reply':'config_notification_intercept_reply',
               'Query':'config_notification_query','Toasts':'config_intercept_toast_event','Cancel':'config_cancel_notification'}
        source=(AN/'AnEditorModel.kt').read_text().split('val filterEditors = linkedMapOf(',1)[1].split('/** Exact config_notify_buttons XML leaf identities.',1)[0]
        groups=re.split(r'(?m)^        "([^"]+)" to FilterEditorSpec\(',source)
        self.assertEqual(set(groups[1::2]),set(pairs))
        for family,raw in zip(groups[1::2],groups[2::2]):
            original_fields=original[pairs[family]]['keys']
            text=re.findall(r'"([^"]+)"',raw.split('),',1)[0])
            self.assertEqual(text,[x['key'] for x in original_fields if x['widget']=='EditTextPreference'])
            actual=[(k,w) for w,rest in re.findall(r'controls\("([^"\n]+)",([^)]*)\)',raw,re.S) for k in re.findall(r'"([^"]+)"',rest)]
            expected={(x['key'],x['widget']) for x in original_fields if x['widget'] not in ('EditTextPreference','PreferenceCategory','PreferenceScreen')}
            self.assertEqual(len(actual),len(expected)); self.assertEqual(set(actual),expected)
    def test_opt_in_and_exact_process(self):
        hooks=(AN/'AnFullHooks.kt').read_text()
        self.assertIn('load.packageName != target.pkg || load.processName != target.pkg',hooks)
        self.assertIn('PinnedTargets.exact(context, target) && AnEditorPolicy.requested(context)',hooks)
        self.assertLess(hooks.index('PinnedTargets.exact(context, target)'),hooks.index('installEditor(load.classLoader)'))
        policy=(AN/'AnEditorPolicy.kt').read_text()
        self.assertIn('if (values.isEmpty()) false',policy)
        self.assertIn('owner?.packageName == MODULE && owner.exported',policy)
        provider=(AN/'AnRestoreSettings.kt').read_text()
        for guard in ('AnEditorPolicy.METHOD -> AnIdentity.target','callingPackage != target.pkg','getPackagesForUid(uid)','PinnedTargets.uid(c, target) != uid','arg != null || extras != null'):
            self.assertIn(guard,provider)
        self.assertIn('AnSystemIdentity.compatibleBuild()',provider)
    def test_recovery_opt_in_and_native_save_ownership(self):
        life=(AN/'AnDraftLifecycle.kt').read_text()
        keys=(AN/'AnDraftKeys.kt').read_text()
        codec=(AN/'AnDraftRecovery.kt').read_text()
        ui=(AN/'AnEnhancedEditor.kt').read_text()
        hooks=(AN/'AnFullHooks.kt').read_text()
        for guard in ('RecoveryStatus.OFF','if(!active) return','record.prepared?.seal(',
                      'outState.putByteArray(SEALED_KEY,bytes)','reviewRequired=true','fence.attempt !== attempt',
                      'fence.serialization !== call','fingerprint != fence.beforeFingerprint','AnDraftEnvelope.tokenValid(token)'):
            self.assertIn(guard,life)
        self.assertIn('AnDraftLifecycle.observe(application)',hooks)
        self.assertIn('installEditor(load.classLoader); AnDraftLifecycle.install(application)',hooks)
        self.assertIn('AnDraftLifecycle.refuseStartup(application)',hooks)
        self.assertIn('KeyStore.getInstance("AndroidKeyStore")',keys)
        self.assertIn('ArrayBlockingQueue(16)',keys)
        self.assertIn('AES/GCM/NoPadding',codec)
        self.assertIn('48 * 1024',codec)
        self.assertIn('cipher.updateAAD(identity(token,family))',codec)
        self.assertIn('AnDraftLifecycle.recoveryReviewRequired(activity)',ui)
        self.assertIn('Opt in to encrypted draft recovery?',ui)
        self.assertIn('Restore group and discard',ui)
        for source in (keys,codec,life):
            for forbidden in ('ObjectInputStream','ObjectOutputStream','getSharedPreferences','ClipboardManager','XposedBridge.log','openOutputStream'):
                self.assertNotIn(forbidden,source)

    def test_inherited_shade_fixture_shared_policy(self):
        source=(ROOT/'tools/qualification/an_shade_fixture.py').read_text()
        self.assertIn("'AnEditorPolicy.kt','AnRestoreSettings.kt'",source)
        self.assertIn("p.error('full fixture requires systemui, apk and vector')",source)
        self.assertIn('inventory(a.systemui);an_inventory(a.apk)',source)
        self.assertIn('AN_HTML_COMPILE_ONLY_PASS; SIGNED_APK_AND_CALLBACKS_NOT_RUN',source)
        self.assertIn('AN_HTML_ACTUAL_HOOK_FIXTURE_PASS',source)

    def test_specialized_resource_and_companion_boundaries(self):
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        model=(AN/'AnEditorModel.kt').read_text()
        resource_map=model.split('val dynamicEditorResources = mapOf(',1)[1].split('fun nativeWidgetClass',1)[0]
        ids=re.findall(r'\b213175\d{4}\b',resource_map)
        self.assertEqual(len(ids),13)
        self.assertTrue(set(ids).issubset(baseline['resource_ids']))
        ui=(AN/'AnEnhancedEditor.kt').read_text()
        for guard in ('dynamicEntry(activity, inventory, spec.resourceId)', 'now.preference !== entry.preference', 'liveDraftOwner(activity, drafts)', 'unchangedEffective(drafts, effective, baseline)'):
            self.assertIn(guard,ui)
        panel=(AN/'AnPanel.kt').read_text()
        self.assertIn('Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS',panel)
        self.assertIn('Settings.ACTION_ACCESSIBILITY_SETTINGS',panel)
        self.assertIn('authorization and connection not inferred',panel)
        self.assertNotIn('setNotificationListenerAccessGranted',panel)

    def test_foundation_and_diagnostic_hook_roster(self):
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        model=(AN/'AnEditorModel.kt').read_text()
        names=[k.split('ActivityConfig')[-1].rstrip(';') for k in baseline['component_hierarchies'] if 'ActivityConfig' in k]
        self.assertEqual(len(names),20)
        for name in names: self.assertIn('"'+name+'" to ',model)
        self.assertEqual(baseline['apk_sha256'],json.loads((ROOT/'docs/AN_F0_APK_BASELINE.json').read_text())['apk_sha256'])
        hooks=(AN/'AnFullHooks.kt').read_text();ui=(AN/'AnEnhancedEditor.kt').read_text()
        self.assertTrue(set(re.findall(r'method\(\w+, "(\w+)"', hooks)).issuperset({'finishWithTaskerIntent','doForPref','getTaskerIntentFromValues','cancelAndFinish','setResultOkAndFinish','onCreateOptionsMenu','onOptionsItemSelected','onActivityResult'}))
        self.assertTrue((AN/'AnNativeTest.kt').exists())
        self.assertIn('AnNativeTransaction',(AN/'AnEditorModel.kt').read_text())
        for label in ('Native Notify test fixture','Native Table test fixture','Native transaction ownership / review'):
            self.assertIn(label,ui)
        for label in ('Table grid designer','Button / action rows','Compose ·','Rule scope / overlap preview','Select original tile','Table layout, colors and assets'):
            self.assertIn(label,ui)
        for guard in ('method.invoke(entry.preference, entry.screen)','preference.editText.setText(draft)','drafts.linkedReadyForNativeSave(','AnDraftLifecycle.existing(activity)'):
            self.assertIn(guard,ui)
        self.assertNotIn('preference.text =',ui)
        self.assertNotIn('getTaskerIntentFromValues',ui)

if __name__=='__main__': unittest.main()
