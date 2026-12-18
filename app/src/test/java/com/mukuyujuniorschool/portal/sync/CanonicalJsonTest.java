package com.mukuyujuniorschool.portal.sync;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

/** Canonical JSON must match the server registry byte-for-byte. */
public final class CanonicalJsonTest {
    @Test
    public void sortsKeysAndFormatsNumbersLikeJs() throws Exception {
        JSONObject object = new JSONObject("{\"b\":\"x\",\"a\":1}");
        assertEquals("{\"a\":1,\"b\":\"x\"}", CanonicalJson.canonicalize(object));
        assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                CanonicalJson.sha256Hex(""));
        JSONObject manifest = new JSONObject();
        manifest.put("epoch", 1);
        manifest.put("snapshotSeq", 10);
        manifest.put("dataScopeVersion", "scope1");
        JSONObject counts = new JSONObject();
        counts.put("grades", 1);
        manifest.put("counts", counts);
        assertEquals(
                "{\"counts\":{\"grades\":1},\"dataScopeVersion\":\"scope1\","
                        + "\"epoch\":1,\"snapshotSeq\":10}",
                CanonicalJson.canonicalize(manifest));
    }

    @Test
    public void integralDoublesPrintWithoutFraction() throws Exception {
        JSONObject object = new JSONObject();
        object.put("score", 90.0d);
        object.put("missing", JSONObject.NULL);
        assertEquals("{\"missing\":null,\"score\":90}", CanonicalJson.canonicalize(object));
        assertEquals("0", CanonicalJson.formatNumber(-0.0d));
    }

    @Test
    public void rowProjectionUsesAllowListWithExplicitNulls() throws Exception {
        String[] allowList = {"id", "name", "level"};
        JSONObject data = new JSONObject("{\"id\":\"grd_1\",\"name\":\"Grade 1\"}");
        assertEquals("{\"id\":\"grd_1\",\"level\":null,\"name\":\"Grade 1\"}",
                CanonicalJson.canonicalize(CanonicalJson.projectRow(allowList, data)));
    }

    @Test
    public void entityKeyEscapingRoundTrips() {
        String key = SyncEntityRegistry.entityKey(new String[]{"a|b", "c%d"});
        assertEquals("a%7Cb|c%25d", key);
        String[] parts = SyncEntityRegistry.parseEntityKey(key);
        assertEquals("a|b", parts[0]);
        assertEquals("c%d", parts[1]);
    }
}
