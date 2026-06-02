package dev.minjae.bedrock.nethernet.identity;

import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;

public final class NetherNetIdentityConfig {

    private final String domain;
    private final ECPrivateKey privateKey;
    private final ECPublicKey publicKey;

    public NetherNetIdentityConfig(String domain, ECPrivateKey privateKey, ECPublicKey publicKey) {
        this.domain = domain;
        this.privateKey = privateKey;
        this.publicKey = publicKey;
    }

    public static NetherNetIdentityConfig of(String domain, KeyPair keyPair) {
        return new NetherNetIdentityConfig(domain, (ECPrivateKey) keyPair.getPrivate(), (ECPublicKey) keyPair.getPublic());
    }

    public String getDomain() {
        return domain;
    }

    public ECPrivateKey getPrivateKey() {
        return privateKey;
    }

    public ECPublicKey getPublicKey() {
        return publicKey;
    }
}
