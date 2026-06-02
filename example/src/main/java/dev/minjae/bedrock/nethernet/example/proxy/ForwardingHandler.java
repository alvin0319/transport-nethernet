package dev.minjae.bedrock.nethernet.example.proxy;

import org.cloudburstmc.protocol.bedrock.BedrockSession;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketHandler;

class ForwardingHandler implements BedrockPacketHandler {
    private final BedrockSession peer;

    ForwardingHandler(BedrockSession peer) {
        this.peer = peer;
    }

    @Override
    public void onDisconnect(CharSequence reason) {
        if (peer.isConnected()) {
            peer.disconnect(reason);
        }
    }
}
