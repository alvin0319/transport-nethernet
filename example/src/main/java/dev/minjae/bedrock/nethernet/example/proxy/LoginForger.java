package dev.minjae.bedrock.nethernet.example.proxy;

import org.cloudburstmc.protocol.bedrock.data.auth.AuthType;
import org.cloudburstmc.protocol.bedrock.data.auth.TokenPayload;
import org.cloudburstmc.protocol.bedrock.packet.LoginPacket;
import org.cloudburstmc.protocol.bedrock.util.ChainValidationResult;
import org.cloudburstmc.protocol.bedrock.util.EncryptionUtils;
import org.jose4j.json.JsonUtil;
import org.jose4j.jws.AlgorithmIdentifiers;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.jwx.HeaderParameterNames;

import java.security.KeyPair;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

class LoginForger {

    static LoginPacket forge(LoginPacket original, KeyPair proxyKeyPair) throws Exception {
        ChainValidationResult chain = EncryptionUtils.validatePayload(original.getAuthPayload());
        ChainValidationResult.IdentityData id = chain.identityClaims().extraData;

        String b64Pub = Base64.getEncoder().encodeToString(proxyKeyPair.getPublic().getEncoded());

        String token   = buildSelfSignedToken(proxyKeyPair, b64Pub, id);
        String skinJwt = resignJwt(original.getClientJwt(), proxyKeyPair, b64Pub);

        LoginPacket forged = new LoginPacket();
        forged.setProtocolVersion(original.getProtocolVersion());
        forged.setAuthPayload(new TokenPayload(token, AuthType.SELF_SIGNED));
        forged.setClientJwt(skinJwt);
        return forged;
    }

    private static String buildSelfSignedToken(KeyPair kp, String b64Pub,
                                               ChainValidationResult.IdentityData id) throws Exception {
        long now = System.currentTimeMillis() / 1000;

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("nbf", now - 60);
        payload.put("exp", now + 3600);
        payload.put("iss", "self");
        payload.put("cpk",   b64Pub);
        payload.put("xname", id.displayName);
        payload.put("xid",   id.xuid != null ? id.xuid : "");
        if (id.minecraftId != null) {
            payload.put("mid", id.minecraftId);
        }

        JsonWebSignature jws = new JsonWebSignature();
        jws.setAlgorithmHeaderValue(AlgorithmIdentifiers.ECDSA_USING_P384_CURVE_AND_SHA384);
        jws.setHeader(HeaderParameterNames.X509_URL, b64Pub);
        jws.setKey(kp.getPrivate());
        jws.setPayload(JsonUtil.toJson(payload));
        return jws.getCompactSerialization();
    }

    private static String resignJwt(String originalJwt, KeyPair kp, String b64Pub) throws Exception {
        JsonWebSignature orig = new JsonWebSignature();
        orig.setCompactSerialization(originalJwt);

        JsonWebSignature jws = new JsonWebSignature();
        jws.setAlgorithmHeaderValue(AlgorithmIdentifiers.ECDSA_USING_P384_CURVE_AND_SHA384);
        jws.setHeader(HeaderParameterNames.X509_URL, b64Pub);
        jws.setKey(kp.getPrivate());
        jws.setPayload(orig.getUnverifiedPayload());
        return jws.getCompactSerialization();
    }
}
