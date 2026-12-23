/*
 * Copyright (c) 1997, 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.engine;


/**
 * Headless lode runner game engine for 3d levels ({@link Level3d}).
 * <p>
 * The rules and the timing are based on the 2d {@link Engine} (z 0: the viewer side), but the runner is not bound to
 * the cells: he walks in any direction.
 * he digs the brick next to the one he stands on, in four directions. ladders can be entered from all sides.
 * enemies move from cell to cell in four directions.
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
    /** the cell of the runner */
    private int runnerX, runnerY, runnerZ, runnerDir;
    /** x and z of the center in cell units, y of the feet: n when he stands in row n */
    private double px, py, pz;
    /** cells per frame, downward */
    private double vy;
    /** stands, climbs or hangs */
    private boolean steady;
    /** where he stands or stood last, the enemies go there */
    private int groundX, groundY, groundZ;
    private int manStatus;
    private int digCount;
    private int digX = -1, digY = -1, digZ = -1;

    // input
    private double vectH, vectD;
    private int vectV, digFlg, digFlgD;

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
        px = runnerX + 0.5;
        py = runnerY;
        pz = runnerZ + 0.5;
        groundX = runnerX;
        groundY = runnerY;
        groundZ = runnerZ;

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
    @Override public double runnerPosX() { return px; }
    /** @return y in cell units, 0.0 = the top edge, cell centers are y + 0.5 */
    @Override public double runnerPosY() { return py + 0.5; }
    /** @return z in cell units, 0.0 = the viewer side, cell centers are z + 0.5 */
    @Override public double runnerPosZ() { return pz; }
    /**
     * 1: stop, 2: left, 3: right, 4: up, 5: down, 6: fall, 7: dig left, 8: dig right,
     * 9: away from the viewer, 10: toward the viewer, 11: dig away, 12: dig toward
     */
    @Override public int runnerDir() { return runnerDir; }
    @Override public boolean isDigging() { return manStatus == S_DIG; }
    /** @return true when the runner stands, climbs or hangs, false in the air */
    public boolean isSteady() { return steady; }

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

    @Override public void setInput(double h, int v, double d, int dig, int digD) {
        vectH = h;
        vectV = v;
        vectD = d;
        digFlg = dig;
        digFlgD = digD;
        double length = Math.hypot(h, d);
        if (length > 1) { // not faster diagonally
            vectH /= length;
            vectD /= length;
        }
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

    /** cells per frame */
    private static final double WALK = 1 / 6.0;
    private static final double CLIMB = 1 / 5.0;
    private static final double GRAVITY = 0.025;
    private static final double MAX_FALL = 0.3;
    /** half width and height of the body */
    private static final double R = 0.2;
    private static final double BODY = 0.85;
    private static final double EPS = 1e-6;

    private static int floor(double d) { return (int) Math.floor(d); }

    private void runnerMove() {
        if (manStatus == S_DIG) {
            if (isDug(runnerDir)) {
                digBlock();
                afterMove();
                return;
            }

            listener.digCanceled(digX, digY, digZ);
            digX = -1;
            digY = -1;
            digZ = -1;
            digCount = 0;
            manStatus = S_STOP;
        }

        int cx = floor(px);
        int cz = floor(pz);
        int row = floor(py + 1 - EPS); // of the feet
        boolean aligned = Math.abs(py - Math.rint(py)) < EPS;
        byte at = getFG(cx, row, cz);
        boolean ladder = at == Tile.LADDER;
        boolean grounded = aligned && isFloor(px, row + 1, pz);
        boolean hanging = aligned && !grounded && at == Tile.BAR;
        steady = ladder || grounded || hanging;

        if (steady && (digFlg != 0 || digFlgD != 0)) {
            int d = digFlg > 0 ? 8 : digFlg < 0 ? 7 : digFlgD > 0 ? 11 : 12;
            if (isDug(d)) {
                manStatus = S_DIG;
                digCount = 0;
                runnerDir = d;
                digBlock();
                afterMove();
                return;
            }
        }

        int dir = 1;
        if (vectH != 0 || vectD != 0) {
            dir = Math.abs(vectH) >= Math.abs(vectD) ? (vectH > 0 ? 3 : 2) : (vectD > 0 ? 9 : 10);
        }

        if (ladder) {
            vy = 0;
            if (vectV > 0) {
                dir = 4;
                centerInColumn(cx, cz);
                double to = py - CLIMB;
                if (getFG(cx, row - 1, cz) != Tile.LADDER) {
                    to = Math.max(to, row - 1); // stand on the top
                }
                if (row > 0 || to >= 0) {
                    moveUp(to);
                }
            } else if (vectV < 0) {
                dir = 5;
                centerInColumn(cx, cz);
                byte below = getBG(cx, row + 1, cz);
                boolean end = row >= YB || below == Tile.BRICK || below == Tile.BLOCK;
                py = end ? Math.min(py + CLIMB, row) : py + CLIMB;
            }
        } else if (grounded && vectV < 0 && row < YB && getFG(cx, row + 1, cz) == Tile.LADDER) {
            dir = 5;
            centerInColumn(cx, cz);
            py += CLIMB;
        } else if (hanging && vectV >= 0) {
            vy = 0;
        } else {
            if (grounded) {
                vy = 0;
            } else {
                fall();
            }
        }

        double mx = vectH * WALK;
        double mz = vectD * WALK;
        if (hanging && vectV >= 0) {
            // he does not slip off the bar, only onto something or one step down, sneaking lets it go
            if (!canHang(floor(px + mx), row, cz)) {
                mx = 0;
            }
            if (!canHang(floor(px + mx), row, floor(pz + mz))) {
                mz = 0;
            }
        }
        boolean blocked = moveX(mx);
        blocked |= moveZ(mz);
        if (blocked && ladder && !aligned && vectV == 0) {
            // stepping off a ladder: get level with the floor
            double up = py - Math.floor(py);
            if (up <= 0.5) {
                moveUp(py - Math.min(CLIMB, up));
            } else {
                py += Math.min(CLIMB, 1 - up);
            }
        }

        runnerDir = dir;
        afterMove();
    }

    private void fall() {
        vy = Math.min(vy + GRAVITY, MAX_FALL);
        double to = py + vy;
        int r = (int) Math.ceil(py - EPS); // the next row to stand in
        if (to >= r) {
            boolean bar = vectV >= 0 && getFG(floor(px), r, floor(pz)) == Tile.BAR && r > py + EPS;
            if (bar || isFloor(px, r + 1, pz)) {
                py = r;
                vy = 0;
                return;
            }
        }
        py = to;
    }

    /** @return false when the head hits something */
    private boolean moveUp(double to) {
        int now = floor(py + 1 - BODY + EPS);
        int head = floor(to + 1 - BODY + EPS);
        if (head < now && (head < 0 || touchesWall(px, head, pz))) {
            py = Math.min(py, head + BODY);
            return false;
        }
        py = to;
        return true;
    }

    /** toward the middle of a ladder, so that he fits through the floor */
    private void centerInColumn(int cx, int cz) {
        double free = 0.5 - R - 0.02;
        double x = Math.max(cx + 0.5 - free, Math.min(cx + 0.5 + free, px));
        double z = Math.max(cz + 0.5 - free, Math.min(cz + 0.5 + free, pz));
        px += Math.max(-WALK, Math.min(WALK, x - px));
        pz += Math.max(-WALK, Math.min(WALK, z - pz));
    }

    private boolean isWall(int x, int y, int z) {
        if (!inside(x, y, z)) {
            return true;
        }
        byte b = getBG(x, y, z);
        return b == Tile.BRICK || b == Tile.BLOCK || b == Tile.TRAP;
    }

    /** the body at (x, z) touches a wall in the row */
    private boolean touchesWall(double x, int y, double z) {
        for (int ix = floor(x - R); ix <= floor(x + R); ix++) {
            for (int iz = floor(z - R); iz <= floor(z + R); iz++) {
                if (isWall(ix, y, iz)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isFloorCell(int x, int y, int z) {
        if (y > YB) {
            return true;
        }
        if (!inside(x, y, z)) {
            return false;
        }
        byte b = getBG(x, y, z);
        // he can stand on the head of an enemy, also when it drops into a hole
        return b == Tile.BRICK || b == Tile.BLOCK || b == Tile.ENEMY || getFG(x, y, z) == Tile.LADDER
                || enemyDroppingInto(x, y, z) >= 0;
    }

    /** the body at (x, z) stands on something in the row */
    private boolean isFloor(double x, int y, double z) {
        for (int ix = floor(x - R); ix <= floor(x + R); ix++) {
            for (int iz = floor(z - R); iz <= floor(z + R); iz++) {
                if (isFloorCell(ix, y, iz)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean canHang(int x, int y, int z) {
        byte b = getFG(x, y, z);
        return b == Tile.BAR || b == Tile.LADDER || isFloorCell(x, y + 1, z) || isWall(x, y, z)
                || (!isWall(x, y + 1, z) && isFloorCell(x, y + 2, z)); // a step down
    }

    /** @return true when blocked */
    private boolean moveX(double d) {
        if (d == 0) {
            return false;
        }
        double edge = d > 0 ? R : -R;
        int from = floor(px + edge);
        int to = floor(px + d + edge);
        if (to != from) { // only a cell which he enters now can stop him
            for (int y = floor(py + 1 - BODY + EPS); y <= floor(py + 1 - EPS); y++) {
                for (int iz = floor(pz - R); iz <= floor(pz + R); iz++) {
                    if (isWall(to, y, iz)) {
                        px = d > 0 ? Math.max(px, to - R - EPS) : Math.min(px, to + 1 + R + EPS);
                        return true;
                    }
                }
            }
        }
        px += d;
        return false;
    }

    /** @return true when blocked */
    private boolean moveZ(double d) {
        if (d == 0) {
            return false;
        }
        double edge = d > 0 ? R : -R;
        int from = floor(pz + edge);
        int to = floor(pz + d + edge);
        if (to != from) {
            for (int y = floor(py + 1 - BODY + EPS); y <= floor(py + 1 - EPS); y++) {
                for (int ix = floor(px - R); ix <= floor(px + R); ix++) {
                    if (isWall(ix, y, to)) {
                        pz = d > 0 ? Math.max(pz, to - R - EPS) : Math.min(pz, to + 1 + R + EPS);
                        return true;
                    }
                }
            }
        }
        pz += d;
        return false;
    }

    /** cell occupancy, gold, enemies */
    private void afterMove() {
        int x = floor(px);
        int y = Math.min(YB, Math.max(0, floor(py + 0.5)));
        int z = floor(pz);
        if (x != runnerX || y != runnerY || z != runnerZ) {
            if (getBG(runnerX, runnerY, runnerZ) == Tile.RUNNER) {
                byte b = getFG(runnerX, runnerY, runnerZ);
                setBG(runnerX, runnerY, runnerZ, b == Tile.BRICK || b == Tile.GOLD ? 0 : b);
            }
            runnerX = x;
            runnerY = y;
            runnerZ = z;
        }
        byte occupied = getBG(x, y, z);
        if (occupied != Tile.BRICK && occupied != Tile.BLOCK && occupied != Tile.ENEMY) {
            setBG(x, y, z, Tile.RUNNER);
        }

        if (steady) {
            groundX = x;
            groundY = y;
            groundZ = z;
            if (!supported(x, y, z)) { // on an edge: the cell he stands on
                for (int ix = floor(px - R); ix <= floor(px + R); ix++) {
                    for (int iz = floor(pz - R); iz <= floor(pz + R); iz++) {
                        if (inside(ix, y, iz) && !isWall(ix, y, iz) && supported(ix, y, iz)) {
                            groundX = ix;
                            groundZ = iz;
                        }
                    }
                }
            }
        }

        if (getFG(x, y, z) == Tile.GOLD) {
            goldNum--;
            setFG(x, y, z, (byte) 0);
            listener.goldCollected(x, y, z);
            addScore(250);
        }

        for (int n = 0; n < enemyNum; n++) {
            if (enemyClockB[n] == 0 && touches(n)) {
                manStatus = S_DIE;
            }
        }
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
        return steady && enemyDroppingInto(enemyX[n], runnerY + 1, enemyZ[n]) == n;
    }

    private boolean touches(int n) {
        if (droppingUnderRunner(n)) {
            return false;
        }
        double dx = Math.abs(enemyPosX(n) - px);
        double dy = Math.abs(enemyPosY(n) - runnerPosY());
        double dz = Math.abs(enemyPosZ(n) - pz);
        if (dy >= 0.59) {
            return false;
        }
        // an enemy in the same cell reaches every corner of it
        boolean sameCell = enemyX[n] == runnerX && enemyY[n] == runnerY && enemyZ[n] == runnerZ;
        double reach = sameCell ? 0.55 : 0.45;
        return dx < reach && dz < reach;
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

        if (digCount >= 12) {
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
        digCount += 2; // twice as fast as in 2d, enemies come around corners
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

        if (runnerX == x && runnerZ == z) {
            if (runnerY == y) {
                b = 9; // also when he shares the hole with an enemy
            } else if (runnerY == y - 1 && py > runnerY) {
                // just dropping into it: he stands on the closed brick
                py = runnerY;
                vy = 0;
            }
        }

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
        int ty = groundY;
        if (ty > 0 && getFG(groundX, ty, groundZ) == 1) {
            ty--; // in a hole
        }
        while (!supported(groundX, ty, groundZ)) {
            ty++;
        }
        int target = cell(groundX, ty, groundZ);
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
            // he can be anywhere around the cell, go toward him without leaving it
            double ex = px - enemyPosX(n);
            double ez = pz - enemyPosZ(n);
            if (Math.abs(ex) >= Math.abs(ez) && Math.abs(ex) > 0.1) {
                return ex > 0 ? (enemyClockX[n] < 5 ? 3 : 1) : (enemyClockX[n] > 0 ? 2 : 1);
            }
            return Math.abs(ez) <= 0.1 ? 1 : ez > 0 ? (enemyClockZ[n] < 5 ? 9 : 1) : (enemyClockZ[n] > 0 ? 10 : 1);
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
