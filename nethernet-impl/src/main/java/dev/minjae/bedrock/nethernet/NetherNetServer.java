package dev.minjae.bedrock.nethernet;

import dev.minjae.bedrock.nethernet.initializer.NetherNetServerInitializer;
import dev.minjae.bedrock.nethernet.signaling.NetherNetSignalingServer;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import java.net.InetSocketAddress;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.ClientCacheMissResponsePacket;
import org.cloudburstmc.protocol.bedrock.packet.CorrectPlayerMovePredictionPacket;
import org.cloudburstmc.protocol.bedrock.packet.EntityEventPacket;
import org.cloudburstmc.protocol.bedrock.packet.LevelChunkPacket;
import org.cloudburstmc.protocol.bedrock.packet.LevelEventPacket;
import org.cloudburstmc.protocol.bedrock.packet.LevelSoundEventPacket;
import org.cloudburstmc.protocol.bedrock.packet.MoveEntityAbsolutePacket;
import org.cloudburstmc.protocol.bedrock.packet.MoveEntityDeltaPacket;
import org.cloudburstmc.protocol.bedrock.packet.MovePlayerPacket;
import org.cloudburstmc.protocol.bedrock.packet.MovementEffectPacket;
import org.cloudburstmc.protocol.bedrock.packet.MovementPredictionSyncPacket;
import org.cloudburstmc.protocol.bedrock.packet.NetworkChunkPublisherUpdatePacket;
import org.cloudburstmc.protocol.bedrock.packet.NetworkStackLatencyPacket;
import org.cloudburstmc.protocol.bedrock.packet.SetEntityDataPacket;

public class NetherNetServer {

    public static final Set<Class<? extends BedrockPacket>> DEFAULT_UNRELIABLE_PACKETS = Set.of(
            NetworkStackLatencyPacket.class,
            LevelChunkPacket.class,
            MoveEntityAbsolutePacket.class,
            MoveEntityDeltaPacket.class,
            MovePlayerPacket.class,
            MovementEffectPacket.class,
            MovementPredictionSyncPacket.class,
            NetworkChunkPublisherUpdatePacket.class,
            ClientCacheMissResponsePacket.class,
            SetEntityDataPacket.class,
            CorrectPlayerMovePredictionPacket.class,
            EntityEventPacket.class,
            LevelEventPacket.class,
            LevelSoundEventPacket.class
    );

    private final NetherNetSignalingServer signalingServer;
    private final EventLoopGroup bossGroup;
    private final EventLoopGroup workerGroup;
    private final boolean ownEventLoops;

    private NetherNetServer(Builder builder) {
        boolean ownLoops = builder.bossGroup == null;
        this.bossGroup = ownLoops ? new NioEventLoopGroup(1) : builder.bossGroup;
        this.workerGroup = ownLoops ? new NioEventLoopGroup() : builder.workerGroup;
        this.ownEventLoops = ownLoops;

        Predicate<BedrockPacket> unreliable = builder.option(NetherNetChannelOption.UNRELIABLE_PACKETS);
        if (unreliable == null) {
            unreliable = p -> DEFAULT_UNRELIABLE_PACKETS.contains(p.getClass());
        }

        this.signalingServer = new NetherNetSignalingServer(
                builder.bindAddress,
                builder.initializer,
                builder.option(NetherNetChannelOption.IDENTITY),
                builder.option(NetherNetChannelOption.PROXY),
                builder.option(NetherNetChannelOption.UDP_PORTS),
                builder.option(NetherNetChannelOption.TLS),
                bossGroup,
                workerGroup,
                unreliable);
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
        private NetherNetServerInitializer initializer;
        private EventLoopGroup bossGroup;
        private EventLoopGroup workerGroup;
        private final Map<ChannelOption<?>, Object> options = new LinkedHashMap<>();

        public Builder bind(InetSocketAddress address) {
            this.bindAddress = address;
            return this;
        }

        public Builder bind(int port) {
            return bind(new InetSocketAddress(port));
        }

        public Builder initializer(NetherNetServerInitializer init) {
            this.initializer = init;
            return this;
        }

        public Builder eventLoopGroups(EventLoopGroup boss, EventLoopGroup worker) {
            this.bossGroup = boss;
            this.workerGroup = worker;
            return this;
        }

        public <T> Builder option(ChannelOption<T> option, T value) {
            options.put(option, value);
            return this;
        }

        @SuppressWarnings("unchecked")
        <T> T option(ChannelOption<T> key) {
            return (T) options.get(key);
        }

        public NetherNetServer build() {
            if (bindAddress == null) throw new IllegalStateException("bind address is required");
            if (option(NetherNetChannelOption.IDENTITY) == null) throw new IllegalStateException("identity config is required");
            if (initializer == null) throw new IllegalStateException("channel initializer is required");
            return new NetherNetServer(this);
        }
    }
}
