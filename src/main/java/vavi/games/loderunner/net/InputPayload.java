/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import static vavi.games.loderunner.LodeRunnerMod.id;


/**
 * client → server: raw key state of the controlling player.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public record InputPayload(int keys) implements CustomPacketPayload {

    public static final int FORWARD = 1;
    public static final int BACK = 1 << 1;
    public static final int LEFT = 1 << 2;
    public static final int RIGHT = 1 << 3;
    public static final int JUMP = 1 << 4;
    public static final int SNEAK = 1 << 5;
    public static final int ATTACK = 1 << 6;
    public static final int USE = 1 << 7;

    public static final Type<InputPayload> TYPE = new Type<>(id("input"));

    public static final StreamCodec<RegistryFriendlyByteBuf, InputPayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, InputPayload::keys, InputPayload::new);

    public boolean has(int key) {
        return (keys & key) != 0;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
