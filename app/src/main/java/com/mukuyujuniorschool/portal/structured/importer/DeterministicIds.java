package com.mukuyujuniorschool.portal.structured.importer;

/**
 * Tranche 2 (A3) legacy import into the structured database. INERT and
 * flag-gated: nothing in production calls this yet. Legacy cache/queue
 * rows are read only and never deleted or rewritten by the importer;
 * "marked migrated" is recorded in structured legacy_import_state and in
 * each outbox row's origin/legacy payload, because legacy tables have no
 * marker column and adding one would change the legacy schema.
 */


import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/**
 * UUIDv5 (RFC 4122, SHA-1 name-based) so re-running or resuming the
 * legacy import derives the same operation IDs and the outbox
 * INSERT OR IGNORE makes import exactly-once.
 */
public final class DeterministicIds {
    /** Fixed namespace for Mukuyu legacy-import operation IDs. Never change. */
    public static final UUID LEGACY_IMPORT_NAMESPACE =
        UUID.fromString("6f1c2a4e-8b3d-4c5a-9e7f-1a2b3c4d5e6f");

    private DeterministicIds() { }

    public static UUID uuid5(UUID namespace, String name) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            sha1.update(toBytes(namespace));
            byte[] digest = sha1.digest(name.getBytes(StandardCharsets.UTF_8));
            digest[6] = (byte) ((digest[6] & 0x0f) | 0x50); // version 5
            digest[8] = (byte) ((digest[8] & 0x3f) | 0x80); // IETF variant
            long msb = 0, lsb = 0;
            for (int i = 0; i < 8; i++) msb = (msb << 8) | (digest[i] & 0xffL);
            for (int i = 8; i < 16; i++) lsb = (lsb << 8) | (digest[i] & 0xffL);
            return new UUID(msb, lsb);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 unavailable", e);
        }
    }

    public static String legacyOperationId(String name) {
        return uuid5(LEGACY_IMPORT_NAMESPACE, name).toString();
    }

    private static byte[] toBytes(UUID uuid) {
        byte[] out = new byte[16];
        long msb = uuid.getMostSignificantBits(), lsb = uuid.getLeastSignificantBits();
        for (int i = 7; i >= 0; i--) { out[i] = (byte) (msb & 0xff); msb >>= 8; }
        for (int i = 15; i >= 8; i--) { out[i] = (byte) (lsb & 0xff); lsb >>= 8; }
        return out;
    }
}
