package com.mukuyujuniorschool.portal.structured.importer;

/**
 * Tranche 2 (A3) legacy import into the structured database. INERT and
 * flag-gated: nothing in production calls this yet. Legacy cache/queue
 * rows are read only and never deleted or rewritten by the importer;
 * "marked migrated" is recorded in structured legacy_import_state and in
 * each outbox row's origin/legacy payload, because legacy tables have no
 * marker column and adding one would change the legacy schema.
 */


/** Counts reconciliation for one import run (design 4.5). */
public final class LegacyImportResult {
    public String state = "not_started"; // disabled|quarantined|partial|completed
    public String detail;
    public int snapshotRows;
    public int gen1Total, gen1Imported, gen1AlreadyPresent, gen1Quarantined, gen1Skipped;
    public int gen2Total, gen2Imported, gen2AlreadyPresent, gen2Quarantined, gen2Skipped;

    public boolean reconciles() {
        return gen1Total == gen1Imported + gen1AlreadyPresent + gen1Quarantined + gen1Skipped
            && gen2Total == gen2Imported + gen2AlreadyPresent + gen2Quarantined + gen2Skipped;
    }
}
