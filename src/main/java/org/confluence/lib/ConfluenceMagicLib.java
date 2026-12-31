package org.confluence.lib;

import com.mojang.datafixers.util.Function4;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.storage.loot.predicates.LootItemConditionType;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;
import org.confluence.lib.common.LibEffects;
import org.confluence.lib.common.component.ModRarity;
import org.confluence.lib.common.component.NbtComponent;
import org.confluence.lib.common.component.ToolMode;
import org.confluence.lib.common.entity.EmptyEntity;
import org.confluence.lib.common.item.GroupItem;
import org.confluence.lib.common.loot.CraftingLootItemCondition;
import org.confluence.lib.common.particle.CrossDustParticleOptions;
import org.confluence.lib.common.recipe.AmountIngredient;
import org.confluence.lib.common.worldgen.structure.GridPiece;
import org.confluence.lib.common.worldgen.structure.SimpleTemplatePiece;
import org.confluence.lib.util.DelayTaskHolder;
import org.confluence.lib.util.LibUtils;
import org.mesdag.portlib.attachment.PortAttachmentType;
import org.mesdag.portlib.component.PortDataComponentType;
import org.mesdag.portlib.event.PortEventHooks;
import org.mesdag.portlib.registries.*;
import org.mesdag.portlib.wrapper.common.PortPercentageAttribute;
import org.mesdag.portlib.wrapper.common.crafting.PortIngredientType;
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

    private static final PortItemRegistration ITEMS = PortRegisterHandler.item(LIB_ID);

    static {
        ITEMS.register("group", GroupItem::new);
    }

    private static final PortAttributeRegistration ATTRIBUTES = PortRegisterHandler.attribute(LIB_ID);
    public static final PortRegistryEntry<Attribute, PortPercentageAttribute> CRITICAL_CHANCE = registerAttribute("generic.critical_chance", 0.0, 0.0, 10.0, PortPercentageAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> RANGED_VELOCITY = registerAttribute("generic.ranged_velocity", 1.0, 0.0, 10.0, RangedAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> RANGED_DAMAGE = registerAttribute("generic.ranged_damage", 1.0, 0.0, 10.0, RangedAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, PortPercentageAttribute> DODGE_CHANCE = registerAttribute("generic.dodge_chance", 0.0, 0.0, 1.0, PortPercentageAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> MAGIC_DAMAGE = registerAttribute("generic.magic_damage", 1.0, 0.0, 10.0, RangedAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> SOUL_DAMAGE = registerAttribute("generic.soul_damage", 1.0, 0.0, 10.0, RangedAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> ADDITIONAL_SOUL = registerAttribute("generic.additional_soul", 0.0, 0.0, Integer.MAX_VALUE, RangedAttribute::new, maker -> maker.setSyncable(true));
    /// 法器冷却减免：0.10 表示法器冷却时间 -10%（加法叠加，最终冷却 = 原冷却 × (1 - 减免)）
    public static final PortRegistryEntry<Attribute, PortPercentageAttribute> ARTIFACT_COOLDOWN_REDUCTION = registerAttribute("generic.artifact_cooldown_reduction", 0.0, 0.0, 1.0, PortPercentageAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> ARMOR_PENETRATION = registerAttribute("generic.armor_penetration", 0.0, 0.0, 10000, RangedAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> MOB_SPAWN_SPEED_MULTIPLIER = registerAttribute("player.mob_spawn_speed_multiplier", 1, 0, 1024, RangedAttribute::new, maker -> maker.setSentiment(Attribute.Sentiment.NEUTRAL));
    public static final PortRegistryEntry<Attribute, RangedAttribute> MOB_SPAWN_COUNT_MULTIPLIER = registerAttribute("player.mob_spawn_count_multiplier", 1, 0, 1024, RangedAttribute::new, maker -> maker.setSentiment(Attribute.Sentiment.NEUTRAL));
    public static final PortRegistryEntry<Attribute, RangedAttribute> PICKUP_RANGE = registerAttribute("player.pickup_range", 0.0, 0.0, 64.0, RangedAttribute::new, maker -> maker.setSyncable(true));
    /// 独立渔力，数值单位为点；不参与原版幸运属性计算。
    public static final PortRegistryEntry<Attribute, RangedAttribute> FISHING_POWER = registerAttribute("player.fishing_power", 0.0, 0.0, 10000.0, RangedAttribute::new, a -> a.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> AGGRO = registerAttribute("player.aggro", 0.0, -10000.0, 10000.0, RangedAttribute::new, maker -> maker.setSentiment(Attribute.Sentiment.NEGATIVE));
    public static final PortRegistryEntry<Attribute, RangedAttribute> MINION_CAPACITY = registerAttribute("player.minion_capacity", 1.0, 0.0, 128.0, RangedAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> SENTRY_CAPACITY = registerAttribute("player.sentry_capacity", 1.0, 0.0, 128.0, RangedAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> MAX_MANA = registerAttribute("player.max_mana", 20.0, 1.0, 1024.0, RangedAttribute::new, attribute -> attribute.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> SUMMON_DAMAGE = registerAttribute("player.summon_damage", 1.0, 0.0, 2048.0, RangedAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> SUMMON_KNOCKBACK = registerAttribute("player.summon_knockback", 0.0, 0.0, 5.0, RangedAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> WHIP_RANGE = registerAttribute("player.whip_range", 3.0, 0.0, 64.0, RangedAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> MARK_DAMAGE = registerAttribute("player.mark_damage", 0.0, 0.0, 1024.0, RangedAttribute::new, maker -> maker.setSyncable(true));
    public static final PortRegistryEntry<Attribute, RangedAttribute> VOID_EROSION_DELTA = registerAttribute("generic.void_erosion_delta", 0.0, -1024.0, 1024.0, RangedAttribute::new, maker -> maker.setSyncable(true).setSentiment(Attribute.Sentiment.NEGATIVE));

    private static <A extends Attribute> PortRegistryEntry<Attribute, A> registerAttribute(String name, double defaultValue, double min, double max, Function4<String, Double, Double, Double, A> factory, Consumer<PortAttributeRegistration.AttributeMaker> consumer) {
        return ATTRIBUTES.register(name, () -> factory.apply("attribute.name." + name, defaultValue, min, max), consumer);
    }

    private static final PortIngredientTypeRegistration INGREDIENT_TYPES = PortRegisterHandler.ingredientType(LIB_ID);
    public static final PortRegistryEntry<PortIngredientType<?>, PortIngredientType<AmountIngredient>> AMOUNT_INGREDIENT_TYPE = INGREDIENT_TYPES.register("amount_ingredient", () -> new PortIngredientType<>(AmountIngredient.CODEC, AmountIngredient.STREAM_CODEC));

    private static final PortRegistration<StructurePieceType> PIECE_TYPES = PortRegisterHandler.create(LIB_ID, Registries.STRUCTURE_PIECE);
    public static final PortRegistryEntry<StructurePieceType, StructurePieceType.StructureTemplateType> SIMPLE_TEMPLATE_PIECE = PIECE_TYPES.register("simple_template_piece", () -> SimpleTemplatePiece::new);
    public static final PortRegistryEntry<StructurePieceType, StructurePieceType.ContextlessType> GRID_PIECE = PIECE_TYPES.register("grid_piece", () -> GridPiece::new);

    private static final PortDataComponentRegistration DATA_COMPONENTS = PortRegisterHandler.dataComponent(LIB_ID);
    public static final PortRegistryEntry<PortDataComponentType<?>, PortDataComponentType<ModRarity>> MOD_RARITY = DATA_COMPONENTS.builder("mod_rarity", b -> b.persistent(ModRarity.CODEC).networkSynchronized(ModRarity.STREAM_CODEC));
    public static final PortRegistryEntry<PortDataComponentType<?>, PortDataComponentType<ToolMode>> TOOL_MODE = DATA_COMPONENTS.builder("tool_mode", b -> b.persistent(ToolMode.CODEC).networkSynchronized(ToolMode.STREAM_CODEC));
    public static final PortRegistryEntry<PortDataComponentType<?>, PortDataComponentType<NbtComponent>> NBT = DATA_COMPONENTS.builder("nbt", b -> b.persistent(NbtComponent.CODEC).networkSynchronized(NbtComponent.STREAM_CODEC));
    public static final PortRegistryEntry<PortDataComponentType<?>, PortDataComponentType<GroupItem.Stacks>> GROUP_STACKS = DATA_COMPONENTS.builder("group_stacks", b -> b.persistent(GroupItem.Stacks.CODEC).networkSynchronized(GroupItem.Stacks.STREAM_CODEC));
    public static final PortRegistryEntry<PortDataComponentType<?>, PortDataComponentType<GroupItem.BelongsTo>> BELONGS_TO_GROUP = DATA_COMPONENTS.builder("belongs_to_group", b -> b.persistent(GroupItem.BelongsTo.CODEC).networkSynchronized(GroupItem.BelongsTo.STREAM_CODEC));

    private static final PortParticleTypeRegistration PARTICLES = PortRegisterHandler.particleType(LIB_ID);
    public static final PortRegistryEntry<ParticleType<?>, ParticleType<CrossDustParticleOptions>> CROSS_DUST_PARTICLE = PARTICLES.register("cross_dust", false, CrossDustParticleOptions.CODEC, CrossDustParticleOptions.STREAM_CODEC);

    private static final PortAttachmentRegistration ATTACHMENTS = PortRegisterHandler.attachment(LIB_ID);
    public static final PortRegistryEntry<PortAttachmentType<?>, PortAttachmentType<DelayTaskHolder>> DELAY_TASK_HOLDER = ATTACHMENTS.registerSimple("delay_task_holder", () -> PortAttachmentType.builder(DelayTaskHolder::new));

    // region 实体
    private static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, LIB_ID);
    /// 仅供传送门测试/示例使用的无行为实体类型。
    public static final RegistryObject<EntityType<EmptyEntity>> EMPTY_ENTITY = ENTITY_TYPES.register("empty_entity", () -> EntityType.Builder.of(EmptyEntity::new, MobCategory.MISC).build("confluence_magic_lib:empty_entity"));
//    public static final RegistryObject<EntityType<PortalEntity>> PORTAL = ENTITY_TYPES.register("portal", id -> EntityType.Builder.of(PortalEntity::new, MobCategory.MISC)
//            .sized(PortalEntity.PORTAL_WIDTH, PortalEntity.PORTAL_HEIGHT)
//            .clientTrackingRange(16)
//            .updateInterval(1)
//            .build(id.toString()));
    // endregion

    private static final PortRegistration<LootItemConditionType> LOOT_ITEM_CONDITION_TYPES = PortRegisterHandler.create(LIB_ID, Registries.LOOT_CONDITION_TYPE);
    public static final PortRegistryEntry<LootItemConditionType, LootItemConditionType> CRAFTING_LOOT_ITEM_CONDITION = LOOT_ITEM_CONDITION_TYPES.register("crafting", () -> new LootItemConditionType(CraftingLootItemCondition.SERIALIZER));

    public ConfluenceMagicLib(FMLJavaModLoadingContext context) {
        PortEventHooks.autoSubscribe(this);
        LibStartupConfig.register();

        LibEffects.EFFECTS.register(context.getModEventBus());
    }

    public static ResourceLocation asResource(String path) {
        return ResourceLocation.fromNamespaceAndPath(LIB_ID, path);
    }

    public static ResourceLocation asConfluenceResource(String path) {
        return ResourceLocation.fromNamespaceAndPath(CONFLUENCE_ID, path);
    }
}
