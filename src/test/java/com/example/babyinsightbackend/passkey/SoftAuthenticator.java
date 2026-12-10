package com.example.babyinsightbackend.passkey;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.cbor.CBORFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A software stand-in for a WebAuthn authenticator, used only by tests.
 *
 * <p>It holds an EC P-256 key pair and a credential id, and can produce the
 * JSON that a browser would hand back for {@code navigator.credentials.create}
 * and {@code navigator.credentials.get}. The signatures it produces are real
 * ECDSA signatures over the real authenticator data, so the server side of the
 * ceremony runs exactly the code it runs for a hardware key or a platform
 * passkey — nothing is stubbed out.
 */
final class SoftAuthenticator {

    private static final ObjectMapper CBOR = new ObjectMapper(new CBORFactory());
    private static final ObjectMapper JSON = new ObjectMapper();

    private final KeyPair keyPair;
    private final byte[] credentialId;
    private final String rpId;
    private final String origin;
    private long signatureCount;
    private byte[] userHandle = new byte[0];

    SoftAuthenticator(String rpId, String origin) {
        this.rpId = rpId;
        this.origin = origin;
        this.credentialId = randomBytes(32);
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
            this.keyPair = generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("Could not create the software authenticator key", e);
        }
    }

    byte[] credentialId() {
        return credentialId.clone();
    }

    long signatureCount() {
        return signatureCount;
    }

    /**
     * Builds the registration credential JSON for the given publicKey options.
     *
     * @param publicKey the options node the server returned from register/begin
     * @return a JSON string shaped like a browser's registration response
     */
    String registrationResponse(JsonNode publicKey) throws Exception {
        String challenge = publicKey.get("challenge").asText();
        byte[] clientData = clientDataJson("webauthn.create", challenge);
        userHandle = readUserHandle(publicKey);

        byte[] coseKey = coseKey();
        byte[] authData = concat(
                sha256(rpId.getBytes(StandardCharsets.UTF_8)),
                new byte[]{0x45}, // UP | UV | AT
                uint32(signatureCount),
                new byte[16],     // aaguid: all zeroes, as a "none" attestation reports
                uint16(credentialId.length),
                credentialId,
                coseKey);

        Map<String, Object> attestation = new LinkedHashMap<>();
        attestation.put("fmt", "none");
        attestation.put("attStmt", new LinkedHashMap<String, Object>());
        attestation.put("authData", authData);

        String id = b64url(credentialId);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("clientDataJSON", b64url(clientData));
        response.put("attestationObject", b64url(CBOR.writeValueAsBytes(attestation)));
        response.put("transports", new String[]{"internal"});

        Map<String, Object> credential = new LinkedHashMap<>();
        credential.put("id", id);
        credential.put("rawId", id);
        credential.put("type", "public-key");
        credential.put("response", response);
        credential.put("clientExtensionResults", new LinkedHashMap<String, Object>());

        return JSON.writeValueAsString(credential);
    }

    /**
     * Builds the assertion credential JSON for the given publicKey options.
     *
     * @param publicKey the options node the server returned from login/begin
     * @return a JSON string shaped like a browser's assertion response
     */
    String assertionResponse(JsonNode publicKey) throws Exception {
        String challenge = publicKey.get("challenge").asText();
        byte[] clientData = clientDataJson("webauthn.get", challenge);
        signatureCount += 1;

        byte[] authData = concat(
                sha256(rpId.getBytes(StandardCharsets.UTF_8)),
                new byte[]{0x05}, // UP | UV
                uint32(signatureCount));

        byte[] signed = concat(authData, sha256(clientData));
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(signed);
        byte[] signature = signer.sign();

        String id = b64url(credentialId);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("clientDataJSON", b64url(clientData));
        response.put("authenticatorData", b64url(authData));
        response.put("signature", b64url(signature));
        response.put("userHandle", b64url(userHandle));

        Map<String, Object> credential = new LinkedHashMap<>();
        credential.put("id", id);
        credential.put("rawId", id);
        credential.put("type", "public-key");
        credential.put("response", response);
        credential.put("clientExtensionResults", new LinkedHashMap<String, Object>());

        return JSON.writeValueAsString(credential);
    }

    private byte[] readUserHandle(JsonNode publicKey) {
        JsonNode user = publicKey.path("user").path("id");
        if (user.isMissingNode() || user.isNull()) {
            return new byte[0];
        }
        return Base64.getUrlDecoder().decode(user.asText());
    }

    private byte[] clientDataJson(String type, String challenge) throws IOException {
        Map<String, Object> clientData = new LinkedHashMap<>();
        clientData.put("type", type);
        clientData.put("challenge", challenge);
        clientData.put("origin", origin);
        clientData.put("crossOrigin", false);
        return JSON.writeValueAsBytes(clientData);
    }

    private byte[] coseKey() throws Exception {
        ECPublicKey publicKey = (ECPublicKey) keyPair.getPublic();
        byte[] x = fixedLength(publicKey.getW().getAffineX().toByteArray(), 32);
        byte[] y = fixedLength(publicKey.getW().getAffineY().toByteArray(), 32);

        Map<Object, Object> cose = new LinkedHashMap<>();
        cose.put(1, 2);    // kty: EC2
        cose.put(3, -7);   // alg: ES256
        cose.put(-1, 1);   // crv: P-256
        cose.put(-2, x);
        cose.put(-3, y);
        return CBOR.writeValueAsBytes(cose);
    }

    private static byte[] fixedLength(byte[] value, int length) {
        byte[] out = new byte[length];
        int copyFrom = Math.max(0, value.length - length);
        int copyLength = Math.min(value.length, length);
        System.arraycopy(value, copyFrom, out, length - copyLength, copyLength);
        return out;
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] uint16(int value) {
        return new byte[]{(byte) (value >> 8), (byte) value};
    }

    private static byte[] uint32(long value) {
        return new byte[]{(byte) (value >> 24), (byte) (value >> 16), (byte) (value >> 8), (byte) value};
    }

    private static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        new java.security.SecureRandom().nextBytes(bytes);
        return bytes;
    }

    private static byte[] concat(byte[]... parts) {
        int length = 0;
        for (byte[] part : parts) {
            length += part.length;
        }
        byte[] out = new byte[length];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        return out;
    }

    private static String b64url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
