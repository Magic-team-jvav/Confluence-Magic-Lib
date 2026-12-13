package org.confluence.lib.api.animation.third_person;

import io.netty.buffer.ByteBuf;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import org.confluence.lib.api.animation.first_person.use_third_person_animation.PlayerGeoFirstPersonHand;
import org.confluence.lib.network.IPacket;

public record PlayerAttackingStatePacket(int playerId) implements IPacket {
    public static final Type<PlayerAttackingStatePacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("cml", "pas"));
    public static final StreamCodec<ByteBuf, PlayerAttackingStatePacket> STREAM_CODEC = ByteBufCodecs.VAR_INT
            .map(PlayerAttackingStatePacket::new, PlayerAttackingStatePacket::playerId);

    @Override
    public Type<PlayerAttackingStatePacket> type() {
        return TYPE;
    }

    @Override
    public void c2s(ServerPlayer player) {
        for (ServerPlayer sp : player.serverLevel().getChunkSource().chunkMap.getPlayersWatching(player)) {
            PacketDistributor.sendToPlayer(sp, this);
        }
    }

    @Override
    public void s2c(Player player) {
        // player 是收到包的本地玩家，必须按 playerId 找到真正发起攻击的玩家，
        // 否则会把本地玩家自己设成攻击状态，远端玩家反而没有动画
        if (player.level().getEntity(playerId) instanceof AbstractClientPlayer target) {
            ((ILibAbstractClientPlayer) target).confluence$getAnimatable().state.requestAttack();
        }
    }

    /// 本地玩家立即进入攻击动画，同时通知服务端转发给其他观察者。
    /// 第一人称现在也由同一套动画驱动手部（见 {@link PlayerGeoFirstPersonHand}），
    /// 所以不能再跳过本地状态。
    public static void sendToServer(Player player) {
        ((ILibAbstractClientPlayer) player).confluence$getAnimatable().state.requestAttack();
        PacketDistributor.sendToServer(new PlayerAttackingStatePacket(player.getId()));
    }
}
