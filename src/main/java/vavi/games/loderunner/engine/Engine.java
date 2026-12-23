/*
 * Copyright (c) 1997, 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.engine;


/**
 * Headless lode runner game engine.
 * <p>
 * The movement, dig and enemy logic is a port of {@code vavi.games.lodeRunner.LodeRunner}
 * (which was ported from the 8086 assembly in 1997) with the rendering removed
 * and the board width parameterized (26: PC-8801/9801, 28: Apple II).
 * <p>
 * coordinates: x 0 ~ width-1, y 0 (top) ~ 15 (bottom).
 * sub cell clocks: horizontal 0 ~ 5 (2 is the center), vertical 0 ~ 4 (2 is the center).
 * <p>
 * two layers like the original:
 * <ul>
 * <li>fg: static level (bricks stay bricks even when dug, gold is removed when taken)</li>
 * <li>bg: dynamic layer (dug bricks become space, {@link Tile#ENEMY} / {@link Tile#RUNNER} occupancy)</li>
 * </ul>
 * <p>
 * 3d: the level is extruded to {@code depth} slices, z 0 (toward the viewer) ~ depth-1. every slice has the same terrain,
 * the runner, the enemies and each gold are in one slice, a hole is dug in one slice only.
 * the sub cell clock of z works like the horizontal one. each slice obeys the 2d rules, so with depth 1
 * the engine is exactly the original.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 1.10 970928 nsano port to java <br>
 *          2.00 2026-11-23 nsano headless, for minecraft <br>
 *          3.00 2026-12-23 nsano depth <br>
 */
public final class Engine {

    public enum Result { CONTINUE, DIED, CLEARED }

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
    /** see {@link #chase} */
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
    /** 3d: cells to go before changing the slice again */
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

    // search work
    private int currentDir, currentDiff, currentX, currentY, currentZ, searchXl, searchXr, dirc;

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

    /** 2d */
    public Engine(Level level, int width, int seed, int timingOfs) {
        this(level, width, 1, seed, timingOfs);
    }

    /**
     * @param level will be fitted to the width
     * @param width 26 or 28
     * @param depth number of slices, 1: 2d
     * @param seed pseudo random seed carried over levels (0 ~ 15)
     * @param timingOfs enemy speed offset 0 (normal) ~ 6 (fast)
     */
    public Engine(Level level, int width, int depth, int seed, int timingOfs) {
        this.width = width;
        this.xr = width - 1;
        this.depth = Math.max(1, depth);
        this.zb = this.depth - 1;
        this.timingOfs = Math.max(0, Math.min(6, timingOfs));
        this.fg = new byte[width][H][this.depth];
        this.bg = new byte[width][H][this.depth];

        Level l = level.fitTo(width);

        x000 = seed % 16;
        x003 = seed % 16;

        enemyNum = 0;
        goldNum = 0;
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < H; y++) {
                byte b = l.get(x, y);
                switch (b) {
                case Tile.RUNNER -> {
                    runnerX = x;
                    runnerY = y;
                    runnerZ = this.depth / 2;
                }
                case Tile.ENEMY -> {
                    if (enemyNum < ENEMY_MAX) {
                        enemyX[enemyNum] = x;
                        enemyY[enemyNum] = y;
                        enemyZ[enemyNum] = sliceOf(x, y);
                        enemyNum++;
                    } else {
                        b = Tile.SPACE;
                    }
                }
                case Tile.GOLD -> goldNum++;
                }
                switch (b) {
                // in one slice only
                case Tile.GOLD -> fg[x][y][sliceOf(x, y)] = b;
                case Tile.ENEMY -> fg[x][y][sliceOf(x, y)] = b;
                case Tile.RUNNER -> fg[x][y][runnerZ] = b;
                default -> java.util.Arrays.fill(fg[x][y], b);
                }
            }
        }

        // init_level
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < H; y++) {
                for (int z = 0; z < this.depth; z++) {
                    bg[x][y][z] = fg[x][y][z];
                    if (fg[x][y][z] == Tile.GOLD) {
                        bg[x][y][z] = 0;
                    }
                    if (fg[x][y][z] == Tile.ENEMY || fg[x][y][z] == Tile.RUNNER) {
                        fg[x][y][z] = 0;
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

    /** spreads gold and enemies over the slices, always the same for a level position */
    private int sliceOf(int x, int y) {
        return Math.floorMod((x * 73 + y * 151) * 0x9E3779B1 >>> 16, depth);
    }

    public void setListener(EngineListener listener) {
        this.listener = listener;
    }

    // ---- accessors for the view

    public int width() { return width; }

    public int depth() { return depth; }

    public byte fg(int x, int y, int z) { return getFG(x, y, z); }

    public byte bg(int x, int y, int z) { return getBG(x, y, z); }

    public int goldLeft() { return goldNum; }

    public boolean escapeLaddersShown() { return !hideFlg; }

    public int runnerX() { return runnerX; }
    public int runnerY() { return runnerY; }
    public int runnerZ() { return runnerZ; }
    /** @return x in cell units, 0.0 = the left edge of the board, cell centers are x + 0.5 */
    public double runnerPosX() { return runnerX + 0.5 + (runnerClockX - 2) / 6.0; }
    /** @return y in cell units, 0.0 = the top edge, cell centers are y + 0.5 */
    public double runnerPosY() { return runnerY + 0.5 + (runnerClockY - 2) / 5.0; }
    /** @return z in cell units, 0.0 = the viewer side, cell centers are z + 0.5 */
    public double runnerPosZ() { return runnerZ + 0.5 + (runnerClockZ - 2) / 6.0; }
    /**
     * 1: stop, 2: left, 3: right, 4: up, 5: down, 6: fall, 7: dig left, 8: dig right,
     * 9: away from the viewer, 10: toward the viewer, 11: dig away, 12: dig toward
     */
    public int runnerDir() { return runnerDir; }
    public boolean isDigging() { return manStatus == S_DIG; }
    public boolean isFalling() { return manStatus == S_FALL; }
    /** @return true when the runner hangs on a bar */
    public boolean isHanging() { return getFG(runnerX, runnerY, runnerZ) == Tile.BAR && runnerClockY == 2; }
    public boolean isClimbing() { return getFG(runnerX, runnerY, runnerZ) == Tile.LADDER; }

    public int enemyCount() { return enemyNum; }
    public double enemyPosX(int n) { return enemyX[n] + 0.5 + (enemyClockX[n] - 2) / 6.0; }
    public double enemyPosY(int n) { return enemyY[n] + 0.5 + (enemyClockY[n] - 2) / 5.0; }
    public double enemyPosZ(int n) { return enemyZ[n] + 0.5 + (enemyClockZ[n] - 2) / 6.0; }
    public int enemyZ(int n) { return enemyZ[n]; }
    public int enemyDir(int n) { return enemyDir[n]; }
    /** @return true while the enemy is (re)appearing, it should not be visible */
    public boolean isEnemyAppearing(int n) { return enemyClockB[n] != 0; }
    public boolean isEnemyCarryingGold(int n) { return enemyClockG[n] < 0; }
    public boolean isEnemyTrapped(int n) { return enemyClockG[n] > 0 && enemyClockB[n] == 0; }

    /** @return the pseudo random seed for the next level */
    public int seed() { return x003; }

    /**
     * Sets the input.
     *
     * @param h -1: left, 0: none, 1: right
     * @param v -1: down, 0: none, 1: up
     * @param dig -1: dig left, 0: none, 1: dig right
     */
    public void setInput(int h, int v, int dig) {
        setInput(h, v, 0, dig, 0);
    }

    /**
     * Sets the input, 3d.
     *
     * @param h -1: left, 0: none, 1: right
     * @param v -1: down, 0: none, 1: up
     * @param d -1: toward the viewer, 0: none, 1: away. used when h is 0 or blocked
     * @param dig -1: dig left, 0: none, 1: dig right
     * @param digD -1: dig toward the viewer, 0: none, 1: dig away. used when dig is 0
     */
    public void setInput(int h, int v, int d, int dig, int digD) {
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
    public Result frame() {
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
        return depth > 1 && ty < 3 && tx <= 3 && tz <= 3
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
                        enemyClockY[i] = 2;
                        enemyClockX[i] = 2;
                        enemyClockZ[i] = 2;
                        enemyClockG[i] = 127;
                        listener.enemyReborn(i);
                        addScore(75);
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

    /**
     * 3d enemy ai: {@link #runnerSearch} works in the slice of the enemy, this decides when to change the slice.
     * the enemy enters the slice of the runner first and then comes straight along it, so he can be trapped by digging
     * as in 2d. after that he keeps going for {@link #STRAIGHT} cells before following the runner to another slice,
     * otherwise stepping back and forth in depth would hold him off forever.
     */
    private int chase(int n) {
        int d = runnerSearch(n);
        int dz = runnerZ - enemyZ[n];
        if (dz == 0) {
            enemyStraight[n] = STRAIGHT;
            return d;
        }
        if (d == 6) {
            return d;
        }
        if (enemyClockG[n] > 0 && getFG(enemyX[n], enemyY[n], enemyZ[n]) == 1) {
            return d; // climbing out of a hole
        }
        int toward = dz > 0 ? 9 : 10;
        if (isEnemyBlocked(n, toward)) {
            return d;
        }
        if (d == 1 || isEnemyBlocked(n, d)) {
            return toward;
        }
        // do not change the axis between two cells
        if (enemyClockZ[n] != 2) {
            return toward;
        }
        if (enemyClockX[n] != 2 || enemyClockY[n] != 2) {
            return d;
        }
        // in the center of a cell
        if (enemyStraight[n] > 0 && (enemyX[n] != runnerX || enemyY[n] != runnerY)) {
            enemyStraight[n]--;
            return d;
        }
        return toward;
    }

    private int runnerSearch(int n) {
        byte b1;

        int x = enemyX[n];
        int y = enemyY[n];
        int z = enemyZ[n];

        byte b2 = getFG(x, y, z);

        if (enemyClockG[n] > 0) {
            if (b2 == 1) {
                return 4;
            }
        } else {
            if (b2 != 3) {
                if (b2 != 4 || enemyClockY[n] != 2) {
                    if (enemyClockY[n] < 2) {
                        return 6;
                    }
                    if (y < YB) {
                        b1 = getBG(x, y + 1, z);
                        if (b1 == 0 || b1 == 9) {
                            return 6;
                        }
                        if (b1 != 1 && b1 != 2 && b1 != 8 && b1 != 3) {
                            return 6;
                        }
                    }
                }
            }
        }

        if (y == runnerY) {
            while (x != runnerX) {
                if (y < YB) {
                    b1 = getFG(x, y + 1, z);
                } else {
                    b1 = 2;
                }

                b2 = getFG(x, y, z);

                if (b2 != 3 && b2 != 4 && b1 != 2 && b1 != 3 && b1 != 1 && b1 != 8) {
                    break;
                }

                if (x < runnerX) {
                    x++;
                } else if (x > runnerX) {
                    x--;
                }
            }

            if (x == runnerX) {
                if (enemyX[n] < runnerX) {
                    return 3;
                } else if (enemyX[n] > runnerX) {
                    return 2;
                } else if (enemyClockX[n] < runnerClockX) {
                    return 3;
                } else {
                    return 2;
                }
            }
        }

        return searchDir(n);
    }

    private int searchDir(int n) {
        byte b1, b2;

        int x = enemyX[n];
        int y = enemyY[n];
        currentDir = 1;
        currentDiff = 255;
        currentX = x;
        currentY = y;
        currentZ = enemyZ[n];

        while (x > 0) {
            b1 = BGl(x, y, currentZ);
            if (b1 == 1 || b1 == 2) {
                break;
            }
            if (b1 == 3 || b1 == 4 || y == YB) {
                x--;
                continue;
            }
            b2 = FGl(x, y + 1, currentZ);
            if (b2 == 1 || b2 == 2) {
                x--;
                continue;
            }
            if (b2 != 3) {
                x--;
                break;
            }
            x--;
        }

        searchXl = x;

        x = currentX;

        while (x < xr) {
            b1 = BGr(x, y, currentZ);
            if (b1 == 1 || b1 == 2) {
                break;
            }
            if (b1 == 3 || b1 == 4 || y == YB) {
                x++;
                continue;
            }
            b2 = FGr(x, y + 1, currentZ);
            if (b2 == 1 || b2 == 2) {
                x++;
                continue;
            }
            if (b2 != 3) {
                x++;
                break;
            }
            x++;
        }

        searchXr = x;

        dirc = 5;
        x = currentX;

        b2 = getFG(x, y + 1, currentZ);
        if (y < YB && b2 != 1 && b2 != 2) {
            searchLower(x);
        }

        dirc = 4;
        if (getFG(x, y, currentZ) == 3) {
            searchUpper(x);
        }

        dirc = 2;
        x = searchXl;

        for (;;) {
            if (x == currentX) {
                if (dirc != 2 || searchXr == currentX) {
                    break;
                }
                dirc = 3;
                x = searchXr;
            }

            b2 = getFG(x, y + 1, currentZ);
            if (y < YB && b2 != 1 && b2 != 2) {
                searchLower(x);
            }

            if (getFG(x, y, currentZ) == 3) {
                searchUpper(x);
            }

            if (dirc == 2) {
                x++;
            } else {
                x--;
            }
        }

        return currentDir;
    }

    private void searchLower(int x) {
        int d;
        int y = currentY;

        while (y < YB) {
            int b = getFG(x, y + 1, currentZ);
            if (b == 1 || b == 2) {
                break;
            }

            if (getFG(x, y, currentZ) != 0) {
                if (x > 0) {
                    b = FGl(x, y + 1, currentZ);
                    if (b == 1 || b == 3 || b == 2 || FGl(x, y, currentZ) == 4) {
                        if (y >= runnerY) {
                            break;
                        }
                    }
                }
                if (x < xr) {
                    b = FGr(x, y + 1, currentZ);
                    if (b == 1 || b == 3 || b == 2 || FGr(x, y, currentZ) == 4) {
                        if (y >= runnerY) {
                            break;
                        }
                    }
                }
            }

            y++;
        }

        d = diff(x, y);

        if (d < currentDiff) {
            currentDiff = d;
            currentDir = dirc;
        }
    }

    private void searchUpper(int x) {
        int b, d;
        int y = currentY;

        while (y > 0) {
            if (getFG(x, y, currentZ) != 3) {
                break;
            }

            y--;

            if (x > 0) {
                b = FGl(x, y - 1, currentZ);
                if (b == 1 || b == 2 || b == 3 || FGl(x, y, currentZ) == 4) {
                    if (y <= runnerY) {
                        break;
                    }
                }
            }
            if (x < xr) {
                b = FGr(x, y - 1, currentZ);
                if (b == 1 || b == 2 || b == 3 || FGr(x, y, currentZ) == 4) {
                    if (y <= runnerY) {
                        break;
                    }
                }
            }
        }

        d = diff(x, y);

        if (d < currentDiff) {
            currentDiff = d;
            currentDir = dirc;
        }
    }

    private int diff(int x, int y) {
        if (y == runnerY) {
            return Math.abs(runnerX - currentX);
        } else if (runnerY < y) {
            return y - runnerY + 200;
        } else {
            return runnerY - y + 100;
        }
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
