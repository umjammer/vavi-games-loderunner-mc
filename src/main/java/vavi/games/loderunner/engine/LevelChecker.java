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
 * This is a model, not a proof: enemies (which can be stepped on or block the way) and hole timing are not simulated.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-26 nsano initial version <br>
 */
public final class LevelChecker {

    private final Level level;
    private final int w;
    private final int h = Level.HEIGHT;

    private LevelChecker(Level level) {
        this.level = level;
        this.w = level.width();
    }

    /** @return problems of the level, empty when it seems solvable */
    public static List<String> check(Level level) {
        return new LevelChecker(level).check();
    }

    // ---- state: x, y, the runner is in a hole dug at (x, y)

    private int state(int x, int y, boolean hole) {
        return ((y * w) + x) * 2 + (hole ? 1 : 0);
    }

    private int sx(int s) { return (s / 2) % w; }

    private int sy(int s) { return (s / 2) / w; }

    private boolean sHole(int s) { return (s & 1) != 0; }

    private int states() { return w * h * 2; }

    // ---- tiles

    private byte raw(int x, int y) {
        if (x < 0 || x >= w || y < 0 || y >= h) {
            return Tile.BLOCK;
        }
        return level.get(x, y);
    }

    /** the tile as the runner sees it, dynamic things (gold, start markers) are space */
    private byte tile(int x, int y, boolean escape, int hx, int hy) {
        if (x == hx && y == hy) {
            return Tile.SPACE;
        }
        byte b = raw(x, y);
        return switch (b) {
            case Tile.HIDDEN_LADDER -> escape ? Tile.LADDER : Tile.SPACE;
            case Tile.GOLD, Tile.ENEMY, Tile.RUNNER -> Tile.SPACE;
            default -> b;
        };
    }

    private static boolean wall(byte b) {
        return b == Tile.BRICK || b == Tile.BLOCK || b == Tile.TRAP;
    }

    private List<Integer> next(int s, boolean escape) {
        int x = sx(s);
        int y = sy(s);
        int hx = sHole(s) ? x : -1;
        int hy = sHole(s) ? y : -1;
        byte cur = tile(x, y, escape, hx, hy);
        byte below = y + 1 < h ? tile(x, y + 1, escape, hx, hy) : Tile.BLOCK;
        List<Integer> r = new ArrayList<>(6);

        boolean stands = cur == Tile.LADDER || cur == Tile.BAR
                || below == Tile.BRICK || below == Tile.BLOCK || below == Tile.LADDER;
        if (!stands) {
            r.add(state(x, y + 1, false)); // fall
            return r;
        }
        for (int d = -1; d <= 1; d += 2) {
            int nx = x + d;
            if (!wall(tile(nx, y, escape, hx, hy))) {
                r.add(state(nx, y, false));
            }
            // dig: brick down left/right, the cell above it must be empty (not gold, ladder, bar)
            byte above = raw(nx, y);
            boolean empty = above == Tile.SPACE || above == Tile.ENEMY || above == Tile.RUNNER
                    || (above == Tile.HIDDEN_LADDER && !escape);
            if (y + 1 < h && raw(nx, y + 1) == Tile.BRICK && empty && !(nx == hx && y + 1 == hy)) {
                r.add(state(nx, y + 1, true));
            }
        }
        if (cur == Tile.LADDER && y > 0 && !wall(tile(x, y - 1, escape, hx, hy))) {
            r.add(state(x, y - 1, false));
        }
        if (y + 1 < h && below != Tile.BRICK && below != Tile.BLOCK) {
            r.add(state(x, y + 1, false));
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
            if (sHole(s) && raw(sx(s), sy(s)) != Tile.BRICK) {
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

    private record Gold(int x, int y) {
        @Override public String toString() { return "(" + x + "," + y + ")"; }
    }

    private List<String> check() {
        List<String> problems = new ArrayList<>();
        int start = -1;
        List<Gold> golds = new ArrayList<>();
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                byte b = raw(x, y);
                if (b == Tile.RUNNER) {
                    start = state(x, y, false);
                } else if (b == Tile.GOLD) {
                    golds.add(new Gold(x, y));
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
            top.set(state(x, 0, false));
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
            int s = state(g.x, g.y, hole == 1);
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
     * checks level packs: built-in pack names (e.g. {@code basic}) or *.txt / *.mpf files.
     * exits with 1 when a level seems unsolvable.
     */
    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            args = new String[] {"basic"};
        }
        int bad = 0;
        for (String arg : args) {
            List<Level> levels;
            Path p = Path.of(arg);
            if (Files.isRegularFile(p)) {
                String name = p.getFileName().toString().replaceFirst("\\.[^.]*$", "");
                try (InputStream is = Files.newInputStream(p)) {
                    levels = arg.endsWith(".mpf") ? LevelLoader.readMpf(is, name) : LevelLoader.readText(is, name);
                }
            } else {
                try (InputStream is = LevelChecker.class.getResourceAsStream("/data/loderunner/levels/" + arg + ".txt")) {
                    if (is == null) {
                        System.out.println(arg + ": not found");
                        bad++;
                        continue;
                    }
                    levels = LevelLoader.readText(is, arg);
                }
            }
            for (int i = 0; i < levels.size(); i++) {
                Level l = levels.get(i);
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
