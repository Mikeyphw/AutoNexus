"""Exact original-APK menu and reviewed field inventory; no native code is executed."""
import argparse
import json
import re
import zipfile
from pathlib import Path
from ai_apk_evidence import inspect, dex_methods

OWNER = 'Lcom/joaomgcd/common/billing/PreferenceActivitySingleInAppFullVersion;'
BASE = 'Lcom/joaomgcd/common/tasker/PreferenceActivitySingle;'
METHODS = {
    OWNER+'->onCreateOptionsMenu(Landroid/view/Menu;)Z': 1,
    OWNER+'->onOptionsItemSelected(Landroid/view/MenuItem;)Z': 1,
    BASE+'->onPause()V': 4,
    BASE+'->onResume()V': 4,
}

def inspect_editor(apk, root):
    baseline = inspect(apk)
    if baseline != json.loads((root/'docs/AI_F0_APK_BASELINE.json').read_text()):
        raise ValueError('AI-F0 original baseline differs')
    with zipfile.ZipFile(apk) as archive:
        rows = [r for dex in baseline['dex_sha256'] for r in dex_methods(archive.read(dex),dex,METHODS)]
    if len(rows)!=len(METHODS) or {r['method']:r['flags'] for r in rows}!=METHODS:
        raise ValueError('AI-F1A menu or lifecycle ABI differs')
    if any(BASE not in chain or OWNER not in chain for chain in baseline['editor_hierarchies'].values()):
        raise ValueError('AI-F1A editor inheritance differs')
    catalog=(root/'app/src/main/java/io/github/mikeyphw/autonexus/autoinput/AiEditorCatalog.kt').read_text()
    fields=re.findall(r'Field\("([^"\n]+)", "([^"\n]+)", "([^"\n]+)"\)',catalog)
    if len(fields)!=48 or len({key for key,_,_ in fields})!=48:
        raise ValueError('AI-F1A closed field inventory differs')
    keys={}
    for path,record in baseline['preference_xml'].items():
        for field in record['keys']:
            keys.setdefault((field['key'],field['widget']),[]).append(path)
    reviewed=[]
    for key,widget,section in fields:
        if (key,widget) not in keys:
            raise ValueError('AI-F1A unknown original field/widget: '+key)
        reviewed.append({'key':key,'widget':widget,'section':section,'compiled_xml':sorted(set(keys[key,widget]))})
    return {'schema':'autonexus.ai-f1a.editor-baseline.v1','apk_sha256':baseline['apk_sha256'],
            'methods':sorted(rows,key=lambda r:r['method']),'editor_classes':sorted(baseline['editor_hierarchies']),
            'fields':reviewed,'limits':'Exact declared ABI and resource keys only. Runtime preference availability and original Save/Cancel behavior require device acceptance.'}

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--apk',type=Path,required=True);p.add_argument('--compare',type=Path);a=p.parse_args()
    result=inspect_editor(a.apk,Path(__file__).resolve().parents[2])
    if a.compare:
        if json.loads(a.compare.read_text())!=result:raise SystemExit('AI-F1A exact baseline differs')
        print('AI_F1A_APK_EDITOR_BASELINE_PASS',len(result['methods']),len(result['editor_classes']),len(result['fields']))
    else: print(json.dumps(result,indent=2,sort_keys=True))
