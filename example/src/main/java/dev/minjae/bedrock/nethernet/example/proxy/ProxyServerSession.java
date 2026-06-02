package dev.minjae.bedrock.nethernet.example.proxy;

import io.netty.buffer.ByteBuf;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.BedrockSession;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.packet.UnknownPacket;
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
        logger.debug("client->downstream pkt={} handler={}", wrapper.getPacket(), packetHandler != null ? packetHandler.getClass().getSimpleName() : "null");
        if (packetHandler != null && packetHandler.handlePacket(wrapper.getPacket()) == PacketSignal.HANDLED) {
            return;
        }
        BedrockSession ds = this.downstream;
        if (ds != null) {
            forwardRaw(wrapper, ds);
        }
    }

    static void forwardRaw(BedrockPacketWrapper wrapper, BedrockSession target) {
        ByteBuf buffer = wrapper.getPacketBuffer()
                .retainedSlice()
                .skipBytes(wrapper.getHeaderLength());
        UnknownPacket pkt = new UnknownPacket();
        pkt.setPayload(buffer);
        pkt.setPacketId(wrapper.getPacketId());
        target.sendPacket(pkt);
    }
}
