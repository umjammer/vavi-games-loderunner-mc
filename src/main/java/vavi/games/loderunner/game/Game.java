/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.game;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntitySpawnRequest;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import vavi.games.loderunner.ModContent;
import vavi.games.loderunner.engine.EngineListener;
import vavi.games.loderunner.engine.GameEngine;
import vavi.games.loderunner.engine.Level;
import vavi.games.loderunner.engine.Stage;
import vavi.games.loderunner.engine.Tile;
import vavi.games.loderunner.net.ControlPayload;
import vavi.games.loderunner.net.InputPayload;
import vavi.games.loderunner.net.MinimapPayload;

import static vavi.games.loderunner.LodeRunnerMod.LOGGER;
import static vavi.games.loderunner.LodeRunnerMod.id;


/**
 * One board and its game. Runs on the server thread.
 * <p>
 * The engine owns the game state, minecraft is the view:
 * board cells are real blocks, enemies are mobs ({@link EnemyType}), the runner is a mannequin (remote mode)
 * or the player itself (fpv mode).
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public final class Game implements EngineListener {

    public enum State { IDLE, READY, PLAYING, DYING, CLEARING, GAME_OVER }

    public static final String ENTITY_TAG = "loderunner";

    private static final int START_MEN = 5;
    private static final int MAX_MEN = 999;
    private static final int TICK_MILLIS = 50;

    private static final AttributeModifier FREEZE_SPEED = new AttributeModifier(id("freeze_speed"), -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static final AttributeModifier FREEZE_JUMP = new AttributeModifier(id("freeze_jump"), -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static final AttributeModifier NO_GRAVITY = new AttributeModifier(id("no_gravity"), -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static final AttributeModifier HALF_SIZE = new AttributeModifier(id("half_size"), -0.5, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

    private final ServerLevel level;
    private final BlockPos pos;
    private final Direction facing;
    private final GameSettings settings;

    /** the geometry the board is currently built with, null if not built */
    private BoardGeometry built;
    private BoardGeometry geometry;

    private State state = State.IDLE;
    private int timer;

    private List<? extends Stage> levels = List.of();
    private int levelIndex;
    private GameEngine engine;
    private int seed;
    private int frameAcc;

    private long score;
    private int men;

    /** the player in control */
    private UUID controller;
    private boolean controlling;
    private Vec3 returnPos;
    private float returnYaw, returnPitch;

    private final List<Mob> enemies = new ArrayList<>();
    private LivingEntity runner;
    /** where the last footstep of each enemy was */
    private final Map<Integer, Vec3> lastStep = new HashMap<>();

    /** what is shown in the level planes, [x][y][z], Tile codes + 100 for "nothing yet" */
    private byte[][][] shown;

    private final int breakerId;

    private int lastFacing = 3;

    private final ServerBossEvent bossBar;

    Game(ServerLevel level, BlockPos pos, Direction facing, GameSettings settings) {
        this.level = level;
        this.pos = pos.immutable();
        this.facing = facing;
        this.settings = settings;
        this.geometry = new BoardGeometry(pos, facing, settings.width, settings.depth);
        this.breakerId = -(Math.abs(pos.hashCode()) % 100000) - 1000;
        this.bossBar = new ServerBossEvent(UUID.randomUUID(), Component.literal("LODE RUNNER"),
                BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.NOTCHED_10);
    }

    public ServerLevel level() { return level; }
    public BlockPos pos() { return pos; }
    public Direction facing() { return facing; }
    public GameSettings settings() { return settings; }
    public State state() { return state; }
    public boolean isRunning() { return state != State.IDLE; }
    public UUID controller() { return controller; }
    /** for tests and debugging */
    public GameEngine engine() { return engine; }

    /** @return true if the pos is part of this board */
    public boolean isBoard(BlockPos p) {
        return built != null && built.contains(p);
    }

    public BoardGeometry geometry() {
        return built != null ? built : geometry;
    }

    // ---- lifecycle

    /** builds the board and shows the start level, no game yet */
    public void preview() {
        if (isRunning()) {
            return;
        }
        levels = LevelPacks.load(settings.pack, settings.depth);
        levelIndex = clampLevel(settings.startLevel - 1);
        buildBoard();
        loadLevel();
        state = State.IDLE;
        updateBossBar();
    }

    /** starts a new game, the player becomes the controller */
    public void start(ServerPlayer player) {
        if (isRunning()) {
            stop();
        }
        // a player can control only one game
        Game other = GameManager.get(level.getServer()).controlledBy(player);
        if (other != null && other != this) {
            other.stop();
        }

        levels = LevelPacks.load(settings.pack, settings.depth);
        if (levels.isEmpty()) {
            player.sendSystemMessage(Component.literal("[Lode Runner] no playable level in pack: " + settings.pack).withStyle(ChatFormatting.RED));
            return;
        }
        levelIndex = clampLevel(settings.startLevel - 1);
        score = 0;
        men = START_MEN;
        seed = 0;
        controller = player.getUUID();
        state = State.READY;

        buildBoard();
        loadLevel();

        if (settings.mode == GameSettings.Mode.FPV) {
            returnPos = player.position();
            returnYaw = player.getYRot();
            returnPitch = player.getXRot();
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
        }
        updateBossBar();
        bossBar.addPlayer(player);

        String how = settings.is3d()
                ? "move: W/S/A/D in any direction, climb: jump/sneak, let go a bar: sneak, dig: attack (front) / use (back)"
                : settings.mode == GameSettings.Mode.FPV
                ? "move: W/S/A/D (along your view), climb: jump/sneak, dig: attack (front) / use (back)"
                : "hold the controller: A/D move, W/S or jump/sneak climb, attack/use dig left/right";
        player.sendSystemMessage(Component.literal("[Lode Runner] " + how).withStyle(ChatFormatting.GRAY));
    }

    /** stops the game, the board stays */
    public void stop() {
        releaseController();
        state = State.IDLE;
        bossBar.removeAllPlayers();
        if (built != null) {
            // back to the preview of the start level
            loadLevel();
        }
    }

    /** stops and removes everything */
    public void destroy() {
        releaseController();
        state = State.IDLE;
        bossBar.removeAllPlayers();
        removeEntities();
        clearBoard();
    }

    private int clampLevel(int i) {
        return levels.isEmpty() ? 0 : Math.max(0, Math.min(levels.size() - 1, i));
    }

    // ---- board blocks

    private void buildBoard() {
        settings.normalize();
        geometry = new BoardGeometry(pos, facing, settings.width, settings.depth);
        if (built != null && (built.width() != geometry.width() || built.depth() != geometry.depth())) {
            clearBoard();
        }
        BoardGeometry g = geometry;
        int w = g.width();
        // 3d: a glass box
        BlockState frame = (settings.is3d() ? ModContent.GLASS : ModContent.FRAME).defaultBlockState();
        BlockState screen = (settings.is3d() ? ModContent.GLASS : ModContent.SCREEN).defaultBlockState();
        for (int x = -1; x <= w; x++) {
            for (int y = -1; y <= Level.HEIGHT; y++) {
                set(g.pos(x, y, BoardGeometry.LAYER_BACKGROUND), frame);
                set(g.pos(x, y, BoardGeometry.LAYER_SCREEN), screen);
                if (x == -1 || x == w || y == -1 || y == Level.HEIGHT) {
                    for (int z = 0; z < g.depth(); z++) {
                        set(g.cell(x, y, z), frame);
                    }
                }
            }
        }
        built = g;
        shown = null;
    }

    private void clearBoard() {
        if (built == null) {
            return;
        }
        BoardGeometry g = built;
        for (int x = -1; x <= g.width(); x++) {
            for (int y = -1; y <= Level.HEIGHT; y++) {
                clearBlock(g.pos(x, y, BoardGeometry.LAYER_BACKGROUND));
                clearBlock(g.pos(x, y, BoardGeometry.LAYER_SCREEN));
                for (int z = 0; z < g.depth(); z++) {
                    clearBlock(g.cell(x, y, z));
                }
            }
        }
        level.destroyBlockProgress(breakerId, BlockPos.ZERO, -1);
        built = null;
        shown = null;
    }

    private void clearBlock(BlockPos p) {
        if (isBoardBlock(level.getBlockState(p))) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private static boolean isBoardBlock(BlockState s) {
        Block b = s.getBlock();
        return b == ModContent.FRAME || b == ModContent.SCREEN || b == ModContent.GLASS || b == ModContent.BRICK || b == ModContent.SOLID
                || b == ModContent.TRAP || b == ModContent.LADDER || b == ModContent.BAR || b == ModContent.GOLD;
    }

    private void set(BlockPos p, BlockState s) {
        level.setBlock(p, s, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    /** what the engine cell looks like */
    private byte visible(int x, int y, int z) {
        byte f = engine.fg(x, y, z);
        return switch (f) {
            case Tile.BRICK -> engine.bg(x, y, z) == Tile.BRICK ? Tile.BRICK : Tile.SPACE;
            case Tile.BLOCK, Tile.LADDER, Tile.BAR, Tile.TRAP, Tile.GOLD -> f;
            default -> Tile.SPACE;
        };
    }

    private BlockState stateOf(byte tile, int x, int y, int z) {
        return switch (tile) {
            case Tile.BRICK -> ModContent.BRICK.defaultBlockState();
            case Tile.BLOCK -> ModContent.SOLID.defaultBlockState();
            case Tile.LADDER -> ModContent.LADDER.defaultBlockState().setValue(LadderBlock.FACING, ladderFacing(x, y, z));
            case Tile.BAR -> ModContent.BAR.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, barFacing(x, y, z));
            case Tile.TRAP -> ModContent.TRAP.defaultBlockState();
            case Tile.GOLD -> ModContent.GOLD.defaultBlockState();
            default -> Blocks.AIR.defaultBlockState();
        };
    }

    private boolean isWall(int x, int y, int z) {
        byte b = engine.fg(x, y, z);
        return b == Tile.BRICK || b == Tile.BLOCK;
    }

    /** 3d: the whole ladder leans against the side with the most walls, toward the viewer if there is none */
    private Direction ladderFacing(int x, int y, int z) {
        if (!settings.is3d()) {
            return facing;
        }
        int top = y;
        while (isLadder(x, top - 1, z)) {
            top--;
        }
        Direction right = geometry().right();
        // the wall is behind, in the opposite direction of the facing
        int[] walls = new int[4];
        for (int i = top; isLadder(x, i, z); i++) {
            walls[0] += isWall(x, i, z + 1) ? 1 : 0;
            walls[1] += isWall(x - 1, i, z) ? 1 : 0;
            walls[2] += isWall(x + 1, i, z) ? 1 : 0;
            walls[3] += isWall(x, i, z - 1) ? 1 : 0;
        }
        Direction[] facings = {facing, right, right.getOpposite(), facing.getOpposite()};
        int best = 0;
        for (int i = 1; i < 4; i++) {
            if (walls[i] > walls[best]) {
                best = i;
            }
        }
        return facings[best];
    }

    private boolean isLadder(int x, int y, int z) {
        byte b = engine.fg(x, y, z);
        return b == Tile.LADDER || b == Tile.HIDDEN_LADDER;
    }

    /** 3d: a bar in depth is seen from the side */
    private Direction barFacing(int x, int y, int z) {
        boolean inDepth = engine.fg(x, y, z - 1) == Tile.BAR || engine.fg(x, y, z + 1) == Tile.BAR;
        boolean across = engine.fg(x - 1, y, z) == Tile.BAR || engine.fg(x + 1, y, z) == Tile.BAR;
        return settings.is3d() && inDepth && !across ? geometry().right() : facing;
    }

    private void syncBlocks() {
        if (built == null || engine == null) {
            return;
        }
        int w = built.width();
        if (shown == null) {
            shown = new byte[w][Level.HEIGHT][built.depth()];
            for (byte[][] column : shown) {
                for (byte[] row : column) {
                    java.util.Arrays.fill(row, (byte) 100);
                }
            }
        }
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < Level.HEIGHT; y++) {
                for (int z = 0; z < built.depth(); z++) {
                    byte v = visible(x, y, z);
                    if (shown[x][y][z] != v) {
                        set(built.cell(x, y, z), stateOf(v, x, y, z));
                        shown[x][y][z] = v;
                    }
                }
            }
        }
    }

    // ---- level

    private void loadLevel() {
        if (levels.isEmpty()) {
            levels = LevelPacks.load(settings.pack, settings.depth);
            if (levels.isEmpty()) {
                return;
            }
        }
        levelIndex = clampLevel(levelIndex);
        engine = levels.get(levelIndex).newEngine(geometry.width(), seed, settings.enemySpeed);
        engine.setListener(this);
        frameAcc = 0;
        lastX = engine.runnerPosX();
        lastY = engine.runnerPosY();
        lastZ = engine.runnerPosZ();
        if (settings.is3d()) {
            shown = null; // ladders of different levels can face different sides
        }
        level.destroyBlockProgress(breakerId, BlockPos.ZERO, -1);
        syncBlocks();
        respawnEntities();
        syncEntities();
    }

    private String levelName() {
        return levels.isEmpty() ? "-" : levels.get(levelIndex).name();
    }

    // ---- entities

    private void removeEntities() {
        for (Mob m : enemies) {
            if (m != null) {
                m.discard();
            }
        }
        enemies.clear();
        lastStep.clear();
        if (runner != null) {
            runner.discard();
            runner = null;
        }
        // leftovers (e.g. after a server restart)
        if (built != null || geometry != null) {
            for (Entity e : level.getEntities((Entity) null, geometry().bounds().inflate(1), e -> e.entityTags().contains(ENTITY_TAG))) {
                e.discard();
            }
        }
    }

    private void respawnEntities() {
        removeEntities();
        if (engine == null) {
            return;
        }
        for (int i = 0; i < engine.enemyCount(); i++) {
            enemies.add(createEnemy());
        }
        if (!(isRunning() && settings.mode == GameSettings.Mode.FPV)) {
            runner = createRunner();
        }
    }

    private void prepare(LivingEntity e) {
        e.setNoGravity(true);
        e.setSilent(true);
        e.setPermanentlyInvulnerable(true);
        e.addTag(ENTITY_TAG);
        AttributeInstance scale = e.getAttribute(Attributes.SCALE);
        if (scale != null) {
            scale.setBaseValue(0.5);
        }
        Vec3 p = geometry().feet(1, 1, 0.5);
        e.snapTo(p.x, p.y, p.z, geometry().yawViewer(), 0);
    }

    /** skips {@code EntityType#canSpawn}, monsters are not created on peaceful otherwise */
    private static final EntitySpawnRequest IGNORE_CHECKS = new EntitySpawnRequest(EntitySpawnReason.COMMAND, true);

    private Mob createEnemy() {
        Mob m = settings.enemyType.entity.create(level, IGNORE_CHECKS);
        if (m == null) {
            return null;
        }
        prepare(m);
        m.setNoAi(true);
        m.setPersistenceRequired();
        level.addFreshEntity(m);
        return m;
    }

    private LivingEntity createRunner() {
        LivingEntity r = EntityTypes.MANNEQUIN.create(level, IGNORE_CHECKS);
        if (r == null) {
            return null;
        }
        prepare(r);
        r.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_PICKAXE));
        level.addFreshEntity(r);
        return r;
    }

    private float yawFor(int dir, float current) {
        BoardGeometry g = geometry();
        return switch (dir) {
            case 2, 7 -> g.yawLeft();
            case 3, 8 -> g.yawRight();
            case 4, 5, 9, 11 -> g.yawViewer() + 180; // climbing or going away, back to the viewer
            case 10, 12 -> g.yawViewer();
            default -> current;
        };
    }

    private void place(Entity e, double px, double py, double pz, int dir) {
        Vec3 p = geometry().feet(px, py, pz);
        float yaw = yawFor(dir, e.getYRot());
        e.snapTo(p.x, p.y, p.z, yaw, 0);
        e.setYHeadRot(yaw);
        if (e instanceof LivingEntity l) {
            l.setYBodyRot(yaw);
        }
        e.setDeltaMovement(Vec3.ZERO);
        e.needsSync = true;
    }

    /** the position one frame before */
    private double lastX, lastY, lastZ;

    private Vec3 runnerFeet() {
        if (settings.is3d() && state == State.PLAYING) {
            // frames and ticks have different lengths: between the last two frames, otherwise he moves unevenly
            double t = Math.min(1, frameAcc / (double) Math.max(10, settings.frameMillis));
            return geometry().feet(lastX + (engine.runnerPosX() - lastX) * t, lastY + (engine.runnerPosY() - lastY) * t,
                    lastZ + (engine.runnerPosZ() - lastZ) * t);
        }
        return geometry().feet(engine.runnerPosX(), engine.runnerPosY(), engine.runnerPosZ());
    }

    private Vec3 enemyFeet(int n) {
        return geometry().feet(engine.enemyPosX(n), engine.enemyPosY(n), engine.enemyPosZ(n));
    }

    /** a footstep each time an enemy walked, climbed or hung along one cell */
    private void footstep(int n) {
        Vec3 now = enemyFeet(n);
        int dir = engine.enemyDir(n);
        boolean falling = dir == 6;
        if (state != State.PLAYING || falling || engine.isEnemyAppearing(n) || engine.isEnemyTrapped(n)) {
            lastStep.put(n, now);
            return;
        }
        Vec3 last = lastStep.putIfAbsent(n, now);
        if (last == null || last.distanceToSqr(now) < 1) {
            return;
        }
        lastStep.put(n, now);
        int x = (int) engine.enemyPosX(n);
        int y = (int) engine.enemyPosY(n);
        int z = (int) engine.enemyPosZ(n);
        byte tile = engine.fg(x, y, z);
        SoundEvent s = tile == Tile.LADDER ? SoundEvents.LADDER.stepSound().orElseThrow().value()
                : tile == Tile.BAR ? SoundEvents.VINE.stepSound().orElseThrow().value()
                : settings.enemyType.step != null ? settings.enemyType.step
                : SoundEvents.STONE.stepSound().orElseThrow().value();
        // the fpv player finds the enemies by ear: a volume over 1 is not louder but reaches farther (16 blocks * volume),
        // so the whole board is covered and the loudness tells the distance
        float volume = settings.mode == GameSettings.Mode.FPV ? 2 : 0.4f;
        level.playSound(null, now.x, now.y, now.z, s, SoundSource.HOSTILE, volume, 0.9f + 0.05f * n);
    }

    private void syncEntities() {
        if (engine == null) {
            return;
        }
        for (int i = 0; i < engine.enemyCount(); i++) {
            Mob m = i < enemies.size() ? enemies.get(i) : null;
            if (m == null || m.isRemoved()) {
                m = createEnemy();
                if (i < enemies.size()) {
                    enemies.set(i, m);
                } else {
                    enemies.add(m);
                }
                if (m == null) {
                    continue;
                }
            }
            place(m, engine.enemyPosX(i), engine.enemyPosY(i), engine.enemyPosZ(i), engine.enemyDir(i));
            m.setInvisible(engine.isEnemyAppearing(i));
            footstep(i);
            boolean gold = engine.isEnemyCarryingGold(i);
            if (!settings.enemyType.hands) {
                if (gold && level.getGameTime() % 8 == 0) {
                    Vec3 v = enemyFeet(i);
                    level.sendParticles(ParticleTypes.WAX_ON, v.x, v.y + 0.6, v.z, 2, 0.2, 0.3, 0.2, 0.2);
                }
            } else if (gold != !m.getMainHandItem().isEmpty()) {
                m.setItemSlot(EquipmentSlot.MAINHAND, gold ? new ItemStack(Items.GOLD_INGOT) : ItemStack.EMPTY);
            }
        }

        boolean fpv = isRunning() && settings.mode == GameSettings.Mode.FPV;
        if (fpv) {
            ServerPlayer p = controllerPlayer();
            if (p != null) {
                Vec3 v = runnerFeet();
                p.teleportTo(level, v.x, v.y, v.z, EnumSet.of(Relative.X_ROT, Relative.Y_ROT), 0, 0, false);
                p.setDeltaMovement(Vec3.ZERO);
                p.resetFallDistance();
            }
        } else {
            if (runner == null || runner.isRemoved()) {
                runner = createRunner();
            }
            if (runner != null) {
                place(runner, engine.runnerPosX(), engine.runnerPosY(), engine.runnerPosZ(), engine.runnerDir());
            }
        }
    }

    // ---- controller

    private ServerPlayer controllerPlayer() {
        if (controller == null) {
            return null;
        }
        ServerPlayer p = level.getServer().getPlayerList().getPlayer(controller);
        return p != null && p.level() == level && p.isAlive() ? p : null;
    }

    private boolean shouldControl(ServerPlayer p) {
        if (p == null || !isRunning()) {
            return false;
        }
        return settings.mode == GameSettings.Mode.FPV || p.getMainHandItem().is(ModContent.CONTROLLER);
    }

    private void updateControl() {
        ServerPlayer p = controllerPlayer();
        boolean c = shouldControl(p);
        if (c != controlling && p != null) {
            controlling = c;
            ServerPlayNetworking.send(p, new ControlPayload(c));
            if (c) {
                applyModifiers(p);
            } else {
                removeModifiers(p);
            }
        }
    }

    private void applyModifiers(ServerPlayer p) {
        // walking is suppressed on the client (KeyboardInputMixin), a speed modifier would narrow the fov
        if (settings.mode == GameSettings.Mode.FPV) {
            addModifier(p, Attributes.GRAVITY, NO_GRAVITY);
            addModifier(p, Attributes.SCALE, HALF_SIZE);
        }
    }

    private static void addModifier(ServerPlayer p, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> a, AttributeModifier m) {
        AttributeInstance i = p.getAttribute(a);
        if (i != null) {
            i.addOrUpdateTransientModifier(m);
        }
    }

    public static void removeModifiers(ServerPlayer p) {
        for (var a : List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH, Attributes.GRAVITY, Attributes.SCALE)) {
            AttributeInstance i = p.getAttribute(a);
            if (i != null) {
                i.removeModifier(FREEZE_SPEED.id());
                i.removeModifier(FREEZE_JUMP.id());
                i.removeModifier(NO_GRAVITY.id());
                i.removeModifier(HALF_SIZE.id());
            }
        }
    }

    private void releaseController() {
        ServerPlayer p = level.getServer().getPlayerList().getPlayer(controller != null ? controller : new UUID(0, 0));
        if (p != null) {
            if (controlling) {
                ServerPlayNetworking.send(p, new ControlPayload(false));
            }
            removeModifiers(p);
            if (minimapTiles != null) {
                ServerPlayNetworking.send(p, MinimapPayload.CLEAR);
            }
            if (settings.mode == GameSettings.Mode.FPV && returnPos != null && p.level() == level) {
                p.teleportTo(level, returnPos.x, returnPos.y, returnPos.z, EnumSet.noneOf(Relative.class), returnYaw, returnPitch, false);
            }
        }
        controlling = false;
        controller = null;
        returnPos = null;
        minimapTiles = null;
        if (built != null) {
            evictStrayPlayers();
        }
    }

    /**
     * moves players out of the board who are not the runner of an fpv game, e.g. left in it after the mode changed
     * to remote or after an fpv game ended without returning them. in adventure mode they could not escape.
     * they are put in front of the control block.
     */
    public void evictStrayPlayers() {
        AABB bounds = geometry().bounds();
        for (ServerPlayer p : List.copyOf(level.players())) {
            if (p.isSpectator() || isFpvPlayer(p) || !bounds.contains(p.position())) {
                continue;
            }
            removeModifiers(p);
            Vec3 v = geometry().viewerSpot();
            p.teleportTo(level, v.x, v.y, v.z, EnumSet.noneOf(Relative.class), geometry().yawViewer() + 180, 0, false);
            p.setDeltaMovement(Vec3.ZERO);
            p.resetFallDistance();
            LOGGER.debug("evicted {} from the board: {}", p.getName().getString(), pos);
        }
    }

    /** @return true if the player is inside an fpv game (damage is ignored) */
    public boolean isFpvPlayer(ServerPlayer p) {
        return isRunning() && settings.mode == GameSettings.Mode.FPV && p.getUUID().equals(controller);
    }

    // ---- input

    /** see {@link GameEngine#setInput} */
    private record Input(double h, int v, double d, int dig, int digD) {
        static final Input NONE = new Input(0, 0, 0, 0, 0);
    }

    /** maps raw keys to the engine input */
    private Input mapInput(ServerPlayer p, InputPayload in) {
        if (in == null || !controlling) {
            return Input.NONE;
        }
        if (settings.is3d()) {
            return mapInput3d(p, in);
        }
        BoardGeometry g = geometry();
        int h, v, dig;
        v = (in.has(InputPayload.JUMP) ? 1 : 0) - (in.has(InputPayload.SNEAK) ? 1 : 0);
        if (settings.mode == GameSettings.Mode.REMOTE) {
            h = (in.has(InputPayload.RIGHT) ? 1 : 0) - (in.has(InputPayload.LEFT) ? 1 : 0);
            if (v == 0) {
                v = (in.has(InputPayload.FORWARD) ? 1 : 0) - (in.has(InputPayload.BACK) ? 1 : 0);
            }
            dig = (in.has(InputPayload.USE) ? 1 : 0) - (in.has(InputPayload.ATTACK) ? 1 : 0);
        } else {
            // camera relative
            double yaw = Math.toRadians(p.getYRot());
            double lookX = -Math.sin(yaw), lookZ = Math.cos(yaw);
            double rightX = -Math.cos(yaw), rightZ = -Math.sin(yaw);
            double f = (in.has(InputPayload.FORWARD) ? 1 : 0) - (in.has(InputPayload.BACK) ? 1 : 0);
            double s = (in.has(InputPayload.RIGHT) ? 1 : 0) - (in.has(InputPayload.LEFT) ? 1 : 0);
            double along = g.alongX(lookX * f + rightX * s, lookZ * f + rightZ * s);
            h = along > 0.3 ? 1 : along < -0.3 ? -1 : 0;
            double look = g.alongX(lookX, lookZ);
            if (Math.abs(look) > 0.2) {
                lastFacing = look > 0 ? 1 : -1;
            }
            int front = lastFacing;
            dig = in.has(InputPayload.ATTACK) ? front : in.has(InputPayload.USE) ? -front : 0;
        }
        return new Input(h, v, 0, dig, 0);
    }

    /** 3d is fpv only */
    private Input mapInput3d(ServerPlayer p, InputPayload in) {
        int v = (in.has(InputPayload.JUMP) ? 1 : 0) - (in.has(InputPayload.SNEAK) ? 1 : 0);
        int f = (in.has(InputPayload.FORWARD) ? 1 : 0) - (in.has(InputPayload.BACK) ? 1 : 0);
        int s = (in.has(InputPayload.RIGHT) ? 1 : 0) - (in.has(InputPayload.LEFT) ? 1 : 0);
        int dig = (in.has(InputPayload.ATTACK) ? 1 : 0) - (in.has(InputPayload.USE) ? 1 : 0);
        BoardGeometry g = geometry();
        double yaw = Math.toRadians(p.getYRot());
        double lookX = -Math.sin(yaw), lookZ = Math.cos(yaw);
        // x: right, z: away on the board
        double x = g.alongX(lookX, lookZ);
        double z = g.alongZ(lookX, lookZ);
        // free direction, relative to the view. right of the view is (z, -x)
        double h = x * f + z * s;
        double d = z * f - x * s;
        double length = Math.hypot(h, d);
        if (length > 0) {
            h /= length;
            d /= length;
        }
        // dig along the nearest axis of the view
        boolean across = Math.abs(x) >= Math.abs(z);
        return new Input(h, v, d, across ? (int) Math.signum(x) * dig : 0, across ? 0 : (int) Math.signum(z) * dig);
    }

    // ---- tick

    /** the board blocks exist already (loaded from the save) */
    void markBuilt() {
        built = geometry;
        needsPreview = true;
    }

    private boolean needsPreview;

    void tick() {
        if (built == null) {
            return;
        }
        if (needsPreview) {
            needsPreview = false;
            preview();
        }

        if (isRunning()) {
            ServerPlayer p = controllerPlayer();
            if (p == null) {
                LOGGER.info("controller left, stop: " + pos);
                stop();
                return;
            }
            updateControl();
            if (level.getGameTime() % 20 == 0) {
                updateBossBarPlayers();
            }

            InputPayload in = GameManager.get(level.getServer()).input(controller);
            Input input = mapInput(p, in);

            switch (state) {
            case READY -> {
                if (!input.equals(Input.NONE)) {
                    state = State.PLAYING;
                } else if (level.getGameTime() % 10 == 0 && runner != null) {
                    // blink
                    runner.setInvisible(!runner.isInvisible());
                }
            }
            case PLAYING -> {
                if (runner != null) {
                    runner.setInvisible(false);
                }
                frameAcc += TICK_MILLIS;
                int frameMillis = Math.max(10, settings.frameMillis);
                while (frameAcc >= frameMillis && state == State.PLAYING) {
                    frameAcc -= frameMillis;
                    lastX = engine.runnerPosX();
                    lastY = engine.runnerPosY();
                    lastZ = engine.runnerPosZ();
                    engine.setInput(input.h, input.v, input.d, input.dig, input.digD);
                    GameEngine.Result r = engine.frame();
                    if (r == GameEngine.Result.DIED) {
                        died();
                    } else if (r == GameEngine.Result.CLEARED) {
                        cleared();
                    }
                }
                if (runner != null && engine.isDigging() && level.getGameTime() % 4 == 0) {
                    runner.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
                }
            }
            case DYING -> {
                if (--timer <= 0) {
                    if (men <= 0) {
                        state = State.GAME_OVER;
                        timer = 60;
                        title(Component.literal("GAME OVER").withStyle(ChatFormatting.RED), Component.literal(String.format("SCORE %07d", score)));
                    } else {
                        seed = engine.seed();
                        loadLevel();
                        state = State.READY;
                    }
                }
            }
            case CLEARING -> {
                if (timer > 0 && timer % 2 == 0 && timer > 16) {
                    score += 100; // 2200 in total, like the original count up
                    sound(runnerFeet(), SoundEvents.NOTE_BLOCK_BIT.value(), 0.5f, 0.5f + (60 - timer) / 40f);
                }
                if (--timer <= 0) {
                    seed = engine.seed();
                    levelIndex = (levelIndex + 1) % levels.size();
                    loadLevel();
                    state = State.READY;
                    title(Component.literal(String.format("LEVEL %03d", levelIndex + 1)), Component.literal(levelName()));
                }
            }
            case GAME_OVER -> {
                if (--timer <= 0) {
                    stop();
                    return;
                }
            }
            default -> {}
            }
            updateBossBar();
        }

        syncBlocks();
        syncEntities();
        sendMinimap();
        if (level.getGameTime() % 10 == 0) {
            evictStrayPlayers();
        }
    }

    // ---- fpv mini map

    /** the tiles last sent to the fpv player, null: send them again */
    private byte[] minimapTiles;
    private byte[] minimapPlan;

    /** 3d: the floor the runner is on, seen from above */
    private byte[] plan() {
        int d = built.depth();
        byte[] plan = new byte[built.width() * d];
        int y = engine.runnerY();
        for (int x = 0; x < built.width(); x++) {
            for (int z = 0; z < d; z++) {
                byte v = visible(x, y, z);
                if (v == Tile.SPACE) {
                    // a trap looks like a floor
                    byte below = y + 1 < Level.HEIGHT ? visible(x, y + 1, z) : Tile.BLOCK;
                    if (below == Tile.BRICK || below == Tile.BLOCK || below == Tile.TRAP) {
                        v = MinimapPayload.PLAN_FLOOR;
                    } else if (below == Tile.LADDER) {
                        v = Tile.LADDER;
                    }
                }
                plan[x * d + z] = v;
            }
        }
        return plan;
    }

    private void sendMinimap() {
        if (!(isRunning() && settings.mode == GameSettings.Mode.FPV) || built == null || engine == null) {
            return;
        }
        ServerPlayer p = controllerPlayer();
        if (p == null) {
            return;
        }
        if (!settings.minimap) {
            if (minimapTiles != null) { // switched off while playing
                minimapTiles = null;
                ServerPlayNetworking.send(p, MinimapPayload.CLEAR);
            }
            return;
        }
        int w = built.width();
        byte[] tiles = new byte[w * Level.HEIGHT];
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < Level.HEIGHT; y++) {
                byte v = visible(x, y, engine.runnerZ());
                for (int z = 0; z < built.depth() && v == Tile.SPACE; z++) {
                    if (visible(x, y, z) == Tile.GOLD) {
                        v = MinimapPayload.GOLD_OTHER_SLICE;
                    }
                }
                tiles[x * Level.HEIGHT + y] = v;
            }
        }
        byte[] plan = settings.is3d() ? plan() : new byte[0];
        boolean changed = !java.util.Arrays.equals(tiles, minimapTiles) || !java.util.Arrays.equals(plan, minimapPlan);
        if (changed) {
            minimapTiles = tiles;
            minimapPlan = plan;
        }
        int n = engine.enemyCount();
        float[] enemies = new float[n * 3];
        byte[] flags = new byte[n];
        for (int i = 0; i < n; i++) {
            enemies[i * 3] = (float) engine.enemyPosX(i);
            enemies[i * 3 + 1] = (float) engine.enemyPosY(i);
            enemies[i * 3 + 2] = (float) engine.enemyPosZ(i);
            flags[i] = (byte) ((engine.isEnemyCarryingGold(i) ? MinimapPayload.CARRYING_GOLD : 0)
                    | (engine.isEnemyTrapped(i) ? MinimapPayload.TRAPPED : 0)
                    | (engine.isEnemyAppearing(i) ? MinimapPayload.APPEARING : 0)
                    | (engine.enemyZ(i) != engine.runnerZ() ? MinimapPayload.OTHER_SLICE : 0));
        }
        float[] runner = {(float) engine.runnerPosX(), (float) engine.runnerPosY(), (float) engine.runnerPosZ()};
        ServerPlayNetworking.send(p, new MinimapPayload(w, changed ? tiles : new byte[0], changed ? plan : new byte[0], runner, enemies, flags));
    }

    private void died() {
        state = State.DYING;
        timer = 40;
        men--;
        level.destroyBlockProgress(breakerId, BlockPos.ZERO, -1);
        Vec3 v = runnerFeet();
        level.sendParticles(ParticleTypes.POOF, v.x, v.y + 0.3, v.z, 20, 0.2, 0.2, 0.2, 0.02);
        sound(v, SoundEvents.PLAYER_HURT, 1, 1);
    }

    private void cleared() {
        state = State.CLEARING;
        timer = 60;
        if (men < MAX_MEN) {
            men++;
        }
        Vec3 v = runnerFeet();
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, v.x, v.y + 0.5, v.z, 40, 0.3, 0.3, 0.3, 0.3);
        sound(v, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
    }

    // ---- status

    private void updateBossBar() {
        // gold left / initial gold is unknown after pickups, use the level data
        int total = engine == null || levels.isEmpty() ? 0 : levels.get(levelIndex).goldCount();
        int left = engine != null ? Math.max(0, engine.goldLeft()) : 0;
        bossBar.setName(Component.literal(String.format("LEVEL %03d   SCORE %07d   MEN %03d   GOLD %d", levelIndex + 1, score, men, left)));
        bossBar.setProgress(total == 0 ? 1 : Math.max(0, Math.min(1, (total - left) / (float) total)));
        bossBar.setColor(left <= 0 ? BossEvent.BossBarColor.GREEN : BossEvent.BossBarColor.YELLOW);
    }

    private void updateBossBarPlayers() {
        var box = geometry().bounds().inflate(48);
        for (ServerPlayer p : level.players()) {
            boolean near = box.contains(p.position()) || p.getUUID().equals(controller);
            if (near && !bossBar.getPlayers().contains(p)) {
                bossBar.addPlayer(p);
            } else if (!near && bossBar.getPlayers().contains(p)) {
                bossBar.removePlayer(p);
            }
        }
    }

    private void title(Component title, Component subtitle) {
        for (ServerPlayer p : bossBar.getPlayers()) {
            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket(5, 30, 10));
            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(subtitle));
            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket(title));
        }
    }

    private void sound(Vec3 v, Holder<SoundEvent> s, float volume, float pitch) {
        sound(v, s.value(), volume, pitch);
    }

    private void sound(Vec3 v, SoundEvent s, float volume, float pitch) {
        level.playSound(null, v.x, v.y, v.z, s, SoundSource.BLOCKS, volume, pitch);
    }

    private Vec3 cellCenter(int x, int y, int z) {
        return Vec3.atCenterOf(geometry().cell(x, y, z));
    }

    // ---- engine events

    @Override
    public void score(int points) {
        score += points;
    }

    @Override
    public void goldCollected(int x, int y, int z) {
        Vec3 c = cellCenter(x, y, z);
        level.sendParticles(ParticleTypes.WAX_ON, c.x, c.y - 0.2, c.z, 8, 0.25, 0.2, 0.25, 0.5);
        sound(c, SoundEvents.EXPERIENCE_ORB_PICKUP, 1, 1);
    }

    @Override
    public void digging(int x, int y, int z, int count) {
        level.destroyBlockProgress(breakerId, geometry().cell(x, y, z), Math.min(9, count * 10 / 12));
        if (count % 4 == 0) {
            sound(cellCenter(x, y, z), SoundEvents.STONE.hitSound().orElseThrow(), 0.5f, 1);
        }
    }

    @Override
    public void digCanceled(int x, int y, int z) {
        level.destroyBlockProgress(breakerId, geometry().cell(x, y, z), -1);
    }

    @Override
    public void dug(int x, int y, int z) {
        BlockPos p = geometry().cell(x, y, z);
        level.destroyBlockProgress(breakerId, p, -1);
        level.levelEvent(null, 2001, p, Block.getId(ModContent.BRICK.defaultBlockState()));
    }

    @Override
    public void holeClosing(int x, int y, int z, int stage) {
        Vec3 c = cellCenter(x, y, z);
        level.sendParticles(ParticleTypes.SMOKE, c.x, c.y, c.z, 4 * stage, 0.3, 0.3, 0.3, 0.01);
    }

    @Override
    public void holeClosed(int x, int y, int z) {
        sound(cellCenter(x, y, z), SoundEvents.STONE.placeSound().orElseThrow(), 1, 1);
    }

    @Override
    public void enemyTrapped(int n) {
        sound(enemyFeet(n), settings.enemyType.hurt, 1, 1.2f);
    }

    @Override
    public void enemyKilled(int n, int x, int y, int z) {
        Vec3 c = cellCenter(x, y, z);
        level.sendParticles(ParticleTypes.POOF, c.x, c.y, c.z, 12, 0.3, 0.3, 0.3, 0.02);
        sound(c, settings.enemyType.death, 1, 1);
    }

    @Override
    public void enemyReborn(int n) {
        Vec3 v = enemyFeet(n);
        level.sendParticles(ParticleTypes.WITCH, v.x, v.y + 0.3, v.z, 10, 0.2, 0.2, 0.2, 0.01);
    }

    @Override
    public void enemyAppeared(int n) {
        Vec3 v = enemyFeet(n);
        level.sendParticles(ParticleTypes.POOF, v.x, v.y + 0.3, v.z, 8, 0.2, 0.2, 0.2, 0.01);
        sound(v, SoundEvents.ENDERMAN_TELEPORT, 0.5f, 1.5f);
    }

    @Override
    public void enemyTookGold(int n, int x, int y, int z) {
        sound(cellCenter(x, y, z), SoundEvents.ITEM_PICKUP, 0.5f, 0.8f);
    }

    @Override
    public void goldDropped(int x, int y, int z) {
        sound(cellCenter(x, y, z), SoundEvents.ITEM_PICKUP, 0.5f, 1.2f);
    }

    @Override
    public void escapeLaddersShown() {
        sound(runnerFeet(), SoundEvents.PLAYER_LEVELUP, 1, 1);
        title(Component.empty(), Component.literal("ESCAPE!").withStyle(ChatFormatting.GREEN));
    }

    // ---- menu

    private MutableComponent button(String label, String args, String hover, ChatFormatting color) {
        String cmd = String.format("/loderunner %d %d %d %s", pos.getX(), pos.getY(), pos.getZ(), args);
        return Component.literal("[" + label + "]").withStyle(s -> s.withColor(color)
                .withClickEvent(new ClickEvent.RunCommand(cmd))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
    }

    private MutableComponent option(String label, String args, String hover, boolean selected) {
        return button(label, args, hover, selected ? ChatFormatting.YELLOW : ChatFormatting.AQUA);
    }

    public void showMenu(ServerPlayer p) {
        var packs = LevelPacks.list(settings.depth);
        int count = packs.getOrDefault(settings.pack, 0);
        p.sendSystemMessage(Component.literal("── Lode Runner ── ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(isRunning() ? "playing" : "idle").withStyle(ChatFormatting.GRAY)));
        p.sendSystemMessage(Component.literal(String.format(" pack: %s (%d levels)  level: %d  size: %dx16%s  mode: %s  speed: %dms  enemy: %s %d  minimap: %s",
                settings.pack, count, settings.startLevel, settings.width,
                settings.is3d() ? "x" + settings.depth : "", settings.mode.name().toLowerCase(), settings.frameMillis,
                settings.enemyType.id(), settings.enemySpeed, settings.minimap ? "on" : "off")));
        p.sendSystemMessage(Component.literal(" ")
                .append(button(isRunning() ? "Restart" : "Start", "start", "start a new game", ChatFormatting.GREEN)).append(" ")
                .append(button("Stop", "stop", "stop the game", ChatFormatting.RED)).append("  size ")
                .append(button("26", "size 26", "PC-8801/9801 size", settings.width == 26 ? ChatFormatting.YELLOW : ChatFormatting.AQUA)).append(" ")
                .append(button("28", "size 28", "Apple II size", settings.width == 28 ? ChatFormatting.YELLOW : ChatFormatting.AQUA)).append("  mode ")
                .append(button("FPV", "mode fpv", "be the runner yourself", settings.mode == GameSettings.Mode.FPV ? ChatFormatting.YELLOW : ChatFormatting.AQUA)).append(" ")
                .append(settings.is3d() ? Component.literal("(3d is fpv only)").withStyle(ChatFormatting.GRAY)
                        : option("Remote", "mode remote", "control the runner from outside with the controller", settings.mode == GameSettings.Mode.REMOTE)));
        MutableComponent line = Component.literal(" 3d ");
        for (int d : GameSettings.DEPTHS) {
            line.append(option(d == 1 ? "Off" : String.valueOf(d), "3d " + (d == 1 ? "off" : d),
                    d == 1 ? "flat board" : "glass box, " + d + " blocks deep, fpv only", settings.depth == d)).append(" ");
        }
        line.append(" enemy ");
        for (EnemyType t : EnemyType.values()) {
            line.append(option(t.id(), "enemy " + t.id(), "enemy character", settings.enemyType == t)).append(" ");
        }
        line.append(" minimap ")
                .append(option("On", "minimap on", "show the mini map in fpv mode", settings.minimap)).append(" ")
                .append(option("Off", "minimap off", "hide the mini map", !settings.minimap));
        p.sendSystemMessage(line);
        p.sendSystemMessage(Component.literal(" level ")
                .append(button("-", "level " + Math.max(1, settings.startLevel - 1), "previous level", ChatFormatting.AQUA)).append(" ")
                .append(button("+", "level " + Math.min(Math.max(1, count), settings.startLevel + 1), "next level", ChatFormatting.AQUA)).append("  pack ")
                .append(button("Next", "pack " + LevelPacks.next(settings.pack, settings.depth), "next level pack, put *.txt / *.mpf / *.3d in config/loderunner/", ChatFormatting.AQUA)).append("  speed ")
                .append(button("-", "speed " + Math.min(100, settings.frameMillis + 5), "slower", ChatFormatting.AQUA)).append(" ")
                .append(button("+", "speed " + Math.max(10, settings.frameMillis - 5), "faster", ChatFormatting.AQUA)).append("  enemy speed ")
                .append(button("-", "enemy " + Math.max(0, settings.enemySpeed - 1), "slower enemies", ChatFormatting.AQUA)).append(" ")
                .append(button("+", "enemy " + Math.min(6, settings.enemySpeed + 1), "faster enemies", ChatFormatting.AQUA)).append("  ")
                .append(button("Remove", "remove", "remove the board", ChatFormatting.DARK_RED)));
    }

    /** called after a setting was changed */
    public void settingsChanged() {
        if (!isRunning()) {
            preview();
            evictStrayPlayers();
        }
    }
}
