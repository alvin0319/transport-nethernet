package dev.minjae.bedrock.nethernet.initializer;

import dev.minjae.bedrock.nethernet.codec.NetherNetCompressionDecoder;
import dev.minjae.bedrock.nethernet.codec.NetherNetCompressionEncoder;
import dev.minjae.bedrock.nethernet.codec.NetherNetFramingCodec;
import dev.minjae.bedrock.nethernet.codec.NetherNetUnreliableRouter;
import dev.minjae.bedrock.nethernet.peer.NetherNetBedrockPeer;
import dev.minjae.bedrock.nethernet.peer.NetherNetBedrockServerSession;
import io.netty.channel.Channel;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.NoopCompression;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.SimpleCompressionStrategy;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec_v3;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockChannelInitializer;

public abstract class NetherNetServerInitializer extends BedrockChannelInitializer<BedrockServerSession> {

    private static final SimpleCompressionStrategy NOOP = new SimpleCompressionStrategy(new NoopCompression());

    @Override
    protected void preInitChannel(Channel channel) {
        channel.pipeline().addLast(NetherNetFramingCodec.NAME, new NetherNetFramingCodec());
        channel.pipeline().addLast(NetherNetCompressionDecoder.NAME, new NetherNetCompressionDecoder(NOOP, false));
        channel.pipeline().addLast(NetherNetCompressionEncoder.NAME, new NetherNetCompressionEncoder(NOOP, false, 1));
        channel.pipeline().addLast(NetherNetUnreliableRouter.NAME, new NetherNetUnreliableRouter());
    }

    @Override
    protected void initPacketCodec(Channel channel) {
        channel.pipeline().addLast(BedrockPacketCodec.NAME, new BedrockPacketCodec_v3());
    }

    @Override
    protected BedrockPeer createPeer(Channel channel) {
        return new NetherNetBedrockPeer(channel, this::createSession);
    }

    @Override
    protected BedrockServerSession createSession0(BedrockPeer peer, int subClientId) {
        return new NetherNetBedrockServerSession(peer, subClientId);
    }
}
