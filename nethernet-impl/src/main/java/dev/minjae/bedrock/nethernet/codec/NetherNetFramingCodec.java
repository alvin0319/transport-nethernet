package dev.minjae.bedrock.nethernet.codec;

import dev.minjae.bedrock.nethernet.channel.NetherNetUnreliableFrame;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.CompositeByteBuf;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NetherNetFramingCodec extends ChannelDuplexHandler {

    private static final Logger log = LoggerFactory.getLogger(NetherNetFramingCodec.class);

    public static final String NAME = "nethernet-framing";

    private static final int MAX_PAYLOAD_PER_CHUNK = 262143;
    private static final int MAX_FRAGMENT_COUNT = 256;
    private static final int MAX_REASSEMBLED_SIZE = 16 * 1024 * 1024;

    private CompositeByteBuf fragmentAccumulator;

    private int expectedCountdown = -1;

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

            if (header == 0) {
                if (fragmentAccumulator != null) {
                    if (expectedCountdown != 0) {
                        log.warn("Fragment out of order: expected countdown {}, got 0 (final)", expectedCountdown);
                        resetAccumulator();
                        return;
                    }
                    fragmentAccumulator.addComponent(true, buf.readRetainedSlice(buf.readableBytes()));
                    ByteBuf complete = fragmentAccumulator;
                    fragmentAccumulator = null;
                    expectedCountdown = -1;
                    ctx.fireChannelRead(complete);
                } else {
                    ctx.fireChannelRead(buf.readRetainedSlice(buf.readableBytes()));
                }
            } else {
                if (fragmentAccumulator == null) {
                    long totalSize = (long) (header + 1) * MAX_PAYLOAD_PER_CHUNK;
                    if (totalSize > MAX_REASSEMBLED_SIZE) {
                        log.warn("Reassembled size would exceed limit ({} > {}), dropping", totalSize, MAX_REASSEMBLED_SIZE);
                        return;
                    }
                    fragmentAccumulator = ctx.alloc().compositeBuffer();
                } else {
                    if (header != expectedCountdown) {
                        log.warn("Fragment out of order: expected countdown {}, got {}", expectedCountdown, header);
                        resetAccumulator();
                        return;
                    }
                }
                expectedCountdown = header - 1;

                int accSize = fragmentAccumulator.readableBytes() + buf.readableBytes();
                if (accSize > MAX_REASSEMBLED_SIZE) {
                    log.warn("Accumulated fragment size {} exceeds limit {}, dropping", accSize, MAX_REASSEMBLED_SIZE);
                    resetAccumulator();
                    return;
                }
                fragmentAccumulator.addComponent(true, buf.readRetainedSlice(buf.readableBytes()));
            }
        } finally {
            buf.release();
        }
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        resetAccumulator();
        super.channelInactive(ctx);
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (msg instanceof NetherNetUnreliableFrame) {
            writeUnreliable(ctx, (NetherNetUnreliableFrame) msg, promise);
            return;
        }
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

    private void writeUnreliable(ChannelHandlerContext ctx, NetherNetUnreliableFrame frame, ChannelPromise promise) {
        ByteBuf raw = frame.data;
        try {
            if (raw.readableBytes() > MAX_PAYLOAD_PER_CHUNK) {
                log.warn("Unreliable message too large ({} bytes), dropping", raw.readableBytes());
                promise.setSuccess();
                return;
            }
            ByteBuf framed = ctx.alloc().buffer(1 + raw.readableBytes());
            framed.writeByte(0x00);
            framed.writeBytes(raw);
            ctx.write(new NetherNetUnreliableFrame(framed), promise);
        } finally {
            raw.release();
        }
    }

    private void writeFragmented(ChannelHandlerContext ctx, ByteBuf payload, ChannelPromise finalPromise) {
        int total = payload.readableBytes();
        int numFragments = (total + MAX_PAYLOAD_PER_CHUNK - 1) / MAX_PAYLOAD_PER_CHUNK;
        if (numFragments > MAX_FRAGMENT_COUNT) {
            log.error("Message too large to fragment: {} bytes requires {} fragments (max {})",
                    total, numFragments, MAX_FRAGMENT_COUNT);
            finalPromise.setFailure(new IllegalArgumentException("Message too large to fragment"));
            return;
        }
        int countdown = numFragments - 1;

        for (int i = 0; i < numFragments; i++) {
            int chunkSize = Math.min(MAX_PAYLOAD_PER_CHUNK, payload.readableBytes());
            ByteBuf chunk = ctx.alloc().buffer(1 + chunkSize);
            chunk.writeByte(countdown);
            chunk.writeBytes(payload, chunkSize);
            countdown--;

            ChannelPromise p = (i == numFragments - 1) ? finalPromise : ctx.voidPromise();
            ctx.write(chunk, p);
        }
    }

    private void resetAccumulator() {
        if (fragmentAccumulator != null) {
            fragmentAccumulator.release();
            fragmentAccumulator = null;
        }
        expectedCountdown = -1;
    }
}
