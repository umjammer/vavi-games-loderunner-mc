/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.game;

import java.util.Locale;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;


/**
 * The mob used for the enemies.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-23 nsano initial version <br>
 */
public enum EnemyType {

    PILLAGER(EntityTypes.PILLAGER, SoundEvents.PILLAGER_HURT, SoundEvents.PILLAGER_DEATH, null, true),
    /** has no hands, sparkles while carrying gold */
    CREEPER(EntityTypes.CREEPER, SoundEvents.CREEPER_HURT, SoundEvents.CREEPER_DEATH, null, false),
    ZOMBIE(EntityTypes.ZOMBIE, SoundEvents.ZOMBIE_HURT, SoundEvents.ZOMBIE_DEATH, SoundEvents.ZOMBIE_STEP, true);

    public final EntityType<? extends Mob> entity;
    public final SoundEvent hurt;
    public final SoundEvent death;
    /** null: the sound of the block below */
    public final SoundEvent step;
    /** can show an item in the hand */
    public final boolean hands;

    EnemyType(EntityType<? extends Mob> entity, SoundEvent hurt, SoundEvent death, SoundEvent step, boolean hands) {
        this.entity = entity;
        this.hurt = hurt;
        this.death = death;
        this.step = step;
        this.hands = hands;
    }

    /** name in commands */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
