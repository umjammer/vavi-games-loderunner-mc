/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.client;

import java.util.List;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.color.block.BlockTintSources;
import vavi.games.loderunner.ModContent;
import vavi.games.loderunner.net.ClientState;
import vavi.games.loderunner.net.ControlPayload;
import vavi.games.loderunner.net.InputPayload;
import vavi.games.loderunner.net.MinimapPayload;

import static vavi.games.loderunner.LodeRunnerMod.id;


/**
 * Client side: while the server says we are in control,
 * sends the movement / attack / use key state and keeps vanilla from attacking or using.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public class LodeRunnerClient implements ClientModInitializer {

    /** vine like green */
    private static final int BAR_COLOR = 0xFF48B518;

    private final Minimap minimap = new Minimap();

    private int lastKeys = -1;
    private int idle;

    @Override
    public void onInitializeClient() {
        BlockColorRegistry.register(List.of(BlockTintSources.constant(BAR_COLOR)), ModContent.BAR);

        ClientPlayNetworking.registerGlobalReceiver(ControlPayload.TYPE, (payload, context) -> {
            ClientState.active = payload.active();
            lastKeys = -1;
            if (!payload.active()) {
                minimap.clear();
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(MinimapPayload.TYPE, (payload, context) -> minimap.update(payload));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            ClientState.active = false;
            minimap.clear();
        });
        // below the chat, so that the chat menu stays readable
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id("minimap"), minimap);

        ClientPreAttackCallback.EVENT.register((client, player, clickCount) -> ClientState.active);

        ClientTickEvents.START_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft mc) {
        if (!ClientState.active || mc.player == null) {
            return;
        }
        Options o = mc.options;
        int keys = 0;
        if (mc.gui.screen() == null) {
            if (o.keyUp.isDown()) keys |= InputPayload.FORWARD;
            if (o.keyDown.isDown()) keys |= InputPayload.BACK;
            if (o.keyLeft.isDown()) keys |= InputPayload.LEFT;
            if (o.keyRight.isDown()) keys |= InputPayload.RIGHT;
            if (o.keyJump.isDown()) keys |= InputPayload.JUMP;
            if (o.keyShift.isDown()) keys |= InputPayload.SNEAK;
            if (o.keyAttack.isDown()) keys |= InputPayload.ATTACK;
            if (o.keyUse.isDown()) keys |= InputPayload.USE;
        }
        // keep vanilla from handling the clicks
        while (o.keyAttack.consumeClick()) {
            keys |= InputPayload.ATTACK;
        }
        while (o.keyUse.consumeClick()) {
            keys |= InputPayload.USE;
        }
        if (keys != lastKeys || ++idle > 20) {
            ClientPlayNetworking.send(new InputPayload(keys));
            lastKeys = keys;
            idle = 0;
        }
    }
}
