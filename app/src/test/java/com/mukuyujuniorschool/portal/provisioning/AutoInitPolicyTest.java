package com.mukuyujuniorschool.portal.provisioning;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Auto-init after online login (rebuild tranche A): no manual
 * Offline tap. Only the first-ever enrolment needs user input
 * (PIN choice + password once); READY and resume are automatic,
 * and another account's enrolment is never disturbed.
 */
public final class AutoInitPolicyTest {
    private static AutoInitPolicy.Action decide(
            ProvisioningState.Stage stage, String enrolled,
            String detected, boolean online) {
        return AutoInitPolicy.decide(stage, enrolled, detected, online);
    }

    @Test
    public void firstOnlineLoginOpensSetupAutomatically() {
        assertEquals(AutoInitPolicy.Action.OPEN_SETUP, decide(
                ProvisioningState.Stage.NOT_STARTED, null, "usr_1", true));
        assertTrue(AutoInitPolicy.needsUserInput(
                AutoInitPolicy.Action.OPEN_SETUP));
    }

    @Test
    public void readySameAccountNeedsNoInput() {
        assertEquals(AutoInitPolicy.Action.ALREADY_READY, decide(
                ProvisioningState.Stage.READY, "usr_1", "usr_1", true));
        assertFalse(AutoInitPolicy.needsUserInput(
                AutoInitPolicy.Action.ALREADY_READY));
    }

    @Test
    public void interruptedBootstrapResumesAutomatically() {
        for (ProvisioningState.Stage stage : new ProvisioningState.Stage[]{
                ProvisioningState.Stage.BOOTSTRAP,
                ProvisioningState.Stage.DELTA,
                ProvisioningState.Stage.VERIFY,
                ProvisioningState.Stage.FAILED,
                ProvisioningState.Stage.PIN_SETUP}) {
            assertEquals(stage.name(), AutoInitPolicy.Action.RESUME_BOOTSTRAP,
                    decide(stage, "usr_1", "usr_1", true));
        }
        assertFalse(AutoInitPolicy.needsUserInput(
                AutoInitPolicy.Action.RESUME_BOOTSTRAP));
    }

    @Test
    public void differentAccountPreservesExistingEnrolment() {
        assertEquals(AutoInitPolicy.Action.ACCOUNT_MISMATCH, decide(
                ProvisioningState.Stage.READY, "usr_1", "usr_2", true));
        assertEquals(AutoInitPolicy.Action.ACCOUNT_MISMATCH, decide(
                ProvisioningState.Stage.BOOTSTRAP, "usr_1", "usr_2", true));
        assertFalse(AutoInitPolicy.needsUserInput(
                AutoInitPolicy.Action.ACCOUNT_MISMATCH));
    }

    @Test
    public void offlineOrNoLoginWaitsForNextOnlineLogin() {
        assertEquals(AutoInitPolicy.Action.WAIT, decide(
                ProvisioningState.Stage.NOT_STARTED, null, "usr_1", false));
        assertEquals(AutoInitPolicy.Action.WAIT, decide(
                ProvisioningState.Stage.NOT_STARTED, null, null, true));
        assertEquals(AutoInitPolicy.Action.WAIT, decide(
                ProvisioningState.Stage.READY, "usr_1", "  ", true));
    }

    @Test
    public void failedBeforeEnrolmentRetriesSetup() {
        assertEquals(AutoInitPolicy.Action.OPEN_SETUP, decide(
                ProvisioningState.Stage.FAILED, null, "usr_1", true));
        assertEquals(AutoInitPolicy.Action.OPEN_SETUP, decide(
                ProvisioningState.Stage.CAPABILITIES, null, "usr_1", true));
    }
}
