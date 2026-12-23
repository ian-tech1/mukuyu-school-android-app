package com.mukuyujuniorschool.portal.provisioning;

import android.content.Context;
import android.content.SharedPreferences;
import com.mukuyujuniorschool.portal.sync.SyncTime;

/**
 * Durable provisioning state machine (design sections 1.3, 6):
 * NOT_STARTED → CAPABILITIES → LOGIN → PIN_SETUP → BOOTSTRAP → DELTA →
 * VERIFY → READY, with FAILED carrying a distinct honest reason.
 * Persisted after every transition so an interrupted first sync
 * resumes instead of restarting or faking readiness. Failure states
 * never delete the database, outbox, token or key.
 */
public final class ProvisioningState {
    public enum Stage {
        NOT_STARTED, CAPABILITIES, LOGIN, PIN_SETUP, BOOTSTRAP, DELTA,
        VERIFY, READY, FAILED
    }

    private static final String PREFS = "mukuyu_provisioning_state";

    public Stage stage = Stage.NOT_STARTED;
    public String accountId;
    public String role;
    public String failureCode;
    public String failureMessage;
    public String updatedAt;

    private final SharedPreferences prefs;

    public ProvisioningState(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
    }

    /** Test seam. */
    ProvisioningState(SharedPreferences prefs) {
        this.prefs = prefs;
        load();
    }

    /**
     * READY is sticky for the enrolled account: a later re-setup,
     * resume or repair attempt that stops at CAPABILITIES/LOGIN/
     * BOOTSTRAP (or fails) must not destroy verified offline access
     * while the downloaded records, PIN and outbox are still on the
     * phone. That downgrade was a cold-start airplane dead end:
     * MainActivity only routes offline on READY, so one failed
     * online re-setup made the whole offline app unreachable.
     * A transition naming a DIFFERENT account still applies (new
     * enrolment owns the device from then on).
     */
    private boolean readyPreservedFor(String nextAccountId) {
        return stage == Stage.READY && accountId != null
                && (nextAccountId == null
                        || nextAccountId.equals(accountId));
    }

    public synchronized void transition(Stage next, String accountId, String role) {
        if (next != Stage.READY && readyPreservedFor(accountId)) {
            if (role != null) this.role = role;
            updatedAt = SyncTime.nowIso();
            save();
            return;
        }
        stage = next;
        if (accountId != null) this.accountId = accountId;
        if (role != null) this.role = role;
        failureCode = null;
        failureMessage = null;
        updatedAt = SyncTime.nowIso();
        save();
    }

    public synchronized void fail(String code, String message) {
        if (readyPreservedFor(null)) {
            // Keep READY; record why the refresh/resume failed so
            // status surfaces can name it without locking the user
            // out of records already verified on this phone.
            failureCode = code;
            failureMessage = message;
            updatedAt = SyncTime.nowIso();
            save();
            return;
        }
        stage = Stage.FAILED;
        failureCode = code;
        failureMessage = message;
        updatedAt = SyncTime.nowIso();
        save();
    }

    /**
     * True when records already downloaded on this phone may open
     * offline (cached session or PIN still gate the shell itself):
     * verified READY, or a resumable/FAILED stage left by a later
     * failed refresh on a device whose shell was already enabled by
     * an earlier READY and whose PIN record still belongs to this
     * account. An unfinished FIRST download (shell never enabled)
     * never qualifies, so partial data is not presented as ready.
     */
    public boolean canOpenDownloadedRecordsOffline(boolean shellEnabled,
            String pinEnrolledAccountId) {
        if (accountId == null || !accountId.equals(pinEnrolledAccountId)) {
            return false;
        }
        // Shell was enabled by an earlier READY: any later stage
        // (incl. CAPABILITIES/LOGIN from an interrupted online
        // re-setup) still has the downloaded records + PIN, so
        // offline must open them, never strand on setup.
        return stage == Stage.READY
                || (shellEnabled && stage != Stage.NOT_STARTED);
    }

    /** True when a previous run stopped mid-provisioning and can resume. */
    public boolean isResumable() {
        return stage == Stage.BOOTSTRAP || stage == Stage.DELTA
                || stage == Stage.VERIFY || stage == Stage.FAILED;
    }

    private void load() {
        String saved = prefs.getString("stage", null);
        if (saved != null) {
            try {
                stage = Stage.valueOf(saved);
            } catch (IllegalArgumentException ignored) {
                stage = Stage.NOT_STARTED;
            }
        }
        accountId = prefs.getString("accountId", null);
        role = prefs.getString("role", null);
        failureCode = prefs.getString("failureCode", null);
        failureMessage = prefs.getString("failureMessage", null);
        updatedAt = prefs.getString("updatedAt", null);
    }

    private void save() {
        prefs.edit()
                .putString("stage", stage.name())
                .putString("accountId", accountId)
                .putString("role", role)
                .putString("failureCode", failureCode)
                .putString("failureMessage", failureMessage)
                .putString("updatedAt", updatedAt)
                // Synchronous: an async apply() lost on process death
                // left the setup screen believing enrolment had never
                // started, so Check again could not resume it.
                .commit();
    }
}
