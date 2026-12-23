/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.command;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.suggestions.SuggestLiteralString;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import vavi.games.loderunner.ModContent;
import vavi.games.loderunner.game.EnemyType;
import vavi.games.loderunner.game.Game;
import vavi.games.loderunner.game.GameManager;
import vavi.games.loderunner.game.GameSettings;
import vavi.games.loderunner.game.LevelPacks;


/**
 * {@code /loderunner} command, also used by the clickable chat menu.
 * <pre>
 * /loderunner packs
 * /loderunner list
 * /loderunner &lt;control block pos&gt; menu|start|stop|remove
 * /loderunner nearest menu|start|stop|remove|size|mode|...  (the nearest board instead of a pos)
 * /loderunner &lt;control block pos&gt; size 26|28
 * /loderunner &lt;control block pos&gt; mode fpv|remote
 * /loderunner &lt;control block pos&gt; level &lt;n&gt;
 * /loderunner &lt;control block pos&gt; pack &lt;name&gt;
 * /loderunner &lt;control block pos&gt; speed &lt;ms per frame&gt;
 * /loderunner &lt;control block pos&gt; enemy &lt;0-6&gt;
 * /loderunner &lt;control block pos&gt; enemy pillager|creeper|zombie
 * /loderunner &lt;control block pos&gt; 3d off|4|8  (fpv only)
 * /loderunner &lt;control block pos&gt; minimap on|off  (also while playing)
 * </pre>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public final class LodeRunnerCommand {

    private static final SimpleCommandExceptionType FPV_ONLY =
            new SimpleCommandExceptionType(Component.literal("3d is fpv only, switch 3d off for the remote mode"));

    private LodeRunnerCommand() {}

    /** resolves the target board of a command */
    private interface Target {
        Game resolve(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException;
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("loderunner")
                .then(Commands.literal("packs").executes(ctx -> {
                    for (int d : GameSettings.DEPTHS) {
                        LevelPacks.list(d).forEach((name, count) -> ctx.getSource().sendSuccess(() ->
                                Component.literal((d == 1 ? "2d " : "3d (" + d + ") ") + name + ": " + count + " levels"), false));
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal("user packs: " + LevelPacks.userDir()), false);
                    return 1;
                }))
                .then(Commands.literal("list").executes(LodeRunnerCommand::list))
                .then(subcommands(Commands.literal("nearest"), LodeRunnerCommand::nearest))
                .then(subcommands(Commands.argument("pos", BlockPosArgument.blockPos()), LodeRunnerCommand::game)));
    }

    private static ArgumentBuilder<CommandSourceStack, ?> subcommands(ArgumentBuilder<CommandSourceStack, ?> parent, Target t) {
        ArgumentBuilder<CommandSourceStack, ?> enemy = Commands.literal("enemy")
                .then(Commands.argument("speed", IntegerArgument.integer(0, 6))
                        .executes(ctx -> setting(ctx, t, s -> s.enemySpeed = IntegerArgument.getInteger(ctx, "speed"))));
        for (EnemyType type : EnemyType.values()) {
            enemy.then(Commands.literal(type.id()).executes(ctx -> setting(ctx, t, s -> s.enemyType = type)));
        }
        ArgumentBuilder<CommandSourceStack, ?> depth = Commands.literal("3d");
        for (int d : GameSettings.DEPTHS) {
            depth.then(Commands.literal(d == 1 ? "off" : String.valueOf(d)).executes(ctx -> setting(ctx, t, s -> {
                s.depth = d;
                s.normalize();
                // 2d and 3d have their own levels
                s.startLevel = 1;
                if (LevelPacks.list(d).getOrDefault(s.pack, 0) == 0) {
                    s.pack = LevelPacks.DEFAULT_PACK;
                }
            })));
        }
        return parent
                .then(action("menu", t, (g, p) -> g.showMenu(p)))
                .then(action("start", t, (g, p) -> g.start(p)))
                .then(action("stop", t, (g, p) -> g.stop()))
                .then(action("remove", t, (g, p) -> {
                    GameManager.get(g.level().getServer()).remove(g.level(), g.pos());
                    p.sendSystemMessage(Component.literal("[Lode Runner] board removed"));
                }))
                .then(Commands.literal("size").then(Commands.argument("width", IntegerArgument.integer(26, 28))
                        .suggests(SuggestLiteralString.suggestLiteral("26", "28"))
                        .executes(ctx -> setting(ctx, t, s -> {
                            int w = IntegerArgument.getInteger(ctx, "width");
                            s.width = w >= 27 ? GameSettings.WIDTH_APPLE2 : GameSettings.WIDTH_PC88;
                        }))))
                .then(Commands.literal("mode").then(Commands.argument("mode", StringArgument.word())
                        .suggests(SuggestLiteralString.suggestLiteral("fpv", "remote"))
                        .executes(ctx -> setting(ctx, t, s -> {
                            boolean fpv = StringArgument.getString(ctx, "mode").toUpperCase(Locale.ROOT).equals("FPV");
                            if (!fpv && s.is3d()) {
                                throw FPV_ONLY.create();
                            }
                            s.mode = fpv ? GameSettings.Mode.FPV : GameSettings.Mode.REMOTE;
                        }))))
                .then(Commands.literal("level").then(Commands.argument("level", IntegerArgument.integer(1, 999))
                        .executes(ctx -> setting(ctx, t, s -> s.startLevel = IntegerArgument.getInteger(ctx, "level")))))
                .then(Commands.literal("pack").then(Commands.argument("pack", StringArgument.string())
                        .suggests(SuggestionProviders.serverOnly((server, c, b) -> SuggestionContext.suggest(java.util.stream.IntStream.of(GameSettings.DEPTHS)
                                .boxed().flatMap(d -> LevelPacks.list(d).keySet().stream()).distinct().toList(), b)))
                        .executes(ctx -> setting(ctx, t, s -> {
                            s.pack = StringArgument.getString(ctx, "pack");
                            s.startLevel = 1;
                        }))))
                .then(Commands.literal("speed").then(Commands.argument("ms", IntegerArgument.integer(10, 200))
                        .executes(ctx -> setting(ctx, t, s -> s.frameMillis = IntegerArgument.getInteger(ctx, "ms")))))
                .then(enemy)
                .then(depth)
                .then(Commands.literal("minimap")
                        .then(Commands.literal("on").executes(ctx -> setting(ctx, t, true, s -> s.minimap = true)))
                        .then(Commands.literal("off").executes(ctx -> setting(ctx, t, true, s -> s.minimap = false))));
    }

    /** lists the boards of the current dimension, nearest first, with clickable menu links */
    private static int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        Vec3 here = src.getPosition();
        List<Game> games = GameManager.get(src.getServer()).all().stream()
                .filter(g -> g.level() == src.getLevel())
                .sorted(Comparator.comparingDouble(g -> g.geometry().bounds().getCenter().distanceToSqr(here)))
                .toList();
        if (games.isEmpty()) {
            src.sendFailure(Component.literal("no lode runner board in this dimension"));
            return 0;
        }
        for (Game g : games) {
            BlockPos pos = g.pos();
            String cmd = String.format("/loderunner %d %d %d menu", pos.getX(), pos.getY(), pos.getZ());
            int distance = (int) Math.sqrt(g.geometry().bounds().getCenter().distanceToSqr(here));
            src.sendSuccess(() -> Component.literal(String.format("%d %d %d", pos.getX(), pos.getY(), pos.getZ()))
                    .withStyle(s -> s.withColor(ChatFormatting.AQUA)
                            .withClickEvent(new ClickEvent.RunCommand(cmd))
                            .withHoverEvent(new HoverEvent.ShowText(Component.literal("show the menu"))))
                    .append(Component.literal(String.format("  %dm  %s%s", distance, g.settings().pack,
                            g.isRunning() ? "  playing" : "")).withStyle(ChatFormatting.GRAY)), false);
        }
        return games.size();
    }

    private static ArgumentBuilder<CommandSourceStack, ?> action(String name, Target t, BiConsumer<Game, ServerPlayer> action) {
        return Commands.literal(name).executes(ctx -> {
            Game g = t.resolve(ctx);
            ServerPlayer p = ctx.getSource().getPlayerOrException();
            if (g == null) {
                ctx.getSource().sendFailure(Component.literal("no lode runner board there"));
                return 0;
            }
            action.accept(g, p);
            return 1;
        });
    }

    private interface SettingChange {
        void apply(GameSettings s) throws CommandSyntaxException;
    }

    private static int setting(CommandContext<CommandSourceStack> ctx, Target t, SettingChange change) throws CommandSyntaxException {
        return setting(ctx, t, false, change);
    }

    /** @param live can be changed while playing */
    private static int setting(CommandContext<CommandSourceStack> ctx, Target t, boolean live, SettingChange change) throws CommandSyntaxException {
        Game g = t.resolve(ctx);
        if (g == null) {
            ctx.getSource().sendFailure(Component.literal("no lode runner board there"));
            return 0;
        }
        if (g.isRunning() && !live) {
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

    /** the nearest board in the dimension of the command source */
    private static Game nearest(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        return GameManager.get(src.getServer()).nearest(src.getLevel(), src.getPosition(), Double.MAX_VALUE / 4);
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
