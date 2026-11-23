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
 * server → client: the client starts / stops sending {@link InputPayload}s
 * and suppresses vanilla attack / use while active.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public record ControlPayload(boolean active) implements CustomPacketPayload {

    public static final Type<ControlPayload> TYPE = new Type<>(id("control"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ControlPayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.BOOL, ControlPayload::active, ControlPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
