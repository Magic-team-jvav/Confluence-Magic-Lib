package org.confluence.lib.client.handler;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.confluence.lib.client.render.PortalRenderer;
import org.confluence.lib.common.entity.PortalEntity;
import org.joml.Matrix4f;

import java.util.*;

public final class PortalClientManager {
    private static final Map<Integer, PortalRenderer> RENDERERS = new HashMap<>();
    private static final Map<Integer, Integer> DESTINATIONS = new HashMap<>();
    private static ClientLevel lastLevel;

    /// 由 GameRenderer 在主世界渲染结束后调用。只为打开的门创建渲染器；
    /// 一橙一蓝同时打开时互相作为目标门，否则打开的门显示黑色。
    public static void render(DeltaTracker deltaTracker, Matrix4f projectionMatrix, Matrix4f frustumMatrix) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || minecraft.player == null) {
            clear();
            return;
        }
        if (level != lastLevel) {
            clear();
            lastLevel = level;
        }

        List<PortalEntity> portals = new ArrayList<>();
        Map<Integer, PortalEntity> byId = new HashMap<>();
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof PortalEntity portal) {
                portals.add(portal);
                byId.put(portal.getId(), portal);
            }
        }

        Set<Integer> openIds = new HashSet<>();
        for (PortalEntity portal : portals) {
            if (portal.isOpen()) {
                openIds.add(portal.getId());
            }
        }
        RENDERERS.entrySet().removeIf(entry -> {
            if (!openIds.contains(entry.getKey())) {
                entry.getValue().dispose();
                DESTINATIONS.remove(entry.getKey());
                return true;
            }
            return false;
        });

        PortalEntity orange = null;
        PortalEntity blue = null;
        for (PortalEntity portal : portals) {
            if (!portal.isOpen()) {
                continue;
            }
            if (portal.getColor() == PortalEntity.Color.ORANGE && orange == null) {
                orange = portal;
            } else if (portal.getColor() == PortalEntity.Color.BLUE && blue == null) {
                blue = portal;
            }
        }
        boolean paired = orange != null && blue != null;

        for (PortalEntity portal : portals) {
            if (!portal.isOpen()) {
                continue;
            }
            PortalRenderer renderer = RENDERERS.get(portal.getId());
            if (renderer == null) {
                renderer = new PortalRenderer(portal);
                RENDERERS.put(portal.getId(), renderer);
            }

            Integer desiredDestination = null;
            if (paired) {
                if (portal == orange) {
                    desiredDestination = blue.getId();
                } else if (portal == blue) {
                    desiredDestination = orange.getId();
                }
            }
            if (!Objects.equals(DESTINATIONS.get(portal.getId()), desiredDestination)) {
                renderer.setDestinationPortal(desiredDestination == null ? null : byId.get(desiredDestination));
                DESTINATIONS.put(portal.getId(), desiredDestination);
            }
        }

        for (PortalEntity portal : portals) {
            if (portal.isOpen()) {
                PortalRenderer renderer = RENDERERS.get(portal.getId());
                if (renderer != null) {
                    renderer.refreshIfPortalDataChanged();
                    renderer.renderLevel(deltaTracker, projectionMatrix, frustumMatrix);
                }
            }
        }
    }

    private static void clear() {
        for (PortalRenderer renderer : RENDERERS.values()) {
            renderer.dispose();
        }
        RENDERERS.clear();
        DESTINATIONS.clear();
        lastLevel = null;
    }

    /// 主世界 LevelRenderer 的 section 被 setDirty 时，把同样的 dirty 转发给所有传送门的独立 ViewArea。
    public static final class ViewChunkNotifier {
        private static final Set<PortalRenderer> RENDERERS = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

        public static void register(PortalRenderer renderer) {
            RENDERERS.add(renderer);
        }

        public static void markSectionDirty(int sectionX, int sectionY, int sectionZ, boolean reRenderOnMainThread) {
            synchronized (RENDERERS) {
                for (PortalRenderer renderer : RENDERERS) {
                    renderer.markViewAreaSectionDirty(sectionX, sectionY, sectionZ, reRenderOnMainThread);
                }
            }
        }
    }
}
