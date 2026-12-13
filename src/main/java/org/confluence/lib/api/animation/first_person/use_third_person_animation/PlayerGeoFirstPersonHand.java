package org.confluence.lib.api.animation.first_person.use_third_person_animation;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import org.confluence.lib.api.animation.third_person.AddPlayerGeoModelEvent;
import org.confluence.lib.api.animation.third_person.ILibAbstractClientPlayer;
import org.confluence.lib.api.animation.third_person.PlayerGeoAnimatable;
import org.confluence.lib.api.animation.third_person.PlayerGeoModel;
import software.bernie.geckolib.core.animatable.model.CoreGeoBone;

import java.util.ArrayList;
import java.util.List;

/// 用第三人称玩家 Geo 动画的烘焙模型骨骼渲染第一人称的手臂与手持物。
///
/// 和第三人称走的是同一套 {@link PlayerGeoAnimatable} / AnimationController：
/// 动画在第一人称下继续推进，手臂、物品骨骼的变换也来自 {@link PlayerGeoModel} 的烘焙结果。
///
/// 渲染位置是**玩家身体的世界空间**，而不是原版第一人称的视图模型：
/// 从相机空间恢复到玩家坐标后，套用与 {@code LivingEntityRenderer}/{@code PlayerRenderer}
/// 相同的实体变换（缩放、身体朝向、{@code scale(-1,-1,1)}、{@code -1.501}），
/// 因此第一人称看到的姿态和第三人称完全一致——待机时手在腰侧，通常要低头才看得到，挥砍时会进入视野。
///
/// 低头时按 {@link FirstPersonHandConfig#armAlpha(float)} 逐渐虚化手臂，避免手臂糊住地面。
public final class PlayerGeoFirstPersonHand {
    private PlayerGeoFirstPersonHand() {}

    /// 在 {@link RenderHandEvent} 中调用，主手和副手都走这里。
    ///
    /// @return true 表示已经接管本次手部渲染，调用方应取消事件
    public static boolean renderHand(RenderHandEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || player.isInvisible() || player.isScoping()) return false;

        boolean mainHand = event.getHand() == InteractionHand.MAIN_HAND;
        PlayerGeoAnimatable animatable = ILibAbstractClientPlayer.of(player).confluence$getAnimatable();
        // 第一人称下 PlayerModel#setupAnim 不会被调用：
        // 先像 setupAnim 的 HEAD 那样复位模型（避免缩放叠加），再推进动画
        animatable.reset();
        animatable.handleAnimations(event.getPartialTick());
        AddPlayerGeoModelEvent.Group group = animatable.getCurrentGroup();
        if (group == null) return false;
        FirstPersonHandConfig config = group.firstPerson();
        if (config == null) return false;
        if (!mainHand && !config.renderOffHand()) return false;

        HumanoidArm arm = mainHand ? player.getMainArm() : player.getMainArm().getOpposite();
        PlayerModel<AbstractClientPlayer> model = animatable.getVanillaModel();
        ModelPart armPart = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        ModelPart sleevePart = arm == HumanoidArm.RIGHT ? model.rightSleeve : model.leftSleeve;
        ItemStack stack = event.getItemStack();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int packedLight = event.getPackedLight();
        float armAlpha = config.armAlpha(player.getViewXRot(event.getPartialTick()));

        poseStack.pushPose();
        applyEntityTransform(poseStack, player, event.getPartialTick());
        if (config.renderArm()) {
            renderArm(poseStack, buffer, packedLight, player, armPart, sleevePart, arm, armAlpha);
        }
        if (config.renderItem()) {
            renderItem(minecraft, player, poseStack, packedLight, animatable, armPart, arm, stack, armAlpha);
        }
        poseStack.popPose();
        return true;
    }

    /// 从第一人称相机空间回到玩家身体，并复刻 LivingEntityRenderer / PlayerRenderer 的实体变换
    private static void applyEntityTransform(PoseStack poseStack, LocalPlayer player, float partialTick) {
        Minecraft minecraft = Minecraft.getInstance();
        Camera camera = minecraft.gameRenderer.getMainCamera();
        Vec3 cameraPos = camera.getPosition();

        // 按 1.20.1 原版 GameRenderer#renderLevel 的视图矩阵来写：
        // 先绕 X 转俯仰，再绕 Y 转 (yaw + 180)，然后把坐标平移到玩家世界位置。
        // camera.rotation() 的约定和这段视图矩阵相反，直接用或取共轭都会让上下/左右反过来。
        poseStack.mulPose(Axis.XP.rotationDegrees(camera.getXRot()));
        poseStack.mulPose(Axis.YP.rotationDegrees(camera.getYRot() + 180.0F));
        double x = Mth.lerp(partialTick, player.xOld, player.getX());
        double y = Mth.lerp(partialTick, player.yOld, player.getY());
        double z = Mth.lerp(partialTick, player.zOld, player.getZ());
        if (player.isCrouching()) {
            y += player.getScale() * -2.0 / 16.0; // PlayerRenderer#getRenderOffset
        }
        poseStack.translate(x - cameraPos.x, y - cameraPos.y, z - cameraPos.z);

        float scale = player.getScale();
        poseStack.scale(scale, scale, scale);
        float bodyRot = Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot);
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - bodyRot));
        poseStack.scale(-1.0F, -1.0F, 1.0F);
        poseStack.scale(0.9375F, 0.9375F, 0.9375F); // PlayerRenderer#scale
        poseStack.translate(0.0F, -1.501F, 0.0F);
    }

    private static void renderArm(PoseStack poseStack, MultiBufferSource buffer, int packedLight, LocalPlayer player, ModelPart armPart, ModelPart sleevePart, HumanoidArm arm, float alpha) {
        ResourceLocation skin = player.getSkinTextureLocation();
        boolean fade = alpha < 1.0F;
        // 半透明时手臂也要用 translucent 渲染类型，原版 entitySolid 不处理顶点 alpha；
        // 用 Cull 版本保持和 entitySolid 一致的单面渲染，避免半透明时内外面互相透出
        RenderType armType = fade ? RenderType.entityTranslucentCull(skin) : RenderType.entitySolid(skin);
        RenderType sleeveType = RenderType.entityTranslucent(skin);
        boolean armVisible = armPart.visible;
        boolean sleeveVisible = sleevePart.visible;
        armPart.visible = true;
        sleevePart.visible = player.isModelPartShown(arm == HumanoidArm.RIGHT ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE);
        try {
            armPart.render(poseStack, buffer.getBuffer(armType), packedLight, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, alpha);
            sleevePart.render(poseStack, buffer.getBuffer(sleeveType), packedLight, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, alpha);
        } finally {
            armPart.visible = armVisible;
            sleevePart.visible = sleeveVisible;
        }
    }

    private static void renderItem(Minecraft minecraft, LocalPlayer player, PoseStack poseStack, int packedLight, PlayerGeoAnimatable animatable, ModelPart armPart, HumanoidArm arm, ItemStack stack, float armAlpha) {
        if (stack.isEmpty()) return;
        CoreGeoBone itemBone = animatable.model.getItem(arm);
        if (itemBone == null) return;
        boolean left = arm == HumanoidArm.LEFT;

        poseStack.pushPose();
        // 与 ItemInHandLayer 一致：先到手掌，再叠加 right_item / left_item 骨骼
        armPart.translateAndRotate(poseStack);
        PlayerGeoModel.applyItemBone(poseStack, itemBone);
        poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
        poseStack.translate((left ? -1.0F : 1.0F) / 16.0F, 0.125F, -0.625F);

        poseStack.pushPose();
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(1, 1, 1, armAlpha);
        MultiBufferSource.BufferSource buffer = minecraft.renderBuffers().bufferSource();
        ItemDisplayContext context = left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        ItemRenderer renderer = minecraft.getItemRenderer();
        BakedModel p_model = ForgeHooksClient.handleCameraTransforms(poseStack, renderer.getModel(stack, player.clientLevel, player, 261213), context, left);
        poseStack.translate(-0.5F, -0.5F, -0.5F);
        if (p_model.isCustomRenderer()) {
            IClientItemExtensions.of(stack).getCustomRenderer().renderByItem(stack, context, poseStack, buffer, packedLight, OverlayTexture.NO_OVERLAY);
            buffer.endBatch();
        } else {
            List<RenderType> renderTypes = new ArrayList<>();
            for (BakedModel model : p_model.getRenderPasses(stack, true)) {
                for (RenderType renderType : model.getRenderTypes(stack, true)) {
                    renderTypes.add(renderType);
                    VertexConsumer consumer = ItemRenderer.getFoilBufferDirect(buffer, renderType, true, stack.hasFoil());
                    renderer.renderModelLists(model, stack, packedLight, OverlayTexture.NO_OVERLAY, poseStack, consumer);
                }
            }
            for (RenderType renderType : renderTypes) {
                buffer.endBatch(renderType);
            }
        }
        poseStack.popPose();
        RenderSystem.setShaderColor(1, 1, 1, 1);

        poseStack.popPose();
    }
}
