package dev.minjae.bedrock.nethernet.example.proxy;

import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.BedrockSession;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ProxyServerSession extends BedrockServerSession {
    private volatile BedrockSession downstream;

    public ProxyServerSession(BedrockPeer peer, int subClientId) {
        super(peer, subClientId);
    }

    public void setDownstream(BedrockSession downstream) {
        this.downstream = downstream;
    }

    public static Logger logger = LoggerFactory.getLogger(ProxyServerSession.class);

    @Override
    protected void onPacket(BedrockPacketWrapper wrapper) {
        if (packetHandler != null && packetHandler.handlePacket(wrapper.getPacket()) == PacketSignal.HANDLED) {
            return;
        }
        BedrockSession ds = this.downstream;
        if (ds != null) {
            ds.sendPacket(wrapper.retain().getPacket());
        }
    }
}
