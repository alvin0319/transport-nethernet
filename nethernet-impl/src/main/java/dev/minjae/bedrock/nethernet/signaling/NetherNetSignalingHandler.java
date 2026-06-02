package dev.minjae.bedrock.nethernet.signaling;

import dev.minjae.bedrock.nethernet.NetherNetUdpPortConfig;
import dev.minjae.bedrock.nethernet.channel.NetherNetChannel;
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
import dev.onvoid.webrtc.RTCAnswerOptions;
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
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NetherNetSignalingHandler extends SimpleChannelInboundHandler<FullHttpRequest> {

    private static final Logger log = LoggerFactory.getLogger(NetherNetSignalingHandler.class);

    private static final String PATH_JOIN = "/v1/join";
    private static final String CONTENT_TYPE_SDP = "application/sdp";

    private final NetherNetServerInitializer channelInitializer;
    private final ServerAssertionProducer assertionProducer;
    private final ClientAssertionValidator assertionValidator;
    private final NetherNetProxyConfig proxyConfig;
    private final NetherNetUdpPortConfig udpPortConfig;
    private final PeerConnectionFactory peerConnectionFactory;
    private final EventLoopGroup channelEventLoopGroup;

    public NetherNetSignalingHandler(NetherNetServerInitializer channelInitializer,
                                     ServerAssertionProducer assertionProducer,
                                     NetherNetProxyConfig proxyConfig,
                                     NetherNetUdpPortConfig udpPortConfig,
                                     PeerConnectionFactory peerConnectionFactory,
                                     EventLoopGroup channelEventLoopGroup) {
        this.channelInitializer = channelInitializer;
        this.assertionProducer = assertionProducer;
        this.assertionValidator = new ClientAssertionValidator();
        this.proxyConfig = proxyConfig;
        this.udpPortConfig = udpPortConfig;
        this.peerConnectionFactory = peerConnectionFactory;
        this.channelEventLoopGroup = channelEventLoopGroup;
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
        log.debug("Offer SDP ({} bytes):\n{}", offerSdp.length(), offerSdp);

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
                        log.info("Identity validated: xuid={} uuid={} playFabId={} from {}",
                                identity.getXuid(), identity.getUuid(), identity.getPlayFabId(), clientAddress);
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
        // SDP answer is the terminal HTTP response; close afterward so the client knows we're done.
        boolean keepAliveAfterSdp = false;

        AtomicReference<NetherNetChannel> channelRef = new AtomicReference<>();
        AtomicReference<RTCPeerConnection> pcRef = new AtomicReference<>();

        RTCConfiguration rtcConfig = new RTCConfiguration();

        RTCPeerConnection pc = peerConnectionFactory.createPeerConnection(rtcConfig,
                new PeerConnectionObserver() {

                    @Override
                    public void onIceGatheringChange(RTCIceGatheringState state) {
                        log.debug("ICE gathering state → {} (networkId={})", state, networkId);
                        if (state == RTCIceGatheringState.COMPLETE) {
                            onIceGatheringComplete(ctx, pcRef.get(), networkId, clientAddress, identity, channelRef, keepAliveAfterSdp);
                        }
                    }

                    @Override
                    public void onIceConnectionChange(RTCIceConnectionState state) {
                        log.debug("ICE connection state → {} (networkId={})", state, networkId);
                    }

                    @Override
                    public void onDataChannel(RTCDataChannel channel) {
                        log.debug("Data channel '{}' received (networkId={})", channel.getLabel(), networkId);
                        String label = channel.getLabel();
                        NetherNetChannel netherNet = channelRef.get();
                        if (netherNet == null) {
                            try {
                                Thread.sleep(50);
                            } catch (InterruptedException ignored) {
                            }
                            netherNet = channelRef.get();
                        }
                        if (netherNet != null) {
                            if (NetherNetChannel.RELIABLE_CHANNEL_LABEL.equals(label)) {
                                netherNet.onReliableDataChannel(channel);
                            } else if (NetherNetChannel.UNRELIABLE_CHANNEL_LABEL.equals(label)) {
                                netherNet.onUnreliableDataChannel(channel);
                            } else {
                                log.warn("Unknown data channel label '{}' — ignored", label);
                            }
                        } else {
                            log.error("Data channel '{}' arrived but NetherNetChannel is null (networkId={})", label, networkId);
                        }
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
                                        sendResponse(ctx, false, HttpResponseStatus.INTERNAL_SERVER_ERROR, null, null);
                                        pc.close();
                                    }
                                });
                            }

                            @Override
                            public void onFailure(String error) {
                                log.error("createAnswer failed (networkId={}): {}", networkId, error);
                                sendResponse(ctx, false, HttpResponseStatus.INTERNAL_SERVER_ERROR, null, null);
                                pc.close();
                            }
                        });
                    }

                    @Override
                    public void onFailure(String error) {
                        log.error("setRemoteDescription failed (networkId={} from {}): {}", networkId, clientAddress, error);
                        sendResponse(ctx, false, HttpResponseStatus.BAD_REQUEST, null, null);
                        pc.close();
                    }
                });
    }

    private void onIceGatheringComplete(ChannelHandlerContext ctx, RTCPeerConnection pc,
                                        String networkId, InetSocketAddress clientAddress,
                                        @SuppressWarnings("unused") PlayerIdentity identity,
                                        AtomicReference<NetherNetChannel> channelRef,
                                        boolean keepAlive) {
        RTCSessionDescription localDesc = pc.getLocalDescription();
        if (localDesc == null) {
            log.error("No local description after ICE gathering (networkId={})", networkId);
            sendResponse(ctx, false, HttpResponseStatus.INTERNAL_SERVER_ERROR, null, null);
            pc.close();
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
            sendResponse(ctx, false, HttpResponseStatus.INTERNAL_SERVER_ERROR, null, null);
            pc.close();
            return;
        }

        log.debug("Answer SDP ({} bytes):\n{}", answerSdp.length(), answerSdp);
        log.info("Sending SDP answer to {} (networkId={})", clientAddress, networkId);
        sendResponse(ctx, keepAlive, HttpResponseStatus.OK, CONTENT_TYPE_SDP, answerSdp);

        NetherNetChannel netherNetChannel = new NetherNetChannel(pc, clientAddress);
        netherNetChannel.pipeline().addFirst(channelInitializer);

        EventLoop loop = channelEventLoopGroup.next();
        channelRef.set(netherNetChannel);
        loop.register(netherNetChannel).addListener((ChannelFutureListener) f -> {
            if (f.isSuccess()) {
                log.info("NetherNetChannel registered for {} (networkId={})", clientAddress, networkId);
            } else {
                log.error("Failed to register NetherNetChannel for networkId={}: {}",
                        networkId, f.cause().getMessage(), f.cause());
                netherNetChannel.close();
            }
        });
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
