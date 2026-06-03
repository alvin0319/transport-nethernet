package dev.minjae.bedrock.nethernet.example.proxy;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.socket.nio.NioDatagramChannel;
import java.net.InetSocketAddress;
import java.security.KeyPair;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import org.cloudburstmc.netty.channel.raknet.RakChannelFactory;
import org.cloudburstmc.netty.channel.raknet.config.RakChannelOption;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.codec.v1001.Bedrock_v1001;
import org.cloudburstmc.protocol.bedrock.data.EncodingSettings;
import org.cloudburstmc.protocol.bedrock.data.PacketCompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.netty.initializer.BedrockChannelInitializer;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.cloudburstmc.protocol.bedrock.packet.LoginPacket;
import org.cloudburstmc.protocol.bedrock.packet.NetworkSettingsPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayStatusPacket;
import org.cloudburstmc.protocol.bedrock.packet.RequestNetworkSettingsPacket;
import org.cloudburstmc.protocol.bedrock.util.EncryptionUtils;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class UpstreamPacketHandler implements BedrockPacketHandler {
    private final ProxyServerSession session;
    private final InetSocketAddress targetAddress;
    private final EventLoopGroup eventLoopGroup;

    private ProxyClientSession downstream;

    public static Logger logger = LoggerFactory.getLogger(UpstreamPacketHandler.class);

    public UpstreamPacketHandler(ProxyServerSession session, InetSocketAddress targetAddress, EventLoopGroup eventLoopGroup) {
        this.session = session;
        this.targetAddress = targetAddress;
        this.eventLoopGroup = eventLoopGroup;
    }

    @Override
    public PacketSignal handle(RequestNetworkSettingsPacket packet) {
        if (packet.getProtocolVersion() != Bedrock_v1001.CODEC.getProtocolVersion()) {
            PlayStatusPacket status = new PlayStatusPacket();
            status.setStatus(packet.getProtocolVersion() > Bedrock_v1001.CODEC.getProtocolVersion()
                    ? PlayStatusPacket.Status.LOGIN_FAILED_SERVER_OLD
                    : PlayStatusPacket.Status.LOGIN_FAILED_CLIENT_OLD);
            session.sendPacketImmediately(status);
            return PacketSignal.HANDLED;
        }
        session.setCodec(Bedrock_v1001.CODEC);

        NetworkSettingsPacket settings = new NetworkSettingsPacket();
        settings.setCompressionThreshold(0);
        settings.setCompressionAlgorithm(PacketCompressionAlgorithm.NONE);
        settings.setClientThrottleEnabled(false);
        settings.setClientThrottleThreshold(0);
        settings.setClientThrottleScalar(0f);
        session.sendPacketImmediately(settings);
        session.setCompression(PacketCompressionAlgorithm.NONE);
        return PacketSignal.HANDLED;
    }

    @Override
    public PacketSignal handle(LoginPacket loginPacket) {
        System.out.printf("[Proxy] Client connecting → %s%n", targetAddress);
        KeyPair proxyKeyPair = EncryptionUtils.createKeyPair();
        CompletableFuture.supplyAsync(() -> {
            try {
                return LoginForger.forge(loginPacket, proxyKeyPair);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }).whenComplete((forgedLogin, err) -> {
            if (err != null) {
                logger.error("Login forge failed", err.getCause() != null ? err.getCause() : err);
                session.disconnect("Proxy internal error");
            } else {
                connectDownstream(forgedLogin, proxyKeyPair);
            }
        });
        return PacketSignal.HANDLED;
    }

    @Override
    public void onDisconnect(CharSequence reason) {
        logger.info("Upstream disconnect: reason={}", reason);
        if (downstream != null) {
            downstream.disconnect(reason);
        }
    }

    private void connectDownstream(LoginPacket forgedLogin, KeyPair proxyKeyPair) {
        Bootstrap bootstrap = new Bootstrap()
                .group(eventLoopGroup)
                .channelFactory(RakChannelFactory.client(NioDatagramChannel.class))
                .option(RakChannelOption.RAK_PROTOCOL_VERSION, Bedrock_v1001.CODEC.getRaknetProtocolVersion())
                .option(RakChannelOption.RAK_COMPATIBILITY_MODE, true)
                .option(RakChannelOption.RAK_IP_DONT_FRAGMENT, true)
                .option(RakChannelOption.RAK_MTU_SIZES, new Integer[]{1492, 1200, 576})
                .option(RakChannelOption.RAK_CLIENT_INTERNAL_ADDRESSES, 20)
                .option(RakChannelOption.RAK_TIME_BETWEEN_SEND_CONNECTION_ATTEMPTS_MS, 500)
                .option(RakChannelOption.RAK_GUID, ThreadLocalRandom.current().nextLong())
                .handler(new BedrockChannelInitializer<ProxyClientSession>() {
                    @Override
                    protected ProxyClientSession createSession0(BedrockPeer peer, int subClientId) {
                        return new ProxyClientSession(peer, subClientId, session);
                    }

                    @Override
                    protected void initSession(ProxyClientSession downstream) {
                        session.setDownstream(downstream);
                        UpstreamPacketHandler.this.downstream = downstream;
                        downstream.setCodec(Bedrock_v1001.CODEC);
                        downstream.getPeer().getCodecHelper().setEncodingSettings(EncodingSettings.UNLIMITED);
                        downstream.setPacketHandler(
                                new DownstreamPacketHandler(downstream, session, forgedLogin, proxyKeyPair));

                        RequestNetworkSettingsPacket req = new RequestNetworkSettingsPacket();
                        req.setProtocolVersion(Bedrock_v1001.CODEC.getProtocolVersion());
                        downstream.sendPacketImmediately(req);

                        session.setPacketHandler(new ForwardingHandler(downstream));
                        logger.info("Downstream connected to {}", targetAddress);
                    }
                });

        bootstrap.connect(targetAddress).addListener(future -> {
            if (!future.isSuccess()) {
                logger.error("Failed to connect to {}", targetAddress, future.cause());
                session.disconnect("Proxy failed to connect to upstream server");
            }
        });
    }
}
