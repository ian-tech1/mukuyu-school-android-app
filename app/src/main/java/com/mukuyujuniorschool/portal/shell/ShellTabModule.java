package com.mukuyujuniorschool.portal.shell;

import android.view.View;

/**
 * Contract for a native tab module owned by another tranche
 * (learners, reports). Implementations must be public classes with a
 * public no-argument constructor at the exact names in
 * {@link ShellRoutes} so the shell can load them reflectively without
 * a compile-time dependency on work that lands separately.
 *
 * <p>Rules for implementers: build the view from
 * {@link ShellModuleContext} only; do database work off the main
 * thread (the structured database forbids main-thread queries); honour
 * {@code context.readOnly} (native-readonly-offline routing) by
 * disabling writes with an honest message; never claim offline
 * readiness the readiness verifier has not granted; keep 48dp touch
 * targets and TalkBack labels (Redmi 14C is the acceptance device).
 */
public interface ShellTabModule {
    View createView(ShellModuleContext context);
}
