package com.mukuyujuniorschool.portal.offlineauth;

import android.util.Base64;
import java.nio.charset.StandardCharsets;

/**
 * Wraps the enrolled device token for storage in
 * {@code device_enrolment.token_cipher} and unwraps it for sync.
 * AndroidKeyStore AES-256-GCM under its own alias (never the
 * offline-auth or legacy cache alias), Base64 envelope for the text
 * column. Fail-closed: any Keystore failure throws; there is no
 * plaintext fallback and the token is never logged.
 */
public final class DeviceTokenWrap {
    private static final String KEY_ALIAS = "mukuyu.device.token.wrap.v1";

    private final KeystoreOuterWrap wrap = new KeystoreOuterWrap(KEY_ALIAS);

    public String wrapToken(String deviceToken) throws Exception {
        if (deviceToken == null || deviceToken.isEmpty()) {
            throw new IllegalArgumentException("deviceToken is required");
        }
        byte[] wrapped = wrap.wrap(deviceToken.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(wrapped, Base64.NO_WRAP);
    }

    public String unwrapToken(String tokenCipher) throws Exception {
        if (tokenCipher == null || tokenCipher.isEmpty()) {
            throw new IllegalArgumentException("tokenCipher is required");
        }
        byte[] wrapped = Base64.decode(tokenCipher, Base64.NO_WRAP);
        return new String(wrap.unwrap(wrapped), StandardCharsets.UTF_8);
    }
}
