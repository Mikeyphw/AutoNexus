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

**AN-F1 is intentionally not enabled:** no HTML mutation, replacement editor,
listener rebind, QS/root change or shared release is claimed. The first actual
style-loss boundary must be established on-device before a modifying hook is
chosen. Hosted Android/Compose/JVM/lint, physical-device, CI24 and release
qualification are independent; JVM stubs exercise real callback code but not
Android/LSPosed ABI or actual device rendering.
