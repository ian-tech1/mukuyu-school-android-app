package com.mukuyujuniorschool.portal.structured.importer;

import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public final class DeterministicIdsTest {
    @Test
    public void uuid5MatchesRfcVector() {
        // RFC 4122 / Python uuid5(NAMESPACE_DNS, "python.org")
        UUID dns = UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8");
        assertEquals("886313e1-3b8a-5372-9b90-0c9aee199e5d",
            DeterministicIds.uuid5(dns, "python.org").toString());
    }

    @Test
    public void legacyIdsAreStableAndDistinct() {
        String a = DeterministicIds.legacyOperationId("gen1:1:marks:lrn|sub|exm|yr|trm:null");
        assertEquals(a, DeterministicIds.legacyOperationId("gen1:1:marks:lrn|sub|exm|yr|trm:null"));
        assertNotEquals(a, DeterministicIds.legacyOperationId("gen1:2:marks:lrn|sub|exm|yr|trm:null"));
        assertEquals('5', a.charAt(14)); // version nibble
    }
}
