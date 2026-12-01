"""New editor scope, exact ABI and privacy boundary checks; runtime fixture separate."""
import json
from pathlib import Path
import re
import sqlite3
import ast
import unittest

ROOT=Path(__file__).resolve().parents[1]
AN=ROOT/'app/src/main/java/io/github/mikeyphw/autonexus/autonotification'

class AnFullContract(unittest.TestCase):
    def test_r20_redacted_preview_is_opt_in_and_identity_bound(self):
        model=(AN/'AnDiagnosticsModel.kt').read_text()
        trace=(AN/'AnQueryFieldTrace.kt').read_text()
        hooks=(AN/'AnFullHooks.kt').read_text()
        self.assertIn('private var state = State.IDLE',model)
        self.assertIn('private var enabled = false',model)
        self.assertIn('ticket!==t',model)
        self.assertIn('out["anjson"] === f.jsonValue',trace)
        self.assertIn('if (confirmedJson != null) f.jsonValue?.let(confirmedJson)',trace)
        self.assertIn('leaveWithPreview',hooks)
        self.assertIn('MAX_NODES = 512',model)
        self.assertNotIn('SharedPreferences',model)

    def test_r20_timeline_export_is_closed_and_explicit(self):
        model=(AN/'AnDiagnosticsModel.kt').read_text();ui=(AN/'AnEnhancedEditor.kt').read_text()
        self.assertIn('schema=autonexus.an.timeline.v1',model)
        self.assertIn('if (!enabled) return null',model)
        self.assertIn('it.length <= 16384',model)
        self.assertIn('Intent.createChooser(send,',ui)
        self.assertIn('!AnDraftLifecycle.isResumed(activity)',ui)
        self.assertIn('setPositiveButton("Choose destination")',ui)
        self.assertNotIn('ClipboardManager',ui)

    def test_action_result_boundary(self):
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        self.assertEqual({f['field']:f['type'] for f in baseline['action_result_fields']},{'success':'Z','cancelled':'Z','errorCode':'Ljava/lang/String;'})
        self.assertTrue(all(f['flags']==1 for f in baseline['action_result_fields']))
        self.assertEqual(len(baseline['reply_helper_methods']),1)
        hooks=(AN/'AnFullHooks.kt').read_text().split('// Native result-only observation.',1)[1].split('val query = cls(',1)[0]
        self.assertIn('actionResultHooks.install(listOf(',hooks)
        self.assertIn('value.javaClass != result',hooks)
        self.assertNotIn('param.args',hooks)
        self.assertNotIn('errorMessage',hooks)
        self.assertNotIn('invoke(',hooks)
    def test_semantics_exact_abi_and_observation_boundaries(self):
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        self.assertEqual(len(baseline['semantic_methods']),10)
        self.assertTrue(all(re.fullmatch('[a-f0-9]{64}', m['code_sha256']) for m in baseline['semantic_methods']))
        hooks=(AN/'AnFullHooks.kt').read_text().split('private fun installNativeSemantics(',1)[1]
        self.assertNotIn('param.args',hooks)
        self.assertNotIn('invoke(',hooks)
        self.assertIn('actionCorrelationHooks.install',hooks)
        self.assertIn('querySourceHooks.install',hooks)
        self.assertIn('frame.output["anjson"] === frame.jsonResult',(AN/'AnHealth.kt').read_text())
    def test_integrated_filter_gate_and_rule_rosters(self):
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        self.assertEqual(len(baseline['filter_gate_methods']),33)
        self.assertEqual(len({m['method'] for m in baseline['filter_gate_methods']}),33)
        for m in baseline['filter_gate_methods']: self.assertRegex(m['code_sha256'],r'^[a-f0-9]{64}$')
        self.assertEqual(baseline['filter_interface_roster']['Lcom/joaomgcd/autonotification/intent/IntentNotificationQuery;'],['LF2/h;'])
        self.assertEqual(len(baseline['rule_boundary_methods']),2)
        hooks=(AN/'AnFullHooks.kt').read_text()
        self.assertIn('filterGateHooks.install(specs)',hooks)
        self.assertIn('ruleHooks.install(listOf(',hooks)
        self.assertNotIn('AnHealth.FilterKind.QUERY',hooks)
        for name in ('installFilterGates','installStoredRuleObservers'):
            self.assertIn('try { '+name+'(load.classLoader) } catch (_: Throwable) { }',hooks)
    def test_r18_exact_query_and_action_abi(self):
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        methods=baseline['r18_methods']; fields=baseline['r18_fields']
        self.assertEqual(len(methods),21)
        self.assertEqual(len({m['method'] for m in methods}),21)
        self.assertTrue(all(re.fullmatch('[a-f0-9]{64}',m['code_sha256']) for m in methods))
        self.assertEqual(len(fields),21)
        self.assertEqual(len({(f['owner'],f['field']) for f in fields}),21)
        hooks=(AN/'AnFullHooks.kt').read_text()
        for install in ('installQuerySelection','installDispatchObservation','installQueryMapping','installActionOrigins'):
            self.assertIn('try { '+install+'(load.classLoader) } catch (_: Throwable) { }',hooks)
        for mode in ('selection','dispatch','mapping','origin'):
            self.assertIn('r18-'+mode+'-rollback',(ROOT/'tools/qualification/an_foundation_fixture.py').read_text())
    def test_r19_per_field_exact_abi_and_privacy(self):
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        getters=baseline['r19_getters']; self.assertEqual(len(getters),69)
        self.assertEqual(len(baseline['r19_methods']),86)
        self.assertEqual(len({m['method'] for m in baseline['r19_methods']}),86)
        self.assertTrue(all(re.fullmatch('[a-f0-9]{64}',m['code_sha256']) for m in baseline['r19_methods']))
        self.assertEqual({f['field'] for f in baseline['r19_fields']},{'method','originalName','multiple','isJson'})
        source=(AN/'AnQueryFieldTrace.kt').read_text()
        actual={m[0]:[m[1],m[2]=='true',m[3]=='true'] for m in re.findall(r'Spec\("(\w+)", "an(\w+)", "[^"]+", (true|false), (true|false)\)',source)}
        self.assertEqual(actual,{k:v[:3] for k,v in getters.items()})
        self.assertIn('queryFieldHooks.install(specs)',(AN/'AnFullHooks.kt').read_text())
        self.assertIn('r19-field-rollback',(ROOT/'tools/qualification/an_foundation_fixture.py').read_text())
        self.assertIn('AN_R19_FIELD_MODEL_FENCES_PASS',(ROOT/'tools/qualification/AnDiagnosticsQualification.kt').read_text())
        self.assertNotIn('android.util.Log',source)
        self.assertNotIn('SharedPreferences',source)
        self.assertNotIn('ClipboardManager',source)
    def test_block_rule_sql_projection(self):
        source=(AN/'AnBlockRuleInspection.kt').read_text()
        sql=''.join(ast.literal_eval(v) for v in re.findall(r'"(?:[^"\\]|\\.)*"',source.split('internal const val PROJECTION = ',1)[1].split('    // A separate exact-key',1)[0]))
        db=sqlite3.connect(':memory:')
        try:
            db.execute('CREATE TABLE BlockFilterForDB(packageName, isBlocked, title, text, idToBlock, priority)')
            rows=[('com.example.app',1,None,None,None,None),('com.example.app',0,'secret',None,None,None),
                  ('com.example.app',None,None,None,None,3),('COM.example.app',1,None,None,None,None),
                  (None,1,None,None,None,None),(42,0,None,None,None,None)]
            db.executemany('INSERT INTO BlockFilterForDB VALUES(?,?,?,?,?,?)',rows)
            result=db.execute(sql,('com.example.app',)).fetchall()
            self.assertEqual(result,[(1,1,0),(1,0,1),(1,2,1),(2,1,0),(0,1,0),(3,0,0)])
            self.assertTrue(all(isinstance(v,int) for row in result for v in row))
            self.assertFalse(any(r[0]==1 for r in db.execute(sql,("' OR 1=1 --",)).fetchall()))
            db.executemany('INSERT INTO BlockFilterForDB VALUES(?,?,?,?,?,?)',[rows[0]]*100)
            self.assertEqual(len(db.execute(sql,('com.example.app',)).fetchall()),65)
        finally: db.close()
        exact_sql=''.join(ast.literal_eval(v) for v in re.findall(r'"(?:[^"\\]|\\.)*"',source.split('internal const val EXACT_PROJECTION = ',1)[1].split('    /** Synthetic witness only.',1)[0]))
        with sqlite3.connect(':memory:') as db:
            db.execute('CREATE TABLE BlockFilterForDB(packageName, isBlocked, title, text, idToBlock, priority)')
            db.executemany('INSERT INTO BlockFilterForDB VALUES(?,?,?,?,?,?)',[('com.unrelated.app',1,None,None,None,None)]*100)
            db.executemany('INSERT INTO BlockFilterForDB VALUES(?,?,?,?,?,?)',[('com.example.app',1,None,None,None,None),('com.example.app',0,'',None,None,None),('COM.example.app',1,None,None,None,None)])
            self.assertEqual(db.execute(exact_sql,('com.example.app',)).fetchall(),[(1,1,0),(1,0,1)])
            self.assertEqual(db.execute(exact_sql,("' OR 1=1 --",)).fetchall(),[])
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        self.assertEqual(baseline['block_db_schema']['version'],3)
        self.assertEqual(set(baseline['block_db_schema']['columns']),{'packageName','isBlocked','title','text','idToBlock','priority','simpleMode'} | {f'{field}{flag}' for field in ('title','text') for flag in ('CaseInsensitive','Exact','Invert','Regex')})
        self.assertEqual(len(baseline['block_db_methods']),5)
        for guard in ('SQLiteDatabase.OPEN_READONLY','db.isReadOnly','db.version != VERSION','arrayOf(pkg)','LIMIT 65','AnDraftLifecycle.isResumed','Status.TIMED_OUT'):
            self.assertIn(guard,source)
        for forbidden in ('getString(', 'getWritableDatabase(', 'execSQL(', 'rawQuery(PROJECTION, null', 'XposedBridge.log'):
            self.assertNotIn(forbidden,source)
    def test_stored_rule_sample_projection(self):
        source=(AN/'AnBlockRuleInspection.kt').read_text()
        sql=source.split('internal const val SAMPLE_PROJECTION = """',1)[1].split('"""',1)[0]
        schema=['packageName','isBlocked','title','text','idToBlock','priority','simpleMode']+[f'{field}{flag}' for field in ('title','text') for flag in ('CaseInsensitive','Exact','Invert','Regex')]
        with sqlite3.connect(':memory:') as db:
            db.execute('CREATE TABLE BlockFilterForDB('+','.join(schema)+')')
            def run(rule, title='Hello world', text='MESSAGE', id='42', priority='1', locale='1'):
                db.execute('DELETE FROM BlockFilterForDB')
                db.execute('INSERT INTO BlockFilterForDB VALUES('+','.join('?' for _ in schema)+')',tuple(dict(packageName='com.example.app',isBlocked=1,**rule).get(k) for k in schema))
                args=('com.example.app',title or '',str(int(title is not None)),text or '',str(int(text is not None)),id,priority,locale)
                row=db.execute(sql,args).fetchone()
                self.assertTrue(all(isinstance(v,int) for v in row))
                return row[3:]
            self.assertEqual(run({}),(3,3,3,3))
            self.assertEqual(run({'title':'Hello','text':'message','textCaseInsensitive':1,'idToBlock':'42','priority':1}),(1,1,1,1))
            self.assertEqual(run({'title':'Hello','titleExact':1,'text':'message','textInvert':1,'idToBlock':'43','priority':0}),(0,1,0,0))
            self.assertEqual(run({'title':'Hello','titleExact':1,'titleInvert':1}),(1,3,3,3))
            self.assertEqual(run({'title':'','titleInvert':1,'idToBlock':''},id='0'),(0,3,1,3))
            self.assertEqual(run({'title':'HELLO','titleExact':1,'titleInvert':1,'priority':2,'simpleMode':1}),(1,3,3,3))
            self.assertEqual(run({'title':'Hello','titleRegex':1}),(1,3,3,3))
            self.assertEqual(run({'title':'H.*','titleRegex':1,'text':'%var','idToBlock':'custom','priority':'1'}),(2,2,2,2))
            self.assertEqual(run({'title':'Hello','titleExact':3,'text':'message','textCaseInsensitive':1},locale='0'),(2,2,3,3))
            self.assertEqual(run({'title':'Hello','text':'MESSAGE','idToBlock':'42','priority':1},title=None,text=None,id='',priority=''),(2,2,2,2))
            self.assertEqual(run({'title':'Hello','text':'M'*513,'idToBlock':'2147483648','priority':2147483648}),(1,2,2,2))
            self.assertEqual(run({'title':'Hello','text':'MESSAGE'},title='He\x00llo',text='MÉSSAGE'),(2,2,3,3))
            db.executemany('INSERT INTO BlockFilterForDB(packageName,isBlocked) VALUES (?,?)',[('com.unrelated.app',1)]*100)
            self.assertEqual(len(db.execute(sql,('com.example.app','','0','','0','','','1')).fetchall()),1)
            self.assertEqual(db.execute(sql,("' OR 1=1 --",'','0','','0','','','1')).fetchall(),[])
            db.executemany('INSERT INTO BlockFilterForDB(packageName,isBlocked) VALUES (?,?)',[('com.example.app',1)]*100)
            self.assertEqual(len(db.execute(sql,('com.example.app','','0','','0','','','1')).fetchall()),65)

    def test_f1b_branch_inventory_and_scope(self):
        baseline=json.loads((ROOT/'docs/AN_FULL_APK_BASELINE.json').read_text())
        self.assertEqual(len(baseline['f1b_branch_methods']),1)
        self.assertEqual(baseline['f1b_branch_methods'][0]['flags'],2)
        self.assertEqual({f['field']:f['flags'] for f in baseline['f1b_branch_fields']},{'N':2,'n':0,'a':0,'q':0})
        hooks=(AN/'AnFullHooks.kt').read_text()
        trace=(AN/'AnQueryFieldTrace.kt').read_text()
        self.assertIn('branchHooks.install(specs)',hooks)
        self.assertIn('branchTrace.accepts(p.thisObject,name)',hooks)
        self.assertIn('c.result===value',trace)
        self.assertIn('CACHE_ORIGIN_UNKNOWN',trace)
        self.assertIn('receiver===g.view',trace)
        self.assertIn('receiver!==g.bundle',trace)
        self.assertNotIn('AnNativeTest',hooks.split('private fun installGetterBranches',1)[1].split('private fun ',1)[0])
        self.assertIn('nativeTransactionSnapshot',(AN/'AnEnhancedEditor.kt').read_text())
