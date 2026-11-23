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

    /** Apple II */
    public static final int WIDTH_APPLE2 = 28;
    /** PC-8801, PC-9801 */
    public static final int WIDTH_PC88 = 26;

    public int width = WIDTH_PC88;

    public Mode mode = Mode.REMOTE;

    public String pack = LevelPacks.DEFAULT_PACK;

    /** 1 origin */
    public int startLevel = 1;

    /** milliseconds per engine frame, the original is 40 */
    public int frameMillis = 40;

    /** 0 (normal) ~ 6 (fast) */
    public int enemySpeed = 0;

    public GameSettings copy() {
        GameSettings s = new GameSettings();
        s.width = width;
        s.mode = mode;
        s.pack = pack;
        s.startLevel = startLevel;
        s.frameMillis = frameMillis;
        s.enemySpeed = enemySpeed;
        return s;
    }
}
