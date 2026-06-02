package org.cloudburstmc.protocol.bedrock.codec.v1001.serializer;

import io.netty.buffer.ByteBuf;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.codec.BedrockPacketSerializer;
import org.cloudburstmc.protocol.bedrock.packet.InventoryContentPacket;
import org.cloudburstmc.protocol.common.util.VarInts;

// v1001: InventoryContentPacket was converted to Cereal format.
// Field layout mirrors v748 since no Cereal framing infrastructure is available yet.
public class InventoryContentSerializer_v1001 implements BedrockPacketSerializer<InventoryContentPacket> {

    public static final InventoryContentSerializer_v1001 INSTANCE = new InventoryContentSerializer_v1001();

    @Override
    public void serialize(ByteBuf buffer, BedrockCodecHelper helper, InventoryContentPacket packet) {
        VarInts.writeUnsignedInt(buffer, packet.getContainerId());
        helper.writeArray(buffer, packet.getContents(), helper::writeNetItem);
        helper.writeFullContainerName(buffer, packet.getContainerNameData());
        helper.writeNetItem(buffer, packet.getStorageItem());
    }

    @Override
    public void deserialize(ByteBuf buffer, BedrockCodecHelper helper, InventoryContentPacket packet) {
        packet.setContainerId(VarInts.readUnsignedInt(buffer));
        helper.readArray(buffer, packet.getContents(), helper::readNetItem);
        packet.setContainerNameData(helper.readFullContainerName(buffer));
        packet.setStorageItem(helper.readNetItem(buffer));
    }
}