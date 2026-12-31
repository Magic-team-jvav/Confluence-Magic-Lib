package org.confluence.lib;

import com.mojang.datafixers.util.Function4;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.storage.loot.predicates.LootItemConditionType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.PercentageAttribute;
import net.neoforged.neoforge.common.crafting.IngredientType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.confluence.lib.common.LibAttributes;
import org.confluence.lib.common.LibEffects;
import org.confluence.lib.common.component.ModRarity;
import org.confluence.lib.common.component.NbtComponent;
import org.confluence.lib.common.component.ToolMode;
import org.confluence.lib.common.entity.EmptyEntity;
import org.confluence.lib.common.entity.PortalEntity;
import org.confluence.lib.common.item.GroupItem;
import org.confluence.lib.common.loot.CraftingLootItemCondition;
import org.confluence.lib.common.particle.CrossDustParticleOptions;
import org.confluence.lib.common.recipe.AmountIngredient;
import org.confluence.lib.common.worldgen.structure.GridPiece;
import org.confluence.lib.common.worldgen.structure.SimpleTemplatePiece;
import org.confluence.lib.util.DelayTaskHolder;
import org.confluence.lib.util.LibUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Consumer;

@Mod(ConfluenceMagicLib.LIB_ID)
public final class ConfluenceMagicLib {
    public static final String LIB_ID = "confluence_magic_lib";
    public static final String CONFLUENCE_ID = "confluence";
    public static final Logger LOGGER = LoggerFactory.getLogger("Confluence Magic Lib");
    public static final boolean CONFLUENCE_LOADED = LibUtils.isModLoaded(CONFLUENCE_ID);
    public static final boolean GECKOLIB_LOADED = LibUtils.isModLoaded("geckolib");
    public static final boolean PARTICLESTORM_LOADED = LibUtils.isModLoaded("particlestorm");

    // region 物品
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(LIB_ID);

    static {
        ITEMS.register("group", GroupItem::new);
    }
    // endregion

    // region 数据附件
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENT_TYPE = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, LIB_ID);
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<DelayTaskHolder>> DELAY_TASK_HOLDER = ATTACHMENT_TYPE.register("delay_task_holder", () -> AttachmentType.builder(DelayTaskHolder::new).build());
    // endregion

    // region 属性
    private static final DeferredRegister<Attribute> ATTRIBUTES = DeferredRegister.create(Registries.ATTRIBUTE, LIB_ID);
    /// 暴击率，请优先使用[org.confluence.lib.common.LibAttributes#getCriticalChance]
    public static final DeferredHolder<Attribute, PercentageAttribute> CRITICAL_CHANCE = registerAttribute("generic.critical_chance", 0.0, 0.0, 10.0, PercentageAttribute::new, a -> a.setSyncable(true)); // ADD_VALUE
    /// 远程速度，请优先使用[org.confluence.lib.common.LibAttributes#getRangedVelocity]
    public static final DeferredHolder<Attribute, RangedAttribute> RANGED_VELOCITY = registerAttribute("generic.ranged_velocity", 1.0, 0.0, 10.0, RangedAttribute::new, a -> a.setSyncable(true)); // MULTIPLY_TOTAL
    /// 远程伤害，请优先使用[org.confluence.lib.common.LibAttributes#getRangedDamage]
    public static final DeferredHolder<Attribute, RangedAttribute> RANGED_DAMAGE = registerAttribute("generic.ranged_damage", 1.0, 0.0, 10.0, RangedAttribute::new, a -> a.setSyncable(true)); // MULTIPLY_TOTAL
    /// 闪避率，请优先使用[org.confluence.lib.common.LibAttributes#getDodgeChance]
    public static final DeferredHolder<Attribute, PercentageAttribute> DODGE_CHANCE = registerAttribute("generic.dodge_chance", 0.0, 0.0, 1.0, PercentageAttribute::new, a -> a.setSyncable(true)); // ADD_VALUE
    /// 魔法伤害，请优先使用[org.confluence.lib.common.LibAttributes#getMagicDamage]
    public static final DeferredHolder<Attribute, RangedAttribute> MAGIC_DAMAGE = registerAttribute("generic.magic_damage", 1.0, 0.0, 10.0, RangedAttribute::new, a -> a.setSyncable(true)); // MULTIPLY_TOTAL
    /// 灵魂伤害，请优先使用[LibAttributes#getSoulDamage()]
    public static final DeferredHolder<Attribute, RangedAttribute> SOUL_DAMAGE = registerAttribute("generic.soul_damage", 1.0, 0.0, 10.0, RangedAttribute::new, a -> a.setSyncable(true)); // MULTIPLY_TOTAL
    /// 额外灵魂加成
    public static final DeferredHolder<Attribute, RangedAttribute> ADDITIONAL_SOUL = registerAttribute("generic.additional_soul", 0.0, 0.0, Integer.MAX_VALUE, RangedAttribute::new, a -> a.setSyncable(true)); // ADD_VALUE
    /// 法器冷却减免：0.10 表示法器冷却时间 -10%（加法叠加，最终冷却 = 原冷却 × (1 - 减免)）
    public static final DeferredHolder<Attribute, PercentageAttribute> ARTIFACT_COOLDOWN_REDUCTION = registerAttribute("generic.artifact_cooldown_reduction", 0.0, 0.0, 1.0, PercentageAttribute::new, a -> a.setSyncable(true)); // ADD_VALUE
    /// 护甲穿透，请优先使用[org.confluence.lib.common.LibAttributes#getArmorPenetration]
    public static final DeferredHolder<Attribute, RangedAttribute> ARMOR_PENETRATION = registerAttribute("generic.armor_penetration", 0.0, 0.0, 10000, RangedAttribute::new, a -> a.setSyncable(true)); // ADD_VALUE
    /// 生物生成速度系数
    public static final DeferredHolder<Attribute, RangedAttribute> MOB_SPAWN_SPEED_MULTIPLIER = registerAttribute("player.mob_spawn_speed_multiplier", 1, 0, 1024, RangedAttribute::new, a -> a.setSentiment(Attribute.Sentiment.NEUTRAL));
    /// 生物生成数量系数
    public static final DeferredHolder<Attribute, RangedAttribute> MOB_SPAWN_COUNT_MULTIPLIER = registerAttribute("player.mob_spawn_count_multiplier", 1, 0, 1024, RangedAttribute::new, a -> a.setSentiment(Attribute.Sentiment.NEUTRAL));
    /// 拾取范围
    public static final DeferredHolder<Attribute, RangedAttribute> PICKUP_RANGE = registerAttribute("player.pickup_range", 0.0, 0.0, 64.0, RangedAttribute::new, a -> a.setSyncable(true)); // ADD_VALUE
    /// 仇恨值
    /// 渔力，数值单位为点；不参与原版幸运属性计算。
    public static final DeferredHolder<Attribute, RangedAttribute> FISHING_POWER = registerAttribute("player.fishing_power", 0.0, 0.0, 10000.0, RangedAttribute::new, a -> a.setSyncable(true));
    public static final DeferredHolder<Attribute, RangedAttribute> AGGRO = registerAttribute("player.aggro", 0.0, -10000.0, 10000.0, RangedAttribute::new, a -> a.setSentiment(Attribute.Sentiment.NEGATIVE)); // ADD_VALUE
    /// 仆从容量
    public static final DeferredHolder<Attribute, RangedAttribute> MINION_CAPACITY = registerAttribute("player.minion_capacity", 1.0, 0.0, 128.0, RangedAttribute::new, a -> a.setSyncable(true)); // ADD_VALUE
    /// 哨兵容量
    public static final DeferredHolder<Attribute, RangedAttribute> SENTRY_CAPACITY = registerAttribute("player.sentry_capacity", 1.0, 0.0, 128.0, RangedAttribute::new, a -> a.setSyncable(true)); // ADD_VALUE
    public static final DeferredHolder<Attribute, RangedAttribute> MAX_MANA = registerAttribute("player.max_mana", 20.0, 1.0, 1024.0, RangedAttribute::new, a -> a.setSyncable(true));
    /// 召唤伤害，请优先使用[org.confluence.lib.common.LibAttributes#getSummonDamage]
    public static final DeferredHolder<Attribute, RangedAttribute> SUMMON_DAMAGE = registerAttribute("player.summon_damage", 1.0, 0.0, 2048.0, RangedAttribute::new, a -> a.setSyncable(true)); // MULTIPLY_TOTAL
    /// 仆从击退
    public static final DeferredHolder<Attribute, RangedAttribute> SUMMON_KNOCKBACK = registerAttribute("player.summon_knockback", 0.0, 0.0, 5.0, RangedAttribute::new, a -> a.setSyncable(true));
    // 鞭速度 同 近战攻击速度，故不注册
    /// 鞭范围
    public static final DeferredHolder<Attribute, RangedAttribute> WHIP_RANGE = registerAttribute("player.whip_range", 3.0, 0.0, 64.0, RangedAttribute::new, a -> a.setSyncable(true));
    /// 仆从标记伤害
    public static final DeferredHolder<Attribute, RangedAttribute> MARK_DAMAGE = registerAttribute("player.mark_damage", 0.0, 0.0, 1024.0, RangedAttribute::new, a -> a.setSyncable(true));

    /// 虚空侵蚀差值
    public static final DeferredHolder<Attribute, RangedAttribute> VOID_EROSION_DELTA = registerAttribute("generic.void_erosion_delta", 0, -1024.0f, 1024.0f, RangedAttribute::new, a -> a.setSyncable(true).setSentiment(Attribute.Sentiment.NEGATIVE));

    private static <A extends Attribute> DeferredHolder<Attribute, A> registerAttribute(String name, double defaultValue, double min, double max, Function4<String, Double, Double, Double, A> factory, Consumer<A> consumer) {
        return ATTRIBUTES.register(name, () -> {
            A a = factory.apply("attribute.name." + name, defaultValue, min, max);
            consumer.accept(a);
            return a;
        });
    }
    // endregion

    // region 材料类型
    private static final DeferredRegister<IngredientType<?>> INGREDIENT_TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.INGREDIENT_TYPES, LIB_ID);
    public static final DeferredHolder<IngredientType<?>, IngredientType<AmountIngredient>> AMOUNT_INGREDIENT_TYPE = INGREDIENT_TYPES.register("amount_ingredient", () -> new IngredientType<>(AmountIngredient.CODEC, AmountIngredient.STREAM_CODEC));
    // endregion

    // region 结构
    private static final DeferredRegister<StructurePieceType> PIECE_TYPES = DeferredRegister.create(BuiltInRegistries.STRUCTURE_PIECE, LIB_ID);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.StructureTemplateType> SIMPLE_TEMPLATE_PIECE = PIECE_TYPES.register("simple_template_piece", () -> SimpleTemplatePiece::new);
    public static final DeferredHolder<StructurePieceType, StructurePieceType.ContextlessType> GRID_PIECE = PIECE_TYPES.register("grid_piece", () -> GridPiece::new);
    // endregion

    // region 数据组件
    private static final DeferredRegister.DataComponents DATA_COMPONENT_TYPES = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, LIB_ID);
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<ModRarity>> MOD_RARITY = DATA_COMPONENT_TYPES.registerComponentType("mod_rarity", builder -> builder.persistent(ModRarity.CODEC).networkSynchronized(ModRarity.STREAM_CODEC));
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<ToolMode>> TOOL_MODE = DATA_COMPONENT_TYPES.registerComponentType("tool_mode", builder -> builder.persistent(ToolMode.CODEC).networkSynchronized(ToolMode.STREAM_CODEC));
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<NbtComponent>> NBT = DATA_COMPONENT_TYPES.registerComponentType("nbt", builder -> builder.persistent(NbtComponent.CODEC).networkSynchronized(NbtComponent.STREAM_CODEC));
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<GroupItem.Stacks>> GROUP_STACKS = DATA_COMPONENT_TYPES.registerComponentType("group_stacks", builder -> builder.persistent(GroupItem.Stacks.CODEC).networkSynchronized(GroupItem.Stacks.STREAM_CODEC));
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<GroupItem.BelongsTo>> BELONGS_TO_GROUP = DATA_COMPONENT_TYPES.registerComponentType("belongs_to_group", builder -> builder.persistent(GroupItem.BelongsTo.CODEC).networkSynchronized(GroupItem.BelongsTo.STREAM_CODEC));
    // endregion

    // region 粒子
    private static final DeferredRegister<ParticleType<?>> PARTICLES = DeferredRegister.create(BuiltInRegistries.PARTICLE_TYPE, LIB_ID);
    public static final DeferredHolder<ParticleType<?>, ParticleType<CrossDustParticleOptions>> CROSS_DUST_PARTICLE = PARTICLES.register("cross_dust", () -> new ParticleType<>(false) {
        @Override
        public MapCodec<CrossDustParticleOptions> codec() {
            return CrossDustParticleOptions.CODEC;
        }

        @Override
        public StreamCodec<? super RegistryFriendlyByteBuf, CrossDustParticleOptions> streamCodec() {
            return CrossDustParticleOptions.STREAM_CODEC;
        }
    });
    // endregion

    // region 实体
    private static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, LIB_ID);
    /// 仅供传送门测试/示例使用的无行为实体类型。
    public static final DeferredHolder<EntityType<?>, EntityType<EmptyEntity>> EMPTY_ENTITY = ENTITY_TYPES.register("empty_entity", id -> EntityType.Builder.of(EmptyEntity::new, MobCategory.MISC).build(id.toString()));
    public static final DeferredHolder<EntityType<?>, EntityType<PortalEntity>> PORTAL = ENTITY_TYPES.register("portal", id -> EntityType.Builder.of(PortalEntity::new, MobCategory.MISC)
            .sized(PortalEntity.PORTAL_WIDTH, PortalEntity.PORTAL_HEIGHT)
            .clientTrackingRange(16)
            .updateInterval(1)
            .build(id.toString()));
    // endregion

    private static final DeferredRegister<LootItemConditionType> LOOT_ITEM_CONDITION_TYPES = DeferredRegister.create(Registries.LOOT_CONDITION_TYPE, LIB_ID);
    public static final DeferredHolder<LootItemConditionType, LootItemConditionType> CRAFTING_LOOT_ITEM_CONDITION = LOOT_ITEM_CONDITION_TYPES.register("crafting", () -> new LootItemConditionType(CraftingLootItemCondition.CODEC));

    public ConfluenceMagicLib(IEventBus eventBus, ModContainer container) {
        LibStartupConfig.register(container);
        ITEMS.register(eventBus);
        ATTACHMENT_TYPE.register(eventBus);
        {
            ATTRIBUTES.register(eventBus);
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "generic.crit_chance"), CRITICAL_CHANCE.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "generic.ranged_velocity"), RANGED_VELOCITY.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "generic.ranged_damage"), RANGED_DAMAGE.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "generic.dodge_chance"), DODGE_CHANCE.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "generic.magic_damage"), MAGIC_DAMAGE.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "generic.armor_penetration"), ARMOR_PENETRATION.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "player.pickup_range"), PICKUP_RANGE.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "player.aggro"), AGGRO.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_entity", "player.minion_capacity"), MINION_CAPACITY.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_entity", "player.sentry_capacity"), SENTRY_CAPACITY.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_entity", "player.summon_damage"), SUMMON_DAMAGE.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_entity", "player.summon_knockback"), SUMMON_KNOCKBACK.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_entity", "player.whip_range"), WHIP_RANGE.getId());
            ATTRIBUTES.addAlias(ResourceLocation.fromNamespaceAndPath("terra_entity", "player.mark_damage"), MARK_DAMAGE.getId());
        }
        INGREDIENT_TYPES.register(eventBus);
        PIECE_TYPES.register(eventBus);
        DATA_COMPONENT_TYPES.register(eventBus);
        PARTICLES.register(eventBus);
        ENTITY_TYPES.register(eventBus);
        LOOT_ITEM_CONDITION_TYPES.register(eventBus);
        {
            // 效果层从 1.21 的 TerraCurio（TCEffects）迁到本模块，见 LibEffects 的类注释。
            // 旧 id 登记别名，与上面属性的做法一致：1.21 早期存下来的存档/数据包里
            // 写的是 terra_curio:confused 这类名字，别名让它们仍然解得开。
            LibEffects.EFFECTS.register(eventBus);
            LibEffects.EFFECTS.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "confused"), LibEffects.CONFUSED.getId());
            LibEffects.EFFECTS.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "gravitation"), LibEffects.GRAVITATION.getId());
            LibEffects.EFFECTS.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "paladins_shield"), LibEffects.PALADINS_SHIELD.getId());
            LibEffects.EFFECTS.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "cerebral_mindtrick"), LibEffects.CEREBRAL_MINDTRICK.getId());
            LibEffects.EFFECTS.addAlias(ResourceLocation.fromNamespaceAndPath("terra_curio", "honey"), LibEffects.HONEY.getId());
        }
    }

    public static ResourceLocation asResource(String path) {
        return ResourceLocation.fromNamespaceAndPath(LIB_ID, path);
    }
}
