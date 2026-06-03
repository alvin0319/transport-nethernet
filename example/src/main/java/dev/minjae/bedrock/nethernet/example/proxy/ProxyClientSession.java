package dev.minjae.bedrock.nethernet.example.proxy;

import org.cloudburstmc.protocol.bedrock.BedrockClientSession;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockSession;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ProxyClientSession extends BedrockClientSession {
    private final BedrockSession upstream;

    public static Logger logger = LoggerFactory.getLogger(ProxyClientSession.class);

    public ProxyClientSession(BedrockPeer peer, int subClientId, BedrockSession upstream) {
        super(peer, subClientId);
        this.upstream = upstream;
    }

    @Override
    protected void onPacket(BedrockPacketWrapper wrapper) {
        if (packetHandler != null && packetHandler.handlePacket(wrapper.getPacket()) == PacketSignal.HANDLED) {
            return;
        }
        upstream.sendPacket(wrapper.retain().getPacket());
    }
}
