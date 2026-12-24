package com.mukuyujuniorschool.portal;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The token gate behind PdfViewerActivity's background rendering:
 * only the newest request may display its page; destroy
 * (invalidate) stales every outstanding request.
 */
public class PdfViewerGenerationGateTest {
    @Test public void newestTokenIsCurrentOlderOnesAreStale() {
        PdfViewerActivity.GenerationGate gate = new PdfViewerActivity.GenerationGate();
        int first = gate.next();
        assertTrue(gate.isCurrent(first));
        int second = gate.next();
        assertFalse(gate.isCurrent(first));
        assertTrue(gate.isCurrent(second));
        int third = gate.next();
        assertFalse(gate.isCurrent(second));
        assertTrue(gate.isCurrent(third));
    }

    @Test public void invalidateStalesOutstandingToken() {
        PdfViewerActivity.GenerationGate gate = new PdfViewerActivity.GenerationGate();
        int token = gate.next();
        gate.invalidate();
        assertFalse(gate.isCurrent(token));
    }
}
