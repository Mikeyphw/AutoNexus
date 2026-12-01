"""Reproduce the exact AutoInput AI-F0 observation ABI without distributing code or user data."""
import argparse
import hashlib
import json
import re
import struct
import zipfile
from pathlib import Path

from an_apk_evidence import chunks, dex_methods, leb, resource_table, strings, u16, u32, xml_keys
from an_full_apk_evidence import superclass_map
from host_hook_fixture import verify

APK_SHA = '4f33f46c2a8b4ff7b4e7c54a93b0ae63fdfcc09f5b1654b185e2f6d2e4295b05'
CERT_SHA = 'f98e7d194889fdf561efc63db3db22996d0411ec198e1406315602378454c226'
APK_BYTES = 5823894
AI = 'Lcom/joaomgcd/autoinput/'
COMMON = 'Lcom/joaomgcd/common/tasker/'
RESULT = COMMON + 'ActionFireResult;'
GESTURE = 'Landroid/accessibilityservice/GestureDescription;'
RECEIVE = '->onReceive(Landroid/content/Context;Landroid/content/Intent;)V'
SERVICE = AI + 'service/ServiceAccessibilityV2;'
EDITOR = COMMON + 'PreferenceActivitySingle;'
METHODS = {
    COMMON+'BroadcastReceiverFire;'+RECEIVE: 1,
    COMMON+'BroadcastReceiverQuery;'+RECEIVE: 1,
    AI+'service/BroadcastReceiverBootCompleted;'+RECEIVE: 1,
    AI+'intent/IntentPerformAction;->fire()'+RESULT: 1,
    AI+'intent/IntentUIQuery;->fire()'+RESULT: 1,
    COMMON+'dynamic/IntentTaskerActionPluginDynamic;->fire()'+RESULT: 1,
    **{SERVICE+'->'+n+'()V': f for n,f in [('onCreate',1),('onServiceConnected',4),('onInterrupt',1),('onDestroy',1)]},
    SERVICE+'->onAccessibilityEvent(Landroid/view/accessibility/AccessibilityEvent;)V': 1,
    **{c+'->'+n+'('+GESTURE+')V': 1 for c in ('Ls2/k$a$a;','Ls2/k$b$a;',AI+'util/extensionsaccessibility/d0$a;') for n in ('onCompleted','onCancelled')},
    EDITOR+'->getTaskerIntentFromValues()'+COMMON+'IntentTaskerPlugin;': 4,
    EDITOR+'->setResultOkAndFinish('+COMMON+'IntentTaskerPlugin;)V': 2,
    EDITOR+'->cancelAndFinish()V': 4,
    EDITOR+'->finishWithTaskerIntent()Z': 1,
}


def definitions(b, dex):
    """Read declared member metadata (not arbitrary strings or method bodies)."""
    cache = {}
    def string(i):
        if i not in cache:
            _, p = leb(b,u32(b,u32(b,60)+4*i))
            cache[i] = b[p:b.index(b'\0',p)].decode('utf-8','replace')
        return cache[i]
    def typ(i): return string(u32(b,u32(b,68)+4*i))
    for i in range(u32(b,96)):
        p = u32(b,100)+32*i
        owner = typ(u32(b,p)); p = u32(b,p+24)
        if not p: continue
        sizes = []
        for _ in range(4):
            c,p = leb(b,p); sizes.append(c)
        for count in sizes[:2]:
            idx = 0
            for _ in range(count):
                delta,p = leb(b,p); idx += delta; flags,p = leb(b,p)
                if owner != RESULT: continue
                o,t,k = struct.unpack_from('<HHI',b,u32(b,84)+idx*8)
                yield {'kind':'field','owner':typ(o),'name':string(k),'type':typ(t),'flags':flags,'dex':dex}
        for count in sizes[2:]:
            idx = 0
            for _ in range(count):
                delta,p = leb(b,p); idx += delta; flags,p = leb(b,p); code,p = leb(b,p)
                if not flags & 0x100 or not owner.startswith((AI,'Lnet/pocketmagic/android/eventinjector/')): continue
                o,proto,k = struct.unpack_from('<HHI',b,u32(b,92)+8*idx)
                q = u32(b,76)+12*proto; ret,args = u32(b,q+4),u32(b,q+8)
                arg = ''.join(typ(u16(b,args+4+j*2)) for j in range(u32(b,args))) if args else ''
                yield {'kind':'native','method':typ(o)+'->'+string(k)+'('+arg+')'+typ(ret),'flags':flags,'code_present':bool(code),'dex':dex}


def manifest(b):
    pool = None; rows = []
    for t,p,_,_ in chunks(b,u16(b,2),len(b)):
        if t == 1: pool = strings(b,p)
        if t != 0x102: continue
        tag = pool[u32(b,p+20)]
        if tag not in ('manifest','uses-sdk','application','activity','receiver','service'): continue
        row = {}; start = p+16+u16(b,p+24); stride,count = u16(b,p+26),u16(b,p+28)
        for i in range(count):
            a = start+i*stride; raw,typ,v = u32(b,a+8),b[a+15],u32(b,a+16)
            key = pool[u32(b,a+4)]
            if key not in ('name','process','exported','directBootAware','permission','package','versionCode','versionName','targetSdkVersion','minSdkVersion'): continue
            row[key] = pool[raw] if raw != 0xffffffff else pool[v] if typ == 3 else bool(v) if typ == 0x12 else v
        if tag in ('manifest','uses-sdk','application') or str(row.get('name','')).startswith('com.joaomgcd.autoinput.'):
            rows.append({'kind':tag,**row})
    return rows


def inspect(apk):
    if apk.stat().st_size != APK_BYTES or hashlib.sha256(apk.read_bytes()).hexdigest() != APK_SHA:
        raise ValueError('AI-F0 exact APK mismatch')
    sig = verify(apk)
    if sig['sha256'] != APK_SHA or not sig['schemes'] or any(s['certificate_sha256'] != CERT_SHA for s in sig['schemes']):
        raise ValueError('AI-F0 signing identity mismatch')
    with zipfile.ZipFile(apk) as z:
        if z.testzip() is not None: raise ValueError('AI-F0 corrupt APK')
        rows = manifest(z.read('AndroidManifest.xml'))
        m = next(r for r in rows if r['kind']=='manifest')
        if (m['package'],m['versionName'],m['versionCode']) != ('com.joaomgcd.autoinput','3.0.12',104):
            raise ValueError('AI-F0 manifest mismatch')
        if any(r.get('process') not in (None,'com.joaomgcd.autoinput') for r in rows): raise ValueError('AI-F0 additional process')
        dexes = sorted(n for n in z.namelist() if re.fullmatch(r'classes(?:\d+)?\.dex',n))
        methods=[]; members=[]; hierarchy={}; dex_pins={}
        for n in dexes:
            b = z.read(n); dex_pins[n]=hashlib.sha256(b).hexdigest()
            methods.extend(dex_methods(b,n,METHODS)); members.extend(definitions(b,n)); hierarchy.update(superclass_map(b))
        if {x['method']:x['flags'] for x in methods} != METHODS or len(methods)!=len(METHODS): raise ValueError('AI-F0 method roster mismatch')
        fields = sorted((x for x in members if x['kind']=='field' and x['name'] in ('success','cancelled')),key=lambda x:x['name'])
        if [(x['name'],x['type'],x['flags']) for x in fields] != [('cancelled','Z',1),('success','Z',1)]: raise ValueError('AI-F0 result ABI mismatch')
        editors = sorted(k for k in hierarchy if k.startswith(AI+'activity/ActivityConfig') and '$' not in k)
        chains={}
        for k in editors:
            chain=[k]
            while hierarchy.get(chain[-1]) and hierarchy[chain[-1]] not in chain:
                chain.append(hierarchy[chain[-1]])
            if EDITOR not in chain: raise ValueError('AI-F0 editor base mismatch')
            chains[k]=chain
        # Resource names may be obfuscated. Inspect the actual compiled XML roots rather than guessing paths.
        resources=resource_table(z.read('resources.arsc')); prefs={}
        for n in z.namelist():
            if not n.startswith('res/') or not n.endswith('.xml'): continue
            b=z.read(n)
            if u16(b,0)!=3: continue
            pool=None
            for t,p,_,_ in chunks(b,u16(b,2),len(b)):
                if t==1: pool=strings(b,p)
                if t==0x102:
                    if pool[u32(b,p+20)].endswith('PreferenceScreen'):
                        prefs[n]={'sha256':hashlib.sha256(b).hexdigest(),'keys':xml_keys(b,resources)}
                    break
        libraries={}
        for n in sorted(z.namelist()):
            if not re.fullmatch(r'lib/[^/]+/libautoinput\.so',n): continue
            b=z.read(n); abi=n.split('/')[1]
            expected={'arm64-v8a':(2,183),'armeabi-v7a':(1,40),'x86':(1,3),'x86_64':(2,62)}[abi]
            if b[:4]!=b'\x7fELF' or b[5]!=1 or (b[4],u16(b,18))!=expected: raise ValueError('AI-F0 ELF ABI mismatch')
            libraries[abi]={'size':len(b),'sha256':hashlib.sha256(b).hexdigest(),'elf_class':b[4],'machine':u16(b,18)}
    if len(editors)!=18 or len(prefs)!=20 or len(libraries)!=4: raise ValueError('AI-F0 incomplete editor/native inventory')
    return {'schema':'autonexus.ai-f0.apk-baseline.v1','apk_sha256':APK_SHA,'certificate_sha256':CERT_SHA,'apk_bytes':APK_BYTES,
            'manifest':rows,'dex_sha256':dex_pins,'methods':sorted(methods,key=lambda x:x['method']), 'result_fields':fields,
            'editor_hierarchies':chains,'preference_xml':prefs,'native_libraries':libraries,
            'native_declarations':sorted((x for x in members if x['kind']=='native'),key=lambda x:x['method']),
            'limits':'Static exact APK and declared code-unit hashes; no installed library loading, Tasker bundle equality, UI effect, or device acceptance inferred.'}

if __name__ == '__main__':
    p=argparse.ArgumentParser();p.add_argument('--apk',required=True,type=Path);p.add_argument('--compare',type=Path);a=p.parse_args();result=inspect(a.apk)
    if a.compare:
        if json.loads(a.compare.read_text())!=result: raise SystemExit('AI-F0 baseline differs')
        print('AI_F0_APK_BASELINE_PASS',len(result['methods']),len(result['editor_hierarchies']),len(result['preference_xml']),len(result['native_libraries']))
    else: print(json.dumps(result,indent=2,sort_keys=True))
