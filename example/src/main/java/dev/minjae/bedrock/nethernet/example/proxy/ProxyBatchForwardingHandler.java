package dev.minjae.bedrock.nethernet.example.proxy;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.cloudburstmc.protocol.bedrock.netty.BedrockBatchWrapper;

/**
 * Intercepts {@link BedrockBatchWrapper} messages before they reach {@code BedrockBatchDecoder}
 * and writes the raw uncompressed batch directly to the target channel, bypassing per-packet
 * decode/encode entirely.
 */
public class ProxyBatchForwardingHandler extends ChannelInboundHandlerAdapter {
    public static final String NAME = "proxy-batch-forwarder";

    private final Channel target;

    public ProxyBatchForwardingHandler(Channel target) {
        this.target = target;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (!(msg instanceof BedrockBatchWrapper)) {
            ctx.fireChannelRead(msg);
            return;
        }
        BedrockBatchWrapper wrapper = (BedrockBatchWrapper) msg;
        try {
            ByteBuf uncompressed = wrapper.getUncompressed();
            if (uncompressed != null && uncompressed.isReadable()) {
                BedrockBatchWrapper forward = BedrockBatchWrapper.newInstance(null, uncompressed.retain());
                target.writeAndFlush(forward);
            }
        } finally {
            wrapper.release();
        }
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        cause.printStackTrace();
        ctx.close();
    }
}
