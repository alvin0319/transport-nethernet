package dev.minjae.bedrock.nethernet;

import dev.minjae.bedrock.nethernet.identity.NetherNetIdentityConfig;
import dev.minjae.bedrock.nethernet.initializer.NetherNetServerInitializer;
import dev.minjae.bedrock.nethernet.signaling.NetherNetSignalingServer;
import dev.minjae.bedrock.nethernet.signaling.proxy.NetherNetProxyConfig;
import io.netty.channel.ChannelFuture;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.handler.ssl.SslContext;

import java.net.InetSocketAddress;

public class NetherNetServer {

    private final NetherNetSignalingServer signalingServer;
    private final EventLoopGroup bossGroup;
    private final EventLoopGroup workerGroup;
    private final boolean ownEventLoops;

    private NetherNetServer(Builder builder) {
        boolean ownLoops = builder.bossGroup == null;
        this.bossGroup = ownLoops ? new NioEventLoopGroup(1) : builder.bossGroup;
        this.workerGroup = ownLoops ? new NioEventLoopGroup() : builder.workerGroup;
        this.ownEventLoops = ownLoops;

        this.signalingServer = new NetherNetSignalingServer(
                builder.bindAddress,
                builder.initializer,
                builder.identityConfig,
                builder.proxyConfig,
                builder.udpPortConfig,
                builder.sslContext,
                bossGroup,
                workerGroup);
    }

    public ChannelFuture start() {
        return signalingServer.bind();
    }

    public void shutdown() {
        signalingServer.shutdown();
        if (ownEventLoops) {
            bossGroup.shutdownGracefully();
            workerGroup.shutdownGracefully();
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private InetSocketAddress bindAddress;
        private NetherNetIdentityConfig identityConfig;
        private NetherNetServerInitializer initializer;
        private NetherNetProxyConfig proxyConfig;
        private NetherNetUdpPortConfig udpPortConfig;
        private SslContext sslContext;
        private EventLoopGroup bossGroup;
        private EventLoopGroup workerGroup;

        public Builder bind(InetSocketAddress address) {
            this.bindAddress = address;
            return this;
        }

        public Builder bind(int port) {
            return bind(new InetSocketAddress(port));
        }

        public Builder identity(NetherNetIdentityConfig config) {
            this.identityConfig = config;
            return this;
        }

        public Builder initializer(NetherNetServerInitializer init) {
            this.initializer = init;
            return this;
        }

        public Builder proxy(NetherNetProxyConfig config) {
            this.proxyConfig = config;
            return this;
        }

        public Builder udpPorts(NetherNetUdpPortConfig config) {
            this.udpPortConfig = config;
            return this;
        }

        public Builder tls(SslContext sslContext) {
            this.sslContext = sslContext;
            return this;
        }

        public Builder eventLoopGroups(EventLoopGroup boss, EventLoopGroup worker) {
            this.bossGroup = boss;
            this.workerGroup = worker;
            return this;
        }

        public NetherNetServer build() {
            if (bindAddress == null) throw new IllegalStateException("bind address is required");
            if (identityConfig == null) throw new IllegalStateException("identity config is required");
            if (initializer == null) throw new IllegalStateException("channel initializer is required");
            return new NetherNetServer(this);
        }
    }
}
