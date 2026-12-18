package dev.enchantloop;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;

final class StationWalk {
    private static final Direction[] DIRECTIONS = {Direction.EAST, Direction.WEST, Direction.NORTH, Direction.SOUTH};
    private static final double[] HEIGHTS = {0, .23, -.28};
    private final Minecraft mc;
    private Steering steering;
    private Route route;
    private int waypointAge;

    StationWalk(Minecraft mc) { this.mc = mc; }
    record Route(BlockPos target, ArrayDeque<BlockPos> steps) {}

    private BlockHitResult sight(Vec3 eye, BlockPos pos, double reach) {
        Vec3 middle = Vec3.atCenterOf(pos);
        if (eye.distanceToSqr(middle) > (reach + 1) * (reach + 1)) return null;
        for (double y : HEIGHTS) {
            var hit = mc.level.clip(new ClipContext(eye, middle.add(0, y, 0),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)
                && eye.distanceToSqr(hit.getLocation()) <= reach * reach) return hit;
        }
        return null;
    }

    BlockHitResult nearby(Block block) {
        Vec3 eye = mc.player.getEyePosition();
        double reach = mc.player.blockInteractionRange();
        int r = (int) Math.ceil(reach) + 1;
        BlockPos center = BlockPos.containing(eye);
        BlockHitResult best = null;
        double distance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-r,-r,-r), center.offset(r,r,r))) {
            if (!mc.level.getBlockState(pos).is(block)) continue;
            double d = eye.distanceToSqr(Vec3.atCenterOf(pos));
            if (d >= distance || !mc.player.isWithinBlockInteractionRange(pos, 0)) continue;
            var hit = sight(eye, pos, reach);
            if (hit != null) { best = hit; distance = d; }
        }
        return best;
    }

    private boolean clear(BlockPos pos) {
        var state = mc.level.getBlockState(pos);
        if (state.isAir()) return true;
        return state.getFluidState().isEmpty() && state.getCollisionShape(mc.level, pos).isEmpty()
            && !state.is(Blocks.FIRE) && !state.is(Blocks.SOUL_FIRE) && !state.is(Blocks.POWDER_SNOW)
            && !state.is(Blocks.SWEET_BERRY_BUSH) && !state.is(Blocks.WITHER_ROSE)
            && !state.is(Blocks.COBWEB) && !state.is(Blocks.NETHER_PORTAL)
            && !state.is(Blocks.END_PORTAL) && !state.is(Blocks.END_GATEWAY);
    }

    private boolean standable(BlockPos pos) {
        if (!mc.level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
            || !mc.level.getWorldBorder().isWithinBounds(pos)) return false;
        BlockPos below = pos.below();
        var floor = mc.level.getBlockState(below);
        return floor.isCollisionShapeFullBlock(mc.level, below) && floor.getFluidState().isEmpty()
            && !floor.is(Blocks.MAGMA_BLOCK) && !floor.is(Blocks.SLIME_BLOCK)
            && !floor.is(Blocks.ICE) && !floor.is(Blocks.PACKED_ICE) && !floor.is(Blocks.BLUE_ICE)
            && !floor.is(Blocks.FROSTED_ICE) && clear(pos) && clear(pos.above());
    }

    private boolean crossable(BlockPos from, BlockPos to) {
        if (!standable(to)) return false;
        // A step must have enough space to jump back up in either direction.
        if (from.getY() == to.getY()) return true;
        var lower = from.getY() < to.getY() ? from : to;
        return clear(lower.above(2)) && clear(lower.above(3)) && clear((lower == from ? to : from).above(2));
    }

    private boolean groundedMode() {
        return !mc.player.isPassenger() && !mc.player.getAbilities().flying && !mc.player.isInWater()
            && !mc.player.isInLava() && !mc.player.isFallFlying();
    }

    // Visit legal foot positions in order of walking distance. A goal is a clear
    // interaction point, never the block occupied by the workstation itself.
    Route plan(Block block, int radius) {
        var start = mc.player.blockPosition();
        if (!groundedMode() || !mc.player.onGround() || !standable(start)) return null;
        Vec3 eye = mc.player.getEyePosition();
        var targets = new ArrayList<BlockPos>();
        for (var p : BlockPos.betweenClosed(start.offset(-radius,-6,-radius), start.offset(radius,6,radius))) {
            if (mc.level.getBlockState(p).is(block) && p.distSqr(start) <= radius * radius)
                targets.add(p.immutable());
        }
        if (targets.isEmpty()) return null;
        targets.sort(Comparator.comparingDouble(p -> eye.distanceToSqr(Vec3.atCenterOf(p))));
        var previous = new HashMap<BlockPos, BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        previous.put(start, null);
        queue.add(start);
        int best = targets.size();
        BlockPos end = null;
        double reach = mc.player.blockInteractionRange() - .25;
        while (!queue.isEmpty() && best > 0 && previous.size() < 12000) {
            BlockPos here = queue.removeFirst();
            Vec3 view = Vec3.atBottomCenterOf(here).add(0, mc.player.getEyeHeight(), 0);
            for (int i = 0; i < best; i++) {
                if (sight(view, targets.get(i), reach) != null) { best = i; end = here; break; }
            }
            for (var dir : DIRECTIONS) {
                var next = here.relative(dir);
                if (Math.abs(next.getX() - start.getX()) > radius + 3
                    || Math.abs(next.getZ() - start.getZ()) > radius + 3) continue;
                if (!crossable(here, next)) {
                    if (crossable(here, next.above())) next = next.above();
                    else if (crossable(here, next.below())) next = next.below();
                    else continue;
                }
                if (Math.abs(next.getY() - start.getY()) > 6 || previous.containsKey(next)) continue;
                previous.put(next, here);
                queue.addLast(next);
            }
        }
        if (end == null) return null;
        var steps = new ArrayDeque<BlockPos>();
        for (BlockPos p = end; p != null; p = previous.get(p)) steps.addFirst(p);
        return new Route(targets.get(best), steps);
    }

    boolean active() { return steering != null; }

    void begin(Route path) {
        route = path;
        waypointAge = 0;
        steering = new Steering(mc.player);
        mc.player.input = steering;
    }

    void release() {
        if (steering != null && steering.player.input == steering) steering.player.input = steering.original;
        steering = null;
        route = null;
    }

    // Return an error for the owning module to report. Only the module opens menus.
    String advance(Block destination) {
        var player = mc.player;
        if (steering.interrupted || steering.player != player || player.input != steering)
            return "Walking cancelled by movement input.";
        if (!groundedMode() || !mc.level.getBlockState(route.target()).is(destination))
            return "Walking stopped. Player state or workstation changed.";
        var steps = route.steps();
        BlockPos next = steps.getFirst();
        if (++waypointAge > 55 || !standable(next)) return "Walking route blocked. Check the path.";
        Vec3 delta = Vec3.atBottomCenterOf(next).subtract(player.position());
        if (delta.horizontalDistance() > 1.8 || Math.abs(delta.y) > 1.8) return "Moved off the route.";
        if (player.onGround() && Math.abs(delta.y) < .1 && delta.horizontalDistance() < .16) {
            if (steps.size() == 1) {
                steering.aim(0, 0, false);
                if (player.getDeltaMovement().horizontalDistance() < .025) release();
                return null;
            }
            var last = steps.removeFirst();
            next = steps.getFirst();
            if (!crossable(last, next)) return "Walking route changed.";
            waypointAge = 0;
            delta = Vec3.atBottomCenterOf(next).subtract(player.position());
        }
        var velocity = player.getDeltaMovement();
        // Brake before corners and on landing so momentum doesn't carry us off a narrow path.
        double brake = player.onGround() ? 1.2 : 3.2;
        steering.aim(delta.x - velocity.x * brake, delta.z - velocity.z * brake,
            delta.y > .6 && player.onGround() && delta.horizontalDistance() < .95);
        return null;
    }

    // Wrap the existing movement input only during a walk. Never change key bindings or camera yaw.
    private static final class Steering extends ClientInput {
        private final LocalPlayer player;
        private final ClientInput original;
        private double x, z;
        private boolean jump, interrupted;

        Steering(LocalPlayer player) { this.player = player; original = player.input; }
        void aim(double x, double z, boolean jump) { this.x = x; this.z = z; this.jump = jump; }

        @Override public void tick() {
            original.tick();
            if (interrupted || !original.keyPresses.equals(Input.EMPTY) || Minecraft.getInstance().gui.screen() != null) {
                interrupted = true;
                keyPresses = original.keyPresses;
                moveVector = original.getMoveVector();
                return;
            }
            double yaw = Math.toRadians(player.getYRot());
            double scale = 1 / Math.max(.38, Math.hypot(x, z));
            float left = (float) ((x * Math.cos(yaw) + z * Math.sin(yaw)) * scale);
            float forward = (float) ((z * Math.cos(yaw) - x * Math.sin(yaw)) * scale);
            keyPresses = new Input(forward > .1, forward < -.1, left > .1, left < -.1, jump, false, false);
            moveVector = new Vec2(left, forward);
        }
    }
}
