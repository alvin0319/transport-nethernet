package dev.minjae.bedrock.nethernet.codec;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.CompositeByteBuf;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;

public class NetherNetFramingCodec extends ChannelDuplexHandler {

    public static final String NAME = "nethernet-framing";

    private static final int MAX_PAYLOAD_PER_CHUNK = 262144 - 1;

    private CompositeByteBuf fragmentAccumulator;

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (!(msg instanceof ByteBuf)) {
            ctx.fireChannelRead(msg);
            return;
        }
        ByteBuf buf = (ByteBuf) msg;
        try {
            if (!buf.isReadable()) return;

            int header = buf.readUnsignedByte();
            ByteBuf payload = buf.readRetainedSlice(buf.readableBytes());

            if (header == 0) {
                if (fragmentAccumulator != null) {
                    fragmentAccumulator.addComponent(true, payload);
                    ByteBuf complete = fragmentAccumulator;
                    fragmentAccumulator = null;
                    ctx.fireChannelRead(complete);
                } else {
                    ctx.fireChannelRead(payload);
                }
            } else {
                if (fragmentAccumulator == null) {
                    fragmentAccumulator = ctx.alloc().compositeBuffer();
                } else {
                }
                fragmentAccumulator.addComponent(true, payload);
            }
        } finally {
            buf.release();
        }
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        discardAccumulator();
        super.channelInactive(ctx);
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (!(msg instanceof ByteBuf)) {
            ctx.write(msg, promise);
            return;
        }
        ByteBuf payload = (ByteBuf) msg;
        try {
            int readable = payload.readableBytes();
            if (readable <= MAX_PAYLOAD_PER_CHUNK) {
                ByteBuf framed = ctx.alloc().buffer(1 + readable);
                framed.writeByte(0x00);
                framed.writeBytes(payload);
                ctx.write(framed, promise);
            } else {
                writeFragmented(ctx, payload, promise);
            }
        } finally {
            payload.release();
        }
    }

    private void writeFragmented(ChannelHandlerContext ctx, ByteBuf payload, ChannelPromise finalPromise) {
        int total = payload.readableBytes();
        int numFragments = (total + MAX_PAYLOAD_PER_CHUNK - 1) / MAX_PAYLOAD_PER_CHUNK;
        int remaining = numFragments - 1; // header for first fragment

        for (int i = 0; i < numFragments; i++) {
            int chunkSize = Math.min(MAX_PAYLOAD_PER_CHUNK, payload.readableBytes());
            ByteBuf chunk = ctx.alloc().buffer(1 + chunkSize);
            chunk.writeByte(remaining);
            chunk.writeBytes(payload, chunkSize);
            remaining--;

            ChannelPromise p = (i == numFragments - 1) ? finalPromise : ctx.voidPromise();
            ctx.write(chunk, p);
        }
    }

    private void discardAccumulator() {
        if (fragmentAccumulator != null) {
            fragmentAccumulator.release();
            fragmentAccumulator = null;
        }
    }
}
