package org.confluence.lib.mixin.client.renderer;

import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.gen.Invoker;

@org.spongepowered.asm.mixin.Mixin(net.minecraft.client.renderer.ViewArea.class)
public interface ViewAreaAccessor {
    @Invoker
    SectionRenderDispatcher.RenderSection callGetRenderSectionAt(BlockPos pos);
}
