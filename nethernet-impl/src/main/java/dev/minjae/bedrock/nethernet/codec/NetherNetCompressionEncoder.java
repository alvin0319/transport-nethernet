package dev.minjae.bedrock.nethernet.codec;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.MessageToMessageEncoder;
import java.util.List;
import org.cloudburstmc.protocol.bedrock.data.CompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.data.PacketCompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.netty.BedrockBatchWrapper;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.BatchCompression;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.CompressionStrategy;

public class NetherNetCompressionEncoder extends MessageToMessageEncoder<BedrockBatchWrapper> {
    public static final String NAME = "nethernet-compression-encoder";

    private final CompressionStrategy strategy;
    private final boolean prefixed;
    private final int threshold;

    public NetherNetCompressionEncoder(CompressionStrategy strategy, boolean prefixed, int threshold) {
        this.strategy = strategy;
        this.prefixed = prefixed;
        this.threshold = threshold;
    }

    @Override
    protected void encode(ChannelHandlerContext ctx, BedrockBatchWrapper msg, List<Object> out) throws Exception {
        ByteBuf uncompressed = msg.getUncompressed();

        BatchCompression compression = uncompressed.readableBytes() > this.threshold
                ? this.strategy.getDefaultCompression()
                : this.strategy.getCompression(PacketCompressionAlgorithm.NONE);

        ByteBuf compressed = compression.encode(ctx, uncompressed);
        try {
            if (this.prefixed) {
                CompressionAlgorithm algo = compression.getAlgorithm();
                int header = PacketCompressionAlgorithm.ZLIB.equals(algo) ? 0x00
                        : PacketCompressionAlgorithm.SNAPPY.equals(algo) ? 0x01
                          : 0xff;
                ByteBuf prefixedBuf = ctx.alloc().ioBuffer(1 + compressed.readableBytes());
                prefixedBuf.writeByte(header);
                prefixedBuf.writeBytes(compressed);
                out.add(prefixedBuf);
            } else {
                out.add(compressed.retain());
            }
        } finally {
            compressed.release();
        }
    }
}
