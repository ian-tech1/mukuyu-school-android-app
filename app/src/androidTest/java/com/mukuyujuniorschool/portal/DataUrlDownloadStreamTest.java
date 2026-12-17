package com.mukuyujuniorschool.portal;

import android.util.Base64;
import android.util.Base64InputStream;
import androidx.test.runner.AndroidJUnit4;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertArrayEquals;

@RunWith(AndroidJUnit4.class)
public final class DataUrlDownloadStreamTest {
    @Test
    public void base64DataUrlStreamsBinaryBytesWithoutMaterializingPayloadCopies() throws Exception {
        String url = "data:application/octet-stream;base64,YWJj/wA=";
        int comma = url.indexOf(',');
        DataUrlPayloadInputStream encoded = new DataUrlPayloadInputStream(url, comma + 1);
        try (InputStream decoded = new Base64InputStream(encoded, Base64.DEFAULT);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[2];
            int count;
            while ((count = decoded.read(buffer)) != -1) output.write(buffer, 0, count);
            assertArrayEquals(new byte[]{'a', 'b', 'c', (byte) 0xff, 0}, output.toByteArray());
        }
    }
}
