package dev.minjae.bedrock.nethernet.peer;

import dev.minjae.bedrock.nethernet.identity.PlayerIdentity;
import io.netty.buffer.ByteBufUtil;
import io.netty.util.internal.logging.InternalLogger;
import io.netty.util.internal.logging.InternalLoggerFactory;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.UnknownPacket;
import org.cloudburstmc.protocol.common.PacketSignal;

public class NetherNetBedrockServerSession extends BedrockServerSession {

    private static final InternalLogger log = InternalLoggerFactory.getInstance(NetherNetBedrockServerSession.class);

    public NetherNetBedrockServerSession(BedrockPeer peer, int subClientId) {
        super(peer, subClientId);
    }

    public PlayerIdentity getPlayerIdentity() {
        return ((NetherNetBedrockPeer) getPeer()).getNetherNetChannel().getPlayerIdentity();
    }

    @Override
    protected void onPacket(BedrockPacketWrapper wrapper) {
        BedrockPacket packet = wrapper.getPacket();
        this.logInbound(packet);

        if (packetHandler == null) {
            if (log.isDebugEnabled()) {
                log.debug("Received packet without a packet handler for {}:{}: {}", this.getSocketAddress(), this.subClientId, packet);
            }
        } else if (this.packetHandler.handlePacket(packet) == PacketSignal.UNHANDLED) {
            if (log.isDebugEnabled()) {
                if (packet instanceof UnknownPacket && wrapper.getPacketBuffer() != null) {
                    log.debug("Unhandled packet for {}:{}: {} - Raw: {}",
                            this.getSocketAddress(), this.subClientId, packet,
                            ByteBufUtil.hexDump(wrapper.getPacketBuffer()));
                } else {
                    log.debug("Unhandled packet for {}:{}: {}", this.getSocketAddress(), this.subClientId, packet);
                }
            }
        }
    }
}
