/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.game;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import net.fabricmc.loader.api.FabricLoader;
import vavi.games.loderunner.engine.LevelLoader;
import vavi.games.loderunner.engine.Stage;

import static vavi.games.loderunner.LodeRunnerMod.LOGGER;


/**
 * Level packs.
 * <ul>
 * <li>built-in: {@code data/loderunner/levels/*.txt} in the mod jar</li>
 * <li>user: {@code config/loderunner/*.txt} (text format) and {@code config/loderunner/*.mpf}
 *     (vavi-games-loderunner binary format), the file name without extension is the pack name</li>
 * <li>3d: the same places, {@code *.3d}. 2d and 3d packs are separate lists, a 3d pack can have levels of both depths,
 *     only the levels of the board depth are used</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public final class LevelPacks {

    public static final String DEFAULT_PACK = "basic";

    private static final List<String> BUILTIN = List.of("basic");

    private LevelPacks() {}

    public static Path userDir() {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("loderunner");
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            LOGGER.warn("cannot create " + dir, e);
        }
        return dir;
    }

    /**
     * pack name → level count, re-scanned every call so dropped in files are picked up
     *
     * @param depth board depth, 1: 2d packs
     */
    public static Map<String, Integer> list(int depth) {
        Map<String, Integer> packs = new TreeMap<>();
        for (String name : BUILTIN) {
            packs.put(name, load(name, depth).size());
        }
        try (Stream<Path> files = Files.list(userDir())) {
            files.forEach(p -> {
                String name = baseName(p, depth);
                if (name != null) {
                    int count = load(name, depth).size();
                    if (count > 0 || depth == 1) {
                        packs.put(name, count);
                    }
                }
            });
        } catch (IOException e) {
            LOGGER.warn("cannot list level packs", e);
        }
        return packs;
    }

    private static String baseName(Path p, int depth) {
        String f = p.getFileName().toString();
        for (String suffix : depth > 1 ? List.of(".3d") : List.of(".txt", ".mpf")) {
            if (f.toLowerCase(Locale.ROOT).endsWith(suffix)) {
                return f.substring(0, f.length() - suffix.length());
            }
        }
        return null;
    }

    private interface Reader {
        List<? extends Stage> read(InputStream is, String name) throws IOException;
    }

    /**
     * @param depth board depth, 1: 2d
     * @return levels, empty if not found
     */
    public static List<? extends Stage> load(String name, int depth) {
        try {
            if (depth > 1) {
                return read(name, ".3d", LevelLoader::read3d).stream().filter(l -> l.depth() == depth).toList();
            }
            List<? extends Stage> levels = read(name, ".txt", LevelLoader::readText);
            return levels.isEmpty() ? read(name, ".mpf", LevelLoader::readMpf) : levels;
        } catch (IOException e) {
            LOGGER.warn("cannot load level pack: " + name, e);
        }
        return Collections.emptyList();
    }

    /** the user file, otherwise the built-in one */
    private static List<? extends Stage> read(String name, String suffix, Reader reader) throws IOException {
        Path file = userDir().resolve(name + suffix);
        if (Files.isRegularFile(file)) {
            try (InputStream is = Files.newInputStream(file)) {
                return reader.read(is, name);
            }
        }
        if (BUILTIN.contains(name)) {
            try (InputStream is = LevelPacks.class.getResourceAsStream("/data/loderunner/levels/" + name + suffix)) {
                if (is != null) {
                    return reader.read(is, name);
                }
            }
        }
        return Collections.emptyList();
    }

    /** @return the next pack name (cyclic) */
    public static String next(String current, int depth) {
        List<String> names = new ArrayList<>(list(depth).keySet());
        int i = names.indexOf(current);
        return names.get((i + 1) % names.size());
    }
}
