package dev.yggdrasil.backend.infrastructure.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * Computes HMAC-SHA256 webhook signatures ({@code sha256=<hex>}) attached via
 * {@code X-Yggdrasil-Signature-256}.
 */
public final class WebhookSignatureSigner {

    private WebhookSignatureSigner() {
    }

    public static String sign(String secret, String payload) {
        if (secret == null || secret.isBlank()) {
            return null;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(7 + digest.length * 2);
            hex.append("sha256=");
            for (byte b : digest) {
                hex.append(Character.forDigit((b >>> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign webhook payload with HMAC-SHA256", e);
        }
    }
}
