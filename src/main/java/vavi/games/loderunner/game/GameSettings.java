/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.game;


/**
 * Per board settings, changed from the control block menu.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public final class GameSettings {

    public enum Mode {
        /** you are the runner */
        FPV,
        /** you control a runner from outside the board with the controller */
        REMOTE
    }

    /** level planes: 2d, 3d, 3d deep */
    public static final int[] DEPTHS = {1, 4, 8};

    /** Apple II */
    public static final int WIDTH_APPLE2 = 28;
    /** PC-8801, PC-9801 */
    public static final int WIDTH_PC88 = 26;

    public int width = WIDTH_PC88;

    /** one of {@link #DEPTHS}, 1: 2d. 3d is fpv only, see {@link #normalize} */
    public int depth = 1;

    public Mode mode = Mode.REMOTE;

    public String pack = LevelPacks.DEFAULT_PACK;

    /** 1 origin */
    public int startLevel = 1;

    /** milliseconds per engine frame, the original is 40 */
    public int frameMillis = 40;

    /** 0 (normal) ~ 6 (fast) */
    public int enemySpeed = 0;

    public EnemyType enemyType = EnemyType.PILLAGER;

    /** show the mini map in fpv mode */
    public boolean minimap = true;

    public boolean is3d() {
        return depth > 1;
    }

    /** 3d forces fpv, repairs values from a save of an older version or edited by hand */
    public void normalize() {
        if (depth != 4 && depth != 8) {
            depth = 1;
        }
        if (mode == null) {
            mode = Mode.REMOTE;
        }
        if (is3d()) {
            mode = Mode.FPV; // too difficult to control from outside
        }
        if (pack == null) {
            pack = LevelPacks.DEFAULT_PACK;
        }
        if (enemyType == null) {
            enemyType = EnemyType.PILLAGER;
        }
    }

    public GameSettings copy() {
        GameSettings s = new GameSettings();
        s.width = width;
        s.depth = depth;
        s.mode = mode;
        s.pack = pack;
        s.startLevel = startLevel;
        s.frameMillis = frameMillis;
        s.enemySpeed = enemySpeed;
        s.enemyType = enemyType;
        s.minimap = minimap;
        return s;
    }
}
