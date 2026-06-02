package dev.minjae.bedrock.nethernet.codec;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufAllocator;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.MessageToByteEncoder;
import io.netty.util.concurrent.FastThreadLocal;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;

public class NetherNetEncryptionEncoder extends MessageToByteEncoder<ByteBuf> {
    public static final String NAME = "nethernet-encryption-encoder";

    private static final FastThreadLocal<MessageDigest> DIGEST = new FastThreadLocal<>() {
        @Override
        protected MessageDigest initialValue() {
            try {
                return MessageDigest.getInstance("SHA-256");
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }
    };

    private final AtomicLong packetCounter = new AtomicLong();
    private final SecretKey key;
    private final Cipher cipher;

    public NetherNetEncryptionEncoder(SecretKey key, Cipher cipher) {
        this.key = key;
        this.cipher = cipher;
    }

    @Override
    protected void encode(ChannelHandlerContext ctx, ByteBuf msg, ByteBuf out) throws Exception {
        ByteBuf buf = ctx.alloc().ioBuffer(msg.readableBytes() + 8);
        try {
            byte[] trailer = generateTrailer(msg, this.key, this.packetCounter);
            ByteBuffer inBuffer = msg.nioBuffer();
            ByteBuffer trailerBuffer = ByteBuffer.wrap(trailer);
            ByteBuffer outBuffer = buf.nioBuffer(0, msg.readableBytes() + 8);

            int index = this.cipher.update(inBuffer, outBuffer);
            index += this.cipher.update(trailerBuffer, outBuffer);

            buf.writerIndex(index);
            out.writeBytes(buf);
        } finally {
            buf.release();
        }
    }

    static byte[] generateTrailer(ByteBuf buf, SecretKey key, AtomicLong counter) {
        MessageDigest digest = DIGEST.get();
        ByteBuf counterBuf = ByteBufAllocator.DEFAULT.directBuffer(8);
        try {
            counterBuf.writeLongLE(counter.getAndIncrement());
            digest.update(counterBuf.nioBuffer(0, 8));
            digest.update(buf.nioBuffer(buf.readerIndex(), buf.readableBytes()));
            digest.update(ByteBuffer.wrap(key.getEncoded()));
            return Arrays.copyOf(digest.digest(), 8);
        } finally {
            counterBuf.release();
            digest.reset();
        }
    }
}
