package com.mukuyujuniorschool.portal.structured.importer;

/**
 * Tranche 2 (A3) legacy import into the structured database. INERT and
 * flag-gated: nothing in production calls this yet. Legacy cache/queue
 * rows are read only and never deleted or rewritten by the importer;
 * "marked migrated" is recorded in structured legacy_import_state and in
 * each outbox row's origin/legacy payload, because legacy tables have no
 * marker column and adding one would change the legacy schema.
 */


/**
 * Decrypts a legacy AES-GCM payload cipher to its JSON text. Injected
 * because decryption currently lives privately in OfflineCacheStore,
 * which tranche-1 PRs #23/#24 own; this tranche must not modify it.
 * Production wiring (enrolment tranche) supplies the real decryptor.
 */
public interface LegacyPayloadDecryptor {
    String decrypt(byte[] cipher) throws Exception;
}
