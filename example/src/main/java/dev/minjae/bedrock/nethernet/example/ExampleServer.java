package dev.minjae.bedrock.nethernet.example;

import dev.minjae.bedrock.nethernet.NetherNetChannelOption;
import dev.minjae.bedrock.nethernet.NetherNetServer;
import dev.minjae.bedrock.nethernet.example.proxy.ProxyServerSession;
import dev.minjae.bedrock.nethernet.example.proxy.UpstreamPacketHandler;
import dev.minjae.bedrock.nethernet.identity.NetherNetIdentityConfig;
import dev.minjae.bedrock.nethernet.initializer.NetherNetServerInitializer;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import java.io.File;
import java.net.InetSocketAddress;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import org.cloudburstmc.protocol.bedrock.BedrockPeer;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.data.EncodingSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ExampleServer {

    private static final String BIND_IP = System.getProperty("proxy.bind.host", "127.0.0.1");
    private static final int BIND_PORT = Integer.parseInt(System.getProperty("proxy.bind.port", "19132"));

    private static final String UPSTREAM_HOST = System.getProperty("proxy.upstream.host", "127.0.0.1");
    private static final int UPSTREAM_PORT = Integer.parseInt(System.getProperty("proxy.upstream.port", "19135"));

    public static Logger logger = LoggerFactory.getLogger(ExampleServer.class);

    static void main(String[] args) throws Exception {
        File[] tls = findMkcertPair();
        if (tls == null) {
            logger.error("No certificate found in the working directory.");
            System.exit(1);
            return;
        }
        logger.info("[TLS] cert: {}  key: {}", tls[0].getName(), tls[1].getName());

        SslContext sslCtx = SslContextBuilder.forServer(tls[0], tls[1]).build();

        KeyPairGenerator idGen = KeyPairGenerator.getInstance("EC");
        idGen.initialize(new ECGenParameterSpec("secp384r1"));
        KeyPair idKeyPair = idGen.generateKeyPair();

        NetherNetIdentityConfig identity = new NetherNetIdentityConfig(
                BIND_IP,
                (ECPrivateKey) idKeyPair.getPrivate(),
                (ECPublicKey) idKeyPair.getPublic());

        InetSocketAddress upstreamAddress = new InetSocketAddress(UPSTREAM_HOST, UPSTREAM_PORT);
        NioEventLoopGroup downstreamGroup = new NioEventLoopGroup();

        NetherNetServer server = NetherNetServer.builder()
                .bind(new InetSocketAddress(BIND_IP, BIND_PORT))
                .option(NetherNetChannelOption.TLS, sslCtx)
                .option(NetherNetChannelOption.IDENTITY, identity)
                .initializer(new NetherNetServerInitializer() {
                    @Override
                    protected BedrockServerSession createSession0(BedrockPeer peer, int subClientId) {
                        return new ProxyServerSession(peer, subClientId);
                    }

                    @Override
                    protected void initSession(BedrockServerSession session) {
                        ProxyServerSession proxy = (ProxyServerSession) session;
                        session.getPeer().getCodecHelper().setEncodingSettings(EncodingSettings.UNLIMITED);
                        proxy.setPacketHandler(new UpstreamPacketHandler(proxy, upstreamAddress, downstreamGroup));
                    }
                })
                .build();

        logger.info("Starting NetherNet server on {}:{}", BIND_IP, BIND_PORT);
        logger.info("Upstream RakNet: {}:{}", UPSTREAM_HOST, UPSTREAM_PORT);
        server.start().sync();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            logger.info("Shutting down...");
            downstreamGroup.shutdownGracefully();
            server.shutdown();
        }));

        Thread.currentThread().join();
    }

    private static File[] findMkcertPair() {
        File cert = new File(BIND_IP + ".pem");
        File key = new File(BIND_IP + "-key.pem");
        if (cert.exists() && key.exists()) return new File[]{cert, key};

        File[] keyFiles = new File(".").listFiles((dir, name) -> name.endsWith("-key.pem"));
        if (keyFiles != null) {
            Arrays.sort(keyFiles);
            for (File k : keyFiles) {
                File c = new File(k.getName().replace("-key.pem", ".pem"));
                if (c.exists()) return new File[]{c, k};
            }
        }
        return null;
    }
}
