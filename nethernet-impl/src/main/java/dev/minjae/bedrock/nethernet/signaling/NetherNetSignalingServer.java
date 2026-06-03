package dev.minjae.bedrock.nethernet.signaling;

import dev.minjae.bedrock.nethernet.NetherNetUdpPortConfig;
import dev.minjae.bedrock.nethernet.identity.NetherNetIdentityConfig;
import dev.minjae.bedrock.nethernet.identity.ServerAssertionProducer;
import dev.minjae.bedrock.nethernet.initializer.NetherNetServerInitializer;
import dev.minjae.bedrock.nethernet.signaling.proxy.ForwardedAddressHandler;
import dev.minjae.bedrock.nethernet.signaling.proxy.NetherNetProxyConfig;
import dev.onvoid.webrtc.PeerConnectionFactory;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.haproxy.HAProxyMessageDecoder;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.ssl.SslContext;
import java.net.InetSocketAddress;
import java.util.function.Predicate;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;

public class NetherNetSignalingServer {

    private static final int MAX_SDP_BODY_BYTES = 262144;

    private final InetSocketAddress bindAddress;
    private final NetherNetServerInitializer channelInitializer;
    private final ServerAssertionProducer assertionProducer;
    private final NetherNetProxyConfig proxyConfig;
    private final NetherNetUdpPortConfig udpPortConfig;
    private final SslContext sslContext;
    private final PeerConnectionFactory peerConnectionFactory;
    private final EventLoopGroup bossGroup;
    private final EventLoopGroup workerGroup;
    private final Predicate<BedrockPacket> unreliablePackets;

    private Channel serverChannel;

    public NetherNetSignalingServer(InetSocketAddress bindAddress,
                                    NetherNetServerInitializer channelInitializer,
                                    NetherNetIdentityConfig identityConfig,
                                    NetherNetProxyConfig proxyConfig,
                                    NetherNetUdpPortConfig udpPortConfig,
                                    SslContext sslContext,
                                    EventLoopGroup bossGroup,
                                    EventLoopGroup workerGroup,
                                    Predicate<BedrockPacket> unreliablePackets) {
        this.bindAddress = bindAddress;
        this.channelInitializer = channelInitializer;
        this.assertionProducer = new ServerAssertionProducer(identityConfig);
        this.proxyConfig = proxyConfig;
        this.udpPortConfig = udpPortConfig;
        this.sslContext = sslContext;
        this.peerConnectionFactory = new PeerConnectionFactory();
        this.bossGroup = bossGroup;
        this.workerGroup = workerGroup;
        this.unreliablePackets = unreliablePackets;
    }

    public ChannelFuture bind() {
        ServerBootstrap bootstrap = new ServerBootstrap()
                .group(bossGroup, workerGroup)
                .channel(NioServerSocketChannel.class)
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        ChannelPipeline p = ch.pipeline();

                        if (proxyConfig != null && proxyConfig.isProxyProtocol()) {
                            p.addLast("haproxy-decoder", new HAProxyMessageDecoder());
                        }
                        if (sslContext != null) {
                            p.addLast("tls", sslContext.newHandler(ch.alloc()));
                        }
                        if (proxyConfig != null) {
                            p.addLast(ForwardedAddressHandler.NAME,
                                    new ForwardedAddressHandler(proxyConfig));
                        }

                        p.addLast("http-codec", new HttpServerCodec());
                        p.addLast("http-aggregator", new HttpObjectAggregator(MAX_SDP_BODY_BYTES));
                        p.addLast("nethernet-signaling",
                                new NetherNetSignalingHandler(
                                        channelInitializer,
                                        assertionProducer,
                                        proxyConfig,
                                        udpPortConfig,
                                        peerConnectionFactory,
                                        workerGroup,
                                        unreliablePackets));
                    }
                });

        ChannelFuture future = bootstrap.bind(bindAddress);
        future.addListener((ChannelFutureListener) f -> {
            if (f.isSuccess()) {
                serverChannel = f.channel();
            }
        });
        return future;
    }

    public ChannelFuture close() {
        if (serverChannel != null) {
            return serverChannel.close();
        }
        return null;
    }

    public void shutdown() {
        close();
        peerConnectionFactory.dispose();
    }
}