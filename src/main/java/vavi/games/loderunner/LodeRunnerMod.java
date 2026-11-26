/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vavi.games.loderunner.block.ControlBlock;
import vavi.games.loderunner.command.LodeRunnerCommand;
import vavi.games.loderunner.game.Game;
import vavi.games.loderunner.game.GameManager;
import vavi.games.loderunner.net.ControlPayload;
import vavi.games.loderunner.net.InputPayload;
import vavi.games.loderunner.net.MinimapPayload;


/**
 * Lode Runner in Minecraft.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public class LodeRunnerMod implements ModInitializer {

    public static final String MOD_ID = "loderunner";

    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        ModContent.register();

        PayloadTypeRegistry.serverboundPlay().register(InputPayload.TYPE, InputPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ControlPayload.TYPE, ControlPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(MinimapPayload.TYPE, MinimapPayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(InputPayload.TYPE, (payload, context) ->
                GameManager.get(context.server()).setInput(context.player(), payload));

        ServerTickEvents.END_SERVER_TICK.register(server -> GameManager.get(server).tick());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> GameManager.shutdown());
        ServerPlayerEvents.JOIN.register(player -> GameManager.get(player.level().getServer()).joined(player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> GameManager.get(server).disconnected(handler.player));

        CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) -> LodeRunnerCommand.register(dispatcher));

        // the engine owns the board
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) ->
                !(level instanceof ServerLevel sl) || !GameManager.get(sl.getServer()).isProtected(level, pos));
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) ->
                isProtected(player, level, pos) ? InteractionResult.FAIL : InteractionResult.PASS);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            BlockState state = level.getBlockState(hit.getBlockPos());
            if (state.is(ModContent.CONTROL_BLOCK) && !player.isSpectator()) {
                // whatever is in the hand, also on sneaking (vanilla would use the item, e.g. place a block in creative)
                return hand == InteractionHand.MAIN_HAND ? ControlBlock.interact(state, level, hit.getBlockPos(), player) : InteractionResult.PASS;
            }
            return isProtected(player, level, hit.getBlockPos()) ? InteractionResult.FAIL : InteractionResult.PASS;
        });
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                entity.entityTags().contains(Game.ENTITY_TAG) ? InteractionResult.FAIL : InteractionResult.PASS);
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                entity.entityTags().contains(Game.ENTITY_TAG) ? InteractionResult.FAIL : InteractionResult.PASS);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity.entityTags().contains(Game.ENTITY_TAG)) {
                return false;
            }
            return !(entity instanceof ServerPlayer p) || !GameManager.get(p.level().getServer()).isFpvPlayer(p);
        });

        LOGGER.info("lode runner initialized");
    }

    private static boolean isProtected(Player player, Level level, net.minecraft.core.BlockPos pos) {
        if (level instanceof ServerLevel sl) {
            return GameManager.get(sl.getServer()).isProtected(level, pos);
        }
        // client side: the client mod tells while in control
        return vavi.games.loderunner.net.ClientState.active;
    }
}
