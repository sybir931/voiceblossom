package com.example.voiceblossom;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class VoiceBlossomItem extends Item {
    public VoiceBlossomItem(Properties properties) {
        super(properties);
    }

    /** Right-click on a creature/player. */
    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (player instanceof ServerPlayer sp) {
            if (sp.isShiftKeyDown()) {
                VoiceManager.toggleGrab(sp, target);   // shift + right-click: gravity control
            } else {
                VoiceManager.freeze(sp, target);       // right-click: freeze 7s
            }
        }
        return InteractionResult.SUCCESS;
    }

    /** Shift + right-click in the air releases whatever you're holding. */
    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer sp && sp.isShiftKeyDown() && VoiceManager.hasGrab(sp)) {
            VoiceManager.releaseGrab(sp);
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }
}
