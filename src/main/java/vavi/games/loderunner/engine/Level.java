/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.engine;

import java.util.ArrayList;
import java.util.List;


/**
 * A level definition (static data).
 * tiles[x][y], y = 0 is the top row.
 * runner and enemy start positions are stored in the tile grid as {@link Tile#RUNNER} and {@link Tile#ENEMY}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public final class Level implements Stage {

    public static final int HEIGHT = 16;

    public static final int MAX_ENEMIES = 5;

    private final String name;

    private final byte[][] tiles;

    public Level(String name, byte[][] tiles) {
        this.name = name;
        this.tiles = tiles;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public int depth() {
        return 1;
    }

    @Override
    public int goldCount() {
        int count = 0;
        for (byte[] column : tiles) {
            for (byte b : column) {
                if (b == Tile.GOLD) {
                    count++;
                }
            }
        }
        return count;
    }

    @Override
    public GameEngine newEngine(int width, int seed, int timingOfs) {
        return new Engine(this, width, seed, timingOfs);
    }

    public int width() {
        return tiles.length;
    }

    public byte get(int x, int y) {
        return tiles[x][y];
    }

    /** @return true if the level has exactly one runner */
    public boolean isPlayable() {
        int runners = 0;
        for (byte[] column : tiles) {
            for (byte b : column) {
                if (b == Tile.RUNNER) {
                    runners++;
                }
            }
        }
        return runners == 1;
    }

    /**
     * Fits this level to the board width. narrower levels are centered,
     * wider levels are cropped around the center (the runner is kept inside).
     */
    public Level fitTo(int width) {
        if (width == width()) {
            return this;
        }
        byte[][] t = new byte[width][HEIGHT];
        int offset = (width - width()) / 2;
        for (int x = 0; x < width; x++) {
            int sx = x - offset;
            if (sx >= 0 && sx < width()) {
                System.arraycopy(tiles[sx], 0, t[x], 0, HEIGHT);
            }
        }
        Level fitted = new Level(name, t);
        if (!fitted.isPlayable()) {
            // the runner was cropped out, put it back at the nearest column
            for (int y = 0; y < HEIGHT; y++) {
                for (int x = 0; x < width(); x++) {
                    if (tiles[x][y] == Tile.RUNNER) {
                        int nx = Math.max(0, Math.min(width - 1, x + offset));
                        t[nx][y] = Tile.RUNNER;
                    }
                }
            }
        }
        return fitted;
    }

    /** text representation, 16 lines */
    public List<String> toLines() {
        List<String> lines = new ArrayList<>();
        for (int y = 0; y < HEIGHT; y++) {
            StringBuilder sb = new StringBuilder();
            for (int x = 0; x < width(); x++) {
                sb.append(Tile.toChar(tiles[x][y]));
            }
            lines.add(sb.toString());
        }
        return lines;
    }
}
