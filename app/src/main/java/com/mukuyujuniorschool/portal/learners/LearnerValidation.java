package com.mukuyujuniorschool.portal.learners;

import java.util.Locale;
import java.util.UUID;

/**
 * Pure validation/normalisation for offline learner and guardian
 * forms, mirroring the web and native-sync push rules so a queued
 * operation is not rejected for a reason the device could have caught:
 * name required and upper-cased (max 160, the registry cap), roll an
 * integer 1 or higher, gender MALE/FEMALE (push rejects anything else;
 * the web form's silent coercion to MALE is not replicated), grade and
 * stream required, manual admission number upper-cased (max 80, no
 * spaces) with clash checks done by the repository, guardian name
 * max 120 / relationship 80 / phone 60 / email 160 / notes 500.
 * JVM unit-tested.
 */
public final class LearnerValidation {
    private LearnerValidation() { }

    /** Returns a normalised copy; throws with a human field message. */
    public static LearnerInput validateLearner(LearnerInput input) {
        if (input == null) throw new IllegalArgumentException("Enter the learner details.");
        LearnerInput out = new LearnerInput();
        out.fullName = trim(input.fullName);
        if (out.fullName.isEmpty()) {
            throw new IllegalArgumentException("Learner name is required.");
        }
        if (out.fullName.length() > 160) {
            throw new IllegalArgumentException("Learner name is too long.");
        }
        out.fullName = out.fullName.toUpperCase(Locale.US);
        if (input.roll == null || input.roll.intValue() < 1) {
            throw new IllegalArgumentException("Roll number must be 1 or higher.");
        }
        out.roll = input.roll;
        out.gender = trim(input.gender).toUpperCase(Locale.US);
        if (!"MALE".equals(out.gender) && !"FEMALE".equals(out.gender)) {
            throw new IllegalArgumentException("Choose MALE or FEMALE for gender.");
        }
        out.gradeId = trim(input.gradeId);
        if (out.gradeId.isEmpty()) {
            throw new IllegalArgumentException("Choose a grade.");
        }
        out.streamId = trim(input.streamId);
        if (out.streamId.isEmpty()) {
            throw new IllegalArgumentException("Choose a stream.");
        }
        out.admissionNumber = normaliseAdmissionNumber(input.admissionNumber);
        return out;
    }

    /** Null when blank (server assigns / keeps existing); else upper-cased. */
    public static String normaliseAdmissionNumber(String raw) {
        String value = trim(raw).toUpperCase(Locale.US);
        if (value.isEmpty()) return null;
        if (value.length() > 80) {
            throw new IllegalArgumentException("Admission number is too long.");
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                throw new IllegalArgumentException(
                        "Admission number cannot contain spaces.");
            }
        }
        return value;
    }

    /** Returns a normalised copy; throws with a human field message. */
    public static GuardianInput validateGuardian(GuardianInput input) {
        if (input == null) {
            throw new IllegalArgumentException("Enter the guardian details.");
        }
        GuardianInput out = new GuardianInput();
        out.id = trim(input.id).isEmpty() ? null : trim(input.id);
        out.name = trim(input.name);
        if (out.name.isEmpty() || out.name.length() > 120) {
            throw new IllegalArgumentException(
                    "Enter a guardian name (120 characters or fewer).");
        }
        out.relationship = cap(trim(input.relationship), 80, "Relationship");
        out.phone = cap(trim(input.phone), 60, "Phone");
        if (!out.phone.isEmpty() && !isPlausiblePhone(out.phone)) {
            throw new IllegalArgumentException(
                    "Enter a valid phone number, or leave it blank.");
        }
        out.email = cap(trim(input.email), 160, "Email");
        if (!out.email.isEmpty() && !isPlausibleEmail(out.email)) {
            throw new IllegalArgumentException(
                    "Enter a valid email address, or leave it blank.");
        }
        if (out.phone.isEmpty() && out.email.isEmpty()) {
            // Stricter than the web form, deliberately: a guardian
            // contact with no way to contact them also breaks parent
            // linking, which matches on phone/email.
            throw new IllegalArgumentException(
                    "Enter a guardian phone number or email address.");
        }
        out.preferredChannel = trim(input.preferredChannel).toLowerCase(Locale.US);
        if (out.preferredChannel.isEmpty()) out.preferredChannel = "phone";
        if (!"phone".equals(out.preferredChannel)
                && !"email".equals(out.preferredChannel)
                && !"in_person".equals(out.preferredChannel)) {
            throw new IllegalArgumentException(
                    "Preferred contact must be phone, email or in person.");
        }
        out.notes = trim(input.notes);
        if (out.notes.length() > 500) {
            throw new IllegalArgumentException("Keep guardian notes under 500 characters.");
        }
        return out;
    }

    /**
     * Provisional client id in the reserved namespace from the Phase 1
     * design: {@code <prefix>_c<32 hex>}, permanent across sync (the
     * server accepts it as the row id; dependent records never need
     * remapping). Admission numbers are NOT minted this way.
     */
    public static String newClientId(String prefix) {
        return prefix + "_c" + UUID.randomUUID().toString().replace("-", "");
    }

    public static boolean isClientId(String prefix, String id) {
        return id != null && id.matches(prefix + "_c[0-9a-f]{32}");
    }

    /** Normalised name for possible-duplicate comparison. */
    public static String normalisedName(String name) {
        return trim(name).toUpperCase(Locale.US).replaceAll("\\s+", " ");
    }

    private static boolean isPlausiblePhone(String phone) {
        int digits = 0;
        for (int i = 0; i < phone.length(); i++) {
            char c = phone.charAt(i);
            if (Character.isDigit(c)) digits++;
            else if ("+()- ".indexOf(c) < 0) return false;
        }
        return digits >= 7 && digits <= 15;
    }

    private static boolean isPlausibleEmail(String email) {
        int at = email.indexOf('@');
        return at > 0 && at == email.lastIndexOf('@')
                && email.indexOf('.', at) > at + 1
                && !email.endsWith(".")
                && email.indexOf(' ') < 0;
    }

    private static String cap(String value, int max, String label) {
        if (value.length() > max) {
            throw new IllegalArgumentException(label + " is too long.");
        }
        return value;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
