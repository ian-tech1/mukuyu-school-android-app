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

    /**
     * Version code the release workflow derives from a 2.0.&lt;run&gt;.&lt;attempt&gt;
     * version name: 10000 + run * 100 + attempt (see android-build.yml). Returns 0
     * when the value is not in that shape, so callers can ignore it.
     */
    public static long derivedVersionCode(String tagOrVersionName) {
        int[] parts = numericVersion(tagOrVersionName);
        // numericVersion zero-pads to 8 slots; a real release tag fills exactly 4.
        if (parts[0] != 2 || parts[1] != 0 || parts[2] <= 0 || parts[3] < 0 || parts[3] >= 100
                || parts[4] != 0 || parts[5] != 0 || parts[6] != 0 || parts[7] != 0) return 0L;
        return 10_000L + parts[2] * 100L + parts[3];
    }

    /**
     * An update is available when the release tag is a newer version name than the
     * installed app, or when the version code implied by the tag is higher than the
     * installed version code. The decision never depends on the website commit
     * recorded in the release notes: Android-only releases built against an
     * unchanged website commit are still offered.
     */
    public static boolean isUpdateAvailable(String releaseTag, String installedVersionName, long installedVersionCode) {
        if (releaseTag == null || releaseTag.trim().isEmpty()) return false;
        if (compareVersions(releaseTag, installedVersionName) > 0) return true;
        long releaseCode = derivedVersionCode(releaseTag);
        return releaseCode > 0 && installedVersionCode > 0 && releaseCode > installedVersionCode;
    }

    /** Auto-install attempt gate: same tag handed to the installer
     *  (or declined there) at most once per day, so prompts never
     *  loop. A download/verify failure is NOT an attempt: it only
     *  cools down briefly, so one transient network drop cannot
     *  disable automatic update for that release for 24 hours. */
    public static boolean shouldAutoInstall(String tag, String attemptedTag,
            long attemptedAt, long now) {
        return shouldAutoInstall(tag, attemptedTag, attemptedAt,
                null, 0L, now);
    }

    public static boolean shouldAutoInstall(String tag, String attemptedTag,
            long attemptedAt, String failedTag, long failedAt, long now) {
        if (tag == null || tag.isEmpty()) return false;
        // A stamp in the future means the device clock moved
        // backwards after it was written. It must not throttle
        // this release until the clock catches up plus the whole
        // cooldown (potentially days): treat it as expired. The
        // next attempt/failure overwrites it with a sane stamp.
        long attemptedAge = now - attemptedAt;
        if (tag.equals(attemptedTag) && attemptedAge >= 0L
                && attemptedAge < 24L * 60L * 60L * 1000L) {
            return false;
        }
        long failedAge = now - failedAt;
        if (tag.equals(failedTag) && failedAge >= 0L
                && failedAge < 60L * 60L * 1000L) {
            return false;
        }
        return true;
    }

    /**
     * Automatic update checks reuse a successful check for a short window instead of
     * spending unauthenticated GitHub API quota on every foreground launch. A manual
     * check (forceRefresh) always goes to the network.
     */
    public static boolean shouldReuseCachedCheck(long lastSuccessfulCheckAt, long now, long reuseWindowMs, boolean forceRefresh) {
        if (forceRefresh || lastSuccessfulCheckAt <= 0L || reuseWindowMs <= 0L) return false;
        long age = now - lastSuccessfulCheckAt;
        return age >= 0L && age < reuseWindowMs;
    }

    /** Human-readable GitHub rate-limit error, including when quota resets. */
    public static String rateLimitMessage(long resetEpochSeconds, long nowMillis) {
        if (resetEpochSeconds <= 0L) {
            return "GitHub rate limit reached while checking for updates. Please try again later.";
        }
        long minutes = Math.max(1L, (resetEpochSeconds * 1000L - nowMillis + 59_999L) / 60_000L);
        return "GitHub rate limit reached while checking for updates. Please try again in about "
            + minutes + (minutes == 1L ? " minute." : " minutes.");
    }

    /**
     * Human-readable PackageInstaller failure. Status values are
     * android.content.pm.PackageInstaller.STATUS_* (kept as literals
     * so this stays a pure, unit-testable helper). The system message
     * is appended when present: it carries the exact cause (signature
     * mismatch, version downgrade, storage) that decides whether an
     * install-over can work at all or the installed build was signed
     * with a different key and must be uninstalled first.
     */
    public static String installStatusMessage(int status,
            String systemMessage) {
        String base;
        switch (status) {
            case 0: base = "Update installed."; break;
            case 2: base = "Update blocked by Android or Play "
                    + "Protect. Open the update and choose "
                    + "\"Install anyway\" only for the verified "
                    + "Mukuyu update."; break;
            case 3: base = "Update cancelled at the Android "
                    + "confirmation. It will be offered again; "
                    + "your data is unchanged."; break;
            case 4: base = "Downloaded update package was invalid "
                    + "or incomplete. It will be downloaded again."; break;
            case 5: base = "Update conflicts with the installed app "
                    + "(different signing key or a newer version is "
                    + "already installed). Android cannot install "
                    + "over a differently-signed build."; break;
            case 6: base = "Not enough storage to install the "
                    + "update. Free space and try again."; break;
            case 7: base = "Update is incompatible with this device "
                    + "or the installed app."; break;
            default: base = "Android installer failed to install "
                    + "the update."; break;
        }
        if (systemMessage != null && !systemMessage.trim().isEmpty()) {
            base += " (" + systemMessage.trim() + ")";
        }
        return base;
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

    /**
     * Both assets must belong to the release named by {@code tag}:
     * {@code .../releases/download/<tag>/<file>}. Checking only the
     * repository prefix let mismatched metadata (a newer tag paired
     * with an older release's APK+checksum, e.g. from a corrupted
     * cache) install that older build and then throttle the real
     * release for a day as "already attempted". The APK file name
     * itself is not pinned, so a future rename still updates; the
     * checksum asset keeps its published name.
     */
    public static boolean validMetadata(String apiUrl, String tag, String apkUrl, String checksumUrl) {
        if (!isGithubApi(apiUrl) || isBlank(tag)) return false;
        String cleanTag = tag.trim();
        if (!cleanTag.equals(tag) || cleanTag.contains("/")
                || cleanTag.contains("?") || cleanTag.contains("#")
                || cleanTag.contains(" ")) return false;
        String prefix = "https://github.com/" + BuildConfig.UPDATE_REPOSITORY
                + "/releases/download/" + cleanTag + "/";
        return isReleaseAsset(apkUrl, prefix, true)
                && (prefix + "SHA256SUMS.txt").equals(checksumUrl);
    }

    private static boolean isGithubApi(String value) {
        return value != null && value.equals(UpdateManager.API_URL);
    }

    private static boolean isReleaseAsset(String value, String prefix,
            boolean requireApk) {
        if (value == null || !value.startsWith(prefix)) return false;
        String fileName = value.substring(prefix.length());
        if (fileName.isEmpty() || fileName.contains("/")
                || fileName.contains("?") || fileName.contains("#")
                || fileName.contains(" ")) return false;
        return !requireApk
                || fileName.toLowerCase(Locale.ROOT).endsWith(".apk");
    }

    /**
     * Picks the SHA-256 for {@code apkFileName} out of a
     * SHA256SUMS.txt body. The previous parser returned the first
     * checksum line in the file whatever file it named (its
     * filename test was {@code contains("")}, always true), so a
     * sums file listing more than one asset could verify the APK
     * against another file's hash and fail every auto-update for
     * that release. Exact basename match wins (a leading
     * {@code *} binary marker or a directory prefix is ignored);
     * a file with exactly one checksum entry is still accepted
     * for compatibility with older single-asset sums files.
     * Returns null when no entry can be trusted for this APK.
     */
    public static String parseChecksum(String sumsText, String apkFileName) {
        if (sumsText == null || isBlank(apkFileName)) return null;
        String onlyChecksum = null;
        int entries = 0;
        for (String rawLine : sumsText.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            String[] fields = line.split("\\s+", 2);
            if (fields.length != 2 || !isSha256(fields[0])) continue;
            entries++;
            onlyChecksum = fields[0].toLowerCase(Locale.ROOT);
            String name = fields[1].trim();
            if (name.startsWith("*")) name = name.substring(1);
            int slash = name.lastIndexOf('/');
            if (slash >= 0) name = name.substring(slash + 1);
            if (name.equals(apkFileName)) return onlyChecksum;
        }
        return entries == 1 ? onlyChecksum : null;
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
