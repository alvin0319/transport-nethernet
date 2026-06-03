package dev.minjae.bedrock.nethernet.identity;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import org.jose4j.jws.AlgorithmIdentifiers;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.NumericDate;
import org.jose4j.keys.resolvers.VerificationKeyResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ClientAssertionValidatorTest {

    private KeyPair authKeyPair;
    private KeyPair clientKeyPair;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp384r1"));
        authKeyPair = gen.generateKeyPair();
        clientKeyPair = gen.generateKeyPair();
    }

    @Test
    void validAssertionAccepted() throws Exception {
        List<String[]> fingerprints = fps("sha-256", "AA:BB:CC");
        String envelopeB64 = buildValidEnvelope(authKeyPair, clientKeyPair, fingerprints, false);

        ClientAssertionValidator validator = validatorFor(authKeyPair.getPublic());
        PlayerIdentity identity = validator.validate(envelopeB64, fingerprints);

        assertNotNull(identity);
        assertEquals("12345", identity.getXuid());
    }

    @Test
    void keyResolverVariantAccepted() throws Exception {
        List<String[]> fingerprints = fps("sha-256", "AA:BB:CC");
        String envelopeB64 = buildValidEnvelope(authKeyPair, clientKeyPair, fingerprints, false);

        PublicKey pub = authKeyPair.getPublic();
        ClientAssertionValidator validator = new ClientAssertionValidator((jws, ctx) -> pub);
        PlayerIdentity identity = validator.validate(envelopeB64, fingerprints);
        assertNotNull(identity);
    }

    @Test
    void missingCpkRejected() throws Exception {
        String token = buildToken(authKeyPair, null, false);
        String envelope = buildEnvelope(clientKeyPair, token, fps("sha-256", "AA:BB:CC"));

        ClientAssertionValidator validator = validatorFor(authKeyPair.getPublic());
        assertThrows(IdentityValidationException.class,
                () -> validator.validate(envelope, fps("sha-256", "AA:BB:CC")));
    }

    @Test
    void expiredTokenRejected() throws Exception {
        List<String[]> fingerprints = fps("sha-256", "AA:BB:CC");
        String envelopeB64 = buildValidEnvelope(authKeyPair, clientKeyPair, fingerprints, true);

        ClientAssertionValidator validator = validatorFor(authKeyPair.getPublic());
        assertThrows(IdentityValidationException.class,
                () -> validator.validate(envelopeB64, fingerprints));
    }

    @Test
    void fingerprintMismatchRejected() throws Exception {
        List<String[]> offeredFingerprints = fps("sha-256", "AA:BB:CC");
        List<String[]> differentFingerprints = fps("sha-256", "11:22:33");

        String envelopeB64 = buildValidEnvelope(authKeyPair, clientKeyPair, offeredFingerprints, false);

        ClientAssertionValidator validator = validatorFor(authKeyPair.getPublic());
        assertThrows(IdentityValidationException.class,
                () -> validator.validate(envelopeB64, differentFingerprints));
    }

    @Test
    void malformedBase64Rejected() {
        ClientAssertionValidator validator = new ClientAssertionValidator((VerificationKeyResolver) null);
        assertThrows(IdentityValidationException.class,
                () -> validator.validate("not-valid-base64!!!", new ArrayList<>()));
    }

    @Test
    void missingIdpRejected() throws Exception {
        String innerJson = "{\"assertion\":\"{\\\"token\\\":\\\"x\\\",\\\"fingerprints\\\":\\\"a..b\\\"}\"}";
        String envelopeB64 = Base64.getEncoder().encodeToString(innerJson.getBytes(StandardCharsets.UTF_8));

        ClientAssertionValidator validator = new ClientAssertionValidator((VerificationKeyResolver) null);
        assertThrows(IdentityValidationException.class,
                () -> validator.validate(envelopeB64, new ArrayList<>()));
    }

    @Test
    void canonicalJsonKeyOrder() {
        List<String[]> fps = Arrays.asList(
                new String[]{"sha-256", "AA:BB"},
                new String[]{"sha-512", "CC:DD"}
        );
        String json = ClientAssertionValidator.buildCanonicalFingerprintJson(fps);
        assertEquals("{\"fingerprint\":[{\"algorithm\":\"sha-256\",\"digest\":\"AA:BB\"},{\"algorithm\":\"sha-512\",\"digest\":\"CC:DD\"}]}", json);
    }

    private ClientAssertionValidator validatorFor(PublicKey key) {
        return new ClientAssertionValidator((jws, ctx) -> key);
    }

    private String buildValidEnvelope(KeyPair authKey, KeyPair clientKey, List<String[]> fingerprints, boolean expired)
            throws Exception {
        String token = buildToken(authKey, clientKey, expired);
        return buildEnvelope(clientKey, token, fingerprints);
    }

    private String buildToken(KeyPair signer, KeyPair cpkHolder, boolean expired) throws Exception {
        long now = System.currentTimeMillis() / 1000L;
        JwtClaims claims = new JwtClaims();
        claims.setIssuer("auth.minecraft.net");
        claims.setIssuedAt(NumericDate.fromSeconds(now));
        if (expired) {
            claims.setExpirationTime(NumericDate.fromSeconds(now - 3600));
        } else {
            claims.setExpirationTime(NumericDate.fromSeconds(now + 3600));
        }
        claims.setClaim("xid", "12345");

        if (cpkHolder != null) {
            String cpkB64 = Base64.getEncoder().encodeToString(cpkHolder.getPublic().getEncoded());
            claims.setClaim("cpk", cpkB64);
        }

        JsonWebSignature jws = new JsonWebSignature();
        jws.setPayload(claims.toJson());
        jws.setKey(signer.getPrivate());
        jws.setAlgorithmHeaderValue(AlgorithmIdentifiers.ECDSA_USING_P384_CURVE_AND_SHA384);
        return jws.getCompactSerialization();
    }

    private String buildEnvelope(KeyPair cpkHolder, String token, List<String[]> fingerprints) throws Exception {
        String canonicalJson = ClientAssertionValidator.buildCanonicalFingerprintJson(fingerprints);

        JsonWebSignature jws = new JsonWebSignature();
        jws.setPayload(canonicalJson);
        jws.setKey(cpkHolder.getPrivate());
        jws.setAlgorithmHeaderValue(AlgorithmIdentifiers.ECDSA_USING_P384_CURVE_AND_SHA384);
        String compact = jws.getCompactSerialization();
        String[] parts = compact.split("\\.", 3);
        String detachedJws = parts[0] + ".." + parts[2];

        String assertionJson = "{\"token\":\"" + token + "\",\"fingerprints\":\"" + detachedJws + "\"}";
        String envelopeJson = "{\"idp\":{\"domain\":\"auth.minecraft.net\",\"protocol\":\"default\"},"
                + "\"assertion\":" + jsonString(assertionJson) + "}";
        return Base64.getEncoder().encodeToString(envelopeJson.getBytes(StandardCharsets.UTF_8));
    }

    private static String jsonString(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static List<String[]> fps(String algorithm, String digest) {
        List<String[]> list = new ArrayList<>();
        list.add(new String[]{algorithm, digest});
        return list;
    }
}
