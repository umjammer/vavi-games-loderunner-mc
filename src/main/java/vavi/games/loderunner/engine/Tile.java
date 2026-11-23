/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.engine;


/**
 * Tile codes, compatible with the "mpf" level format of vavi-games-loderunner.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public final class Tile {

    private Tile() {}

    public static final byte SPACE = 0;
    /** diggable */
    public static final byte BRICK = 1;
    /** not diggable */
    public static final byte BLOCK = 2;
    public static final byte LADDER = 3;
    /** hand-over-hand bar */
    public static final byte BAR = 4;
    /** looks like a brick, but you fall through it */
    public static final byte TRAP = 5;
    /** appears when all gold is collected */
    public static final byte HIDDEN_LADDER = 6;
    public static final byte GOLD = 7;
    /** start position marker in level data, occupancy marker in the dynamic layer */
    public static final byte ENEMY = 8;
    /** start position marker in level data, occupancy marker in the dynamic layer */
    public static final byte RUNNER = 9;

    /**
     * Text level format character mapping (the de-facto common lode runner text format).
     */
    public static byte fromChar(char c) {
        return switch (c) {
            case '#' -> BRICK;
            case '@' -> BLOCK;
            case 'H' -> LADDER;
            case '-' -> BAR;
            case 'X' -> TRAP;
            case 'S' -> HIDDEN_LADDER;
            case '$' -> GOLD;
            case '0' -> ENEMY;
            case '&' -> RUNNER;
            default -> SPACE;
        };
    }

    public static char toChar(byte b) {
        return switch (b) {
            case BRICK -> '#';
            case BLOCK -> '@';
            case LADDER -> 'H';
            case BAR -> '-';
            case TRAP -> 'X';
            case HIDDEN_LADDER -> 'S';
            case GOLD -> '$';
            case ENEMY -> '0';
            case RUNNER -> '&';
            default -> ' ';
        };
    }
}
