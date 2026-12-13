package org.confluence.lib.api.animation.third_person;

import io.netty.buffer.ByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.mesdag.portlib.network.IPortPacket;
import org.mesdag.portlib.network.PortPacketDistributor;
import org.mesdag.portlib.network.codec.PortByteBufCodecs;
import org.mesdag.portlib.network.codec.PortStreamCodec;

public record PlayerAttackingStatePacket(int playerId) implements IPortPacket {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("cml", "pas");
    public static final PortStreamCodec<ByteBuf, PlayerAttackingStatePacket> STREAM_CODEC = PortByteBufCodecs.VAR_INT
            .map(PlayerAttackingStatePacket::new, PlayerAttackingStatePacket::playerId);

    @Override
    public void handle(Context context) {
        if (context.player() == null) return;
        Entity player = context.player().level().getEntity(playerId);
        if (player instanceof ServerPlayer sp) {
            sp.serverLevel().getChunkSource().broadcast(sp, toVanillaClientbound());
        } else if (player instanceof Player) {
            ((ILibAbstractClientPlayer) player).confluence$getAnimatable().state.requestAttack();
        }
    }

    @Override
    public ResourceLocation identifier() {
        return ID;
    }

    /// 本地玩家立即进入攻击动画，同时通知服务端转发给其他观察者。
    /// 第一人称现在也由同一套动画驱动手部，所以不能再跳过本地状态。
    public static void sendToServer(Player player) {
        ((ILibAbstractClientPlayer) player).confluence$getAnimatable().state.requestAttack();
        PortPacketDistributor.sendToServer(new PlayerAttackingStatePacket(player.getId()));
    }
}
