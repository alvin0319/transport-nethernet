package dev.minjae.bedrock.nethernet.codec;

import dev.minjae.bedrock.nethernet.channel.NetherNetUnreliableFrame;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class NetherNetFramingCodecTest {

    private EmbeddedChannel channel;

    @BeforeEach
    void setUp() {
        channel = new EmbeddedChannel(new NetherNetFramingCodec());
    }

    @AfterEach
    void tearDown() {
        channel.finishAndReleaseAll();
    }

    @Test
    void singleUnfragmentedMessage() {
        ByteBuf msg = frame(0x00, new byte[]{1, 2, 3});
        channel.writeInbound(msg);

        ByteBuf out = channel.readInbound();
        assertNotNull(out);
        assertArrayEquals(new byte[]{1, 2, 3}, readAllBytes(out));
        out.release();
        assertNull(channel.readInbound());
    }

    @Test
    void threeFragmentReassembly() {
        channel.writeInbound(frame(0x02, new byte[]{0x0A}));
        assertNull(channel.readInbound(), "should not emit partial");

        channel.writeInbound(frame(0x01, new byte[]{0x0B}));
        assertNull(channel.readInbound(), "should not emit partial");

        channel.writeInbound(frame(0x00, new byte[]{0x0C}));

        ByteBuf out = channel.readInbound();
        assertNotNull(out);
        assertArrayEquals(new byte[]{0x0A, 0x0B, 0x0C}, readAllBytes(out));
        out.release();
    }

    @Test
    void outOfOrderFragmentDropped() {
        channel.writeInbound(frame(0x02, new byte[]{1}));
        assertNull(channel.readInbound());

        channel.writeInbound(frame(0x00, new byte[]{2}));
        assertNull(channel.readInbound(), "malformed fragment should be dropped and accumulator reset");

        channel.writeInbound(frame(0x00, new byte[]{3}));
        ByteBuf out = channel.readInbound();
        assertNotNull(out);
        assertArrayEquals(new byte[]{3}, readAllBytes(out));
        out.release();
    }

    @Test
    void fragmentSkipDropped() {
        channel.writeInbound(frame(0x02, new byte[]{1}));
        assertNull(channel.readInbound());

        channel.writeInbound(frame(0x00, new byte[]{2}));
        assertNull(channel.readInbound());
    }

    @Test
    void maxFragmentCountRejected() {
        channel.writeInbound(frame(0xFF, new byte[]{1}));
        assertNull(channel.readInbound());
    }

    @Test
    void emptyBufferIgnored() {
        channel.writeInbound(Unpooled.EMPTY_BUFFER.retain());
        assertNull(channel.readInbound());
    }

    @Test
    void smallMessageWrittenWithZeroHeader() {
        byte[] payload = {10, 20, 30};
        channel.writeOutbound(Unpooled.wrappedBuffer(payload));

        ByteBuf out = channel.readOutbound();
        assertNotNull(out);
        assertEquals(0x00, out.readByte() & 0xFF);
        assertArrayEquals(payload, readAllBytes(out));
        out.release();
    }

    @Test
    void largeMessageFragmented() {
        int chunkSize = 262143; // MAX_PAYLOAD_PER_CHUNK
        byte[] payload = new byte[chunkSize * 2 + 1]; // needs 3 fragments
        payload[0] = 0x11;
        payload[chunkSize] = 0x22;
        payload[chunkSize * 2] = 0x33;

        channel.writeOutbound(Unpooled.wrappedBuffer(payload));

        ByteBuf f1 = channel.readOutbound();
        ByteBuf f2 = channel.readOutbound();
        ByteBuf f3 = channel.readOutbound();
        assertNotNull(f1);
        assertNotNull(f2);
        assertNotNull(f3);
        assertNull(channel.readOutbound());

        assertEquals(2, f1.readByte() & 0xFF);
        assertEquals(1, f2.readByte() & 0xFF);
        assertEquals(0, f3.readByte() & 0xFF);

        f1.release();
        f2.release();
        f3.release();
    }

    @Test
    void unreliableSmallMessagePassedWithZeroHeader() {
        byte[] payload = {7, 8, 9};
        channel.writeOutbound(new NetherNetUnreliableFrame(Unpooled.wrappedBuffer(payload)));

        Object out = channel.readOutbound();
        assertNotNull(out);
        assertInstanceOf(NetherNetUnreliableFrame.class, out);
        ByteBuf buf = ((NetherNetUnreliableFrame) out).data;
        assertEquals(0x00, buf.readByte() & 0xFF);
        assertArrayEquals(payload, readAllBytes(buf));
        buf.release();
    }

    @Test
    void unreliableOversizedMessageDropped() {
        byte[] oversized = new byte[262144]; // MAX_PAYLOAD_PER_CHUNK + 1
        channel.writeOutbound(new NetherNetUnreliableFrame(Unpooled.wrappedBuffer(oversized)));

        assertNull(channel.readOutbound(), "oversized unreliable message must be dropped, not emitted");
    }

    @Test
    void accumulatorReleasedOnChannelInactive() {
        channel.writeInbound(frame(0x01, new byte[]{1}));
        assertNull(channel.readInbound());

        channel.close();
    }


    private static ByteBuf frame(int header, byte[] payload) {
        ByteBuf buf = Unpooled.buffer(1 + payload.length);
        buf.writeByte(header);
        buf.writeBytes(payload);
        return buf;
    }

    private static byte[] readAllBytes(ByteBuf buf) {
        byte[] bytes = new byte[buf.readableBytes()];
        buf.readBytes(bytes);
        return bytes;
    }
}
