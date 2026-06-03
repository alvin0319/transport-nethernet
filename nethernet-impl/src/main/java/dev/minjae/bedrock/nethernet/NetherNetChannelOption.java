package dev.minjae.bedrock.nethernet;

import dev.minjae.bedrock.nethernet.identity.NetherNetIdentityConfig;
import dev.minjae.bedrock.nethernet.signaling.proxy.NetherNetProxyConfig;
import io.netty.channel.ChannelOption;
import io.netty.handler.ssl.SslContext;
import java.util.function.Predicate;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;

public class NetherNetChannelOption<T> extends ChannelOption<T> {

    public static final ChannelOption<SslContext> TLS =
            valueOf(NetherNetChannelOption.class, "TLS");

    public static final ChannelOption<NetherNetIdentityConfig> IDENTITY =
            valueOf(NetherNetChannelOption.class, "IDENTITY");

    public static final ChannelOption<NetherNetProxyConfig> PROXY =
            valueOf(NetherNetChannelOption.class, "PROXY");

    public static final ChannelOption<NetherNetUdpPortConfig> UDP_PORTS =
            valueOf(NetherNetChannelOption.class, "UDP_PORTS");

    public static final ChannelOption<Predicate<BedrockPacket>> UNRELIABLE_PACKETS =
            valueOf(NetherNetChannelOption.class, "UNRELIABLE_PACKETS");

    @SuppressWarnings("deprecation")
    protected NetherNetChannelOption() {
        super(null);
    }
}
