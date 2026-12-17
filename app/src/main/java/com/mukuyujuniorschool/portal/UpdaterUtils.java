package com.mukuyujuniorschool.portal;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure validation helpers used by the release updater and unit tests. */
public final class UpdaterUtils {
    private static final Pattern VERSION = Pattern.compile("(?:^|[^0-9])(\\d+(?:\\.\\d+){0,7})(?:[^0-9]|$)");

    private UpdaterUtils() { }

    public static int compareVersions(String left, String right) {
        int[] a = numericVersion(left), b = numericVersion(right);
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return Integer.compare(a[i], b[i]);
        }
        return 0;
    }

    public static boolean isSha256(String value) {
        return value != null && value.matches("(?i)^[0-9a-f]{64}$");
    }

    public static boolean checksumMatches(InputStream input, String expected) throws IOException {
        if (!isSha256(expected)) return false;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[32 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
            return expected.equalsIgnoreCase(toHex(digest.digest()));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    public static String checksumOf(byte[] data) {
        try {
            return toHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    public static boolean validMetadata(String apiUrl, String tag, String apkUrl, String checksumUrl) {
        return isGithubApi(apiUrl) && !isBlank(tag) && isReleaseAsset(apkUrl) && isReleaseAsset(checksumUrl);
    }

    private static boolean isGithubApi(String value) {
        return value != null && value.equals(UpdateManager.API_URL);
    }

    private static boolean isReleaseAsset(String value) {
        return value != null
            && value.startsWith("https://github.com/" + BuildConfig.UPDATE_REPOSITORY + "/releases/download/")
            && !value.contains(" ");
    }

    private static boolean isBlank(String value) { return value == null || value.trim().isEmpty(); }

    private static int[] numericVersion(String value) {
        int[] result = new int[8];
        if (value == null) return result;
        Matcher matcher = VERSION.matcher(value.trim());
        if (!matcher.find()) return result;
        String[] parts = matcher.group(1).split("\\.");
        for (int index = 0; index < parts.length && index < result.length; index++) result[index] = parse(parts[index]);
        return result;
    }

    private static int parse(String value) {
        try { return Math.min(Integer.parseInt(value), Integer.MAX_VALUE); }
        catch (NumberFormatException ignored) { return 0; }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) result.append(String.format(Locale.US, "%02x", value & 0xff));
        return result.toString();
    }
}
