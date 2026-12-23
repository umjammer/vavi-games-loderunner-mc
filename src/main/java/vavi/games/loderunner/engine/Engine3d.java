/*
 * Copyright (c) 1997, 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.engine;


/**
 * Headless lode runner game engine for 3d levels ({@link Level3d}).
 * <p>
 * The rules, the timing and the sub cell clocks are the ones of the 2d {@link Engine}, extended to the z axis
 * (z 0: the viewer side): walking, hanging and digging work in four directions, a ladder can be entered from all sides.
 * <p>
 * The enemy ai is different: the original search only knows one plane, here the enemies follow the shortest way
 * through the level. Like the original enemies they do not see dug holes, so they can be trapped.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-23 nsano initial version <br>
 */
public final class Engine3d implements GameEngine {

    private static final int S_NONE = 0;
    private static final int S_STOP = 1;
    private static final int S_DIE = 2;
    private static final int S_FALL = 3;
    private static final int S_DIG = 4;

    // directions (same as the original)
    // 1: stop, 2: left, 3: right, 4: up, 5: down, 6: fall, 7: dig left, 8: dig right
    // 3d: 9: away from the viewer, 10: toward the viewer, 11: dig away, 12: dig toward

    private static final int ENEMY_MAX = Level.MAX_ENEMIES;
    private static final int HOLE_MAX = 30;
    /** see {@link #enemyStraight} */
    private static final int STRAIGHT = 3;
    private static final int H = Level.HEIGHT;
    /** the bottom row */
    private static final int YB = H - 1;

    private final int width;
    /** the right most column */
    private final int xr;

    private final int depth;
    /** the farthest slice */
    private final int zb;

    /** [x][y][z] */
    private final byte[][][] fg;
    private final byte[][][] bg;

    private EngineListener listener = new EngineListener() {};

    // runner
    private int runnerX, runnerY, runnerZ, runnerClockX, runnerClockY, runnerClockZ, runnerDir;
    private int manStatus;
    private int fallCount;
    private int digCount;
    private int digX = -1, digY = -1, digZ = -1;

    // input
    private int vectH, vectV, vectD, digFlg, digFlgD;

    // enemies
    private int enemyNum;
    private final int[] enemyX = new int[ENEMY_MAX];
    private final int[] enemyY = new int[ENEMY_MAX];
    private final int[] enemyZ = new int[ENEMY_MAX];
    private final int[] enemyClockZ = new int[ENEMY_MAX];
    /** cells to go straight before turning */
    private final int[] enemyStraight = new int[ENEMY_MAX];
    private final int[] enemyClockX = new int[ENEMY_MAX];
    private final int[] enemyClockY = new int[ENEMY_MAX];
    /** &gt; 0: trapped / reborn wait, &lt; 0: carrying gold */
    private final int[] enemyClockG = new int[ENEMY_MAX];
    /** &gt; 0: re-appearing */
    private final int[] enemyClockB = new int[ENEMY_MAX];
    private final int[] enemyDir = new int[ENEMY_MAX];
    private int current;

    // holes
    private final int[] holeX = new int[HOLE_MAX];
    private final int[] holeY = new int[HOLE_MAX];
    private final int[] holeZ = new int[HOLE_MAX];
    private final int[] holeClock = new int[HOLE_MAX];

    private int goldNum;
    private boolean hideFlg;

    // enemy timing
    private boolean timingIniFlg;
    private int timingCount;
    private int timingStart;
    private final int timingOfs;

    // pseudo random
    private int x000, x003, birthXc;

    // enemy ai: steps to the target from each cell, for the target cell fieldTarget
    private final int[] dist;
    private final int[] queue;
    private int fieldTarget = -1;

    private static final byte[] TIMING_TBL = {
        0, 0, 0,
        0, 1, 1,
        1, 1, 1,
        1, 2, 1,
        1, 2, 2,
        2, 2, 2,
        2, 2, 3,
        2, 3, 3,
        3, 3, 3,
        3, 3, 4,
        3, 4, 4,
        4, 4, 4
    };

    private static final int[] BIRTH_X_TBL = {
        7, 19, 11, 1, 17, 3, 23, 15
    };

    /**
     * @param level will be fitted to the width
     * @param width 26 or 28
     * @param seed pseudo random seed carried over levels (0 ~ 15)
     * @param timingOfs enemy speed offset 0 (normal) ~ 6 (fast)
     */
    public Engine3d(Level3d level, int width, int seed, int timingOfs) {
        this.width = width;
        this.xr = width - 1;
        this.depth = level.depth();
        this.zb = this.depth - 1;
        this.timingOfs = Math.max(0, Math.min(6, timingOfs));
        this.fg = new byte[width][H][depth];
        this.bg = new byte[width][H][depth];
        this.dist = new int[width * H * depth];
        this.queue = new int[width * H * depth];

        Level3d l = level.fitTo(width);

        x000 = seed % 16;
        x003 = seed % 16;

        enemyNum = 0;
        goldNum = 0;
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < H; y++) {
                for (int z = 0; z < depth; z++) {
                    byte b = l.get(x, y, z);
                    fg[x][y][z] = b;
                    bg[x][y][z] = b;
                    switch (b) {
                    case Tile.RUNNER -> {
                        runnerX = x;
                        runnerY = y;
                        runnerZ = z;
                        fg[x][y][z] = 0;
                    }
                    case Tile.ENEMY -> {
                        fg[x][y][z] = 0;
                        if (enemyNum < ENEMY_MAX) {
                            enemyX[enemyNum] = x;
                            enemyY[enemyNum] = y;
                            enemyZ[enemyNum] = z;
                            enemyNum++;
                        } else {
                            bg[x][y][z] = 0;
                        }
                    }
                    case Tile.GOLD -> {
                        bg[x][y][z] = 0;
                        goldNum++;
                    }
                    default -> {}
                    }
                }
            }
        }

        runnerDir = 1;
        runnerClockY = 2;
        runnerClockX = 2;
        runnerClockZ = 2;

        for (int i = 0; i < ENEMY_MAX; i++) {
            enemyClockY[i] = 2;
            enemyClockX[i] = 2;
            enemyClockZ[i] = 2;
            enemyClockG[i] = 0;
            enemyClockB[i] = 0;
            enemyDir[i] = 1;
        }
        for (int i = enemyNum; i < ENEMY_MAX; i++) {
            enemyX[i] = -1;
            enemyY[i] = -1;
        }

        for (int i = 0; i < HOLE_MAX; i++) {
            holeClock[i] = 0;
            holeY[i] = -1;
            holeX[i] = -1;
            holeZ[i] = -1;
        }

        fallCount = 0;
        digFlg = 0;
        vectH = 0;
        vectV = 0;
        current = 0;
        manStatus = S_STOP;
        hideFlg = true;
        timingIniFlg = true;
    }

    @Override public void setListener(EngineListener listener) {
        this.listener = listener;
    }

    // ---- accessors for the view

    @Override public int width() { return width; }

    @Override public int depth() { return depth; }

    @Override public byte fg(int x, int y, int z) { return getFG(x, y, z); }

    @Override public byte bg(int x, int y, int z) { return getBG(x, y, z); }

    @Override public int goldLeft() { return goldNum; }

    @Override public boolean escapeLaddersShown() { return !hideFlg; }

    @Override public int runnerX() { return runnerX; }
    @Override public int runnerY() { return runnerY; }
    @Override public int runnerZ() { return runnerZ; }
    /** @return x in cell units, 0.0 = the left edge of the board, cell centers are x + 0.5 */
    @Override public double runnerPosX() { return runnerX + 0.5 + (runnerClockX - 2) / 6.0; }
    /** @return y in cell units, 0.0 = the top edge, cell centers are y + 0.5 */
    @Override public double runnerPosY() { return runnerY + 0.5 + (runnerClockY - 2) / 5.0; }
    /** @return z in cell units, 0.0 = the viewer side, cell centers are z + 0.5 */
    @Override public double runnerPosZ() { return runnerZ + 0.5 + (runnerClockZ - 2) / 6.0; }
    /**
     * 1: stop, 2: left, 3: right, 4: up, 5: down, 6: fall, 7: dig left, 8: dig right,
     * 9: away from the viewer, 10: toward the viewer, 11: dig away, 12: dig toward
     */
    @Override public int runnerDir() { return runnerDir; }
    @Override public boolean isDigging() { return manStatus == S_DIG; }
    public boolean isFalling() { return manStatus == S_FALL; }
    /** @return true when the runner hangs on a bar */
    public boolean isHanging() { return getFG(runnerX, runnerY, runnerZ) == Tile.BAR && runnerClockY == 2; }
    public boolean isClimbing() { return getFG(runnerX, runnerY, runnerZ) == Tile.LADDER; }

    @Override public int enemyCount() { return enemyNum; }
    @Override public double enemyPosX(int n) { return enemyX[n] + 0.5 + (enemyClockX[n] - 2) / 6.0; }
    @Override public double enemyPosY(int n) { return enemyY[n] + 0.5 + (enemyClockY[n] - 2) / 5.0; }
    @Override public double enemyPosZ(int n) { return enemyZ[n] + 0.5 + (enemyClockZ[n] - 2) / 6.0; }
    @Override public int enemyZ(int n) { return enemyZ[n]; }
    @Override public int enemyDir(int n) { return enemyDir[n]; }
    /** @return true while the enemy is (re)appearing, it should not be visible */
    @Override public boolean isEnemyAppearing(int n) { return enemyClockB[n] != 0; }
    @Override public boolean isEnemyCarryingGold(int n) { return enemyClockG[n] < 0; }
    @Override public boolean isEnemyTrapped(int n) { return enemyClockG[n] > 0 && enemyClockB[n] == 0; }

    /** @return the pseudo random seed for the next level */
    @Override public int seed() { return x003; }

    /**
     * Sets the input, 3d.
     *
     * @param h -1: left, 0: none, 1: right
     * @param v -1: down, 0: none, 1: up
     * @param d -1: toward the viewer, 0: none, 1: away. used when h is 0 or blocked
     * @param dig -1: dig left, 0: none, 1: dig right
     * @param digD -1: dig toward the viewer, 0: none, 1: dig away. used when dig is 0
     */
    @Override public void setInput(int h, int v, int d, int dig, int digD) {
        vectH = h;
        vectV = v;
        vectD = d;
        digFlg = dig;
        digFlgD = digD;
        if (digFlg != 0 || digFlgD != 0) {
            vectH = 0;
            vectV = 0;
            vectD = 0;
        }
    }

    // ---- main

    /** one frame of game_main */
    @Override public Result frame() {
        enemyBirthX();

        runnerMove();
        if (manStatus == S_DIE) {
            return Result.DIED;
        }

        if (goldNum <= 0) {
            if (hideFlg) {
                showBlock();
            }
            if (runnerY == 0) {
                return Result.CLEARED;
            }
        }

        systemLoop();
        if (manStatus == S_DIE) {
            return Result.DIED;
        }

        enemyMove();
        if (manStatus == S_DIE) {
            return Result.DIED;
        }

        return Result.CONTINUE;
    }

    // ---- layers

    private byte getFG(int x, int y, int z) {
        return (x < 0 || x >= width || y < 0 || y >= H || z < 0 || z >= depth) ? 0 : fg[x][y][z];
    }

    private void setFG(int x, int y, int z, byte b) {
        if (x >= 0 && x < width && y >= 0 && y < H && z >= 0 && z < depth) fg[x][y][z] = b;
    }

    private byte FGr(int x, int y, int z) { return getFG(x + 1, y, z); }

    private byte FGl(int x, int y, int z) { return getFG(x - 1, y, z); }

    private byte getBG(int x, int y, int z) {
        return (x < 0 || x >= width || y < 0 || y >= H || z < 0 || z >= depth) ? 0 : bg[x][y][z];
    }

    private void setBG(int x, int y, int z, byte b) {
        if (x >= 0 && x < width && y >= 0 && y < H && z >= 0 && z < depth) bg[x][y][z] = b;
    }

    private byte BGr(int x, int y, int z) { return getBG(x + 1, y, z); }

    private byte BGl(int x, int y, int z) { return getBG(x - 1, y, z); }

    private void addScore(int points) {
        listener.score(points);
    }

    // ---- runner

    private void runnerMove() {
        byte b1, b2;

        if (manStatus == S_DIG) {
            if (isDug(runnerDir)) {
                runnerPattern(runnerDir);
                digBlock();
                return;
            }

            listener.digCanceled(digX, digY, digZ);
            digX = -1;
            digY = -1;
            digZ = -1;
            digCount = 0;
            manStatus = S_STOP;
        }

        b1 = getFG(runnerX, runnerY, runnerZ);

        if (b1 == 3 || (b1 == 4 && runnerClockY == 2)) {
            manStatus = S_STOP;
        } else if (runnerClockY < 2) {
            manStatus = S_FALL;
        } else {
            if (runnerY < YB) {
                b2 = getBG(runnerX, runnerY + 1, runnerZ);
                if (b2 == 0) {
                    if (fallCount != 0 || enemyDroppingInto(runnerX, runnerY + 1, runnerZ) >= 0) {
                        // an enemy dropping into the hole below works as a floor (as an enemy in a hole does)
                        if (fallCount == 0 && (runnerDir == 3 || runnerDir == 9)) {
                            fallCount = 4;
                        }
                        manStatus = S_STOP;
                    } else {
                        manStatus = S_FALL;
                    }
                } else if (b2 == 1 || b2 == 3 || b2 == 2) {
                    manStatus = S_STOP;
                } else if (b2 == 8) {
                    manStatus = S_STOP;
                    if (runnerDir == 3 || runnerDir == 9) {
                        fallCount = 4;
                    } else {
                        fallCount = 0;
                    }
                } else {
                    manStatus = S_FALL;
                }
            } else {
                manStatus = S_STOP;
            }
        }
        if (manStatus == S_FALL) {
            runnerPattern(6);
            return;
        }

        if (fallCount != 0) {
            fallCount--;
        }

        if (vectV == 1) { // up
            if (b1 == 3 || (runnerClockY > 2 && getFG(runnerX, runnerY + 1, runnerZ) == 3)) {
                b2 = getBG(runnerX, runnerY - 1, runnerZ);
                if (runnerClockY > 2 || (runnerY != 0 && b2 != 1 && b2 != 2 && b2 != 5)) {
                    runnerPattern(4);
                    return;
                }
            }
        } else if (vectV == -1) { // down
            b2 = getBG(runnerX, runnerY + 1, runnerZ);
            if (runnerClockY < 2 || (runnerY != YB && b2 != 1 && b2 != 2)) {
                runnerPattern(5);
                return;
            }
        } else if (digFlg == 1) { // dig right
            if (isDug(8)) {
                manStatus = S_DIG;
                digCount = 0;
                runnerPattern(8);
                digBlock();
                return;
            }
        } else if (digFlg == -1) { // dig left
            if (isDug(7)) {
                manStatus = S_DIG;
                digCount = 0;
                runnerPattern(7);
                digBlock();
                return;
            }
        } else if (digFlgD != 0) { // dig away, toward
            int d = digFlgD > 0 ? 11 : 12;
            if (isDug(d)) {
                manStatus = S_DIG;
                digCount = 0;
                runnerPattern(d);
                digBlock();
                return;
            }
        }
        if (vectH == -1) { // left
            b2 = BGl(runnerX, runnerY, runnerZ);
            if (runnerClockX >= 2 || (runnerX != 0 && b2 != 1 && b2 != 2 && b2 != 5)) {
                runnerPattern(2);
                return;
            }
        } else if (vectH == 1) { // right
            b2 = BGr(runnerX, runnerY, runnerZ);
            if (runnerClockX < 2 || (runnerX != xr && b2 != 1 && b2 != 2 && b2 != 5)) {
                runnerPattern(3);
                return;
            }
        }
        if (vectD == 1) { // away
            b2 = getBG(runnerX, runnerY, runnerZ + 1);
            if (runnerClockZ < 2 || (runnerZ != zb && b2 != 1 && b2 != 2 && b2 != 5)) {
                runnerPattern(9);
                return;
            }
        } else if (vectD == -1) { // toward
            b2 = getBG(runnerX, runnerY, runnerZ - 1);
            if (runnerClockZ > 2 || (runnerZ != 0 && b2 != 1 && b2 != 2 && b2 != 5)) {
                runnerPattern(10);
                return;
            }
        }

        runnerPattern(1);
    }

    private void runnerPattern(int d) {
        // back to the center of the other axes
        int h = 0;
        int v = 0;
        int w = 0;

        if (d >= 4) {
            h = Integer.signum(2 - runnerClockX);
        }
        if (d == 2 || d == 3 || d >= 7) {
            v = Integer.signum(runnerClockY - 2);
        }
        if (d != 1 && d != 9 && d != 10) {
            w = Integer.signum(2 - runnerClockZ);
        }

        byte b = getFG(runnerX, runnerY, runnerZ);

        if (d == 4 || v == 1) {
            if (runnerClockY != 0) {
                runnerClockY--;
            } else {
                if (b == 1) {
                    b = 0;
                }
                setBG(runnerX, runnerY, runnerZ, b);
                runnerY--;
                runnerClockY = 4;
            }
        }

        if (d == 5 || d == 6) {
            if (runnerClockY != 4) {
                runnerClockY++;
            } else {
                if (b == 1) {
                    b = 0;
                }
                setBG(runnerX, runnerY, runnerZ, b);
                runnerY++;
                runnerClockY = 0;
            }
        }

        if (d == 2 || h == -1) {
            if (runnerClockX <= 0) {
                if (b == 1) {
                    b = 0;
                }
                setBG(runnerX, runnerY, runnerZ, b);
                runnerX--;
                runnerClockX = 5;
            } else {
                runnerClockX--;
            }
        }
        if (d == 3 || h == 1) {
            if (runnerClockX >= 5) {
                if (b == 1) {
                    b = 0;
                }
                setBG(runnerX, runnerY, runnerZ, b);
                runnerX++;
                runnerClockX = 0;
            } else {
                runnerClockX++;
            }
        }

        if (d == 10 || w == -1) {
            if (runnerClockZ <= 0) {
                if (b == 1) {
                    b = 0;
                }
                setBG(runnerX, runnerY, runnerZ, b);
                runnerZ--;
                runnerClockZ = 5;
            } else {
                runnerClockZ--;
            }
        }
        if (d == 9 || w == 1) {
            if (runnerClockZ >= 5) {
                if (b == 1) {
                    b = 0;
                }
                setBG(runnerX, runnerY, runnerZ, b);
                runnerZ++;
                runnerClockZ = 0;
            } else {
                runnerClockZ++;
            }
        }

        setBG(runnerX, runnerY, runnerZ, Tile.RUNNER);

        if (b == 7 && runnerClockX == 2 && runnerClockY == 2 && runnerClockZ == 2) {
            goldNum--;
            setFG(runnerX, runnerY, runnerZ, (byte) 0);
            listener.goldCollected(runnerX, runnerY, runnerZ);
            addScore(250);
        }

        // sprite collision (putBlock_r in the original)
        for (int n = 0; n < enemyNum; n++) {
            if (enemyClockB[n] == 0 && touches(n)) {
                manStatus = S_DIE;
            }
        }

        runnerDir = d;
    }

    /**
     * @return the enemy falling into the dug hole at (x, y, z), still partly above it, or -1
     */
    private int enemyDroppingInto(int x, int y, int z) {
        if (getFG(x, y, z) != Tile.BRICK || getBG(x, y, z) == Tile.BRICK) {
            return -1;
        }
        byte above = getFG(x, y - 1, z);
        for (int n = 0; n < enemyNum; n++) {
            if (enemyClockB[n] != 0 || enemyX[n] != x || enemyZ[n] != z || enemyClockG[n] > 0) {
                continue;
            }
            if (enemyY[n] == y && enemyDir[n] == 6) {
                return n;
            }
            // above the hole: falling, or just stepped over it and falls next
            if (enemyY[n] == y - 1 && enemyClockY[n] >= 2 && enemyDir[n] != 4
                    && above != Tile.LADDER && above != Tile.BAR) {
                return n;
            }
        }
        return -1;
    }

    /** the runner walks over the head of an enemy dropping into a hole, it does not touch him */
    private boolean droppingUnderRunner(int n) {
        return runnerClockY == 2 && enemyDroppingInto(enemyX[n], runnerY + 1, enemyZ[n]) == n;
    }

    private boolean touches(int n) {
        if (droppingUnderRunner(n)) {
            return false;
        }
        int tx = Math.abs((enemyX[n] - runnerX) * 6 + enemyClockX[n] - runnerClockX);
        int ty = Math.abs((enemyY[n] - runnerY) * 5 + enemyClockY[n] - runnerClockY);
        int tz = Math.abs((enemyZ[n] - runnerZ) * 6 + enemyClockZ[n] - runnerClockZ);
        if (tx < 3 && ty < 3 && tz < 3) {
            return true;
        }
        // moving along one axis centers the other one, so an enemy could never reach the runner at a cell corner
        return ty < 3 && tx <= 3 && tz <= 3
                && enemyX[n] == runnerX && enemyY[n] == runnerY && enemyZ[n] == runnerZ;
    }

    private boolean isDug(int d) {
        int b;

        if (d == 7) {
            if (runnerY < YB && runnerX > 0) {
                if (BGl(runnerX, runnerY + 1, runnerZ) == 1) {
                    b = BGl(runnerX, runnerY, runnerZ);
                    if (b == 0 || (b == 6 && hideFlg)) {
                        return FGl(runnerX, runnerY, runnerZ) != 7;
                    }
                }
            }
        } else if (d == 8) {
            if (runnerY < YB && runnerX < xr) {
                if (BGr(runnerX, runnerY + 1, runnerZ) == 1) {
                    b = BGr(runnerX, runnerY, runnerZ);
                    if (b == 0 || (b == 6 && hideFlg)) {
                        return FGr(runnerX, runnerY, runnerZ) != 7;
                    }
                }
            }
        } else if (d == 11 || d == 12) {
            int z = d == 11 ? runnerZ + 1 : runnerZ - 1;
            if (runnerY < YB && z >= 0 && z < depth) {
                if (getBG(runnerX, runnerY + 1, z) == 1) {
                    b = getBG(runnerX, runnerY, z);
                    if (b == 0 || (b == 6 && hideFlg)) {
                        return getFG(runnerX, runnerY, z) != 7;
                    }
                }
            }
        }

        return false;
    }

    private void digBlock() {
        int x = runnerX + (runnerDir == 7 ? -1 : runnerDir == 8 ? 1 : 0);
        int z = runnerZ + (runnerDir == 12 ? -1 : runnerDir == 11 ? 1 : 0);

        if (digCount == 12) {
            setBG(x, runnerY + 1, z, (byte) 0);
            manStatus = S_NONE;
            digX = -1;
            digY = -1;
            digZ = -1;

            int i;
            for (i = 0; i < HOLE_MAX; i++) {
                if (holeClock[i] == 0) {
                    break;
                }
            }
            if (i < HOLE_MAX) {
                holeX[i] = x;
                holeY[i] = runnerY + 1;
                holeZ[i] = z;
                holeClock[i] = 202;
            }
            listener.dug(x, runnerY + 1, z);
            return;
        }

        digX = x;
        digY = runnerY + 1;
        digZ = z;
        listener.digging(digX, digY, digZ, digCount);
        digCount++;
    }

    // ---- system

    private void systemLoop() {
        if (enemyNum > 0) {
            enemyBirth();
        }

        for (int i = 0; i < HOLE_MAX; i++) {
            if (holeClock[i] != 0) {
                holeClock[i]--;

                if (holeClock[i] == 0) {
                    reliveBlock(i);
                } else if (holeClock[i] == 20) {
                    listener.holeClosing(holeX[i], holeY[i], holeZ[i], 1);
                } else if (holeClock[i] == 10) {
                    listener.holeClosing(holeX[i], holeY[i], holeZ[i], 2);
                }
            }
        }
    }

    private void showBlock() {
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < width; x++) {
                for (int z = 0; z < depth; z++) {
                    if (getFG(x, y, z) == 6) {
                        setFG(x, y, z, (byte) 3);
                        if (getBG(x, y, z) != 8) {
                            setBG(x, y, z, (byte) 3);
                        }
                    }
                }
            }
        }
        hideFlg = false;
        fieldTarget = -1;
        listener.escapeLaddersShown();
    }

    private void reliveBlock(int n) {
        int x = holeX[n];
        int y = holeY[n];
        int z = holeZ[n];

        int b = getBG(x, y, z);

        if (b != 0) {
            if (b == 9) {
                manStatus = S_DIE;
                setBG(x, y, z, (byte) 1);
                listener.holeClosed(x, y, z);
            } else if (b == 8) {
                setFG(x, y, z, (byte) 1);
                setBG(x, y, z, (byte) 1);
                listener.holeClosed(x, y, z);

                for (int i = 0; i < enemyNum; i++) {
                    if (enemyX[i] == x && enemyY[i] == y && enemyZ[i] == z) {
                        if (enemyClockG[i] < 0) {
                            goldNum--;
                        }

                        listener.enemyKilled(i, x, y, z);

                        int ty = 1;
                        int tx;
                        x000 = tx = enemyBirthX();

                        z = Math.floorMod(z + tx * 5 + 3, depth);
                        while (getFG(tx, ty, z) != 0) {
                            tx = enemyBirthX();
                            if (tx == x000) {
                                ty++;
                                if (ty > YB) {
                                    ty--;
                                    break;
                                }
                            }
                        }

                        enemyClockB[i] = 20;
                        enemyX[i] = tx;
                        enemyY[i] = ty;
                        enemyZ[i] = z;
                        enemyClockY[i] = 2;
                        enemyClockX[i] = 2;
                        enemyClockZ[i] = 2;
                        enemyClockG[i] = 127;
                        listener.enemyReborn(i);
                        addScore(75);
                        break;
                    }
                }
            } else if (b == 7) {
                goldNum--;
            } else {
                // something else is there (e.g. a revealed ladder), just restore
                setBG(x, y, z, (byte) 1);
                listener.holeClosed(x, y, z);
            }
        } else {
            setBG(x, y, z, (byte) 1);
            listener.holeClosed(x, y, z);
        }
    }

    // ---- enemies

    private int enemyBirthX() {
        x003 += BIRTH_X_TBL[birthXc];
        while (x003 > xr) {
            x003 -= width;
        }
        if (x003 == x000) {
            birthXc = (birthXc + 1) % 8;
        }
        return x003;
    }

    private void enemyBirth() {
        for (int i = 0; i < enemyNum; i++) {
            if (enemyClockB[i] != 0) {
                enemyClockG[i] = 127;
                enemyClockB[i]--;
                if (enemyClockB[i] == 0) {
                    if (getBG(enemyX[i], enemyY[i], enemyZ[i]) != 0) {
                        enemyClockB[i]++;
                    } else {
                        setBG(enemyX[i], enemyY[i], enemyZ[i], (byte) 8);
                        enemyClockG[i] = 0;
                        listener.enemyAppeared(i);
                    }
                }
            }
        }
    }

    private void lostGold(int n) {
        int y = enemyY[n];
        int x = enemyX[n];
        int z = enemyZ[n];

        if (enemyClockG[n] < 0) {
            enemyClockG[n]++;

            if (enemyClockG[n] == 0) {
                if (getFG(x, y, z) == 0) {
                    int b = getFG(x, y + 1, z);
                    if (y == YB || b == 1 || b == 2 || b == 3) {
                        setFG(x, y, z, (byte) 7);
                        listener.goldDropped(x, y, z);
                    } else {
                        enemyClockG[n]--;
                    }
                } else {
                    enemyClockG[n]--;
                }
            }
        }
    }

    private void enemyMove() {
        if (timingIniFlg) {
            timingCount = 0;
            timingStart = Math.min(enemyNum + timingOfs, TIMING_TBL.length / 3 - 1) * 3;
        }

        if (enemyNum > 0) {
            timingCount++;
            if (timingCount >= 3) {
                timingCount = 0;
            }
            int t = TIMING_TBL[timingCount + timingStart];

            while (t > 0) {
                t--;

                if (enemyClockG[current] > 0) {
                    enemyClockG[current]--;

                    if (enemyClockG[current] <= 13) {
                        if (enemyClockG[current] > 7) {
                            switch (enemyClockG[current]) {
                            case 8, 9, 12 -> enemyPattern(current, 2);
                            default -> enemyPattern(current, 3);
                            }
                        } else if (enemyClockG[current] == 0) {
                            if (enemyDir[current] == 1) {
                                if (getFG(enemyX[current], enemyY[current], enemyZ[current]) == 1) {
                                    enemyClockG[current] = 7;
                                }
                            }
                            enemyPattern(current, chase(current));
                        } else {
                            enemyPattern(current, chase(current));
                        }
                    } else {
                        if (enemyClockB[current] != 0) {
                            current++;
                            if (current >= enemyNum) {
                                current = 0;
                            }
                            continue;
                        }
                        enemyPattern(current, 1);
                    }
                } else {
                    enemyPattern(current, chase(current));
                }

                if (manStatus == S_DIE) {
                    return;
                }

                if (enemyDir[current] == 6) {
                    int x = enemyX[current];
                    int y = enemyY[current];
                    int z = enemyZ[current];

                    if (enemyClockY[current] == 2) {
                        if (getFG(x, y, z) == 1) {
                            if (enemyClockG[current] <= 0) {
                                if (enemyClockG[current] < 0) {
                                    goldNum--;
                                }
                                enemyClockG[current] = 42;
                                listener.enemyTrapped(current);
                                addScore(75);
                            }
                        }
                    } else if (enemyClockY[current] == 0) {
                        if (y == runnerY && x == runnerX && z == runnerZ) {
                            manStatus = S_DIE;
                            return;
                        }
                        if (getFG(x, y, z) == 1) {
                            if (enemyClockG[current] < 0) {
                                enemyClockG[current] = 0;

                                if (getFG(x, y - 1, z) == 0) {
                                    setFG(x, y - 1, z, (byte) 7);
                                    listener.goldDropped(x, y - 1, z);
                                } else {
                                    goldNum--;
                                }
                            }
                        }
                    }
                }

                current++;
                if (current >= enemyNum) {
                    current = 0;
                }
            }
        }

        timingIniFlg = false;
    }

    private void enemyPattern(int n, int d) {
        byte b;

        int h = 0;
        int v = 0;
        int w = 0;

        int cy = enemyClockY[n];
        int cx = enemyClockX[n];
        int cz = enemyClockZ[n];

        int y = enemyY[n];
        int x = enemyX[n];
        int z = enemyZ[n];

        if (isEnemyBlocked(n, d)) {
            d = 1;
        }

        // back to the center of the other axes
        if (d == 4 || d == 5 || d == 6 || d == 9 || d == 10) {
            h = Integer.signum(2 - cx);
        }
        if (d == 2 || d == 3 || d == 9 || d == 10) {
            v = Integer.signum(cy - 2);
        }
        if (d >= 2 && d <= 6) {
            w = Integer.signum(2 - cz);
        }

        b = getFG(x, y, z);

        if (d == 4 || v == 1) {
            if (cy != 0) {
                enemyClockY[n]--;
            } else {
                enemyClockY[n] = 4;
                lostGold(n);
                if (b == 1) {
                    b = 0;
                }
                setBG(x, y, z, b);
                enemyY[n]--;
                y = enemyY[n];
                setBG(x, y, z, (byte) 8);
            }
        }

        if (d == 5 || d == 6 || v == -1) {
            if (cy != 4) {
                enemyClockY[n]++;
            } else {
                enemyClockY[n] = 0;
                if (d != 6) {
                    lostGold(n);
                }
                if (b == 1) {
                    b = 0;
                }
                setBG(x, y, z, b);
                enemyY[n]++;
                y = enemyY[n];
                setBG(x, y, z, (byte) 8);
            }
        }

        if (d == 2 || h == -1) {
            if (cx <= 0) {
                enemyClockX[n] = 5;
                lostGold(n);
                if (b == 1) {
                    b = 0;
                }
                setBG(x, y, z, b);
                enemyX[n]--;
                x = enemyX[n];
                setBG(x, y, z, (byte) 8);
            } else {
                enemyClockX[n]--;
            }
        }

        if (d == 3 || h == 1) {
            if (cx >= 5) {
                enemyClockX[n] = 0;
                lostGold(n);
                if (b == 1) {
                    b = 0;
                }
                setBG(x, y, z, b);
                enemyX[n]++;
                x = enemyX[n];
                setBG(x, y, z, (byte) 8);
            } else {
                enemyClockX[n]++;
            }
        }

        if (d == 10 || w == -1) {
            if (cz <= 0) {
                enemyClockZ[n] = 5;
                lostGold(n);
                if (b == 1) {
                    b = 0;
                }
                setBG(x, y, z, b);
                enemyZ[n]--;
                z = enemyZ[n];
                setBG(x, y, z, (byte) 8);
            } else {
                enemyClockZ[n]--;
            }
        }

        if (d == 9 || w == 1) {
            if (cz >= 5) {
                enemyClockZ[n] = 0;
                lostGold(n);
                if (b == 1) {
                    b = 0;
                }
                setBG(x, y, z, b);
                enemyZ[n]++;
                z = enemyZ[n];
                setBG(x, y, z, (byte) 8);
            } else {
                enemyClockZ[n]++;
            }
        }

        cx = enemyClockX[n];
        cy = enemyClockY[n];
        cz = enemyClockZ[n];

        if (b == 7 && cx == 2 && cy == 2 && cz == 2) {
            if (enemyClockG[n] >= 0 && x003 < 14) {
                enemyClockG[n] = -25 - x003;
                setFG(x, y, z, (byte) 0);
                listener.enemyTookGold(n, x, y, z);
            }
        }

        if (touches(n)) {
            manStatus = S_DIE;
        }

        enemyDir[n] = d;
    }

    /** @return true when the enemy cannot move to the direction */
    private boolean isEnemyBlocked(int n, int d) {
        int x = enemyX[n];
        int y = enemyY[n];
        int z = enemyZ[n];
        byte b;

        switch (d) {
        case 2:
            b = BGl(x, y, z);
            return enemyClockX[n] <= 1 && (x <= 0 || b == 1 || b == 8 || b == 2 || FGl(x, y, z) == 5);
        case 3:
            b = BGr(x, y, z);
            return enemyClockX[n] >= 3 && (x >= xr || b == 1 || b == 8 || b == 2 || FGr(x, y, z) == 5);
        case 4:
            b = getBG(x, y - 1, z);
            return enemyClockY[n] <= 2 && (y <= 0 || b == 1 || b == 2 || b == 8 || b == 5);
        case 5, 6:
            b = getBG(x, y + 1, z);
            return enemyClockY[n] >= 2 && (y >= YB || b == 1 || b == 2 || b == 8);
        case 9:
            b = getBG(x, y, z + 1);
            return enemyClockZ[n] >= 3 && (z >= zb || b == 1 || b == 8 || b == 2 || getFG(x, y, z + 1) == 5);
        case 10:
            b = getBG(x, y, z - 1);
            return enemyClockZ[n] <= 1 && (z <= 0 || b == 1 || b == 8 || b == 2 || getFG(x, y, z - 1) == 5);
        default:
            return false;
        }
    }

    // ---- enemy ai

    private static final int FAR = Integer.MAX_VALUE;
    private static final int[] DIRS = {2, 3, 9, 10, 4, 5};

    private static int dx(int d) { return d == 2 ? -1 : d == 3 ? 1 : 0; }

    private static int dy(int d) { return d == 4 ? -1 : d == 5 || d == 6 ? 1 : 0; }

    private static int dz(int d) { return d == 10 ? -1 : d == 9 ? 1 : 0; }

    private int cell(int x, int y, int z) { return (y * depth + z) * width + x; }

    private boolean inside(int x, int y, int z) {
        return x >= 0 && x < width && y >= 0 && y < H && z >= 0 && z < depth;
    }

    /** something to stand on or to hang on, dug holes count as bricks */
    private boolean supported(int x, int y, int z) {
        byte b = getFG(x, y, z);
        if (y == YB || b == 3 || b == 4) {
            return true;
        }
        b = getFG(x, y + 1, z);
        return b == 1 || b == 2 || b == 3;
    }

    /** @return true if an enemy in the cell can go one cell to the direction, other enemies are ignored */
    private boolean canGo(int x, int y, int z, int d) {
        int tx = x + dx(d);
        int ty = y + dy(d);
        int tz = z + dz(d);
        if (!inside(tx, ty, tz)) {
            return false;
        }
        byte to = getFG(tx, ty, tz);
        if (to == 1 || to == 2 || (to == 5 && d != 5)) {
            return false;
        }
        return d == 5 || (supported(x, y, z) && (d != 4 || getFG(x, y, z) == 3));
    }

    /** computes {@link #dist}, the steps from every cell to the place where the runner is or will land */
    private void updateField() {
        int ty = runnerY;
        if (getFG(runnerX, ty, runnerZ) == 1) {
            ty--; // in a hole
        }
        while (!supported(runnerX, ty, runnerZ)) {
            ty++;
        }
        int target = cell(runnerX, ty, runnerZ);
        if (target == fieldTarget) {
            return;
        }
        fieldTarget = target;
        java.util.Arrays.fill(dist, FAR);
        int head = 0;
        int tail = 0;
        dist[target] = 0;
        queue[tail++] = target;
        while (head < tail) {
            int c = queue[head++];
            int x = c % width;
            int z = c / width % depth;
            int y = c / width / depth;
            for (int d : DIRS) {
                // the cell from which d leads here
                int px = x - dx(d);
                int py = y - dy(d);
                int pz = z - dz(d);
                if (!inside(px, py, pz)) {
                    continue;
                }
                byte from = getFG(px, py, pz);
                int p = cell(px, py, pz);
                if (from != 1 && from != 2 && dist[p] == FAR && canGo(px, py, pz, d)) {
                    dist[p] = dist[c] + 1;
                    queue[tail++] = p;
                }
            }
        }
    }

    /** the direction for the next step of an enemy */
    private int chase(int n) {
        int x = enemyX[n];
        int y = enemyY[n];
        int z = enemyZ[n];
        byte here = getFG(x, y, z);

        if (enemyClockG[n] > 0) {
            if (here == 1) {
                return 4; // out of the hole
            }
        } else if (here != 3 && (here != 4 || enemyClockY[n] != 2)) {
            if (enemyClockY[n] < 2) {
                return 6;
            }
            if (y < YB) {
                byte b = getBG(x, y + 1, z);
                if (b != 1 && b != 2 && b != 8 && b != 3) {
                    return 6;
                }
            }
        }

        updateField();
        int current = enemyDir[n];
        int steps = dist[cell(x, y, z)];

        if (steps == 0) {
            int cx = runnerClockX - enemyClockX[n];
            int cz = runnerClockZ - enemyClockZ[n];
            if (x != runnerX || z != runnerZ || (cx == 0 && cz == 0)) {
                return 1;
            }
            return Math.abs(cx) >= Math.abs(cz) ? (cx > 0 ? 3 : 2) : (cz > 0 ? 9 : 10);
        }

        // turn in the center of a cell only
        boolean center = enemyClockX[n] == 2 && enemyClockY[n] == 2 && enemyClockZ[n] == 2;
        boolean go = isWalk(current) && canGo(x, y, z, current) && !isEnemyBlocked(n, current);
        if (!center && go) {
            return current;
        }
        if (steps == FAR) {
            return approach(n);
        }

        // go straight for some cells, a runner stepping aside again and again would hold him off otherwise
        if (go && enemyStraight[n] > 0 && leads(x, y, z, current, steps)) {
            enemyStraight[n]--;
            return current;
        }
        // close the shorter distance first: the last part is a long straight one, where he can be trapped
        int best = 1;
        int bestLength = FAR;
        boolean bestFree = false;
        for (int d : DIRS) {
            if (!canGo(x, y, z, d) || !leads(x, y, z, d, steps)) {
                continue;
            }
            boolean free = !isEnemyBlocked(n, d);
            int length = d == 2 || d == 3 ? Math.abs(runnerX - x) : d >= 9 ? Math.abs(runnerZ - z) : 0;
            if (best == 1 || (free && !bestFree) || (free == bestFree && length < bestLength)) {
                best = d;
                bestLength = length;
                bestFree = free;
            }
        }
        if (best != current) {
            enemyStraight[n] = STRAIGHT;
        }
        return best;
    }

    private static boolean isWalk(int d) { return d == 2 || d == 3 || d == 4 || d == 5 || d == 9 || d == 10; }

    private boolean leads(int x, int y, int z, int d, int steps) {
        return dist[cell(x + dx(d), y + dy(d), z + dz(d))] < steps;
    }

    /** there is no way to the runner: goes to the nearest place which can be reached */
    private int approach(int n) {
        int start = cell(enemyX[n], enemyY[n], enemyZ[n]);
        int[] first = new int[dist.length];
        int[] q = new int[dist.length];
        int head = 0;
        int tail = 0;
        first[start] = 1;
        q[tail++] = start;
        int best = FAR;
        int bestDir = 1;
        while (head < tail) {
            int c = q[head++];
            int x = c % width;
            int z = c / width % depth;
            int y = c / width / depth;
            int d2 = Math.abs(x - runnerX) + Math.abs(z - runnerZ) + 3 * Math.abs(y - runnerY);
            if (d2 < best) {
                best = d2;
                bestDir = first[c];
            }
            for (int d : DIRS) {
                if (canGo(x, y, z, d)) {
                    int t = cell(x + dx(d), y + dy(d), z + dz(d));
                    if (first[t] == 0) {
                        first[t] = c == start ? d : first[c];
                        q[tail++] = t;
                    }
                }
            }
        }
        return bestDir;
    }

    /** debug dump, the slice of the runner */
    public String dump() {
        StringBuilder sb = new StringBuilder();
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < width; x++) {
                byte f = fg[x][y][runnerZ];
                char c = Tile.toChar(f);
                if (f == Tile.BRICK && bg[x][y][runnerZ] != Tile.BRICK) {
                    c = '.';
                }
                if (x == runnerX && y == runnerY) {
                    c = '&';
                }
                for (int i = 0; i < enemyNum; i++) {
                    if (enemyX[i] == x && enemyY[i] == y && enemyZ[i] == runnerZ && enemyClockB[i] == 0) {
                        c = '0';
                    }
                }
                sb.append(c);
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
