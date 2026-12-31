package org.confluence.lib.client.event;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RegisterItemDecorationsEvent;
import net.minecraftforge.client.event.RegisterParticleProvidersEvent;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.confluence.lib.ConfluenceMagicLib;
import org.confluence.lib.LibStartupConfig;
import org.confluence.lib.api.animation.third_person.AddPlayerGeoModelEvent;
import org.confluence.lib.api.animation.third_person.PlayerGeoAnimatable;
import org.confluence.lib.client.particle.CrossDustParticle;
import org.confluence.lib.client.render.item.GroupItemExtension;
import org.confluence.lib.common.item.GroupItem;
import org.mesdag.portlib.event.PortEventBusSubscriber;
import org.mesdag.portlib.event.PortEventHandler;
import org.mesdag.portlib.event.PortSubscribeEvent;
import org.mesdag.portlib.event.client.extensions.common.PortRegisterClientExtensionsEvent;
import org.mesdag.portlib.wrapper.PortEnvironment;

import java.util.concurrent.CompletableFuture;

@PortEventBusSubscriber(value = PortEnvironment.CLIENT)
public final class LibClientModEvents {
    @PortSubscribeEvent
    private static void registerParticleProviders(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(ConfluenceMagicLib.CROSS_DUST_PARTICLE.get(), CrossDustParticle.Provider::new);
    }

    @PortSubscribeEvent
    private static void registerClientExtensions(PortRegisterClientExtensionsEvent event) {
        if (LibStartupConfig.itemGroups()) {
            event.registerItem(GroupItemExtension.INSTANCE, GroupItem.getInstance());
        }
    }

    @PortSubscribeEvent
    private static void fmlClientSetup(FMLClientSetupEvent event) {
        if (ConfluenceMagicLib.GECKOLIB_LOADED) {
            event.enqueueWork(() -> PortEventHandler.postEvent(new AddPlayerGeoModelEvent()));
        }
    }

    @PortSubscribeEvent
    private static void registerClientReloadListeners(RegisterClientReloadListenersEvent event) {
        if (ConfluenceMagicLib.GECKOLIB_LOADED) {
            event.registerReloadListener((pb, rm, pp, rp, be, ge) -> CompletableFuture.runAsync(() -> {
                for (Runnable callback : PlayerGeoAnimatable.reloadCallbacks) {
                    callback.run();
                }
            }, ge).thenCompose(pb::wait));
        }
    }

    @PortSubscribeEvent
    public static void registerItemDecorations(RegisterItemDecorationsEvent event) {
        if (LibStartupConfig.itemGroups()) {
            ResourceLocation plus = ConfluenceMagicLib.asResource("plus");
            final ResourceLocation minus = ConfluenceMagicLib.asResource("minus");
            event.register(GroupItem.getInstance(), (guiGraphics, font, stack, xOffset, yOffset) -> {
                GroupItem.Stacks stacks = stack.get(ConfluenceMagicLib.GROUP_STACKS);
                if (stacks != null) {
                    PoseStack pose = guiGraphics.pose();
                    pose.pushPose();
                    pose.translate(xOffset + 9, yOffset + 9, 200);
                    guiGraphics.blitSprite(stacks.isVisible() ? minus : plus, 0, 0, 7, 7);
                    pose.popPose();
                }
                return false;
            });
        }
    }

    @PortSubscribeEvent
    private static void entityRenderers$RegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ConfluenceMagicLib.EMPTY_ENTITY.get(), NoopRenderer::new);
    }
}
