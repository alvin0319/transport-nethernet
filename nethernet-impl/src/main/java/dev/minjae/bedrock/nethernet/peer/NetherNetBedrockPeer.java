package dev.minjae.bedrock.nethernet.peer;

import dev.minjae.bedrock.nethernet.channel.NetherNetChannel;
import dev.minjae.bedrock.nethernet.codec.NetherNetCompressionDecoder;
import dev.minjae.bedrock.nethernet.codec.NetherNetCompressionEncoder;
import dev.minjae.bedrock.nethernet.codec.NetherNetEncryptionDecoder;
import dev.minjae.bedrock.nethernet.codec.NetherNetEncryptionEncoder;
import io.netty.channel.Channel;
import io.netty.channel.ChannelPipeline;
import java.util.Objects;
import javax.crypto.SecretKey;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockSessionFactory;
import org.cloudburstmc.protocol.bedrock.data.PacketCompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.netty.codec.batch.BedrockBatchDecoder;
import org.cloudburstmc.protocol.bedrock.netty.codec.batch.BedrockBatchEncoder;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.CompressionStrategy;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.NoopCompression;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.SimpleCompressionStrategy;
import org.cloudburstmc.protocol.bedrock.netty.codec.compression.ZlibCompression;
import org.cloudburstmc.protocol.bedrock.util.EncryptionUtils;
import org.cloudburstmc.protocol.common.util.Zlib;

public class NetherNetBedrockPeer extends BedrockPeer {

    private static final CompressionStrategy ZLIB_RAW = new SimpleCompressionStrategy(new ZlibCompression(Zlib.RAW));
    private static final CompressionStrategy NOOP = new SimpleCompressionStrategy(new NoopCompression());

    public NetherNetBedrockPeer(Channel channel, BedrockSessionFactory sessionFactory) {
        super(channel, sessionFactory);
    }

    public NetherNetChannel getNetherNetChannel() {
        return (NetherNetChannel) channel;
    }

    @Override
    public void enableEncryption(SecretKey secretKey) {
        Objects.requireNonNull(secretKey, "secretKey");
        if (!secretKey.getAlgorithm().equals("AES")) {
            throw new IllegalArgumentException("Invalid key algorithm");
        }

        ChannelPipeline pipeline = this.channel.pipeline();
        if (pipeline.get(NetherNetEncryptionDecoder.class) != null) {
            throw new IllegalStateException("Inbound encryption is already enabled");
        }
        if (pipeline.get(NetherNetEncryptionEncoder.class) != null) {
            throw new IllegalStateException("Outbound encryption is already enabled");
        }

        boolean useCtr = this.getCodec().getProtocolVersion() >= 428;

        pipeline.addBefore(NetherNetCompressionDecoder.NAME, NetherNetEncryptionDecoder.NAME,
                new NetherNetEncryptionDecoder(secretKey, EncryptionUtils.createCipher(useCtr, false, secretKey)));
        pipeline.addAfter(NetherNetCompressionEncoder.NAME, NetherNetEncryptionEncoder.NAME,
                new NetherNetEncryptionEncoder(secretKey, EncryptionUtils.createCipher(useCtr, true, secretKey)));
    }

    @Override
    public void setCompression(PacketCompressionAlgorithm algorithm) {
        CompressionStrategy strategy = algorithm == PacketCompressionAlgorithm.NONE ? NOOP : ZLIB_RAW;
        this.setCompression(strategy);
    }

    @Override
    public void setCompression(CompressionStrategy strategy) {
        boolean prefixed = this.getCodec().getProtocolVersion() >= 649;
        ChannelPipeline pipeline = this.channel.pipeline();

        NetherNetCompressionDecoder decoder = new NetherNetCompressionDecoder(strategy, prefixed);
        if (pipeline.get(NetherNetCompressionDecoder.NAME) != null) {
            pipeline.replace(NetherNetCompressionDecoder.NAME, NetherNetCompressionDecoder.NAME, decoder);
        } else {
            pipeline.addBefore(BedrockBatchDecoder.NAME, NetherNetCompressionDecoder.NAME, decoder);
        }

        NetherNetCompressionEncoder encoder = new NetherNetCompressionEncoder(strategy, prefixed, 1);
        if (pipeline.get(NetherNetCompressionEncoder.NAME) != null) {
            pipeline.replace(NetherNetCompressionEncoder.NAME, NetherNetCompressionEncoder.NAME, encoder);
        } else {
            pipeline.addBefore(BedrockBatchEncoder.NAME, NetherNetCompressionEncoder.NAME, encoder);
        }
    }
}
