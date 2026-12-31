package org.confluence.lib.mixin.client.renderer.chunk;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/// SectionRenderDispatcher 的 RenderSection 默认用主摄像机计算
/// “到玩家的距离”，用于编译排序和 24 格内的邻居判断。
/// 传送门的独立 SectionRenderDispatcher 使用虚拟相机时，这个距离必须跟着
/// 当前 dispatcher 的 camera 走，否则门内区块的编译/传播会被玩家主摄像机影响，
/// 表现为门内区块跟着玩家视角被剔除或缺失。
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class SectionRenderDispatcherRenderSectionMixin {
    @Shadow
    @Final
    SectionRenderDispatcher this$0;

    @Shadow
    private AABB bb;

    @WrapMethod(method = "getDistToPlayerSqr")
    private double confluence$useDispatcherCamera(Operation<Double> original) {
        Vec3 camera = this$0.getCameraPosition();
        double d0 = this.bb.minX + 8 - camera.x;
        double d1 = this.bb.minY + 8 - camera.y;
        double d2 = this.bb.minZ + 8 - camera.z;
        return d0 * d0 + d1 * d1 + d2 * d2;
    }
}
