package org.confluence.lib.common.event;

import com.google.common.collect.Iterables;
import com.google.common.collect.Streams;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.event.entity.EntityAttributeModificationEvent;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.RegisterEvent;
import org.confluence.lib.ConfluenceMagicLib;
import org.confluence.lib.LibStartupConfig;
import org.confluence.lib.api.animation.third_person.PlayerAttackingStatePacket;
import org.confluence.lib.api.event.CustomGroupItemIconEvent;
import org.confluence.lib.api.event.NameFixRegisterEvent;
import org.confluence.lib.common.LibAttributes;
import org.confluence.lib.common.fluid.FluidBuilder;
import org.confluence.lib.common.item.GroupItem;
import org.confluence.lib.network.c2s.GravitationPacketC2S;
import org.confluence.lib.network.c2s.SwitchEffectEnabledPackedC2S;
import org.confluence.lib.network.s2c.AttackDamagePacketS2C;
import org.confluence.lib.network.s2c.BroadcastGravitationRotPacketS2C;
import org.confluence.lib.network.s2c.MultiRecipeSyncPacketS2C;
import org.confluence.lib.network.s2c.SetEntityDataPacketS2C;
import org.confluence.lib.util.WipNotDisplayOutput;
import org.mesdag.portlib.event.PortEventHandler;
import org.mesdag.portlib.event.PortEventPriority;
import org.mesdag.portlib.event.network.PortRegisterPayloadHandlersEvent;
import org.mesdag.portlib.event.other.PortBuildCreativeModeTabContentsEvent;
import org.mesdag.portlib.network.PortPayloadHandler;

import java.util.*;

public final class LibModEvents {
    public static void init() {
        PortEventHandler.addListener(PortEventPriority.LOWEST, LibModEvents::register);
        PortEventHandler.addListener(LibModEvents::entityAttributeModification);
        PortEventHandler.addListener(PortEventPriority.LOWEST, LibModEvents::buildCreativeModeTabContents);
        PortEventHandler.addListener(LibModEvents::registerPayloadHandlers);
    }

    private static Map<ResourceLocation, ResourceLocation> blockWithItem;

    @SuppressWarnings("UnstableApiUsage")
    private static void register(RegisterEvent event) {
        FluidBuilder.register(event);
        ResourceKey<? extends Registry<?>> registryKey = event.getRegistryKey();
        if (Registries.ATTRIBUTE.equals(registryKey)) {
            LibAttributes.prepareReplacements();
        } else if (Registries.BLOCK.equals(registryKey)) {
            blockWithItem = PortEventHandler.postEventWithReturn(new NameFixRegisterEvent.BlockWithItem()).getAlias();
            Map<ResourceLocation, ResourceLocation> block = PortEventHandler.postEventWithReturn(new NameFixRegisterEvent.Block()).getAlias();
            for (Map.Entry<ResourceLocation, ResourceLocation> entry : Iterables.concat(block.entrySet(), blockWithItem.entrySet())) {
                ((ForgeRegistry<Block>) ForgeRegistries.BLOCKS).addAlias(entry.getKey(), entry.getValue());
            }
        } else if (Registries.ITEM.equals(registryKey)) {
            Map<ResourceLocation, ResourceLocation> item = PortEventHandler.postEventWithReturn(new NameFixRegisterEvent.Item()).getAlias();
            for (Map.Entry<ResourceLocation, ResourceLocation> entry : Iterables.concat(item.entrySet(), blockWithItem.entrySet())) {
                ((ForgeRegistry<Item>) ForgeRegistries.ITEMS).addAlias(entry.getKey(), entry.getValue());
            }
        }
    }

    private static void entityAttributeModification(EntityAttributeModificationEvent event) {
        LibAttributes.registerAttribute(ConfluenceMagicLib.CRITICAL_CHANCE, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.RANGED_VELOCITY, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.RANGED_DAMAGE, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.DODGE_CHANCE, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.AGGRO, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.MAGIC_DAMAGE, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.SOUL_DAMAGE, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.ARTIFACT_COOLDOWN_REDUCTION, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.ADDITIONAL_SOUL, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.ARMOR_PENETRATION, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.PICKUP_RANGE, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.FISHING_POWER, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.MINION_CAPACITY, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.SENTRY_CAPACITY, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.MAX_MANA, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.SUMMON_DAMAGE, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.SUMMON_KNOCKBACK, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.WHIP_RANGE, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.MARK_DAMAGE, event::add);
        LibAttributes.registerAttribute(ConfluenceMagicLib.VOID_EROSION_DELTA, event::add);
    }

    private static void buildCreativeModeTabContents(PortBuildCreativeModeTabContentsEvent event) {
        ResourceKey<CreativeModeTab> tabKey = event.getTabKey();
        if (LibStartupConfig.itemGroups()) {
            CustomGroupItemIconEvent.post();
            if (GroupItem.isInvalidCreativeModeTab(tabKey)) {
                if (tabKey == CreativeModeTabs.SEARCH) {
                    List<ItemStack> groupStacks = Streams.stream(event.getParentEntries()).map(Map.Entry::getKey).filter(stack -> stack.is(GroupItem.getInstance())).toList();
                    for (ItemStack groupStack : groupStacks) {
                        for (ItemStack stack : groupStack.getOrDefault(ConfluenceMagicLib.GROUP_STACKS, GroupItem.Stacks.EMPTY).getValues()) {
                            if (event.getParentEntries().contains(stack)) continue;
                            event.insertBefore(groupStack, stack, CreativeModeTab.TabVisibility.PARENT_TAB_ONLY);
                        }
                        event.remove(groupStack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
                    }
                }
            } else {
                List<Pair<ItemStack, ResourceLocation>> hasBelongsTo = new ArrayList<>();
                Map<ResourceLocation, ItemStack> groupItems = new HashMap<>();
                for (Map.Entry<ItemStack, CreativeModeTab.TabVisibility> entry : event.getParentEntries()) {
                    ItemStack stack = entry.getKey();
                    GroupItem.BelongsTo belongsTo = stack.get(ConfluenceMagicLib.BELONGS_TO_GROUP);
                    if (belongsTo == null) {
                        if (stack.is(GroupItem.getInstance())) {
                            GroupItem.Stacks stacks = stack.get(ConfluenceMagicLib.GROUP_STACKS);
                            if (stacks == null) continue;
                            groupItems.put(stacks.getName(), stack);
                            Set<ItemStack> invalid = ItemStackLinkedSet.createTypeAndTagSet();
                            for (ItemStack inside : stacks.getValues()) {
                                if (WipNotDisplayOutput.displayable(inside)) {
                                    event.accept(inside, CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY);
                                } else {
                                    invalid.add(inside);
                                }
                            }
                            if (!invalid.isEmpty()) {
                                stack.set(ConfluenceMagicLib.GROUP_STACKS, stacks.removeValues(tabKey, invalid));
                            }
                        }
                    } else {
                        hasBelongsTo.add(new Pair<>(stack, belongsTo.name()));
                    }
                }
                for (Pair<ItemStack, ResourceLocation> pair : hasBelongsTo) {
                    ItemStack stack = pair.getFirst();
                    ItemStack groupStack = groupItems.computeIfAbsent(pair.getSecond(), rl -> {
                        ItemStack newStack = GroupItem.of(rl);
                        event.insertBefore(stack, newStack, CreativeModeTab.TabVisibility.PARENT_TAB_ONLY);
                        return newStack;
                    });
                    event.remove(stack, CreativeModeTab.TabVisibility.PARENT_TAB_ONLY);
                    GroupItem.Stacks stacks = groupStack.get(ConfluenceMagicLib.GROUP_STACKS);
                    if (stacks == null) continue;
                    groupStack.set(ConfluenceMagicLib.GROUP_STACKS, stacks.withValues(tabKey, stack));
                }
            }
        }
    }

    private static void registerPayloadHandlers(PortRegisterPayloadHandlersEvent event) {
        PortPayloadHandler handler = event.registrar("1");
        handler
                .registerInGameC2S(GravitationPacketC2S.class, GravitationPacketC2S.ID, GravitationPacketC2S.STREAM_CODEC)
                .registerInGameC2S(SwitchEffectEnabledPackedC2S.class, SwitchEffectEnabledPackedC2S.ID, SwitchEffectEnabledPackedC2S.STREAM_CODEC)

                .registerInGameS2C(AttackDamagePacketS2C.class, AttackDamagePacketS2C.ID, AttackDamagePacketS2C.STREAM_CODEC)
                .registerInGameS2C(SetEntityDataPacketS2C.class, SetEntityDataPacketS2C.ID, SetEntityDataPacketS2C.STREAM_CODEC)
                .registerInGameS2C(BroadcastGravitationRotPacketS2C.class, BroadcastGravitationRotPacketS2C.ID, BroadcastGravitationRotPacketS2C.STREAM_CODEC)
                .registerInGameS2C(MultiRecipeSyncPacketS2C.class, MultiRecipeSyncPacketS2C.ID, MultiRecipeSyncPacketS2C.STREAM_CODEC);

        if (ConfluenceMagicLib.GECKOLIB_LOADED) {
            handler.registerInGameBidirectional(PlayerAttackingStatePacket.class, PlayerAttackingStatePacket.ID, PlayerAttackingStatePacket.STREAM_CODEC);
        }
    }
}
