package org.confluence.lib.network.s2c;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.confluence.lib.ConfluenceMagicLib;
import org.confluence.lib.network.IPacketS2C;

import java.util.List;
import java.util.Optional;

public record MultiRecipeSyncPacketS2C(List<ResourceLocation> recipes) implements IPacketS2C {
    public static final Type<MultiRecipeSyncPacketS2C> TYPE = new Type<>(ConfluenceMagicLib.asResource("multi_recipes_sync"));
    public static final StreamCodec<ByteBuf, MultiRecipeSyncPacketS2C> STREAM_CODEC = ResourceLocation.STREAM_CODEC.apply(ByteBufCodecs.list())
            .map(MultiRecipeSyncPacketS2C::new, MultiRecipeSyncPacketS2C::recipes);

    @Override
    public void work(Player player) {
        if (player.containerMenu instanceof Setter setter) {
            setter.setRecipes(recipes.stream().map(player.level().getRecipeManager()::byKey).filter(Optional::isPresent).map(Optional::get).toList());
        }
    }

    @Override
    public Type<MultiRecipeSyncPacketS2C> type() {
        return TYPE;
    }

    public interface Setter {
        void setRecipes(List<? extends RecipeHolder<?>> recipes);
    }
}
