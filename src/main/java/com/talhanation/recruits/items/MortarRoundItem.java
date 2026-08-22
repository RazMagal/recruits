package com.talhanation.recruits.items;

import com.talhanation.recruits.entities.MortarProjectileEntity;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class MortarRoundItem extends Item {

    public MortarRoundItem(Properties properties) {
        super(properties);
    }

    /**
     * Lob a mortar round. Mortars are indirect fire, so the round is launched with extra
     * loft above the player's aim and arcs down under gravity (the projectile itself has
     * gravity 0.05) to a radius-3 explosion. A short cooldown stops spamming.
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack itemStack = player.getItemInHand(hand);

        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIRECHARGE_USE, SoundSource.NEUTRAL, 1.0F, 0.7F);

        if (!level.isClientSide) {
            MortarProjectileEntity mortar = new MortarProjectileEntity(level, player);
            mortar.setItem(itemStack);
            // loft 25 degrees above where the player looks; moderate power so it arcs out
            mortar.shootFromRotation(player, player.getXRot() - 25.0F, player.getYRot(), 0.0F, 1.35F, 1.0F);
            level.addFreshEntity(mortar);
        }

        player.getCooldowns().addCooldown(this, 30);
        player.awardStat(Stats.ITEM_USED.get(this));
        if (!player.getAbilities().instabuild) {
            itemStack.shrink(1);
        }

        return InteractionResultHolder.sidedSuccess(itemStack, level.isClientSide());
    }
}
