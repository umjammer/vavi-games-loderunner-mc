/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import vavi.games.loderunner.block.BarBlock;
import vavi.games.loderunner.block.BoardLadderBlock;
import vavi.games.loderunner.block.ControlBlock;
import vavi.games.loderunner.item.ControllerItem;

import static vavi.games.loderunner.LodeRunnerMod.id;


/**
 * Blocks and items.
 * <p>
 * Board blocks reuse vanilla textures (bricks, stone, ladder, vine, gold block, glass, black concrete)
 * but are unbreakable by players, the game engine owns them.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public final class ModContent {

    private ModContent() {}

    private static BlockBehaviour.Properties board(String name) {
        return BlockBehaviour.Properties.of()
                .setId(ResourceKey.create(Registries.BLOCK, id(name)))
                .strength(-1.0f, 3600000.0f)
                .noLootTable()
                .pushReaction(PushReaction.IMMOVEABLE)
                .isValidSpawn((s, l, p, e) -> false);
    }

    /** 1st plane, background, and the board frame */
    public static final Block FRAME = new Block(board("frame").mapColor(MapColor.COLOR_BLACK).sound(BlockSoundSets.STONE));
    /** 3rd plane, foreground: an invisible wall (empty model), still a solid block */
    public static final Block SCREEN = new TransparentBlock(board("screen").sound(BlockSoundSets.GLASS).noOcclusion()
            .isRedstoneConductor((s, l, p) -> false).isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p, a) -> false));
    /** 3d: the visible glass box around the stage */
    public static final Block GLASS = new TransparentBlock(board("glass").sound(BlockSoundSets.GLASS).noOcclusion()
            .isRedstoneConductor((s, l, p) -> false).isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p, a) -> false));
    /** diggable */
    public static final Block BRICK = new Block(board("brick").mapColor(MapColor.COLOR_RED).sound(BlockSoundSets.STONE));
    /** not diggable */
    public static final Block SOLID = new Block(board("solid").mapColor(MapColor.STONE).sound(BlockSoundSets.STONE));
    /** looks like a brick, falls through */
    public static final Block TRAP = new Block(board("trap").mapColor(MapColor.COLOR_RED).sound(BlockSoundSets.STONE).noCollision()
            .isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p, a) -> false));
    public static final Block LADDER = new BoardLadderBlock(board("ladder").sound(BlockSoundSets.LADDER).noOcclusion());
    /** hand-over-hand bar, a vine that never grows */
    public static final Block BAR = new BarBlock(board("bar").sound(BlockSoundSets.VINE).noCollision().noOcclusion());
    public static final Block GOLD = new Block(board("gold").noOcclusion().mapColor(MapColor.GOLD).sound(BlockSoundSets.METAL).noCollision()
            .isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p, a) -> false).lightLevel(s -> 7));

    /** meta game block: spawns the board, settings */
    public static final Block CONTROL_BLOCK = new ControlBlock(BlockBehaviour.Properties.of()
            .setId(ResourceKey.create(Registries.BLOCK, id("control_block")))
            .mapColor(MapColor.COLOR_RED).strength(1.5f, 6.0f).sound(BlockSoundSets.STONE));

    public static final Item CONTROL_BLOCK_ITEM = new BlockItem(CONTROL_BLOCK, new Item.Properties()
            .setId(ResourceKey.create(Registries.ITEM, id("control_block"))).useBlockDescriptionPrefix());

    /** meta game item: the remote controller */
    public static final Item CONTROLLER = new ControllerItem(new Item.Properties()
            .setId(ResourceKey.create(Registries.ITEM, id("controller"))).stacksTo(1));

    static void register() {
        Registry.register(BuiltInRegistries.BLOCK, id("frame"), FRAME);
        Registry.register(BuiltInRegistries.BLOCK, id("screen"), SCREEN);
        Registry.register(BuiltInRegistries.BLOCK, id("glass"), GLASS);
        Registry.register(BuiltInRegistries.BLOCK, id("brick"), BRICK);
        Registry.register(BuiltInRegistries.BLOCK, id("solid"), SOLID);
        Registry.register(BuiltInRegistries.BLOCK, id("trap"), TRAP);
        Registry.register(BuiltInRegistries.BLOCK, id("ladder"), LADDER);
        Registry.register(BuiltInRegistries.BLOCK, id("bar"), BAR);
        Registry.register(BuiltInRegistries.BLOCK, id("gold"), GOLD);
        Registry.register(BuiltInRegistries.BLOCK, id("control_block"), CONTROL_BLOCK);
        Registry.register(BuiltInRegistries.ITEM, id("control_block"), CONTROL_BLOCK_ITEM);
        Registry.register(BuiltInRegistries.ITEM, id("controller"), CONTROLLER);

        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(output -> {
            output.accept(CONTROL_BLOCK_ITEM);
            output.accept(CONTROLLER);
        });
    }
}
