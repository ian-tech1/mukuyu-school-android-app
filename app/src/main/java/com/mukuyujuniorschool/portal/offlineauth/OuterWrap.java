package com.mukuyujuniorschool.portal.offlineauth;

import java.security.GeneralSecurityException;

/**
 * Outer wrap applied around the PIN-wrapped data-encryption key, so the
 * stored verifier is useless if copied off the device: unwrapping requires
 * both the correct PIN and this device-bound layer. On Android this is
 * {@link KeystoreOuterWrap} (AndroidKeyStore AES-GCM); unit tests use a
 * fake. Implementations must fail closed (throw) rather than return
 * plaintext on error.
 */
public interface OuterWrap {
    byte[] wrap(byte[] plaintext) throws GeneralSecurityException;

    byte[] unwrap(byte[] wrapped) throws GeneralSecurityException;
}
