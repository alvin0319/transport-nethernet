package dev.minjae.bedrock.nethernet.codec;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.CorruptedFrameException;
import io.netty.handler.codec.MessageToMessageDecoder;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;

public class NetherNetEncryptionDecoder extends MessageToMessageDecoder<ByteBuf> {
    public static final String NAME = "nethernet-encryption-decoder";

    private static final boolean VALIDATE = Boolean.getBoolean("cloudburst.validateEncryption");

    private final AtomicLong packetCounter = new AtomicLong();
    private final SecretKey key;
    private final Cipher cipher;

    public NetherNetEncryptionDecoder(SecretKey key, Cipher cipher) {
        this.key = key;
        this.cipher = cipher;
    }

    @Override
    protected void decode(ChannelHandlerContext ctx, ByteBuf msg, List<Object> out) throws Exception {
        ByteBuffer inBuffer = msg.nioBuffer();
        ByteBuffer outBuffer = inBuffer.duplicate();
        this.cipher.update(inBuffer, outBuffer);

        // Last 8 bytes are the encryption trailer; strip them from the output.
        ByteBuf payload = msg.readSlice(msg.readableBytes() - 8);

        if (VALIDATE) {
            byte[] actual = new byte[8];
            msg.readBytes(actual);
            byte[] expected = NetherNetEncryptionEncoder.generateTrailer(payload, this.key, this.packetCounter);
            if (!Arrays.equals(expected, actual)) {
                throw new CorruptedFrameException("Invalid encryption trailer");
            }
        }

        out.add(payload.retain());
    }
}
