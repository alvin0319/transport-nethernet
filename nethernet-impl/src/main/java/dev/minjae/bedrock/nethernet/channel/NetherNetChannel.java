package dev.minjae.bedrock.nethernet.channel;

import dev.minjae.bedrock.nethernet.identity.PlayerIdentity;
import dev.onvoid.webrtc.RTCDataChannel;
import dev.onvoid.webrtc.RTCDataChannelBuffer;
import dev.onvoid.webrtc.RTCDataChannelObserver;
import dev.onvoid.webrtc.RTCDataChannelState;
import dev.onvoid.webrtc.RTCPeerConnection;
import io.netty.buffer.ByteBuf;
import io.netty.channel.AbstractChannel;
import io.netty.channel.ChannelMetadata;
import io.netty.channel.ChannelOutboundBuffer;
import io.netty.channel.ChannelPromise;
import io.netty.channel.EventLoop;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NetherNetChannel extends AbstractChannel {

    private static final Logger log = LoggerFactory.getLogger(NetherNetChannel.class);

    public static final String RELIABLE_CHANNEL_LABEL = "ReliableDataChannel";
    public static final String UNRELIABLE_CHANNEL_LABEL = "UnreliableDataChannel";

    private final RTCPeerConnection peerConnection;
    private final InetSocketAddress remoteAddress;
    private final NetherNetChannelConfig config;

    private volatile RTCDataChannel reliableChannel;
    private volatile RTCDataChannel unreliableChannel;
    private volatile boolean active = false;
    private volatile boolean closed = false;
    private PlayerIdentity playerIdentity;

    private static final ChannelMetadata METADATA = new ChannelMetadata(false);

    public NetherNetChannel(RTCPeerConnection peerConnection, InetSocketAddress remoteAddress) {
        super(null);
        this.peerConnection = peerConnection;
        this.remoteAddress = remoteAddress;
        this.config = new NetherNetChannelConfig(this);
    }

    public PlayerIdentity getPlayerIdentity() {
        return playerIdentity;
    }

    public void setPlayerIdentity(PlayerIdentity identity) {
        this.playerIdentity = identity;
    }

    public void onReliableDataChannel(RTCDataChannel channel) {
        this.reliableChannel = channel;
        channel.registerObserver(new RTCDataChannelObserver() {
            @Override
            public void onBufferedAmountChange(long previousAmount) {
            }

            @Override
            public void onStateChange() {
                RTCDataChannelState state = channel.getState();
                log.debug("ReliableDataChannel state -> {} (remote={})", state, remoteAddress);
                switch (state) {
                    case OPEN:
                        eventLoop().execute(NetherNetChannel.this::fireChannelActive);
                        break;
                    case CLOSED:
                    case CLOSING:
                        eventLoop().execute(NetherNetChannel.this::fireChannelInactive);
                        break;
                    default:
                        break;
                }
            }

            @Override
            public void onMessage(RTCDataChannelBuffer buffer) {
                ByteBuffer data = buffer.data;
                byte[] bytes = new byte[data.remaining()];
                data.get(bytes);
                ByteBuf buf = alloc().buffer(bytes.length).writeBytes(bytes);
                eventLoop().execute(() -> {
                    pipeline().fireChannelRead(buf);
                    pipeline().fireChannelReadComplete();
                });
            }
        });
        if (channel.getState() == RTCDataChannelState.OPEN) {
            fireChannelActive();
        }
    }

    public void onUnreliableDataChannel(RTCDataChannel channel) {
        this.unreliableChannel = channel;
        channel.registerObserver(new RTCDataChannelObserver() {
            @Override
            public void onBufferedAmountChange(long previousAmount) {
            }

            @Override
            public void onStateChange() {
                RTCDataChannelState state = channel.getState();
                log.debug("UnreliableDataChannel state -> {} (remote={})", state, remoteAddress);
                if (state == RTCDataChannelState.CLOSED || state == RTCDataChannelState.CLOSING) {
                    eventLoop().execute(NetherNetChannel.this::fireChannelInactive);
                }
            }

            @Override
            public void onMessage(RTCDataChannelBuffer buffer) {
                ByteBuffer data = buffer.data;
                byte[] bytes = new byte[data.remaining()];
                data.get(bytes);
                ByteBuf buf = alloc().buffer(bytes.length).writeBytes(bytes);
                eventLoop().execute(() -> {
                    pipeline().fireChannelRead(buf);
                    pipeline().fireChannelReadComplete();
                });
            }
        });
    }

    private void fireChannelActive() {
        if (!active) {
            active = true;
            log.info("Channel active (WebRTC connected) remote={}", remoteAddress);
            pipeline().fireChannelActive();
        }
    }

    private void fireChannelInactive() {
        if (active) {
            active = false;
            pipeline().fireChannelInactive();
        }
    }

    @Override
    public ChannelMetadata metadata() {
        return METADATA;
    }

    @Override
    public NetherNetChannelConfig config() {
        return config;
    }

    @Override
    public boolean isOpen() {
        return !closed;
    }

    @Override
    public boolean isActive() {
        return active;
    }

    @Override
    protected SocketAddress localAddress0() {
        return null;
    }

    @Override
    protected SocketAddress remoteAddress0() {
        return remoteAddress;
    }

    @Override
    protected void doBind(SocketAddress localAddress) {
        throw new UnsupportedOperationException("NetherNetChannel does not support bind");
    }

    @Override
    protected void doDisconnect() {
        doClose();
    }

    @Override
    protected void doClose() {
        if (closed) return;
        closed = true;
        active = false;
        log.info("Channel closing remote={}", remoteAddress);
        RTCDataChannel r = reliableChannel;
        RTCDataChannel u = unreliableChannel;
        if (r != null) {
            try {
                r.close();
            } catch (Exception e) {
                log.debug("Error closing ReliableDataChannel", e);
            }
        }
        if (u != null) {
            try {
                u.close();
            } catch (Exception e) {
                log.debug("Error closing UnreliableDataChannel", e);
            }
        }
        try {
            peerConnection.close();
        } catch (Exception e) {
            log.debug("Error closing PeerConnection", e);
        }
    }

    @Override
    protected void doBeginRead() {
        // NOOP
    }

    @Override
    protected void doWrite(ChannelOutboundBuffer in) throws Exception {
        for (; ; ) {
            Object msg = in.current();
            if (msg == null) break;

            if (msg instanceof NetherNetUnreliableFrame) {
                NetherNetUnreliableFrame frame = (NetherNetUnreliableFrame) msg;
                ByteBuf buf = frame.data;
                try {
                    RTCDataChannel uc = unreliableChannel;
                    if (uc == null) {
                        in.remove(new IllegalStateException("UnreliableDataChannel not yet open"));
                        continue;
                    }
                    byte[] bytes = new byte[buf.readableBytes()];
                    buf.getBytes(buf.readerIndex(), bytes);
                    uc.send(new RTCDataChannelBuffer(ByteBuffer.wrap(bytes), true));
                } finally {
                    buf.release();
                }
            } else if (msg instanceof ByteBuf) {
                ByteBuf buf = (ByteBuf) msg;
                RTCDataChannel rc = reliableChannel;
                if (rc == null) {
                    in.remove(new IllegalStateException("ReliableDataChannel not yet open"));
                    continue;
                }
                byte[] bytes = new byte[buf.readableBytes()];
                buf.getBytes(buf.readerIndex(), bytes);
                rc.send(new RTCDataChannelBuffer(ByteBuffer.wrap(bytes), true));
            }
            in.remove();
        }
    }

    @Override
    protected AbstractUnsafe newUnsafe() {
        return new NetherNetUnsafe();
    }

    @Override
    protected boolean isCompatible(EventLoop loop) {
        return true;
    }

    private final class NetherNetUnsafe extends AbstractUnsafe {

        @Override
        public void connect(SocketAddress remoteAddress, SocketAddress localAddress, ChannelPromise promise) {
            promise.setFailure(new UnsupportedOperationException(
                    "Use NetherNetServer to establish connections"));
        }
    }
}
