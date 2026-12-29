package io.blocktics.core.smoke;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.Map;

/** Autenticador WebAuthn mínimo (ES256, atestación "none") para probar passkeys sin navegador. */
class SoftwareAuthenticator {

    private static final int USER_PRESENT = 0x01;
    private static final int USER_VERIFIED = 0x04;
    private static final int ATTESTED = 0x40;

    private final String rpId;
    private final KeyPair keys;
    private final byte[] credentialId = new byte[32];
    private int counter;

    /** Cámbialos para simular una página ajena o una llave sin PIN. */
    String origin;
    boolean userVerified = true;

    SoftwareAuthenticator(String rpId, String origin) throws Exception {
        this.rpId = rpId;
        this.origin = origin;
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        this.keys = generator.generateKeyPair();
        new SecureRandom().nextBytes(credentialId);
    }

    Map<String, Object> create(String challenge) throws Exception {
        ECPublicKey key = (ECPublicKey) keys.getPublic();
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(authenticatorData(ATTESTED));
        data.write(new byte[16]);
        data.write(ByteBuffer.allocate(2).putShort((short) credentialId.length).array());
        data.write(credentialId);
        data.write(new byte[] {(byte) 0xA5, 0x01, 0x02, 0x03, 0x26, 0x20, 0x01, 0x21, 0x58, 0x20});
        data.write(coordinate(key.getW().getAffineX()));
        data.write(new byte[] {0x22, 0x58, 0x20});
        data.write(coordinate(key.getW().getAffineY()));

        ByteArrayOutputStream attestation = new ByteArrayOutputStream();
        attestation.write(0xA3);
        text(attestation, "fmt");
        text(attestation, "none");
        text(attestation, "attStmt");
        attestation.write(0xA0);
        text(attestation, "authData");
        attestation.write(0x58);
        attestation.write(data.size());
        attestation.write(data.toByteArray());
        return envelope(Map.of(
            "attestationObject", encode(attestation.toByteArray()),
            "clientDataJSON", encode(clientData("webauthn.create", challenge)),
            "transports", new String[] {"internal"}));
    }

    Map<String, Object> get(String challenge) throws Exception {
        counter++;
        byte[] data = authenticatorData(0);
        byte[] clientData = clientData("webauthn.get", challenge);
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(keys.getPrivate());
        signature.update(data);
        signature.update(sha256(clientData));
        return envelope(Map.of(
            "authenticatorData", encode(data),
            "clientDataJSON", encode(clientData),
            "signature", encode(signature.sign())));
    }

    private Map<String, Object> envelope(Map<String, Object> response) {
        return Map.of("id", encode(credentialId), "rawId", encode(credentialId), "type", "public-key",
            "response", response, "clientExtensionResults", Map.of(), "authenticatorAttachment", "platform");
    }

    private byte[] authenticatorData(int flags) throws Exception {
        return ByteBuffer.allocate(37).put(sha256(rpId.getBytes(StandardCharsets.UTF_8)))
            .put((byte) (flags | USER_PRESENT | (userVerified ? USER_VERIFIED : 0))).putInt(counter).array();
    }

    private byte[] clientData(String type, String challenge) {
        return ("{\"type\":\"" + type + "\",\"challenge\":\"" + challenge + "\",\"origin\":\"" + origin
            + "\",\"crossOrigin\":false}").getBytes(StandardCharsets.UTF_8);
    }

    private static void text(ByteArrayOutputStream out, String value) {
        out.write(0x60 + value.length());
        out.writeBytes(value.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] coordinate(BigInteger value) {
        byte[] raw = value.toByteArray();
        byte[] fixed = new byte[32];
        int length = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - length, fixed, 32 - length, length);
        return fixed;
    }

    private static byte[] sha256(byte[] value) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(value);
    }

    private static String encode(byte[] value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }
}
