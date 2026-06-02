package dev.minjae.bedrock.nethernet.codec;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;

public class NetherNetVarIntFrameCodec extends ChannelDuplexHandler {

    public static final String NAME = "nethernet-varint-frame";

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (!(msg instanceof ByteBuf)) {
            ctx.fireChannelRead(msg);
            return;
        }
        ByteBuf buf = (ByteBuf) msg;
        try {
            readVarInt(buf); // discard length prefix
            ctx.fireChannelRead(buf.readRetainedSlice(buf.readableBytes()));
        } finally {
            buf.release();
        }
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (!(msg instanceof ByteBuf)) {
            ctx.write(msg, promise);
            return;
        }
        ByteBuf payload = (ByteBuf) msg;
        try {
            int size = payload.readableBytes();
            ByteBuf framed = ctx.alloc().buffer(varIntSize(size) + size);
            writeVarInt(framed, size);
            framed.writeBytes(payload);
            ctx.write(framed, promise);
        } finally {
            payload.release();
        }
    }

    private static int readVarInt(ByteBuf buf) {
        int value = 0, shift = 0;
        byte b;
        do {
            b = buf.readByte();
            value |= (b & 0x7F) << shift;
            shift += 7;
        } while ((b & 0x80) != 0);
        return value;
    }

    private static void writeVarInt(ByteBuf buf, int value) {
        while ((value & ~0x7F) != 0) {
            buf.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        buf.writeByte(value);
    }

    private static int varIntSize(int value) {
        int size = 1;
        while ((value & ~0x7F) != 0) {
            size++;
            value >>>= 7;
        }
        return size;
    }
}
