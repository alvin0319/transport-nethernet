package dev.minjae.bedrock.nethernet.signaling;

import dev.minjae.bedrock.nethernet.NetherNetUdpPortConfig;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;

public final class SdpUtils {

    private SdpUtils() {
    }

    public static List<String[]> extractFingerprints(String sdp) {
        List<String[]> result = new ArrayList<>();
        for (String line : sdp.split("\r?\n")) {
            if (line.startsWith("a=fingerprint:")) {
                String value = line.substring("a=fingerprint:".length()).trim();
                int space = value.indexOf(' ');
                if (space > 0) {
                    result.add(new String[]{value.substring(0, space), value.substring(space + 1)});
                }
            }
        }
        return result;
    }

    public static String extractIdentity(String sdp) {
        for (String line : sdp.split("\r?\n")) {
            if (line.startsWith("m=")) break;
            if (line.startsWith("a=identity:")) {
                return line.substring("a=identity:".length()).trim();
            }
        }
        return null;
    }

    public static String stripIdentity(String sdp) {
        String separator = sdp.contains("\r\n") ? "\r\n" : "\n";
        StringBuilder out = new StringBuilder();
        for (String line : sdp.split("\r?\n")) {
            if (line.startsWith("a=identity:")) continue;
            out.append(line).append(separator);
        }
        return out.toString();
    }

    public static String insertIdentity(String sdp, String identityValue) {
        String separator = sdp.contains("\r\n") ? "\r\n" : "\n";
        String[] lines = sdp.split("\r?\n");
        StringBuilder out = new StringBuilder();

        int firstMLineIdx = -1;
        int lastSessionFingerprintIdx = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].startsWith("m=")) {
                firstMLineIdx = i;
                break;
            }
            if (lines[i].startsWith("a=fingerprint:")) {
                lastSessionFingerprintIdx = i;
            }
        }

        int insertAfterIdx = lastSessionFingerprintIdx >= 0
                ? lastSessionFingerprintIdx
                : (firstMLineIdx > 0 ? firstMLineIdx - 1 : -1);

        for (int i = 0; i < lines.length; i++) {
            if (i == firstMLineIdx && insertAfterIdx < 0) {
                out.append("a=identity:").append(identityValue).append(separator);
            }
            out.append(lines[i]).append(separator);
            if (i == insertAfterIdx) {
                out.append("a=identity:").append(identityValue).append(separator);
            }
        }
        return out.toString();
    }

    public static String injectSrflxCandidates(String sdp, NetherNetUdpPortConfig udpPortConfig) {
        if (udpPortConfig == null) return sdp;
        String separator = sdp.contains("\r\n") ? "\r\n" : "\n";
        StringBuilder out = new StringBuilder();
        int syntheticFoundation = 9000;

        for (String line : sdp.split("\r?\n")) {
            out.append(line).append(separator);
            if (line.startsWith("a=candidate:") && line.contains("typ host")) {
                CandidateLine parsed = parseCandidateLine(line);
                if (parsed != null) {
                    InetSocketAddress local = new InetSocketAddress(parsed.address, parsed.port);
                    InetSocketAddress pub = udpPortConfig.mapToExternal(local);
                    if (pub != null) {
                        long srflxPriority = Math.max(parsed.priority - 1, 1);
                        String srflx = "a=candidate:" + syntheticFoundation + " " + parsed.component
                                + " udp " + srflxPriority
                                + " " + pub.getAddress().getHostAddress() + " " + pub.getPort()
                                + " typ srflx raddr " + parsed.address + " rport " + parsed.port;
                        out.append(srflx).append(separator);
                        syntheticFoundation++;
                    }
                }
            }
        }
        return out.toString();
    }

    private static CandidateLine parseCandidateLine(String line) {
        // a=candidate:<foundation> <component> <transport> <priority> <address> <port> typ host ...
        try {
            String body = line.substring("a=candidate:".length());
            String[] parts = body.split(" ");
            if (parts.length < 8) return null;
            int component = Integer.parseInt(parts[1]);
            long priority = Long.parseLong(parts[3]);
            String address = parts[4];
            int port = Integer.parseInt(parts[5]);
            return new CandidateLine(component, priority, address, port);
        } catch (Exception e) {
            return null;
        }
    }

    private static final class CandidateLine {
        final int component;
        final long priority;
        final String address;
        final int port;

        CandidateLine(int component, long priority, String address, int port) {
            this.component = component;
            this.priority = priority;
            this.address = address;
            this.port = port;
        }
    }
}
