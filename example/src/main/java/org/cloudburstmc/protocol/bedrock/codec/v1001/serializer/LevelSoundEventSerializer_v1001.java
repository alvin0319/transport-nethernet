package org.cloudburstmc.protocol.bedrock.codec.v1001.serializer;

import io.netty.buffer.ByteBuf;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.codec.BedrockPacketSerializer;
import org.cloudburstmc.protocol.bedrock.data.SoundEvent;
import org.cloudburstmc.protocol.bedrock.packet.LevelSoundEventPacket;
import org.cloudburstmc.protocol.common.util.TypeMap;
import org.cloudburstmc.protocol.common.util.VarInts;

// v993: mSoundEvent changed from LevelSoundEvent (varuint32) to SoundEventIdentifier (enum or string variant).
// v1001 sound event range extended; this serializer covers v993+ packet format.
public class LevelSoundEventSerializer_v1001 implements BedrockPacketSerializer<LevelSoundEventPacket> {

    private final TypeMap<SoundEvent> typeMap;

    public LevelSoundEventSerializer_v1001(TypeMap<SoundEvent> typeMap) {
        this.typeMap = typeMap;
    }

    @Override
    public void serialize(ByteBuf buffer, BedrockCodecHelper helper, LevelSoundEventPacket packet) {
        writeSoundEventIdentifier(buffer, helper, packet);
        helper.writeVector3f(buffer, packet.getPosition());
        VarInts.writeInt(buffer, packet.getExtraData());
        helper.writeString(buffer, packet.getIdentifier());
        buffer.writeBoolean(packet.isBabySound());
        buffer.writeBoolean(packet.isRelativeVolumeDisabled());
        buffer.writeLongLE(packet.getEntityUniqueId());
        helper.writeOptionalNull(buffer, packet.getFireAtPosition(), helper::writeVector3f);
    }

    @Override
    public void deserialize(ByteBuf buffer, BedrockCodecHelper helper, LevelSoundEventPacket packet) {
        readSoundEventIdentifier(buffer, helper, packet);
        packet.setPosition(helper.readVector3f(buffer));
        packet.setExtraData(VarInts.readInt(buffer));
        packet.setIdentifier(helper.readString(buffer));
        packet.setBabySound(buffer.readBoolean());
        packet.setRelativeVolumeDisabled(buffer.readBoolean());
        packet.setEntityUniqueId(buffer.readLongLE());
        packet.setFireAtPosition(helper.readOptional(buffer, null, helper::readVector3f));
    }

    private void writeSoundEventIdentifier(ByteBuf buffer, BedrockCodecHelper helper, LevelSoundEventPacket packet) {
        SoundEvent sound = packet.getSound();
        int id = typeMap.getIdUnsafe(sound);
        if (id == -1 || sound == SoundEvent.UNDEFINED) {
            // custom string sound
            buffer.writeBoolean(true);
            helper.writeString(buffer, packet.getIdentifier());
        } else {
            buffer.writeBoolean(false);
            VarInts.writeUnsignedInt(buffer, id);
        }
    }

    private void readSoundEventIdentifier(ByteBuf buffer, BedrockCodecHelper helper, LevelSoundEventPacket packet) {
        boolean isCustom = buffer.readBoolean();
        if (isCustom) {
            packet.setSound(SoundEvent.UNDEFINED);
            packet.setIdentifier(helper.readString(buffer));
        } else {
            packet.setSound(typeMap.getType(VarInts.readUnsignedInt(buffer)));
        }
    }
}