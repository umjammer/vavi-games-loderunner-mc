/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.command;

import java.util.Locale;
import java.util.function.BiConsumer;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import vavi.games.loderunner.ModContent;
import vavi.games.loderunner.game.Game;
import vavi.games.loderunner.game.GameManager;
import vavi.games.loderunner.game.GameSettings;
import vavi.games.loderunner.game.LevelPacks;


/**
 * {@code /loderunner} command, also used by the clickable chat menu.
 * <pre>
 * /loderunner packs
 * /loderunner &lt;control block pos&gt; menu|start|stop|remove
 * /loderunner &lt;control block pos&gt; size 26|28
 * /loderunner &lt;control block pos&gt; mode fpv|remote
 * /loderunner &lt;control block pos&gt; level &lt;n&gt;
 * /loderunner &lt;control block pos&gt; pack &lt;name&gt;
 * /loderunner &lt;control block pos&gt; speed &lt;ms per frame&gt;
 * /loderunner &lt;control block pos&gt; enemy &lt;0-6&gt;
 * </pre>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public final class LodeRunnerCommand {

    private LodeRunnerCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("loderunner")
                .then(Commands.literal("packs").executes(ctx -> {
                    LevelPacks.list().forEach((name, count) ->
                            ctx.getSource().sendSuccess(() -> Component.literal(name + ": " + count + " levels"), false));
                    ctx.getSource().sendSuccess(() -> Component.literal("user packs: " + LevelPacks.userDir()), false);
                    return 1;
                }))
                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .then(action("menu", (g, p) -> g.showMenu(p)))
                        .then(action("start", (g, p) -> g.start(p)))
                        .then(action("stop", (g, p) -> g.stop()))
                        .then(action("remove", (g, p) -> {
                            GameManager.get(g.level().getServer()).remove(g.level(), g.pos());
                            p.sendSystemMessage(Component.literal("[Lode Runner] board removed"));
                        }))
                        .then(Commands.literal("size").then(Commands.argument("width", IntegerArgumentType.integer(26, 28))
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[] {"26", "28"}, b))
                                .executes(ctx -> setting(ctx, s -> {
                                    int w = IntegerArgumentType.getInteger(ctx, "width");
                                    s.width = w >= 27 ? GameSettings.WIDTH_APPLE2 : GameSettings.WIDTH_PC88;
                                }))))
                        .then(Commands.literal("mode").then(Commands.argument("mode", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[] {"fpv", "remote"}, b))
                                .executes(ctx -> setting(ctx, s -> s.mode = GameSettings.Mode.valueOf(
                                        StringArgumentType.getString(ctx, "mode").toUpperCase(Locale.ROOT).equals("FPV") ? "FPV" : "REMOTE")))))
                        .then(Commands.literal("level").then(Commands.argument("level", IntegerArgumentType.integer(1, 999))
                                .executes(ctx -> setting(ctx, s -> s.startLevel = IntegerArgumentType.getInteger(ctx, "level")))))
                        .then(Commands.literal("pack").then(Commands.argument("pack", StringArgumentType.string())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(LevelPacks.list().keySet(), b))
                                .executes(ctx -> setting(ctx, s -> {
                                    s.pack = StringArgumentType.getString(ctx, "pack");
                                    s.startLevel = 1;
                                }))))
                        .then(Commands.literal("speed").then(Commands.argument("ms", IntegerArgumentType.integer(10, 200))
                                .executes(ctx -> setting(ctx, s -> s.frameMillis = IntegerArgumentType.getInteger(ctx, "ms")))))
                        .then(Commands.literal("enemy").then(Commands.argument("speed", IntegerArgumentType.integer(0, 6))
                                .executes(ctx -> setting(ctx, s -> s.enemySpeed = IntegerArgumentType.getInteger(ctx, "speed")))))));
    }

    private static ArgumentBuilder<CommandSourceStack, ?> action(String name, BiConsumer<Game, ServerPlayer> action) {
        return Commands.literal(name).executes(ctx -> {
            Game g = game(ctx);
            ServerPlayer p = ctx.getSource().getPlayerOrException();
            if (g == null) {
                ctx.getSource().sendFailure(Component.literal("no lode runner control block there"));
                return 0;
            }
            action.accept(g, p);
            return 1;
        });
    }

    private interface SettingChange {
        void apply(GameSettings s) throws CommandSyntaxException;
    }

    private static int setting(CommandContext<CommandSourceStack> ctx, SettingChange change) throws CommandSyntaxException {
        Game g = game(ctx);
        if (g == null) {
            ctx.getSource().sendFailure(Component.literal("no lode runner control block there"));
            return 0;
        }
        if (g.isRunning()) {
            ctx.getSource().sendFailure(Component.literal("stop the game first"));
            return 0;
        }
        change.apply(g.settings());
        g.settingsChanged();
        GameManager.get(ctx.getSource().getServer()).save();
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p != null) {
            g.showMenu(p);
        }
        return 1;
    }

    private static Game game(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
        GameManager manager = GameManager.get(ctx.getSource().getServer());
        Game g = manager.get(level, pos);
        if (g == null) {
            BlockState state = level.getBlockState(pos);
            if (state.is(ModContent.CONTROL_BLOCK)) {
                g = manager.getOrCreate(level, pos, state.getValue(HorizontalDirectionalBlock.FACING));
            }
        }
        return g;
    }
}
