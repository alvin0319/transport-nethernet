package dev.minjae.bedrock.nethernet.signaling;

import dev.minjae.bedrock.nethernet.NetherNetUdpPortConfig;
import dev.minjae.bedrock.nethernet.channel.NetherNetChannel;
import dev.minjae.bedrock.nethernet.codec.NetherNetUnreliableRouter;
import dev.minjae.bedrock.nethernet.identity.ClientAssertionValidator;
import dev.minjae.bedrock.nethernet.identity.IdentityValidationException;
import dev.minjae.bedrock.nethernet.identity.PlayerIdentity;
import dev.minjae.bedrock.nethernet.identity.ServerAssertionProducer;
import dev.minjae.bedrock.nethernet.initializer.NetherNetServerInitializer;
import dev.minjae.bedrock.nethernet.signaling.proxy.ForwardedAddressHandler;
import dev.minjae.bedrock.nethernet.signaling.proxy.NetherNetProxyConfig;
import dev.onvoid.webrtc.CreateSessionDescriptionObserver;
import dev.onvoid.webrtc.PeerConnectionFactory;
import dev.onvoid.webrtc.PeerConnectionObserver;
import dev.onvoid.webrtc.PortAllocatorConfig;
import dev.onvoid.webrtc.RTCAnswerOptions;
import dev.onvoid.webrtc.RTCBundlePolicy;
import dev.onvoid.webrtc.RTCConfiguration;
import dev.onvoid.webrtc.RTCDataChannel;
import dev.onvoid.webrtc.RTCIceCandidate;
import dev.onvoid.webrtc.RTCIceConnectionState;
import dev.onvoid.webrtc.RTCIceGatheringState;
import dev.onvoid.webrtc.RTCPeerConnection;
import dev.onvoid.webrtc.RTCSdpType;
import dev.onvoid.webrtc.RTCSessionDescription;
import dev.onvoid.webrtc.SetSessionDescriptionObserver;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.EventLoop;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpUtil;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.util.CharsetUtil;
import io.netty.util.concurrent.ScheduledFuture;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NetherNetSignalingHandler extends SimpleChannelInboundHandler<FullHttpRequest> {

    private static final Logger log = LoggerFactory.getLogger(NetherNetSignalingHandler.class);

    private static final String PATH_JOIN = "/v1/join";
    private static final String CONTENT_TYPE_SDP = "application/sdp";
    private static final long ICE_GATHER_TIMEOUT_SECONDS = 30;

    private final NetherNetServerInitializer channelInitializer;
    private final ServerAssertionProducer assertionProducer;
    private final ClientAssertionValidator assertionValidator;
    private final NetherNetProxyConfig proxyConfig;
    private final NetherNetUdpPortConfig udpPortConfig;
    private final PeerConnectionFactory peerConnectionFactory;
    private final EventLoopGroup channelEventLoopGroup;
    private final Predicate<BedrockPacket> unreliablePackets;

    public NetherNetSignalingHandler(NetherNetServerInitializer channelInitializer,
                                     ServerAssertionProducer assertionProducer,
                                     NetherNetProxyConfig proxyConfig,
                                     NetherNetUdpPortConfig udpPortConfig,
                                     PeerConnectionFactory peerConnectionFactory,
                                     EventLoopGroup channelEventLoopGroup,
                                     Predicate<BedrockPacket> unreliablePackets) {
        this.channelInitializer = channelInitializer;
        this.assertionProducer = assertionProducer;
        this.assertionValidator = new ClientAssertionValidator();
        this.proxyConfig = proxyConfig;
        this.udpPortConfig = udpPortConfig;
        this.peerConnectionFactory = peerConnectionFactory;
        this.channelEventLoopGroup = channelEventLoopGroup;
        this.unreliablePackets = unreliablePackets;
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest req) {
        String uri = req.uri();
        HttpMethod method = req.method();

        log.debug("{} {} from {}", method, uri, ctx.channel().remoteAddress());

        if (method == HttpMethod.GET && uri.equals(PATH_JOIN)) {
            log.info("Capability check from {}", ctx.channel().remoteAddress());
            sendResponse(ctx, HttpUtil.isKeepAlive(req), HttpResponseStatus.OK, null, null);
            return;
        }

        if (method == HttpMethod.POST && uri.startsWith(PATH_JOIN + "/")) {
            String networkId = uri.substring((PATH_JOIN + "/").length());
            handleSdpExchange(ctx, req, networkId);
            return;
        }

        log.warn("Unrecognised request: {} {}", method, uri);
        sendResponse(ctx, false, HttpResponseStatus.NOT_FOUND, null, null);
    }

    private void handleSdpExchange(ChannelHandlerContext ctx, FullHttpRequest req, String networkId) {
        InetSocketAddress clientAddress = ForwardedAddressHandler.getRealAddress(ctx);
        log.info("SDP offer from {} (networkId={})", clientAddress, networkId);

        String contentType = req.headers().get(HttpHeaderNames.CONTENT_TYPE, "");
        if (!contentType.toLowerCase().startsWith(CONTENT_TYPE_SDP)) {
            log.warn("Rejected: wrong Content-Type '{}' from {}", contentType, clientAddress);
            sendResponse(ctx, false, HttpResponseStatus.UNSUPPORTED_MEDIA_TYPE, null, null);
            return;
        }

        String offerSdp = req.content().toString(CharsetUtil.UTF_8);
        log.debug("Offer SDP ({} bytes) from networkId={}", offerSdp.length(), networkId);

        String identityValue = SdpUtils.extractIdentity(offerSdp);
        List<String[]> fingerprints = SdpUtils.extractFingerprints(offerSdp);
        String cleanedOffer = SdpUtils.stripIdentity(offerSdp);

        if (identityValue != null) {
            final String iv = identityValue;
            CompletableFuture.supplyAsync(() -> {
                try {
                    return assertionValidator.validate(iv, fingerprints);
                } catch (IdentityValidationException e) {
                    throw new RuntimeException(e);
                }
            }).whenComplete((identity, err) ->
                    ctx.channel().eventLoop().execute(() -> {
                        if (err != null) {
                            Throwable cause = err.getCause() != null ? err.getCause() : err;
                            log.warn("Identity validation failed for networkId={} from {}: {}", networkId, clientAddress, cause.getMessage());
                            sendResponse(ctx, false, HttpResponseStatus.FORBIDDEN, null, null);
                            return;
                        }
                        log.info("Identity validated: xuid={} uuid={} networkId={}", identity.getXuid(), identity.getUuid(), networkId);
                        startPeerConnection(ctx, cleanedOffer, networkId, clientAddress, identity);
                    })
            );
        } else {
            log.info("No a=identity in offer from {} (open/unauthenticated)", clientAddress);
            startPeerConnection(ctx, cleanedOffer, networkId, clientAddress, null);
        }
    }

    private void startPeerConnection(ChannelHandlerContext ctx, String cleanedOffer, String networkId,
                                     InetSocketAddress clientAddress, PlayerIdentity identity) {
        RTCConfiguration rtcConfig = new RTCConfiguration();
        // Per the NetherNet spec: no STUN/TURN servers (iceServers left empty), max-bundle,
        // and TCP ICE candidates disabled (only UDP is used).
        rtcConfig.bundlePolicy = RTCBundlePolicy.MAX_BUNDLE;
        rtcConfig.portAllocatorConfig = new PortAllocatorConfig().setDisableTcp(true);

        AtomicReference<RTCPeerConnection> pcRef = new AtomicReference<>();
        AtomicBoolean responseSent = new AtomicBoolean(false);

        // Pick the event loop before creating the peer connection so the ICE timeout
        // and channel registration use the same loop.
        EventLoop channelLoop = channelEventLoopGroup.next();
        CompletableFuture<NetherNetChannel> channelFuture = new CompletableFuture<>();

        // Schedule ICE gathering timeout. If gathering never completes, clean up.
        ScheduledFuture<?> iceTimeout = channelLoop.schedule(() -> {
            if (responseSent.compareAndSet(false, true)) {
                log.warn("ICE gathering timed out (networkId={})", networkId);
                ctx.channel().eventLoop().execute(() ->
                        sendResponse(ctx, false, HttpResponseStatus.GATEWAY_TIMEOUT, null, null));
                RTCPeerConnection pc = pcRef.get();
                if (pc != null) pc.close();
                channelFuture.cancel(false);
            }
        }, ICE_GATHER_TIMEOUT_SECONDS, TimeUnit.SECONDS);

        RTCPeerConnection pc = peerConnectionFactory.createPeerConnection(rtcConfig,
                new PeerConnectionObserver() {

                    @Override
                    public void onIceGatheringChange(RTCIceGatheringState state) {
                        log.debug("ICE gathering state → {} (networkId={})", state, networkId);
                        if (state == RTCIceGatheringState.COMPLETE) {
                            iceTimeout.cancel(false);
                            if (!responseSent.get()) {
                                onIceGatheringComplete(ctx, pcRef.get(), networkId, clientAddress,
                                        identity, channelFuture, responseSent, channelLoop);
                            }
                        }
                    }

                    @Override
                    public void onIceConnectionChange(RTCIceConnectionState state) {
                        log.debug("ICE connection state → {} (networkId={})", state, networkId);
                        if (state == RTCIceConnectionState.FAILED) {
                            log.warn("ICE connection failed (networkId={})", networkId);
                            channelFuture.thenAccept(ch -> ch.eventLoop().execute(ch::close));
                        }
                    }

                    @Override
                    public void onDataChannel(RTCDataChannel channel) {
                        String label = channel.getLabel();
                        log.debug("Data channel '{}' received (networkId={})", label, networkId);
                        // Defer until the NetherNetChannel is registered on its event loop.
                        channelFuture.thenAccept(ch -> ch.eventLoop().execute(() -> {
                            if (NetherNetChannel.RELIABLE_CHANNEL_LABEL.equals(label)) {
                                ch.onReliableDataChannel(channel);
                            } else if (NetherNetChannel.UNRELIABLE_CHANNEL_LABEL.equals(label)) {
                                ch.onUnreliableDataChannel(channel);
                            } else {
                                log.warn("Unknown data channel label '{}' ignored (networkId={})", label, networkId);
                                channel.close();
                            }
                        }));
                    }

                    @Override
                    public void onIceCandidate(RTCIceCandidate candidate) {
                        log.debug("Local ICE candidate: {} (networkId={})", candidate.sdp, networkId);
                    }
                });
        pcRef.set(pc);

        pc.setRemoteDescription(new RTCSessionDescription(RTCSdpType.OFFER, cleanedOffer),
                new SetSessionDescriptionObserver() {
                    @Override
                    public void onSuccess() {
                        log.debug("setRemoteDescription succeeded (networkId={})", networkId);
                        pc.createAnswer(new RTCAnswerOptions(), new CreateSessionDescriptionObserver() {
                            @Override
                            public void onSuccess(RTCSessionDescription answer) {
                                log.debug("createAnswer succeeded (networkId={})", networkId);
                                pc.setLocalDescription(answer, new SetSessionDescriptionObserver() {
                                    @Override
                                    public void onSuccess() {
                                        log.debug("setLocalDescription succeeded, gathering ICE (networkId={})", networkId);
                                    }

                                    @Override
                                    public void onFailure(String error) {
                                        log.error("setLocalDescription failed (networkId={}): {}", networkId, error);
                                        cleanup(ctx, pc, channelFuture, responseSent, HttpResponseStatus.INTERNAL_SERVER_ERROR);
                                    }
                                });
                            }

                            @Override
                            public void onFailure(String error) {
                                log.error("createAnswer failed (networkId={}): {}", networkId, error);
                                cleanup(ctx, pc, channelFuture, responseSent, HttpResponseStatus.INTERNAL_SERVER_ERROR);
                            }
                        });
                    }

                    @Override
                    public void onFailure(String error) {
                        log.error("setRemoteDescription failed (networkId={} from {}): {}", networkId, clientAddress, error);
                        cleanup(ctx, pc, channelFuture, responseSent, HttpResponseStatus.BAD_REQUEST);
                    }
                });
    }

    private void onIceGatheringComplete(ChannelHandlerContext ctx, RTCPeerConnection pc,
                                        String networkId, InetSocketAddress clientAddress,
                                        PlayerIdentity identity,
                                        CompletableFuture<NetherNetChannel> channelFuture,
                                        AtomicBoolean responseSent,
                                        EventLoop channelLoop) {
        RTCSessionDescription localDesc = pc.getLocalDescription();
        if (localDesc == null) {
            log.error("No local description after ICE gathering (networkId={})", networkId);
            cleanup(ctx, pc, channelFuture, responseSent, HttpResponseStatus.INTERNAL_SERVER_ERROR);
            return;
        }

        String answerSdp = localDesc.sdp;

        if (udpPortConfig != null) {
            answerSdp = SdpUtils.injectSrflxCandidates(answerSdp, udpPortConfig);
        }

        try {
            List<String[]> answerFingerprints = SdpUtils.extractFingerprints(answerSdp);
            String identityAttr = assertionProducer.produce(answerFingerprints);
            answerSdp = SdpUtils.insertIdentity(answerSdp, identityAttr);
        } catch (IdentityValidationException e) {
            log.error("Failed to produce server identity assertion (networkId={}): {}", networkId, e.getMessage(), e);
            cleanup(ctx, pc, channelFuture, responseSent, HttpResponseStatus.INTERNAL_SERVER_ERROR);
            return;
        }

        log.info("Sending SDP answer to {} (networkId={})", clientAddress, networkId);
        if (responseSent.compareAndSet(false, true)) {
            sendResponse(ctx, false, HttpResponseStatus.OK, CONTENT_TYPE_SDP, answerSdp);
        }

        NetherNetChannel netherNetChannel = new NetherNetChannel(pc, clientAddress);
        netherNetChannel.setPlayerIdentity(identity);
        if (unreliablePackets != null) {
            netherNetChannel.attr(NetherNetUnreliableRouter.UNRELIABLE_PACKETS_ATTR).set(unreliablePackets);
        }
        netherNetChannel.pipeline().addFirst(channelInitializer);

        channelLoop.register(netherNetChannel).addListener((ChannelFutureListener) f -> {
            if (f.isSuccess()) {
                log.info("NetherNetChannel registered for {} (networkId={})", clientAddress, networkId);
                channelFuture.complete(netherNetChannel);
            } else {
                log.error("Failed to register NetherNetChannel for networkId={}: {}",
                        networkId, f.cause().getMessage(), f.cause());
                channelFuture.completeExceptionally(f.cause());
                netherNetChannel.close();
            }
        });
    }

    private void cleanup(ChannelHandlerContext ctx, RTCPeerConnection pc,
                         CompletableFuture<NetherNetChannel> channelFuture,
                         AtomicBoolean responseSent, HttpResponseStatus status) {
        channelFuture.thenAccept(ch -> ch.eventLoop().execute(ch::close));
        channelFuture.cancel(false);
        pc.close();
        if (responseSent.compareAndSet(false, true)) {
            ctx.channel().eventLoop().execute(() -> sendResponse(ctx, false, status, null, null));
        }
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        if (cause instanceof IOException) {
            log.debug("Connection closed by remote: {}", cause.getMessage());
            ctx.close();
            return;
        }
        log.error("Signaling handler error", cause);
        ctx.close();
    }

    private static void sendResponse(ChannelHandlerContext ctx, boolean keepAlive,
                                     HttpResponseStatus status, String contentType, String body) {
        FullHttpResponse response;
        if (body != null) {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status,
                    Unpooled.wrappedBuffer(bytes));
            response.headers().set(HttpHeaderNames.CONTENT_TYPE, contentType);
            response.headers().set(HttpHeaderNames.CONTENT_LENGTH, bytes.length);
        } else {
            response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status,
                    Unpooled.EMPTY_BUFFER);
            response.headers().set(HttpHeaderNames.CONTENT_LENGTH, 0);
        }
        if (keepAlive) {
            response.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.KEEP_ALIVE);
            ctx.writeAndFlush(response);
        } else {
            response.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE);
            ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE);
        }
    }
}
