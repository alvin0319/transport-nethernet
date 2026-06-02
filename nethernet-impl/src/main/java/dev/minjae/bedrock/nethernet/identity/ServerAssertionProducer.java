package dev.minjae.bedrock.nethernet.identity;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.jose4j.jws.AlgorithmIdentifiers;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.NumericDate;
import org.jose4j.lang.JoseException;

public class ServerAssertionProducer {

    private static final long TOKEN_VALIDITY_SECONDS = 24 * 60 * 60;

    private final NetherNetIdentityConfig identity;
    private volatile CachedToken cachedToken;

    public ServerAssertionProducer(NetherNetIdentityConfig identity) {
        this.identity = identity;
    }

    public String produce(List<String[]> fingerprints) throws IdentityValidationException {
        try {
            String token = getOrCreateToken();
            String fingerprintsJws = signFingerprints(fingerprints);

            String assertionJson = "{\"fingerprints\":\"" + fingerprintsJws + "\","
                    + "\"token\":\"" + token + "\"}";

            String envelopeJson = "{"
                    + "\"assertion\":" + jsonString(assertionJson) + ","
                    + "\"idp\":{\"domain\":\"" + identity.getDomain() + "\",\"protocol\":\"default\"}"
                    + "}";

            return Base64.getEncoder().encodeToString(envelopeJson.getBytes(StandardCharsets.UTF_8));
        } catch (IdentityValidationException e) {
            throw e;
        } catch (Exception e) {
            throw new IdentityValidationException("Failed to produce server assertion: " + e.getMessage(), e);
        }
    }

    private String getOrCreateToken() throws JoseException, IdentityValidationException {
        CachedToken ct = cachedToken;
        long nowSeconds = System.currentTimeMillis() / 1000L;
        if (ct != null && ct.expiresAt > nowSeconds + 60) {
            return ct.compact;
        }
        synchronized (this) {
            ct = cachedToken;
            if (ct != null && ct.expiresAt > nowSeconds + 60) {
                return ct.compact;
            }
            String compact = buildToken(nowSeconds);
            cachedToken = new CachedToken(compact, nowSeconds + TOKEN_VALIDITY_SECONDS);
            return compact;
        }
    }

    private String buildToken(long nowSeconds) throws JoseException, IdentityValidationException {
        try {
            String cpk = Base64.getEncoder().encodeToString(identity.getPublicKey().getEncoded());

            JwtClaims claims = new JwtClaims();
            claims.setIssuer(identity.getDomain());
            claims.setIssuedAt(NumericDate.fromSeconds(nowSeconds));
            claims.setExpirationTime(NumericDate.fromSeconds(nowSeconds + TOKEN_VALIDITY_SECONDS));
            claims.setClaim("cpk", cpk);

            JsonWebSignature jws = new JsonWebSignature();
            jws.setPayload(claims.toJson());
            jws.setKey(identity.getPrivateKey());
            jws.setAlgorithmHeaderValue(AlgorithmIdentifiers.ECDSA_USING_P384_CURVE_AND_SHA384);
            return jws.getCompactSerialization();
        } catch (JoseException e) {
            throw e;
        } catch (Exception e) {
            throw new IdentityValidationException("Failed to build server identity JWT: " + e.getMessage(), e);
        }
    }

    private String signFingerprints(List<String[]> fingerprints) throws IdentityValidationException {
        try {
            String canonicalJson = ClientAssertionValidator.buildCanonicalFingerprintJson(fingerprints);

            JsonWebSignature jws = new JsonWebSignature();
            jws.setPayload(canonicalJson);
            jws.setKey(identity.getPrivateKey());
            jws.setAlgorithmHeaderValue(AlgorithmIdentifiers.ECDSA_USING_P384_CURVE_AND_SHA384);

            String compact = jws.getCompactSerialization(); // header.payload.signature
            String[] parts = compact.split("\\.", 3);
            if (parts.length != 3) {
                throw new IdentityValidationException("Unexpected JWS compact form: " + compact);
            }
            return parts[0] + ".." + parts[2]; // header..signature
        } catch (IdentityValidationException e) {
            throw e;
        } catch (Exception e) {
            throw new IdentityValidationException("Failed to sign fingerprints: " + e.getMessage(), e);
        }
    }

    private static String jsonString(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static final class CachedToken {
        final String compact;
        final long expiresAt;

        CachedToken(String compact, long expiresAt) {
            this.compact = compact;
            this.expiresAt = expiresAt;
        }
    }
}
