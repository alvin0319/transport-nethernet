package dev.minjae.bedrock.nethernet.codec;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.MessageToMessageDecoder;
import java.util.List;
import org.cloudburstmc.protocol.bedrock.data.PacketCompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.netty.BedrockBatchWrapper;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.BatchCompression;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.CompressionStrategy;

public class NetherNetCompressionDecoder extends MessageToMessageDecoder<ByteBuf> {
    public static final String NAME = "nethernet-compression-decoder";

    private final CompressionStrategy strategy;
    private final boolean prefixed;

    public NetherNetCompressionDecoder(CompressionStrategy strategy, boolean prefixed) {
        this.strategy = strategy;
        this.prefixed = prefixed;
    }

    @Override
    protected void decode(ChannelHandlerContext ctx, ByteBuf msg, List<Object> out) throws Exception {
        BatchCompression compression;
        if (!this.prefixed) {
            compression = this.strategy.getDefaultCompression();
        } else {
            msg.markReaderIndex();
            int header = msg.readUnsignedByte();
            if (header == 0x00) {
                compression = this.strategy.getCompression(PacketCompressionAlgorithm.ZLIB);
            } else if (header == 0x01) {
                compression = this.strategy.getCompression(PacketCompressionAlgorithm.SNAPPY);
            } else if (header == 0xff) {
                compression = this.strategy.getCompression(PacketCompressionAlgorithm.NONE);
            } else {
                msg.resetReaderIndex();
                compression = this.strategy.getDefaultCompression();
            }
        }

        ByteBuf decompressed = compression.decode(ctx, msg);
        out.add(BedrockBatchWrapper.newInstance(null, decompressed));
    }
}