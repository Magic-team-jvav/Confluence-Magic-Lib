package org.confluence.lib.api.animation.third_person;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.confluence.lib.ConfluenceMagicLib;
import org.jetbrains.annotations.Nullable;
import org.mesdag.particlestorm.api.geckolib.WithCurrentEntity;
import software.bernie.geckolib.core.animatable.GeoAnimatable;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animatable.instance.InstancedAnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.object.PlayState;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class PlayerGeoAnimatable implements GeoAnimatable {
    private static final String CONTROLLER_NAME = "base_controller";

    public static final List<Runnable> reloadCallbacks = new ArrayList<>();

    public final AbstractClientPlayer player;
    public final PlayerGeoModel model = new PlayerGeoModel();
    public final PlayerAnimationState state = new PlayerAnimationState(this);
    protected final AnimatableInstanceCache cache = new InstancedAnimatableInstanceCache(this);
    protected PlayerModel<AbstractClientPlayer> vanillaModel;

    protected @Nullable AddPlayerGeoModelEvent.Group currentGroup;
    private @Nullable ResourceLocation currentGroupId;

    public PlayerGeoAnimatable(AbstractClientPlayer player) {
        this.player = player;
        reloadCallbacks.add(() -> this.vanillaModel = null);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar registrar) {
        registrar.add(createController());
    }

    private AnimationController<PlayerGeoAnimatable> createController() {
        return new AnimationController<>(this, CONTROLLER_NAME, state -> {
            if (currentGroup != null) {
                return currentGroup.handler().handle(state);
            }
            return PlayState.STOP;
        });
    }

    /// 切换武器时重建控制器，避免上一次的攻击播放进度残留，切回武器后继续播放
    private void resetController() {
        AnimatableManager<PlayerGeoAnimatable> manager = getManager();
        manager.removeController(CONTROLLER_NAME);
        manager.addController(createController());
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public double getTick(Object o) {
        return player.tickCount;
    }

    public AnimatableManager<PlayerGeoAnimatable> getManager() {
        return cache.getManagerForId(player.getId());
    }

    /// 最近一次 {@link #handleAnimations(float)} 解析出的动画组，没有则为 null
    public @Nullable AddPlayerGeoModelEvent.Group getCurrentGroup() {
        return currentGroup;
    }

    public void reset() {
        model.reset(getVanillaModel());
    }

    public void handleAnimations(float partialTick) {
        AddPlayerGeoModelEvent.Group group = null;
        ResourceLocation groupId = null;
        for (var entry : AddPlayerGeoModelEvent.getGroups()) {
            AddPlayerGeoModelEvent.Group candidate = entry.getValue().apply(player);
            if (candidate != null) {
                group = candidate;
                groupId = entry.getKey();
                break;
            }
        }
        if (!Objects.equals(groupId, currentGroupId)) {
            // 动画组（武器）发生切换：清空攻击状态并重建控制器，
            // 否则上一次未播完的攻击会在切回武器后接着播放
            this.currentGroupId = groupId;
            state.resetAttack();
            resetController();
        } else if (group == null) {
            // 没有动画组时收到的攻击请求没有意义，直接丢弃
            state.resetAttack();
        }
        this.currentGroup = group;
        if (group != null) {
            model.getBakedModel(model.getModelResource(this)); // update processor
            state.update(partialTick);
            model.handleAnimations(this, player.getId(), state);
            model.update(state, getVanillaModel());
        }
    }

    public PlayerModel<AbstractClientPlayer> getVanillaModel() {
        if (vanillaModel == null) {
            this.vanillaModel = ((PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player)).getModel();
        }
        return vanillaModel;
    }

    private static class WithParticle extends PlayerGeoAnimatable implements WithCurrentEntity {
        private WithParticle(AbstractClientPlayer player) {
            super(player);
        }

        @Override
        public Entity getCurrentEntity() {
            return player;
        }

        @Override
        public void setCurrentEntity(Entity entity) {
            throw new UnsupportedOperationException();
        }
    }

    private static class Holder {
        private static PlayerGeoAnimatable withParticle(AbstractClientPlayer player) {
            return new WithParticle(player);
        }
    }

    public static PlayerGeoAnimatable choose(AbstractClientPlayer player) {
        if (ConfluenceMagicLib.PARTICLESTORM_LOADED) {
            return Holder.withParticle(player);
        }
        return new PlayerGeoAnimatable(player);
    }
}
