package dev.minjae.bedrock.nethernet.identity;

import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.cloudburstmc.protocol.bedrock.data.auth.AuthType;
import org.cloudburstmc.protocol.bedrock.util.ChainValidationResult;
import org.cloudburstmc.protocol.bedrock.util.EncryptionUtils;
import org.jose4j.json.JsonUtil;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.consumer.JwtConsumerBuilder;
import org.jose4j.keys.resolvers.VerificationKeyResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ClientAssertionValidator {

    private static final Logger log = LoggerFactory.getLogger(ClientAssertionValidator.class);

    /**
     * Custom key resolver for non-standard deployments. When null, validation falls through to
     * {@link EncryptionUtils#validateToken} which uses the Minecraft auth JWKS endpoint discovered
     * at startup. Pass a resolver only if you need to override the default trust anchor.
     */
    private final VerificationKeyResolver keyResolver;

    public ClientAssertionValidator() {
        this((VerificationKeyResolver) null);
    }

    public ClientAssertionValidator(VerificationKeyResolver keyResolver) {
        this.keyResolver = keyResolver;
    }


    public ClientAssertionValidator(PublicKey singleKey) {
        this(singleKey == null ? null : (jws, ctx) -> singleKey);
    }

    public PlayerIdentity validate(String identityAttributeValue, List<String[]> fingerprints)
            throws IdentityValidationException {
        try {
            byte[] envelopeBytes = Base64.getDecoder().decode(identityAttributeValue);
            Map<String, Object> envelope = parseJson(new String(envelopeBytes, StandardCharsets.UTF_8));

            Object idpObj = envelope.get("idp");
            if (idpObj == null) {
                throw new IdentityValidationException("Missing 'idp' in identity envelope");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> idp = (Map<String, Object>) idpObj;
            if (!"default".equals(idp.get("protocol"))) {
                throw new IdentityValidationException("Unsupported idp.protocol: " + idp.get("protocol"));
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

            TokenVerificationResult verified = verifyGameServerToken(token);

            String canonicalJson = buildCanonicalFingerprintJson(fingerprints);
            verifyDetachedJws(fingerprintsJws, canonicalJson, verified.cpk);

            return verified.identity;

        } catch (IdentityValidationException e) {
            throw e;
        } catch (Exception e) {
            throw new IdentityValidationException("Identity validation failed: " + e.getMessage(), e);
        }
    }

    private TokenVerificationResult verifyGameServerToken(String token) throws IdentityValidationException {
        if (keyResolver != null) {
            return verifyWithCustomResolver(token);
        }
        return verifyWithEncryptionUtils(token);
    }

    private TokenVerificationResult verifyWithEncryptionUtils(String token) throws IdentityValidationException {
        try {
            ChainValidationResult result = EncryptionUtils.validateToken(AuthType.FULL, token);
            ChainValidationResult.IdentityClaims claims = result.identityClaims();

            PublicKey cpk = claims.parsedIdentityPublicKey();
            if (cpk == null) {
                throw new IdentityValidationException("Missing 'cpk' claim in GameServerToken");
            }

            ChainValidationResult.IdentityData data = claims.extraData;
            return new TokenVerificationResult(
                    cpk,
                    new PlayerIdentity(data.xuid, data.identity, data.minecraftId)
            );
        } catch (IdentityValidationException e) {
            throw e;
        } catch (Exception e) {
            throw new IdentityValidationException("GameServerToken validation failed: " + e.getMessage(), e);
        }
    }

    private TokenVerificationResult verifyWithCustomResolver(String token) throws IdentityValidationException {
        try {
            JwtClaims claims = new JwtConsumerBuilder()
                    .setVerificationKeyResolver(keyResolver)
                    .setRequireExpirationTime()
                    .setAllowedClockSkewInSeconds(30)
                    .setSkipDefaultAudienceValidation()
                    .build()
                    .processToClaims(token);

            Object cpkObj = claims.getClaimValue("cpk");
            if (cpkObj == null) {
                throw new IdentityValidationException("Missing 'cpk' claim in GameServerToken");
            }
            String cpkB64 = cpkObj instanceof String ? (String) cpkObj : cpkObj.toString();
            PublicKey cpk = EncryptionUtils.parseKey(cpkB64);

            String xuid = claims.getStringClaimValue("xid");
            String minecraftId = claims.getStringClaimValue("mid");
            UUID uuid = xuid != null
                    ? UUID.nameUUIDFromBytes(("pocket-auth-1-xuid:" + xuid).getBytes(StandardCharsets.UTF_8))
                    : null;

            return new TokenVerificationResult(cpk, new PlayerIdentity(xuid, uuid, minecraftId));
        } catch (IdentityValidationException e) {
            throw e;
        } catch (Exception e) {
            throw new IdentityValidationException("GameServerToken validation failed: " + e.getMessage(), e);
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
            return JsonUtil.parseJson(json);
        } catch (Exception e) {
            throw new IdentityValidationException("Failed to parse JSON: " + e.getMessage(), e);
        }
    }

    private static final class TokenVerificationResult {
        final PublicKey cpk;
        final PlayerIdentity identity;

        TokenVerificationResult(PublicKey cpk, PlayerIdentity identity) {
            this.cpk = cpk;
            this.identity = identity;
        }
    }
}
