package org.confluence.lib.common.data.gen;

import net.minecraft.data.PackOutput;
import net.minecraft.world.effect.MobEffect;
import net.neoforged.neoforge.common.data.LanguageProvider;
import org.confluence.lib.ConfluenceMagicLib;
import org.confluence.lib.common.LibEffects;
import org.confluence.lib.util.LibUtils;

public final class LibLanguageProvider extends LanguageProvider {
    private final boolean isEn;

    LibLanguageProvider(PackOutput output, boolean isEn) {
        super(output, ConfluenceMagicLib.LIB_ID, isEn ? "en_us" : "zh_cn");
        this.isEn = isEn;
    }

    @Override
    protected void addTranslations() {
        add("attribute.name.player.max_mana", "Maximum Mana", "最大魔力");
        add("attribute.name.generic.armor_penetration", "Armor Penetration", "护甲穿透");
        add("attribute.name.generic.artifact_cooldown_reduction", "Artifact Cooldown Reduction", "法器冷却减免");
        add("attribute.name.generic.critical_chance", "Critical Chance", "暴击率");
        add("attribute.name.generic.dodge_chance", "Dodge Chance", "闪避率");
        add("attribute.name.generic.magic_damage", "Magic Damage", "魔法伤害");
        add("attribute.name.generic.soul_damage", "Soul Damage", "灵魂伤害");
        add("attribute.name.generic.additional_soul", "Additional Soul Capacity", "额外灵魂容量");
        add("attribute.name.generic.ranged_damage", "Ranged Damage", "远程伤害");
        add("attribute.name.generic.ranged_velocity", "Ranged Velocity", "远程速度");
        add("attribute.name.player.aggro", "Aggro", "仇恨");
        add("attribute.name.player.fishing_power", "Fishing Power", "渔力");
        add("attribute.name.player.pickup_range", "Pickup Range", "拾取范围");
        add("attribute.name.player.mark_damage", "Mark Damage", "标记伤害");
        add("attribute.name.player.minion_capacity", "Minion Capacity", "仆从容量");
        add("attribute.name.player.sentry_capacity", "Sentry Capacity", "哨兵容量");
        add("attribute.name.player.summon_damage", "Summon Damage", "召唤伤害");
        add("attribute.name.player.summon_knockback", "Summon Knockback", "召唤物击退");
        add("attribute.name.player.whip_range", "Whip Range", "鞭范围");
        add("attribute.name.player.mob_spawn_count_multiplier", "Mob Spawn Count Multiplier", "生物生成数量系数");
        add("attribute.name.player.mob_spawn_speed_multiplier", "Mob Spawn Speed Multiplier", "生物生成速度系数");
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

        /// 药水效果：注册名与描述，键为 effect.<modid>.<path> / tooltip.effect.<modid>.<path>.0
        if (isEn) {
            LibEffects.EFFECTS.getEntries().forEach(effect -> add(effect.get().getDescriptionId(), LibUtils.toTitleCase(effect.getId().getPath())));
            addEffectTooltip(LibEffects.CEREBRAL_MINDTRICK.get(), "Increased critical chance");
            addEffectTooltip(LibEffects.HONEY.get(), "Life regeneration is increased");
            addEffectTooltip(LibEffects.CONFUSED.get(), "Movement is reversed");
            addEffectTooltip(LibEffects.GRAVITATION.get(), "Press UP to reverse gravity");
            addEffectTooltip(LibEffects.PALADINS_SHIELD.get(), "25% of damage taken will be redirected to another player");
        } else {
            addEffect(LibEffects.CEREBRAL_MINDTRICK.get(), "控脑术", "提高暴击率");
            addEffect(LibEffects.HONEY.get(), "蜂蜜", "生命再生速度提高");
            addEffect(LibEffects.CONFUSED.get(), "困惑", "移动方向逆转");
            addEffect(LibEffects.GRAVITATION.get(), "重力", "按[%s]可逆转重力");
            addEffect(LibEffects.PALADINS_SHIELD.get(), "圣骑士护盾", "所受伤害的25%将被转移到另一名玩家身上");
        }

        add("key.confluence_magic_lib.gameplay", "Confluence Magic Lib", "汇流魔法库");
        add("key.confluence_magic_lib.flip_gravitation", "Flip Gravitation", "反转重力");
    }

    public void add(String key, String en, String zh) {
        add(key, isEn ? en : zh);
    }

    private void addEffect(MobEffect effect, String name, String tooltip) {
        add(effect.getDescriptionId(), name);
        addEffectTooltip(effect, tooltip);
    }

    private void addEffectTooltip(MobEffect effect, String tooltip) {
        add("tooltip." + effect.getDescriptionId() + ".0", tooltip);
    }
}
