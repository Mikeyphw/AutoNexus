"""Reproduce AN-F0's static inventory from the owner-supplied exact APK.

No APK, certificate, preference values or proprietary method code is distributed.
The exact file hash and APK signing block are verified before parsing.
"""
import argparse
import hashlib
import json
import struct
import zipfile
from pathlib import Path

from host_hook_fixture import verify

APK_SHA = 'bc72e994c8783498555a8601604b8c2aacfe51d544298ed2914dd98f12ee0783'
CERT_SHA = 'f98e7d194889fdf561efc63db3db22996d0411ec198e1406315602378454c226'
APK_BYTES = 7446814


def u16(b, o):
    return struct.unpack_from('<H', b, o)[0]


def u32(b, o):
    return struct.unpack_from('<I', b, o)[0]


def chunks(b, start, stop):
    while start < stop:
        t, h, n = struct.unpack_from('<HHI', b, start)
        if not 8 <= h <= n <= stop - start:
            raise ValueError('invalid resource chunk')
        yield t, start, h, n
        start += n
    if start != stop:
        raise ValueError('resource bounds')


def strings(b, p):
    if u16(b, p) != 1:
        raise ValueError('not a string pool')
    count, flags, start = u32(b, p + 8), u32(b, p + 16), u32(b, p + 20)
    h = u16(b, p + 2)
    def len8(o):
        return ((b[o] & 127) << 8 | b[o + 1], o + 2) if b[o] & 128 else (b[o], o + 1)
    def len16(o):
        n = u16(b, o)
        return ((n & 32767) << 16 | u16(b, o + 2), o + 4) if n & 32768 else (n, o + 2)
    result = []
    for i in range(count):
        o = p + start + u32(b, p + h + 4 * i)
        if flags & 256:
            _, o = len8(o)
            n, o = len8(o)
            value = b[o:o + n].decode('utf-8', 'replace')
        else:
            n, o = len16(o)
            value = b[o:o + 2 * n].decode('utf-16-le', 'replace')
        result.append(value)
    return result


def resource_table(b):
    if u16(b, 0) != 2 or u32(b, 4) != len(b):
        raise ValueError('invalid resource table')
    pool = None
    result = {}
    for t, p, h, n in chunks(b, u16(b, 2), len(b)):
        if t == 1:
            pool = strings(b, p)
        if t != 0x200:
            continue
        if pool is None:
            raise ValueError('missing global pool')
        pkg = u32(b, p + 8)
        types = strings(b, p + u32(b, p + 268))
        keys = strings(b, p + u32(b, p + 276))
        offset = u32(b, p + 284) if h >= 288 else 0
        for kind, q, qh, qn in chunks(b, p + h, p + n):
            if kind != 0x201:
                continue
            tid, flags = b[q + 8], b[q + 9]
            if flags != 0:  # Exact reviewed APK has ordinary dense offsets only.
                raise ValueError('unreviewed resource offset encoding')
            count, start, config_size = u32(b, q + 12), u32(b, q + 16), u32(b, q + 20)
            if any(b[q + 24:q + 20 + config_size]):
                continue  # Default configuration only; no locale-dependent key guessing.
            if types[tid - 1] not in ('xml', 'string'):
                continue
            for idx in range(count):
                entry = u32(b, q + qh + idx * 4)
                if entry == 0xffffffff:
                    continue
                e = q + start + entry
                size, ef, key = struct.unpack_from('<HHI', b, e)
                if ef & 8:
                    value_type, value, key = ef >> 8, key, size
                elif ef & 1:
                    continue
                else:
                    _, _, value_type, value = struct.unpack_from('<HBBI', b, e + size)
                rid = (pkg << 24) | ((tid + offset) << 16) | idx
                result[rid] = (types[tid - 1], keys[key], value_type,
                               pool[value] if value_type == 3 else value)
    return result


def xml_keys(b, resources):
    if u16(b, 0) != 3 or u32(b, 4) != len(b):
        raise ValueError('invalid compiled xml')
    pool = None
    stack = []
    output = []
    for t, p, _, _ in chunks(b, u16(b, 2), len(b)):
        if t == 1:
            pool = strings(b, p)
        if t == 0x102:
            tag = pool[u32(b, p + 20)]
            stack.append(tag)
            begin = p + 16 + u16(b, p + 24)
            stride, count = u16(b, p + 26), u16(b, p + 28)
            for i in range(count):
                a = begin + i * stride
                if pool[u32(b, a + 4)] != 'key':
                    continue
                raw, typ, v = u32(b, a + 8), b[a + 15], u32(b, a + 16)
                row = {'widget': tag, 'depth': len(stack)}
                if raw != 0xffffffff or typ == 3:
                    row['key'] = pool[raw if raw != 0xffffffff else v]
                elif typ == 1:
                    row['key_resource'] = f'0x{v:08x}'
                    r = resources.get(v)
                    if r and r[0] == 'string' and r[2] == 3:
                        row['key'] = r[3]
                    else:
                        row['unresolved'] = True
                else:
                    row['unresolved'] = True
                    row['value_type'] = typ
                output.append(row)
        if t == 0x103:
            stack.pop()
    return output


def leb(b, p):
    result = 0
    for shift in range(0, 35, 7):
        v = b[p]; p += 1
        result |= (v & 127) << shift
        if v < 128:
            return result, p
    raise ValueError('invalid DEX uleb128')


# Exact class/descriptor pins independently verified against the original DEX.
METHODS = {
    'Lcom/joaomgcd/common8/NotificationInfo;->html(ZLjava/lang/String;)Ljava/lang/CharSequence;',
    'Lcom/joaomgcd/common8/NotificationInfo;->html(Ljava/lang/String;)Ljava/lang/CharSequence;',
    'Lcom/joaomgcd/common8/NotificationInfo;->getNotificationBuilderAction(Landroid/graphics/Bitmap;)Landroid/app/Notification$Builder;',
    'Lcom/joaomgcd/common8/NotificationInfo;->Q(Z)Landroid/app/Notification;',
    'Lcom/joaomgcd/common8/NotificationInfo;->K(ILandroid/app/Notification;Z)Landroid/app/Notification;',
    'Lcom/joaomgcd/autonotification/service/ServiceNotificationIntercept;->onListenerConnected()V',
    'Lcom/joaomgcd/autonotification/service/ServiceNotificationIntercept;->onListenerDisconnected()V',
    'Lcom/joaomgcd/autonotification/service/ServiceNotificationIntercept;->onNotificationPosted(Landroid/service/notification/StatusBarNotification;)V',
    'Lcom/joaomgcd/autonotification/service/ServiceNotificationIntercept;->onNotificationRemoved(Landroid/service/notification/StatusBarNotification;)V',
    'Lcom/joaomgcd/autonotification/service/ServiceNotificationIntercept;->onNotificationRemoved(Landroid/service/notification/StatusBarNotification;Landroid/service/notification/NotificationListenerService$RankingMap;I)V',
    'Lcom/joaomgcd/common/tasker/PreferenceActivitySingle;->getTaskerIntentFromValues()Lcom/joaomgcd/common/tasker/IntentTaskerPlugin;',
    'Lcom/joaomgcd/common/tasker/PreferenceActivitySingle;->setResultOkAndFinish(Lcom/joaomgcd/common/tasker/IntentTaskerPlugin;)V',
}


def dex_methods(b, name, methods=METHODS):
    if b[:4] != b'dex\n' or u32(b, 32) != len(b):
        raise ValueError('invalid DEX')
    cache = {}
    def string(idx):
        if idx not in cache:
            _, start = leb(b, u32(b, u32(b, 60) + 4 * idx))
            cache[idx] = b[start:b.index(b'\0', start)].decode('utf-8', 'replace')
        return cache[idx]
    def typ(idx):
        return string(u32(b, u32(b, 68) + idx * 4))
    def method(idx):
        p = u32(b, 92) + idx * 8
        owner, proto, key = struct.unpack_from('<HHI', b, p)
        p = u32(b, 76) + proto * 12
        ret, args = u32(b, p + 4), u32(b, p + 8)
        args = ''.join(typ(u16(b, args + 4 + j * 2)) for j in range(u32(b, args))) if args else ''
        return typ(owner) + '->' + string(key) + '(' + args + ')' + typ(ret)
    targets = {m.split('->')[0] for m in methods}
    for i in range(u32(b, 96)):
        p = u32(b, 100) + 32 * i
        if typ(u32(b, p)) not in targets:
            continue
        p = u32(b, p + 24)
        if not p:
            continue
        sizes = []
        for _ in range(4):
            count, p = leb(b, p); sizes.append(count)
        for _ in range(sizes[0] + sizes[1]):
            _, p = leb(b, p); _, p = leb(b, p)
        for count in sizes[2:]:
            idx = 0
            for _ in range(count):
                delta, p = leb(b, p); idx += delta
                flags, p = leb(b, p); code, p = leb(b, p)
                m = method(idx)
                if m in methods:
                    if not code:
                        raise ValueError('method has no implementation')
                    end = code + 16 + 2 * u32(b, code + 12)
                    yield {'dex': name, 'method': m, 'flags': flags,
                           'code_sha256': hashlib.sha256(b[code:end]).hexdigest()}


def inventory(apk):
    if apk.stat().st_size != APK_BYTES or hashlib.sha256(apk.read_bytes()).hexdigest() != APK_SHA:
        raise ValueError('AN-F0 exact APK mismatch')
    signature = verify(apk)
    if signature['sha256'] != APK_SHA or not signature['schemes'] or any(s['certificate_sha256'] != CERT_SHA for s in signature['schemes']):
        raise ValueError('AN-F0 signing identity mismatch')
    with zipfile.ZipFile(apk) as z:
        resources = resource_table(z.read('resources.arsc'))
        layouts = {}
        for _, (kind, key, vt, path) in sorted(resources.items()):
            if kind == 'xml' and (key.startswith(('config_', 'pref_')) or key == 'preferences') and vt == 3:
                data = z.read(path)
                layouts[key] = {'archive_path': path, 'sha256': hashlib.sha256(data).hexdigest(),
                                'keys': xml_keys(data, resources)}
        methods = sorted((m for n in ('classes.dex', 'classes2.dex') for m in dex_methods(z.read(n), n)), key=lambda m: m['method'])
    if len(methods) != len(METHODS) or {m['method'] for m in methods} != METHODS or not layouts.get('config_notify', {}).get('keys'):
        raise ValueError('AN-F0 inventory incomplete')
    return {'schema': 'autonexus.an-f0.apk-baseline.v1', 'package': 'com.joaomgcd.autonotification',
            'version': '4.3.14', 'version_code': 182, 'apk_sha256': APK_SHA, 'certificate_sha256': CERT_SHA,
            'methods': methods, 'default_configuration_preferences': layouts,
            'limits': 'Static default resource keys only. No saved values or runtime bundle equality established.'}


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--apk', type=Path, default=__import__('os').environ.get('AUTONEXUS_AN_FIXTURE_APK'))
    parser.add_argument('--compare', type=Path)
    args = parser.parse_args()
    if args.apk is None:
        parser.error("--apk or AUTONEXUS_AN_FIXTURE_APK required")
    evidence = inventory(args.apk)
    if args.compare:
        if json.loads(args.compare.read_text()) != evidence:
            raise SystemExit('AN-F0 exact baseline differs')
        print('AN_F0_APK_BASELINE_PASS', len(evidence['methods']), len(evidence['default_configuration_preferences']))
    else:
        print(json.dumps(evidence, indent=2, sort_keys=True))
