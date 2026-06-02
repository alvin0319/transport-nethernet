package dev.minjae.bedrock.nethernet.signaling.proxy;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.haproxy.HAProxyMessage;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.util.AttributeKey;

import java.net.InetAddress;
import java.net.InetSocketAddress;

@io.netty.channel.ChannelHandler.Sharable
public class ForwardedAddressHandler extends ChannelInboundHandlerAdapter {

    public static final AttributeKey<InetSocketAddress> REAL_ADDRESS =
            AttributeKey.valueOf("nethernet.realAddress");

    public static final String NAME = "nethernet-forwarded-address";

    private final NetherNetProxyConfig proxyConfig;

    public ForwardedAddressHandler(NetherNetProxyConfig proxyConfig) {
        this.proxyConfig = proxyConfig;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg instanceof HAProxyMessage) {
            HAProxyMessage haProxy = (HAProxyMessage) msg;
            try {
                String srcAddr = haProxy.sourceAddress();
                int srcPort = haProxy.sourcePort();
                if (srcAddr != null && srcPort > 0) {
                    InetSocketAddress resolved = new InetSocketAddress(srcAddr, srcPort);
                    ctx.channel().attr(REAL_ADDRESS).set(resolved);
                }
            } finally {
                haProxy.release();
            }
            return;
        }

        if (msg instanceof HttpRequest && proxyConfig != null
                && !proxyConfig.isProxyProtocol()
                && ctx.channel().attr(REAL_ADDRESS).get() == null) {
            resolveFromHeaders(ctx, (HttpRequest) msg);
        }

        super.channelRead(ctx, msg);
    }

    private void resolveFromHeaders(ChannelHandlerContext ctx, HttpRequest req) {
        InetSocketAddress tcpPeer = (InetSocketAddress) ctx.channel().remoteAddress();
        if (tcpPeer == null) return;

        InetAddress peerAddr = tcpPeer.getAddress();
        if (!proxyConfig.isTrustedProxy(peerAddr)) return;

        String header = req.headers().get(proxyConfig.getForwardedForHeader());
        if (header == null || header.isEmpty()) return;

        // rightmost-trusted hop: the last IP in the list added by the trusted proxy
        String[] hops = header.split(",");
        String clientIp = hops[hops.length - 1].trim();
        try {
            InetAddress resolved = InetAddress.getByName(clientIp);
            ctx.channel().attr(REAL_ADDRESS).set(new InetSocketAddress(resolved, 0));
        } catch (Exception ignored) {
            // If parsing fails, fall back to the TCP address (leave attribute null)
        }
    }

    public static InetSocketAddress getRealAddress(ChannelHandlerContext ctx) {
        InetSocketAddress forwarded = ctx.channel().attr(REAL_ADDRESS).get();
        return forwarded != null ? forwarded : (InetSocketAddress) ctx.channel().remoteAddress();
    }
}
