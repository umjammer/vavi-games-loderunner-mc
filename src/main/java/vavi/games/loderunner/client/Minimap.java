/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.client;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import vavi.games.loderunner.engine.Level;
import vavi.games.loderunner.engine.Tile;
import vavi.games.loderunner.net.MinimapPayload;


/**
 * The fpv mini map at the top left of the hud: the board as seen from the front, the runner and the enemies.
 * in 3d the front view shows the slice of the runner, below it there is the floor of the runner seen from above.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-26 nsano initial version <br>
 */
public final class Minimap implements HudElement {

    private static final int MARGIN = 4;

    private static final int BACKGROUND = 0x90000000;
    private static final int BRICK = 0xFFA0482A;
    private static final int FLOOR = 0xFF55281A;
    private static final int BLOCK = 0xFF707070;
    private static final int LADDER = 0xFFD8C8A0;
    private static final int BAR = 0xFF48B518;
    private static final int GOLD = 0xFFFFD000;
    /** 3d: in another slice */
    private static final int GOLD_OTHER = 0xFF907820;
    private static final int ENEMY_OTHER = 0xB0B06060;
    private static final int RUNNER = 0xFF40E0FF;
    private static final int ENEMY = 0xFFFF3030;
    private static final int ENEMY_TRAPPED = 0xFF902020;
    private static final int ENEMY_APPEARING = 0x80FF3030;

    private int width;
    private byte[] tiles = new byte[0];
    private byte[] plan = new byte[0];
    private MinimapPayload last;

    public void update(MinimapPayload p) {
        if (p.width() == 0) {
            clear();
            return;
        }
        if (p.tiles().length == p.width() * Level.HEIGHT) {
            tiles = p.tiles();
            plan = p.plan();
            width = p.width();
        }
        last = p;
    }

    public void clear() {
        width = 0;
        tiles = new byte[0];
        plan = new byte[0];
        last = null;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        MinimapPayload p = last;
        if (p == null || width == 0) {
            return;
        }
        // 4 px per cell normally, 3 px on small screens
        int c = g.guiWidth() >= 480 ? 4 : 3;
        int x0 = MARGIN;
        int y0 = MARGIN;
        g.fill(x0 - 1, y0 - 1, x0 + width * c + 1, y0 + Level.HEIGHT * c + 1, BACKGROUND);

        for (int x = 0; x < width; x++) {
            for (int y = 0; y < Level.HEIGHT; y++) {
                int px = x0 + x * c;
                int py = y0 + y * c;
                switch (tiles[x * Level.HEIGHT + y]) {
                // the trap looks like a brick, as on the board
                case Tile.BRICK, Tile.TRAP -> g.fill(px, py, px + c, py + c, BRICK);
                case Tile.BLOCK -> g.fill(px, py, px + c, py + c, BLOCK);
                case Tile.LADDER -> {
                    g.fill(px, py, px + 1, py + c, LADDER);
                    g.fill(px + c - 1, py, px + c, py + c, LADDER);
                    g.fill(px, py + c / 2, px + c, py + c / 2 + 1, LADDER);
                }
                case Tile.BAR -> g.fill(px, py, px + c, py + 1, BAR);
                case Tile.GOLD -> g.fill(px + 1, py + c / 2, px + c - 1, py + c, GOLD);
                case MinimapPayload.GOLD_OTHER_SLICE -> g.fill(px + 1, py + c / 2, px + c - 1, py + c, GOLD_OTHER);
                default -> {}
                }
            }
        }

        float[] e = p.enemies();
        byte[] f = p.enemyFlags();
        for (int i = 0; i < f.length; i++) {
            int color = (f[i] & MinimapPayload.APPEARING) != 0 ? ENEMY_APPEARING
                    : (f[i] & MinimapPayload.TRAPPED) != 0 ? ENEMY_TRAPPED
                    : (f[i] & MinimapPayload.OTHER_SLICE) != 0 ? ENEMY_OTHER : ENEMY;
            dot(g, x0, y0, c, e[i * 3], e[i * 3 + 1], color);
            if ((f[i] & MinimapPayload.CARRYING_GOLD) != 0) {
                int px = x0 + Math.round(e[i * 3] * c);
                int py = y0 + Math.round((e[i * 3 + 1] - 0.5f) * c);
                g.fill(px - 1, py - 1, px + 1, py + 1, GOLD);
            }
        }
        dot(g, x0, y0, c, p.runner()[0], p.runner()[1], RUNNER);

        if (plan.length > 0) {
            plan(g, p, x0, y0 + Level.HEIGHT * c + 4, c);
        }
    }

    /** 3d: seen from above, the viewer side is at the bottom like in the front view */
    private void plan(GuiGraphicsExtractor g, MinimapPayload p, int x0, int y0, int c) {
        int depth = plan.length / width;
        g.fill(x0 - 1, y0 - 1, x0 + width * c + 1, y0 + depth * c + 1, BACKGROUND);
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                int px = x0 + x * c;
                int py = y0 + (depth - 1 - z) * c;
                int color = switch (plan[x * depth + z]) {
                    case MinimapPayload.PLAN_FLOOR -> FLOOR;
                    case Tile.BRICK, Tile.TRAP -> BRICK;
                    case Tile.BLOCK -> BLOCK;
                    case Tile.LADDER -> LADDER;
                    case Tile.BAR -> BAR;
                    case Tile.GOLD -> GOLD;
                    default -> 0; // a drop
                };
                if (color != 0) {
                    g.fill(px, py, px + c, py + c, color);
                }
            }
        }
        float[] e = p.enemies();
        for (int i = 0; i < p.enemyFlags().length; i++) {
            boolean sameFloor = Math.abs(e[i * 3 + 1] - p.runner()[1]) < 1.5f;
            if ((p.enemyFlags()[i] & MinimapPayload.APPEARING) == 0) {
                dot(g, x0, y0, c, e[i * 3], depth - e[i * 3 + 2], sameFloor ? ENEMY : ENEMY_OTHER);
            }
        }
        dot(g, x0, y0, c, p.runner()[0], depth - p.runner()[2], RUNNER);
    }

    /** a cell sized dot centered at the cell unit position */
    private static void dot(GuiGraphicsExtractor g, int x0, int y0, int c, float x, float y, int color) {
        int px = x0 + Math.round((x - 0.5f) * c);
        int py = y0 + Math.round((y - 0.5f) * c);
        g.fill(px, py, px + c, py + c, color);
    }
}
