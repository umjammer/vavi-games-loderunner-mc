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
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 1.10 970928 nsano port to java <br>
 *          2.00 2026-11-23 nsano headless, for minecraft <br>
 */
public final class Engine implements GameEngine {

    private static final int S_NONE = 0;
    private static final int S_STOP = 1;
    private static final int S_DIE = 2;
    private static final int S_FALL = 3;
    private static final int S_DIG = 4;

    // directions (same as the original)
    // 1: stop, 2: left, 3: right, 4: up, 5: down, 6: fall, 7: dig left, 8: dig right

    private static final int ENEMY_MAX = Level.MAX_ENEMIES;
    private static final int HOLE_MAX = 30;
    private static final int H = Level.HEIGHT;
    /** the bottom row */
    private static final int YB = H - 1;

    private final int width;
    /** the right most column */
    private final int xr;

    private final byte[][] fg;
    private final byte[][] bg;

    private EngineListener listener = new EngineListener() {};

    // runner
    private int runnerX, runnerY, runnerClockX, runnerClockY, runnerDir;
    private int manStatus;
    private int fallCount;
    private int digCount;
    private int digX = -1, digY = -1;

    // input
    private int vectH, vectV, digFlg;

    // enemies
    private int enemyNum;
    private final int[] enemyX = new int[ENEMY_MAX];
    private final int[] enemyY = new int[ENEMY_MAX];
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
    private int currentDir, currentDiff, currentX, currentY, searchXl, searchXr, dirc;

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
    public Engine(Level level, int width, int seed, int timingOfs) {
        this.width = width;
        this.xr = width - 1;
        this.timingOfs = Math.max(0, Math.min(6, timingOfs));
        this.fg = new byte[width][H];
        this.bg = new byte[width][H];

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
                }
                case Tile.ENEMY -> {
                    if (enemyNum < ENEMY_MAX) {
                        enemyX[enemyNum] = x;
                        enemyY[enemyNum] = y;
                        enemyNum++;
                    } else {
                        b = Tile.SPACE;
                    }
                }
                case Tile.GOLD -> goldNum++;
                }
                fg[x][y] = b;
            }
        }

        // init_level
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < H; y++) {
                bg[x][y] = fg[x][y];
                if (fg[x][y] == Tile.GOLD) {
                    bg[x][y] = 0;
                }
                if (fg[x][y] == Tile.ENEMY || fg[x][y] == Tile.RUNNER) {
                    fg[x][y] = 0;
                }
            }
        }

        runnerDir = 1;
        runnerClockY = 2;
        runnerClockX = 2;

        for (int i = 0; i < ENEMY_MAX; i++) {
            enemyClockY[i] = 2;
            enemyClockX[i] = 2;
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

    @Override public int depth() { return 1; }

    @Override public byte fg(int x, int y, int z) { return getFG(x, y); }

    @Override public byte bg(int x, int y, int z) { return getBG(x, y); }

    @Override public int goldLeft() { return goldNum; }

    @Override public boolean escapeLaddersShown() { return !hideFlg; }

    @Override public int runnerX() { return runnerX; }
    @Override public int runnerY() { return runnerY; }
    @Override public int runnerZ() { return 0; }
    @Override public double runnerPosZ() { return 0.5; }
    /** @return x in cell units, 0.0 = the left edge of the board, cell centers are x + 0.5 */
    @Override public double runnerPosX() { return runnerX + 0.5 + (runnerClockX - 2) / 6.0; }
    /** @return y in cell units, 0.0 = the top edge, cell centers are y + 0.5 */
    @Override public double runnerPosY() { return runnerY + 0.5 + (runnerClockY - 2) / 5.0; }
    /** 1: stop, 2: left, 3: right, 4: up, 5: down, 6: fall, 7: dig left, 8: dig right */
    @Override public int runnerDir() { return runnerDir; }
    @Override public boolean isDigging() { return manStatus == S_DIG; }
    public boolean isFalling() { return manStatus == S_FALL; }
    /** @return true when the runner hangs on a bar */
    public boolean isHanging() { return getFG(runnerX, runnerY) == Tile.BAR && runnerClockY == 2; }
    public boolean isClimbing() { return getFG(runnerX, runnerY) == Tile.LADDER; }

    @Override public int enemyCount() { return enemyNum; }
    @Override public double enemyPosX(int n) { return enemyX[n] + 0.5 + (enemyClockX[n] - 2) / 6.0; }
    @Override public double enemyPosY(int n) { return enemyY[n] + 0.5 + (enemyClockY[n] - 2) / 5.0; }
    @Override public int enemyZ(int n) { return 0; }
    @Override public double enemyPosZ(int n) { return 0.5; }
    @Override public int enemyDir(int n) { return enemyDir[n]; }
    /** @return true while the enemy is (re)appearing, it should not be visible */
    @Override public boolean isEnemyAppearing(int n) { return enemyClockB[n] != 0; }
    @Override public boolean isEnemyCarryingGold(int n) { return enemyClockG[n] < 0; }
    @Override public boolean isEnemyTrapped(int n) { return enemyClockG[n] > 0 && enemyClockB[n] == 0; }

    /** @return the pseudo random seed for the next level */
    @Override public int seed() { return x003; }

    /**
     * Sets the input.
     *
     * @param h -1: left, 0: none, 1: right
     * @param v -1: down, 0: none, 1: up
     * @param dig -1: dig left, 0: none, 1: dig right
     */
    public void setInput(int h, int v, int dig) {
        vectH = h;
        vectV = v;
        digFlg = dig;
        if (digFlg != 0) {
            vectH = 0;
            vectV = 0;
        }
    }

    /** 2d, the depth inputs are ignored */
    @Override public void setInput(double h, int v, double d, int dig, int digD) {
        setInput((int) Math.signum(h), v, dig);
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

    private byte getFG(int x, int y) {
        return (x < 0 || x >= width || y < 0 || y >= H) ? 0 : fg[x][y];
    }

    private void setFG(int x, int y, byte b) {
        if (x >= 0 && x < width && y >= 0 && y < H) fg[x][y] = b;
    }

    private byte FGr(int x, int y) { return getFG(x + 1, y); }

    private byte FGl(int x, int y) { return getFG(x - 1, y); }

    private byte getBG(int x, int y) {
        return (x < 0 || x >= width || y < 0 || y >= H) ? 0 : bg[x][y];
    }

    private void setBG(int x, int y, byte b) {
        if (x >= 0 && x < width && y >= 0 && y < H) bg[x][y] = b;
    }

    private byte BGr(int x, int y) { return getBG(x + 1, y); }

    private byte BGl(int x, int y) { return getBG(x - 1, y); }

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

            listener.digCanceled(digX, digY, 0);
            digX = -1;
            digY = -1;
            digCount = 0;
            manStatus = S_STOP;
        }

        b1 = getFG(runnerX, runnerY);

        if (b1 == 3 || (b1 == 4 && runnerClockY == 2)) {
            manStatus = S_STOP;
        } else if (runnerClockY < 2) {
            manStatus = S_FALL;
        } else {
            if (runnerY < YB) {
                b2 = getBG(runnerX, runnerY + 1);
                if (b2 == 0) {
                    if (fallCount != 0 || enemyDroppingInto(runnerX, runnerY + 1) >= 0) {
                        // an enemy dropping into the hole below works as a floor (as an enemy in a hole does)
                        if (fallCount == 0 && runnerDir == 3) {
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
                    if (runnerDir == 3) {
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
            if (b1 == 3 || (runnerClockY > 2 && getFG(runnerX, runnerY + 1) == 3)) {
                b2 = getBG(runnerX, runnerY - 1);
                if (runnerClockY > 2 || (runnerY != 0 && b2 != 1 && b2 != 2 && b2 != 5)) {
                    runnerPattern(4);
                    return;
                }
            }
        } else if (vectV == -1) { // down
            b2 = getBG(runnerX, runnerY + 1);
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
        }
        if (vectH == -1) { // left
            b2 = BGl(runnerX, runnerY);
            if (runnerClockX >= 2 || (runnerX != 0 && b2 != 1 && b2 != 2 && b2 != 5)) {
                runnerPattern(2);
                return;
            }
        } else if (vectH == 1) { // right
            b2 = BGr(runnerX, runnerY);
            if (runnerClockX < 2 || (runnerX != xr && b2 != 1 && b2 != 2 && b2 != 5)) {
                runnerPattern(3);
                return;
            }
        }

        runnerPattern(1);
    }

    private void runnerPattern(int d) {
        int h = 0;
        int v = 0;

        switch (d) {
        case 4, 5, 6, 7, 8:
            if (runnerClockX > 2) {
                h = -1;
            } else if (runnerClockX < 2) {
                h = 1;
            }
            if (d < 7) {
                break;
            }
            // fall through
        case 2, 3:
            if (runnerClockY > 2) {
                v = 1;
            } else if (runnerClockY < 2) {
                v = -1;
            }
            break;
        default:
            break;
        }

        byte b = getFG(runnerX, runnerY);

        if (d == 4 || v == 1) {
            if (runnerClockY != 0) {
                runnerClockY--;
            } else {
                if (b == 1) {
                    b = 0;
                }
                setBG(runnerX, runnerY, b);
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
                setBG(runnerX, runnerY, b);
                runnerY++;
                runnerClockY = 0;
            }
        }

        if (d == 2 || h == -1) {
            if (runnerClockX <= 0) {
                if (b == 1) {
                    b = 0;
                }
                setBG(runnerX, runnerY, b);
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
                setBG(runnerX, runnerY, b);
                runnerX++;
                runnerClockX = 0;
            } else {
                runnerClockX++;
            }
        }

        setBG(runnerX, runnerY, Tile.RUNNER);

        if (b == 7 && runnerClockX == 2 && runnerClockY == 2) {
            goldNum--;
            setFG(runnerX, runnerY, (byte) 0);
            listener.goldCollected(runnerX, runnerY, 0);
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
     * @return the enemy falling into the dug hole at (x, y), still partly above it, or -1
     */
    private int enemyDroppingInto(int x, int y) {
        if (getFG(x, y) != Tile.BRICK || getBG(x, y) == Tile.BRICK) {
            return -1;
        }
        byte above = getFG(x, y - 1);
        for (int n = 0; n < enemyNum; n++) {
            if (enemyClockB[n] != 0 || enemyX[n] != x || enemyClockG[n] > 0) {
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
        return runnerClockY == 2 && enemyDroppingInto(enemyX[n], runnerY + 1) == n;
    }

    private boolean touches(int n) {
        if (droppingUnderRunner(n)) {
            return false;
        }
        int tx = Math.abs((enemyX[n] - runnerX) * 6 + enemyClockX[n] - runnerClockX);
        int ty = Math.abs((enemyY[n] - runnerY) * 5 + enemyClockY[n] - runnerClockY);
        return tx < 3 && ty < 3;
    }

    private boolean isDug(int d) {
        int b;

        if (d == 7) {
            if (runnerY < YB && runnerX > 0) {
                if (BGl(runnerX, runnerY + 1) == 1) {
                    b = BGl(runnerX, runnerY);
                    if (b == 0 || (b == 6 && hideFlg)) {
                        return FGl(runnerX, runnerY) != 7;
                    }
                }
            }
        } else if (d == 8) {
            if (runnerY < YB && runnerX < xr) {
                if (BGr(runnerX, runnerY + 1) == 1) {
                    b = BGr(runnerX, runnerY);
                    if (b == 0 || (b == 6 && hideFlg)) {
                        return FGr(runnerX, runnerY) != 7;
                    }
                }
            }
        }

        return false;
    }

    private void digBlock() {
        int x = runnerDir == 7 ? runnerX - 1 : runnerX + 1;

        if (digCount == 12) {
            setBG(x, runnerY + 1, (byte) 0);
            manStatus = S_NONE;
            digX = -1;
            digY = -1;

            int i;
            for (i = 0; i < HOLE_MAX; i++) {
                if (holeClock[i] == 0) {
                    break;
                }
            }
            if (i < HOLE_MAX) {
                holeX[i] = x;
                holeY[i] = runnerY + 1;
                holeClock[i] = 202;
            }
            listener.dug(x, runnerY + 1, 0);
            return;
        }

        digX = x;
        digY = runnerY + 1;
        listener.digging(digX, digY, 0, digCount);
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
                    listener.holeClosing(holeX[i], holeY[i], 0, 1);
                } else if (holeClock[i] == 10) {
                    listener.holeClosing(holeX[i], holeY[i], 0, 2);
                }
            }
        }
    }

    private void showBlock() {
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < width; x++) {
                if (getFG(x, y) == 6) {
                    setFG(x, y, (byte) 3);
                    if (getBG(x, y) != 8) {
                        setBG(x, y, (byte) 3);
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

        int b = getBG(x, y);

        if (b != 0) {
            if (b == 9) {
                manStatus = S_DIE;
                setBG(x, y, (byte) 1);
                listener.holeClosed(x, y, 0);
            } else if (b == 8) {
                setFG(x, y, (byte) 1);
                setBG(x, y, (byte) 1);
                listener.holeClosed(x, y, 0);

                for (int i = 0; i < enemyNum; i++) {
                    if (enemyX[i] == x && enemyY[i] == y) {
                        if (enemyClockG[i] < 0) {
                            goldNum--;
                        }

                        listener.enemyKilled(i, x, y, 0);

                        int ty = 1;
                        int tx;
                        x000 = tx = enemyBirthX();

                        while (getFG(tx, ty) != 0) {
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
                        enemyClockG[i] = 127;
                        listener.enemyReborn(i);
                        addScore(75);
                    }
                }
            } else if (b == 7) {
                goldNum--;
            } else {
                // something else is there (e.g. a revealed ladder), just restore
                setBG(x, y, (byte) 1);
                listener.holeClosed(x, y, 0);
            }
        } else {
            setBG(x, y, (byte) 1);
            listener.holeClosed(x, y, 0);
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
                    if (getBG(enemyX[i], enemyY[i]) != 0) {
                        enemyClockB[i]++;
                    } else {
                        setBG(enemyX[i], enemyY[i], (byte) 8);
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

        if (enemyClockG[n] < 0) {
            enemyClockG[n]++;

            if (enemyClockG[n] == 0) {
                if (getFG(x, y) == 0) {
                    int b = getFG(x, y + 1);
                    if (y == YB || b == 1 || b == 2 || b == 3) {
                        setFG(x, y, (byte) 7);
                        listener.goldDropped(x, y, 0);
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
                                if (getFG(enemyX[current], enemyY[current]) == 1) {
                                    enemyClockG[current] = 7;
                                }
                            }
                            enemyPattern(current, runnerSearch(current));
                        } else {
                            enemyPattern(current, runnerSearch(current));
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
                    enemyPattern(current, runnerSearch(current));
                }

                if (manStatus == S_DIE) {
                    return;
                }

                if (enemyDir[current] == 6) {
                    int x = enemyX[current];
                    int y = enemyY[current];

                    if (enemyClockY[current] == 2) {
                        if (getFG(x, y) == 1) {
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
                        if (y == runnerY && x == runnerX) {
                            manStatus = S_DIE;
                            return;
                        }
                        if (getFG(x, y) == 1) {
                            if (enemyClockG[current] < 0) {
                                enemyClockG[current] = 0;

                                if (getFG(x, y - 1) == 0) {
                                    setFG(x, y - 1, (byte) 7);
                                    listener.goldDropped(x, y - 1, 0);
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

        int cy = enemyClockY[n];
        int cx = enemyClockX[n];

        int y = enemyY[n];
        int x = enemyX[n];

        if (d == 5 || d == 4 || d == 6) {
            if (d == 5 || d == 6) {
                if (cy >= 2) {
                    b = getBG(x, y + 1);
                    if (y >= YB || b == 1 || b == 2 || b == 8) {
                        d = 1;
                    }
                }
            } else {
                if (cy <= 2) {
                    b = getBG(x, y - 1);
                    if (y <= 0 || b == 1 || b == 2 || b == 8 || b == 5) {
                        d = 1;
                    }
                }
            }

            if (d != 1) {
                if (cx > 2) {
                    h = -1;
                } else if (cx < 2) {
                    h = 1;
                }
            }
        } else if (d == 3 || d == 2) {
            if (d == 2) {
                if (cx <= 1) {
                    b = BGl(x, y);
                    if (x <= 0 || b == 1 || b == 8 || b == 2 || FGl(x, y) == 5) {
                        d = 1;
                    }
                }
            } else {
                if (cx >= 3) {
                    b = BGr(x, y);
                    if (x >= xr || b == 1 || b == 8 || b == 2 || FGr(x, y) == 5) {
                        d = 1;
                    }
                }
            }

            if (d != 1) {
                if (cy > 2) {
                    v = 1;
                } else if (cy < 2) {
                    v = -1;
                }
            }
        }

        b = getFG(x, y);

        if (d == 4 || v == 1) {
            if (cy != 0) {
                enemyClockY[n]--;
            } else {
                enemyClockY[n] = 4;
                lostGold(n);
                if (b == 1) {
                    b = 0;
                }
                setBG(x, y, b);
                enemyY[n]--;
                y = enemyY[n];
                setBG(x, y, (byte) 8);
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
                setBG(x, y, b);
                enemyY[n]++;
                y = enemyY[n];
                setBG(x, y, (byte) 8);
            }
        }

        if (d == 2 || h == -1) {
            if (cx <= 0) {
                enemyClockX[n] = 5;
                lostGold(n);
                if (b == 1) {
                    b = 0;
                }
                setBG(x, y, b);
                enemyX[n]--;
                x = enemyX[n];
                setBG(x, y, (byte) 8);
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
                setBG(x, y, b);
                enemyX[n]++;
                x = enemyX[n];
                setBG(x, y, (byte) 8);
            } else {
                enemyClockX[n]++;
            }
        }

        cx = enemyClockX[n];
        cy = enemyClockY[n];

        if (b == 7 && cx == 2 && cy == 2) {
            if (enemyClockG[n] >= 0 && x003 < 14) {
                enemyClockG[n] = -25 - x003;
                setFG(x, y, (byte) 0);
                listener.enemyTookGold(n, x, y, 0);
            }
        }

        if (touches(n)) {
            manStatus = S_DIE;
        }

        enemyDir[n] = d;
    }

    private int runnerSearch(int n) {
        byte b1;

        int x = enemyX[n];
        int y = enemyY[n];

        byte b2 = getFG(x, y);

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
                        b1 = getBG(x, y + 1);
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
                    b1 = getFG(x, y + 1);
                } else {
                    b1 = 2;
                }

                b2 = getFG(x, y);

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

        while (x > 0) {
            b1 = BGl(x, y);
            if (b1 == 1 || b1 == 2) {
                break;
            }
            if (b1 == 3 || b1 == 4 || y == YB) {
                x--;
                continue;
            }
            b2 = FGl(x, y + 1);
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
            b1 = BGr(x, y);
            if (b1 == 1 || b1 == 2) {
                break;
            }
            if (b1 == 3 || b1 == 4 || y == YB) {
                x++;
                continue;
            }
            b2 = FGr(x, y + 1);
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

        b2 = getFG(x, y + 1);
        if (y < YB && b2 != 1 && b2 != 2) {
            searchLower(x);
        }

        dirc = 4;
        if (getFG(x, y) == 3) {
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

            b2 = getFG(x, y + 1);
            if (y < YB && b2 != 1 && b2 != 2) {
                searchLower(x);
            }

            if (getFG(x, y) == 3) {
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
            int b = getFG(x, y + 1);
            if (b == 1 || b == 2) {
                break;
            }

            if (getFG(x, y) != 0) {
                if (x > 0) {
                    b = FGl(x, y + 1);
                    if (b == 1 || b == 3 || b == 2 || FGl(x, y) == 4) {
                        if (y >= runnerY) {
                            break;
                        }
                    }
                }
                if (x < xr) {
                    b = FGr(x, y + 1);
                    if (b == 1 || b == 3 || b == 2 || FGr(x, y) == 4) {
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
            if (getFG(x, y) != 3) {
                break;
            }

            y--;

            if (x > 0) {
                b = FGl(x, y - 1);
                if (b == 1 || b == 2 || b == 3 || FGl(x, y) == 4) {
                    if (y <= runnerY) {
                        break;
                    }
                }
            }
            if (x < xr) {
                b = FGr(x, y - 1);
                if (b == 1 || b == 2 || b == 3 || FGr(x, y) == 4) {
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

    /** debug dump */
    public String dump() {
        StringBuilder sb = new StringBuilder();
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < width; x++) {
                char c = Tile.toChar(fg[x][y]);
                if (fg[x][y] == Tile.BRICK && bg[x][y] != Tile.BRICK) {
                    c = '.';
                }
                if (x == runnerX && y == runnerY) {
                    c = '&';
                }
                for (int i = 0; i < enemyNum; i++) {
                    if (enemyX[i] == x && enemyY[i] == y && enemyClockB[i] == 0) {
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
