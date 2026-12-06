package com.microCrm.backend.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Component
public class WebhookSignatureValidator {

    private static final String HMAC_SHA256 = "HmacSHA256";
    private static final String SIGNATURE_PREFIX = "sha256=";

    private final byte[] appSecretBytes;

    public WebhookSignatureValidator(@Value("${whatsapp.app-secret}") String appSecret) {
        this.appSecretBytes = appSecret.getBytes(StandardCharsets.UTF_8);
    }

    public boolean isValid(String signatureHeader, String rawPayload) {
        if (signatureHeader == null || !signatureHeader.startsWith(SIGNATURE_PREFIX) || rawPayload == null) {
            return false;
        }

        String providedHex = signatureHeader.substring(SIGNATURE_PREFIX.length());
        byte[] providedBytes;
        try {
            providedBytes = HexFormat.of().parseHex(providedHex);
        } catch (IllegalArgumentException ex) {
            return false;
        }

        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(appSecretBytes, HMAC_SHA256));
            byte[] expectedBytes = mac.doFinal(rawPayload.getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(expectedBytes, providedBytes);
        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", ex);
        }
    }
}
