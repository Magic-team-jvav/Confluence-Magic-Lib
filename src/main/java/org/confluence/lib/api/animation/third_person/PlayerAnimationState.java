package org.confluence.lib.api.animation.third_person;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.core.animatable.model.CoreGeoBone;
import software.bernie.geckolib.core.animation.AnimationState;

public class PlayerAnimationState extends AnimationState<PlayerGeoAnimatable> {
    /// 攻击请求超过该 tick 数仍未被消费就丢弃，避免玩家未被渲染（被剔除/第一人称）时延迟播放
    private static final int ATTACK_REQUEST_TIMEOUT = 5;

    private float limbSwing;
    private float limbSwingAmount;
    private boolean isMoving;
    private float partialTick;

    /// 攻击动作序列是否正在播放，由 {@link AddPlayerGeoModelEvent.PlayerAnimationStateHandler} 维护
    public boolean isAttacking;

    /// 是否收到了一次待播放的攻击请求
    private boolean attackRequested;
    private int attackRequestTick;

    public ModelPropertiesCallback headCallback = PlayerAnimationState::allStack;
    public ModelPropertiesCallback torsoCallback = PlayerAnimationState::scaleStack;
    public ModelPropertiesCallback rightArmCallback = PlayerAnimationState::scaleStack;
    public ModelPropertiesCallback leftArmCallback = PlayerAnimationState::scaleStack;
    public ModelPropertiesCallback rightLegCallback = this::legStack;
    public ModelPropertiesCallback leftLegCallback = this::legStack;
    public ModelPropertiesCallback capeCallback = PlayerAnimationState::allStack;
    public ModelPropertiesCallback bodyCallback = PlayerAnimationState::allStack;

    public static void allStack(ModelPart part, CoreGeoBone bone) {
        ModelPropertiesCallback.pos(part, bone, true);
        ModelPropertiesCallback.rot(part, bone, true);
        ModelPropertiesCallback.scale(part, bone, true);
    }

    public static void scaleStack(ModelPart part, CoreGeoBone bone) {
        ModelPropertiesCallback.pos(part, bone, false);
        ModelPropertiesCallback.rot(part, bone, false);
        ModelPropertiesCallback.scale(part, bone, true);
    }

    public void legStack(ModelPart part, CoreGeoBone bone) {
        ModelPropertiesCallback.pos(part, bone, true);
        ModelPropertiesCallback.scale(part, bone, true);
        if (!isMoving()) {
            ModelPropertiesCallback.rot(part, bone, false);
        }
    }

    public PlayerAnimationState(PlayerGeoAnimatable animatable) {
        super(animatable, 0, 0, 0, false);
    }

    /// 请求播放一次攻击动画，由 {@link AddPlayerGeoModelEvent.PlayerAnimationStateHandler} 在渲染时消费
    public void requestAttack() {
        this.attackRequested = true;
        this.attackRequestTick = getAnimatable().player.tickCount;
    }

    /// 消费一次待播放的攻击请求，没有请求时返回 false
    public boolean consumeAttackRequest() {
        if (!attackRequested) return false;
        attackRequested = false;
        return true;
    }

    /// 清空攻击状态。切换武器（动画组）后，上一次的动画进度与未消费的请求都不应残留
    public void resetAttack() {
        this.isAttacking = false;
        this.attackRequested = false;
    }

    public void update(float partialTick) {
        this.partialTick = partialTick;
        this.isMoving = false;
        AbstractClientPlayer player = getAnimatable().player;
        if (attackRequested && player.tickCount - attackRequestTick > ATTACK_REQUEST_TIMEOUT) {
            attackRequested = false;
        }
        Vec3 velocity = player.getDeltaMovement();
        if ((Math.abs(velocity.x) + Math.abs(velocity.z)) * 0.5 > 0) {
            boolean shouldSit = player.isPassenger() && player.getVehicle() != null;
            if (!shouldSit && player.isAlive()) {
                this.limbSwingAmount = Math.min(1, player.walkAnimation.speed(partialTick));
                this.limbSwing = player.walkAnimation.position(partialTick);
                if (player.isBaby()) {
                    this.limbSwing *= 3f;
                }
                if (limbSwingAmount != 0) {
                    this.isMoving = true;
                }
            }
        }
        setData(DataTickets.TICK, (double) player.tickCount + partialTick);
    }

    @Override
    public float getPartialTick() {
        return partialTick;
    }

    @Override
    public boolean isMoving() {
        return isMoving;
    }

    @Override
    public float getLimbSwing() {
        return limbSwing;
    }

    @Override
    public float getLimbSwingAmount() {
        return limbSwingAmount;
    }

    @FunctionalInterface
    public interface ModelPropertiesCallback {
        void update(ModelPart part, CoreGeoBone bone);

        static void pos(ModelPart part, CoreGeoBone bone, boolean stack) {
            if (stack) {
                part.x += bone.getPosX();
                part.y -= bone.getPosY();
                part.z += bone.getPosZ();
            } else {
                PartPose ip = part.getInitialPose();
                part.x = ip.x + bone.getPosX();
                part.y = ip.y - bone.getPosY();
                part.z = ip.z + bone.getPosZ();
            }
        }

        static void rot(ModelPart part, CoreGeoBone bone, boolean stack) {
            if (stack) {
                part.xRot -= bone.getRotX();
                part.yRot -= bone.getRotY();
                part.zRot += bone.getRotZ();
            } else {
                PartPose ip = part.getInitialPose();
                part.xRot = ip.xRot - bone.getRotX();
                part.yRot = ip.yRot - bone.getRotY();
                part.zRot = ip.zRot + bone.getRotZ();
            }
        }

        static void scale(ModelPart part, CoreGeoBone bone, boolean stack) {
            if (stack) {
                part.xScale *= bone.getScaleX();
                part.yScale *= bone.getScaleY();
                part.zScale *= bone.getScaleZ();
            } else {
                part.xScale = bone.getScaleX();
                part.yScale = bone.getScaleY();
                part.zScale = bone.getScaleZ();
            }
        }
    }
}
