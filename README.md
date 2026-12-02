# AutoNexus

**One LSPosed companion APK, four independently bounded Tasker-plugin domains.** AutoNexus does not rebuild, patch, re-sign, replace, or bypass licenses for the original applications.

## Current implementation

| Domain | Reference package/version | Implemented behavior |
|---|---|---|
| AutoNotification | `com.joaomgcd.autonotification` 4.3.14 / 182 | **AN-F0 + AN-F1A–D:** exact-APK observations, original enhanced editors, native diagnostics, typed transactions and owned disposable fixtures; optional pinned SystemUI span restoration |
| AutoInput | `com.joaomgcd.autoinput` 3.0.12 / 104 | **AI-F0:** exact-APK read-only action/query/gesture/service/editor observation and redacted trace import; no action or editor mutation |
| AutoTools | `com.joaomgcd.autotools` 2.3.19 / 197 | Package status and inert scope only; no editor/JSON changes |
| Termux:Tasker | `com.termux.tasker` 0.9.0 / 1002, exact F-Droid signing certificate | **TT-F0:** read-only IPC-stage traces and companion readiness diagnostics. **TT-E1:** in-process, signer/version-gated enhanced editor covering all eight original fields |

The AutoNexus Material 3 companion shows independent private, versioned **staged requests**, installed-package comparisons and local-only diagnostics. Companion switches do not grant privileges or enable shell/IPC changes. LSPosed scope activation is manual and cannot be inferred from the companion UI.

**TT-E1 enhanced editor** appears inside the original Termux:Tasker configuration activity after it loads, not as a new Tasker plugin or replacement APK. It offers Command, Execution, Results and Diagnostics; edits are staged locally. **Validate & Save** delegates Locale/Tasker bundle creation to the original activity. **Discard**, **Keep Editing**, and **Original editor** fallback make the save intent explicit. Unknown action keys and unverified numeric ABI refuse enhanced Save. Back/Home cannot silently save while enhanced mode is active. Rotation restoration is transient and bounded. The original UI remains the fallback if hooks or compatibility checks fail.

**TT-F0 trace** records only fixed receiver/dispatch/result/callback stages, local outcomes and durations in the LSPosed manager's logs. Neither the editor nor the trace logs command paths, arguments, stdin/stdout, Tasker variables or secret data. Tracing does not establish Tasker host acknowledgment.

**Not implemented:** AutoInput AI-F1 full editors and reliability layer, AutoTools behavior, conditional further SystemUI/root adapters, shared hardening and release signing. AN-F1A–D are merged; integrated physical acceptance remains outstanding. AN-F1-HTML is a bounded optional SystemUI rendering repair candidate, not full AN-F1 acceptance. TT-F0/F1 includes host/Termux observations, a scoped opt-in boot-window timeout extension, improved editor and bounded diagnostics; it does not replay commands. See [AutoInput AI-F0 implementation](docs/AUTOINPUT_IMPLEMENTATION.md), [TT implementation](docs/TERMUX_TASKER_IMPLEMENTATION.md) and the [four full domain roadmaps](docs/ROADMAP_INDEX.md).

## Build and hosted checks

Current debug version: **0.8.0-an-f0 (versionCode 9)**. Requirements: JDK 17, Android SDK 36 (`compileSdk` and `targetSdk` 36; `minSdk` 26), Gradle 8.13, Android Gradle Plugin 8.13.2, Kotlin/Compose compiler plugin 2.3.21, Compose BOM 2026.06.01 and activity-compose 1.13.0. The historical Xposed API `de.robv.android.xposed:api:82` is **compileOnly**, never shipped as framework implementation classes.

```sh
python3 tools/verify_bootstrap.py --repo .
python3 -m unittest discover -s tools -p 'test_*.py' -v
gradle :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --no-daemon --stacktrace
python3 tools/verify_bootstrap.py --repo . --apk app/build/outputs/apk/debug/app-debug.apk
```

The GitHub Actions `AutoNexus Android source gate` checks out the **exact PR HEAD**, runs these mandatory checks, and uploads the debug APK plus SHA-256/source identity for **seven days** when green. CI's bounded Maven 429 retry never converts compile, test, lint or exhausted-network errors into successes. Hosted build, physical LSPosed loading, native Devtool CI qualification and release signing are distinct evidence levels; previous HEAD success does not prove a new overlay passed.

## Native delivery and security

All repository changes must use the latest verified compatible native **Mikeyphw/devtool Launcher v3.1+** from current `main` (no Devtool commit pin): verify the named target feature branch, origin, immutable target HEAD/tree, every modified preimage blob, and the runtime launcher HEAD/tree/schema and payload identities dynamically; native validation, atomic commit, durable session, authorized push and PR/CI observation. Never replace native application with manual file copying, force-push, rebase, reset or discarded receipts. After `LAUNCHER_V3_COMMITTED`, resume the session rather than reapplying the package. See [Devtool delivery](docs/DEVTOOL_DELIVERY.md) and [validation](docs/VALIDATION.md).

No root operations, permission grants, system_server scope, Tasker bundle keys or automatic command replays are introduced. AN-F1-HTML adds one authenticated read-only boolean settings provider; SystemUI is advertised for manager discovery; explicit SystemUI scope and opt-in are both required, with default mutation OFF. Termux:Tasker TT-E1 is a separately scoped **UI-only** enhancement, not an IPC or shell behavior change. See [security](docs/SECURITY.md).

## Termux:Tasker TT-E2 — argument, script and result studios

This proposed milestone builds on the TT-E1 original-serializer bridge. It adds an explicitly revealed preview using the original attested v0.9.0 `ArgumentTokenizer` (not a shell parser), bounded read-only navigation of Termux's scripts folder **only if accessible to the plugin UID**, mode-specific field visibility without erasing values, and accurate Tasker result-variable/acknowledgment help. No browsing, parsing, script execution, clipboard operation, or permission change happens automatically.

**Compatibility and evidence:** Source tests and local JVM stub compilation are distinct from hosted Android CI and real-device acceptance. The Termux:Tasker unresponsive-action IPC failure remains unmodified pending a redacted two-sided device trace. The original editor, original Locale bundle serializer, unknown-key guards and safe-off gates remain intact.

TT-E2 native delivery hardening: discarded enhanced drafts never overwrite edits made in the Original editor; reopening Enhanced re-snapshots original fields. Script browsing is opt-in/read-only, capped to 256 scanned entries and 60 displayed, and rejects symlink traversal. Use the reviewed native Devtool delivery script (current main dynamically, no Devtool SHA lock).

### Termux:Tasker TT-F1 editor candidate

The in-process editor now restores stock v0.9.0 path autocomplete when its
adapter is available, supports non-privileged manual path fallback, and presents
five accessible sections with fixed controls and adaptive colors. Boot/first-
unlock failures remain evidence-gated; the Startup section provides an opt-in
Tasker Wait setup, **not** a script replay or host-ready guarantee. Native
Devtool delivery, hosted CI and actual Android/LSPosed acceptance must be
recorded independently before calling this implementation released.


**TT-F1 path autocomplete correction:** v0.6.1 restores the original editor's
`$PREFIX/` / `~/` completion syntax in AutoNexus without root, and permits
bounded in-root symlink navigation. No Tasker host IPC or script execution changes.

### AN-F0 and the existing Termux:Tasker baseline

See [AutoNotification AN-F0](docs/AUTONOTIFICATION_IMPLEMENTATION.md). TT-F0/F1 and the test-only CI repair were merged in PR #1; the owner reported successful editor/runtime tests and resolved startup non-response with the opt-in host extension. This is user-reported device feedback, not completed formal acceptance. AN-F0 leaves all Termux:Tasker runtime source unchanged. Owner Vector export preserved spans through posting, but visual rendering was plain. AN-F1-HTML tests delivered extras vs bound text and restores only missing reviewed spans onto exactly matching private shade text.

AutoInput AI-F1A adds an exact-APK, in-place native preference browser. Use **AutoNexus · Enhanced editor** from supported original Tasker configuration activities. See [implementation and limits](docs/AUTOINPUT_IMPLEMENTATION.md).
