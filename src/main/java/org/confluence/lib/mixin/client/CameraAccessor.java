package org.confluence.lib.mixin.client;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 传送门渲染需要完全独立于玩家主摄像机的 Camera。
 * 直接调用 {@link Camera#setup} 会触发 NeoForge 的视角事件和 SceneCameraMixin，
 * 所以这里直接写 Camera 的字段并调用它自己的 setter。
 */
@Mixin(Camera.class)
public interface CameraAccessor {
    @Accessor("initialized")
    void confluence$setInitialized(boolean initialized);

    @Accessor("level")
    void confluence$setLevel(BlockGetter level);

    @Accessor("entity")
    void confluence$setEntity(Entity entity);

    @Accessor("detached")
    void confluence$setDetached(boolean detached);

    @Accessor("partialTickTime")
    void confluence$setPartialTickTime(float partialTickTime);

    @Invoker("setRotation")
    void confluence$setRotation(float yRot, float xRot, float roll);

    @Invoker("setPosition")
    void confluence$setPosition(Vec3 position);

    // 两扇门之间做完整旋转变换时，仅用 yaw/pitch/roll 不够直观，直接改 Camera 的四元数和方向向量。
    @Accessor("rotation")
    Quaternionf confluence$getRotation();

    @Accessor("forwards")
    Vector3f confluence$getForwards();

    @Accessor("up")
    Vector3f confluence$getUp();

    @Accessor("left")
    Vector3f confluence$getLeft();

    @Accessor("xRot")
    void confluence$setXRot(float xRot);

    @Accessor("yRot")
    void confluence$setYRot(float yRot);

    @Accessor("roll")
    void confluence$setRoll(float roll);
}
