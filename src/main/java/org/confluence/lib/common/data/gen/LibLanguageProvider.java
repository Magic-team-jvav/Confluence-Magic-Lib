package org.confluence.lib.common.data.gen;

import net.minecraft.data.PackOutput;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.neoforged.neoforge.common.data.LanguageProvider;
import org.confluence.lib.ConfluenceMagicLib;
import org.confluence.lib.common.LibEffects;

public final class LibLanguageProvider extends LanguageProvider {
    private final boolean isEn;

    LibLanguageProvider(PackOutput output, boolean isEn) {
        super(output, ConfluenceMagicLib.LIB_ID, isEn ? "en_us" : "zh_cn");
        this.isEn = isEn;
    }

    @Override
    protected void addTranslations() {
        addAttribute(ConfluenceMagicLib.MAX_MANA.get(), "Maximum Mana", "最大魔力");
        addAttribute(ConfluenceMagicLib.ARMOR_PENETRATION.get(), "Armor Penetration", "护甲穿透");
        addAttribute(ConfluenceMagicLib.ARTIFACT_COOLDOWN_REDUCTION.get(), "Artifact Cooldown Reduction", "法器冷却减免");
        addAttribute(ConfluenceMagicLib.CRITICAL_CHANCE.get(), "Critical Chance", "暴击率");
        addAttribute(ConfluenceMagicLib.DODGE_CHANCE.get(), "Dodge Chance", "闪避率");
        addAttribute(ConfluenceMagicLib.MAGIC_DAMAGE.get(), "Magic Damage", "魔法伤害");
        addAttribute(ConfluenceMagicLib.SOUL_DAMAGE.get(), "Soul Damage", "灵魂伤害");
        addAttribute(ConfluenceMagicLib.ADDITIONAL_SOUL.get(), "Additional Soul Capacity", "额外灵魂容量");
        addAttribute(ConfluenceMagicLib.RANGED_DAMAGE.get(), "Ranged Damage", "远程伤害");
        addAttribute(ConfluenceMagicLib.RANGED_VELOCITY.get(), "Ranged Velocity", "远程速度");
        addAttribute(ConfluenceMagicLib.AGGRO.get(), "Aggro", "仇恨");
        addAttribute(ConfluenceMagicLib.FISHING_POWER.get(), "Fishing Power", "渔力");
        addAttribute(ConfluenceMagicLib.PICKUP_RANGE.get(), "Pickup Range", "拾取范围");
        addAttribute(ConfluenceMagicLib.MARK_DAMAGE.get(), "Mark Damage", "标记伤害");
        addAttribute(ConfluenceMagicLib.MINION_CAPACITY.get(), "Minion Capacity", "仆从容量");
        addAttribute(ConfluenceMagicLib.SENTRY_CAPACITY.get(), "Sentry Capacity", "哨兵容量");
        addAttribute(ConfluenceMagicLib.SUMMON_DAMAGE.get(), "Summon Damage", "召唤伤害");
        addAttribute(ConfluenceMagicLib.SUMMON_KNOCKBACK.get(), "Summon Knockback", "召唤物击退");
        addAttribute(ConfluenceMagicLib.WHIP_RANGE.get(), "Whip Range", "鞭范围");
        addAttribute(ConfluenceMagicLib.MOB_SPAWN_COUNT_MULTIPLIER.get(), "Mob Spawn Count Multiplier", "生物生成数量系数");
        addAttribute(ConfluenceMagicLib.MOB_SPAWN_SPEED_MULTIPLIER.get(), "Mob Spawn Speed Multiplier", "生物生成速度系数");
        add("death.attack.soul", "%1$s was consumed by soul damage", "%1$s 被灵魂伤害吞噬了");
        add("death.attack.soul.player", "%1$s was consumed by %2$s's soul damage", "%1$s 的灵魂被 %2$s 吞噬了");
        add("death.attack.soul.item", "%1$s was consumed by %2$s using %3$s", "%1$s 被 %2$s 用 %3$s 夺走了灵魂");
        add("death.attack.soul_overdraft", "%1$s fails to realize they have become the pact itself.", "%1$s没有意识到自己成为了契约");
        add("death.attack.soul_overdraft.player", "%1$s fails to realize they have become the pact itself.", "%1$s没有意识到自己成为了契约");
        add("death.attack.star_cloak", "%1$s was squashed by a falling star", "%1%s 被坠星压扁了");
        add("death.attack.gun_bullet", "%1%s was shot by %2$s", "%1$s 被 %2$s 枪击");
        add("jei.tooltip.environment.biome", "Requires any biome:", "需要任意生物群系：");
        add("jei.tooltip.environment.block", "Requires any block nearby:", "需要任意方块在附近：");
        add("jei.tooltip.environment.block.inflate", "Search range: %s", "搜索范围：%s");
        add("jei.tooltip.environment.block.blocks", "Blocks:", "方块：");
        add("jei.tooltip.environment.block.predicates", "Block States:", "方块状态：");
        add("jei.tooltip.environment.block.predicates.property", "Property: %s", "属性：%s");
        add("jei.tooltip.environment.block.fluids", "Fluids:", "流体：");
        add("jei.tooltip.environment.graveyard", "Requires graveyard", "需要灵雾环境");
        add("message.confluence.boss_spawn", "%s Has Awoken!", "%s已苏醒！");
        add("message.confluence.boss_leave", "%s Has Been Defeated!", "%s已被打败！");
        add("message.confluence.boss_discard", "%s Has Been Discarded！", "%s已离开！");
        add("tooltip.confluence.work_in_progress", "Still Work In Progress!", "仍在开发中！");
        add("alarm.confluence_magic_lib.this_is_free_mod", "Confluence: Otherworld(Java Edition) is a §afree mod§f; please §cdo not distribute it§f. If you paid for it, please cut your losses promptly.", "汇流来世(Java版)是一个§a免费模组§f，§c请勿分发§f；如果你是付费受害者，请及时止损。");

        addEffect(LibEffects.CEREBRAL_MINDTRICK.get(), "Cerebral Mindtrick", "控脑术", "Increased critical chance", "提高暴击率");
        addEffect(LibEffects.HONEY.get(), "Honey", "蜂蜜", "Life regeneration is increased", "生命再生速度提高");
        addEffect(LibEffects.CONFUSED.get(), "Confused", "困惑", "Movement is reversed", "移动方向逆转");
        addEffect(LibEffects.GRAVITATION.get(), "Gravitation", "重力", "Press UP to reverse gravity", "按[%s]可逆转重力");
        addEffect(LibEffects.PALADINS_SHIELD.get(), "Paladins Shield", "圣骑士护盾", "25% of damage taken will be redirected to another player", "所受伤害的25%将被转移到另一名玩家身上");

        add("key.confluence_magic_lib.gameplay", "Confluence Magic Lib", "汇流魔法库");
        add("key.confluence_magic_lib.flip_gravitation", "Flip Gravitation", "反转重力");
    }

    private void addAttribute(Attribute attribute, String en, String zh) {
        add(attribute.getDescriptionId(), en, zh);
    }

    private void add(String key, String en, String zh) {
        add(key, isEn ? en : zh);
    }

    private void addEffect(MobEffect effect, String englishName, String chineseName, String englishTooltip, String chineseTooltip) {
        String key = effect.getDescriptionId();
        add(key, englishName, chineseName);
        add("tooltip." + key + ".0", englishTooltip, chineseTooltip);
    }
}
