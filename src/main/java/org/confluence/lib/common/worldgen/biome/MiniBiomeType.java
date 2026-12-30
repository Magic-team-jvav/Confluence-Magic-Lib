package org.confluence.lib.common.worldgen.biome;

import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiPredicate;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/// 只读环境定义。
///
/// 判定模型见 {@link MiniBiome}：以查询点为中心的一个窗口内的方块计数（泰拉瑞亚 `SceneMetrics`
/// 的做法），达标即命中。每种迷你群系声明自己的窗口、附加条件、阈值与强度上限，
/// 以及由哪些计数器按什么权重累加（权重可以是负数，用来表达抵消，例如向日葵抵消墓碑）。
///
/// 除方块计数外，还可以用 {@link Provider} 接入别的数据来源（例如「小镇」按 region 内的 NPC 数量判定）。
public final class MiniBiomeType {
    private final @Nullable Predicate<Holder<Biome>> natural;
    private final @Nullable IntSupplier dynamicThreshold;
    private final @Nullable ToIntFunction<MiniBiome.Query> score;
    private final ResourceLocation id;
    private final int priority;
    private final int threshold;
    private final int max;
    private final Reference2IntMap<BlockCounters.Counter> contributions;
    private final @Nullable Provider provider;
    private final int horizontalRadius;
    private final int verticalRadius;
    private final String requirement;
    private final BiPredicate<LevelAccessor, BlockPos> condition;

    private MiniBiomeType(Builder builder) {
        this.natural = builder.natural;
        this.dynamicThreshold = builder.dynamicThreshold;
        this.score = builder.score;
        this.id = builder.id;
        this.priority = builder.priority;
        this.threshold = builder.threshold;
        this.max = Math.max(builder.max, builder.threshold);
        this.contributions = new Reference2IntOpenHashMap<>(builder.contributions);
        this.contributions.defaultReturnValue(0);
        this.provider = builder.provider;
        this.horizontalRadius = builder.horizontalRadius;
        this.verticalRadius = builder.verticalRadius;
        this.requirement = builder.requirement;
        this.condition = builder.condition;
    }

    /// 创建指定环境 ID 的构建器，不修改注册表。
    public static Builder builder(ResourceLocation id) {
        return new Builder(id);
    }

    public ResourceLocation id() {
        return id;
    }

    /// 数字小的优先。只在必须给出唯一答案时（{@link MiniBiome#primaryAt}）用来仲裁；
    /// 交错命中的多个迷你群系在 {@link MiniBiome#markersAt} 里都会返回。
    public int priority() {
        return priority;
    }

    public int threshold() {
        return dynamicThreshold == null ? threshold : dynamicThreshold.getAsInt();
    }

    public int max() {
        return dynamicThreshold == null ? max : threshold();
    }

    public int horizontalRadius() {
        return horizontalRadius;
    }

    public int verticalRadius() {
        return verticalRadius;
    }

    public boolean usesBlocks() {
        return provider == null && score == null;
    }

    /// 仅检查实际群系能否直接命中，未声明天然来源时返回 false。
    public boolean matchesBiome(Holder<Biome> biome) {
        return natural != null && natural.test(biome);
    }

    /// 附加条件的翻译键，空字符串表示未提供说明。
    public String requirement() {
        return requirement;
    }

    /// 检查查询点的附加条件，不含天然命中和数量阈值。
    public boolean allows(LevelAccessor level, BlockPos pos) {
        return condition.test(level, pos);
    }

    /// 加权计数。方块来源用窗口求和，{@link Provider} 来源直接问它。
    public int count(LevelAccessor level, BlockPos pos, int @Nullable [] windowCounts) {
        if (provider != null) return provider.count(level, pos);
        if (score != null) {
            return score.applyAsInt(new MiniBiome.Query(level, pos));
        }
        if (windowCounts == null) return 0;
        int total = 0;
        for (Reference2IntMap.Entry<BlockCounters.Counter> entry : contributions.reference2IntEntrySet()) {
            total += entry.getIntValue() * windowCounts[entry.getKey().index()];
        }
        return total;
    }

    /// 有效计数达到当前阈值时返回 true，包含边界值。
    public boolean matches(int count) {
        return count >= threshold();
    }

    /// 强度（渐变）：计数在 `[threshold, max]` 之间的归一化。
    public float influence(int count) {
        return MiniBiome.influence(count, threshold(), max());
    }

    /// 单项查询只计算指定环境，天然群系命中时不访问统计窗口。
    public boolean matches(LevelReader level, BlockPos pos) {
        return new MiniBiome.Query(level, pos).is(this);
    }

    /// 返回有效数量；天然群系直接命中时至少达到阈值，不满足附加条件时返回零。
    public int count(LevelReader level, BlockPos pos) {
        return new MiniBiome.Query(level, pos).count(this);
    }

    /// 返回指定位置的环境强度，范围为 0 到 1，未达标时为 0。
    public float influence(LevelReader level, BlockPos pos) {
        return influence(count(level, pos));
    }

    int evaluate(MiniBiome.Query query, boolean checkOnly) {
        if (matchesBiome(query.biome())) {
            return threshold();
        }
        if (
                !(query.level() instanceof LevelAccessor level) || !BlockCounters.isEnabled()
                        || !allows(level, query.pos())
        ) {
            return 0;
        }
        if (provider != null) {
            return provider.count(level, query.pos());
        }
        if (score != null) return score.applyAsInt(query);
        int[] outer = query.defaultCounts();
        if (
                checkOnly && outer != null && horizontalRadius <= MiniBiome.WINDOW_RADIUS
                        && verticalRadius <= MiniBiome.WINDOW_HALF_HEIGHT && !canReachThreshold(outer)
        ) {
            return 0;
        }
        return count(level, query.pos(), query.counts(horizontalRadius, verticalRadius));
    }

    /// 外围负贡献可能在局部窗口之外，只用正贡献计算上界。
    private boolean canReachThreshold(int[] outer) {
        long upper = 0;
        for (var entry : contributions.reference2IntEntrySet()) {
            if (entry.getIntValue() > 0) {
                upper += (long) outer[entry.getKey().index()] * entry.getIntValue();
            }
        }
        return upper >= threshold();
    }

    /// 非方块来源，例如统计当前位置周围的城镇居民。
    @FunctionalInterface
    public interface Provider {
        int count(LevelAccessor level, BlockPos pos);
    }

    public static final class Builder {
        private final ResourceLocation id;
        private final Reference2IntMap<BlockCounters.Counter> contributions = new Reference2IntOpenHashMap<>();
        private @Nullable Predicate<Holder<Biome>> natural;
        private @Nullable IntSupplier dynamicThreshold;
        private @Nullable ToIntFunction<MiniBiome.Query> score;
        private @Nullable Provider provider;
        private int priority = 1000;
        private int threshold = 1;
        private int max = 1;
        private int horizontalRadius = MiniBiome.WINDOW_RADIUS;
        private int verticalRadius = MiniBiome.WINDOW_HALF_HEIGHT;
        private String requirement = "";
        private BiPredicate<LevelAccessor, BlockPos> condition = (level, pos) -> true;

        private Builder(ResourceLocation id) {
            this.id = id;
        }

        /// 真实群系直接成立，condition 只限制人工环境。
        public Builder biome(Predicate<Holder<Biome>> natural) {
            this.natural = natural;
            return this;
        }

        /// 派生环境可复用同一查询的窗口和其他标记，依赖关系不能成环。
        public Builder score(ToIntFunction<MiniBiome.Query> score) {
            this.score = score;
            return this;
        }

        public Builder threshold(int threshold) {
            return threshold(threshold, threshold);
        }

        /// 每次判定时读取生效阈值，达到阈值即为满强度。
        public Builder threshold(IntSupplier threshold) {
            this.dynamicThreshold = threshold;
            return this;
        }

        public Builder priority(int priority) {
            this.priority = priority;
            return this;
        }

        /// 查询半径，单位方块；局部计数以 4 格单元为精度，范围填写 4 的倍数。
        public Builder window(int horizontalRadius, int verticalRadius) {
            this.horizontalRadius = horizontalRadius;
            this.verticalRadius = verticalRadius;
            return this;
        }

        /// 附加成立条件，例如地下高度或结构条件；不影响其他同时成立的标记。
        public Builder condition(BiPredicate<LevelAccessor, BlockPos> condition) {
            return condition("", condition);
        }

        /// 将条件说明的翻译键与位置判定一起登记，避免命令重复实现判定规则。
        public Builder condition(String requirement, BiPredicate<LevelAccessor, BlockPos> condition) {
            this.requirement = requirement;
            this.condition = condition;
            return this;
        }

        /// @param max 强度达到 1.0 的计数；填 `threshold` 即为布尔化（强度只有 0/1）
        public Builder threshold(int threshold, int max) {
            this.dynamicThreshold = null;
            this.threshold = threshold;
            this.max = max;
            return this;
        }

        /// 加一个正贡献的计数器
        public Builder count(BlockCounters.Counter counter, int weight) {
            counter.spatial();
            contributions.mergeInt(counter, weight, Integer::sum);
            return this;
        }

        /// 加一个抵消项（权重为负），例如向日葵抵消墓碑
        public Builder offset(BlockCounters.Counter counter, int weight) {
            return count(counter, -Math.abs(weight));
        }

        /// 改用非方块来源，此时 {@link #count} 注册的贡献会被忽略
        public Builder provider(Provider provider) {
            this.provider = provider;
            return this;
        }

        /// 校验计数来源，返回供注册和查询复用的只读定义。
        public MiniBiomeType build() {
            if (score != null && (provider != null || !contributions.isEmpty())) {
                throw new IllegalStateException("Conflicting environment sources: " + id);
            }
            if (score == null && provider == null && contributions.isEmpty()) {
                throw new IllegalStateException("Mini biome " + id + " has neither block counters nor a provider");
            }
            return new MiniBiomeType(this);
        }
    }
}
