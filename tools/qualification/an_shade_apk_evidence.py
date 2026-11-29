"""Reproduce the exact SystemUI ABI from the owner APK. No proprietary code is distributed."""
import argparse
import hashlib
import json
import re
import struct
import zipfile
from pathlib import Path

from an_apk_evidence import chunks, leb, strings, u16, u32
from host_hook_fixture import verify

SHA = '8e2d9452ca0e2473ff1574deefb610d40b94b1ecf7810a1efcb05745df720ee9'
CERT = '3588c2294a04b91f631895d1349bba5946b731c1daf7854d063d23d0c358e52b'
SIZE = 42769359
ROW = 'Lcom/android/systemui/statusbar/notification/row/'
CONTENT = ROW + 'NotificationContentView;'
EXPAND = ROW + 'ExpandableNotificationRow;'
ACTIVE = ROW + 'ActivatableNotificationView;'
WRAP = ROW + 'wrapper/NotificationViewWrapper;'
TEMPLATE = ROW + 'wrapper/NotificationTemplateViewWrapper;'
BIG = ROW + 'wrapper/NotificationBigTextTemplateViewWrapper;'
ENTRY = 'Lcom/android/systemui/statusbar/notification/collection/EntryAdapter;'
BAR = 'Lcom/android/systemui/plugins/statusbar/StatusBarStateController;'
SBN = 'Landroid/service/notification/StatusBarNotification;'
VIEW = 'Landroid/view/View;'
TEXT = 'Landroid/widget/TextView;'
FIELDS = {CONTENT+'->mSbn:'+SBN, CONTENT+'->mContainingNotification:'+EXPAND,
          CONTENT+'->mIsChildInGroup:Z', CONTENT+'->mContractedWrapper:'+WRAP,
          CONTENT+'->mExpandedWrapper:'+WRAP, CONTENT+'->mContractedChild:'+VIEW,
          CONTENT+'->mExpandedChild:'+VIEW, EXPAND+'->mPrivateLayout:'+CONTENT,
          EXPAND+'->mPublicLayout:'+CONTENT, EXPAND+'->mEntryAdapter:'+ENTRY,
          EXPAND+'->mStatusBarStateController:'+BAR, ACTIVE+'->mCurrentBackgroundTint:I',
          WRAP+'->mView:'+VIEW, TEMPLATE+'->mTitle:'+TEXT, TEMPLATE+'->mText:'+TEXT,
          BIG+'->mBigtext:Lcom/android/internal/widget/ImageFloatingTextView;'} | {
          EXPAND+'->'+n+':Z' for n in ('mSensitive','mSensitiveHiddenInGeneral','mShowingPublic',
          'mHideSensitiveForIntrinsicHeight','mIsSummaryWithChildren','mIsBundle','mShowNoBackground')}
METHODS = {CONTENT+'->onNotificationUpdated$1()V', ENTRY+'->getSbn()'+SBN,
           BAR+'->getState()I', ACTIVE+'->isBackgroundOpaque()Z', EXPAND+'->usesTransparentBackground()Z'}


def abi(blob, name):
    if blob[:4] != b'dex\n' or u32(blob, 32) != len(blob):
        raise ValueError('Invalid DEX')
    cache = {}
    def string(i):
        if i not in cache:
            _, o = leb(blob, u32(blob, u32(blob, 60)+i*4))
            cache[i] = blob[o:blob.index(b'\0', o)].decode('utf-8', 'replace')
        return cache[i]
    def typ(i):
        return string(u32(blob, u32(blob, 68)+i*4))
    def field(i):
        owner, kind, key = struct.unpack_from('<HHI', blob, u32(blob, 84)+i*8)
        return typ(owner)+'->'+string(key)+':'+typ(kind)
    def method(i):
        owner, proto, key = struct.unpack_from('<HHI', blob, u32(blob, 92)+i*8)
        p = u32(blob, 76)+proto*12
        ret, args = u32(blob, p+4), u32(blob, p+8)
        params = ''.join(typ(u16(blob,args+4+j*2)) for j in range(u32(blob,args))) if args else ''
        return typ(owner)+'->'+string(key)+'('+params+')'+typ(ret)
    owners = {n.split('->')[0] for n in FIELDS | METHODS}
    for i in range(u32(blob, 96)):
        p = u32(blob, 100)+32*i
        if typ(u32(blob, p)) not in owners:
            continue
        p = u32(blob, p+24)
        if not p:
            continue
        counts = []
        for _ in range(4):
            count,p = leb(blob,p); counts.append(count)
        for count in counts[:2]:
            idx = 0
            for _ in range(count):
                d,p = leb(blob,p); idx += d; flags,p = leb(blob,p)
                descriptor = field(idx)
                if descriptor in FIELDS:
                    if flags & 8:
                        raise ValueError('Static field')
                    yield {'dex': name, 'field': descriptor, 'flags': flags}
        for count in counts[2:]:
            idx = 0
            for _ in range(count):
                d,p = leb(blob,p); idx += d; flags,p = leb(blob,p); code,p = leb(blob,p)
                descriptor = method(idx)
                if descriptor in METHODS:
                    if flags & 8 or not code and not flags & 0x400:
                        raise ValueError('Unexpected method')
                    result = {'dex': name, 'method': descriptor, 'flags': flags}
                    if code:
                        end = code+16+2*u32(blob,code+12)
                        result['code_sha256'] = hashlib.sha256(blob[code:end]).hexdigest()
                    yield result


def manifest_identity(data):
    pool = None
    for kind,p,_,_ in chunks(data,u16(data,2),len(data)):
        if kind == 1:
            pool = strings(data,p)
        if kind == 0x102 and pool[u32(data,p+20)] == 'manifest':
            start = p+16+u16(data,p+24)
            stride,count = u16(data,p+26),u16(data,p+28)
            attrs = {}
            for i in range(count):
                a = start+i*stride
                key = pool[u32(data,a+4)]; raw,typ,v = u32(data,a+8),data[a+15],u32(data,a+16)
                attrs[key] = pool[raw] if raw != 0xffffffff else pool[v] if typ == 3 else v
            return {k: attrs[k] for k in ('package','versionCode','versionName','sharedUserId')}
    raise ValueError('No manifest')


def inventory(apk):
    if apk.stat().st_size != SIZE or hashlib.sha256(apk.read_bytes()).hexdigest() != SHA:
        raise ValueError('Exact SystemUI APK mismatch')
    signature = verify(apk)
    if not signature['schemes'] or any(s['certificate_sha256'] != CERT for s in signature['schemes']):
        raise ValueError('SystemUI signer mismatch')
    with zipfile.ZipFile(apk) as z:
        identity = manifest_identity(z.read('AndroidManifest.xml'))
        if identity != {'package':'com.android.systemui','versionCode':36,'versionName':'16','sharedUserId':'android.uid.systemui'}:
            raise ValueError('Unexpected SystemUI manifest')
        rows = sorted((row for n in z.namelist() if re.fullmatch(r'classes\d*\.dex',n) for row in abi(z.read(n),n)),key=lambda r:r.get('field',r.get('method')))
    if len(rows) != len(FIELDS | METHODS) or {r.get('field',r.get('method')) for r in rows} != FIELDS | METHODS:
        raise ValueError('Missing/duplicate exact ABI members')
    return {'schema':'autonexus.an-html.systemui-baseline.v1','apk_sha256':SHA,'certificate_sha256':CERT,'bytes':SIZE,
            'manifest':identity,'abi':rows,'limits':'Exact APK inspection; no live renderer, OS redaction or installed identity claim.'}


if __name__ == '__main__':
    p=argparse.ArgumentParser();p.add_argument('--apk',type=Path,required=True);p.add_argument('--compare',type=Path)
    args=p.parse_args(); data=inventory(args.apk)
    if args.compare:
        if json.loads(args.compare.read_text()) != data:
            raise SystemExit('SystemUI ABI differs')
        print('AN_HTML_SYSTEMUI_BASELINE_PASS',len(FIELDS),len(METHODS))
    else:
        print(json.dumps(data,indent=2,sort_keys=True))
