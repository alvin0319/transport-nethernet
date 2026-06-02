package dev.minjae.bedrock.nethernet.identity;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.consumer.JwtConsumer;
import org.jose4j.jwt.consumer.JwtConsumerBuilder;

public class ClientAssertionValidator {

    public PlayerIdentity validate(String identityAttributeValue, List<String[]> fingerprints)
            throws IdentityValidationException {
        try {
            byte[] envelopeBytes = Base64.getDecoder().decode(identityAttributeValue);
            Map<String, Object> envelope = parseJson(new String(envelopeBytes, StandardCharsets.UTF_8));

            if (envelope.get("idp") == null) {
                throw new IdentityValidationException("Missing 'idp' in identity envelope");
            }

            String assertionJson = (String) envelope.get("assertion");
            if (assertionJson == null) {
                throw new IdentityValidationException("Missing 'assertion' in identity envelope");
            }
            Map<String, Object> assertion = parseJson(assertionJson);
            String token = (String) assertion.get("token");
            String fingerprintsJws = (String) assertion.get("fingerprints");
            if (token == null || fingerprintsJws == null) {
                throw new IdentityValidationException("Missing 'token' or 'fingerprints' in assertion");
            }

            JwtConsumer consumer = new JwtConsumerBuilder()
                    .setSkipSignatureVerification()
                    .setSkipDefaultAudienceValidation()
                    .setRequireExpirationTime()
                    .setAllowedClockSkewInSeconds(30)
                    .build();

            JwtClaims claims = consumer.processToClaims(token);

            PublicKey cpk = extractCpk(claims);

            String canonicalJson = buildCanonicalFingerprintJson(fingerprints);
            verifyDetachedJws(fingerprintsJws, canonicalJson, cpk);

            return extractPlayerIdentity(claims);

        } catch (IdentityValidationException e) {
            throw e;
        } catch (Exception e) {
            throw new IdentityValidationException("Identity validation failed: " + e.getMessage(), e);
        }
    }

    private PublicKey extractCpk(JwtClaims claims) throws IdentityValidationException {
        try {
            Object cpkObj = claims.getClaimValue("cpk");
            if (cpkObj == null) {
                throw new IdentityValidationException("Missing 'cpk' claim in GameServerToken");
            }
            String cpkB64 = cpkObj instanceof String ? (String) cpkObj : cpkObj.toString();
            byte[] pkixBytes = Base64.getDecoder().decode(cpkB64);
            return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(pkixBytes));
        } catch (Exception e) {
            throw new IdentityValidationException("Failed to parse 'cpk' claim: " + e.getMessage(), e);
        }
    }

    private void verifyDetachedJws(String detachedJws, String payload, PublicKey key)
            throws IdentityValidationException {
        try {
            String[] parts = detachedJws.split("\\.");
            if (parts.length != 3 || !parts[1].isEmpty()) {
                throw new IdentityValidationException("Malformed detached JWS: expected header..signature");
            }
            String payloadB64 = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
            String reconstructed = parts[0] + "." + payloadB64 + "." + parts[2];

            JsonWebSignature jws = new JsonWebSignature();
            jws.setCompactSerialization(reconstructed);
            jws.setKey(key);
            if (!jws.verifySignature()) {
                throw new IdentityValidationException("Fingerprint JWS signature verification failed");
            }
        } catch (IdentityValidationException e) {
            throw e;
        } catch (Exception e) {
            throw new IdentityValidationException("JWS verification error: " + e.getMessage(), e);
        }
    }

    private PlayerIdentity extractPlayerIdentity(JwtClaims claims) throws IdentityValidationException {
        try {
            String xuid = claims.getStringClaimValue("XUID");
            String uuidStr = claims.getStringClaimValue("identity");
            String playFabId = claims.getStringClaimValue("PlayFabId");
            UUID uuid = uuidStr != null ? UUID.fromString(uuidStr) : null;
            return new PlayerIdentity(xuid, uuid, playFabId);
        } catch (Exception e) {
            throw new IdentityValidationException("Failed to extract player identity claims: " + e.getMessage(), e);
        }
    }

    static String buildCanonicalFingerprintJson(List<String[]> fingerprints) {
        StringBuilder sb = new StringBuilder("{\"fingerprint\":[");
        for (int i = 0; i < fingerprints.size(); i++) {
            if (i > 0) sb.append(",");
            String[] fp = fingerprints.get(i);
            sb.append("{\"algorithm\":\"").append(fp[0])
                    .append("\",\"digest\":\"").append(fp[1]).append("\"}");
        }
        sb.append("]}");
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseJson(String json) throws IdentityValidationException {
        try {
            return org.jose4j.json.JsonUtil.parseJson(json);
        } catch (Exception e) {
            throw new IdentityValidationException("Failed to parse JSON: " + e.getMessage(), e);
        }
    }
}
