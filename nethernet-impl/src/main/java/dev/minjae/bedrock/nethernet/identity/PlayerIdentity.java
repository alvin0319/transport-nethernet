package dev.minjae.bedrock.nethernet.identity;

import java.util.UUID;

public final class PlayerIdentity {

    private final String xuid;
    private final UUID uuid;
    private final String playFabId;

    public PlayerIdentity(String xuid, UUID uuid, String playFabId) {
        this.xuid = xuid;
        this.uuid = uuid;
        this.playFabId = playFabId;
    }

    public String getXuid() {
        return xuid;
    }

    public UUID getUuid() {
        return uuid;
    }

    public String getPlayFabId() {
        return playFabId;
    }

    @Override
    public String toString() {
        return "PlayerIdentity{xuid=" + xuid + ", uuid=" + uuid + "}";
    }
}
