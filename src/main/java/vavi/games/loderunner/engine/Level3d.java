/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.engine;


/**
 * A 3d level definition (static data). every cell of the box has its own tile.
 * tiles[x][y][z], y = 0 is the top row, z = 0 is the viewer side.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-23 nsano initial version <br>
 */
public final class Level3d implements Stage {

    public static final int HEIGHT = Level.HEIGHT;

    private final String name;

    private final byte[][][] tiles;

    public Level3d(String name, byte[][][] tiles) {
        this.name = name;
        this.tiles = tiles;
    }

    @Override
    public String name() {
        return name;
    }

    public int width() {
        return tiles.length;
    }

    @Override
    public int depth() {
        return tiles[0][0].length;
    }

    public byte get(int x, int y, int z) {
        return tiles[x][y][z];
    }

    private int count(byte tile) {
        int count = 0;
        for (byte[][] plane : tiles) {
            for (byte[] row : plane) {
                for (byte b : row) {
                    if (b == tile) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    @Override
    public int goldCount() {
        return count(Tile.GOLD);
    }

    /** @return true if the level has exactly one runner */
    public boolean isPlayable() {
        return count(Tile.RUNNER) == 1;
    }

    @Override
    public GameEngine newEngine(int width, int seed, int timingOfs) {
        return new Engine3d(this, width, seed, timingOfs);
    }

    /**
     * Fits this level to a board width, narrower levels are centered and the ground (the bottom row) is extended.
     * wider levels cannot be fitted.
     */
    public Level3d fitTo(int width) {
        if (width == width()) {
            return this;
        }
        if (width < width()) {
            throw new IllegalArgumentException("level is too wide: " + width());
        }
        byte[][][] t = new byte[width][HEIGHT][depth()];
        int offset = (width - width()) / 2;
        for (int x = 0; x < width; x++) {
            int sx = x - offset;
            if (sx >= 0 && sx < width()) {
                t[x] = tiles[sx];
            } else {
                java.util.Arrays.fill(t[x][HEIGHT - 1], Tile.BLOCK);
            }
        }
        return new Level3d(name, t);
    }
}
