package com.mukuyujuniorschool.portal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class PairingCodeLinkTest {
    private static final String CODE = "0123456789ABCDEF01234567";

    @Test
    public void acceptsOnlyWellFormedOneTimePairLinks() {
        assertEquals(CODE, PairingCodeLink.extractCode("mukuyu-school://pair?code=" + CODE));
        assertEquals(CODE, PairingCodeLink.extractCode("MUKUYU-SCHOOL://PAIR?code=" + CODE.toLowerCase()));
    }

    @Test
    public void rejectsUnexpectedOriginsPathsAndExtraParameters() {
        assertNull(PairingCodeLink.extractCode("https://example.com/pair?code=" + CODE));
        assertNull(PairingCodeLink.extractCode("mukuyu-school://other?code=" + CODE));
        assertNull(PairingCodeLink.extractCode("mukuyu-school://user@pair?code=" + CODE));
        assertNull(PairingCodeLink.extractCode("mukuyu-school://pair:8080?code=" + CODE));
        assertNull(PairingCodeLink.extractCode("mukuyu-school://pair/extra?code=" + CODE));
        assertNull(PairingCodeLink.extractCode("mukuyu-school://pair?code=" + CODE + "&token=permanent"));
        assertNull(PairingCodeLink.extractCode("mukuyu-school://pair?code=" + CODE + "#fragment"));
    }

    @Test
    public void rejectsMalformedCodesAndOversizedPayloads() {
        assertNull(PairingCodeLink.extractCode("mukuyu-school://pair?code=short"));
        assertNull(PairingCodeLink.extractCode("mukuyu-school://pair?code=" + CODE + "!"));
        assertNull(PairingCodeLink.extractCode("mukuyu-school://pair?code=" + "G".repeat(24)));
        assertNull(PairingCodeLink.extractCode("mukuyu-school://pair?code=" + CODE + "&" + "x".repeat(600)));
        assertNull(PairingCodeLink.extractCode(null));
    }
}
