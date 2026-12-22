package com.mukuyujuniorschool.portal.shell;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * Source guards for native login defects confirmed 2026-12-22 (no
 * Robolectric in the unit setup; pure arithmetic is pinned in
 * PortalDesktopPolicyTest): rotation must refit the card, the
 * double-submit guard must live in the click handler (IME Done
 * reaches it via performClick, which ignores the disabled state),
 * and an error must re-enable Sign in immediately instead of
 * locking retry for the 15s safety timeout.
 */
public final class ShellLoginViewTest {

    private static String source() throws Exception {
        String relative = "app/src/main/java/com/mukuyujuniorschool"
                + "/portal/shell/ShellLoginView.java";
        File dir = new File(System.getProperty("user.dir"));
        for (int i = 0; i < 6 && dir != null; i++) {
            File candidate = new File(dir, relative);
            if (candidate.isFile()) {
                return new String(Files.readAllBytes(candidate.toPath()),
                        StandardCharsets.UTF_8);
            }
            dir = dir.getParentFile();
        }
        fail("source not found: " + relative);
        return "";
    }

    @Test
    public void rotationRefitsLoginCard() throws Exception {
        String src = source();
        assertTrue(src.contains("protected void onSizeChanged("));
        assertTrue(src.contains("loginCardWidthDp(widthDp)"));
        // No construction-time frozen width from display metrics.
        assertFalse(src.contains("widthPixels - dp(32)"));
    }

    @Test
    public void doubleSubmitGuardedInHandlerAndErrorReenables()
            throws Exception {
        String src = source();
        assertTrue(src.contains("if (submitting) return;"));
        assertTrue(src.contains("submitting = true;"));
        assertTrue(src.contains("isPlausibleLoginEmail(email)"));
        assertFalse(src.contains("email.contains(\".\")"));
        // showError re-enables for immediate retry.
        int showError = src.indexOf("public void showError(");
        assertTrue(showError >= 0);
        assertTrue(src.substring(showError).contains("reenableSignIn.run()"));
    }
}
