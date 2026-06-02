package org.cloudburstmc.protocol.bedrock.codec.v1001.serializer;

import io.netty.buffer.ByteBuf;
import org.cloudburstmc.math.vector.Vector3i;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.codec.BedrockPacketSerializer;
import org.cloudburstmc.protocol.bedrock.data.inventory.ItemData;
import org.cloudburstmc.protocol.bedrock.data.inventory.transaction.*;
import org.cloudburstmc.protocol.bedrock.packet.InventoryTransactionPacket;
import org.cloudburstmc.protocol.common.util.VarInts;

// v982: ItemUseOnActorInventoryTransaction includes hit pos (clickPosition) for Attack actions
// v985: InventoryTransactionPacket converted to Cereal (explicit optional wrappers, byte containerId, network item stack descriptor in actions)
public class InventoryTransactionSerializer_v1001 implements BedrockPacketSerializer<InventoryTransactionPacket> {

    public static final InventoryTransactionSerializer_v1001 INSTANCE = new InventoryTransactionSerializer_v1001();

    @Override
    public void serialize(ByteBuf buffer, BedrockCodecHelper helper, InventoryTransactionPacket packet) {
        VarInts.writeInt(buffer, packet.getLegacyRequestId());

        // legacy set item slots - explicit optional
        boolean hasLegacySlots = !packet.getLegacySlots().isEmpty();
        buffer.writeBoolean(hasLegacySlots);
        if (hasLegacySlots) {
            helper.writeArray(buffer, packet.getLegacySlots(), (buf, h, data) -> {
                buf.writeByte(data.getContainerId());
                h.writeByteArray(buf, data.getSlots());
            });
        }

        // transaction type - explicit optional
        InventoryTransactionType transactionType = packet.getTransactionType();
        boolean hasTransactionType = transactionType != null;
        buffer.writeBoolean(hasTransactionType);
        if (hasTransactionType) {
            VarInts.writeUnsignedInt(buffer, transactionType.ordinal());
        }

        // transaction data - explicit optional
        buffer.writeBoolean(hasTransactionType);
        if (hasTransactionType) {
            writeActions(buffer, helper, packet);
            switch (transactionType) {
                case ITEM_USE:
                    writeItemUse(buffer, helper, packet);
                    break;
                case ITEM_USE_ON_ENTITY:
                    writeItemUseOnEntity(buffer, helper, packet);
                    break;
                case ITEM_RELEASE:
                    writeItemRelease(buffer, helper, packet);
                    break;
            }
        }
    }

    @Override
    public void deserialize(ByteBuf buffer, BedrockCodecHelper helper, InventoryTransactionPacket packet) {
        packet.setLegacyRequestId(VarInts.readInt(buffer));

        // legacy set item slots - explicit optional
        if (buffer.readBoolean()) {
            helper.readArray(buffer, packet.getLegacySlots(), (buf, h) -> {
                byte containerId = buf.readByte();
                byte[] slots = h.readByteArray(buf, 89);
                return new LegacySetItemSlotData(containerId, slots);
            });
        }

        // transaction type - explicit optional
        InventoryTransactionType transactionType = null;
        if (buffer.readBoolean()) {
            transactionType = InventoryTransactionType.values()[VarInts.readUnsignedInt(buffer)];
            packet.setTransactionType(transactionType);
        }

        // transaction data - explicit optional
        if (buffer.readBoolean()) {
            readActions(buffer, helper, packet);
            if (transactionType != null) {
                switch (transactionType) {
                    case ITEM_USE:
                        readItemUse(buffer, helper, packet);
                        break;
                    case ITEM_USE_ON_ENTITY:
                        readItemUseOnEntity(buffer, helper, packet);
                        break;
                    case ITEM_RELEASE:
                        readItemRelease(buffer, helper, packet);
                        break;
                }
            }
        }
    }

    // -- Actions --

    private void writeActions(ByteBuf buffer, BedrockCodecHelper helper, InventoryTransactionPacket packet) {
        helper.writeArray(buffer, packet.getActions(), (buf, h, action) -> {
            writeSource(buf, action.getSource());
            VarInts.writeUnsignedInt(buf, action.getSlot());
            helper.writeNetworkItemStackDescriptor(buf, action.getFromItem());
            helper.writeNetworkItemStackDescriptor(buf, action.getToItem());
        });
    }

    private void readActions(ByteBuf buffer, BedrockCodecHelper helper, InventoryTransactionPacket packet) {
        helper.readArray(buffer, packet.getActions(), (buf, h) -> {
            InventorySource source = readSource(buf);
            int slot = VarInts.readUnsignedInt(buf);
            ItemData fromItem = helper.readNetworkItemStackDescriptor(buf);
            ItemData toItem = helper.readNetworkItemStackDescriptor(buf);
            return new InventoryActionData(source, slot, fromItem, toItem);
        });
    }

    // -- InventorySource -- nested optional format (outer always-true bool + conditional inner bool)

    private void writeSource(ByteBuf buffer, InventorySource source) {
        VarInts.writeUnsignedInt(buffer, source.getType().id());

        boolean hasContainerId = source.getType() == InventorySource.Type.CONTAINER ||
                source.getType() == InventorySource.Type.NON_IMPLEMENTED_TODO;
        buffer.writeBoolean(true); // outer optional, always present
        buffer.writeBoolean(hasContainerId);
        if (hasContainerId) {
            buffer.writeByte(source.getContainerId());
        }

        boolean hasFlags = source.getType() == InventorySource.Type.WORLD_INTERACTION;
        buffer.writeBoolean(true); // outer optional, always present
        buffer.writeBoolean(hasFlags);
        if (hasFlags) {
            VarInts.writeUnsignedInt(buffer, source.getFlag().ordinal());
        }
    }

    private InventorySource readSource(ByteBuf buffer) {
        InventorySource.Type type = InventorySource.Type.byId(VarInts.readUnsignedInt(buffer));

        buffer.readBoolean(); // outer optional, always true
        int containerId = buffer.readBoolean() ? buffer.readUnsignedByte() : 0;

        buffer.readBoolean(); // outer optional, always true
        int flagsValue = buffer.readBoolean() ? VarInts.readUnsignedInt(buffer) : 0;

        switch (type) {
            case CONTAINER:
                return InventorySource.fromContainerWindowId(containerId);
            case GLOBAL:
                return InventorySource.fromGlobalInventory();
            case WORLD_INTERACTION:
                return InventorySource.fromWorldInteraction(InventorySource.Flag.values()[flagsValue]);
            case CREATIVE:
                return InventorySource.fromCreativeInventory();
            case NON_IMPLEMENTED_TODO:
                return InventorySource.fromNonImplementedTodo(containerId);
            default:
                return InventorySource.fromInvalid();
        }
    }

    // -- Transaction sub-types --

    private void writeItemUse(ByteBuf buffer, BedrockCodecHelper helper, InventoryTransactionPacket packet) {
        VarInts.writeInt(buffer, packet.getActionType()); // signed
        buffer.writeByte(packet.getTriggerType().ordinal());
        writeBlockPosition(buffer, packet.getBlockPosition());
        buffer.writeByte(packet.getBlockFace());
        VarInts.writeInt(buffer, packet.getHotbarSlot());
        helper.writeNetworkItemStackDescriptor(buffer, packet.getItemInHand());
        helper.writeVector3f(buffer, packet.getPlayerPosition());
        helper.writeVector3f(buffer, packet.getClickPosition());
        VarInts.writeUnsignedInt(buffer, packet.getBlockDefinition() != null ? packet.getBlockDefinition().getRuntimeId() : 0);
        buffer.writeByte(packet.getClientInteractPrediction() != null ? packet.getClientInteractPrediction().ordinal() : 0);
        buffer.writeByte(packet.getClientCooldownState());
    }

    private void readItemUse(ByteBuf buffer, BedrockCodecHelper helper, InventoryTransactionPacket packet) {
        packet.setActionType(VarInts.readInt(buffer)); // signed
        packet.setTriggerType(ItemUseTransaction.TriggerType.values()[buffer.readUnsignedByte()]);
        packet.setBlockPosition(readBlockPosition(buffer));
        packet.setBlockFace(buffer.readByte());
        packet.setHotbarSlot(VarInts.readInt(buffer));
        packet.setItemInHand(helper.readNetworkItemStackDescriptor(buffer));
        packet.setPlayerPosition(helper.readVector3f(buffer));
        packet.setClickPosition(helper.readVector3f(buffer));
        packet.setBlockDefinition(helper.getBlockDefinitions().getDefinition(VarInts.readUnsignedInt(buffer)));
        packet.setClientInteractPrediction(ItemUseTransaction.PredictedResult.values()[buffer.readUnsignedByte()]);
        packet.setClientCooldownState(buffer.readByte());
    }

    private void writeItemUseOnEntity(ByteBuf buffer, BedrockCodecHelper helper, InventoryTransactionPacket packet) {
        VarInts.writeUnsignedLong(buffer, packet.getRuntimeEntityId());
        VarInts.writeInt(buffer, packet.getActionType()); // signed
        VarInts.writeInt(buffer, packet.getHotbarSlot());
        helper.writeNetworkItemStackDescriptor(buffer, packet.getItemInHand());
        helper.writeVector3f(buffer, packet.getPlayerPosition()); // from pos
        helper.writeVector3f(buffer, packet.getClickPosition()); // hit pos (v982)
    }

    private void readItemUseOnEntity(ByteBuf buffer, BedrockCodecHelper helper, InventoryTransactionPacket packet) {
        packet.setRuntimeEntityId(VarInts.readUnsignedLong(buffer));
        packet.setActionType(VarInts.readInt(buffer)); // signed
        packet.setHotbarSlot(VarInts.readInt(buffer));
        packet.setItemInHand(helper.readNetworkItemStackDescriptor(buffer));
        packet.setPlayerPosition(helper.readVector3f(buffer)); // from pos
        packet.setClickPosition(helper.readVector3f(buffer)); // hit pos (v982)
    }

    private void writeItemRelease(ByteBuf buffer, BedrockCodecHelper helper, InventoryTransactionPacket packet) {
        VarInts.writeInt(buffer, packet.getActionType()); // signed
        VarInts.writeInt(buffer, packet.getHotbarSlot());
        helper.writeNetworkItemStackDescriptor(buffer, packet.getItemInHand());
        helper.writeVector3f(buffer, packet.getHeadPosition()); // from pos
    }

    private void readItemRelease(ByteBuf buffer, BedrockCodecHelper helper, InventoryTransactionPacket packet) {
        packet.setActionType(VarInts.readInt(buffer)); // signed
        packet.setHotbarSlot(VarInts.readInt(buffer));
        packet.setItemInHand(helper.readNetworkItemStackDescriptor(buffer));
        packet.setHeadPosition(helper.readVector3f(buffer)); // from pos
    }

    // -- Block position helpers (inlined since writeBlockPosition is protected on helper) --

    private static void writeBlockPosition(ByteBuf buffer, Vector3i pos) {
        VarInts.writeInt(buffer, pos.getX());
        VarInts.writeInt(buffer, pos.getY());
        VarInts.writeInt(buffer, pos.getZ());
    }

    private static Vector3i readBlockPosition(ByteBuf buffer) {
        return Vector3i.from(VarInts.readInt(buffer), VarInts.readInt(buffer), VarInts.readInt(buffer));
    }
}