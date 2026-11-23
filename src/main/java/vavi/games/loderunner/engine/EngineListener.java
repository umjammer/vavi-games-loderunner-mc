/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.engine;


/**
 * Engine event callbacks, for sounds, particles and scoring.
 * coordinates are board cells (y = 0 is the top row).
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public interface EngineListener {

    /** the runner picked up gold */
    default void goldCollected(int x, int y) {}

    /** a dig is in progress, count 0 ~ 11 */
    default void digging(int x, int y, int count) {}

    /** a dig was interrupted */
    default void digCanceled(int x, int y) {}

    /** a brick was removed */
    default void dug(int x, int y) {}

    /** a hole is about to close, stage 1, 2 */
    default void holeClosing(int x, int y, int stage) {}

    /** a hole was filled */
    default void holeClosed(int x, int y) {}

    /** an enemy fell into a hole */
    default void enemyTrapped(int n) {}

    /** an enemy was buried in a hole */
    default void enemyKilled(int n, int x, int y) {}

    /** an enemy starts to re-appear */
    default void enemyReborn(int n) {}

    /** an enemy is back in the game */
    default void enemyAppeared(int n) {}

    /** an enemy took gold */
    default void enemyTookGold(int n, int x, int y) {}

    /** an enemy dropped gold */
    default void goldDropped(int x, int y) {}

    /** all gold collected, the escape ladders appear */
    default void escapeLaddersShown() {}

    /** */
    default void score(int points) {}
}
