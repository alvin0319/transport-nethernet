package dev.minjae.bedrock.nethernet.channel;

import io.netty.buffer.ByteBuf;

public final class NetherNetUnreliableFrame {

    public final ByteBuf data;

    public NetherNetUnreliableFrame(ByteBuf data) {
        this.data = data;
    }
}