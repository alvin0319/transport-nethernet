package dev.minjae.bedrock.nethernet;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class NetherNetUdpPortConfig {

    private final List<Entry> entries;
    private final int minPort;
    private final int maxPort;

    private NetherNetUdpPortConfig(List<Entry> entries) {
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        int min = 0, max = 0;
        for (Entry e : entries) {
            if (e.constraintOnly) {
                if (min == 0 || e.internalStart < min) min = e.internalStart;
                if (max == 0 || e.internalEnd > max) max = e.internalEnd;
            }
        }
        this.minPort = min;
        this.maxPort = max;
    }

    public int getMinPort() {
        return minPort;
    }

    public int getMaxPort() {
        return maxPort;
    }

    public List<Entry> getEntries() {
        return entries;
    }

    public InetSocketAddress mapToExternal(InetSocketAddress local) {
        for (Entry e : entries) {
            InetSocketAddress result = e.mapToExternal(local);
            if (result != null) return result;
        }
        return null;
    }

    /**
     * Parses one or more comma-separated UDP port constraints and NAT mappings.
     *
     * <p>Supported forms per entry:
     * <ul>
     *   <li>{@code port} or {@code start-end} — local UDP port constraint only</li>
     *   <li>{@code external:internal} — port-range NAT mapping (no specific external IP)</li>
     *   <li>{@code ip:external:internal} — port-range NAT mapping with IPv4 external address</li>
     *   <li>{@code [ipv6]:external:internal} — port-range NAT mapping with IPv6 external address</li>
     * </ul>
     * Each side of a NAT mapping may be a single port or a {@code start-end} range;
     * if both are ranges they must be the same length.
     */
    public static NetherNetUdpPortConfig parse(String csv) {
        List<Entry> entries = new ArrayList<>();
        for (String raw : csv.split(",")) {
            String s = raw.trim();
            if (!s.isEmpty()) {
                entries.add(parseEntry(s));
            }
        }
        return new NetherNetUdpPortConfig(entries);
    }

    public static Builder builder() {
        return new Builder();
    }

    private static Entry parseEntry(String s) {
        if (s.startsWith("[")) {
            // IPv6 form: [addr]:external:internal
            int bracket = s.indexOf(']');
            if (bracket < 0) throw new IllegalArgumentException("Malformed IPv6 entry: " + s);
            String ipStr = s.substring(1, bracket);
            String rest = s.substring(bracket + 1);
            if (!rest.startsWith(":")) throw new IllegalArgumentException("Expected ':' after ']' in: " + s);
            String[] parts = rest.substring(1).split(":", 2);
            if (parts.length != 2)
                throw new IllegalArgumentException("Expected external:internal after IPv6 address in: " + s);
            return new Entry(false,
                    parseRange(parts[1])[0], parseRange(parts[1])[1],
                    resolveIp(ipStr, s),
                    parseRange(parts[0])[0], parseRange(parts[0])[1]);
        }

        String[] colonParts = s.split(":");
        if (colonParts.length == 1) {
            int[] r = parseRange(colonParts[0]);
            return new Entry(true, r[0], r[1], null, 0, 0);
        } else if (colonParts.length == 2) {
            int[] ext = parseRange(colonParts[0]);
            int[] intern = parseRange(colonParts[1]);
            return new Entry(false, intern[0], intern[1], null, ext[0], ext[1]);
        } else if (colonParts.length == 3) {
            // IPv4: ip:external:internal
            int[] ext = parseRange(colonParts[1]);
            int[] intern = parseRange(colonParts[2]);
            return new Entry(false, intern[0], intern[1], resolveIp(colonParts[0], s), ext[0], ext[1]);
        } else {
            throw new IllegalArgumentException("Cannot parse server-udp-ports entry: " + s);
        }
    }

    private static int[] parseRange(String s) {
        s = s.trim();
        int dash = s.indexOf('-');
        if (dash < 0) {
            int port = Integer.parseInt(s);
            return new int[]{port, port};
        }
        return new int[]{Integer.parseInt(s.substring(0, dash).trim()),
                Integer.parseInt(s.substring(dash + 1).trim())};
    }

    private static InetAddress resolveIp(String ip, String context) {
        try {
            return InetAddress.getByName(ip);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("Invalid IP address '" + ip + "' in: " + context, e);
        }
    }

    public static final class Entry {
        public final boolean constraintOnly;
        public final int internalStart;
        public final int internalEnd;
        public final InetAddress externalIp;
        public final int externalStart;
        public final int externalEnd;

        private Entry(boolean constraintOnly, int internalStart, int internalEnd,
                      InetAddress externalIp, int externalStart, int externalEnd) {
            if (!constraintOnly && (externalEnd - externalStart) != (internalEnd - internalStart)) {
                throw new IllegalArgumentException(
                        "External and internal port ranges must have equal length");
            }
            this.constraintOnly = constraintOnly;
            this.internalStart = internalStart;
            this.internalEnd = internalEnd;
            this.externalIp = externalIp;
            this.externalStart = externalStart;
            this.externalEnd = externalEnd;
        }

        public InetSocketAddress mapToExternal(InetSocketAddress local) {
            if (constraintOnly) return null;
            int port = local.getPort();
            if (port < internalStart || port > internalEnd) return null;
            int externalPort = externalStart + (port - internalStart);
            InetAddress addr = externalIp != null ? externalIp : local.getAddress();
            return new InetSocketAddress(addr, externalPort);
        }
    }

    public static final class Builder {
        private final List<Entry> entries = new ArrayList<>();

        public Builder constrainPorts(int start, int end) {
            entries.add(new Entry(true, start, end, null, 0, 0));
            return this;
        }

        public Builder mapPorts(int externalStart, int externalEnd, int internalStart, int internalEnd) {
            entries.add(new Entry(false, internalStart, internalEnd, null, externalStart, externalEnd));
            return this;
        }

        public Builder mapPorts(InetAddress externalIp, int externalStart, int externalEnd,
                                int internalStart, int internalEnd) {
            entries.add(new Entry(false, internalStart, internalEnd, externalIp, externalStart, externalEnd));
            return this;
        }

        public NetherNetUdpPortConfig build() {
            return new NetherNetUdpPortConfig(entries);
        }
    }
}
