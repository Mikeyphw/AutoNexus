# AN-F1A — enhanced original editor foundation

This split is limited to the owner-selected editor foundation. The cumulative R22 recovery remains the development source for AN-F1B (native semantics/diagnostics), AN-F1C (specialized composers) and AN-F1D (advanced transaction ownership and native testing). This change does not claim completion of the full AN-F1 roadmap.

| Promise | Production boundary | Maintained evidence |
|---|---|---|
| Exact admitted AutoNotification APK and policy | AnEditorPolicy, AnFullHooks | APK inventories; wrong-version and disabled-policy fixture modes |
| All 20 original editor activities, generic Material-style UI, sections, search, recent/favorite fields | AnEditorModel, AnEnhancedEditor | 20-activity menu roster, forged menu refusal, generic control/theme and model fixtures |
| Preserve original field controls and native serialization | AnEnhancedEditor, AnFullHooks | typed result parity, original control routing, linked output, serializer storage and deferred result fences |
| Draft review, rotation and opt-in encrypted recovery | AnDraftLifecycle, AnDraftKeys, AnDraftRecovery | draft/rotation, lost witness, passive startup, recovery, linked history and explicit restoration fixtures |
| Presets and bounded document import/export | AnPresetCatalog, AnPresetStore, AnPresetPanel, AnPresetTransfer | ownership/storage/codec, original document result routing, bounded input and rollback fixtures |
| Independent rollback | AnFullHooks | registration rollback at each editor hook and document hook failure |
| Existing HTML restoration and Termux:Tasker behavior | Existing source and tests retained | base regression suite; original entry routes preserved |

Local qualification commands (APK supplied separately; no redistribution):

- `python3 -B tools/verify_bootstrap.py --repo .`
- `python3 -B -m unittest discover -s tools -p 'test_*.py' -v`
- `python3 -B tools/qualification/an_foundation_fixture.py --apk /absolute/path/AutoNotification_4.3.14.apk --output /absolute/path/fresh.jar`

The JVM fixture exercises production Kotlin against synthetic Android/Xposed boundaries; APK inventory proves exact source ABI, not actual Android behavior. Hosted Gradle and physical device acceptance remain separate. No new notification/listener/Query/filter observers, fixture posting, specialized composers or advanced shared-preference ownership are exposed by this foundation. Native result fencing and linked restoration do not guarantee exclusive preference storage ownership. Full inventory reference and inert helper codecs are retained for compatibility; they do not activate deferred features.
