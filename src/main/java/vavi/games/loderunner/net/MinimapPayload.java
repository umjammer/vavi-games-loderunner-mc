/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import static vavi.games.loderunner.LodeRunnerMod.id;


/**
 * server → client: the board for the fpv mini map, sent every tick while playing in fpv mode.
 *
 * @param width  board width in cells, 0: no mini map
 * @param tiles  {@code width * 16} visible tiles ({@link vavi.games.loderunner.engine.Tile} codes, x major),
 *               in 3d the slice of the runner plus {@link #GOLD_OTHER_SLICE}, empty when unchanged since the last payload
 * @param plan   3d: {@code width * depth} the floor of the runner seen from above (x major, z 0 is the viewer side):
 *               visible tiles and {@link #PLAN_FLOOR}. empty in 2d and when tiles is empty
 * @param runner runner x, y, z in cell units (cell centers are n + 0.5)
 * @param enemies x, y, z triples in cell units
 * @param enemyFlags {@link #CARRYING_GOLD}, {@link #TRAPPED}, {@link #APPEARING}, {@link #OTHER_SLICE} per enemy
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-26 nsano initial version <br>
 */
public record MinimapPayload(int width, byte[] tiles, byte[] plan, float[] runner, float[] enemies, byte[] enemyFlags) implements CustomPacketPayload {

    public static final int CARRYING_GOLD = 1;
    public static final int TRAPPED = 2;
    public static final int APPEARING = 4;
    /** 3d: not in the slice of the runner */
    public static final int OTHER_SLICE = 8;

    /** tile code, 3d: gold in another slice than the runner */
    public static final byte GOLD_OTHER_SLICE = 32;
    /** plan code: something to walk on */
    public static final byte PLAN_FLOOR = 33;

    public static final MinimapPayload CLEAR = new MinimapPayload(0, new byte[0], new byte[0], new float[3], new float[0], new byte[0]);

    public static final Type<MinimapPayload> TYPE = new Type<>(id("minimap"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MinimapPayload> CODEC = StreamCodec.of(
            (buf, p) -> p.write(buf), MinimapPayload::read);

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(width);
        buf.writeByteArray(tiles);
        buf.writeByteArray(plan);
        buf.writeFloat(runner[0]);
        buf.writeFloat(runner[1]);
        buf.writeFloat(runner[2]);
        buf.writeVarInt(enemyFlags.length);
        for (int i = 0; i < enemyFlags.length; i++) {
            buf.writeFloat(enemies[i * 3]);
            buf.writeFloat(enemies[i * 3 + 1]);
            buf.writeFloat(enemies[i * 3 + 2]);
            buf.writeByte(enemyFlags[i]);
        }
    }

    private static MinimapPayload read(RegistryFriendlyByteBuf buf) {
        int width = buf.readVarInt();
        byte[] tiles = buf.readByteArray(64 * 16);
        byte[] plan = buf.readByteArray(64 * 16);
        float[] runner = {buf.readFloat(), buf.readFloat(), buf.readFloat()};
        int n = Math.min(buf.readVarInt(), 64);
        float[] enemies = new float[n * 3];
        byte[] flags = new byte[n];
        for (int i = 0; i < n; i++) {
            enemies[i * 3] = buf.readFloat();
            enemies[i * 3 + 1] = buf.readFloat();
            enemies[i * 3 + 2] = buf.readFloat();
            flags[i] = buf.readByte();
        }
        return new MinimapPayload(width, tiles, plan, runner, enemies, flags);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
