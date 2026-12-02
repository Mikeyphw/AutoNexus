"""Pin the original action-parser, registry and native preference lookup ABI."""
import argparse
import hashlib
import json
import struct
import zipfile
from pathlib import Path
from ai_editor_apk_evidence import inspect_editor
from an_apk_evidence import leb, u16, u32

AI='Lcom/joaomgcd/autoinput/'
EXT=AI+'util/extensionsaccessibility/'
A='Lcom/joaomgcd/common/A;'
D='Lcom/joaomgcd/common/D;'
METHODS={
 AI+'activity/ActivityConfigActionv2;->z()Landroid/preference/EditTextPreference;':0x11,
 D+'->i(Ljava/lang/String;)Ljava/util/List;':0x19,
 A+'->h()Ljava/lang/String;':0x11,
 A+'->i()Ljava/lang/String;':0x11,
 A+'->j()[Ljava/lang/String;':0x11,
 EXT+'r;->d()'+EXT+'L0;':0x19,
 EXT+'r;->e()'+EXT+'e1;':0x19,
 EXT+'e0;->a()Ljava/lang/String;':0x401,
 EXT+'s;->j()I':0x401,
 EXT+'s;->b()'+EXT+'f0;':0x401,
 'Lcom/joaomgcd/common/tasker/dynamic/ActivityConfigDynamic;->getInputPreference(Ljava/lang/String;Ljava/lang/Class;)Landroid/preference/Preference;':1,
}

def declared(b, dex):
    def string(i):
        _, p=leb(b,u32(b,u32(b,60)+4*i))
        return b[p:b.index(b'\0',p)].decode('utf-8','replace')
    def typ(i):return string(u32(b,u32(b,68)+4*i))
    owners={m.split('->')[0] for m in METHODS}
    for i in range(u32(b,96)):
        p=u32(b,100)+32*i
        owner=typ(u32(b,p))
        if owner not in owners:continue
        p=u32(b,p+24)
        if not p:continue
        sizes=[]
        for _ in range(4):v,p=leb(b,p);sizes.append(v)
        for count in sizes[:2]:
            for _ in range(count):_,p=leb(b,p);_,p=leb(b,p)
        for count in sizes[2:]:
            idx=0
            for _ in range(count):
                delta,p=leb(b,p);idx+=delta;flags,p=leb(b,p);code,p=leb(b,p)
                o,proto,k=struct.unpack_from('<HHI',b,u32(b,92)+idx*8)
                q=u32(b,76)+12*proto;ret,args=u32(b,q+4),u32(b,q+8)
                argv=''.join(typ(u16(b,args+4+j*2)) for j in range(u32(b,args))) if args else ''
                m=typ(o)+'->'+string(k)+'('+argv+')'+typ(ret)
                if m not in METHODS:continue
                if bool(code)==bool(flags&0x400):raise ValueError('inconsistent method code declaration')
                digest=hashlib.sha256(b[code:code+16+2*u32(b,code+12)]).hexdigest() if code else None
                yield {'method':m,'flags':flags,'dex':dex,'code_sha256':digest}

def inspect_action(apk, root):
    editor=inspect_editor(apk,root)
    with zipfile.ZipFile(apk) as z:
        rows=[r for n in z.namelist() if n.startswith('classes') and n.endswith('.dex') for r in declared(z.read(n),n)]
    if len(rows)!=len(METHODS) or {r['method']:r['flags'] for r in rows}!=METHODS:
        raise ValueError('AI-F1B action ABI differs')
    return {'schema':'autonexus.ai-f1b.action-baseline.v1','apk_sha256':editor['apk_sha256'],'methods':sorted(rows,key=lambda r:r['method']),
            'limits':'Static exact original APK declarations and code digests; no executed original action or device effect.'}

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--apk',type=Path,required=True);p.add_argument('--compare',type=Path);a=p.parse_args()
    result=inspect_action(a.apk,Path(__file__).resolve().parents[2])
    if a.compare:
        if json.loads(a.compare.read_text())!=result:raise SystemExit('AI-F1B baseline differs')
        print('AI_F1B_APK_ACTION_BASELINE_PASS',len(result['methods']))
    else:print(json.dumps(result,indent=2,sort_keys=True))
