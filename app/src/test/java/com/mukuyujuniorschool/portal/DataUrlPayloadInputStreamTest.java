package com.mukuyujuniorschool.portal;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public final class DataUrlPayloadInputStreamTest {
    @Test
    public void percentEscapesPreserveArbitraryBinaryBytes() throws Exception {
        byte[] actual = readPayload("data:application/octet-stream,%FF%00%80%2B");
        assertArrayEquals(new byte[]{(byte) 0xff, 0, (byte) 0x80, '+'}, actual);
    }

    @Test
    public void literalUnicodeIsStreamedAsUtf8AndPlusIsNotConvertedToSpace() throws Exception {
        byte[] actual = readPayload("data:text/plain,hello+世界");
        assertArrayEquals("hello+世界".getBytes(StandardCharsets.UTF_8), actual);
    }

    @Test
    public void rangedPayloadStopsBeforeUrlFragment() throws Exception {
        String url = "data:text/plain,hello#not-file-content";
        int start = url.indexOf(',') + 1;
        int end = url.indexOf('#');
        try (DataUrlPayloadInputStream input = new DataUrlPayloadInputStream(url, start, end)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[3];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            assertArrayEquals("hello".getBytes(StandardCharsets.UTF_8), output.toByteArray());
        }
    }

    @Test
    public void rejectsMalformedPercentEscapes() throws Exception {
        try {
            readPayload("data:application/octet-stream,%G0");
            fail("Expected malformed escape to fail");
        } catch (IOException expected) {
            assertEquals("Invalid percent escape in data URL.", expected.getMessage());
        }
    }

    @Test
    public void encodedLengthBoundsMatchMaximumDecodedSize() throws Exception {
        long limit = 10;
        assertEquals(16L, DataUrlPayloadInputStream.maxEncodedLength(true, limit));
        assertEquals(30L, DataUrlPayloadInputStream.maxEncodedLength(false, limit));
        DataUrlPayloadInputStream.enforceEncodedLength(16, true, limit);
        DataUrlPayloadInputStream.enforceEncodedLength(30, false, limit);
        try {
            DataUrlPayloadInputStream.enforceEncodedLength(17, true, limit);
            fail("Expected base64 bound to reject excess input");
        } catch (IOException expected) { }
        try {
            DataUrlPayloadInputStream.enforceEncodedLength(31, false, limit);
            fail("Expected percent-encoded bound to reject excess input");
        } catch (IOException expected) { }
    }

    private static byte[] readPayload(String url) throws IOException {
        int comma = url.indexOf(',');
        DataUrlPayloadInputStream input = new DataUrlPayloadInputStream(url, comma + 1);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[3];
        int read;
        while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
        return output.toByteArray();
    }
}
