package org.confluence.lib.network.s2c;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.confluence.lib.mixed.ILibExtraSyncedData;

/// @see ILibExtraSyncedData
public record SetEntityDataPacketS2C(
        int entityId,
        Entry... entries
) implements CustomPacketPayload {
    public static final byte DATA_BOOLEAN = 0;
    public static final byte DATA_VEC3 = 1;
    public static final Type<SetEntityDataPacketS2C> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("cml", "sed"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SetEntityDataPacketS2C> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public SetEntityDataPacketS2C decode(RegistryFriendlyByteBuf buffer) {
            int entityId = buffer.readVarInt();
            int size = buffer.readVarInt();
            Entry[] entries = new Entry[size];
            for (int i = 0; i < size; i++) {
                byte dataId = buffer.readByte();
                entries[i] = new Entry(dataId, SetEntityDataPacketS2C.decode(buffer, dataId));
            }
            return new SetEntityDataPacketS2C(entityId, entries);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, SetEntityDataPacketS2C value) {
            buffer.writeVarInt(value.entityId);
            buffer.writeVarInt(value.entries.length);
            for (Entry entry : value.entries) {
                buffer.writeByte(entry.dataId);
                SetEntityDataPacketS2C.encode(buffer, entry.dataId, entry.data);
            }
        }
    };

    @Override
    public Type<SetEntityDataPacketS2C> type() {
        return TYPE;
    }

    public void handle(IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().isLocalPlayer()) {
                Entity entity = context.player().level().getEntity(entityId);
                if (entity instanceof ILibExtraSyncedData<?> extraSyncedData) {
                    for (Entry entry : entries) {
                        extraSyncedData.confluence$setData(entry.dataId, entry.data);
                    }
                }
            }
        }).exceptionally(e -> {
            context.disconnect(Component.translatable("neoforge.network.invalid_flow", e.getMessage()));
            return null;
        });
    }

    private static Object decode(RegistryFriendlyByteBuf buffer, byte dataId) {
        if (dataId == DATA_BOOLEAN) {
            return buffer.readBoolean();
        }
        if (dataId == DATA_VEC3)
            return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        throw new IllegalArgumentException("Unregistered data serializer id " + dataId + "!");
    }

    private static void encode(RegistryFriendlyByteBuf buffer, byte dataId, Object o) {
        if (dataId == DATA_BOOLEAN) {
            buffer.writeBoolean((boolean) o);
        } else if (dataId == DATA_VEC3) {
            Vec3 vec = (Vec3) o;
            buffer.writeDouble(vec.x);
            buffer.writeDouble(vec.y);
            buffer.writeDouble(vec.z);
        } else {
            throw new IllegalArgumentException("Unregistered data serializer id " + dataId + "!");
        }
    }

    public record Entry(byte dataId, Object data) {}

    public static Entry ofBoolean(boolean data) {
        return new Entry(DATA_BOOLEAN, data);
    }
}
