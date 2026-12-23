/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.engine;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Deque;
import java.util.List;


/**
 * Static solvability check of a level, enemies are ignored.
 * <p>
 * The runner moves cell by cell with the rules of {@link Engine}:
 * he stands on bricks, blocks and ladders or hangs on ladders and bars, otherwise he falls (through gold, traps and
 * hidden ladders too). he cannot walk into bricks, blocks and traps. he digs the brick down left/right when the cell
 * above it is empty, and then he can drop into the hole (the hole is closed again when he leaves it).
 * the hidden ladders appear when all gold is taken, then the level is cleared at the top row.
 * <p>
 * A gold is "one-way" when the runner cannot come back to the start after taking it, these golds have to be taken
 * in a chain at the end. The level is reported unsolvable when a gold cannot be reached, or when no order of the
 * one-way golds leads to the top row.
 * <p>
 * 3d levels are checked with the same rules in four directions.
 * <p>
 * This is a model, not a proof: enemies (which can be stepped on or block the way) and hole timing are not simulated.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-26 nsano initial version <br>
 */
public final class LevelChecker {

    private interface Tiles {
        byte get(int x, int y, int z);
    }

    private final Tiles level;
    private final int w;
    private final int h = Level.HEIGHT;
    /** depth, 1: 2d */
    private final int dp;

    private LevelChecker(Tiles level, int width, int depth) {
        this.level = level;
        this.w = width;
        this.dp = depth;
    }

    /** @return problems of the level, empty when it seems solvable */
    public static List<String> check(Stage level) {
        return of(level).check();
    }

    private static LevelChecker of(Stage stage) {
        return stage instanceof Level3d l ? new LevelChecker(l::get, l.width(), l.depth())
                : new LevelChecker((x, y, z) -> ((Level) stage).get(x, y), ((Level) stage).width(), 1);
    }

    // ---- state: x, y, z, the runner is in a hole dug at (x, y, z)

    private int state(int x, int y, int z, boolean hole) {
        return ((y * dp + z) * w + x) * 2 + (hole ? 1 : 0);
    }

    private int sx(int s) { return (s / 2) % w; }

    private int sy(int s) { return (s / 2) / w / dp; }

    private int sz(int s) { return (s / 2) / w % dp; }

    private boolean sHole(int s) { return (s & 1) != 0; }

    private int states() { return w * h * dp * 2; }

    // ---- tiles

    private byte raw(int x, int y, int z) {
        if (x < 0 || x >= w || y < 0 || y >= h || z < 0 || z >= dp) {
            return Tile.BLOCK;
        }
        return level.get(x, y, z);
    }

    /** the tile as the runner sees it, dynamic things (gold, start markers) are space */
    private byte tile(int x, int y, int z, boolean escape) {
        byte b = raw(x, y, z);
        return switch (b) {
            case Tile.HIDDEN_LADDER -> escape ? Tile.LADDER : Tile.SPACE;
            case Tile.GOLD, Tile.ENEMY, Tile.RUNNER -> Tile.SPACE;
            default -> b;
        };
    }

    private static boolean wall(byte b) {
        return b == Tile.BRICK || b == Tile.BLOCK || b == Tile.TRAP;
    }

    private boolean holds(int x, int y, int z, boolean escape) {
        byte at = tile(x, y, z, escape);
        byte below = tile(x, y + 1, z, escape);
        if (at == Tile.LADDER || at == Tile.BAR || y + 1 >= h || below == Tile.BRICK || below == Tile.BLOCK || below == Tile.LADDER) {
            return true;
        }
        byte step = tile(x, y + 2, z, escape); // one block down
        return below != Tile.TRAP && (step == Tile.BRICK || step == Tile.BLOCK || step == Tile.LADDER);
    }

    private static final int[][] SIDES = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};

    private List<Integer> next(int s, boolean escape) {
        int x = sx(s);
        int y = sy(s);
        int z = sz(s);
        byte cur = sHole(s) ? Tile.SPACE : tile(x, y, z, escape);
        byte below = y + 1 < h ? tile(x, y + 1, z, escape) : Tile.BLOCK;
        List<Integer> r = new ArrayList<>(10);

        boolean stands = cur == Tile.LADDER || cur == Tile.BAR
                || below == Tile.BRICK || below == Tile.BLOCK || below == Tile.LADDER;
        if (!stands) {
            r.add(state(x, y + 1, z, false)); // fall
            return r;
        }
        for (int[] d : SIDES) {
            int nx = x + d[0];
            int nz = z + d[1];
            // 3d: he does not slip off a bar sideways, see Engine3d
            if (!wall(tile(nx, y, nz, escape)) && (dp == 1 || cur != Tile.BAR || holds(nx, y, nz, escape))) {
                r.add(state(nx, y, nz, false));
            }
            // dig: the brick below the next cell, the cell above it must be empty (not gold, ladder, bar)
            byte above = raw(nx, y, nz);
            boolean empty = above == Tile.SPACE || above == Tile.ENEMY || above == Tile.RUNNER
                    || (above == Tile.HIDDEN_LADDER && !escape);
            if (y + 1 < h && raw(nx, y + 1, nz) == Tile.BRICK && empty) {
                r.add(state(nx, y + 1, nz, true));
            }
        }
        if (cur == Tile.LADDER && y > 0 && !wall(tile(x, y - 1, z, escape))) {
            r.add(state(x, y - 1, z, false));
        }
        if (y + 1 < h && below != Tile.BRICK && below != Tile.BLOCK) {
            r.add(state(x, y + 1, z, false));
        }
        return r;
    }

    // ---- graph search

    private BitSet forward(int from, boolean escape) {
        BitSet seen = new BitSet(states());
        Deque<Integer> q = new ArrayDeque<>();
        seen.set(from);
        q.add(from);
        while (!q.isEmpty()) {
            for (int n : next(q.poll(), escape)) {
                if (!seen.get(n)) {
                    seen.set(n);
                    q.add(n);
                }
            }
        }
        return seen;
    }

    /** @return states from which one of the targets is reachable */
    private BitSet backward(BitSet targets, boolean escape) {
        List<List<Integer>> rev = new ArrayList<>(states());
        for (int s = 0; s < states(); s++) {
            rev.add(new ArrayList<>());
        }
        for (int s = 0; s < states(); s++) {
            if (sHole(s) && raw(sx(s), sy(s), sz(s)) != Tile.BRICK) {
                continue;
            }
            for (int n : next(s, escape)) {
                rev.get(n).add(s);
            }
        }
        BitSet seen = (BitSet) targets.clone();
        Deque<Integer> q = new ArrayDeque<>();
        targets.stream().forEach(q::add);
        while (!q.isEmpty()) {
            for (int p : rev.get(q.poll())) {
                if (!seen.get(p)) {
                    seen.set(p);
                    q.add(p);
                }
            }
        }
        return seen;
    }

    private record Gold(int x, int y, int z) {
        @Override public String toString() { return "(" + x + "," + y + "," + z + ")"; }
    }

    private List<String> check() {
        List<String> problems = new ArrayList<>();
        int start = -1;
        List<Gold> golds = new ArrayList<>();
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                for (int z = 0; z < dp; z++) {
                    byte b = raw(x, y, z);
                    if (b == Tile.RUNNER) {
                        start = state(x, y, z, false);
                    } else if (b == Tile.GOLD) {
                        golds.add(new Gold(x, y, z));
                    }
                }
            }
        }
        if (start < 0) {
            problems.add("no runner");
            return problems;
        }

        BitSet reach = forward(start, false);
        BitSet startSet = new BitSet();
        startSet.set(start);
        BitSet back = backward(startSet, false);
        BitSet top = new BitSet();
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < dp; z++) {
                top.set(state(x, 0, z, false));
            }
        }
        BitSet exit = backward(top, true);

        List<Gold> oneWay = new ArrayList<>();
        for (Gold g : golds) {
            List<Integer> at = at(g, reach);
            if (at.isEmpty()) {
                problems.add("gold " + g + " cannot be reached");
            } else if (at.stream().noneMatch(back::get)) {
                oneWay.add(g);
            }
        }
        if (!problems.isEmpty()) {
            return problems;
        }

        if (oneWay.isEmpty()) {
            // the last gold can be any of them, the runner can always come back to the start
            boolean ok = golds.isEmpty() ? exit.get(start) : golds.stream().anyMatch(g -> at(g, reach).stream().anyMatch(exit::get));
            if (!ok) {
                problems.add("the top row cannot be reached after taking all gold");
            }
        } else if (!chain(oneWay, new ArrayList<>(), reach, exit)) {
            problems.add("no way to finish after the one-way gold " + oneWay
                    + " (you cannot come back to the start after taking it)");
        }
        return problems;
    }

    /** @return reachable states (in the set) at the gold */
    private List<Integer> at(Gold g, BitSet set) {
        List<Integer> r = new ArrayList<>(2);
        for (int hole = 0; hole < 2; hole++) {
            int s = state(g.x, g.y, g.z, hole == 1);
            if (set.get(s)) {
                r.add(s);
            }
        }
        return r;
    }

    /** tries an order of the one-way golds, each one reachable from the previous one, the last one to the top row */
    private boolean chain(List<Gold> left, List<Gold> done, BitSet reach, BitSet exit) {
        if (done.size() > 6) {
            return false; // too many, give up
        }
        for (Gold g : left) {
            for (int s : at(g, reach)) {
                List<Gold> rest = new ArrayList<>(left);
                rest.remove(g);
                if (rest.isEmpty()) {
                    if (exit.get(s)) {
                        return true;
                    }
                    continue;
                }
                List<Gold> d = new ArrayList<>(done);
                d.add(g);
                if (chain(rest, d, forward(s, false), exit)) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- cli

    /**
     * checks level packs: built-in pack names (e.g. {@code basic}, 3d: {@code basic.3d}) or *.txt / *.mpf / *.3d files.
     * exits with 1 when a level seems unsolvable.
     */
    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            args = new String[] {"basic"};
        }
        int bad = 0;
        for (String arg : args) {
            List<? extends Stage> levels;
            Path p = Path.of(arg);
            if (Files.isRegularFile(p)) {
                String name = p.getFileName().toString().replaceFirst("\\.[^.]*$", "");
                try (InputStream is = Files.newInputStream(p)) {
                    levels = arg.endsWith(".3d") ? LevelLoader.read3d(is, name)
                            : arg.endsWith(".mpf") ? LevelLoader.readMpf(is, name) : LevelLoader.readText(is, name);
                }
            } else {
                try (InputStream is = LevelChecker.class.getResourceAsStream("/data/loderunner/levels/" + arg + (arg.endsWith(".3d") ? "" : ".txt"))) {
                    if (is == null) {
                        System.out.println(arg + ": not found");
                        bad++;
                        continue;
                    }
                    levels = arg.endsWith(".3d") ? LevelLoader.read3d(is, arg) : LevelLoader.readText(is, arg);
                }
            }
            for (int i = 0; i < levels.size(); i++) {
                Stage l = levels.get(i);
                List<String> problems = check(l);
                System.out.printf("%s %03d %s: %s%n", arg, i + 1, l.name(), problems.isEmpty() ? "ok" : "NG");
                problems.forEach(s -> System.out.println("    " + s));
                if (!problems.isEmpty()) {
                    bad++;
                }
            }
        }
        if (bad > 0) {
            System.exit(1);
        }
    }
}
