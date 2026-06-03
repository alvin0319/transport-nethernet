package dev.minjae.bedrock.nethernet.codec;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.util.AttributeKey;
import java.util.List;
import java.util.function.Predicate;
import org.cloudburstmc.protocol.bedrock.netty.BedrockBatchWrapper;
import org.cloudburstmc.protocol.bedrock.netty.BedrockPacketWrapper;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;

public class NetherNetUnreliableRouter extends ChannelOutboundHandlerAdapter {

    public static final String NAME = "nethernet-unreliable-router";

    @SuppressWarnings("unchecked")
    public static final AttributeKey<Predicate<BedrockPacket>> UNRELIABLE_PACKETS_ATTR =
            (AttributeKey<Predicate<BedrockPacket>>) (Object) AttributeKey.valueOf("nethernet.unreliablePackets");

    public static final AttributeKey<Boolean> WRITE_UNRELIABLE_ATTR =
            AttributeKey.valueOf("nethernet.writeUnreliable");

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (msg instanceof BedrockBatchWrapper) {
            ctx.channel().attr(WRITE_UNRELIABLE_ATTR).set(isUnreliable(ctx, (BedrockBatchWrapper) msg));
        }
        ctx.write(msg, promise);
    }

    private static boolean isUnreliable(ChannelHandlerContext ctx, BedrockBatchWrapper msg) {
        Predicate<BedrockPacket> test = ctx.channel().attr(UNRELIABLE_PACKETS_ATTR).get();
        if (test == null) return false;
        List<BedrockPacketWrapper> wrappers = msg.getPackets();
        if (wrappers == null || wrappers.isEmpty()) return false;
        for (BedrockPacketWrapper wrapper : wrappers) {
            BedrockPacket packet = wrapper.getPacket();
            if (packet == null || !test.test(packet)) return false;
        }
        return true;
    }
}
