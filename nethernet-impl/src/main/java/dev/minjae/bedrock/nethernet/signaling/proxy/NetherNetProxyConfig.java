package dev.minjae.bedrock.nethernet.signaling.proxy;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class NetherNetProxyConfig {

    private final List<CidrRange> trustedProxies;
    private final String forwardedForHeader;
    private final boolean proxyProtocol;

    private NetherNetProxyConfig(Builder b) {
        this.trustedProxies = Collections.unmodifiableList(new ArrayList<>(b.trustedProxies));
        this.forwardedForHeader = b.forwardedForHeader;
        this.proxyProtocol = b.proxyProtocol;
    }

    public List<CidrRange> getTrustedProxies() {
        return trustedProxies;
    }

    public String getForwardedForHeader() {
        return forwardedForHeader;
    }

    public boolean isProxyProtocol() {
        return proxyProtocol;
    }

    public boolean isTrustedProxy(InetAddress address) {
        for (CidrRange range : trustedProxies) {
            if (range.contains(address)) return true;
        }
        return false;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private final List<CidrRange> trustedProxies = new ArrayList<>();
        private String forwardedForHeader = "X-Forwarded-For";
        private boolean proxyProtocol = false;

        public Builder trustProxy(String cidr) {
            trustedProxies.add(CidrRange.parse(cidr));
            return this;
        }

        public Builder forwardedForHeader(String headerName) {
            this.forwardedForHeader = headerName;
            return this;
        }

        public Builder proxyProtocol(boolean enabled) {
            this.proxyProtocol = enabled;
            return this;
        }

        public NetherNetProxyConfig build() {
            return new NetherNetProxyConfig(this);
        }
    }

    public static final class CidrRange {
        private final byte[] network;
        private final int prefixLength;

        private CidrRange(byte[] network, int prefixLength) {
            this.network = network;
            this.prefixLength = prefixLength;
        }

        public static CidrRange parse(String cidr) {
            try {
                String[] parts = cidr.split("/");
                InetAddress addr = InetAddress.getByName(parts[0]);
                int prefix = parts.length > 1 ? Integer.parseInt(parts[1]) : addr.getAddress().length * 8;
                return new CidrRange(addr.getAddress(), prefix);
            } catch (Exception e) {
                throw new IllegalArgumentException("Invalid CIDR: " + cidr, e);
            }
        }

        public boolean contains(InetAddress address) {
            byte[] other = address.getAddress();
            if (other.length != network.length) return false;
            int fullBytes = prefixLength / 8;
            int remaining = prefixLength % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (network[i] != other[i]) return false;
            }
            if (remaining > 0) {
                int mask = 0xFF << (8 - remaining);
                return (network[fullBytes] & mask) == (other[fullBytes] & mask);
            }
            return true;
        }
    }
}
