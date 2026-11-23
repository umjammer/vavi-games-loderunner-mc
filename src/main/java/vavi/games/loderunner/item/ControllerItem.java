/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.item;

import net.minecraft.world.item.Item;


/**
 * The remote controller.
 * <p>
 * While a remote mode game is running, the player who started it controls the runner
 * from outside the board as long as this item is held in the main hand.
 * <ul>
 * <li>A / D (left / right) ... move left / right</li>
 * <li>W / S, jump / sneak ... climb up / down</li>
 * <li>attack (left click) / use (right click) ... dig left / right</li>
 * </ul>
 * The actual handling is in {@link vavi.games.loderunner.game.Game}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public class ControllerItem extends Item {

    public ControllerItem(Properties properties) {
        super(properties);
    }
}
