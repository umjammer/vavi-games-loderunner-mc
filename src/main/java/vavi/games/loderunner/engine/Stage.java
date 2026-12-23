/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.engine;


/**
 * A level that can be played, 2d ({@link Level}) or 3d ({@link Level3d}).
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-23 nsano initial version <br>
 */
public interface Stage {

    String name();

    /** gold at the start */
    int goldCount();

    /** 1: 2d */
    int depth();

    /**
     * @param width board width
     * @param seed pseudo random seed carried over levels
     * @param timingOfs enemy speed offset 0 ~ 6
     */
    GameEngine newEngine(int width, int seed, int timingOfs);
}
