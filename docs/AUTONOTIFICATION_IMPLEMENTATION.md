# AN-F0 — exact AutoNotification observation foundation

## Scope and identity

The single AutoNexus APK gains a new **Notify** diagnostics tab and read-only,
exact-version observations in the original `com.joaomgcd.autonotification`
normal process. Target: 4.3.14 / 182, 7,446,814 bytes, APK SHA-256
`bc72e994c8783498555a8601604b8c2aacfe51d544298ed2914dd98f12ee0783`, sole signer
`f98e7d194889fdf561efc63db3db22996d0411ec198e1406315602378454c226`.
`AN_F0_APK_BASELINE.json` records 12 original DEX method definitions (code
hashes and exact descriptors) and 19 default compiled preference-resource
maps with their static raw keys, widget types and depths. Dynamic configuration
and actual saved values are not inferred from those resources. No original
APK, certificate bytes, method body or user's saved preference data ships in
the source artifact. The fixture can reproduce the map from the exact owner APK.

The existing LSPosed scope is the explicit opt-in. Only the normal process
is armed, with an asynchronous APK/signature/size/package/version/single-base
attestation after Application.attach. Unknown or unavailable identities install
no observers. Exact method parameter/return/static signatures are resolved
before the complete observation set is installed; partial registration rolls
back, and even failed unhook leaves callbacks inactive. Initial process calls
may precede the asynchronous attestation. `READY` is an observation of hook
registration, not proof of notification rendering or editor serialization.

## Read-only pipeline

- `NotificationInfo.html(boolean,String)` records only disabled/plain/markup/
  oversized/unknown input category and the result's reviewed span-family mask.
- `NotificationInfo.Q(boolean)` scopes a synchronous build group. Six public
  Android builder/style setter observations are gated to that exact stack;
  outside it they are inert. The returned Notification is inspected only for
  the six original title/text/big-title/big-text/subtext/info extras.
- `NotificationInfo.K(int,Notification,boolean)` observes the six field shapes
  immediately before the original post path and after return. An exception
  remains the original exception. No notification is posted by AutoNexus.
- Listener connect/disconnect and sampled posted/removed callback returns are
  observed without accessing listener arguments or notification contents.
- `PreferenceActivitySingle.getTaskerIntentFromValues()` and
  `setResultOkAndFinish(IntentTaskerPlugin)` are observed for the exact reviewed
  AutoNotification editor class roster only. No result/Bundle values or keys are
  read, changed, persisted, or reported. This is not proof of bundle equality.

The closed `AN_TRACE` schema has process ID, process-instance and elapsed clock,
local sequence, synchronous group, stage, outcome, field, shape and span mask.
No notification key/ID, title/body, package of intercepted notification, actions,
channel, URL, Tasker variable, argument or exception message is logged. There
are at most 512 events plus one explicit limit marker per process; posted and
removed listener callbacks share an additional 64-event sampling budget. No
unbounded span arrays, text rendering, reflection of unknown target methods,
background log collection, SystemUI, new permission, or root operation. The
companion accepts only an explicitly selected export, at most 512 KiB / 12,000
lines / 2,048 closed records; malformed, duplicate, missing-sequence and clipped
records make evidence incomplete. Redacted export is an explicit document
picker action, not a clipboard operation.

## Device test to choose the AN-F1 repair boundary

1. Download the debug artifact from successful exact-HEAD CI, verify its SHA and
   source identity. Do not uninstall/replace any original plugin or change
   license, permissions, battery restrictions or channel settings. Debug APK
   signing compatibility depends on the already installed module's signer.
2. Keep the existing working Termux:Tasker scopes/settings; add only
   AutoNotification to AutoNexus's LSPosed scope. Restart AutoNotification.
   Do not scope SystemUI or Android system. Record Android/ROM, root provider,
   LSPosed implementation/version and scope in the test notes. In Notify,
   select Verify installed AutoNotification; expect exact identity and a
   `READY` event. Unknown/split APK should retain stock behavior.
3. In a **disposable** Tasker Notify action, use one field at a time. Compare
   Use HTML off/on for harmless `<b>Bold</b>`, `<i>Italic</i>`,
   `<u>Underlined</u>`, `<font color="#ff0000">Red</font>`, and combined markup.
   Use a unique disposable notification identity and existing user-approved
   channel. Check collapsed and expanded shade, no lockscreen privacy changes.
   Compare HTML result, field-specific builder input, built extras, pre-post
   shape and visually rendered outcome. Repeat after process restart, then
   test plain text, empty, malformed and long input, and Table separately.
   Groups identify only synchronous app calls; they do not map a converter to
   a particular field or prove cross-process delivery. If Table or a custom
   path bypasses the observed methods, record UNKNOWN, not a successful trace.
4. Open/save/discard a disposable original editor action. Compare its saved
   configuration, result blurb and variables before/after using Tasker. The
   serialization/result observations alone cannot establish bundle equality.
5. Verify the original listener stays functional with notification access
   unchanged; observe connection/disconnection/relaunch if safe. Confirm the
   existing Termux:Tasker boot timeout and action behavior remain unchanged.
6. Export LSPosed text, import through **Notify → Import exported AN_TRACE
   log**, and explicitly export the redacted report. Supply the report plus
   visual fixture results. Unknown/missing/overlimit data is not proof of a
   failure. Disable the AutoNotification scope and restart the target for
   original behavior. Do not automatically repeat live Tasker actions.

**Historical AN-F0 limit (before AN-F1-HTML):** no HTML mutation, replacement editor,
listener rebind, QS/root change or shared release is claimed. The first actual
style-loss boundary must be established on-device before a modifying hook is
chosen. Hosted Android/Compose/JVM/lint, physical-device, CI24 and release
qualification are independent; JVM stubs exercise real callback code but not
Android/LSPosed ABI or actual device rendering.

## AN-F1-HTML: optional downstream restoration and Vector archive import

Owner-provided evidence: 67 unique closed AN_TRACE events; 67 duplicate records in Vector log copies; spans survived HTML conversion, notification construction and posting. Owner reported all displayed text was plain. The exact downstream loss stage was not established by AN-F0. This source adds a post-bind observer to the exact supplied SystemUI ABI (`NotificationContentView.onNotificationUpdated$1`), and an opt-in restoration candidate. It does not modify AutoNotification's parser or hooks, Android framework notification construction, notification extras, public/lockscreen views, unrelated apps, custom or grouped templates, or heads-up rendering. The ABI and APK baseline are recorded in `AN_HTML_SYSTEMUI_BASELINE.json`.

- The candidate compares closed span masks at delivered extras (`SYSTEM_RECEIVED`) and existing text (`SHADE_BEFORE`). If opt-in is enabled and the same characters already appear on a verified private shade row, missing reviewed style, underline, strike and foreground-color spans are recreated (`SHADE_AFTER`). Color is restored only with a known opaque background and at least 4.5:1 contrast; an unsafe original color can be adjusted. Already present span families are untouched. A plain source, changed characters, unverified identity, privacy guard or unsupported template is not repaired; no original text is synthesized. `SHADE_SKIPPED` means no eligible change, not evidence of a successful restoration.
- Exact APK/build attestation and settings IPC occur off the rendering thread. The new provider is read-only, boolean-only, versioned and caller-gated; settings default off. Worker lease expiry and three-fault circuit breaker refuse changes. No framework/server scope. HF01 advertises SystemUI in recommended scope metadata for Vector discovery, while mutation defaults off.
- Notify import accepts an explicitly selected Vector ZIP or existing LSPosed text. It streams only named verbose/modules log entries and never extracts files, retains only valid closed events, deduplicates identical archive records, rejects conflicts, and bounds compressed/expanded data, entries, selected log size, lines and event count. Archive limits: 24 MiB compressed, 96 MiB expanded, 256 entries, 8 MiB per selected log, 250000 selected lines; record caps remain. No raw notification content or archive metadata is exported.

### Device procedure

Install the exact CI-bound APK, retain the existing working scopes, and verify AutoNotification identity in Notify; enabling the optional switch verifies SystemUI. The scope list advertises SystemUI; confirm it is selected in Vector on the exact supported build. First enable SystemUI to AutoNexus's scope with restoration **OFF**, then reboot or restart the target through the owner's normal recovery-safe mechanism. Post the same disposable HTML test; export Vector ZIP. `SYSTEM_RECEIVED` and `SHADE_BEFORE` show whether delivered extras still contain reviewed spans. If the extras are styled and visible characters match but the view is plain, turn on **Optional AxionOS HTML restoration** in Notify, allow the worker policy refresh, and post a new disposable notification. Check collapsed/expanded views and unrelated notifications. Compare `SHADE_AFTER` to visual rendering; verify lockscreen/redacted behavior remains original. If source extras are plain, this candidate cannot reconstruct lost spans; provide the new trace to choose a framework-side repair. To revert, disable the switch, remove SystemUI scope and restart SystemUI; keep other scopes. No automatic restarts or permission changes.

This is the HTML restoration/Vector import portion of AN-F1, not complete AN-F1: full editor redesign, listener reliability, query/channel enhancements and other roadmap items remain outstanding. JVM callback fixtures are not Android/Vector runtime acceptance.

### AN-F1-HTML-HF01 — device-informed restoration repair

Owner evidence (212 accepted, 212 duplicate, zero rejected): three SystemUI bind groups observed body and expanded-text masks 11 in delivered extras and mask 0 in private shade views; eight skip events and no restoration. This establishes post-delivery rendering loss, not the exact rejection guard. HF01 admits exact platform `SpannableStringBuilder` as well as existing immutable/SpannableString types, defensively snapshots bounded text/spans, preserves current characters and already-present styles, repeats row/privacy/policy checks immediately before mutation, and emits closed schema-2 reasons for skip and partially deferred color decisions. Schema 1 remains valid. No source text, raw span data, arbitrary CharSequence implementation or unreviewed source span is logged or injected. Unknown opaque background still suppresses color only. SystemUI is now a recommended scope entry; some managers may select recommended scopes automatically, so review the selection. The restore toggle remains off by default. Device visual acceptance is required.

Separate boot regression: Tasker 2026-11-29 21:09:07–21:09:19 records a Termux:Tasker action configured for 10 seconds, submission to `com.termux.tasker.FireReceiver`, wait `Plugin12`, then timeout. The separate `Plugin8` action had a configured 70-second timeout and its wait ended at 21:09:33 without the observed timeout marker; its result is not thereby proven. The available Tasker logs do not include AutoNexus HOST_DEADLINE/TT_TRACE evidence and do not distinguish disabled policy, expired window, unavailable cache, or guard mismatch. No timeout behavior or retry policy changed in this batch. Collect a Vector archive spanning boot (including Termux:Tasker and host traces); compare exact request/host ID, original/effective deadline, plugin receiver/result and callback before choosing a host fix. Do not replay possibly executed actions.

## HF02: framework-visible text

Owner HF01 evidence: received TEXT and BIG_TEXT mask 11, visible mask 0, rejected VISIBLE_TYPE. The precise class was not in the historical record. Accept only Spanned implementations defined by the platform interface's class loader in android.text, with bounded length/range checks and immutable copies. The source gate, exact original characters, reviewed span roster, contrast, origin and private-shade exclusions remain unchanged. Schema 3 adds a bounded verified representation to SHADE_BEFORE, or UNVERIFIED for other classes; old schemas remain readable. Verify actual visible formatting on the exact device.
