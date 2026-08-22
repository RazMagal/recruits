package com.talhanation.recruits.items;

import com.talhanation.recruits.entities.RocketProjectileEntity;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public class RocketItem extends Item {

    public RocketItem(Properties properties) {
        super(properties);
    }

    /**
     * Fire a rocket in a straight line along the player's aim. The rocket flies flat (it
     * is an AbstractHurtingProjectile driven by its power, no gravity) and detonates with
     * a radius-1.5 blast on contact.
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack itemStack = player.getItemInHand(hand);

        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.NEUTRAL, 1.0F, 1.0F);

        if (!level.isClientSide) {
            Vec3 look = player.getLookAngle();
            double speed = 1.6;
            RocketProjectileEntity rocket = new RocketProjectileEntity(
                    level, player, look.x * speed, look.y * speed, look.z * speed);
            // start a little in front of the eyes so it doesn't clip the player
            rocket.setPos(player.getX() + look.x, player.getEyeY() + look.y, player.getZ() + look.z);
            // Give it real launch velocity NOW. AbstractHurtingProjectile otherwise starts
            // from rest and only ramps up via its power field, so it visibly crawls for a
            // moment before speeding off. An initial deltaMovement fixes that.
            rocket.setDeltaMovement(look.scale(speed));
            rocket.hasImpulse = true;
            level.addFreshEntity(rocket);
        }

        player.getCooldowns().addCooldown(this, 30);
        player.awardStat(Stats.ITEM_USED.get(this));
        if (!player.getAbilities().instabuild) {
            itemStack.shrink(1);
        }

        return InteractionResultHolder.sidedSuccess(itemStack, level.isClientSide());
    }
}
