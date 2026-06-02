package dev.minjae.bedrock.nethernet.example.proxy;

import io.netty.channel.Channel;
import java.security.KeyPair;
import java.security.interfaces.ECPublicKey;
import java.util.Base64;
import java.util.Map;
import javax.crypto.SecretKey;
import org.cloudburstmc.protocol.bedrock.data.PacketCompressionAlgorithm;
import org.cloudburstmc.protocol.bedrock.netty.codec.batch.BedrockBatchDecoder;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;
import org.cloudburstmc.protocol.bedrock.packet.ClientToServerHandshakePacket;
import org.cloudburstmc.protocol.bedrock.packet.DisconnectPacket;
import org.cloudburstmc.protocol.bedrock.packet.LoginPacket;
import org.cloudburstmc.protocol.bedrock.packet.NetworkSettingsPacket;
import org.cloudburstmc.protocol.bedrock.packet.PlayStatusPacket;
import org.cloudburstmc.protocol.bedrock.packet.ServerToClientHandshakePacket;
import org.cloudburstmc.protocol.bedrock.util.EncryptionUtils;
import org.cloudburstmc.protocol.bedrock.util.JsonUtils;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.jose4j.json.JsonUtil;
import org.jose4j.jws.JsonWebSignature;
import org.jose4j.jwx.HeaderParameterNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DownstreamPacketHandler implements BedrockPacketHandler {
    private final ProxyClientSession downstream;
    private final ProxyServerSession upstream;
    private final LoginPacket loginPacket;
    private final KeyPair proxyKeyPair;

    public static Logger logger = LoggerFactory.getLogger(DownstreamPacketHandler.class);

    public DownstreamPacketHandler(ProxyClientSession downstream, ProxyServerSession upstream,
                                   LoginPacket loginPacket, KeyPair proxyKeyPair) {
        this.downstream = downstream;
        this.upstream = upstream;
        this.loginPacket = loginPacket;
        this.proxyKeyPair = proxyKeyPair;
    }

    @Override
    public PacketSignal handle(NetworkSettingsPacket packet) {
        PacketCompressionAlgorithm algo = packet.getCompressionThreshold() > 0
                ? packet.getCompressionAlgorithm()
                : PacketCompressionAlgorithm.NONE;
        logger.debug("Downstream NetworkSettings: compression={} threshold={}",
                algo, packet.getCompressionThreshold());
        downstream.setCompression(algo);
        downstream.sendPacketImmediately(loginPacket);
        return PacketSignal.HANDLED;
    }

    @Override
    public PacketSignal handle(DisconnectPacket packet) {
        logger.info("Downstream disconnect: reason={} message={}",
                packet.getReason(), packet.getKickMessage());
        return PacketSignal.UNHANDLED;
    }

    @Override
    public PacketSignal handle(ServerToClientHandshakePacket packet) {
        try {
            JsonWebSignature jws = new JsonWebSignature();
            jws.setCompactSerialization(packet.getJwt());

            ECPublicKey serverKey = EncryptionUtils.parseKey(jws.getHeader(HeaderParameterNames.X509_URL));
            Map<String, Object> claims = JsonUtil.parseJson(jws.getUnverifiedPayload());
            byte[] salt = Base64.getDecoder().decode(JsonUtils.childAsType(claims, "salt", String.class));

            SecretKey secretKey = EncryptionUtils.getSecretKey(proxyKeyPair.getPrivate(), serverKey, salt);
            downstream.enableEncryption(secretKey);

            downstream.sendPacketImmediately(new ClientToServerHandshakePacket());
            logger.info("Downstream encryption established");
        } catch (Exception e) {
            logger.error("Encryption handshake failed", e);
            upstream.disconnect("Encryption handshake failed");
            downstream.disconnect("Encryption handshake failed");
        }
        return PacketSignal.HANDLED;
    }

    @Override
    public PacketSignal handle(PlayStatusPacket packet) {
        if (packet.getStatus() == PlayStatusPacket.Status.LOGIN_SUCCESS) {
            logger.info("Login accepted");
            installBatchForwarders();
        }
        return PacketSignal.UNHANDLED;
    }

    private void installBatchForwarders() {
        Channel upCh = upstream.getPeer().getChannel();
        Channel downCh = downstream.getPeer().getChannel();

        upCh.pipeline().addBefore(
                BedrockBatchDecoder.NAME, ProxyBatchForwardingHandler.NAME,
                new ProxyBatchForwardingHandler(downCh));
        downCh.pipeline().addBefore(
                BedrockBatchDecoder.NAME, ProxyBatchForwardingHandler.NAME,
                new ProxyBatchForwardingHandler(upCh));

        downstream.setPacketHandler(new ForwardingHandler(upstream));
        upstream.setPacketHandler(new ForwardingHandler(downstream));

        logger.debug("Forwarding batches directly between channels");
    }

    @Override
    public void onDisconnect(CharSequence reason) {
        if (upstream.isConnected()) {
            upstream.disconnect(reason);
        }
    }
}
