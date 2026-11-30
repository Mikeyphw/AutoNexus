# Termux:Tasker current implementation — TT-F0 + TT-E1 + TT-E2

## Verified source and compatibility boundary

The original user-supplied Termux:Tasker v0.9.0 APK SHA-256 is `f8cd889f9987759bcaeb68b8a8ba337085b5938b97a5cd9f05a4e610d411ef5e`. Its F-Droid signing certificate SHA-256 is `228fb2cfe90831c1499ec3ccaf61e96e8e1ce70766b9474672ce427334d41c42`. TT-E1 only hooks `com.termux.tasker` in its **normal editor process**, after TT-F0's versionCode `1002`, versionName `0.9.0`, package and signature attestation. An incompatible build retains the original editor.

## TT-E1 implemented: original editor bridge

The source implementation adds an *in-process Android dialog* to the original `EditConfigurationActivity`, not a replacement Termux:Tasker APK or an exported companion service. A button on the original configuration form reopens it. The modal opens by default after its original activity completes `onCreate` and binds to the original 0.9.0 field IDs:

- Command: executable, arguments (literal string), working directory, stdin.
- Execution: in-terminal, session action, custom background log level.
- Results: wait-for-result and an explanation of Tasker's host timeout / output variables.
- Diagnostics: safe explanations of plugin-side TT-F0 stages and a clear admission that host acceptance is unverified.

Draft editing is local only. **Validate & Save** checks nonempty executable, conservative size limits, numeric values against installed Termux constants, unknown serialized Tasker keys, and defers `%variables`. If validation succeeds, the editor updates the *original* v0.9.0 widgets and `mStdin`, then invokes the original activity's `finish()`, allowing the original plugin to create the Locale/Tasker bundle, string blurb, replacement-key list and result-variable metadata. It does not serialize the plugin action itself or inject a new key.

**Discard** explicitly sets the original activity's `mIsCancelled`, returns `Activity.RESULT_CANCELED` and finishes without a modified action. **Original** discards any uncommitted enhanced draft (with confirmation) and returns the original activity. **Keep Editing** leaves the draft. While enhanced mode is active, intercepted Back/Home cannot silently invoke the original `finish()` and save. When enhanced mode is disabled, stock editor behavior is left unchanged.

The injected Activity captures transient draft state using a versioned, bounded Android `onSaveInstanceState` Bundle, with no cross-package preference or file storage. The bridge fails closed if the stock field IDs or original methods are unavailable. Unknown action keys and unavailable numeric bounds prevent enhanced Save, with a visible Original fallback. Original Tasker/Termux permissions and script path policies are never bypassed.

**NO FULL EDITOR CLAIM:** TT-E1 provided a source-level bridge for the eight original fields, before TT-E2's opt-in read-only browser and original-tokenizer preview. Even with TT-E2, there is no complete file manager, dynamic icon/theme system, runnable safe-test studio or visually redesigned multiple-screen configuration. All new TT-E2 behavior remains pending hosted and device acceptance.

## TT-E2 implemented: optional Argument, Script and Result Studio

- An **explicit Preview arguments** action calls the installed, pinned `com.termux.tasker.ArgumentTokenizer.tokenize(String)` via classloader reflection. Nothing is parsed or normalized by AutoNexus. The preview shows at most 64 tokens and 8,192 input characters; oversized/malformed content or unavailable original parsing fails closed. Preview data stays in the foreground editor UI, appears only after a tap, is never logged/exported, and does not alter the raw arguments. `%variables` remain unresolved and are identified as such.
- **Browse Termux scripts** and **Choose working directory** explicitly enumerate only the standard `~/.termux/tasker` path using the original process's existing filesystem rights. Bounded listing (60 entries, five levels), symlink exclusion, canonical parent containment and asynchronous UI updates prevent privilege escalation and directory traversal. Selection stages a text value; the operator must still press Save. If the plugin cannot read Termux private files, the browser reports the limitation, does not attempt root, and preserves manual/Original entry. No files are opened or executed.
- The two mode-specific numeric controls are hidden/shown as whole field groups without clearing their staged data. Result help distinguishes `%stdout`, `%stdout_original_length`, `%stderr`, `%stderr_original_length`, `%result`, `%err`, `%errmsg`, and pending vs observed callback boundaries.
- The original stock `finish()` remains the **only serialization** mechanism. No extra keys are added to Tasker bundles, no pending intent or service dispatch is modified, no script is retried.

**NO FULL EDITOR CLAIM:** TT-E2 adds capability without the complete roadmap's semantic test studio, safe external path chooser, sampled result inspector, script favorites or root-assisted diagnostics. A script browser in the plugin UID cannot promise access to Termux-private folders.

## TT-F0 read-only IPC trace preserved

Receiver entry/exit (`:background`), dispatch helper return, result-service/return-helper events, and local `signalFinish` outcomes remain the TT-F0 closed-enum, process-local, bounded and redacted observations. No scripts, paths, arguments, stdin/stdout/stderr, Tasker variables, Bundle contents or exception messages are logged. Only stage and local duration are observed.

**NO IPC FIX CLAIM:** TT-E1 does not modify ordered broadcasts, PendingIntent, service execution, host callbacks or the Tasker host. `signalFinish()` returning true does not prove Tasker accepted the completion. Shell commands are **never** automatically replayed.

**NO PHYSICAL DEVICE TRACE CLAIM:** No source-level check, hosted build, stub compile or APK artifact proves the injected Activity or original Tasker task can save/load in the real LSPosed environment. This milestone still requires installation and physical acceptance.

## Device acceptance checklist

1. From the exact PR HEAD, verify `source-commit.txt` and debug APK hash before installing. Confirm plugin v0.9.0, versionCode 1002, and the specified F-Droid signer. In LSPosed, scope **only** `com.termux.tasker` for this domain; restart target processes.
2. Open an existing Tasker → Plugin → Termux:Tasker configuration. Verify all eight fields match original values. Unchanged Save must preserve action behavior and result variables. Compare original vs enhanced save where possible; do not infer equality merely from a successful dialog close.
3. Edit a harmless test action. Verify literal arguments, stdin including null/empty, both mode-specific numeric options, wait-for-result, `%variables`, out-of-range values, unknown keys, and excess-size guards. Verify rollback, Discard, Back/Home, Original fallback, orientation change and large font/keyboard usability.
4. Remove the LSPosed scope and confirm the original editor remains operational. Confirm no extra app permissions, provider, receiver, service, root helper, SystemUI scope or changed runtime command behavior.
5. To investigate original "plugin did not respond" symptoms, use one explicitly requested harmless Tasker run **once**. Collect redacted TT_TRACE events, their process/stage/elapsed time, the Tasker host error time and user-unlock state. Missing callbacks are not proof the command never executed.

Physical acceptance is separate from hosted build success, native Devtool receipt, and production release qualification. No specific IPC repair may be enabled until the missing stage has been verified on the device.

### TT-E2 editor transition and browse hardening

Selecting Original abandons staged enhanced-only values and keeps the current stock widgets unchanged. Reopening Enhanced first re-reads current stock fields (including stdin, terminal/result toggles and hidden-mode values) rather than recovering its previous enhanced draft. Original-vs-enhanced discard decisions compare against current stock fields. The editor-state bridge has JVM regression tests for stale-draft and reopened-stock behavior. Read-only script scanning examines at most 256 directory entries total, including skipped symlinks, displays at most 60, caps depth at 5, and refuses symlinked intermediate directories. Native command execution, IPC completion and Tasker result bundle serialization are unchanged.

## TT-F0 opt-in LSPosed evidence review (source prepared; device acceptance pending)

The existing pinned `com.termux.tasker` hooks record process-local, redacted
`AutoNexus TT_TRACE` phase events. They do **not** intercept a Tasker host
broadcast before the plugin process starts. Version/certificate gating and the
original command/Locale protocol are unchanged.

The AutoNexus companion's **Termux:Tasker** screen offers an explicitly initiated
Android document picker to open an already-exported LSPosed text log. It reads a
maximum of 512 KiB, inspects at most 12,000 lines / 1,024 characters per line,
and accepts at most 320 exactly formatted `schema=1` process-local trace events.
No background log access, clipboard access, unrestricted filesystem reads, root
execution or new storage permissions are involved. Unknown or oversized content
is rejected; clipping is reported as incomplete evidence, not as proof of
non-delivery. Raw log lines are never saved in application preferences or copied
to another file. The operator can explicitly use the Android document picker to
save **only** sanitized enum counts and fixed diagnostic wording.

Recommended physical evidence sequence:

1. Record **installed** Tasker, Termux, Termux:Tasker, ROM/API, root provider,
   LSPosed version/scope, signer identity and first-unlock state. Compare the
   original 0.9.0 plugin identity against the pinned certificate. Do not replace
   the original application or grant permissions automatically.
2. Trigger a single already-configured harmless Tasker action with explicit
   operator approval. Do not repeat a command if it might have executed.
3. Export the LSPosed log through the manager, open it in the companion's
   Termux:Tasker tab, and inspect the bounded phase summary. Export the redacted
   enum-only report only if needed. Keep the original private log under user
   control; redact it before sharing.
4. Collect independent Tasker host error/dispatch evidence and Termux service
   receipt if possible, along with timestamps and boot state. A plugin-only
   `RECEIVER_ENTER` proves invocation, but a missing one does not prove host
   non-delivery. `CALLBACK_RETURN` does not prove Tasker accepted completion.
5. Correlate the independent sources manually. **Process-local sequence values
   must not be treated as cross-process execution IDs.** Report genuine
   unknown stages rather than guessing. Only then consider narrow, safe TT-F1
   IPC behavior changes.

**NO IPC FIX CLAIM. NO FULL EDITOR CLAIM. NO PHYSICAL DEVICE TRACE CLAIM.**
This overlay supplies an evidence-review interface and JVM/security regressions,
not a claimed hardware diagnosis or executed script. TT-F1's full UI and any
optional host/Termux adapter remain separately gated by evidence and tests.

## TT-F1 UI and startup-safety consolidation (source prepared; hosted/device checks pending)

- The enhanced Activity now uses a five-section native Android editor
  (Command / Execution / Results / Startup / Diagnostics), adaptive dark/light
  colors, larger accessible tap targets and **fixed Save / Original / Discard**
  controls. Previous eight-field stock serialization, unchanged raw arguments,
  per-mode values and transient restoration remain authoritative.
- Executable and working-directory controls are again `AutoCompleteTextView`
  when the **original v0.9.0 editor provides its typed `ArrayAdapter<String>`**.
  The original suggestions are copied into a separate local adapter; bounded on-type
  refresh uses the existing plugin UID under the approved scripts root. No privileged background indexing, shell
  history, new provider, or secondary Termux process is used. When unavailable,
  a normal editable field is shown. The original autocomplete remains available
  using **Original**.
- The **Select executable** and **Select working directory** buttons always
  open an explicit chooser. Browse is read-only, limited to the original
  scripts directory and existing plugin UID permission. If inaccessible, the
  dialog offers a working **Enter path** fallback, with an immediate visible
  explanation. Staged paths are not executed, interpreted as SAF content URIs,
  or written to stock widgets until explicit Save.
- Startup status explicitly distinguishes device unlocked from **Termux
  service readiness UNKNOWN**. The observed same-action boot failure and later
  manual success justify an optional *Tasker-side* boot Wait (about 180 seconds
  as an initial diagnostic, tunable) before dispatch. AutoNexus cannot safely
  pause Tasker's already-sent ordered broadcast or reconstruct a Tasker profile
  using only this plugin's Activity hook. No automatic shell or callback replay
  occurs. A verified Tasker-side integration and device evidence are still
  required for a fully automatic readiness gate and for TT-F1 IPC acceptance.
- This is an incremental implementation **inside TT-F1**, not another roadmap
  milestone. Future real-device testing must check original autocomplete,
  path chooser on both accessible and inaccessible UIDs, section persistence,
  validation/footer visibility, dark/light, accessibility font scale,
  orientation/Back/Home, exact original Locale Bundle and failed boot handling.


### TT-F1 autocomplete/device correction (v0.6.1-tt-f1-paths)

The previous injected editor captured original adapter contents before the user typed;
the original v0.9.0 app dynamically expanded `$PREFIX/` and `~/`, whereas injected
`EditorPathSuggestions` treated those prefixes literally under `~/.termux/tasker`.
The updated enhanced editor resolves only these explicit original Termux aliases,
scans a bounded number of names on a background thread, and invokes its own
`AutoCompleteTextView.showDropDown()` after updating matches. It also supports
absolute paths confined to known Termux home/prefix roots and relative script
paths within the approved Tasker script root. It never evaluates arbitrary shell
variables or Tasker `%variables`. It never runs commands or requests root.

The explicit script chooser can follow **only** symlinks whose fully resolved
target stays inside the approved canonical scripts root. External aliases remain
blocked. If the plugin UID cannot access a target directory, no fictional
completions are shown; the original app/manual entry remain available. The
Tasker host and original plugin retain exclusive control over path validation,
command dispatch, callback processing and serialization.

**Device acceptance required:** Confirm `$PREFIX/bin/py`, `~/`, a relative script
name and directory suggestions appear while typing; verify dropdown selection
stages a path without silently saving; check internal/external symlink negatives;
ensure stock editor is unaffected on Original/Discard and no root is requested.
No physical access or IPC boot fix is claimed by this editor correction.

### TT-F0/F1 host deadline and service observation candidate

The exact supplied Tasker 6.7.9 (5455), Termux 0.119.0-beta.3 (1022)
 and Termux:Tasker 0.9.0 (1002) APKs were independently inspected for
 signing-block signatures, chunked content digests, manifests and DEX methods.
The runtime adapter pins package, version, version code, signer, APK length,
 SHA-256, single-base-APK layout and reflected method types. Unknown/split/updated
 APKs retain stock behavior; this is not a compatibility claim for all 6.7.9 builds.

The separate opt-in settings default to disabled, +60 seconds and a 300-second
 elapsed-since-boot window. Allowed extra seconds are 0–600; boot windows are
 1–1800. Tasker settings are read through one authenticated, read-only provider
 after credential-protected storage is available. Binder UID, exact calling
 package, sole package ownership and signer/version must match. The worker's
 settings cache expires after five seconds; no disk or Binder reads occur on the
 Tasker deadline registration thread. Missing settings or attestation leave
 original timing intact. Initial requests may precede asynchronous attestation.

`ExecuteService.e4(c,ln,Bundle)` identifies a frame. The existing `oo$c.c` hint
 and exact FireReceiver component must match. Only the synchronous matching
 `E0(String,int)` wait registration can extend the existing hint and original
 finite seconds. Its existing `Plugin<ID>` key, untouched milliseconds hint,
 same instance and nonexisting wait are required. 0, negative values, 3600
 (special host sentinel), Int.MAX_VALUE, ambiguous IDs, stale settings and
 overflow are excluded. If registration fails, the old hint is restored;
 original host exception semantics are preserved. No action, result or callback
 is synthesized, replayed or modified. No persisted Tasker action is rewritten.

Host traces include submission/return, registered deadline, expiry/removal,
 callback entry/return and matched result-handler observation. The deadline
 event records bounded original/effective seconds. Termux traces accept only
 the exact plugin creator package/UID for result-bearing PendingIntent requests,
 and correlate service/result processing locally. Existing plugin completion
 IDs may link host/plugin events if unique and clock compatible; Termux sequence
 remains local. Legacy schema-1 plugin records are still emitted for old tools;
 schema-2 carries optional existing host ID and deadline metadata. Old collector
 versions may ignore schema-2; the companion imports explicitly selected LSPosed
 text and sanitized ten-column legacy or twenty-two-column extended tt_trace.tsv
 exports. A schema-2-capable collector is required to preserve new fields. A matched handler return is not proof of command
 success. No direct system_server instrumentation or Thanox configuration
 changes are made. OS queue deferral remains an inference until independently
 observed. No physical Android acceptance or complete TT-F1 claim is made.

## TT-F1-BOOT-HF02

The owner Vector archive shows one boot with 10→70 and 70→130 second extensions and a later boot with 10→10 and 70→70. Host ID 12 in the latter boot expired before receiver entry, then returned late. This proves delayed delivery and unchanged deadline, not the reason the old policy failed. A private device-protected policy contains only the original boolean and bounded numeric settings, migrated from credential-protected preferences after first unlock. Existing disabled/invalid/unavailable policies cannot become enabled automatically. The caller-authenticated read-only provider is direct-boot-aware; no new permission or package scope. Refresh on one dedicated worker, starting before callback publication, with one-second cadence and the existing five-second freshness limit; a failed/stale read cannot extend a request. HOST_SETTINGS reports refresh transitions and HOST_POLICY reports linked plan decisions; HOST_DEADLINE remains actual registration evidence. No dispatch wait, command replay, new bundle key or callback retry.

After installing, open the companion once while unlocked, confirm and save the existing opt-in, and reboot. Export one Vector ZIP; both panels use the shared streaming reader. Compare the actual deadline and host policy reason for a non-destructive single test. The precise old boot-policy failure remains unproven; physical verification is required.

### Combined HF02 CI hotfix
Migration uses the normal credential-protected context only while the user is unlocked. A device-protected context with no committed device policy refuses migration until the unlocked app initializes it; a valid existing device policy remains available during Direct Boot. Use only public SDK APIs. The provider authentication and timeout decision rules are unchanged.
