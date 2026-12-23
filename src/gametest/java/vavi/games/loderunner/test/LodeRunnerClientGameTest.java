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

            test3d(context, sp, control);

            System.err.println("[loderunner-test] ok");
        }
    }

    private static <T> T onGame(TestSingleplayerContext sp, BlockPos control, java.util.function.Function<Game, T> f) {
        return sp.getServer().computeOnServer(server -> f.apply(GameManager.get(server).get(server.overworld(), control)));
    }

    /** footsteps heard by the client */
    private static final java.util.concurrent.atomic.AtomicInteger STEPS = new java.util.concurrent.atomic.AtomicInteger();

    /** distance of the farthest footstep heard */
    private static volatile double farthestStep;

    /** a real 3d map, not a 2d one repeated in depth */
    private static boolean differs(Game g, int depth) {
        for (int x = 0; x < 26; x++) {
            for (int y = 0; y < 16; y++) {
                if (!g.level().getBlockState(g.geometry().cell(x, y, 0)).equals(g.level().getBlockState(g.geometry().cell(x, y, depth / 2)))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 3d mode, enemy characters, optional mini map, footsteps */
    private void test3d(ClientGameTestContext context, TestSingleplayerContext sp, BlockPos control) {
        String cmd = String.format("loderunner %d %d %d ", control.getX(), control.getY(), control.getZ());

        // the geometry in all directions
        for (net.minecraft.core.Direction f : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var g = new vavi.games.loderunner.game.BoardGeometry(control, f, 26, 8);
            for (int z = 0; z < 8; z++) {
                check(BlockPos.containing(g.feet(3.5, 5.5, z + 0.5)).equals(g.cell(3, 5, z)), "feet are not in the cell: " + f + " " + z);
                check(g.contains(g.cell(3, 5, z)), "cell is not in the board: " + f + " " + z);
            }
        }

        sp.getServer().runCommand("gamemode survival @a");
        sp.getServer().runCommand("difficulty normal");
        sp.getServer().runCommand("item replace entity @a weapon.mainhand with loderunner:controller");
        context.runOnClient(mc -> mc.getSoundManager().addListener((sound, set, range, muted) -> {
            if (sound.getIdentifier().getPath().endsWith(".step") && sound.getSource() == net.minecraft.sounds.SoundSource.HOSTILE) {
                STEPS.incrementAndGet();
                double d = mc.player.position().distanceTo(new net.minecraft.world.phys.Vec3(sound.getX(), sound.getY(), sound.getZ()));
                farthestStep = Math.max(farthestStep, d);
            }
        }));

        // looking down on the box
        sp.getServer().runCommand(cmd + "mode remote");
        sp.getServer().runCommand(cmd + "pack basic");
        sp.getServer().runCommand(String.format("tp @a %.1f %d %.1f 180 12", control.getX() + 0.5, control.getY() + 7, control.getZ() + 13.5));
        for (int depth : new int[] {4, 8}) {
            context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
            sp.getServer().runCommand(cmd + "3d " + depth);
            context.waitTicks(10);
            sp.getConnection().waitForChunksRender();
            context.takeScreenshot(TestScreenshotOptions.of("10_3d_" + depth));
            check(onGame(sp, control, g -> g.engine() instanceof vavi.games.loderunner.engine.Engine3d e && e.depth() == depth), "engine depth");
            check(onGame(sp, control, g -> differs(g, depth)), "all planes are the same: " + depth);
            check(onGame(sp, control, g -> g.level().getBlockState(g.geometry().pos(0, 0, 0)).is(ModContent.GLASS)
                    && g.level().getBlockState(g.geometry().cell(0, 15, depth - 1)).is(ModContent.SOLID)
                    && g.level().getBlockState(g.geometry().cell(6, 14, 0)).is(ModContent.BRICK)), "no glass box: " + depth);
        }
        sp.getServer().runCommand(String.format("tp @a %.1f %d %.1f 215 25", control.getX() - 14.5, control.getY() + 20, control.getZ() + 6.5));
        sp.getServer().runCommand(String.format("setblock %d %d %d minecraft:stone", control.getX() - 15, control.getY() + 19, control.getZ() + 6));
        context.waitTicks(10);
        context.takeScreenshot(TestScreenshotOptions.of("11_3d_above"));

        // the levels from the outside
        sp.getServer().runCommand(String.format("tp @a %.1f %d %.1f 180 12", control.getX() + 0.5, control.getY() + 9, control.getZ() + 11.5));
        sp.getServer().runCommand(String.format("setblock %d %d %d minecraft:barrier", control.getX(), control.getY() + 8, control.getZ() + 11));
        for (int n = 1; n <= 5; n++) {
            sp.getServer().runCommand(cmd + "level " + n);
            context.waitTicks(5);
            context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
            sp.getConnection().waitForChunksRender();
            context.takeScreenshot(TestScreenshotOptions.of("19_outside_" + n));
        }

        // 3d is fpv only
        check(onGame(sp, control, g -> g.settings().mode) == GameSettings.Mode.FPV, "3d did not switch to fpv");
        try {
            sp.getServer().runCommand(cmd + "mode remote");
        } catch (RuntimeException | AssertionError e) {
            System.err.println("[loderunner-test] refused: " + e.getMessage());
        }
        check(onGame(sp, control, g -> g.settings().mode) == GameSettings.Mode.FPV, "remote is possible in 3d");

        sp.getServer().runCommand(cmd + "3d off");
        sp.getServer().runCommand(cmd + "mode remote");
        check(onGame(sp, control, g -> g.settings().mode) == GameSettings.Mode.REMOTE, "no remote in 2d");
        sp.getServer().runCommand(cmd + "pack test");
        context.waitTicks(5);

        // each enemy character, footsteps
        // near the enemy, sounds are sent within 16 blocks only
        sp.getServer().runCommand(String.format("tp @a %.1f %d %.1f 180 0", control.getX() + 6.5, control.getY(), control.getZ() + 3.5));
        for (vavi.games.loderunner.game.EnemyType type : vavi.games.loderunner.game.EnemyType.values()) {
            sp.getServer().runCommand(cmd + "enemy " + type.id());
            context.waitTicks(5);
            sp.getServer().runOnServer(server -> GameManager.get(server).get(server.overworld(), control).start(server.getPlayerList().getPlayers().get(0)));
            context.waitTicks(5);
            STEPS.set(0);
            context.getInput().holdKeyFor(o -> o.keyRight, 5);
            context.waitTicks(40);
            context.takeScreenshot(TestScreenshotOptions.of("13_enemy_" + type.id()));
            int count = onGame(sp, control, g -> g.level().getEntities(type.entity, e -> e.entityTags().contains(Game.ENTITY_TAG)).size());
            check(count == 1, type + ": " + count);
            check(onGame(sp, control, g -> g.level().getEntities(type.entity, e -> e.entityTags().contains(Game.ENTITY_TAG) && e.isOnFire()).isEmpty()), type + " burns");
            System.err.println("[loderunner-test] " + type + " footsteps: " + STEPS.get());
            check(STEPS.get() > 0, type + ": no footsteps");
            sp.getServer().runOnServer(server -> GameManager.get(server).get(server.overworld(), control).stop());
        }

        // fpv: looking away from the viewer (north), forward and dig in depth, the mini map can be switched while playing
        farthestStep = 0;
        try {
            String empty = "..........................\n";
            java.nio.file.Files.writeString(vavi.games.loderunner.game.LevelPacks.userDir().resolve("test.3d"),
                    "; Test\n: 13\n" + empty.repeat(3) + ".&.......................\n" + "...$..................0...\n" + empty.repeat(3)
                    + ": 14\n" + "##########################\n".repeat(8) + ": 15\n" + "@@@@@@@@@@@@@@@@@@@@@@@@@@\n".repeat(8));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        sp.getServer().runCommand(cmd + "3d 8"); // switches to fpv
        sp.getServer().runCommand(cmd + "pack test");
        context.waitTicks(5);
        sp.getServer().runOnServer(server -> GameManager.get(server).get(server.overworld(), control).start(server.getPlayerList().getPlayers().get(0)));
        context.waitTicks(5);
        context.getInput().lookAt(180, 20);
        context.waitTicks(5);
        int d0 = onGame(sp, control, g -> g.engine().runnerZ());
        context.getInput().holdKeyFor(o -> o.keyUp, 6);
        context.waitTicks(2);
        int d1 = onGame(sp, control, g -> g.engine().runnerZ());
        check(d1 > d0, "3d fpv runner did not move away: " + d0 + " -> " + d1);
        context.getInput().holdKeyFor(o -> o.keyAttack, 14);
        context.waitTicks(3);
        context.takeScreenshot(TestScreenshotOptions.of("14_3d_fpv_dug"));
        check(onGame(sp, control, g -> g.level().getBlockState(g.geometry().cell(g.engine().runnerX(), g.engine().runnerY() + 1, g.engine().runnerZ() + 1)).isAir()),
                "3d fpv: no hole in depth");
        // free direction: a diagonal between the axes
        context.getInput().lookAt(-60, 10);
        context.waitTicks(3);
        double[] from = onGame(sp, control, g -> new double[] {g.engine().runnerPosX(), g.engine().runnerPosZ()});
        context.getInput().holdKeyFor(o -> o.keyUp, 6);
        context.waitTicks(3);
        double[] moved = onGame(sp, control, g -> new double[] {g.engine().runnerPosX() - from[0], g.engine().runnerPosZ() - from[1]});
        System.err.println("[loderunner-test] moved " + moved[0] + ", " + moved[1]);
        check(moved[0] > 0.3 && Math.abs(moved[1] / moved[0] + Math.tan(Math.toRadians(30))) < 0.1, "3d fpv: not in the direction of the view");
        // there is no jump
        context.getInput().holdKeyFor(o -> o.keyJump, 5);
        check(onGame(sp, control, g -> g.engine().runnerPosY()) == 13.5, "3d fpv: left the ground");
        context.getInput().lookAt(-90, 10);
        context.waitTicks(3);
        context.takeScreenshot(TestScreenshotOptions.of("15_3d_fpv_minimap"));
        // daylight through the glass roof
        check(onGame(sp, control, g -> g.level().getEntities(net.minecraft.world.entity.EntityTypes.ZOMBIE,
                e -> e.entityTags().contains(Game.ENTITY_TAG) && !e.isOnFire()).size()) == 1, "zombie burns in 3d");
        System.err.println("[loderunner-test] farthest footstep in fpv: " + farthestStep);
        check(farthestStep > 16, "fpv: far footsteps are not heard: " + farthestStep);
        sp.getServer().runCommand(cmd + "minimap off");
        context.waitTicks(3);
        check(onGame(sp, control, g -> g.isRunning() && !g.settings().minimap), "mini map not switched off while playing");
        context.takeScreenshot(TestScreenshotOptions.of("16_3d_fpv_no_minimap"));
        sp.getServer().runOnServer(server -> GameManager.get(server).get(server.overworld(), control).stop());

        // walking around in the built-in levels
        sp.getServer().runCommand(cmd + "minimap on");
        sp.getServer().runCommand(cmd + "pack basic");
        for (int n = 1; n <= 5; n++) {
            sp.getServer().runCommand(cmd + "level " + n);
            context.waitTicks(3);
            context.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(false));
            sp.getServer().runOnServer(server -> GameManager.get(server).get(server.overworld(), control).start(server.getPlayerList().getPlayers().get(0)));
            context.waitTicks(3);
            context.getInput().lookAt(-120, -12);
            context.waitTicks(5);
            sp.getConnection().waitForChunksRender();
            context.takeScreenshot(TestScreenshotOptions.of("20_level3d_" + n));
            sp.getServer().runOnServer(server -> GameManager.get(server).get(server.overworld(), control).stop());
        }

        // back to 2d, nothing of the box is left
        sp.getServer().runCommand(cmd + "3d off");
        context.waitTicks(5);
        check(onGame(sp, control, g -> {
            var box = new vavi.games.loderunner.game.BoardGeometry(control, g.facing(), 26, 8);
            return g.level().getBlockState(box.cell(3, 15, 7)).isAir() && g.level().getBlockState(box.pos(3, 3, 0)).isAir()
                    && g.level().getBlockState(g.geometry().pos(3, 3, 0)).is(ModContent.FRAME);
        }), "3d box not removed");
    }
}
