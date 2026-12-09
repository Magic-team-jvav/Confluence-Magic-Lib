package org.confluence.lib.network.s2c;

import io.netty.buffer.ByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.crafting.Recipe;
import org.confluence.lib.ConfluenceMagicLib;
import org.mesdag.portlib.network.IPortPacket;
import org.mesdag.portlib.network.codec.PortByteBufCodecs;
import org.mesdag.portlib.network.codec.PortStreamCodec;

import java.util.List;
import java.util.Optional;

public record MultiRecipeSyncPacketS2C(List<ResourceLocation> recipes) implements IPortPacket.S2C {
    public static final ResourceLocation ID = ConfluenceMagicLib.asResource("multi_recipes_sync");
    public static final PortStreamCodec<ByteBuf, MultiRecipeSyncPacketS2C> STREAM_CODEC = ResourceLocation.STREAM_CODEC.apply(PortByteBufCodecs.list())
            .map(MultiRecipeSyncPacketS2C::new, MultiRecipeSyncPacketS2C::recipes);

    @Override
    public void work(Player player) {
        if (player.containerMenu instanceof Setter setter) {
            setter.setRecipes(recipes.stream().map(player.level().getRecipeManager()::byKey).filter(Optional::isPresent).map(Optional::get).toList());
        }
    }

    @Override
    public ResourceLocation identifier() {
        return null;
    }

    public interface Setter {
        void setRecipes(List<? extends Recipe<?>> recipes);
    }
}
