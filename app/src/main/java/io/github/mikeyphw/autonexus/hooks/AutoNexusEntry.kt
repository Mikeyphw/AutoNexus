package io.github.mikeyphw.autonexus.hooks

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.mikeyphw.autonexus.autoinput.AiHooks
import io.github.mikeyphw.autonexus.autonotification.AnHooks
import io.github.mikeyphw.autonexus.autonotification.AnFullHooks
import io.github.mikeyphw.autonexus.autonotification.AnShadeHooks
import io.github.mikeyphw.autonexus.autonotification.AnSystemIdentity
import io.github.mikeyphw.autonexus.core.DomainRegistry
import io.github.mikeyphw.autonexus.core.RuntimeGate
import io.github.mikeyphw.autonexus.core.Domain
import io.github.mikeyphw.autonexus.termuxtasker.ReadOnlyTraceHooks
import io.github.mikeyphw.autonexus.termuxtasker.TaskerHostHooks
import io.github.mikeyphw.autonexus.termuxtasker.TermuxExecutionHooks
import io.github.mikeyphw.autonexus.termuxtasker.PinnedTargets

/** Legacy entrypoint compatible with LSPosed implementations accepting Xposed API 82. */
class AutoNexusEntry : IXposedHookLoadPackage {
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        // Optional exact-build SystemUI adapter; not a recommended/default scope.
        if (lpparam.packageName == AnSystemIdentity.target.pkg) { AnShadeHooks.arm(lpparam); return }
        // These two additional scopes serve only the Termux:Tasker domain. No global framework/system scope.
        if (lpparam.packageName == PinnedTargets.TASKER.pkg) { TaskerHostHooks.arm(lpparam); return }
        if (lpparam.packageName == PinnedTargets.TERMUX.pkg) { TermuxExecutionHooks.arm(lpparam); return }
        val domain = DomainRegistry.forPackage(lpparam.packageName) ?: return
        // Bootstrap health event only. Never log variables, notification text or script paths.
        XposedBridge.log("AutoNexus bootstrap scoped: ${domain.packageName} (behavior inactive)")
        // Version+signer gated observational hooks; no behavioral modification or command replay.
        if (domain == Domain.TERMUX_TASKER) ReadOnlyTraceHooks.arm(lpparam)
        if (domain == Domain.AUTO_NOTIFICATION) AnHooks.arm(lpparam)
        if (domain == Domain.AUTO_NOTIFICATION) AnFullHooks.arm(lpparam)
        if (domain == Domain.AUTO_INPUT) AiHooks.arm(lpparam)
        if (!RuntimeGate.mayInstallBehaviorHook(lpparam.packageName)) return
        // Intentionally empty: no hooks can be registered until a reviewed milestone.
    }
}
