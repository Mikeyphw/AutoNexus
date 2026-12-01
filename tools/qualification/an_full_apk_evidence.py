"""Exact AN editor ABI and dynamic resource identity; no proprietary code or values exported."""
import argparse
import json
import struct
import zipfile
from pathlib import Path
from an_apk_evidence import inventory, dex_methods, resource_table, strings, chunks, u16, u32, leb, APK_SHA, CERT_SHA

AN = 'Lcom/joaomgcd/autonotification/'
BASE = 'Lcom/joaomgcd/common/tasker/PreferenceActivitySingle;'
BILLING = 'Lcom/joaomgcd/common/billing/PreferenceActivitySingleInAppFullVersion;'
SBN = 'Landroid/service/notification/StatusBarNotification;'
FAMILIES = ('Notify','NotifyButtons','NotifyPublicVersionNotification','NotificationInterceptTasker','NotificationInterceptTaskerEvent','NotificationQuery','NotificationInterceptActions','NotificationInterceptReply','CancelNotification','NotificationTable','Channels','Block','Snooze','Tile','InterceptToastEvent','MediaInfo','HideNotificationIcons','ReplaceGmailNotifications','ConditionTasker','ConditionTaskerEvent')
EDITORS = {AN+'activity/ActivityConfig'+x+';' for x in FAMILIES}
TILES = {AN+'service/ServiceTile'+str(n)+';' for n in range(1,41)}
LISTENER = AN+'service/ServiceNotificationIntercept;'
METHODS = {BASE+'->finishWithTaskerIntent()Z',BASE+'->cancelAndFinish()V',BASE+'->getTaskerIntentFromValues()Lcom/joaomgcd/common/tasker/IntentTaskerPlugin;',BASE+'->setResultOkAndFinish(Lcom/joaomgcd/common/tasker/IntentTaskerPlugin;)V',BASE+'->getRelevantVariableListToShowInTag()[Ljava/lang/String;',BILLING+'->onCreateOptionsMenu(Landroid/view/Menu;)Z',BILLING+'->onOptionsItemSelected(Landroid/view/MenuItem;)Z',
           LISTENER+'->onListenerConnected()V',LISTENER+'->onListenerDisconnected()V',LISTENER+'->onDestroy()V',LISTENER+'->onNotificationPosted('+SBN+')V',LISTENER+'->onNotificationRemoved('+SBN+'Landroid/service/notification/NotificationListenerService$RankingMap;I)V',
           AN+'service/ServiceToastIntercept;->onAccessibilityEvent(Landroid/view/accessibility/AccessibilityEvent;)V',AN+'intent/IntentNotificationQuery;->fillLocalVarsAndValues(Ljava/util/HashMap;)V',AN+'InterceptedNotification;->d0(LF2/g;LF2/h;)Z'} | {
           'LM2/J;->'+n+'()V' for n in ('onStartListening','onStopListening','onClick')} | {
           AN+'intent/'+n+';->matchesNotificationType('+AN+'InterceptedNotification;)Z' for n in ('IntentInterceptNotification','IntentNotificationInterceptActions','IntentNotificationInterceptReply')}
# Native d0 calls these five marker getters immediately before f0.
COMPARISON_METHODS = {AN+'InterceptedNotification;->f0(Ljava/lang/String;Ljava/lang/String;ZZZZ)Z'} | {
    AN+'intent/'+owner+';->'+getter+'()Ljava/lang/Boolean;'
    for owner in ('IntentInterceptNotification','IntentNotificationInterceptActions','IntentNotificationInterceptReply')
    for getter in ('getInvertPackage','getInvertApp','getInvertText','getInvertCategoryName','getInvertTitle')}
METHODS |= COMPARISON_METHODS
ACTION_RESULT = 'Lcom/joaomgcd/common/tasker/ActionFireResult;'
ACTION_METHODS = {
    AN+'InterceptedNotification;->h(Landroid/content/Context;Ljava/lang/String;)'+ACTION_RESULT,
    AN+'InterceptedNotification;->i(Landroid/content/Context;Ljava/lang/String;Ljava/lang/String;Z)'+ACTION_RESULT,
    AN+'InterceptedNotification;->g0(Ljava/lang/String;Z)'+ACTION_RESULT,
}
METHODS |= ACTION_METHODS | {AN+'activity/ActivityConfigNotify;->onActivityResult(IILandroid/content/Intent;)V', 'Lcom/joaomgcd/common8/NotificationInfo;->K(ILandroid/app/Notification;Z)Landroid/app/Notification;', 'Lcom/joaomgcd/common8/NotificationInfo;->getId()Ljava/lang/String;'}
R21_TAG_METHODS = {'Lcom/joaomgcd/common8/NotificationInfo;->'+signature for signature in ('getTag()Ljava/lang/String;', 'getContext()Landroid/content/Context;', 'getTimeout()Ljava/lang/Long;')}
R22_METHOD_FLAGS = {
    AN+'InterceptedNotification;->K()Landroid/os/Bundle;':1,
    AN+'intent/IntentNotificationQuery;->R()Ljava/lang/String;':1,
    AN+'intent/IntentNotificationQuery;->B()Ljava/lang/Boolean;':1,
    'Lcom/joaomgcd/common/i1;->Y0(Landroid/os/Bundle;[Ljava/lang/Class;)Ljava/util/Map;':25,
    'Lcom/joaomgcd/common/Q0;->b(Ljava/lang/Object;)Ljava/lang/String;':25,
}
TEST_ID_HELPER = 'Lcom/joaomgcd/common8/NotificationInfo;->getIdInt(Ljava/lang/String;)Ljava/lang/Integer;'
STATIC_ACTION_METHODS = {m for m in ACTION_METHODS if "->h(" in m or "->i(" in m}
ACTION_RESULT_FIELDS = {'success':'Z','cancelled':'Z','errorCode':'Ljava/lang/String;'}
REPLY_HELPERS = {'Lcom/joaomgcd/support/util/NotificationReply;->reply(Landroid/content/Context;Lp3/b;Ljava/lang/String;ZLO2/b;)'+ACTION_RESULT}
# Exact native serializer inputs: six dispatch callbacks read default SharedPreferences.
SERIALIZER_CALLBACK = BASE[:-1]+'$10;'
SERIALIZER_ARGS = 'Lcom/joaomgcd/common/tasker/IntentTaskerPlugin;Ljava/lang/String;'
SERIALIZER_INPUTS = {BASE+'->doForPref(Lcom/joaomgcd/common/tasker/PreferenceActivitySingle$DoDependendingOnPrefType;'+SERIALIZER_ARGS+')Landroid/preference/Preference;'} | {
    SERIALIZER_CALLBACK+'->doFor'+kind+'('+SERIALIZER_ARGS+'Landroid/preference/'+('Preference' if kind=='SystemIconPreference' else kind)+';)V'
    for kind in ('CheckBoxPreference','EditTextPreference','ListPreference','MultiSelectListPreference','RingtonePreference','SystemIconPreference')
} | {'Lcom/joaomgcd/common/L;->'+signature for signature in (
    'c(Landroid/content/Context;Ljava/lang/String;)Ljava/lang/String;',
    'f(Landroid/content/Context;Ljava/lang/String;)Z',
    'g(Landroid/content/Context;Ljava/lang/String;Z)Z',
    'o(Landroid/content/Context;Ljava/lang/String;Ljava/util/Set;)Ljava/util/Set;',
    's(Landroid/content/Context;)Landroid/content/SharedPreferences;')}


SERIALIZER_OUTPUTS = {BASE+'->doForAllPrefs(ZLcom/joaomgcd/common/tasker/PreferenceActivitySingle$DoDependendingOnPrefType;)Lcom/joaomgcd/common/tasker/IntentTaskerPlugin;'} | {
    'Lcom/joaomgcd/common/tasker/IntentTaskerPlugin;->'+signature for signature in (
        'getKeyCodeList()Ljava/util/List;', 'getExtraBundle()Landroid/os/Bundle;',
        'setTaskerValue(Ljava/lang/String;Ljava/lang/String;)V',
        'setTaskerValue(Ljava/lang/String;Ljava/lang/String;Z)V',
        'setTaskerValue(Ljava/lang/String;Z)V',
        'setTaskerValue(Ljava/lang/String;Ljava/util/Set;)V',
        'setTaskerValue(Ljava/lang/String;Ljava/util/ArrayList;)V')}

def result_fields(blob, name):
    def string(i):
        _, p = leb(blob, u32(blob, u32(blob,60)+i*4))
        return blob[p:blob.index(b'\0',p)].decode('ascii')
    def typ(i): return string(u32(blob,u32(blob,68)+i*4))
    for p in range(u32(blob,100),u32(blob,100)+32*u32(blob,96),32):
        if typ(u32(blob,p)) != ACTION_RESULT: continue
        q = u32(blob,p+24); sizes = []
        for _ in range(4):
            count,q = leb(blob,q); sizes.append(count)
        for count in sizes[:2]:
            idx = 0
            for _ in range(count):
                delta,q = leb(blob,q); idx += delta; flags,q = leb(blob,q)
                owner,ft,key = struct.unpack_from('<HHI',blob,u32(blob,84)+idx*8)
                field = string(key)
                if field not in ACTION_RESULT_FIELDS: continue
                if typ(owner) != ACTION_RESULT or typ(ft) != ACTION_RESULT_FIELDS[field] or flags != 1:
                    raise ValueError('action result field ABI mismatch')
                yield {'dex':name,'field':field,'type':typ(ft),'flags':flags}

# Native DB name, table name and annotated column mapping. No actual DB contents are read.
BLOCK_DB_CLASS = AN+'block/BlockFilterForDB;'
BLOCK_DB_METHODS = {
    'Lz2/e;-><init>(Landroid/content/Context;)V',
    'Lcom/joaomgcd/common8/db/autodb/AutoDB;-><init>(Landroid/content/Context;Ljava/lang/Class;)V',
    'Lcom/joaomgcd/common8/db/autodb/AutoDB;->h0(Ljava/lang/Class;)Ljava/lang/String;',
    'Lcom/joaomgcd/common8/db/autodb/AutoDB;->D0()Ljava/lang/String;',
    'Lcom/joaomgcd/common8/db/autodb/AutoDB$b;->f()Ljava/lang/String;',
}
BLOCK_DB_FIELDS = {
    'packageName':'Ljava/lang/String;', 'isBlocked':'Ljava/lang/Boolean;', 'title':'Ljava/lang/String;',
    'text':'Ljava/lang/String;', 'idToBlock':'Ljava/lang/String;', 'priority':'Ljava/lang/Integer;',
    **{f'{field}{flag}':'Ljava/lang/Boolean;' for field in ('title','text') for flag in ('CaseInsensitive','Exact','Invert','Regex')},
    'simpleMode':'Ljava/lang/Boolean;',
}

def block_db_schema(blob, name):
    def string(i):
        _, p = leb(blob, u32(blob, u32(blob,60)+i*4))
        return blob[p:blob.index(b'\0',p)].decode('utf8')
    def typ(i): return string(u32(blob,u32(blob,68)+i*4))
    def annotations(offset):
        for i in range(u32(blob,offset)):
            p = u32(blob,offset+4+4*i)+1
            t,p=leb(blob,p); count,p=leb(blob,p); values={}
            for _ in range(count):
                k,p=leb(blob,p); tag=blob[p];p+=1;kind,arg=tag&31,tag>>5
                if kind==31: v=bool(arg)
                elif kind==30: v=None
                elif kind in (0,2,3,4,6,23):
                    v=int.from_bytes(blob[p:p+arg+1],'little');p+=arg+1
                    if kind==23: v=string(v)
                else: raise ValueError('unreviewed Block DB annotation encoding')
                values[string(k)]=v
            yield typ(t),values
    for p in range(u32(blob,100),u32(blob,100)+32*u32(blob,96),32):
        if typ(u32(blob,p))!=BLOCK_DB_CLASS: continue
        directory=u32(blob,p+20)
        ca,fc,_,_=struct.unpack_from('<IIII',blob,directory)
        class_annotation=dict(annotations(ca)).get('Lcom/joaomgcd/common8/db/autodb/e;')
        if class_annotation != {'Version':3}: raise ValueError('Block DB version mismatch')
        columns={}
        for i in range(fc):
            idx,offset=struct.unpack_from('<II',blob,directory+16+8*i)
            owner,ft,key=struct.unpack_from('<HHI',blob,u32(blob,84)+idx*8)
            field=string(key)
            if field not in BLOCK_DB_FIELDS: continue
            values=dict(annotations(offset)).get('Lcom/joaomgcd/common8/db/autodb/f;')
            expected={'packageName':{'IsId':True}, 'idToBlock':{'Version':3},'simpleMode':{'Version':3},'priority':{'Version':2}}.get(field,{})
            if typ(owner)!=BLOCK_DB_CLASS or typ(ft)!=BLOCK_DB_FIELDS[field] or values!=expected: raise ValueError('Block DB field mismatch')
            columns[field]={'type':typ(ft),'annotation':values}
        if set(columns)!=set(BLOCK_DB_FIELDS): raise ValueError('Block DB column roster mismatch')
        yield {'dex':name,'class':BLOCK_DB_CLASS,'version':3,'columns':columns}

TABLE_PARSER_METHODS = {
    'LI2/c;->b(Lcom/joaomgcd/autonotification/notificationtable/json/InputNotificationTable;)LI2/a;',
    'Lcom/joaomgcd/common/Util;->R(Ljava/lang/String;Ljava/lang/String;)[Ljava/lang/String;',
    'Lcom/joaomgcd/common/Util;->T(Ljava/lang/String;Ljava/lang/String;)Ljava/util/ArrayList;',
    'Lcom/joaomgcd/common/Util;->V(Ljava/lang/String;Ljava/lang/String;ZZ)Ljava/util/ArrayList;',
    'Lcom/joaomgcd/common8/NotificationInfoTable;->getForTable(Lcom/joaomgcd/common8/NotificationInfoTable$b;I[Ljava/lang/String;[Ljava/lang/String;Ljava/lang/Boolean;)Lcom/joaomgcd/common8/NotificationInfo;'}
QUERY_HELPER_METHODS = {
    'Lcom/joaomgcd/common/tasker/IntentTaskerPlugin;->addArrayVariable(Ljava/util/HashMap;Ljava/lang/String;[Ljava/lang/String;Ljava/lang/String;Ljava/lang/Integer;)V',
    'Lcom/joaomgcd/common/tasker/IntentTaskerPlugin;->getLocalVarAndValuesJSON(Landroid/content/Context;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/String;'}
# Exact source producers, native action registry and stored-rule adapters used in R15.
SEMANTIC_METHODS = {AN+'InterceptedNotification;->'+n+'()[Ljava/lang/String;' for n in 'QJNI'} | {
    AN+'InterceptedNotification;->j()V', AN+'i;->k(Landroid/content/Context;Ljava/lang/String;'+AN+'g$a;)'+ACTION_RESULT,
    'Lz2/d;->getPackageName()Ljava/lang/String;', 'Lz2/d;->getExactPackage()Ljava/lang/Boolean;',
    'Lz2/d;->i()Z', AN+'block/BlockFilterForDB;->getBlocked()Ljava/lang/Boolean;'}
RULE_BOUNDARY_METHODS = {AN+'InterceptedNotification;->j0(Landroid/content/Context;'+SBN+')Z', 'LN2/c;->a('+AN+'snooze/json/InputSnooze;'+AN+'InterceptedNotification;)Ljava/lang/Boolean;'}
FILTER_OWNERS = ('IntentInterceptNotification','IntentNotificationInterceptActions','IntentNotificationInterceptReply')
FILTER_GATE_METHODS = {AN+'intent/'+owner+';->'+getter+'()'+kind for owner in FILTER_OWNERS for getter,kind in (
    ('getId','Ljava/lang/String;'),('getHasMediaSession','Ljava/lang/Boolean;'),('getIgnoreGroupSummary','Ljava/lang/Boolean;'),
    ('getIsGroupSummary','Ljava/lang/Boolean;'),('getCategoryImportanceInt','Ljava/util/ArrayList;'),('getHasReplyAction','Ljava/lang/Boolean;'),
    ('getInterceptApps','Ljava/util/ArrayList;'),('getPriority','Ljava/lang/Integer;'))} | {
    AN+'InterceptedNotification;->'+signature for signature in ('k0(LF2/h;)Z','M()I','S()I','t()Z','a0()Z','W()Lp3/b;','getChannelImportance()Ljava/lang/String;')} | {
    'Lcom/joaomgcd/common/Util;->T1(Ljava/lang/String;Ljava/lang/Integer;)Ljava/lang/Integer;','Lcom/joaomgcd/common8/a;->e(I)Z'}
FILTER_INTERFACE_ROSTER = {AN+'intent/'+owner+';': (['LF2/g;','LF2/h;'] if owner=='IntentInterceptNotification' else ['LF2/g;']) for owner in FILTER_OWNERS}
FILTER_INTERFACE_ROSTER[AN+'intent/IntentNotificationQuery;'] = ['LF2/h;']

def filter_interfaces(blob):
    def typ(i):
        _,p = leb(blob,u32(blob,u32(blob,60)+u32(blob,u32(blob,68)+i*4)*4))
        return blob[p:blob.index(b'\0',p)].decode('ascii')
    for p in range(u32(blob,100),u32(blob,100)+32*u32(blob,96),32):
        name=typ(u32(blob,p))
        if name not in FILTER_INTERFACE_ROSTER: continue
        off=u32(blob,p+12)
        yield name,sorted(typ(u16(blob,off+4+2*i)) for i in range(u32(blob,off))) if off else []

RESOURCES = {2131755873:'tasker_input_commands',2131755969:'tasker_input_updateTexts',2131755842:'tasker_input_blockAppName',2131755844:'tasker_input_blockId',2131755845:'tasker_input_blockPriority',2131755848:'tasker_input_blockText',2131755850:'tasker_input_blockTitle',2131755925:'tasker_input_snoozeNotificationKey',2131755932:'tasker_input_tableColumns',2131755941:'tasker_input_tableTexts',2131755946:'tasker_input_textsRowSeparator',2131755948:'tasker_input_textsSeparator',2131755952:'tasker_input_tileNumberManual'}
RESOURCES.update({2131755852:'tasker_input_cellHeight',2131755854:'tasker_input_cellWidth',2131755939:'tasker_input_tableTextAlignmentManual',2131755887:'tasker_input_imageSize',2131755944:'tasker_input_textSize',2131755839:'tasker_input_backgroundColor',2131755943:'tasker_input_textColor',2131755885:'tasker_input_imageBackground',2131755931:'tasker_input_tableBigIcon',2131755937:'tasker_input_tableStatusBarIcon',2131755840:'tasker_input_bigIconCommand',2131755869:'tasker_input_commandPrefix'})

RESOURCES.update({2131755856: 'tasker_input_channelActionType', 2131755858: 'tasker_input_channelGroupName', 2131755860: 'tasker_input_channelId', 2131755862: 'tasker_input_channelName', 2131755864: 'tasker_input_channelsDelete', 2131755950: 'tasker_input_tile', 2131755954: 'tasker_input_tileQuery', 2131755956: 'tasker_input_tile_command', 2131755959: 'tasker_input_tile_icon', 2131755961: 'tasker_input_tile_label', 2131755963: 'tasker_input_tile_state', 2131755965: 'tasker_input_tile_subtitle'})

def superclass_map(blob):
    cache = {}
    def typ(i):
        if i == 0xffffffff: return None
        s = u32(blob,u32(blob,68)+i*4)
        if s not in cache:
            _, p = leb(blob,u32(blob,u32(blob,60)+s*4))
            cache[s] = blob[p:blob.index(b'\0',p)].decode('ascii')
        return cache[s]
    return {typ(u32(blob,p)):typ(u32(blob,p+8)) for p in range(u32(blob,100),u32(blob,100)+32*u32(blob,96),32)}


def manifest_components(blob):
    pool = None
    found = set()
    for kind,p,_,_ in chunks(blob,u16(blob,2),len(blob)):
        if kind == 1: pool = strings(blob,p)
        if kind != 0x102 or pool[u32(blob,p+20)] not in ('activity','service'): continue
        start = p+16+u16(blob,p+24)
        stride,count = u16(blob,p+26),u16(blob,p+28)
        for i in range(count):
            a = start+i*stride
            if pool[u32(blob,a+4)] != 'name': continue
            raw,t,v = u32(blob,a+8),blob[a+15],u32(blob,a+16)
            value = pool[raw] if raw != 0xffffffff else pool[v] if t == 3 else ''
            if value.startswith('.'): value = 'com.joaomgcd.autonotification'+value
            found.add('L'+value.replace('.','/')+';')
    return found


# R18: exact selection, mapping, action origin and dispatch implementations.
Q18 = AN+'intent/IntentNotificationQuery;'
N18 = AN+'InterceptedNotification;'
R18_METHOD_FLAGS = {
    Q18+'->fire()'+ACTION_RESULT:1,
    'Lw2/s;->j(Landroid/content/Context;Lw2/m;)Lw2/s;':1,
    'Lw2/s;->h()Lw2/s;':1,
    AN+'f;->e(Landroid/content/Context;'+AN+'f$b;)'+ACTION_RESULT:1,
    AN+'b;->f(Landroid/content/Context;'+AN+'b$a;)'+ACTION_RESULT:1,
    AN+'f;->f()Landroid/app/PendingIntent;':17,
    'Lp3/b;->d()Landroid/app/PendingIntent;':17,
    'Lcom/joaomgcd/common/i1;->G0(Landroid/app/PendingIntent;)V':25,
    'Landroidx/core/app/n;->b([Landroidx/core/app/n;Landroid/content/Intent;Landroid/os/Bundle;)V':9,
    Q18+'->u(Ljava/util/ArrayList;Ljava/lang/String;LO2/e;)V':2,
    Q18+'->U(Ljava/util/HashMap;Ljava/util/ArrayList;[Ljava/lang/String;)V':2,
    'Lcom/joaomgcd/common/tasker/IntentTaskerPlugin;->addArrayVariable(Ljava/util/HashMap;Ljava/lang/String;Ljava/util/List;)V':9,
    AN+'g;->c()Ljava/lang/String;':1,
    **{N18+'->'+n+'()Ljava/lang/String;':1 for n in [*('getNotificationButton%dAction'%i for i in range(1,6)), 'getNotificationContentAction','getNotificationDismissAction','getNotificationReply']},
}
R18_FIELDS = {
    (Q18,'m'):('Lw2/s;',0),
    ('Lw2/m;','g'):(Q18,2),
    **{('Lw2/m;',n):('Ljava/lang/String;',2) for n in 'abcde'},
    **{('Lw2/m;',n):('Z',2) for n in 'fhj'},
    ('Lw2/m;','i'):('Ljava/util/ArrayList;',2),
    (AN+'g;','a'):('Ljava/lang/String;',2),
    (N18,'u'):(SBN,2),
    **{(N18,n):(AN+'f;',0) for n in 'bcdefkl'},
    (N18,'i'):(AN+'b;',0),
}
# R19: annotated native Query field roster and actual serialization boundaries.
R19_GETTERS = {
    'getAppName': ('app', False, False, None, None),
    'getCancelledOrCreated': ('status', False, False, None, None),
    'getChannelId': ('categoryid', False, False, 26, None),
    'getChannelImportance': ('categoryimportance', False, False, 26, None),
    'getChannelName': ('categoryname', False, False, 26, None),
    'getChannelSound': ('categorysound', False, False, 26, None),
    'getExtraInfo': ('extrainfo', False, False, None, None),
    'getExtrasJson': ('extras', False, True, None, None),
    'getHasMediaSessionString': ('hasmediasession', False, False, 21, None),
    'getNotificationBackgroundImage': ('backgroundimage', False, False, 21, None),
    'getNotificationButton1Action': ('button1action', False, False, 19, None),
    'getNotificationButton1Icon': ('button1icon', False, False, 19, None),
    'getNotificationButton1Text': ('button1text', False, False, 19, None),
    'getNotificationButton2Action': ('button2action', False, False, 19, None),
    'getNotificationButton2Icon': ('button2icon', False, False, 19, None),
    'getNotificationButton2Text': ('button2text', False, False, 19, None),
    'getNotificationButton3Action': ('button3action', False, False, 19, None),
    'getNotificationButton3Icon': ('button3icon', False, False, 19, None),
    'getNotificationButton3Text': ('button3text', False, False, 19, None),
    'getNotificationButton4Action': ('button4action', False, False, 19, None),
    'getNotificationButton4Icon': ('button4icon', False, False, 19, None),
    'getNotificationButton4Text': ('button4text', False, False, 19, None),
    'getNotificationButton5Action': ('button5action', False, False, 19, None),
    'getNotificationButton5Icon': ('button5icon', False, False, 19, None),
    'getNotificationButton5Text': ('button5text', False, False, 19, None),
    'getNotificationColor': ('color', False, False, 21, None),
    'getNotificationContentAction': ('touchaction', False, False, None, None),
    'getNotificationConversation': ('conversation', False, False, 19, None),
    'getNotificationDismissAction': ('dismissaction', False, False, None, None),
    'getNotificationGroup': ('group', False, False, 21, None),
    'getNotificationINFO_TEXT': ('infotext', False, False, 19, None),
    'getNotificationIcon': ('statusbaricon', False, False, None, None),
    'getNotificationIdString': ('id', False, False, None, None),
    'getNotificationKey': ('key', False, False, 21, None),
    'getNotificationLARGE_ICON': ('icon', False, False, 19, None),
    'getNotificationLARGE_ICON_BIG': ('bigicon', False, False, 19, None),
    'getNotificationMediaButtonNames': ('mediabutton_names', True, False, 19, None),
    'getNotificationMediaButtonsActions': ('mediabutton_actions', True, False, 19, None),
    'getNotificationNumber': ('number', False, False, None, None),
    'getNotificationPEOPLE': ('people', False, False, 19, None),
    'getNotificationPICTURE': ('picture', False, False, 19, None),
    'getNotificationPROGRESS': ('progress', False, False, 19, None),
    'getNotificationPROGRESS_INDETERMINATE': ('progressindeterminate', False, False, 19, None),
    'getNotificationPROGRESS_MAX': ('progressmax', False, False, 19, None),
    'getNotificationPackageName': ('package', False, False, None, None),
    'getNotificationPriority': ('priority', False, False, 19, None),
    'getNotificationReply': ('replyaction', False, False, 21, None),
    'getNotificationSHOW_CHRONOMETER': ('showchronometer', False, False, 19, None),
    'getNotificationSHOW_WHEN': ('when', False, False, 19, None),
    'getNotificationSMALL_ICON': ('statusbaricon', False, False, 19, None),
    'getNotificationSUB_TEXT': ('subtext', False, False, 19, None),
    'getNotificationSUMMARY_TEXT': ('summarytext', False, False, 19, None),
    'getNotificationSortKey': ('sortkey', False, False, 21, None),
    'getNotificationSummary': ('summary', False, False, None, None),
    'getNotificationTEXT': ('text', False, False, 19, None),
    'getNotificationTEXT_BIG': ('textbig', False, False, 19, None),
    'getNotificationTEXT_LINES': ('textlines', True, False, 19, None),
    'getNotificationTITLE': ('title', False, False, 19, None),
    'getNotificationTITLE_BIG': ('titlebig', False, False, 19, None),
    'getNotificationTag': ('tag', False, False, None, None),
    'getNotificationText': ('text', False, False, 18, 18),
    'getNotificationTickerText': ('ticker', False, False, None, None),
    'getNotificationTitle': ('title', False, False, 18, 18),
    'getNotificationWHEN': ('whentime', False, False, 19, None),
    'getReasonCancelledString': ('cancelreason', False, False, 26, None),
    'getReasonCancelledText': ('cancelreasontext', False, False, 26, None),
    'getReplyChoices': ('replychoices', True, False, 21, None),
    'getUserId': ('userid', False, False, 21, None),
    'isPersistent': ('persistent', False, False, None, None),
}
R19_TASKER = 'Lcom/joaomgcd/common/tasker/'
R19_SERIALIZER = R19_TASKER+'IntentTaskerPlugin;'
R19_DESCRIPTOR = R19_TASKER+'TaskerVariableClass;'
R19_COMPANION = R19_TASKER+'IntentTaskerPluginHelper$Companion;'
R19_METHOD_FLAGS = {
    **{N18+'->'+getter+'()'+('[Ljava/lang/String;' if spec[1] else 'Ljava/lang/String;'):1 for getter,spec in R19_GETTERS.items()},
    R19_SERIALIZER+'->getLocalVarAndValues(Landroid/content/Context;Ljava/lang/String;Ljava/lang/Object;Ljava/util/ArrayList;)Ljava/util/HashMap;':9,
    R19_SERIALIZER+'->getLocalVarAndValues(Landroid/content/Context;Ljava/lang/String;Ljava/lang/Object;Ljava/util/ArrayList;Ljava/lang/Object;)Ljava/util/HashMap;':9,
    R19_SERIALIZER+'->getLocalVarAndValues(Lcom/joaomgcd/common/tasker/IntentTaskerPlugin$GetLocalVarAndValuesArgs;)Ljava/util/HashMap;':9,
    R19_DESCRIPTOR+'->getValue(Ljava/lang/Object;)Ljava/lang/String;':1,
    R19_DESCRIPTOR+'->getValueArray(Ljava/lang/Object;)[Ljava/lang/String;':1,
    R19_DESCRIPTOR+'->getValueCalendar(Ljava/lang/Object;)Ljava/util/Calendar;':1,
    R19_DESCRIPTOR+'->getOriginalName()Ljava/lang/String;':1,
    R19_DESCRIPTOR+'->getMethod()Ljava/lang/reflect/Method;':1,
    R19_COMPANION+'->getLocalVarAndValuesJSON(Lcom/joaomgcd/common/tasker/IntentTaskerPlugin$GetLocalVarAndValuesArgs;)Ljava/lang/String;':17,
    R19_COMPANION+'->getLocalVarAndValuesJSON$getSingleObject(Landroid/content/Context;Ljava/lang/String;Ljava/lang/Object;Ljava/util/ArrayList;Ljava/lang/Object;)Lorg/json/JSONObject;':26,
    R19_COMPANION+'->a(Ljava/lang/String;)Lorg/json/JSONArray;':0x1009,
    R19_COMPANION+'->b(Ljava/lang/String;)Lorg/json/JSONObject;':0x1009,
    R19_TASKER+'IntentTaskerPluginKt;->access$set(Lorg/json/JSONObject;Ljava/lang/String;Ljava/lang/Object;)V':0x1019,
    R19_TASKER+'IntentTaskerPluginKt;->set(Lorg/json/JSONObject;Ljava/lang/String;Ljava/lang/Object;)V':26,
    'Lcom/joaomgcd/common/Util;->w1([Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;':9,
    'LF2/z0;->a(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;':17,
    'LF2/A0;->a(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;':17,
}
R19_FIELDS = {(R19_DESCRIPTOR,'method'):('Ljava/lang/reflect/Method;',2),
              (R19_DESCRIPTOR,'originalName'):('Ljava/lang/String;',2),
              (R19_DESCRIPTOR,'multiple'):('Z',2),(R19_DESCRIPTOR,'isJson'):('Z',2)}

def r19_annotations(blob):
    def string(i):
        _,p=leb(blob,u32(blob,u32(blob,60)+4*i))
        return blob[p:blob.index(b'\0',p)].decode('utf8','replace')
    def typ(i): return string(u32(blob,u32(blob,68)+4*i))
    for p in range(u32(blob,100),u32(blob,100)+32*u32(blob,96),32):
        if typ(u32(blob,p)) != N18: continue
        o=u32(blob,p+20)
        _,fc,mc,_=struct.unpack_from('<IIII',blob,o)
        for j in range(mc):
            idx,offset=struct.unpack_from('<II',blob,o+16+8*(fc+j))
            for k in range(u32(blob,offset)):
                q=u32(blob,offset+4+4*k)+1; t,q=leb(blob,q); n,q=leb(blob,q)
                if typ(t) != R19_TASKER+'TaskerVariable;': continue
                values={}
                for _ in range(n):
                    key,q=leb(blob,q); tag=blob[q]; q+=1; kind,arg=tag&31,tag>>5
                    if kind==31: value=bool(arg)
                    elif kind in (0,2,3,4,6,23):
                        value=int.from_bytes(blob[q:q+arg+1],'little');q+=arg+1
                        if kind==23: value=string(value)
                    else: raise ValueError('unreviewed Query field annotation')
                    values[string(key)]=value
                owner,_,name=struct.unpack_from('<HHI',blob,u32(blob,92)+8*idx)
                getter=string(name)
                if typ(owner)!=N18 or not isinstance(values.get('Name'),str): raise ValueError('Query annotation identity mismatch')
                yield getter,(values['Name'],values.get('Multiple',False),values.get('IsJson',False),values.get('MinApi'),values.get('MaxApi'))

def r18_fields(blob,name, fields=R18_FIELDS):
    def string(i):
        _, p = leb(blob,u32(blob,u32(blob,60)+i*4))
        return blob[p:blob.index(b'\0',p)].decode('utf8','replace')
    def typ(i): return string(u32(blob,u32(blob,68)+i*4))
    owners={o for o,_ in fields}
    for p in range(u32(blob,100),u32(blob,100)+32*u32(blob,96),32):
        if typ(u32(blob,p)) not in owners: continue
        q=u32(blob,p+24); sizes=[]
        for _ in range(4):
            count,q=leb(blob,q); sizes.append(count)
        for count in sizes[:2]:
            idx=0
            for _ in range(count):
                delta,q=leb(blob,q); idx+=delta; flags,q=leb(blob,q)
                o,t,k=struct.unpack_from('<HHI',blob,u32(blob,84)+idx*8)
                key=(typ(o),string(k))
                if key in fields:
                    if fields[key]!=(typ(t),flags): raise ValueError('R18 field ABI mismatch: '+str(key))
                    yield {'dex':name,'owner':key[0],'field':key[1],'type':typ(t),'flags':flags}

F1B_BRANCH_METHODS = {N18+'->G()Landroid/view/ViewGroup;':2}
F1B_BRANCH_FIELDS = {(N18,'N'):('Ljava/lang/String;',2), (N18,'n'):('[Ljava/lang/String;',0),
                     (N18,'q'):('Ljava/lang/String;',0), (N18,'a'):('Ljava/lang/String;',0)}

def inspect(apk):
    inventory(apk)
    with zipfile.ZipFile(apk) as z:
        classes = {}; methods = []; table_parser = []; query_helpers = []; action_fields = []; reply_helpers = []; block_methods = []; block_schema = []; fixture_helpers = []; serializer_inputs = []; serializer_outputs = []; semantics = []; filter_gates = []; filter_roster = {}; r18 = []; r18f = []; r19 = []; r19f = []; r19a = {}; r21_tag = []; r22 = []; branch_methods = []; branch_fields = []
        for n in ('classes.dex','classes2.dex'):
            b=z.read(n); sc=superclass_map(b)
            if classes.keys() & sc.keys(): raise ValueError('duplicate class definition')
            classes.update(sc); methods += list(dex_methods(b,n,METHODS)); table_parser += list(dex_methods(b,n,TABLE_PARSER_METHODS)); query_helpers += list(dex_methods(b,n,QUERY_HELPER_METHODS)); action_fields += list(result_fields(b,n)); reply_helpers += list(dex_methods(b,n,REPLY_HELPERS)); block_methods += list(dex_methods(b,n,BLOCK_DB_METHODS)); block_schema += list(block_db_schema(b,n)); fixture_helpers += list(dex_methods(b,n,{TEST_ID_HELPER})); serializer_inputs += list(dex_methods(b,n,SERIALIZER_INPUTS)); serializer_outputs += list(dex_methods(b,n,SERIALIZER_OUTPUTS)); semantics += list(dex_methods(b,n,SEMANTIC_METHODS | RULE_BOUNDARY_METHODS)); filter_gates += list(dex_methods(b,n,FILTER_GATE_METHODS)); filter_roster.update(filter_interfaces(b)); r18 += list(dex_methods(b,n,R18_METHOD_FLAGS)); r18f += list(r18_fields(b,n)); r19 += list(dex_methods(b,n,R19_METHOD_FLAGS)); r19f += list(r18_fields(b,n,R19_FIELDS)); r19a.update(r19_annotations(b)); r21_tag += list(dex_methods(b,n,R21_TAG_METHODS)); r22 += list(dex_methods(b,n,R22_METHOD_FLAGS)); branch_methods += list(dex_methods(b,n,F1B_BRANCH_METHODS)); branch_fields += list(r18_fields(b,n,F1B_BRANCH_FIELDS))
        components=manifest_components(z.read('AndroidManifest.xml'))
        resources=resource_table(z.read('resources.arsc'))
    if len(methods)!=len(METHODS) or {m['method'] for m in methods}!=METHODS or any(bool(m['flags'] & 8) != (m['method'] in STATIC_ACTION_METHODS) for m in methods): raise ValueError('missing, duplicate or static method')
    if len(table_parser)!=len(TABLE_PARSER_METHODS) or {m['method'] for m in table_parser}!=TABLE_PARSER_METHODS: raise ValueError('Table parser ABI mismatch')
    if len(query_helpers)!=len(QUERY_HELPER_METHODS) or {m['method'] for m in query_helpers}!=QUERY_HELPER_METHODS or any(m['flags'] != 9 for m in query_helpers): raise ValueError('Query helper ABI mismatch')
    if len(action_fields) != len(ACTION_RESULT_FIELDS) or {f['field'] for f in action_fields} != set(ACTION_RESULT_FIELDS) or len(reply_helpers) != len(REPLY_HELPERS) or {m['method'] for m in reply_helpers} != REPLY_HELPERS: raise ValueError('Action result ABI mismatch')
    if len(block_schema)!=1 or len(block_methods)!=len(BLOCK_DB_METHODS) or {m['method'] for m in block_methods}!=BLOCK_DB_METHODS: raise ValueError('Block DB schema/method ABI mismatch')
    if len(fixture_helpers)!=1 or fixture_helpers[0]['method']!=TEST_ID_HELPER or fixture_helpers[0]['flags']!=9: raise ValueError('fixture ID helper ABI mismatch')
    if len(serializer_inputs)!=len(SERIALIZER_INPUTS) or {m['method'] for m in serializer_inputs}!=SERIALIZER_INPUTS or any(m['flags'] != (9 if m['method'].startswith('Lcom/joaomgcd/common/L;') else 1 if m['method'].startswith(SERIALIZER_CALLBACK) else 4) for m in serializer_inputs): raise ValueError('native serializer input ABI mismatch')
    if len(serializer_outputs)!=len(SERIALIZER_OUTPUTS) or {m['method'] for m in serializer_outputs}!=SERIALIZER_OUTPUTS: raise ValueError('native serializer output ABI mismatch')
    rule_boundaries = [m for m in semantics if m['method'] in RULE_BOUNDARY_METHODS]
    semantics = [m for m in semantics if m['method'] in SEMANTIC_METHODS]
    if len(rule_boundaries)!=2 or {m['method'] for m in rule_boundaries}!=RULE_BOUNDARY_METHODS or any(m['flags'] != (4105 if m['method'].startswith('LN2/c;') else 9) for m in rule_boundaries): raise ValueError('Stored rule boundary ABI mismatch')
    if len(semantics)!=len(SEMANTIC_METHODS) or {m['method'] for m in semantics}!=SEMANTIC_METHODS or any(m['flags'] != (17 if AN+'i;->k(' in m['method'] else 1) for m in semantics): raise ValueError('Native semantics ABI mismatch')
    if len(filter_gates)!=33 or {m['method'] for m in filter_gates}!=FILTER_GATE_METHODS or any(m['flags'] != (4097 if '->getCategoryImportanceInt(' in m['method'] else 9 if m['method'].startswith(('Lcom/joaomgcd/common/Util;','Lcom/joaomgcd/common8/a;')) else 1) for m in filter_gates): raise ValueError('Filter gate ABI mismatch')
    if filter_roster != FILTER_INTERFACE_ROSTER: raise ValueError('Filter/context interface mismatch')
    if len(r18)!=len(R18_METHOD_FLAGS) or {m['method']:m['flags'] for m in r18}!=R18_METHOD_FLAGS: raise ValueError('R18 method ABI mismatch: '+str({m['method']:m['flags'] for m in r18}))
    if len(r18f)!=len(R18_FIELDS) or {(f['owner'],f['field']) for f in r18f}!=set(R18_FIELDS) or classes.get('Lw2/s;')!='Ljava/util/ArrayList;': raise ValueError('R18 field/roster ABI mismatch')
    if not EDITORS|TILES <= components: raise ValueError('manifest roster mismatch')
    chains={}
    for c in sorted(EDITORS|TILES):
        current=c; chain=[]
        while current and current not in chain:
            chain.append(current); current=classes.get(current)
        if current in chain: raise ValueError('class inheritance cycle')
        if c in EDITORS and (BILLING not in chain or 'Landroid/preference/PreferenceActivity;' not in chain): raise ValueError('editor hierarchy mismatch: '+c)
        if c in TILES and ('LM2/J;' not in chain or 'Landroid/service/quicksettings/TileService;' not in chain): raise ValueError('tile hierarchy mismatch: '+c)
        chains[c]=chain
    if any(resources.get(k,(None,None))[:2]!=('string',v) for k,v in RESOURCES.items()): raise ValueError('resource identity mismatch')
    r20_resources={2131755528:'id',2131755349:'config_Title'}
    if any(resources.get(k,(None,None))[:2]!=('string',v) for k,v in r20_resources.items()): raise ValueError('Table fixture resource identity mismatch')
    if len(r19)!=len(R19_METHOD_FLAGS) or {m['method']:m['flags'] for m in r19}!=R19_METHOD_FLAGS: raise ValueError('R19 method ABI mismatch')
    if len(r19f)!=len(R19_FIELDS) or {(m['owner'],m['field']):(m['type'],m['flags']) for m in r19f}!=R19_FIELDS: raise ValueError('R19 descriptor field ABI mismatch')
    if r19a!=R19_GETTERS: raise ValueError('R19 annotated getter roster mismatch')
    if len(r21_tag)!=len(R21_TAG_METHODS) or {m['method'] for m in r21_tag}!=R21_TAG_METHODS or any(m['flags']!=1 for m in r21_tag): raise ValueError('R21 tag ABI mismatch')
    if {m['method']:m['flags'] for m in r22}!=R22_METHOD_FLAGS or len(r22)!=len(R22_METHOD_FLAGS): raise ValueError('R22 nested/selector method ABI mismatch')
    if {m['method']:m['flags'] for m in branch_methods} != F1B_BRANCH_METHODS or len(branch_methods)!=len(F1B_BRANCH_METHODS): raise ValueError('F1B branch method ABI mismatch')
    if {(f['owner'],f['field']):(f['type'],f['flags']) for f in branch_fields} != F1B_BRANCH_FIELDS or len(branch_fields)!=len(F1B_BRANCH_FIELDS): raise ValueError('F1B cache field ABI mismatch')
    selector_resources={0x7f10014e:('config_TextNames','TextNames'),0x7f1000e4:('config_GetAsJson','GetAsJson')}
    if any(resources.get(k,(None,None,None,None))[:2]!=('string',name) or resources.get(k)[3]!=value for k,(name,value) in selector_resources.items()): raise ValueError('R22 Query selector identity mismatch')
    return {'schema':'autonexus.an-editor.apk-baseline.v1','apk_sha256':APK_SHA,'certificate_sha256':CERT_SHA,'methods':sorted(methods,key=lambda m:m['method']),'table_parser_methods':sorted(table_parser,key=lambda m:m['method']),'query_helper_methods':sorted(query_helpers,key=lambda m:m['method']),'action_result_fields':sorted(action_fields,key=lambda f:f['field']),'reply_helper_methods':reply_helpers,'native_test_id_helper':fixture_helpers[0],'serializer_input_methods':sorted(serializer_inputs,key=lambda m:m['method']),'serializer_output_methods':sorted(serializer_outputs,key=lambda m:m['method']),'semantic_methods':sorted(semantics,key=lambda m:m['method']),'rule_boundary_methods':sorted(rule_boundaries,key=lambda m:m['method']),'filter_gate_methods':sorted(filter_gates,key=lambda m:m['method']),'filter_interface_roster':filter_roster,'block_db_schema':block_schema[0],'block_db_methods':sorted(block_methods,key=lambda m:m['method']),'component_hierarchies':chains,'resource_ids':{str(k):v for k,v in RESOURCES.items()},'r18_methods':sorted(r18,key=lambda m:m['method']),'r18_fields':sorted(r18f,key=lambda f:(f['owner'],f['field'])),'r19_methods':sorted(r19,key=lambda m:m['method']),'r19_fields':sorted(r19f,key=lambda f:(f['owner'],f['field'])),'r19_getters':{k:list(v) for k,v in sorted(r19a.items())},'r20_table_fixture_resources':{str(k):v for k,v in r20_resources.items()},'r21_tag_methods':sorted(r21_tag,key=lambda m:m['method']),'r22_methods':sorted(r22,key=lambda m:m['method']),'r22_query_selector_resources':{str(k):list(v) for k,v in selector_resources.items()},'f1b_branch_methods':branch_methods,'f1b_branch_fields':sorted(branch_fields,key=lambda f:(f['owner'],f['field'])),'limits':'Static exact APK evidence only; dynamic field identity additionally checked at runtime. No installed ART or original bundle parity evidence.'}

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--apk',type=Path,required=True);p.add_argument('--compare',type=Path);a=p.parse_args();r=inspect(a.apk)
    if a.compare:
        if json.loads(a.compare.read_text())!=r: raise SystemExit('AN full baseline differs')
        print('AN_FULL_APK_BASELINE_PASS',len(r['methods']),len(r['component_hierarchies']),len(r['resource_ids']),len(r['table_parser_methods']),len(r['query_helper_methods']))
    else: print(json.dumps(r,indent=2,sort_keys=True))
