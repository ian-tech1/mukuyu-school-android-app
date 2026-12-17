package com.mukuyujuniorschool.portal;

import java.io.IOException;
import java.io.InputStream;

/** Streams a data URL payload without copying its encoded contents into another large buffer. */
final class DataUrlPayloadInputStream extends InputStream {
    private final String source;
    private final int end;
    private int position;
    private final byte[] pendingUtf8 = new byte[4];
    private int pendingPosition;
    private int pendingLength;

    DataUrlPayloadInputStream(String source, int payloadStart) throws IOException {
        this(source, payloadStart, source == null ? 0 : source.length());
    }

    DataUrlPayloadInputStream(String source, int payloadStart, int payloadEnd) throws IOException {
        if (source == null || payloadStart < 0 || payloadEnd < payloadStart || payloadEnd > source.length()) {
            throw new IOException("Invalid data URL payload range.");
        }
        this.source = source;
        this.position = payloadStart;
        this.end = payloadEnd;
    }

    static long maxEncodedLength(boolean base64, long maxDecodedBytes) {
        if (maxDecodedBytes < 0) throw new IllegalArgumentException("maxDecodedBytes must not be negative");
        if (base64) return ((maxDecodedBytes + 2L) / 3L) * 4L;
        return maxDecodedBytes * 3L;
    }

    static void enforceEncodedLength(int encodedChars, boolean base64, long maxDecodedBytes) throws IOException {
        if (encodedChars < 0 || encodedChars > maxEncodedLength(base64, maxDecodedBytes)) {
            throw new IOException("Data URL exceeds the encoded size limit.");
        }
    }

    @Override
    public int read() throws IOException {
        return readPayloadByte();
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (buffer == null) throw new NullPointerException("buffer");
        if (offset < 0 || length < 0 || length > buffer.length - offset) throw new IndexOutOfBoundsException();
        if (length == 0) return 0;
        int count = 0;
        while (count < length) {
            int value = readPayloadByte();
            if (value < 0) break;
            buffer[offset + count++] = (byte) value;
        }
        return count == 0 ? -1 : count;
    }

    private int readPayloadByte() throws IOException {
        if (pendingPosition < pendingLength) return pendingUtf8[pendingPosition++] & 0xff;
        if (position >= end) return -1;

        char current = source.charAt(position++);
        if (current == '%') {
            if (position + 1 >= end) throw new IOException("Truncated percent escape in data URL.");
            int high = hexValue(source.charAt(position++));
            int low = hexValue(source.charAt(position++));
            if (high < 0 || low < 0) throw new IOException("Invalid percent escape in data URL.");
            return (high << 4) | low;
        }

        int codePoint = current;
        if (Character.isHighSurrogate(current)) {
            if (position < end && Character.isLowSurrogate(source.charAt(position))) {
                codePoint = Character.toCodePoint(current, source.charAt(position++));
            } else {
                codePoint = 0xfffd;
            }
        } else if (Character.isLowSurrogate(current)) {
            codePoint = 0xfffd;
        }
        return encodeUtf8(codePoint);
    }

    private static int hexValue(char value) {
        if (value >= '0' && value <= '9') return value - '0';
        if (value >= 'a' && value <= 'f') return value - 'a' + 10;
        if (value >= 'A' && value <= 'F') return value - 'A' + 10;
        return -1;
    }

    private int encodeUtf8(int codePoint) {
        pendingPosition = 0;
        if (codePoint <= 0x7f) {
            pendingUtf8[0] = (byte) codePoint;
            pendingLength = 1;
        } else if (codePoint <= 0x7ff) {
            pendingUtf8[0] = (byte) (0xc0 | (codePoint >> 6));
            pendingUtf8[1] = (byte) (0x80 | (codePoint & 0x3f));
            pendingLength = 2;
        } else if (codePoint <= 0xffff) {
            pendingUtf8[0] = (byte) (0xe0 | (codePoint >> 12));
            pendingUtf8[1] = (byte) (0x80 | ((codePoint >> 6) & 0x3f));
            pendingUtf8[2] = (byte) (0x80 | (codePoint & 0x3f));
            pendingLength = 3;
        } else {
            pendingUtf8[0] = (byte) (0xf0 | (codePoint >> 18));
            pendingUtf8[1] = (byte) (0x80 | ((codePoint >> 12) & 0x3f));
            pendingUtf8[2] = (byte) (0x80 | ((codePoint >> 6) & 0x3f));
            pendingUtf8[3] = (byte) (0x80 | (codePoint & 0x3f));
            pendingLength = 4;
        }
        return pendingUtf8[pendingPosition++] & 0xff;
    }
}
