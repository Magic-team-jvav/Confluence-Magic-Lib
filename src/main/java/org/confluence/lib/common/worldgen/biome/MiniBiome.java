package org.confluence.lib.common.worldgen.biome;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.confluence.lib.mixed.ILevelChunkSection;
import org.confluence.lib.util.LibUtils;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/// 只读环境标记。相同位置和范围共享方块计数，区块加载或计数变化时失效。
/// 同一位置可命中多个环境，仅 primaryAt 按表现优先级取第一个。
public final class MiniBiome {
    /// 判定窗口的水平半径（方块）。泰拉由屏幕尺寸派生，这里取一个固定值。
    public static final int WINDOW_RADIUS = 64;
    /// 判定窗口的垂直半高（方块）。
    public static final int WINDOW_HALF_HEIGHT = 48;

    private static final List<MiniBiomeType> TYPES = new ObjectArrayList<>();
    /// 每个世界独立且容量有界；同一个 4 格查询位置和范围共用计数，不缓存 NPC provider 的结果。
    private static final Map<LevelAccessor, Map<Window, CachedCounts>> CACHE = Collections.synchronizedMap(new WeakHashMap<>());
    private static final int CACHE_LIMIT = 256;
    private static final int CACHE_LIFETIME = 200;

    private MiniBiome() {
    }

    /// 注册一种迷你群系。建议在模组初始化阶段完成；注册表按 `priority` 升序维护。
    public static void register(MiniBiomeType type) {
        TYPES.add(type);
        TYPES.sort(Comparator.comparingInt(MiniBiomeType::priority));
    }

    /// 已注册的全部迷你群系，按 `priority` 升序。
    public static List<MiniBiomeType> types() {
        return TYPES;
    }

    public static @Nullable MiniBiomeType type(ResourceLocation id) {
        for (MiniBiomeType type : TYPES) {
            if (type.id().equals(id)) return type;
        }
        return null;
    }

    /// 该坐标命中的**全部**标记，按 `priority` 升序（数字小的优先级高）。
    ///
    /// 未启用计数机制或没有注册任何迷你群系时返回空表。
    public static List<Marker> markersAt(LevelAccessor level, BlockPos pos) {
        if (TYPES.isEmpty() || !BlockCounters.isEnabled()) return List.of();
        Query query = new Query(level, pos);
        List<Marker> markers = new ObjectArrayList<>(2);
        for (MiniBiomeType type : TYPES) {
            Marker marker = query.marker(type);
            if (marker != null) markers.add(marker);
        }
        return markers;
    }

    /// 唯一答案：优先级最高（`priority` 最小）的那个标记，无命中返回 `null`。
    public static @Nullable Marker primaryAt(LevelAccessor level, BlockPos pos) {
        Query query = new Query(level, pos);
        for (MiniBiomeType type : TYPES) {
            Marker marker = query.marker(type);
            if (marker != null) return marker;
        }
        return null;
    }

    /// 查询指定环境，不受其他同时命中的环境及其表现优先级影响。
    public static @Nullable Marker markerAt(LevelAccessor level, BlockPos pos, MiniBiomeType type) {
        return new Query(level, pos).marker(type);
    }

    /// 是否处于指定迷你群系内。交错场景下「是否在 X 内」与「是不是 X」是两回事。
    public static boolean isInside(LevelAccessor level, BlockPos pos, ResourceLocation id) {
        MiniBiomeType type = type(id);
        return type != null && type.matches(level, pos);
    }

    /// 窗口内所有计数器的求和（把窗口覆盖到的每个 section 的 {@link BlockCounts} 相加）。
    ///
    /// 未加载完成的服务端区块会被跳过，不创建加载请求或等待加载完成。需要自己缓存的消费方
    /// 可以直接用这个：拿到的数组按 {@link BlockCounters} 的注册顺序索引。
    public static int[] windowCounts(LevelAccessor level, BlockPos pos) {
        return windowCounts(level, pos, WINDOW_RADIUS, WINDOW_HALF_HEIGHT);
    }

    /// 主线程查询；返回共享只读计数。4 格单元边缘裁切，内部整段直接使用总计数。
    public static int[] windowCounts(LevelAccessor level, BlockPos pos, int horizontalRadius, int verticalRadius) {
        Window window = new Window(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2, horizontalRadius, verticalRadius);
        Map<Window, CachedCounts> cache = CACHE.computeIfAbsent(level, ignored -> new LinkedHashMap<>(16, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Window, CachedCounts> entry) {
                return size() > CACHE_LIMIT;
            }
        });
        long tick = level.getLevelData().getGameTime();
        CachedCounts existing = cache.get(window);
        if (existing != null && existing.valid(tick)) return existing.sums;
        int[] sums = new int[BlockCounters.size()];
        List<Dependency> dependencies = new ObjectArrayList<>();
        int minX = (window.x << 2) - horizontalRadius;
        int maxX = (window.x << 2) + horizontalRadius + 3;
        int minZ = (window.z << 2) - horizontalRadius;
        int maxZ = (window.z << 2) + horizontalRadius + 3;
        int minY = (window.y << 2) - verticalRadius;
        int maxY = (window.y << 2) + verticalRadius + 3;
        if (minY < level.getMinBuildHeight()) minY = level.getMinBuildHeight();
        if (maxY >= level.getMaxBuildHeight()) maxY = level.getMaxBuildHeight() - 1;
        for (int chunkX = minX >> 4; chunkX <= maxX >> 4; chunkX++) {
            for (int chunkZ = minZ >> 4; chunkZ <= maxZ >> 4; chunkZ++) {
                ChunkAccess chunk;
                if (level instanceof ServerLevel serverLevel) {
                    chunk = serverLevel.getChunkSource().getChunkNow(chunkX, chunkZ);
                    if (chunk == null) continue;
                } else {
                    if (!LibUtils.hasChunk(level, chunkX, chunkZ)) continue;
                    chunk = level.getChunk(chunkX, chunkZ);
                }
                for (int sy = minY >> 4; sy <= maxY >> 4; sy++) {
                    LevelChunkSection section = chunk.getSection(level.getSectionIndexFromSectionY(sy));
                    BlockCounts counts = ILevelChunkSection.of(section).confluence$getBlockCounts();
                    dependencies.add(new Dependency(counts, counts.revision()));
                    int x0 = minX > (chunkX << 4) ? minX - (chunkX << 4) : 0;
                    int x1 = maxX < (chunkX << 4) + 15 ? maxX - (chunkX << 4) : 15;
                    int z0 = minZ > (chunkZ << 4) ? minZ - (chunkZ << 4) : 0;
                    int z1 = maxZ < (chunkZ << 4) + 15 ? maxZ - (chunkZ << 4) : 15;
                    int y0 = minY > (sy << 4) ? minY - (sy << 4) : 0;
                    int y1 = maxY < (sy << 4) + 15 ? maxY - (sy << 4) : 15;
                    addBox(section, counts, sums, x0, y0, z0, x1, y1, z1);
                }
            }
        }
        cache.put(window, new CachedCounts(sums, dependencies, tick));
        return sums;
    }

    /// 区块到达或卸载会改变窗口的可用范围，不能只依据方块 revision 判断缓存有效。
    public static void invalidate(LevelAccessor level) {
        CACHE.remove(level);
    }

    public static float influence(int count, int min, int max) {
        if (max <= min) return count >= max ? 1.0F : 0.0F;
        if (count <= min) return 0.0F;
        if (count >= max) return 1.0F;
        return (float) (count - min) / (float) (max - min);
    }

    /// 强度的时间平滑，避免表现随计数抖动而瞬变。
    ///
    /// 对应泰拉对蘑菇光强度的处理（每帧按步长缓动，然后 clamp 到 `[0, 1]`）。
    public static float smooth(float current, float target, float stepUp, float stepDown) {
        float next = current < target
                ? Math.min(target, current + stepUp)
                : Math.max(target, current - stepDown);
        return Mth.clamp(next, 0.0F, 1.0F);
    }

    private static void addBox(LevelChunkSection section, BlockCounts counts, int[] sums,
                               int x0, int y0, int z0, int x1, int y1, int z1) {
        if (x0 == 0 && y0 == 0 && z0 == 0 && x1 == 15 && y1 == 15 && z1 == 15) {
            for (int counter = 0; counter < sums.length; counter++)
                sums[counter] += counts.get(counter);
            return;
        }
        counts.prepareCells(section);
        boolean scanUnindexed = false;
        for (int counter = 0; counter < sums.length; counter++) {
            if (counts.get(counter) == 0) continue;
            if (!BlockCounters.isSpatial(counter)) {
                scanUnindexed = true;
                continue;
            }
            for (int y = y0 >> 2; y <= y1 >> 2; y++) {
                for (int z = z0 >> 2; z <= z1 >> 2; z++) {
                    for (int x = x0 >> 2; x <= x1 >> 2; x++) {
                        sums[counter] += counts.cell(counter, x, y, z);
                    }
                }
            }
        }
        // 未声明空间索引的第三方计数器仍需逐块统计窗口边缘。
        if (!scanUnindexed) return;
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    for (int counter : BlockCounters.matched(section.getBlockState(x, y, z))) {
                        if (!BlockCounters.isSpatial(counter)) {
                            sums[counter] += 1;
                        }
                    }
                }
            }
        }
    }

    /// 一次命中结果。
    ///
    /// @param count     加权计数（窗口求和的结果）
    /// @param threshold 判定阈值（`count >= threshold` 才算命中）
    /// @param max       强度到达 1.0 的计数；等于 `threshold` 时即为布尔化
    /// @param priority  优先级，数字小的优先
    public record Marker(ResourceLocation id, int count, int threshold, int max, int priority) {
        public float influence() {
            return MiniBiome.influence(count, threshold, max);
        }
    }

    /// 主线程单次查询。只在需要时读取群系和默认窗口，不能跨 tick 保存。
    public static class Query {
        private final LevelReader level;
        private final BlockPos pos;
        private @Nullable Holder<Biome> biome;
        private int @Nullable [] defaultCounts;

        public Query(LevelReader level, BlockPos pos) {
            this(level, pos, null);
        }

        public Query(LevelReader level, BlockPos pos, @Nullable Holder<Biome> biome) {
            this.level = level;
            this.pos = pos.immutable();
            this.biome = biome;
        }

        public LevelReader level() {
            return level;
        }

        public BlockPos pos() {
            return pos;
        }

        public Holder<Biome> biome() {
            if (biome == null) {
                this.biome = level.getBiome(pos);
            }
            return biome;
        }

        /// 判断当前查询点是否满足指定环境，允许用大窗口排除不可能达标的情况。
        public boolean is(MiniBiomeType type) {
            return type.matches(type.evaluate(this, true));
        }

        /// 返回指定环境的有效计数。天然命中返回阈值，前置条件失败返回 0。
        public int count(MiniBiomeType type) {
            return type.evaluate(this, false);
        }

        /// 按指定环境的阈值和上限返回 0 到 1 的强度。
        public float influence(MiniBiomeType type) {
            return type.influence(count(type));
        }

        /// 返回指定环境的命中信息，未达标时返回 null。
        public @Nullable Marker marker(MiniBiomeType type) {
            int count = count(type);
            if (!type.matches(count)) return null;
            return new Marker(type.id(), count, type.threshold(), type.max(), type.priority());
        }

        /// 返回共享只读计数。仅在有 LevelAccessor 的统计规则内使用。
        public int[] counts(int horizontal, int vertical) {
            if (!(level instanceof LevelAccessor accessor)) {
                throw new IllegalStateException("Block counts require a level accessor");
            }
            if (horizontal != WINDOW_RADIUS || vertical != WINDOW_HALF_HEIGHT) {
                return windowCounts(accessor, pos, horizontal, vertical);
            }
            if (defaultCounts == null) {
                this.defaultCounts = windowCounts(accessor, pos);
            }
            return defaultCounts;
        }

        int @Nullable [] defaultCounts() {
            return defaultCounts;
        }
    }

    private record Window(int x, int y, int z, int horizontalRadius, int verticalRadius) {}

    private record Dependency(BlockCounts counts, long revision) {}

    private static final class CachedCounts {
        private final int[] sums;
        private final List<Dependency> dependencies;
        private final long createdTick;
        private long checkedTick;

        private CachedCounts(int[] sums, List<Dependency> dependencies, long tick) {
            this.sums = sums;
            this.dependencies = dependencies;
            this.createdTick = tick;
            this.checkedTick = tick;
        }

        private boolean valid(long tick) {
            if (tick == checkedTick) return true;
            if (tick < createdTick || tick - createdTick >= CACHE_LIFETIME) return false;
            for (Dependency dependency : dependencies) {
                if (dependency.counts.revision() != dependency.revision) return false;
            }
            this.checkedTick = tick;
            return true;
        }
    }
}
