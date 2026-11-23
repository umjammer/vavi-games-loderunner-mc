/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.engine;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;


/**
 * Level loaders.
 * <ul>
 * <li>text: 16 lines per level, levels are separated by lines starting with ';' (comment, the comment becomes the level name).
 *     characters: ' ' space, '#' brick, '@' block, 'H' ladder, '-' bar, 'X' trap, 'S' hidden ladder,
 *     '$' gold, '0' enemy, '&amp;' runner</li>
 * <li>mpf: the binary format of vavi-games-loderunner (26x16, 512 bytes per level)</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public final class LevelLoader {

    private LevelLoader() {}

    /** */
    public static List<Level> readText(InputStream is, String packName) throws IOException {
        List<Level> levels = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        List<String> rows = new ArrayList<>();
        String name = null;
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.startsWith(";")) {
                if (!rows.isEmpty()) {
                    levels.add(toLevel(rows, name != null ? name : packName + " " + (levels.size() + 1)));
                    rows.clear();
                }
                name = line.substring(1).trim();
                continue;
            }
            rows.add(line);
            if (rows.size() == Level.HEIGHT) {
                levels.add(toLevel(rows, name != null ? name : packName + " " + (levels.size() + 1)));
                rows.clear();
                name = null;
            }
        }
        if (!rows.isEmpty() && rows.stream().anyMatch(r -> !r.isBlank())) {
            levels.add(toLevel(rows, name != null ? name : packName + " " + (levels.size() + 1)));
        }
        levels.removeIf(l -> !l.isPlayable());
        return levels;
    }

    private static Level toLevel(List<String> rows, String name) {
        int width = rows.stream().mapToInt(String::length).max().orElse(0);
        width = Math.max(width, 1);
        byte[][] tiles = new byte[width][Level.HEIGHT];
        for (int y = 0; y < Math.min(rows.size(), Level.HEIGHT); y++) {
            String row = rows.get(y);
            for (int x = 0; x < row.length(); x++) {
                tiles[x][y] = Tile.fromChar(row.charAt(x));
            }
        }
        return new Level(name, tiles);
    }

    /** mpf level size */
    private static final int MPF_SIZE = 0x200;
    private static final int MPF_WIDTH = 26;

    /** */
    public static List<Level> readMpf(InputStream is, String packName) throws IOException {
        byte[] all = is.readAllBytes();
        List<Level> levels = new ArrayList<>();
        for (int n = 0; (n + 1) * MPF_SIZE <= all.length; n++) {
            int base = n * MPF_SIZE;
            if ((all[base + 508] & 0xff) != 1) { // runner_num
                continue;
            }
            byte[][] tiles = new byte[MPF_WIDTH][Level.HEIGHT];
            int c = base;
            for (int y = 0; y < Level.HEIGHT; y++) {
                for (int x = 0; x < MPF_WIDTH; x++) {
                    byte b = all[c++];
                    tiles[x][y] = (b >= 0 && b <= 9) ? b : Tile.SPACE;
                }
            }
            // start positions are also kept in the header, trust the header
            for (int x = 0; x < MPF_WIDTH; x++) {
                for (int y = 0; y < Level.HEIGHT; y++) {
                    if (tiles[x][y] == Tile.RUNNER || tiles[x][y] == Tile.ENEMY) {
                        tiles[x][y] = Tile.SPACE;
                    }
                }
            }
            int rx = all[base + 505];
            int ry = all[base + 506];
            if (rx < 0 || rx >= MPF_WIDTH || ry < 0 || ry >= Level.HEIGHT) {
                continue;
            }
            tiles[rx][ry] = Tile.RUNNER;
            int enemies = Math.min(all[base + 507] & 0xff, Level.MAX_ENEMIES);
            for (int i = 0; i < enemies; i++) {
                int ex = all[base + 495 + i * 2];
                int ey = all[base + 496 + i * 2];
                if (ex >= 0 && ex < MPF_WIDTH && ey >= 0 && ey < Level.HEIGHT) {
                    tiles[ex][ey] = Tile.ENEMY;
                }
            }
            levels.add(new Level(String.format("%s %03d", packName, n + 1), tiles));
        }
        return levels;
    }
}
