package com.mukuyujuniorschool.portal.offlineauth;

/**
 * Hex encoding for stored auth records. Used instead of Base64 because
 * {@code java.util.Base64} is API 26+ and {@code android.util.Base64} is
 * unavailable in JVM unit tests; hex is unambiguous on every API level.
 */
final class HexCodec {
    private static final char[] DIGITS = "0123456789abcdef".toCharArray();

    private HexCodec() {
    }

    static String encode(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            out.append(DIGITS[(b >> 4) & 0x0f]);
            out.append(DIGITS[b & 0x0f]);
        }
        return out.toString();
    }

    static byte[] decode(String hex) {
        if (hex == null || (hex.length() % 2) != 0) {
            throw new IllegalArgumentException("Invalid hex value");
        }
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int high = Character.digit(hex.charAt(i * 2), 16);
            int low = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) throw new IllegalArgumentException("Invalid hex value");
            out[i] = (byte) ((high << 4) | low);
        }
        return out;
    }
}
