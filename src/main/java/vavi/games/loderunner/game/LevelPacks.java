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
import vavi.games.loderunner.engine.Level;
import vavi.games.loderunner.engine.LevelLoader;

import static vavi.games.loderunner.LodeRunnerMod.LOGGER;


/**
 * Level packs.
 * <ul>
 * <li>built-in: {@code data/loderunner/levels/*.txt} in the mod jar</li>
 * <li>user: {@code config/loderunner/*.txt} (text format) and {@code config/loderunner/*.mpf}
 *     (vavi-games-loderunner binary format), the file name without extension is the pack name</li>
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

    /** pack name → level count, re-scanned every call so dropped in files are picked up */
    public static Map<String, Integer> list() {
        Map<String, Integer> packs = new TreeMap<>();
        for (String name : BUILTIN) {
            packs.put(name, load(name).size());
        }
        try (Stream<Path> files = Files.list(userDir())) {
            files.forEach(p -> {
                String name = baseName(p);
                if (name != null) {
                    packs.put(name, load(name).size());
                }
            });
        } catch (IOException e) {
            LOGGER.warn("cannot list level packs", e);
        }
        return packs;
    }

    private static String baseName(Path p) {
        String f = p.getFileName().toString();
        String lower = f.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".txt") || lower.endsWith(".mpf")) {
            return f.substring(0, f.length() - 4);
        }
        return null;
    }

    /** @return levels, empty if not found */
    public static List<Level> load(String name) {
        try {
            Path txt = userDir().resolve(name + ".txt");
            if (Files.isRegularFile(txt)) {
                try (InputStream is = Files.newInputStream(txt)) {
                    return LevelLoader.readText(is, name);
                }
            }
            Path mpf = userDir().resolve(name + ".mpf");
            if (Files.isRegularFile(mpf)) {
                try (InputStream is = Files.newInputStream(mpf)) {
                    return LevelLoader.readMpf(is, name);
                }
            }
            if (BUILTIN.contains(name)) {
                try (InputStream is = LevelPacks.class.getResourceAsStream("/data/loderunner/levels/" + name + ".txt")) {
                    if (is != null) {
                        return LevelLoader.readText(is, name);
                    }
                }
            }
        } catch (IOException e) {
            LOGGER.warn("cannot load level pack: " + name, e);
        }
        return Collections.emptyList();
    }

    /** @return the next pack name (cyclic) */
    public static String next(String current) {
        List<String> names = new ArrayList<>(list().keySet());
        int i = names.indexOf(current);
        return names.get((i + 1) % names.size());
    }
}
