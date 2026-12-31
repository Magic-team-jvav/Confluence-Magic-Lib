package org.confluence.lib.mixin.client.renderer.chunk;

import net.minecraft.client.renderer.SectionBufferBuilderPool;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Sodium 会把 {@code RenderBuffers} 里的区块构建缓冲池换成永远返回 null 的
 * {@code NonStoringBuilderPool}。传送门自己的 SectionRenderDispatcher 如果继续用这个池，
 * 异步区块构建永远不会执行，门内就只剩清屏颜色。这里允许给它换一个真正可用的池。
 */
@Mixin(SectionRenderDispatcher.class)
public interface SectionRenderDispatcherAccessor {
    @Accessor("bufferPool")
    SectionBufferBuilderPool confluence$getBufferPool();

    @Accessor("bufferPool")
    @Mutable
    void confluence$setBufferPool(SectionBufferBuilderPool bufferPool);
}
