# Native Android Stage 1 Foundation

This stage adds the guarded native host without replacing the production desktop portal.

## Contract boundary

`NativeWorkspaceDto` accepts only a server-authorized JSON handoff containing `me` and `roleAccess`. The required actor identity fields are `id`, `email`, `fullName`, `role`, and `active`. Roles outside the website contract are rejected. The handoff contains no password and no placeholder school or actor identifiers.

`NativeSessionStore` persists only the validated workspace handoff. It is not an authentication system and does not replace the server session or token lifecycle. A future versioned native API client must refresh and revoke this handoff when the server session changes.

## Tab registry

`NativePortalTab` contains all 16 portal views and mirrors the website `visibleViews` rules for role, role-access policy, deputy responsibilities, and staff privilege. A tab is never shown from a label alone; it is derived from the validated active workspace.

## Cutover behavior

`MainActivity` remains the default entry point and continues to render the existing desktop-mode WebView. The native host is available only through the explicit `use_native_portal` feature flag or an authenticated future handoff. Without a validated handoff, the native host shows a pending state and offers the normal desktop portal fallback.

The native host currently renders foundation status rather than pretending that a tab is complete. A tab becomes normal only after its typed repository, Room mapping, offline policy, mutation/conflict contract, and parity tests are delivered in the staged rebuild.

## Validation status

The Android build could not be compiled in this sandbox because no Android SDK is installed. GitHub Actions remains the authoritative build and release validation environment. No release APK is claimed from this stage.
