package org.confluence.lib.client.render;

import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import net.minecraft.Util;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.pattern.BlockInWorld;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.confluence.lib.ConfluenceMagicLib;
import org.confluence.lib.client.handler.PortalClientManager;
import org.confluence.lib.common.entity.PortalEntity;
import org.confluence.lib.mixin.client.CameraAccessor;
import org.confluence.lib.mixin.client.renderer.ViewAreaAccessor;
import org.confluence.lib.mixin.client.renderer.chunk.SectionRenderDispatcherAccessor;
import org.jetbrains.annotations.Nullable;
import org.joml.*;
import org.lwjgl.opengl.GL11;

import java.lang.Math;
import java.lang.Runtime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SortedSet;

public class PortalRenderer {
    private static final int MAX_PORTAL_LAYERS = 5;
    private static final int PORTAL_ELLIPSE_SEGMENTS = 64;
    private static final Set<Integer> PORTAL_GUARD_LOGGED = new HashSet<>();
    private static final Set<Integer> PORTAL_CAMERA_CORRECTED_LOGGED = new HashSet<>();
    private static @Nullable ShaderInstance compositeShader;

    public static void setCompositeShader(ShaderInstance shader) {
        compositeShader = shader;
    }

    private final Minecraft minecraft;
    private final LightTexture lightTexture;
    private final Entity portal;
    private PortalEntity.Color color;
    /// 真正用于渲染门内世界的摄像机：玩家相机经过缓存的门变换得到的虚拟相机。
    /// 门实体本身固定不动，但门内景象要跟着玩家视角旋转。
    private final Camera camera;
    /// 源门本身的坐标系，只用来生成屏幕上的椭圆 mask。
    private final Camera sourcePortalCamera = new Camera();
    /// 目标门的坐标系，只用来缓存门变换。
    private final Camera destinationPortalCamera = new Camera();
    private @Nullable Entity destinationPortal;
    /// 门坐标系和门变换在构造 / setDestinationPortal 时缓存，渲染时不再读实体姿态。
    private @Nullable Vec3 cachedSourcePortalCenter;
    private @Nullable Vec3 cachedDestinationPortalCenter;
    private final Matrix4f renderedView = new Matrix4f();
    private final Matrix4f renderedProjection = new Matrix4f();
    private final Quaternionf renderedRotation = new Quaternionf();
    private final Matrix4f cachedPortalTransform = new Matrix4f();
    private boolean hasPortalTransform;
    private ClientLevel level;
    private @Nullable TextureTarget portalTarget;
    private @Nullable TextureTarget nestedTarget;

    /// 门被移除/替换或切换维度时释放独立渲染资源。不能复用 setLevel(null)：
    /// 那会把全局 EntityRenderDispatcher 的 level 设为 null，影响主世界渲染。
    public void dispose() {
        if (nestedTarget != null) {
            nestedTarget.destroyBuffers();
            this.nestedTarget = null;
        }
        if (this.portalTarget != null) {
            this.portalTarget.destroyBuffers();
            this.portalTarget = null;
        }
        if (this.viewArea != null) {
            this.viewArea.releaseAllBuffers();
            this.viewArea = null;
        }
        if (this.sectionRenderDispatcher != null) {
            this.sectionRenderDispatcher.dispose();
            this.sectionRenderDispatcher = null;
        }
        this.globalBlockEntities.clear();
        this.visibleSections.clear();
        this.destinationPortal = null;
        this.hasPortalTransform = false;
        this.level = null;
    }

    private Frustum cullingFrustum;
    private final Matrix4f skyProjectionMatrix = new Matrix4f();
    private boolean captureFrustum;
    private @Nullable Frustum capturedFrustum;
    private final Vector4f[] frustumPoints = new Vector4f[8];
    private final Vector3d frustumPos = new Vector3d();
    private double xTransparentOld;
    private double yTransparentOld;
    private double zTransparentOld;
    private final Long2ObjectMap<SortedSet<BlockDestructionProgress>> destructionProgress = new Long2ObjectOpenHashMap<>();
    private final ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections = new ObjectArrayList<>(10000);
    private final Set<BlockEntity> globalBlockEntities = Sets.newHashSet();
    private @Nullable ViewArea viewArea;
    private @Nullable SectionRenderDispatcher sectionRenderDispatcher;
    private @Nullable Vec3 renderedEye;
    private long nextRefresh;
    private long lastRateQuery;
    private long refreshInterval;
    private int lastViewDistance = -1;
    private int lastExitSectionX = Integer.MIN_VALUE;
    private int lastExitSectionZ = Integer.MIN_VALUE;

    public PortalRenderer(Entity portal) {
        this.minecraft = Minecraft.getInstance();
        this.lightTexture = minecraft.gameRenderer.lightTexture();
        this.portal = portal;
        this.color = portal instanceof PortalEntity portalEntity ? portalEntity.getColor() : PortalEntity.Color.ORANGE;
        this.camera = new Camera();
        setLevel(minecraft.level);
        cachePortalFrames();
    }

    /// 设置目标门（另一扇门）。两扇门必须在同一个客户端关卡里，
    /// 因为客户端只加载当前维度的 ClientLevel；跨维度需要额外的关卡管理。
    public void setDestinationPortal(@Nullable Entity destinationPortal) {
        this.destinationPortal = destinationPortal;
        // 设置门对时，源门和目标门的朝向、位置都在这一帧快照下来。
        cachePortalFrames();
    }

    public void setLevel(ClientLevel level) {
        this.lastExitSectionX = Integer.MIN_VALUE;
        this.lastExitSectionZ = Integer.MIN_VALUE;
        minecraft.getEntityRenderDispatcher().setLevel(level);
        this.level = level;
        if (level != null) {
            this.allChanged();
        } else {
            if (this.viewArea != null) {
                this.viewArea.releaseAllBuffers();
                this.viewArea = null;
            }

            if (this.sectionRenderDispatcher != null) {
                this.sectionRenderDispatcher.dispose();
            }

            this.sectionRenderDispatcher = null;
            this.globalBlockEntities.clear();
            this.visibleSections.clear();
        }
    }

    /// 只在构造和设置门对时调用。门平面和门内摄像机都在这里按实体当前朝向固定下来。
    private void cachePortalFrames() {
        this.renderedEye = null;
        this.cachedSourcePortalCenter = portalCenter(portal);
        setupPortalFrameCamera(sourcePortalCamera, portal, this.cachedSourcePortalCenter, 0.0F);

        this.hasPortalTransform = false;
        this.cachedDestinationPortalCenter = null;
        Entity destination = this.destinationPortal;
        // 一对门只会存在于同一个维度，不存在跨维度切换，也不需要在这里比较 level。
        if (destination != null) {
            Vec3 destinationCenter = portalCenter(destination);
            this.cachedDestinationPortalCenter = destinationCenter;
            setupPortalFrameCamera(destinationPortalCamera, destination, destinationCenter, 0.0F);
            Matrix4f sourceFrame = portalFrame(portal, sourcePortalCamera, this.cachedSourcePortalCenter);
            Matrix4f destinationFrame = portalFrame(destination, destinationPortalCamera, destinationCenter);
            this.cachedPortalTransform.set(portalTransform(sourceFrame, destinationFrame));
            this.hasPortalTransform = true;
        }
    }

    /// 客户端实体姿态/颜色可能在构造渲染器之后才同步到本地实体。
    /// 只有实际数据变化时才重建缓存，避免每帧重算门变换造成闪烁。
    public void refreshIfPortalDataChanged() {
        if (portal instanceof PortalEntity portalEntity && portalEntity.getColor() != color) {
            color = portalEntity.getColor();
        }
        boolean sourceChanged = !frameMatches(sourcePortalCamera, portal, cachedSourcePortalCenter);
        boolean destinationChanged = destinationPortal != null && !frameMatches(destinationPortalCamera, destinationPortal, cachedDestinationPortalCenter);
        if (sourceChanged || destinationChanged) {
            cachePortalFrames();
        }
    }

    private static boolean frameMatches(Camera frame, Entity entity, @Nullable Vec3 cachedCenter) {
        Vec3 center = portalCenter(entity);
        if (cachedCenter == null || center.distanceToSqr(cachedCenter) > 1.0E-8) {
            return false;
        }
        if (entity instanceof PortalEntity portalEntity) {
            Vec3 normal = portalEntity.getNormal();
            Vec3 up = portalEntity.getUp();
            Vector3f look = frame.getLookVector();
            Vector3f frameUp = frame.getUpVector();
            return look.dot((float) normal.x, (float) normal.y, (float) normal.z) > 0.9999F
                    && frameUp.dot((float) up.x, (float) up.y, (float) up.z) > 0.9999F;
        }
        return Math.abs(frame.getYRot() - entity.getYRot()) < 1.0E-3F
                && Math.abs(frame.getXRot() - entity.getXRot()) < 1.0E-3F;
    }

    /// 把门内的世界渲染到离屏纹理，再用门的椭圆作为模板裁剪合成回主画面。
    ///
    /// @param projectionMatrix 主摄像机使用的投影矩阵
    /// @param frustumMatrix    主摄像机的视角矩阵（只含旋转，位置由主摄像机提供）
    public void renderLevel(DeltaTracker deltaTracker, Matrix4f projectionMatrix, Matrix4f frustumMatrix) {
        if (level == null || minecraft.player == null || minecraft.gameRenderer.isPanoramicMode()) {
            return;
        }
        PortalClientManager.ViewChunkNotifier.register(this);
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(true);
        // 本帧开头已按实体当前姿态重建门坐标系。
        Vec3 sourceCenter = this.cachedSourcePortalCenter;
        if (sourceCenter == null) {
            return;
        }

        // 门完全不在玩家视野里时，不必重新渲染整个世界。
        Camera mainCamera = minecraft.gameRenderer.getMainCamera();
        Frustum mainFrustum = new Frustum(frustumMatrix, projectionMatrix);
        Vec3 mainCameraPos = mainCamera.getPosition();

        // 门只有正面（法线正方向）才渲染门内景象；从背面看时只显示主世界。
        Vector3f sourceNormal = sourcePortalCamera.getLookVector();
        double viewerSide = (mainCameraPos.x - sourceCenter.x) * sourceNormal.x()
                + (mainCameraPos.y - sourceCenter.y) * sourceNormal.y()
                + (mainCameraPos.z - sourceCenter.z) * sourceNormal.z();
        if (viewerSide <= 0.0) {
            return;
        }

        mainFrustum.prepare(mainCameraPos.x(), mainCameraPos.y(), mainCameraPos.z());
        if (!mainFrustum.isVisible(portalBounds(sourceCenter))) {
            return;
        }

        RenderTarget mainTarget = minecraft.getMainRenderTarget();
        ensurePortalTarget(mainTarget);
        TextureTarget target = this.portalTarget;
        if (target == null) {
            return;
        }

        // 相机和投影不变时，门内动画按显示器刷新率更新。视差变化必须在当前帧反映。
        long now = System.nanoTime();
        if (
                hasPortalTransform && now < nextRefresh && mainCameraPos.equals(renderedEye)
                        && renderedRotation.equals(mainCamera.rotation())
                        && renderedView.equals(frustumMatrix) && renderedProjection.equals(projectionMatrix)
        ) {
            composePortal(mainTarget, target, frustumMatrix, projectionMatrix, sourceCenter, mainCameraPos);
            return;
        }
        if (hasPortalTransform) {
            Window screen = new Window(0, 0, target.width, target.height);
            Window window = portalWindow(screen, mainCameraPos, sourceCenter, frustumMatrix, projectionMatrix);
            if (window == null) return;
            prepareViewArea();
            setupVirtualPortalCamera(cachedPortalTransform, mainCamera, partialTick);
            this.renderedEye = null;
            try {
                if (!renderLayer(deltaTracker, projectionMatrix, sourceCenter, partialTick, 0, window)) {
                    return;
                }
            } finally {
                mainTarget.bindWrite(true);
                RenderSystem.setProjectionMatrix(projectionMatrix, VertexSorting.DISTANCE_TO_ORIGIN);
                // 让后面的手部/阶段事件继续使用主摄像机，而不是门摄像机。
                minecraft.getEntityRenderDispatcher().prepare(minecraft.level, mainCamera, minecraft.crosshairPickEntity);
                minecraft.getBlockEntityRenderDispatcher().prepare(minecraft.level, mainCamera, minecraft.hitResult);
            }
            this.renderedEye = mainCameraPos;
            renderedRotation.set(mainCamera.rotation());
            renderedView.set(frustumMatrix);
            renderedProjection.set(projectionMatrix);
            // 查询显示器会调用 GLFW，跨屏时每秒重新获取一次。
            if (lastRateQuery == 0 || now - lastRateQuery >= 1_000_000_000L) {
                int rate = minecraft.getWindow().getRefreshRate();
                this.refreshInterval = rate > 0 ? 1_000_000_000L / rate : 0;
                this.lastRateQuery = now;
            }
            this.nextRefresh = now + refreshInterval;
        }

        composePortal(mainTarget, target, frustumMatrix, projectionMatrix, sourceCenter, mainCameraPos);
    }

    /// 从出口看回入口时继续变换相机。先绘制最深层，相邻层交替读写两个目标。
    private boolean renderLayer(DeltaTracker delta, Matrix4f projection, Vec3 center, float partialTick, int depth, Window window) {
        Vec3 eye = camera.getPosition();
        Quaternionf rotation = new Quaternionf(camera.rotation());
        Matrix4f view = new Matrix4f().rotation(rotation.conjugate(new Quaternionf()));
        Matrix4f clipped = makePortalProjection(projection);
        if (clipped == null) return false;

        boolean nested = false;
        if (
                depth + 1 < MAX_PORTAL_LAYERS && portal instanceof PortalEntity entrance
                        && eye.subtract(center).dot(entrance.getNormal()) > 0
        ) {
            Frustum visible = new Frustum(view, projection);
            visible.prepare(eye.x, eye.y, eye.z);
            Window child = portalWindow(window, eye, center, view, projection);
            if (child != null && visible.isVisible(portalBounds(center))) {
                if (nestedTarget == null) {
                    this.nestedTarget = new TextureTarget(portalTarget.width, portalTarget.height, true, Minecraft.ON_OSX);
                }
                setupVirtualPortalCamera(cachedPortalTransform, camera, partialTick);
                try {
                    nested = renderLayer(delta, projection, center, partialTick, depth + 1, child);
                } finally {
                    setupCameraPose(camera, minecraft.player, eye, rotation, partialTick);
                }
            }
        }
        TextureTarget output = depth % 2 == 0 ? portalTarget : nestedTarget;
        prepareCullFrustum(eye, view, projection, window);
        RenderSystem.setProjectionMatrix(skyProjectionMatrix, VertexSorting.DISTANCE_TO_ORIGIN);
        output.bindWrite(true);
        // 保持整屏纹理的像素坐标，限制清屏、天空、地形和子门合成的写入范围。
        RenderSystem.enableScissor(window.x, window.y, window.width, window.height);
        try {
            renderLevel(delta, false, view, clipped);
            if (nested) {
                TextureTarget input = depth % 2 == 0 ? nestedTarget : portalTarget;
                composePortal(output, input, view, clipped, center, eye);
            }
        } finally {
            RenderSystem.disableScissor();
        }
        return true;
    }

    /// 主渲染器的 section 脏标记要转发到这个门自己的 ViewArea，否则传送门画面不会重建。
    public void markViewAreaSectionDirty(int sectionX, int sectionY, int sectionZ, boolean reRenderOnMainThread) {
        if (this.viewArea == null || this.level == null || this.level != Minecraft.getInstance().level) {
            return;
        }
        this.renderedEye = null;
        this.viewArea.setDirty(sectionX, sectionY, sectionZ, reRenderOnMainThread);
    }

    private static Vec3 portalCenter(Entity portal) {
        if (portal instanceof PortalEntity portalEntity) {
            return portalEntity.position();
        }
        return new Vec3(
                portal.getX(),
                portal.getY() + portal.getBbHeight() * 0.5,
                portal.getZ()
        );
    }

    /// 设置门坐标系。不用 Camera#setup：那会触发 NeoForge 的 ComputeCameraAngles 事件以及
    /// SceneCameraMixin，后者在 entity != player 时会调用 SceneCamera.reset()。
    private void setupPortalFrameCamera(Camera target, Entity entity, Vec3 center, float partialTick) {
        CameraAccessor accessor = (CameraAccessor) target;
        accessor.confluence$setInitialized(true);
        accessor.confluence$setLevel(level);
        accessor.confluence$setEntity(entity);
        accessor.confluence$setDetached(false);
        accessor.confluence$setPartialTickTime(partialTick);
        if (entity instanceof PortalEntity portalEntity) {
            Vec3 normal = portalEntity.getNormal();
            Vec3 up = portalEntity.getUp();
            Vec3 left = up.cross(normal).normalize();
            accessor.confluence$getForwards().set((float) normal.x, (float) normal.y, (float) normal.z);
            accessor.confluence$getUp().set((float) up.x, (float) up.y, (float) up.z);
            accessor.confluence$getLeft().set((float) left.x, (float) left.y, (float) left.z);
            // 相机基向量：局部 -X = left、+Y = up、-Z = normal。
            // 旋转矩阵的列因此是 (-left, up, -normal)。
            Matrix3f basis = new Matrix3f()
                    .setColumn(0, new Vector3f((float) -left.x, (float) -left.y, (float) -left.z))
                    .setColumn(1, new Vector3f((float) up.x, (float) up.y, (float) up.z))
                    .setColumn(2, new Vector3f((float) -normal.x, (float) -normal.y, (float) -normal.z));
            accessor.confluence$getRotation().set(new Quaternionf().setFromNormalized(basis));
            accessor.confluence$setYRot((float) Math.toDegrees(Math.atan2(-normal.x, normal.z)));
            accessor.confluence$setXRot((float) -Math.toDegrees(Math.asin(Mth.clamp((float) normal.y, -1.0F, 1.0F))));
            accessor.confluence$setRoll(0.0F);
        } else {
            // 门的朝向由实体当前的 yRot/xRot 决定；直接读当前值，不用可能不更新的旧朝向字段做插值。
            accessor.confluence$setRotation(entity.getYRot(), entity.getXRot(), 0.0F);
        }
        accessor.confluence$setPosition(center);
    }

    /// 没有目标门时的兼容机位：直接使用缓存的源门坐标系，不经过玩家相机变换。
    private void setupCameraFromCachedFrame(Camera target, Camera frameCamera, Entity frameEntity) {
        CameraAccessor accessor = (CameraAccessor) target;
        accessor.confluence$setInitialized(true);
        accessor.confluence$setLevel(level);
        accessor.confluence$setEntity(frameEntity);
        accessor.confluence$setDetached(false);
        accessor.confluence$setPartialTickTime(0.0F);
        accessor.confluence$setRotation(frameCamera.getYRot(), frameCamera.getXRot(), 0.0F);
        accessor.confluence$setPosition(frameCamera.getPosition());
    }

    /// 门局部坐标系：X = 门相机的左方向，Y = 上方向，Z = 视线方向（法线）。
    /// 相机在局部空间的朝向是 -Z，所以 X×Y = Z，构成右手系。
    /// 注意 JOML 的 mXY 是“第 X 列、第 Y 行”，不是第 X 行、第 Y 列。
    private static Matrix4f portalFrame(Camera frameCamera, Vec3 center) {
        return portalFrame(frameCamera.getLeftVector(), frameCamera.getUpVector(), frameCamera.getLookVector(), center);
    }

    /// 优先直接用门实体的 normal/up 构造坐标系，避免 Camera 帧缓存的向量与实体姿态
    /// 在同步边界上不一致；非同轴门对的轴向必须来自各自实体的当前法线。
    private static Matrix4f portalFrame(Entity portalEntity, Camera fallbackCamera, Vec3 center) {
        if (portalEntity instanceof PortalEntity portal && portal.getNormal().lengthSqr() > 1.0E-6) {
            Vec3 normal = portal.getNormal();
            Vec3 up = portal.getUp();
            Vector3f x = new Vector3f((float) up.x, (float) up.y, (float) up.z)
                    .cross((float) normal.x, (float) normal.y, (float) normal.z)
                    .normalize();
            return portalFrame(x, new Vector3f((float) up.x, (float) up.y, (float) up.z),
                    new Vector3f((float) normal.x, (float) normal.y, (float) normal.z), center);
        }
        return portalFrame(fallbackCamera, center);
    }

    private static Matrix4f portalFrame(Vector3f x, Vector3f y, Vector3f z, Vec3 center) {
        Matrix4f frame = new Matrix4f();
        // 列 0 = X 轴，列 1 = Y 轴，列 2 = Z 轴，列 3 = 门中心。
        frame.m00(x.x()).m01(x.y()).m02(x.z()).m03(0.0F)
                .m10(y.x()).m11(y.y()).m12(y.z()).m13(0.0F)
                .m20(z.x()).m21(z.y()).m22(z.z()).m23(0.0F)
                .m30((float) center.x).m31((float) center.y).m32((float) center.z).m33(1.0F);
        return frame;
    }

    /// 标准传送门变换：M = T_dest * R_y(180°) * T_src^-1。
    /// 玩家相机的位置和朝向每帧经过这个矩阵变换得到门内虚拟相机。
    private static Matrix4f portalTransform(Matrix4f sourceFrame, Matrix4f destinationFrame) {
        Matrix4f portalRotation = new Matrix4f().rotationY((float) Math.PI);
        return new Matrix4f(destinationFrame).mul(portalRotation).mul(new Matrix4f(sourceFrame).invert());
    }

    private Vector3f destinationNormal() {
        if (this.destinationPortal instanceof PortalEntity portalEntity) {
            Vec3 normal = portalEntity.getNormal();
            return new Vector3f((float) normal.x, (float) normal.y, (float) normal.z);
        }
        return new Vector3f(destinationPortalCamera.getLookVector());
    }

    private Vector3f destinationUp() {
        if (this.destinationPortal instanceof PortalEntity portalEntity) {
            Vec3 up = portalEntity.getUp();
            return new Vector3f((float) up.x, (float) up.y, (float) up.z);
        }
        return new Vector3f(destinationPortalCamera.getUpVector());
    }

    private void setupVirtualPortalCamera(Matrix4f portalTransform, Camera playerCamera, float partialTick) {
        Vec3 playerPosition = playerCamera.getPosition();
        Vector4f transformedPosition = new Vector4f(
                (float) playerPosition.x,
                (float) playerPosition.y,
                (float) playerPosition.z,
                1.0F
        );
        portalTransform.transform(transformedPosition);
        Vec3 virtualPosition = new Vec3(transformedPosition.x, transformedPosition.y, transformedPosition.z);

        // 门内相机同时继承玩家相机的位置和朝向，只是整体经过传送门矩阵变换；
        // 这样玩家转动视角时门内画面会跟着转，位置移动产生正确视差。
        Quaternionf portalRotation = new Quaternionf().setFromUnnormalized(portalTransform);
        Quaternionf virtualRotation = new Quaternionf(portalRotation).mul(playerCamera.rotation());

        // 标准门变换应把相机放到目标门背面。实体同步/缓存边界上如果仍算到正面，
        // 位置和朝向必须一起绕目标门 up 轴翻转 180°，否则会继续看向目标门背面。
        Vec3 destinationCenter = this.cachedDestinationPortalCenter;
        Vector3f destNormal = destinationNormal();
        boolean positionCorrected = false;
        if (destinationCenter != null) {
            double side = (virtualPosition.x - destinationCenter.x) * destNormal.x()
                    + (virtualPosition.y - destinationCenter.y) * destNormal.y()
                    + (virtualPosition.z - destinationCenter.z) * destNormal.z();
            if (side > 0.0) {
                Vector3f up = destinationUp();
                if (up.lengthSquared() < 1.0E-6F) {
                    up.set(0.0F, 1.0F, 0.0F);
                }
                up.normalize();
                Vector3f offset = new Vector3f(
                        (float) (virtualPosition.x - destinationCenter.x),
                        (float) (virtualPosition.y - destinationCenter.y),
                        (float) (virtualPosition.z - destinationCenter.z)
                );
                Quaternionf halfTurn = new Quaternionf().rotationAxis((float) Math.PI, up);
                offset.rotate(halfTurn);
                virtualPosition = new Vec3(
                        destinationCenter.x + offset.x,
                        destinationCenter.y + offset.y,
                        destinationCenter.z + offset.z
                );
                virtualRotation = halfTurn.mul(virtualRotation);
                positionCorrected = true;
            }
        }

        if (positionCorrected && PORTAL_CAMERA_CORRECTED_LOGGED.add(portal.getId() * 2 + color.ordinal())) {
            ConfluenceMagicLib.LOGGER.warn(
                    "Portal virtual camera corrected: color={}, positionCorrected={}, orientationCorrected={}, destNormal={}",
                    color, true, true, destNormal
            );
        }

        setupCameraPose(camera, minecraft.player, virtualPosition, virtualRotation, partialTick);
    }

    /// Portal 式近裁剪：目标门虚拟相机仍在门背面，只把目标门平面当作近裁剪面。
    /// 这样门贴所在的方块/墙不会被渲染，门内只显示目标门法线方向那一侧。
    /// 标准透视投影的第三行替换为“门平面”，x/y 和透视除法不变。
    /// 缺少出口或没有有效裁剪体时返回 null，跳过本次门内渲染，避免显示未裁剪的墙体。
    private @Nullable Matrix4f makePortalProjection(Matrix4f projection) {
        Vec3 portalCenter = this.cachedDestinationPortalCenter;
        if (portalCenter == null) {
            return null;
        }
        Vec3 cameraPos = camera.getPosition();
        // 门贴浮在方块外侧，直接用门贴裁剪会切掉站在地板上的玩家鞋底。
        Vec3 surface = destinationPortal instanceof PortalEntity exit ? exit.getSurfaceCenter() : portalCenter;
        Vector3f normal = destinationNormal().normalize();
        double planeD = cameraPos.subtract(surface).dot(new Vec3(normal));
        Vector3f normalView = normal.rotate(camera.rotation().conjugate(new Quaternionf()));
        if (planeD >= 0.0) {
            if (PORTAL_GUARD_LOGGED.add(portal.getId() * 2 + color.ordinal())) {
                Vec3 entityNormal = destinationPortal instanceof PortalEntity portalEntity ? portalEntity.getNormal() : null;
                ConfluenceMagicLib.LOGGER.warn(
                        "Portal projection guard: color={}, planeD={}, cameraPos={}, destCenter={}, frameNormal={}, entityNormal={}",
                        color, planeD, cameraPos, portalCenter, destinationPortalCamera.getLookVector(), entityNormal
                );
            }
            return null;
        }

        return obliqueProjection(projection, new Vector4d(normalView.x, normalView.y, normalView.z, planeD));
    }

    /// 相机空间的门平面朝向出口，保留正半空间。逆转置后在原视锥远面选取离门最远的角点。
    private static @Nullable Matrix4f obliqueProjection(Matrix4f projection, Vector4d plane) {
        Vector4d clip = new Matrix4d(projection).invert().transpose().transform(new Vector4d(plane));
        double extent = Math.abs(clip.x) + Math.abs(clip.y) + clip.z + clip.w;
        // 远面最远的角点也在门背面时，视锥内没有可见的出口区域。
        if (extent <= 0.0) {
            return null;
        }

        // 令门平面映射到 z = -w，最远角点映射到 z = w，仅替换投影矩阵第三行。
        double k = 2.0 / extent;
        Matrix4f result = new Matrix4f(projection);
        result.m02((float) (k * plane.x - projection.m03()));
        result.m12((float) (k * plane.y - projection.m13()));
        result.m22((float) (k * plane.z - projection.m23()));
        result.m32((float) (k * plane.w - projection.m33()));
        return result;
    }

    private void setupCameraPose(Camera target, Entity cameraEntity, Vec3 position, Quaternionf rotation, float partialTick) {
        CameraAccessor accessor = (CameraAccessor) target;
        accessor.confluence$setInitialized(true);
        accessor.confluence$setLevel(level);
        accessor.confluence$setEntity(cameraEntity);
        // 虚拟视角与玩家眼睛分离，允许第一人称玩家在门内看到自身。
        accessor.confluence$setDetached(true);
        accessor.confluence$setPartialTickTime(partialTick);
        accessor.confluence$setPosition(position);

        accessor.confluence$getRotation().set(rotation);
        accessor.confluence$getForwards().set(0.0F, 0.0F, -1.0F).rotate(rotation);
        accessor.confluence$getUp().set(0.0F, 1.0F, 0.0F).rotate(rotation);
        accessor.confluence$getLeft().set(-1.0F, 0.0F, 0.0F).rotate(rotation);

        // xRot/yRot 只用于 setupRender 里判断是否刷新 frustum，从实际视线方向反推即可。
        Vector3f forward = accessor.confluence$getForwards();
        accessor.confluence$setYRot((float) Math.toDegrees(Math.atan2(-forward.x(), forward.z())));
        accessor.confluence$setXRot((float) -Math.toDegrees(Math.asin(Mth.clamp(forward.y(), -1.0F, 1.0F))));
        accessor.confluence$setRoll(0.0F);
    }

    /// 投影门面外接矩形，返回与父层可见区域的交集。跨过相机平面时保留父层，避免透视除法翻转。
    private @Nullable Window portalWindow(Window parent, Vec3 eye, Vec3 center, Matrix4f view, Matrix4f projection) {
        Vector3f left = sourcePortalCamera.getLeftVector();
        Vector3f up = sourcePortalCamera.getUpVector();
        Matrix4f transform = new Matrix4f(projection).mul(view);
        Vector4f point = new Vector4f();
        int width = portalTarget.width;
        int height = portalTarget.height;
        int minX = width;
        int minY = height;
        int maxX = 0;
        int maxY = 0;
        for (int corner = 0; corner < 4; corner++) {
            float u = (corner % 2 - 0.5F) * portal.getBbWidth();
            float v = (corner / 2 - 0.5F) * portal.getBbHeight();
            point.set(
                    (float) (center.x - eye.x) + left.x * u + up.x * v,
                    (float) (center.y - eye.y) + left.y * u + up.y * v,
                    (float) (center.z - eye.z) + left.z * u + up.z * v, 1
            );
            transform.transform(point);
            if (point.w <= 0) return parent;
            float x = (point.x / point.w + 1) * width * 0.5F;
            float y = (point.y / point.w + 1) * height * 0.5F;
            minX = Math.min(minX, (int) Math.floor(x));
            minY = Math.min(minY, (int) Math.floor(y));
            maxX = Math.max(maxX, (int) Math.ceil(x));
            maxY = Math.max(maxY, (int) Math.ceil(y));
        }
        return parent.intersect(minX, minY, maxX, maxY);
    }

    private AABB portalBounds(Vec3 center) {
        // mask 必须使用源门自己的坐标系，不能用门内的虚拟相机。
        Vector3f left = sourcePortalCamera.getLeftVector();
        Vector3f up = sourcePortalCamera.getUpVector();
        double halfWidth = portal.getBbWidth() * 0.5;
        double halfHeight = portal.getBbHeight() * 0.5;
        double x = Math.sqrt(Mth.square(halfWidth * left.x()) + Mth.square(halfHeight * up.x()));
        double y = Math.sqrt(Mth.square(halfWidth * left.y()) + Mth.square(halfHeight * up.y()));
        double z = Math.sqrt(Mth.square(halfWidth * left.z()) + Mth.square(halfHeight * up.z()));
        return new AABB(center.x - x, center.y - y, center.z - z, center.x + x, center.y + y, center.z + z).inflate(0.5);
    }

    private void ensurePortalTarget(RenderTarget mainTarget) {
        if (this.portalTarget == null) {
            this.portalTarget = new TextureTarget(mainTarget.width, mainTarget.height, true, Minecraft.ON_OSX);
        } else if (this.portalTarget.width != mainTarget.width || this.portalTarget.height != mainTarget.height) {
            this.renderedEye = null;
            this.portalTarget.resize(mainTarget.width, mainTarget.height, Minecraft.ON_OSX);
            if (nestedTarget != null) {
                nestedTarget.resize(mainTarget.width, mainTarget.height, Minecraft.ON_OSX);
            }
        }
    }

    /// 门的 SectionRenderDispatcher 不能和主 LevelRenderer 共用同一个 SectionBufferBuilderPool：
    /// 两个 dispatcher 并发抢同一个池时，isEmpty() 与 acquire() 之间会竞争，后者拿到 null
    /// 并在 runTask 里 NPE；Sodium 还会把共享池换成永远返回 null 的 NonStoringBuilderPool。
    /// 所以门始终使用自己的池；只在发现当前池仍是主渲染器那个共享池时才重新分配。
    private void ensureUsableSectionBufferPool(SectionRenderDispatcher dispatcher) {
        SectionRenderDispatcherAccessor accessor = (SectionRenderDispatcherAccessor) dispatcher;
        SectionBufferBuilderPool currentPool = accessor.confluence$getBufferPool();
        if (currentPool != this.minecraft.renderBuffers().sectionBufferPool()) {
            return;
        }
        int size = Math.max(1, Math.min(Runtime.getRuntime().availableProcessors(), 2));
        accessor.confluence$setBufferPool(SectionBufferBuilderPool.allocate(size));
    }

    private void composePortal(RenderTarget mainTarget, TextureTarget target, Matrix4f frustumMatrix, Matrix4f projectionMatrix, Vec3 center, Vec3 eye) {
        if (target == null || compositeShader == null) {
            return;
        }

        mainTarget.bindWrite(true);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        // 门通常贴在墙/方块表面上，和共面几何做深度测试会 z-fighting（表现为门面疯狂闪烁）。
        // 给门几何一点朝相机的深度偏移，让它稳定地压在共面表面前面。
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(-1.0F, -1.0F);
        // 保留主画面的 alpha，和原来的 blit 行为一致。
        RenderSystem.colorMask(true, true, true, false);
        try {
            drawPortalEllipse(target, frustumMatrix, projectionMatrix, center, eye);
        } finally {
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            RenderSystem.disablePolygonOffset();
        }
    }

    private void drawPortalEllipse(TextureTarget target, Matrix4f frustumMatrix, Matrix4f projectionMatrix, Vec3 center, Vec3 mainCameraPos) {
        // 椭圆属于源门，不能用门内虚拟相机的坐标系。
        Vector3f left = sourcePortalCamera.getLeftVector();
        Vector3f up = sourcePortalCamera.getUpVector();
        double halfWidth = portal.getBbWidth() * 0.5;
        double halfHeight = portal.getBbHeight() * 0.5;
        double cx = center.x - mainCameraPos.x;
        double cy = center.y - mainCameraPos.y;
        double cz = center.z - mainCameraPos.z;

        RenderSystem.setProjectionMatrix(projectionMatrix, VertexSorting.DISTANCE_TO_ORIGIN);
        Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix();
        modelViewStack.mul(frustumMatrix);
        RenderSystem.applyModelViewMatrix();

        ShaderInstance shader = compositeShader;
        shader.setSampler("PortalSampler", target.getColorTextureId());
        Uniform colorUniform = shader.getUniform("PortalColor");
        if (colorUniform != null) {
            colorUniform.set(color.red(), color.green(), color.blue());
        }
        Uniform unpairedUniform = shader.getUniform("PortalUnpaired");
        if (unpairedUniform != null) {
            unpairedUniform.set(hasPortalTransform ? 0.0F : 1.0F);
        }
        RenderSystem.setShader(() -> shader);

        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder builder = tesselator.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        for (int i = 0; i < PORTAL_ELLIPSE_SEGMENTS; i++) {
            double angle0 = Math.PI * 2.0 * i / PORTAL_ELLIPSE_SEGMENTS;
            double angle1 = Math.PI * 2.0 * (i + 1) / PORTAL_ELLIPSE_SEGMENTS;
            addMaskVertex(builder, cx, cy, cz, 0.0F);
            addMaskEllipseVertex(builder, cx, cy, cz, left, up, halfWidth, halfHeight, angle0);
            addMaskEllipseVertex(builder, cx, cy, cz, left, up, halfWidth, halfHeight, angle1);
        }

        BufferUploader.drawWithShader(builder.buildOrThrow());
        modelViewStack.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }

    private static void addMaskEllipseVertex(
            BufferBuilder builder,
            double cx,
            double cy,
            double cz,
            Vector3f left,
            Vector3f up,
            double halfWidth,
            double halfHeight,
            double angle
    ) {
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double horizontal = halfWidth * cos;
        double vertical = halfHeight * sin;
        addMaskVertex(
                builder,
                cx + left.x() * horizontal + up.x() * vertical,
                cy + left.y() * horizontal + up.y() * vertical,
                cz + left.z() * horizontal + up.z() * vertical,
                1.0F
        );
    }

    private static void addMaskVertex(BufferBuilder builder, double x, double y, double z, float radius) {
        builder.addVertex((float) x, (float) y, (float) z).setUv(radius, 0.0F);
    }

    public void renderLevel(
            DeltaTracker deltaTracker,
            boolean renderBlockOutline,
            Matrix4f frustumMatrix,
            Matrix4f projectionMatrix
    ) {
        BlockEntityRenderDispatcher blockEntityRenderDispatcher = minecraft.getBlockEntityRenderDispatcher();
        EntityRenderDispatcher entityRenderDispatcher = minecraft.getEntityRenderDispatcher();

        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
        RenderSystem.setShaderGameTime(level.getGameTime(), partialTick);
        blockEntityRenderDispatcher.prepare(level, camera, minecraft.hitResult);
        entityRenderDispatcher.prepare(level, camera, minecraft.crosshairPickEntity);
//        ProfilerFiller profiler = level.getProfiler();
//        profiler.popPush("light_update_queue");
        level.pollLightUpdates();
//        profiler.popPush("light_updates");
        level.getChunkSource().getLightEngine().runLightUpdates();
        Vec3 cameraPos = camera.getPosition();
        double camX = cameraPos.x();
        double camY = cameraPos.y();
        double camZ = cameraPos.z();
//        profiler.popPush("culling");
        boolean hasCapturedFrustum = capturedFrustum != null;
        Frustum frustum;
        if (hasCapturedFrustum) {
            frustum = capturedFrustum;
            frustum.prepare(frustumPos.x, frustumPos.y, frustumPos.z);
        } else {
            frustum = cullingFrustum;
        }

//        profiler.popPush("captureFrustum");
        if (captureFrustum) {
            captureFrustum(frustumMatrix, projectionMatrix, camX, camY, camZ, hasCapturedFrustum ? new Frustum(frustumMatrix, projectionMatrix) : frustum);
            captureFrustum = false;
        }

//        profiler.popPush("clear");
        FogRenderer.setupColor(camera, partialTick, level, minecraft.options.getEffectiveRenderDistance(), minecraft.gameRenderer.getDarkenWorldAmount(partialTick));
        FogRenderer.levelFogColor();
        RenderSystem.clear(16640, Minecraft.ON_OSX);
        float renderDistance = minecraft.gameRenderer.getRenderDistance();
        boolean isFoggy = level.effects().isFoggyAt(Mth.floor(camX), Mth.floor(camY)) || minecraft.gui.getBossOverlay().shouldCreateWorldFog();
        FogRenderer.setupFog(camera, FogRenderer.FogMode.FOG_SKY, renderDistance, isFoggy, partialTick);

//        profiler.popPush("sky");
        RenderSystem.setShader(GameRenderer::getPositionShader);
        minecraft.levelRenderer.renderSky(frustumMatrix, skyProjectionMatrix, partialTick, camera, isFoggy, () -> FogRenderer.setupFog(camera, FogRenderer.FogMode.FOG_SKY, renderDistance, isFoggy, partialTick));
        RenderSystem.setProjectionMatrix(projectionMatrix, VertexSorting.DISTANCE_TO_ORIGIN);
//        net.neoforged.neoforge.client.ClientHooks.dispatchRenderStage(net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_SKY, self, null, frustumMatrix, projectionMatrix, ticks, camera, frustum);
//        profiler.popPush("fog");
        FogRenderer.setupFog(camera, FogRenderer.FogMode.FOG_TERRAIN, Math.max(renderDistance, 32.0F), isFoggy, partialTick);

//        profiler.popPush("terrain_setup");
        sectionRenderDispatcher.setCamera(camera.getPosition());
        rebuildPortalVisibleSections(frustum);
//        profiler.popPush("compile_sections");
        compileSections();
//        profiler.popPush("terrain");
        renderSectionLayer(RenderType.solid(), camX, camY, camZ, frustumMatrix, projectionMatrix);
        minecraft.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).setBlurMipmap(false, minecraft.options.mipmapLevels().get() > 0); // Neo: fix flickering leaves when mods mess up the blurMipmap settings
        renderSectionLayer(RenderType.cutoutMipped(), camX, camY, camZ, frustumMatrix, projectionMatrix);
        minecraft.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).restoreLastBlurMipmap();
        renderSectionLayer(RenderType.cutout(), camX, camY, camZ, frustumMatrix, projectionMatrix);
        if (level.effects().constantAmbientLight()) {
            Lighting.setupNetherLevel();
        } else {
            Lighting.setupLevel();
        }

//        profiler.popPush("entities");
//        if (itemEntityTarget != null) {
//            itemEntityTarget.clear(Minecraft.ON_OSX);
//            itemEntityTarget.copyDepthFrom(minecraft.getMainRenderTarget());
//            minecraft.getMainRenderTarget().bindWrite(false);
//        }

//        if (weatherTarget != null) {
//            weatherTarget.clear(Minecraft.ON_OSX);
//        }

//        if (shouldShowEntityOutlines()) {
//            entityTarget.clear(Minecraft.ON_OSX);
//            minecraft.getMainRenderTarget().bindWrite(false);
//        }

        Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix();
        modelViewStack.mul(frustumMatrix);
        RenderSystem.applyModelViewMatrix();
//        boolean showEntityOutlines = false;
        PoseStack poseStack = new PoseStack();
        MultiBufferSource.BufferSource bufferSource = minecraft.renderBuffers().bufferSource();

        for (Entity entity : level.entitiesForRendering()) {
            if (entityRenderDispatcher.shouldRender(entity, frustum, camX, camY, camZ) || entity.hasIndirectPassenger(minecraft.player)) {
                BlockPos entityPos = entity.blockPosition();
                if ((level.isOutsideBuildHeight(entityPos.getY()) || isSectionCompiled(entityPos)) &&
                        (entity != camera.getEntity() || camera.isDetached() || camera.getEntity() instanceof LivingEntity living && living.isSleeping()) &&
                        (!(entity instanceof LocalPlayer) || camera.getEntity() == entity || (entity == minecraft.player && !minecraft.player.isSpectator()))
                ) { // Neo: render local player entity when it is not the camera entity
                    if (entity.tickCount == 0) {
                        entity.xOld = entity.getX();
                        entity.yOld = entity.getY();
                        entity.zOld = entity.getZ();
                    }

//                    MultiBufferSource multibuffersource;
//                    if (shouldShowEntityOutlines() && minecraft.shouldEntityAppearGlowing(entity)) {
//                        showEntityOutlines = true;
//                        OutlineBufferSource outlinebuffersource = minecraft.renderBuffers().outlineBufferSource();
//                        multibuffersource = outlinebuffersource;
//                        int i = entity.getTeamColor();
//                        outlinebuffersource.setColor(FastColor.ARGB32.red(i), FastColor.ARGB32.green(i), FastColor.ARGB32.blue(i), 255);
//                    } else {
//                        if (shouldShowEntityOutlines() && entity.hasCustomOutlineRendering(minecraft.player)) { // FORGE: allow custom outline rendering
//                            showEntityOutlines = true;
//                        }
//                        multibuffersource = bufferSource;
//                    }

//                    float f2 = deltaTracker.getGameTimeDeltaPartialTick(false);
                    renderEntity(entity, camX, camY, camZ, /*f2*/partialTick, poseStack, /*multibuffersource*/ bufferSource);
                }
            }
        }

        bufferSource.endLastBatch();
        checkPoseStack(poseStack);
        bufferSource.endBatch(RenderType.entitySolid(TextureAtlas.LOCATION_BLOCKS));
        bufferSource.endBatch(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        bufferSource.endBatch(RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS));
        bufferSource.endBatch(RenderType.entitySmoothCutout(TextureAtlas.LOCATION_BLOCKS));
//        net.neoforged.neoforge.client.ClientHooks.dispatchRenderStage(net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_ENTITIES, self, poseStack, frustumMatrix, projectionMatrix, ticks, camera, frustum);
//        profiler.popPush("blockentities");

        for (SectionRenderDispatcher.RenderSection section : visibleSections) {
            List<BlockEntity> entities = section.getCompiled().getRenderableBlockEntities();
            if (!entities.isEmpty()) {
                for (BlockEntity entity : entities) {
                    if (!net.neoforged.neoforge.client.ClientHooks.isBlockEntityRendererVisible(blockEntityRenderDispatcher, entity, frustum))
                        continue;
                    BlockPos pos = entity.getBlockPos();
                    MultiBufferSource localBufferSource = bufferSource;
                    poseStack.pushPose();
                    poseStack.translate((double) pos.getX() - camX, (double) pos.getY() - camY, (double) pos.getZ() - camZ);
                    SortedSet<BlockDestructionProgress> progresses = destructionProgress.get(pos.asLong());
                    if (progresses != null && !progresses.isEmpty()) {
                        int progress = progresses.last().getProgress();
                        if (progress >= 0) {
                            PoseStack.Pose posestack$pose = poseStack.last();
                            VertexConsumer consumer = new SheetedDecalTextureGenerator(
                                    minecraft.renderBuffers().crumblingBufferSource().getBuffer(ModelBakery.DESTROY_TYPES.get(progress)), posestack$pose, 1.0F
                            );
                            localBufferSource = type -> {
                                VertexConsumer localConsumer = bufferSource.getBuffer(type);
                                return type.affectsCrumbling() ? VertexMultiConsumer.create(consumer, localConsumer) : localConsumer;
                            };
                        }
                    }
//                    if (shouldShowEntityOutlines() && entity.hasCustomOutlineRendering(minecraft.player)) { // Neo: allow custom outline rendering
//                        showEntityOutlines = true;
//                    }

                    blockEntityRenderDispatcher.render(entity, partialTick, poseStack, localBufferSource);
                    poseStack.popPose();
                }
            }
        }

        synchronized (globalBlockEntities) {
            for (BlockEntity entity : globalBlockEntities) {
                if (!net.neoforged.neoforge.client.ClientHooks.isBlockEntityRendererVisible(blockEntityRenderDispatcher, entity, frustum))
                    continue;
                BlockPos pos = entity.getBlockPos();
                poseStack.pushPose();
                poseStack.translate((double) pos.getX() - camX, (double) pos.getY() - camY, (double) pos.getZ() - camZ);
//                if (shouldShowEntityOutlines() && entity.hasCustomOutlineRendering(minecraft.player)) { // Neo: allow custom outline rendering
//                    showEntityOutlines = true;
//                }
                blockEntityRenderDispatcher.render(entity, partialTick, poseStack, bufferSource);
                poseStack.popPose();
            }
        }

        checkPoseStack(poseStack);
        bufferSource.endBatch(RenderType.solid());
        bufferSource.endBatch(RenderType.endPortal());
        bufferSource.endBatch(RenderType.endGateway());
        bufferSource.endBatch(Sheets.solidBlockSheet());
        bufferSource.endBatch(Sheets.cutoutBlockSheet());
        bufferSource.endBatch(Sheets.bedSheet());
        bufferSource.endBatch(Sheets.shulkerBoxSheet());
        bufferSource.endBatch(Sheets.signSheet());
        bufferSource.endBatch(Sheets.hangingSignSheet());
        bufferSource.endBatch(Sheets.chestSheet());
        minecraft.renderBuffers().outlineBufferSource().endOutlineBatch();
        // Neo: handle outline effect requests outside glowing entities
//        if (outlineEffectRequested) {
//            showEntityOutlines |= shouldShowEntityOutlines();
//            outlineEffectRequested = false;
//        }
//        if (showEntityOutlines) {
//            entityEffect.process(deltaTracker.getGameTimeDeltaTicks());
//            minecraft.getMainRenderTarget().bindWrite(false);
//        }

//        net.neoforged.neoforge.client.ClientHooks.dispatchRenderStage(net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES, self, poseStack, frustumMatrix, projectionMatrix, ticks, camera, frustum);
//        profiler.popPush("destroyProgress");

        for (Long2ObjectMap.Entry<SortedSet<BlockDestructionProgress>> entry : destructionProgress.long2ObjectEntrySet()) {
            BlockPos pos = BlockPos.of(entry.getLongKey());
            double dx = pos.getX() - camX;
            double dy = pos.getY() - camY;
            double dz = pos.getZ() - camZ;
            if (Mth.lengthSquared(dx, dy, dz) > 1024.0) continue;
            SortedSet<BlockDestructionProgress> progresses = entry.getValue();
            if (progresses != null && !progresses.isEmpty()) {
                int progress = progresses.last().getProgress();
                poseStack.pushPose();
                poseStack.translate(dx, dy, dz);
                VertexConsumer consumer = new SheetedDecalTextureGenerator(
                        minecraft.renderBuffers().crumblingBufferSource().getBuffer(ModelBakery.DESTROY_TYPES.get(progress)),
                        poseStack.last(), 1.0F
                );
                net.neoforged.neoforge.client.model.data.ModelData modelData = level.getModelData(pos);
                minecraft.getBlockRenderer().renderBreakingTexture(level.getBlockState(pos), pos, level, poseStack, consumer, modelData);
                poseStack.popPose();
            }
        }

        checkPoseStack(poseStack);
        HitResult hitResult = minecraft.hitResult;
        if (renderBlockOutline && hitResult != null && hitResult.getType() == HitResult.Type.BLOCK) {
//            profiler.popPush("outline");
            BlockPos pos = ((BlockHitResult) hitResult).getBlockPos();
            BlockState state = level.getBlockState(pos);
            if (!net.neoforged.neoforge.client.ClientHooks.onDrawHighlight(minecraft.levelRenderer, camera, hitResult, deltaTracker, poseStack, bufferSource))
                if (!state.isAir() && level.getWorldBorder().isWithinBounds(pos)) {
                    VertexConsumer consumer = bufferSource.getBuffer(RenderType.lines());
                    renderHitOutline(poseStack, consumer, camera.getEntity(), camX, camY, camZ, pos, state);
                }
        } else if (hitResult != null && hitResult.getType() == HitResult.Type.ENTITY) {
            net.neoforged.neoforge.client.ClientHooks.onDrawHighlight(minecraft.levelRenderer, camera, hitResult, deltaTracker, poseStack, bufferSource);
        }

//        minecraft.debugRenderer.render(poseStack, bufferSource, camX, camY, camZ);
        bufferSource.endLastBatch();
        bufferSource.endBatch(Sheets.translucentCullBlockSheet());
        bufferSource.endBatch(Sheets.bannerSheet());
        bufferSource.endBatch(Sheets.shieldSheet());
        bufferSource.endBatch(RenderType.armorEntityGlint());
        bufferSource.endBatch(RenderType.glint());
        bufferSource.endBatch(RenderType.glintTranslucent());
        bufferSource.endBatch(RenderType.entityGlint());
        bufferSource.endBatch(RenderType.entityGlintDirect());
        bufferSource.endBatch(RenderType.waterMask());
        minecraft.renderBuffers().crumblingBufferSource().endBatch();
//        if (transparencyChain != null) {
//            bufferSource.endBatch(RenderType.lines());
//            bufferSource.endBatch();
//            translucentTarget.clear(Minecraft.ON_OSX);
//            translucentTarget.copyDepthFrom(minecraft.getMainRenderTarget());
//            profiler.popPush("translucent");
//            renderSectionLayer(RenderType.translucent(), camX, camY, camZ, frustumMatrix, projectionMatrix);
//            profiler.popPush("string");
//            renderSectionLayer(RenderType.tripwire(), camX, camY, camZ, frustumMatrix, projectionMatrix);
//            particlesTarget.clear(Minecraft.ON_OSX);
//            particlesTarget.copyDepthFrom(minecraft.getMainRenderTarget());
//            RenderStateShard.PARTICLES_TARGET.setupRenderState();
//            profiler.popPush("particles");
//            minecraft.particleEngine.render(lightTexture, camera, partialTick, frustum, type -> true);
//            net.neoforged.neoforge.client.ClientHooks.dispatchRenderStage(net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_PARTICLES, self, poseStack, frustumMatrix, projectionMatrix, ticks, camera, frustum);
//            RenderStateShard.PARTICLES_TARGET.clearRenderState();
//        } else {
        // Neo: render solid particles before translucent geometry to match order of chunk render types, fixes solid particles disappearing underwater in Fast/Fancy (MC-161917)
//        profiler.popPush("solid_particles");
        minecraft.particleEngine.render(lightTexture, camera, partialTick, frustum, type -> !type.isTranslucent());
//        profiler.popPush("translucent");
//        if (translucentTarget != null) {
//            translucentTarget.clear(Minecraft.ON_OSX);
//        }

        renderSectionLayer(RenderType.translucent(), camX, camY, camZ, frustumMatrix, projectionMatrix);
        bufferSource.endBatch(RenderType.lines());
        bufferSource.endBatch();
//        profiler.popPush("string");
        renderSectionLayer(RenderType.tripwire(), camX, camY, camZ, frustumMatrix, projectionMatrix);
//        profiler.popPush("particles");
        minecraft.particleEngine.render(lightTexture, camera, partialTick, frustum, ParticleRenderType::isTranslucent); // Neo: only render translucent particles at self stage
//        net.neoforged.neoforge.client.ClientHooks.dispatchRenderStage(net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_PARTICLES, self, poseStack, frustumMatrix, projectionMatrix, ticks, camera, frustum);
//        }

        if (minecraft.options.getCloudsType() != CloudStatus.OFF) {
            minecraft.levelRenderer.renderClouds(poseStack, frustumMatrix, projectionMatrix, partialTick, camX, camY, camZ);
        }

//        if (transparencyChain != null) {
//            RenderStateShard.WEATHER_TARGET.setupRenderState();
//            profiler.popPush("weather");
//            renderSnowAndRain(lightTexture, partialTick, camX, camY, camZ);
//            net.neoforged.neoforge.client.ClientHooks.dispatchRenderStage(net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_WEATHER, self, poseStack, frustumMatrix, projectionMatrix, ticks, camera, frustum);
//            renderWorldBorder(camera);
//            RenderStateShard.WEATHER_TARGET.clearRenderState();
//            transparencyChain.process(deltaTracker.getGameTimeDeltaTicks());
//            minecraft.getMainRenderTarget().bindWrite(false);
//        } else {
//        RenderSystem.depthMask(false);
//        profiler.popPush("weather");
//        renderSnowAndRain(lightTexture, partialTick, camX, camY, camZ);
//        net.neoforged.neoforge.client.ClientHooks.dispatchRenderStage(net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_WEATHER, self, poseStack, frustumMatrix, projectionMatrix, ticks, camera, frustum);
//        renderWorldBorder(camera);
//        RenderSystem.depthMask(true);
//        }

//        renderDebug(poseStack, bufferSource, camera);
        bufferSource.endLastBatch();
        modelViewStack.popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        FogRenderer.setupNoFog();
    }

    public boolean isSectionCompiled(BlockPos pos) {
        SectionRenderDispatcher.RenderSection sectionrenderdispatcher$rendersection = ((ViewAreaAccessor) this.viewArea).callGetRenderSectionAt(pos);
        return sectionrenderdispatcher$rendersection != null
                && sectionrenderdispatcher$rendersection.compiled.get() != SectionRenderDispatcher.CompiledSection.UNCOMPILED;
    }

    private void renderHitOutline(
            PoseStack poseStack,
            VertexConsumer consumer,
            Entity entity,
            double camX,
            double camY,
            double camZ,
            BlockPos pos,
            BlockState state
    ) {
        renderShape(
                poseStack,
                consumer,
                state.getShape(this.level, pos, CollisionContext.of(entity)),
                pos.getX() - camX,
                pos.getY() - camY,
                pos.getZ() - camZ
        );
    }

    private static void renderShape(
            PoseStack poseStack,
            VertexConsumer consumer,
            VoxelShape shape,
            double x,
            double y,
            double z
    ) {
        PoseStack.Pose posestack$pose = poseStack.last();
        shape.forAllEdges((p_323073_, p_323074_, p_323075_, p_323076_, p_323077_, p_323078_) -> {
            float f = (float) (p_323076_ - p_323073_);
            float f1 = (float) (p_323077_ - p_323074_);
            float f2 = (float) (p_323078_ - p_323075_);
            float f3 = Mth.sqrt(f * f + f1 * f1 + f2 * f2);
            f /= f3;
            f1 /= f3;
            f2 /= f3;
            consumer.addVertex(posestack$pose, (float) (p_323073_ + x), (float) (p_323074_ + y), (float) (p_323075_ + z))
                    .setColor(0.0F, 0.0F, 0.0F, 0.4F)
                    .setNormal(posestack$pose, f, f1, f2);
            consumer.addVertex(posestack$pose, (float) (p_323076_ + x), (float) (p_323077_ + y), (float) (p_323078_ + z))
                    .setColor(0.0F, 0.0F, 0.0F, 0.4F)
                    .setNormal(posestack$pose, f, f1, f2);
        });
    }

    private void renderEntity(Entity entity, double camX, double camY, double camZ, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource) {
        double d0 = Mth.lerp(partialTick, entity.xOld, entity.getX());
        double d1 = Mth.lerp(partialTick, entity.yOld, entity.getY());
        double d2 = Mth.lerp(partialTick, entity.zOld, entity.getZ());
        float f = Mth.lerp(partialTick, entity.yRotO, entity.getYRot());
        minecraft.getEntityRenderDispatcher()
                .render(
                        entity,
                        d0 - camX,
                        d1 - camY,
                        d2 - camZ,
                        f,
                        partialTick,
                        poseStack,
                        bufferSource,
                        minecraft.getEntityRenderDispatcher().getPackedLightCoords(entity, partialTick)
                );
    }

    private void compileSections() {
//        this.minecraft.getProfiler().push("populate_sections_to_compile");
        LevelLightEngine levellightengine = this.level.getLightEngine();
        RenderRegionCache renderregioncache = new RenderRegionCache();
        BlockPos blockpos = camera.getBlockPosition();
        List<SectionRenderDispatcher.RenderSection> list = Lists.newArrayList();

        for (SectionRenderDispatcher.RenderSection sectionrenderdispatcher$rendersection : this.visibleSections) {
            if (!sectionrenderdispatcher$rendersection.isDirty()) {
                continue;
            }
            SectionPos sectionpos = SectionPos.of(sectionrenderdispatcher$rendersection.getOrigin());
            if (levellightengine.lightOnInSection(sectionpos)) {
                boolean flag = false;
                if (this.minecraft.options.prioritizeChunkUpdates().get() == PrioritizeChunkUpdates.NEARBY) {
                    BlockPos blockpos1 = sectionrenderdispatcher$rendersection.getOrigin().offset(8, 8, 8);
                    flag = blockpos1.distSqr(blockpos) < 768.0 || sectionrenderdispatcher$rendersection.isDirtyFromPlayer();
                } else if (this.minecraft.options.prioritizeChunkUpdates().get() == PrioritizeChunkUpdates.PLAYER_AFFECTED) {
                    flag = sectionrenderdispatcher$rendersection.isDirtyFromPlayer();
                }

                if (flag) {
//                    this.minecraft.getProfiler().push("build_near_sync");
                    this.sectionRenderDispatcher.rebuildSectionSync(sectionrenderdispatcher$rendersection, renderregioncache);
                    sectionrenderdispatcher$rendersection.setNotDirty();
//                    this.minecraft.getProfiler().pop();
                } else {
                    list.add(sectionrenderdispatcher$rendersection);
                }
            }
        }

//        this.minecraft.getProfiler().popPush("upload");
        this.sectionRenderDispatcher.uploadAllPendingUploads();
//        this.minecraft.getProfiler().popPush("schedule_async_compile");

        for (SectionRenderDispatcher.RenderSection sectionrenderdispatcher$rendersection1 : list) {
            sectionrenderdispatcher$rendersection1.rebuildSectionAsync(this.sectionRenderDispatcher, renderregioncache);
            sectionrenderdispatcher$rendersection1.setNotDirty();
        }

//        this.minecraft.getProfiler().pop();
    }

    private void renderSectionLayer(RenderType renderType, double x, double y, double z, Matrix4f frustumMatrix, Matrix4f projectionMatrix) {
//        RenderSystem.assertOnRenderThread();
        renderType.setupRenderState();
        if (renderType == RenderType.translucent()) {
//            minecraft.getProfiler().push("translucent_sort");
            double d0 = x - xTransparentOld;
            double d1 = y - yTransparentOld;
            double d2 = z - zTransparentOld;
            if (d0 * d0 + d1 * d1 + d2 * d2 > 1.0) {
                int i = SectionPos.posToSectionCoord(x);
                int j = SectionPos.posToSectionCoord(y);
                int k = SectionPos.posToSectionCoord(z);
                boolean flag = i != SectionPos.posToSectionCoord(xTransparentOld)
                        || k != SectionPos.posToSectionCoord(zTransparentOld)
                        || j != SectionPos.posToSectionCoord(yTransparentOld);
                xTransparentOld = x;
                yTransparentOld = y;
                zTransparentOld = z;
                int l = 0;

                for (SectionRenderDispatcher.RenderSection sectionrenderdispatcher$rendersection : visibleSections) {
                    if (l < 15
                            && (flag || sectionrenderdispatcher$rendersection.isAxisAlignedWith(i, j, k))
                            && sectionrenderdispatcher$rendersection.resortTransparency(renderType, this.sectionRenderDispatcher)) {
                        l++;
                    }
                }
            }

//            minecraft.getProfiler().pop();
        }

//        minecraft.getProfiler().push("filterempty");
//        minecraft.getProfiler().popPush(() -> "render_" + renderType);
        boolean flag1 = renderType != RenderType.translucent();
        ObjectListIterator<SectionRenderDispatcher.RenderSection> objectlistiterator = visibleSections
                .listIterator(flag1 ? 0 : visibleSections.size());
        ShaderInstance shaderinstance = RenderSystem.getShader();
        shaderinstance.setDefaultUniforms(VertexFormat.Mode.QUADS, frustumMatrix, projectionMatrix, minecraft.getWindow());
        if (shaderinstance.PROJECTION_MATRIX != null) {
            shaderinstance.PROJECTION_MATRIX.set(projectionMatrix);
        }
        if (shaderinstance.MODEL_VIEW_MATRIX != null) {
            shaderinstance.MODEL_VIEW_MATRIX.set(frustumMatrix);
        }
        shaderinstance.apply();
        Uniform uniform = shaderinstance.CHUNK_OFFSET;

        while (flag1 ? objectlistiterator.hasNext() : objectlistiterator.hasPrevious()) {
            SectionRenderDispatcher.RenderSection sectionrenderdispatcher$rendersection1 = flag1 ? objectlistiterator.next() : objectlistiterator.previous();
            if (!sectionrenderdispatcher$rendersection1.getCompiled().isEmpty(renderType)) {
                VertexBuffer vertexbuffer = sectionrenderdispatcher$rendersection1.getBuffer(renderType);
                BlockPos blockpos = sectionrenderdispatcher$rendersection1.getOrigin();
                if (uniform != null) {
                    uniform.set(
                            (float) ((double) blockpos.getX() - x),
                            (float) ((double) blockpos.getY() - y),
                            (float) ((double) blockpos.getZ() - z)
                    );
                    uniform.upload();
                }

                vertexbuffer.bind();
                vertexbuffer.draw();
            }
        }

        if (uniform != null) {
            uniform.set(0.0F, 0.0F, 0.0F);
        }

        shaderinstance.clear();
        VertexBuffer.unbind();
//        minecraft.getProfiler().pop();
//        net.neoforged.neoforge.client.ClientHooks.dispatchRenderStage(renderType, this, frustumMatrix, projectionMatrix, ticks, minecraft.gameRenderer.getMainCamera(), getFrustum());
        renderType.clearRenderState();
    }

    private void checkPoseStack(PoseStack poseStack) {
        if (!poseStack.clear()) {
            throw new IllegalStateException("Pose stack not empty");
        }
    }

    /// 各层看到的是同一出口外的区块。只有出口跨区块或视距变化才需要重新定位缓冲。
    private void prepareViewArea() {
        if (minecraft.options.getEffectiveRenderDistance() != lastViewDistance) {
            allChanged();
        }
        int x = SectionPos.posToSectionCoord(cachedDestinationPortalCenter.x);
        int z = SectionPos.posToSectionCoord(cachedDestinationPortalCenter.z);
        if (lastExitSectionX != x || lastExitSectionZ != z) {
            this.lastExitSectionX = x;
            this.lastExitSectionZ = z;
            viewArea.repositionCamera(cachedDestinationPortalCenter.x, cachedDestinationPortalCenter.z);
        }
    }

    /// 门内画面使用自己的虚拟相机视锥做 section 可见性判断，不能沿用主渲染器的
    /// section 图和通知（SectionRenderDispatcher 的编译通知会回到主 LevelRenderer）。
    /// 这里直接按门视锥遍历 ViewArea，避免玩家主摄像机的剔除影响门内区块。
    private void rebuildPortalVisibleSections(Frustum frustum) {
        this.visibleSections.clear();
        if (this.viewArea == null) {
            return;
        }
        for (SectionRenderDispatcher.RenderSection section : this.viewArea.sections) {
            if (section != null && frustum.isVisible(section.getBoundingBox())) {
                this.visibleSections.add(section);
            }
        }
    }

    public void allChanged() {
        if (this.level != null) {
//            this.graphicsChanged();
            this.level.clearTintCaches();
            if (this.sectionRenderDispatcher == null) {
                this.sectionRenderDispatcher = new SectionRenderDispatcher(
                        this.level,
                        minecraft.levelRenderer,
                        Util.backgroundExecutor(),
                        minecraft.renderBuffers(),
                        this.minecraft.getBlockRenderer(),
                        this.minecraft.getBlockEntityRenderDispatcher()
                );
            } else {
                this.sectionRenderDispatcher.setLevel(this.level);
            }
            ensureUsableSectionBufferPool(this.sectionRenderDispatcher);

//            this.generateClouds = true;
//            ItemBlockRenderTypes.setFancy(Minecraft.useFancyGraphics());
            this.lastViewDistance = this.minecraft.options.getEffectiveRenderDistance();
            if (this.viewArea != null) {
                this.viewArea.releaseAllBuffers();
            }

            this.sectionRenderDispatcher.blockUntilClear();
            synchronized (this.globalBlockEntities) {
                this.globalBlockEntities.clear();
            }

            this.viewArea = new ViewArea(this.sectionRenderDispatcher, this.level, this.minecraft.options.getEffectiveRenderDistance(), minecraft.levelRenderer);
            this.visibleSections.clear();
            this.lastExitSectionX = Integer.MIN_VALUE;
            this.lastExitSectionZ = Integer.MIN_VALUE;
        }
    }

    private void captureFrustum(Matrix4f viewMatrix, Matrix4f projectionMatrix, double camX, double camY, double camZ, Frustum capturedFrustrum) {
        capturedFrustum = capturedFrustrum;
        Matrix4f localProjectionMatrix = new Matrix4f(projectionMatrix);
        localProjectionMatrix.mul(viewMatrix);
        localProjectionMatrix.invert();
        frustumPos.x = camX;
        frustumPos.y = camY;
        frustumPos.z = camZ;
        frustumPoints[0] = new Vector4f(-1.0F, -1.0F, -1.0F, 1.0F);
        frustumPoints[1] = new Vector4f(1.0F, -1.0F, -1.0F, 1.0F);
        frustumPoints[2] = new Vector4f(1.0F, 1.0F, -1.0F, 1.0F);
        frustumPoints[3] = new Vector4f(-1.0F, 1.0F, -1.0F, 1.0F);
        frustumPoints[4] = new Vector4f(-1.0F, -1.0F, 1.0F, 1.0F);
        frustumPoints[5] = new Vector4f(1.0F, -1.0F, 1.0F, 1.0F);
        frustumPoints[6] = new Vector4f(1.0F, 1.0F, 1.0F, 1.0F);
        frustumPoints[7] = new Vector4f(-1.0F, 1.0F, 1.0F, 1.0F);

        for (int i = 0; i < 8; i++) {
            localProjectionMatrix.transform(frustumPoints[i]);
            frustumPoints[i].div(frustumPoints[i].w());
        }
    }

    private void prepareCullFrustum(Vec3 cameraPos, Matrix4f frustumMatrix, Matrix4f projectionMatrix, Window window) {
        Matrix4f cropped = window.crop(projectionMatrix, portalTarget.width, portalTarget.height);
        cullingFrustum = new Frustum(frustumMatrix, cropped);
        cullingFrustum.prepare(cameraPos.x(), cameraPos.y(), cameraPos.z());
        skyProjectionMatrix.set(projectionMatrix);
    }

    private boolean shouldRenderBlockOutline() {
//        if (!renderBlockOutline) {
//            return false;
//        }
        Entity entity = minecraft.getCameraEntity();
        boolean render = entity instanceof Player && !minecraft.options.hideGui;
        if (render && !((Player) entity).getAbilities().mayBuild) {
            ItemStack stack = ((LivingEntity) entity).getMainHandItem();
            HitResult result = minecraft.hitResult;
            if (result != null && result.getType() == HitResult.Type.BLOCK) {
                BlockPos pos = ((BlockHitResult) result).getBlockPos();
                BlockState state = level.getBlockState(pos);
                if (minecraft.gameMode.getPlayerMode() == GameType.SPECTATOR) {
                    render = state.getMenuProvider(level, pos) != null;
                } else {
                    BlockInWorld blockInWorld = new BlockInWorld(level, pos, false);
                    render = !stack.isEmpty()
                            && (stack.canBreakBlockInAdventureMode(blockInWorld) || stack.canPlaceOnBlockInAdventureMode(blockInWorld));
                }
            }
        }

        return render;
    }

    public void pick(float partialTick) {
        Entity entity = minecraft.getCameraEntity();
        if (entity != null && level != null && minecraft.player != null) {
//            minecraft.getProfiler().push("pick");
            double blockInteractionRange = minecraft.player.blockInteractionRange();
            double entityInteractionRange = minecraft.player.entityInteractionRange();
            HitResult result = pick(entity, blockInteractionRange, entityInteractionRange, partialTick);
            minecraft.hitResult = result;
            minecraft.crosshairPickEntity = result instanceof EntityHitResult entityhitresult ? entityhitresult.getEntity() : null;
//            minecraft.getProfiler().pop();
        }
    }

    private HitResult pick(Entity entity, double blockInteractionRange, double entityInteractionRange, float partialTick) {
        double maxInteractionRange = Math.max(blockInteractionRange, entityInteractionRange);
        double square = Mth.square(maxInteractionRange);
        Vec3 eyePos = entity.getEyePosition(partialTick);
        HitResult result = entity.pick(maxInteractionRange, partialTick, false);
        double distanceToSqr = result.getLocation().distanceToSqr(eyePos);
        if (result.getType() != HitResult.Type.MISS) {
            square = distanceToSqr;
            maxInteractionRange = Math.sqrt(distanceToSqr);
        }

        Vec3 viewVector = entity.getViewVector(partialTick);
        Vec3 targetVector = eyePos.add(viewVector.x * maxInteractionRange, viewVector.y * maxInteractionRange, viewVector.z * maxInteractionRange);
        AABB aabb = entity.getBoundingBox().expandTowards(viewVector.scale(maxInteractionRange)).inflate(1.0);
        EntityHitResult entityhitresult = ProjectileUtil.getEntityHitResult(
                entity, eyePos, targetVector, aabb, e -> !e.isSpectator() && e.isPickable(), square
        );
        return entityhitresult != null && entityhitresult.getLocation().distanceToSqr(eyePos) < distanceToSqr
                ? filterHitResult(entityhitresult, eyePos, entityInteractionRange)
                : filterHitResult(result, eyePos, blockInteractionRange);
    }

    private static HitResult filterHitResult(HitResult result, Vec3 pos, double blockInteractionRange) {
        Vec3 location = result.getLocation();
        if (location.closerThan(pos, blockInteractionRange)) {
            return result;
        }
        Direction direction = Direction.getNearest(location.x - pos.x, location.y - pos.y, location.z - pos.z);
        return BlockHitResult.miss(location, direction, BlockPos.containing(location));
    }

    /// 帧缓冲左下角为原点，单位为物理像素。
    private record Window(int x, int y, int width, int height) {
        private @Nullable Window intersect(int left, int bottom, int right, int top) {
            int x0 = Math.max(x, left);
            int y0 = Math.max(y, bottom);
            int w = Math.min(x + width, right) - x0;
            int h = Math.min(y + height, top) - y0;
            return w > 0 && h > 0 ? new Window(x0, y0, w, h) : null;
        }

        /// 仅用于可见性测试，将窗口映射回完整裁剪空间，保留原投影的深度和透视除法。
        private Matrix4f crop(Matrix4f projection, int screenWidth, int screenHeight) {
            return new Matrix4f().translation(
                    (float) (screenWidth - 2 * x - width) / width,
                    (float) (screenHeight - 2 * y - height) / height, 0
            ).scale((float) screenWidth / width, (float) screenHeight / height, 1).mul(projection);
        }
    }
}
