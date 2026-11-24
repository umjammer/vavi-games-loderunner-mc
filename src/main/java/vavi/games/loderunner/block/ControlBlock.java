/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import vavi.games.loderunner.game.GameManager;


/**
 * The meta game block. Place it, the board will be built behind it (seen from the player who placed it).
 * right click: menu (settings, start, stop) in the chat.
 * sneak + right click: start / restart the game.
 * break: removes the board.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public class ControlBlock extends HorizontalDirectionalBlock {

    public ControlBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // the front faces the player
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel serverLevel) {
            GameManager.get(serverLevel.getServer()).create(serverLevel, pos, state.getValue(FACING),
                    placer instanceof ServerPlayer p ? p : null);
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return interact(state, level, pos, player);
    }

    /**
     * right click: the menu, sneak + right click: start.
     * called from a {@code UseBlockCallback} too, vanilla skips the block when sneaking with an item in the hand
     * (always the case in creative mode, the placed control block stays in the hand).
     */
    public static InteractionResult interact(BlockState state, Level level, BlockPos pos, Player player) {
        if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
            GameManager manager = GameManager.get(serverLevel.getServer());
            var game = manager.getOrCreate(serverLevel, pos, state.getValue(FACING));
            if (player.isShiftKeyDown()) {
                game.start(serverPlayer);
            } else {
                game.showMenu(serverPlayer);
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        GameManager.get(level.getServer()).remove(level, pos);
    }
}
