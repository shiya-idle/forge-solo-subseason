package com.forgemagic.fabric;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;

public final class ExtremeNightmareService {
    private boolean enabled;
    public ExtremeNightmareService(boolean enabled) { this.enabled = enabled; }
    public boolean enabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    /** Refreshes Nightmare buffs on nearby hostile mobs only. */
    public void tick(ServerPlayer player) {
        if (!enabled) return;
        for (Mob mob : player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(48),
                entity -> entity.isAlive() && entity instanceof Enemy)) {
            mob.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 40, 1, false, false, true));
            mob.addEffect(new MobEffectInstance(MobEffects.SPEED, 40, 1, false, false, true));
            mob.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 40, 0, false, false, true));
        }
    }
}
