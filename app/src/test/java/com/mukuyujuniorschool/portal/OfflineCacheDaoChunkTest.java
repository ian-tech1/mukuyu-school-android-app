package com.mukuyujuniorschool.portal;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * Chunked ciphertext reads must round-trip byte-exactly, including NUL
 * and high bytes: Android/SQLCipher surfaces substr(BLOB) as TEXT, so
 * chunks travel as hex(substr(...)) and are decoded here. A single
 * corrupted byte makes AEAD decryption fail with a bad-tag error.
 */
public final class OfflineCacheDaoChunkTest {

    private static String hexOf(byte[] data, int offset1, int length) {
        StringBuilder sb = new StringBuilder();
        int start = offset1 - 1;
        int end = Math.min(data.length, start + length);
        for (int i = start; i < end; i++) sb.append(String.format("%02X", data[i] & 0xFF));
        return sb.toString();
    }

    @Test
    public void hexChunksReassembleAllByteValuesAcrossBoundaries() {
        int total = OfflineCacheDao.BLOB_CHUNK_BYTES * 2 + 12345;
        byte[] data = new byte[total];
        for (int i = 0; i < total; i++) data[i] = (byte) (i % 256); // incl. 0x00, 0x80..0xFF
        byte[] back = OfflineCacheDao.readChunkedHex(total,
            offset -> hexOf(data, offset, OfflineCacheDao.BLOB_CHUNK_BYTES));
        assertArrayEquals(data, back);
    }

    @Test
    public void decodeHexIsStrict() {
        assertArrayEquals(new byte[]{0x00, (byte) 0xAB, (byte) 0xFF},
            OfflineCacheDao.decodeHex("00ABFF"));
        assertEquals(0, OfflineCacheDao.decodeHex("").length);
        assertNull(OfflineCacheDao.decodeHex(null));
        assertNull(OfflineCacheDao.decodeHex("0"));      // odd length
        assertNull(OfflineCacheDao.decodeHex("ZZ"));     // non-hex
    }

    @Test
    public void readChunkedHexFailsClosed() {
        assertNull(OfflineCacheDao.readChunkedHex(null, offset -> ""));
        assertEquals(0, OfflineCacheDao.readChunkedHex(0, offset -> "").length);
        // Truncated chunk must not silently assemble a shorter blob.
        assertNull(OfflineCacheDao.readChunkedHex(10, offset -> "AABB"));
        // Corrupt chunk must not pass through to AEAD decryption.
        assertNull(OfflineCacheDao.readChunkedHex(2, offset -> "ZZZZ"));
    }
}
