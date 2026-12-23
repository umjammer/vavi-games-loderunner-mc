/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.engine;


/**
 * What the view needs from a game engine: the 2d {@link Engine} and the 3d {@link Engine3d}.
 * <p>
 * x: 0 is left, y: 0 is the top row, z: 0 is the viewer side (always 0 in 2d).
 * positions ({@code ...Pos...}) are in cell units, cell centers are n + 0.5.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-23 nsano initial version <br>
 */
public interface GameEngine {

    enum Result { CONTINUE, DIED, CLEARED }

    int width();

    /** 1: 2d */
    int depth();

    /** static layer, bricks stay bricks even when dug */
    byte fg(int x, int y, int z);

    /** dynamic layer */
    byte bg(int x, int y, int z);

    int goldLeft();

    boolean escapeLaddersShown();

    int runnerX();

    int runnerY();

    int runnerZ();

    double runnerPosX();

    double runnerPosY();

    double runnerPosZ();

    /**
     * 1: stop, 2: left, 3: right, 4: up, 5: down, 6: fall, 7: dig left, 8: dig right,
     * 9: away from the viewer, 10: toward the viewer, 11: dig away, 12: dig toward
     */
    int runnerDir();

    boolean isDigging();

    int enemyCount();

    int enemyZ(int n);

    double enemyPosX(int n);

    double enemyPosY(int n);

    double enemyPosZ(int n);

    /** see {@link #runnerDir()} */
    int enemyDir(int n);

    /** @return true while the enemy is (re)appearing, it should not be visible */
    boolean isEnemyAppearing(int n);

    boolean isEnemyCarryingGold(int n);

    boolean isEnemyTrapped(int n);

    /** the pseudo random seed for the next level */
    int seed();

    void setListener(EngineListener listener);

    /**
     * h and d are a direction vector in 3d, only the sign of h is used in 2d.
     *
     * @param h -1: left ~ 1: right
     * @param v -1: down, 1: up
     * @param d -1: toward the viewer ~ 1: away (3d)
     * @param dig -1: dig left, 1: dig right
     * @param digD -1: dig toward the viewer, 1: dig away (3d)
     */
    void setInput(double h, int v, double d, int dig, int digD);

    /** advances one frame */
    Result frame();
}
