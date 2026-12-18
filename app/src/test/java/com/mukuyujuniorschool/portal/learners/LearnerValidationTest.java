package com.mukuyujuniorschool.portal.learners;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Validation mirrors web saveLearner + native-sync push re-checks. */
public final class LearnerValidationTest {
    private static LearnerInput valid() {
        return new LearnerInput("Amina Test", 3, "FEMALE", "g1", "st1", null);
    }

    @Test
    public void normalisesNameGenderAndAdmission() {
        LearnerInput input = valid();
        input.fullName = "  amina test ";
        input.gender = "female";
        input.admissionNumber = " mks-2026-00042 ";
        LearnerInput out = LearnerValidation.validateLearner(input);
        assertEquals("AMINA TEST", out.fullName);
        assertEquals("FEMALE", out.gender);
        assertEquals("MKS-2026-00042", out.admissionNumber);
    }

    @Test
    public void blankAdmissionMeansServerAssigns() {
        LearnerInput input = valid();
        input.admissionNumber = "   ";
        assertNull(LearnerValidation.validateLearner(input).admissionNumber);
        assertNull(LearnerValidation.normaliseAdmissionNumber(null));
    }

    @Test
    public void rejectsInvalidLearnerFields() {
        LearnerInput input = valid();
        input.fullName = " ";
        expectInvalid(input);
        input = valid();
        input.roll = null;
        expectInvalid(input);
        input = valid();
        input.roll = 0;
        expectInvalid(input);
        input = valid();
        input.gender = "OTHER";
        expectInvalid(input);
        input = valid();
        input.gradeId = "";
        expectInvalid(input);
        input = valid();
        input.streamId = null;
        expectInvalid(input);
        input = valid();
        input.admissionNumber = "MKS 42";
        expectInvalid(input);
    }

    private static void expectInvalid(LearnerInput input) {
        try {
            LearnerValidation.validateLearner(input);
            fail("invalid learner input must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void guardianValidation() {
        GuardianInput guardian = new GuardianInput(
                "Mary Test", "Mother", "+254 700 000 000", "", null, "");
        GuardianInput out = LearnerValidation.validateGuardian(guardian);
        assertEquals("phone", out.preferredChannel);

        try {
            LearnerValidation.validateGuardian(new GuardianInput(
                    "", "Mother", "0700000000", "", "phone", ""));
            fail("guardian name is required");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            LearnerValidation.validateGuardian(new GuardianInput(
                    "Mary Test", "Mother", "", "", "phone", ""));
            fail("guardian needs a phone or email");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            LearnerValidation.validateGuardian(new GuardianInput(
                    "Mary Test", "Mother", "abc", "", "phone", ""));
            fail("implausible phone must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            LearnerValidation.validateGuardian(new GuardianInput(
                    "Mary Test", "Mother", "", "not-an-email", "email", ""));
            fail("implausible email must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void provisionalClientIdsUseReservedNamespace() {
        String learnerId = LearnerValidation.newClientId("lrn");
        assertTrue(LearnerValidation.isClientId("lrn", learnerId));
        // "lrn" + "_c" + 32 hex chars = 37. (Was 38: deterministic
        // testDebugUnitTest failure, the first CI stage.)
        assertEquals(37, learnerId.length());
        String contactId = LearnerValidation.newClientId("gct");
        assertTrue(LearnerValidation.isClientId("gct", contactId));
        assertTrue(!LearnerValidation.isClientId("lrn", "lrn_0123456789abcdef01"));
    }
}
