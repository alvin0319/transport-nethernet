package org.cloudburstmc.protocol.bedrock.codec.v1001;

import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.v1001.serializer.InventoryContentSerializer_v1001;
import org.cloudburstmc.protocol.bedrock.codec.v1001.serializer.InventoryTransactionSerializer_v1001;
import org.cloudburstmc.protocol.bedrock.codec.v1001.serializer.LevelSoundEventSerializer_v1001;
import org.cloudburstmc.protocol.bedrock.codec.v975.Bedrock_v975;
import org.cloudburstmc.protocol.bedrock.data.SoundEvent;
import org.cloudburstmc.protocol.bedrock.packet.InventoryContentPacket;
import org.cloudburstmc.protocol.bedrock.packet.InventoryTransactionPacket;
import org.cloudburstmc.protocol.bedrock.packet.LevelSoundEventPacket;
import org.cloudburstmc.protocol.common.util.TypeMap;

public class Bedrock_v1001 extends Bedrock_v975 {

    protected static final TypeMap<SoundEvent> SOUND_EVENTS = Bedrock_v975.SOUND_EVENTS.toBuilder()
            .insert(602, SoundEvent.UNDEFINED) // SlimeLanding
            .insert(603, SoundEvent.UNDEFINED) // AbsorbBlock
            .insert(604, SoundEvent.UNDEFINED) // EjectBlock
            .insert(605, SoundEvent.UNDEFINED) // GeyserEruptionStart
            .insert(606, SoundEvent.UNDEFINED) // GeyserEruptionActive
            .insert(607, SoundEvent.UNDEFINED) // RecordBounce
            .insert(608, SoundEvent.UNDEFINED) // BucketFillLandAnimal
            .insert(609, SoundEvent.UNDEFINED) // BucketEmptyLandAnimal
            .insert(610, SoundEvent.UNDEFINED) // GeyserContinuousEruptionStart
            .insert(611, SoundEvent.UNDEFINED) // GeyserContinuousEruptionActive
            .build();

    public static final BedrockCodec CODEC = Bedrock_v975.CODEC.toBuilder()
            .protocolVersion(1001)
            .minecraftVersion("1.26.30")
            .updateSerializer(InventoryTransactionPacket.class, InventoryTransactionSerializer_v1001.INSTANCE)
            .updateSerializer(LevelSoundEventPacket.class, new LevelSoundEventSerializer_v1001(SOUND_EVENTS))
            .updateSerializer(InventoryContentPacket.class, InventoryContentSerializer_v1001.INSTANCE)
            .build();
}