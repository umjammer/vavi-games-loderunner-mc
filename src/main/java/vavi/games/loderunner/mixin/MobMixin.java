/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.mixin;

import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vavi.games.loderunner.game.Game;


/**
 * Game enemies must not despawn, even on peaceful difficulty, and zombies must not burn in the daylight.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
@Mixin(Mob.class)
public abstract class MobMixin {

    @Inject(method = "checkDespawn", at = @At("HEAD"), cancellable = true)
    private void loderunner$keep(CallbackInfo ci) {
        if (((Mob) (Object) this).entityTags().contains(Game.ENTITY_TAG)) {
            ci.cancel();
        }
    }

    @Inject(method = "burnUndead", at = @At("HEAD"), cancellable = true)
    private void loderunner$noSunBurn(CallbackInfo ci) {
        if (((Mob) (Object) this).entityTags().contains(Game.ENTITY_TAG)) {
            ci.cancel();
        }
    }
}
