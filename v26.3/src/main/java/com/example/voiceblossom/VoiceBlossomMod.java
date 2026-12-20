package com.example.voiceblossom;

import java.util.List;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.ItemLore;

public class VoiceBlossomMod implements ModInitializer {
    public static final String MOD_ID = "voiceblossom";
    public static Item VOICE_BLOSSOM;

    @Override
    public void onInitialize() {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM,
                Identifier.fromNamespaceAndPath(MOD_ID, "voice_blossom"));

        Item.Properties props = new Item.Properties()
                .setId(key)
                .stacksTo(1)
                .rarity(Rarity.EPIC)
                // permanent enchanted glint = "enchanted with The Voice"
                .component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
                .component(DataComponents.LORE, new ItemLore(List.of(
                        Component.literal("The Voice").withStyle(ChatFormatting.GRAY),
                        Component.literal("Right-click: freeze (7s)").withStyle(ChatFormatting.DARK_GRAY),
                        Component.literal("Shift + Right-click: gravity control (20s cooldown)").withStyle(ChatFormatting.DARK_GRAY),
                        Component.literal("Hit: they mimic your jumps and swings").withStyle(ChatFormatting.DARK_GRAY))));

        VOICE_BLOSSOM = Registry.register(BuiltInRegistries.ITEM, key, new VoiceBlossomItem(props));

        AttackEntityCallback.EVENT.register(VoiceManager::onAttack);
        ServerTickEvents.END_SERVER_TICK.register(VoiceManager::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> VoiceManager.clear());
    }
}
