# Security and privacy invariants

1. Original Tasker plugin APKs, their licenses, preferences and task bundles are never modified, re-signed or bypassed.
2. Default **behavior OFF, root OFF, SystemUI OFF and system_server OFF** remain default invariants. A staged domain UI request cannot override them; AN-F1-HTML uses a separate explicitly authorized policy.
3. The four plugin scopes, exact existing Termux:Tasker host/Termux scopes, and optional SystemUI recommendation exist in `xposedscope`. No Android system/system_server scope or permission escalation. A manager may preselect recommended apps; remove SystemUI on unsupported builds. SystemUI observation requires exact build and explicit manager scope; mutation defaults off.
4. Two per-domain preferences are module-app-private (`MODE_PRIVATE`), schema-versioned and committed atomically. Unknown/newer/malformed data disables controls; never overwrite incompatible data to force a state.
5. No generic exported settings provider, cross-process preference share, external settings file, network telemetry or background service. The existing separate Termux:Tasker boot-timeout provider authenticates the exact Tasker identity; the AN-F1-HTML provider returns only a schema-pinned boolean to the authenticated exact SystemUI caller. Staged domain preferences do not activate hooks.
6. Local diagnostics include only package visibility, installed version and basic OS API/release. LSPosed activation is explicitly UNKNOWN in the companion app; don't misstate a requested switch as an effective hook.
7. No logging or sharing notification contents, accessibility trees, Tasker variables, script arguments, tokens or other sensitive payloads. Device screenshots and LSPosed logs must be reviewed/redacted before sharing.
8. No default clipboard copying or synthetic/log-masking native terminal UI. Devtool uses native plain/Rich stdout and `--no-clipboard`, respects NO_COLOR, CLICOLOR=0 and TERM=dumb.
9. No retry of an unknown-state Tasker command or AutoInput gesture without explicit user review; no permission, accessibility, MediaProjection or Direct Boot bypass.
10. Any future root or behavior adapter requires narrow privilege grants, authenticated IPC, version/ROM verification, opt-in, independent fault isolation, rollback and actual physical acceptance.
11. Debug APK artifacts are non-release test binaries, short-lived (7 days), bound to source SHA and packaged with SHA-256. No claim of release signing or device validity.
12. Native Devtool is the sole overlay mutation/delivery authority. No manual patches to the user's worktree, resets, rebases, force pushes, silent repins or destruction of native receipts.

## TT-F0 trace privacy

Only fixed stage/outcome enums, process category, local sequence and elapsed
time are emitted. No Tasker action content is read from intents or bundles.
Exact installed signing certificate, version name and code are attested before
method hooks install. The module never starts services, repeats commands,
grants `RUN_COMMAND` or claims that a local `signalFinish` return is accepted
by the Tasker host. See `docs/TERMUX_TASKER_IMPLEMENTATION.md`.

## TT-E1 configuration safety

- Enhanced editor is version and F-Droid signer gated to the original Termux:Tasker 0.9.0 main process. It never runs scripts, grants permissions, changes Termux policy or adds Tasker bundle fields.
- All inputs remain in-process, with bounded versioned Activity saved-state restoration; none enter read-only `TT_TRACE` logs.
- Back/Home cannot invoke the implicit stock Save while the enhanced editor is active. Discard marks the legacy cancellation flag. Original fallback preserves untouched native controls. Unknown serialized keys and unavailable numeric constants refuse enhanced Save.
- No root, SystemUI, automatic command replay, or Tasker host IPC rewriting is introduced.

## TT-E2 read-only editor affordances

- The argument preview uses the exact original v0.9.0 `ArgumentTokenizer` in the attested process, only after the operator taps Preview; the token strings remain solely on that screen. A failure to load or parse is not treated as successful validation and never affects Tasker save semantics. No clipboard or log export.
- The opt-in local script explorer enumerates at most 60 entries and five folder levels under the canonical Termux scripts directory; it rejects symlinks and escapes, performs no reads of file bodies and never requests root or Android permissions. It must report inaccessible paths rather than bypassing the plugin UID.
- Neither preview nor browsing transmits, executes, rewrites or automatically saves a Tasker action. All runtime `RUN_COMMAND` permissions, original serialization and fail-closed compatibility gates remain authoritative.

TT-E2 hardening: script navigation bounds total inspection to 256 entries, including rejected/symlink entries; it also refuses symlinked path components even when their destination stays inside the approved root. Enhanced-to-Original discards only its transient draft and does not write stock fields. Reopening reads latest stock fields to avoid stale draft overwrite. The handoff wrapper independently verifies package SHA-256 plus all changed-file hashes and preimages before calling native Devtool.

## AN-F0 boundary

Exact pinned normal-process observations only; six scoped Android builder/style observations are gated by the original build/post call stack. No argument/result/notification mutation, no third-party listener payload access, no editor bundle inspection, no new permissions or exported components. Closed bounded AN_TRACE records and explicit sanitized import/export; see [AN-F0](AUTONOTIFICATION_IMPLEMENTATION.md).

## AN-F1-HTML boundary

Exact SystemUI base APK, signer, version, build identity and reflected ABI are required. SystemUI is advertised for discovery; no system_server route. Private, unredacted, same-user, non-group notification row only; exact AutoNotification package and UID; shade state only; stale rows and unreviewed templates refuse. Only matching already-visible text gets reviewed missing spans, with contrast-safe opaque colors. No notification content, extras, action or visibility mutation, no raw log persistence. Provider reads fail closed, worker-only attestation and bounded policy cache, three-fault circuit breaker. Explicitly disable the setting, remove SystemUI scope and restart SystemUI to revert; no automatic system process restart.

HF02 stores only the pre-existing TT boot policy in MODE_PRIVATE device-protected storage; no commands, output or notifications. An absent locked-upgrade policy is unavailable, and a corrupt new policy never falls back to an older enabled setting. No Binder or disk work on the Tasker dispatch callback. Framework text representations must share the platform Spanned defining loader and namespace; unknown classes are not exposed in logs. Both Vector import routes are streaming, member/byte/line bounded, do not extract archives and export only validated records.
