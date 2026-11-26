/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.game;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import vavi.games.loderunner.net.InputPayload;

import static vavi.games.loderunner.LodeRunnerMod.LOGGER;


/**
 * All boards of a server.
 * Board positions and settings are saved in {@code <world>/loderunner.json}, game progress is not saved.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public final class GameManager {

    private static GameManager instance;

    public static GameManager get(MinecraftServer server) {
        if (instance == null || instance.server != server) {
            instance = new GameManager(server);
            instance.load();
        }
        return instance;
    }

    /** server stopping */
    public static void shutdown() {
        if (instance != null) {
            instance.save();
            for (Game g : instance.games.values()) {
                g.stop();
            }
            instance = null;
        }
    }

    private record Key(ResourceKey<net.minecraft.world.level.Level> dimension, BlockPos pos) {}

    private final MinecraftServer server;

    private final Map<Key, Game> games = new LinkedHashMap<>();

    private final Map<UUID, InputPayload> inputs = new HashMap<>();

    private GameManager(MinecraftServer server) {
        this.server = server;
    }

    // ---- games

    public Game create(ServerLevel level, BlockPos pos, Direction facing, ServerPlayer placer) {
        Key key = new Key(level.dimension(), pos.immutable());
        Game old = games.remove(key);
        if (old != null) {
            old.destroy();
        }
        Game game = new Game(level, pos, facing, new GameSettings());
        games.put(key, game);
        game.preview();
        save();
        if (placer != null) {
            placer.sendSystemMessage(Component.literal("[Lode Runner] board built. right click the control block for the menu, sneak + right click to start."));
            game.showMenu(placer);
        }
        return game;
    }

    public Game getOrCreate(ServerLevel level, BlockPos pos, Direction facing) {
        Game game = games.get(new Key(level.dimension(), pos));
        if (game == null) {
            game = create(level, pos, facing, null);
        }
        return game;
    }

    /** @return all boards in creation order */
    public List<Game> all() {
        return new ArrayList<>(games.values());
    }

    public Game get(ServerLevel level, BlockPos pos) {
        return games.get(new Key(level.dimension(), pos));
    }

    public void remove(ServerLevel level, BlockPos pos) {
        Game game = games.remove(new Key(level.dimension(), pos));
        if (game != null) {
            game.destroy();
            save();
        }
    }

    public Game controlledBy(ServerPlayer player) {
        for (Game g : games.values()) {
            if (g.isRunning() && player.getUUID().equals(g.controller())) {
                return g;
            }
        }
        return null;
    }

    public Game nearest(ServerPlayer player, double range) {
        return nearest(player.level(), player.position(), range);
    }

    /** @return the nearest board in the level within the range, null if none */
    public Game nearest(net.minecraft.world.level.Level level, net.minecraft.world.phys.Vec3 position, double range) {
        Game best = null;
        double bestD = range * range;
        for (Game g : games.values()) {
            if (g.level() != level) {
                continue;
            }
            double d = g.geometry().bounds().getCenter().distanceToSqr(position);
            if (d < bestD) {
                bestD = d;
                best = g;
            }
        }
        return best;
    }

    /** @return true if the block belongs to a board */
    public boolean isProtected(net.minecraft.world.level.Level level, BlockPos pos) {
        for (Game g : games.values()) {
            if (g.level() == level && g.isBoard(pos)) {
                return true;
            }
        }
        return false;
    }

    public boolean isFpvPlayer(ServerPlayer p) {
        for (Game g : games.values()) {
            if (g.isFpvPlayer(p)) {
                return true;
            }
        }
        return false;
    }

    public void tick() {
        for (Game g : new ArrayList<>(games.values())) {
            try {
                if (g.level().isLoaded(g.pos())) {
                    g.tick();
                }
            } catch (Exception e) {
                LOGGER.error("game tick failed: " + g.pos(), e);
                g.stop();
            }
        }
    }

    // ---- input

    public void setInput(ServerPlayer player, InputPayload input) {
        inputs.put(player.getUUID(), input);
    }

    public InputPayload input(UUID player) {
        return player != null ? inputs.get(player) : null;
    }

    /** a player who left during an fpv game would be stuck inside the board */
    public void joined(ServerPlayer player) {
        Game.removeModifiers(player);
        for (Game g : games.values()) {
            if (g.level() == player.level() && g.geometry().bounds().contains(player.position()) && controlledBy(player) == null) {
                net.minecraft.world.phys.Vec3 v = g.geometry().viewerSpot();
                player.teleportTo(g.level(), v.x, v.y, v.z, java.util.EnumSet.noneOf(net.minecraft.world.entity.Relative.class),
                        g.geometry().yawViewer() + 180, 0, false);
                break;
            }
        }
    }

    public void disconnected(ServerPlayer player) {
        inputs.remove(player.getUUID());
        Game g = controlledBy(player);
        if (g != null) {
            g.stop();
        }
        Game.removeModifiers(player);
    }

    // ---- persistence

    private static final class Entry {
        String dimension;
        int x, y, z;
        String facing;
        GameSettings settings;
    }

    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    private Path file() {
        return server.getWorldPath(LevelResource.ROOT).resolve("loderunner.json");
    }

    public void save() {
        List<Entry> entries = new ArrayList<>();
        for (Map.Entry<Key, Game> e : games.entrySet()) {
            Entry entry = new Entry();
            entry.dimension = e.getKey().dimension().identifier().toString();
            entry.x = e.getKey().pos().getX();
            entry.y = e.getKey().pos().getY();
            entry.z = e.getKey().pos().getZ();
            entry.facing = e.getValue().facing().getSerializedName();
            entry.settings = e.getValue().settings();
            entries.add(entry);
        }
        try (Writer w = Files.newBufferedWriter(file(), StandardCharsets.UTF_8)) {
            gson.toJson(entries.toArray(new Entry[0]), w);
        } catch (IOException e) {
            LOGGER.warn("cannot save boards", e);
        }
    }

    private void load() {
        Path f = file();
        if (!Files.isRegularFile(f)) {
            return;
        }
        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            Entry[] entries = gson.fromJson(r, Entry[].class);
            if (entries == null) {
                return;
            }
            for (Entry e : entries) {
                ResourceKey<net.minecraft.world.level.Level> dim = ResourceKey.create(Registries.DIMENSION, Identifier.parse(e.dimension));
                ServerLevel level = server.getLevel(dim);
                Direction facing = Direction.byName(e.facing);
                if (level == null || facing == null || facing.getAxis().isVertical()) {
                    continue;
                }
                GameSettings s = e.settings != null ? e.settings : new GameSettings();
                if (s.mode == null) {
                    s.mode = GameSettings.Mode.REMOTE;
                }
                if (s.pack == null) {
                    s.pack = LevelPacks.DEFAULT_PACK;
                }
                BlockPos pos = new BlockPos(e.x, e.y, e.z);
                Game game = new Game(level, pos, facing, s);
                games.put(new Key(dim, pos), game);
                game.markBuilt();
            }
            LOGGER.info("loaded {} boards", games.size());
        } catch (Exception e) {
            LOGGER.warn("cannot load boards", e);
        }
    }
}
