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
 * <li>3d: floor plans, see {@link #read3d}</li>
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

    /**
     * 3d levels, the characters are the same as in the text format plus '.' space.
     * <pre>
     * ; name
     * : 14             the height of the following plan (0 top ~ 15 bottom), several heights: ": 12 13 14"
     * ......$...       a plan seen from above, 4 or 8 lines, the last line is the viewer side
     * ...
     * </pre>
     * heights without a plan are empty. levels are separated by the ';' lines.
     */
    public static List<Level3d> read3d(InputStream is, String packName) throws IOException {
        List<Level3d> levels = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        String name = packName;
        java.util.Map<Integer, List<String>> plans = new java.util.TreeMap<>();
        List<String> plan = null;
        for (;;) {
            String line = reader.readLine();
            if (line == null || line.startsWith(";")) {
                Level3d level = to3d(name, plans);
                if (level != null) {
                    levels.add(level);
                }
                if (line == null) {
                    return levels;
                }
                name = line.substring(1).trim();
                plans.clear();
                plan = null;
            } else if (line.startsWith(":")) {
                plan = new ArrayList<>();
                for (String y : line.substring(1).trim().split("[ ,]+")) {
                    try {
                        plans.put(Integer.parseInt(y), plan);
                    } catch (NumberFormatException e) {
                        throw new IOException(name + ": bad height: " + line);
                    }
                }
            } else if (plan != null && !line.isEmpty()) {
                plan.add(line);
            }
        }
    }

    /** @return null when it is not playable */
    private static Level3d to3d(String name, java.util.Map<Integer, List<String>> plans) {
        int depth = plans.values().stream().mapToInt(List::size).max().orElse(0);
        int width = plans.values().stream().flatMap(List::stream).mapToInt(String::length).max().orElse(0);
        if ((depth != 4 && depth != 8) || width > 28) {
            return null;
        }
        byte[][][] tiles = new byte[Math.max(width, 26)][Level3d.HEIGHT][depth];
        plans.forEach((y, plan) -> {
            for (int row = 0; y >= 0 && y < Level3d.HEIGHT && row < plan.size(); row++) {
                String s = plan.get(row);
                for (int x = 0; x < s.length(); x++) {
                    tiles[x][y][depth - 1 - row] = Tile.fromChar(s.charAt(x));
                }
            }
        });
        Level3d level = new Level3d(name, tiles);
        return level.isPlayable() ? level : null;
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
