/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import vavi.games.loderunner.ModContent;
import vavi.games.loderunner.game.Game;
import vavi.games.loderunner.game.GameManager;
import vavi.games.loderunner.game.GameSettings;


/**
 * In-game smoke test: builds a board, plays a little in remote and fpv mode, takes screenshots.
 * run: {@code ./gradlew runClientGameTest}, screenshots are in {@code build/run/clientGameTest/screenshots}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public class LodeRunnerClientGameTest implements FabricClientGameTest {

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext sp = context.worldBuilder()
                .setUseConsistentSettings(true)
                .adjustSettings(s -> s.setDifficulty(Difficulty.NORMAL))
                .create()) {

            sp.getConnection().waitForChunksRender();
            sp.getServer().runCommand("time set day");
            sp.getServer().runCommand("gamerule advance_time false");
            sp.getServer().runCommand("weather clear");

            BlockPos player = context.computeOnClient(mc -> mc.player.blockPosition());
            BlockPos control = player.offset(0, 0, -10);

            // board
            sp.getServer().runCommand(String.format("setblock %d %d %d loderunner:control_block[facing=south]", control.getX(), control.getY(), control.getZ()));
            sp.getServer().runCommand(String.format("loderunner %d %d %d mode remote", control.getX(), control.getY(), control.getZ()));
            context.waitTicks(5);

            boolean built = sp.getServer().computeOnServer(server -> {
                ServerLevel level = server.overworld();
                Game g = GameManager.get(server).get(level, control);
                return g != null && level.getBlockState(g.geometry().pos(-1, -1, 0)).is(ModContent.FRAME);
            });
            check(built, "board not built");

            // a platform to look at the board from
            sp.getServer().runCommand(String.format("fill %d %d %d %d %d %d minecraft:stone", control.getX() - 1, control.getY() + 6, control.getZ() + 12, control.getX() + 1, control.getY() + 6, control.getZ() + 14));
            sp.getServer().runCommand(String.format("tp @a %.1f %d %.1f 180 0", control.getX() + 0.5, control.getY() + 7, control.getZ() + 13.5));
            context.waitTicks(20);
            sp.getConnection().waitForChunksRender();
            context.takeScreenshot(TestScreenshotOptions.of("01_preview"));

            // a test level: bricks to dig, one enemy far away
            try {
                java.nio.file.Files.writeString(vavi.games.loderunner.game.LevelPacks.userDir().resolve("test.txt"),
                        "; Test\n" + "                        S \n".repeat(13)
                        + " &     $           0     S \n"
                        + "##########################\n"
                        + "@@@@@@@@@@@@@@@@@@@@@@@@@@\n");
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            sp.getServer().runCommand(String.format("loderunner %d %d %d pack test", control.getX(), control.getY(), control.getZ()));
            context.waitTicks(5);

            // remote mode
            sp.getServer().runCommand("item replace entity @a weapon.mainhand with loderunner:controller");
            sp.getServer().runOnServer(server -> {
                Game g = GameManager.get(server).get(server.overworld(), control);
                g.start(server.getPlayerList().getPlayers().get(0));
            });
            context.waitTicks(10);
            int x0 = sp.getServer().computeOnServer(server -> GameManager.get(server).get(server.overworld(), control).engine().runnerX());
            context.getInput().holdKeyFor(o -> o.keyRight, 30);
            context.waitTicks(2);
            int x1 = sp.getServer().computeOnServer(server -> GameManager.get(server).get(server.overworld(), control).engine().runnerX());
            check(x1 > x0, "runner did not move right: " + x0 + " -> " + x1);
            context.takeScreenshot(TestScreenshotOptions.of("02_remote_moved"));

            // dig left
            context.getInput().holdKeyFor(o -> o.keyAttack, 16);
            context.waitTicks(4);
            context.takeScreenshot(TestScreenshotOptions.of("03_remote_dug"));
            boolean hole = sp.getServer().computeOnServer(server -> {
                Game g = GameManager.get(server).get(server.overworld(), control);
                var e = g.engine();
                return server.overworld().getBlockState(g.geometry().pos(e.runnerX() - 1, e.runnerY() + 1, 1)).isAir();
            });
            check(hole, "no hole after digging");

            context.waitTicks(60);
            context.takeScreenshot(TestScreenshotOptions.of("04_remote_later"));
            Game.State st = sp.getServer().computeOnServer(server -> GameManager.get(server).get(server.overworld(), control).state());
            System.err.println("[loderunner-test] remote state: " + st);

            // fpv mode
            sp.getServer().runOnServer(server -> {
                Game g = GameManager.get(server).get(server.overworld(), control);
                g.stop();
                g.settings().mode = GameSettings.Mode.FPV;
                g.start(server.getPlayerList().getPlayers().get(0));
            });
            context.waitTicks(10);
            sp.getConnection().waitForChunksRender();
            context.getInput().lookAt(90, 10); // look -x (left of the board)
            context.waitTicks(5);
            context.takeScreenshot(TestScreenshotOptions.of("05_fpv"));
            int f0 = sp.getServer().computeOnServer(server -> GameManager.get(server).get(server.overworld(), control).engine().runnerX());
            context.getInput().lookAt(-90, 10); // look +x (right of the board)
            context.getInput().holdKeyFor(o -> o.keyUp, 30);
            context.waitTicks(2);
            int f1 = sp.getServer().computeOnServer(server -> GameManager.get(server).get(server.overworld(), control).engine().runnerX());
            check(f1 > f0, "fpv runner did not move right: " + f0 + " -> " + f1);
            context.takeScreenshot(TestScreenshotOptions.of("06_fpv_moved"));

            // enemies survive peaceful
            sp.getServer().runCommand("difficulty peaceful");
            context.waitTicks(40);
            long pillagers = sp.getServer().computeOnServer(server -> server.overworld().getEntities(
                    net.minecraft.world.entity.EntityTypes.PILLAGER, e -> e.entityTags().contains(Game.ENTITY_TAG)).size());
            check(pillagers == 1, "pillagers on peaceful: " + pillagers);

            // enemies are created on peaceful
            sp.getServer().runOnServer(server -> {
                Game g = GameManager.get(server).get(server.overworld(), control);
                g.stop();
                g.start(server.getPlayerList().getPlayers().get(0));
            });
            context.waitTicks(10);
            long created = sp.getServer().computeOnServer(server -> server.overworld().getEntities(
                    net.minecraft.world.entity.EntityTypes.PILLAGER, e -> e.entityTags().contains(Game.ENTITY_TAG)).size());
            check(created == 1, "pillagers created on peaceful: " + created);

            sp.getServer().runOnServer(server -> GameManager.get(server).get(server.overworld(), control).stop());
            context.waitTicks(5);
            boolean restored = context.computeOnClient(mc -> mc.player.getBbHeight() > 1.5f);
            check(restored, "player size not restored");

            // creative: sneak + right click on the control block while holding a block starts the game
            sp.getServer().runCommand("gamemode creative @a");
            sp.getServer().runCommand("item replace entity @a weapon.mainhand with loderunner:control_block");
            sp.getServer().runCommand(String.format("tp @a %.1f %d %.1f 180 25", control.getX() + 0.5, control.getY(), control.getZ() + 2.5)); // pitch 25: the eyes are lower on sneaking
            context.waitTicks(5);
            context.getInput().holdKey(o -> o.keyShift);
            context.waitTicks(2);
            context.getInput().pressKey(o -> o.keyUse);
            context.waitTicks(5);
            context.getInput().releaseKey(o -> o.keyShift);
            context.waitTicks(5);
            boolean started = sp.getServer().computeOnServer(server -> GameManager.get(server).get(server.overworld(), control).isRunning());
            check(started, "creative: sneak + use did not start the game");
            sp.getServer().runOnServer(server -> GameManager.get(server).get(server.overworld(), control).stop());
            context.waitTicks(5);

            System.err.println("[loderunner-test] ok");
        }
    }
}
