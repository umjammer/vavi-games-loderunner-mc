/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.loderunner.game;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import vavi.games.loderunner.engine.Level;


/**
 * Maps board cells to the world.
 * <pre>
 *   viewer → control block → (1 block gap) → screen (invisible) → level plane → background
 *            depth 0                          depth 2          depth 3       depth 4
 * </pre>
 * in 3d the level has 4 or 8 planes (slices, z = 0 is the nearest to the viewer), the background is behind the last one.
 * <p>
 * The board is centered on the control block, the frame bottom row is at the control block height.
 * cell (0, 0) is the top left as seen by the viewer. the frame is at x = -1, x = width, y = -1, y = 16.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-23 nsano initial version <br>
 */
public final class BoardGeometry {

    public static final int LAYER_BACKGROUND = 0;
    public static final int LAYER_LEVEL = 1;
    public static final int LAYER_SCREEN = 2;

    private final BlockPos origin;
    /** toward the viewer */
    private final Direction facing;
    private final Direction back;
    private final Direction right;
    private final int width;
    private final int depth;

    /** @param depth number of level planes, 1: 2d */
    public BoardGeometry(BlockPos control, Direction facing, int width, int depth) {
        this.origin = control;
        this.facing = facing;
        this.back = facing.getOpposite();
        this.right = facing.getCounterClockWise();
        this.width = width;
        this.depth = depth;
    }

    public int width() {
        return width;
    }

    public int depth() {
        return depth;
    }

    public Direction facing() {
        return facing;
    }

    public Direction right() {
        return right;
    }

    /** the world block of a layer, {@link #LAYER_LEVEL} is the level plane nearest to the viewer */
    public BlockPos pos(int x, int y, int layer) {
        return at(x, y, layer == LAYER_BACKGROUND ? 3 + depth : 4 - layer);
    }

    /** the world block of a level cell */
    public BlockPos cell(int x, int y, int z) {
        return at(x, y, 3 + z);
    }

    private BlockPos at(int x, int y, int distance) {
        return origin.relative(back, distance).relative(right, x - width / 2).above(Level.HEIGHT - y);
    }

    /**
     * @param px cell units, cell centers are x + 0.5
     * @param py cell units, cell centers are y + 0.5 (downward)
     * @param pz cell units, cell centers are z + 0.5 (away from the viewer)
     * @return the feet position of an entity in the level
     */
    public Vec3 feet(double px, double py, double pz) {
        Vec3 c = Vec3.atCenterOf(cell(0, 0, 0));
        double dx = px - 0.5;
        double dy = py - 0.5;
        double dz = pz - 0.5;
        return new Vec3(c.x + right.getStepX() * dx + back.getStepX() * dz, c.y - dy - 0.5,
                c.z + right.getStepZ() * dx + back.getStepZ() * dz);
    }

    /** where a viewer stands, in front of the control block */
    public Vec3 viewerSpot() {
        return Vec3.atBottomCenterOf(origin.relative(facing, 2));
    }

    /** yaw facing toward the right side of the board */
    public float yawRight() {
        return right.toYRot();
    }

    public float yawLeft() {
        return right.getOpposite().toYRot();
    }

    /** yaw facing toward the viewer */
    public float yawViewer() {
        return facing.toYRot();
    }

    /** horizontal component along the board's x axis */
    public double alongX(double dx, double dz) {
        return dx * right.getStepX() + dz * right.getStepZ();
    }

    /** horizontal component away from the viewer */
    public double alongZ(double dx, double dz) {
        return dx * back.getStepX() + dz * back.getStepZ();
    }

    /** the whole board including the frame */
    public AABB bounds() {
        BlockPos a = pos(-1, -1, LAYER_BACKGROUND);
        BlockPos b = pos(width, Level.HEIGHT, LAYER_SCREEN);
        return new AABB(Vec3.atLowerCornerOf(BlockPos.min(a, b)), Vec3.atLowerCornerOf(BlockPos.max(a, b)).add(1, 1, 1));
    }

    public boolean contains(BlockPos pos) {
        return bounds().contains(Vec3.atCenterOf(pos));
    }
}
