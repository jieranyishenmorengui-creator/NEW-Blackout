package kassuk.addon.blackout.utils;

import kassuk.addon.blackout.enums.RotationType;
import kassuk.addon.blackout.enums.SwingState;
import kassuk.addon.blackout.enums.SwingType;
import kassuk.addon.blackout.managers.Managers;
import kassuk.addon.blackout.timers.TimerList;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.thrown.ExperienceBottleEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.client.network.SequencedPacketCreator;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * @author OLEPOSSU
 */
public class BlockUtil {
    private static final double TOP_CLICK_Y = 0.82;
    private static final double BOTTOM_CLICK_Y = 0.18;

    public static final TimerList<BlockPos> placed = new TimerList<>();

    public static void tick() {
        placed.update();
    }

    // ---- Placement ----

    /** One-shot: get place data + rotate + place + track. No inventory — module handles that. */
    public static boolean place(BlockPos pos, Hand hand, boolean topHalf, int priority, long rotKey) {
        if (!canReplace(pos)) return false;

        PlaceData data = getPlaceData(pos);
        if (!data.valid()) return false;

        if (!tryRotate(data, priority, rotKey)) return false;

        double clickY = topHalf ? TOP_CLICK_Y : BOTTOM_CLICK_Y;
        Vec3d hit = new Vec3d(
            data.pos().getX() + 0.5 + data.dir().getVector().getX() * 0.35,
            data.pos().getY() + clickY,
            data.pos().getZ() + 0.5 + data.dir().getVector().getZ() * 0.35
        );

        placeBlock(hand, hit, data.dir(), data.pos());
        placed.add(pos, 1);
        return true;
    }

    /** Place hitting block center (obsidian mode etc). */
    public static boolean placeCenter(BlockPos pos, Hand hand, int priority, long rotKey) {
        if (!canReplace(pos)) return false;

        PlaceData data = getPlaceData(pos);
        if (!data.valid()) return false;

        if (!tryRotate(data, priority, rotKey)) return false;

        placeBlock(hand, data.pos().toCenterPos(), data.dir(), data.pos());
        placed.add(pos, 1);
        return true;
    }

    /** Interact with a block (open/close trapdoor, click button, etc). */
    public static boolean interact(BlockPos pos, int priority, long rotKey) {
        if (isOutOfRange(pos)) return false;

        boolean rotated = !SettingUtils.shouldRotate(RotationType.Interact)
            || Managers.ROTATION.start(pos, priority, RotationType.Interact, rotKey);
        if (!rotated) return false;

        Direction side = SettingUtils.getPlaceOnDirection(pos);
        interactBlock(Hand.MAIN_HAND, pos, side == null ? Direction.UP : side);
        if (SettingUtils.shouldRotate(RotationType.Interact)) Managers.ROTATION.end(rotKey);
        return true;
    }

    // ---- Rotation ----

    public static boolean tryRotate(PlaceData data, int priority, long rotKey) {
        if (!SettingUtils.shouldRotate(RotationType.BlockPlace)) return true;
        return Managers.ROTATION.start(data.pos().offset(data.dir()), priority, RotationType.BlockPlace, rotKey);
    }

    public static void endRotate(long rotKey) {
        Managers.ROTATION.end(rotKey);
    }

    // ---- Place Data ----

    /** Full 6-direction search with per-direction ANDDir → AND → next. */
    public static PlaceData getPlaceData(BlockPos pos) {
        return getPlaceData(pos, placed::contains);
    }

    /** With external placed filter (e.g. module's own placed list). */
    public static PlaceData getPlaceData(BlockPos pos, Predicate<BlockPos> placedFilter) {
        for (Direction d : Direction.values()) {
            PlaceData pd = SettingUtils.getPlaceDataANDDir(pos, p -> p == d);
            if (pd.valid()) return pd;
            pd = SettingUtils.getPlaceDataAND(pos, p -> p == d, placedFilter);
            if (pd.valid()) return pd;
        }
        return SettingUtils.getPlaceDataOR(pos, placedFilter);
    }

    /** Target-aware: prioritize faces closest to target box, UP/DOWN as fallback. */
    public static PlaceData getPlaceData(BlockPos pos, Box targetBox) {
        return getPlaceData(pos, targetBox, placed::contains);
    }

    /** Target-aware with external placed filter and block filter. */
    public static PlaceData getPlaceData(BlockPos pos, Box targetBox, Predicate<BlockPos> placedFilter) {
        return getPlaceData(pos, targetBox, placedFilter, null);
    }

    /** Target-aware with external placed filter and block filter. */
    public static PlaceData getPlaceData(BlockPos pos, Box targetBox, Predicate<BlockPos> placedFilter, Predicate<BlockPos> blockFilter) {
        if (targetBox == null) return getPlaceData(pos, placedFilter);

        List<Direction> dirs = getDirectionPriority(pos, targetBox);
        dirs.add(Direction.UP);
        dirs.add(Direction.DOWN);

        for (Direction dir : dirs) {
            PlaceData pd = SettingUtils.getPlaceDataANDDir(pos, p -> p == dir);
            if (pd.valid() && !isBlockFiltered(pd.pos(), blockFilter)) return pd;
            pd = SettingUtils.getPlaceDataAND(pos, p -> p == dir, placedFilter);
            if (pd.valid() && !isBlockFiltered(pd.pos(), blockFilter)) return pd;
        }
        return SettingUtils.getPlaceDataOR(pos, placedFilter);
    }

    private static boolean isBlockFiltered(BlockPos pos, Predicate<BlockPos> blockFilter) {
        return blockFilter != null && blockFilter.test(pos);
    }

    /** Horizontal directions sorted by distance to target box — same as original. */
    private static List<Direction> getDirectionPriority(BlockPos pos, Box targetBox) {
        List<DirScore> scores = new ArrayList<>();
        scores.add(new DirScore(Direction.EAST, Math.abs((pos.getX() + 1.0) - targetBox.maxX)));
        scores.add(new DirScore(Direction.WEST, Math.abs(targetBox.minX - pos.getX())));
        scores.add(new DirScore(Direction.SOUTH, Math.abs((pos.getZ() + 1.0) - targetBox.maxZ)));
        scores.add(new DirScore(Direction.NORTH, Math.abs(targetBox.minZ - pos.getZ())));
        scores.sort(Comparator.comparingDouble(DirScore::score));

        List<Direction> dirs = new ArrayList<>();
        for (DirScore s : scores) dirs.add(s.dir);
        return dirs;
    }

    private record DirScore(Direction dir, double score) {}

    // ---- Block State Queries ----

    public static boolean canReplace(BlockPos pos) {
        return OLEPOSSUtils.replaceable(pos);
    }

    public static boolean solid(BlockPos pos) {
        return OLEPOSSUtils.solid(pos);
    }

    public static boolean hasBlock(BlockPos pos) {
        return mc.world != null && !mc.world.getBlockState(pos).isAir();
    }

    public static boolean isTrapdoor(BlockPos pos) {
        return mc.world != null && mc.world.getBlockState(pos).getBlock() instanceof TrapdoorBlock;
    }

    public static boolean isTrapdoorTopHalf(BlockPos pos) {
        if (mc.world == null) return false;
        BlockState state = mc.world.getBlockState(pos);
        if (!(state.getBlock() instanceof TrapdoorBlock)) return false;
        if (!state.contains(TrapdoorBlock.HALF)) return false;
        return state.get(TrapdoorBlock.HALF) == BlockHalf.TOP;
    }

    public static boolean isTrapdoorBottomHalf(BlockPos pos) {
        if (mc.world == null) return false;
        BlockState state = mc.world.getBlockState(pos);
        if (!(state.getBlock() instanceof TrapdoorBlock)) return false;
        if (!state.contains(TrapdoorBlock.HALF)) return false;
        return state.get(TrapdoorBlock.HALF) == BlockHalf.BOTTOM;
    }

    public static boolean isTrapdoorOpen(BlockPos pos) {
        if (mc.world == null) return false;
        BlockState state = mc.world.getBlockState(pos);
        if (!(state.getBlock() instanceof TrapdoorBlock)) return false;
        if (!state.contains(Properties.OPEN)) return false;
        return state.get(Properties.OPEN);
    }

    // ---- Entity Queries ----

    public static boolean hasEntity(BlockPos pos, boolean ignoreCrystals) {
        if (mc.world == null) return false;
        Box box = new Box(pos);
        for (Entity e : mc.world.getEntities()) {
            if (!e.isAlive() || !e.getBoundingBox().intersects(box)) continue;
            if (e instanceof ItemEntity || e instanceof ExperienceOrbEntity
                || e instanceof ArrowEntity || e instanceof ExperienceBottleEntity
                || e instanceof ArmorStandEntity) continue;
            if (ignoreCrystals && e instanceof EndCrystalEntity) continue;
            return true;
        }
        return false;
    }

    // ---- Inventory ----

    public static boolean isTrapdoorItem(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem bi)) return false;
        return bi.getBlock() instanceof TrapdoorBlock;
    }

    public static boolean isBlockItem(ItemStack stack, List<Block> blocks) {
        if (!(stack.getItem() instanceof BlockItem bi)) return false;
        return blocks.contains(bi.getBlock());
    }

    public static Hand getTrapdoorHand() {
        return isTrapdoorItem(Managers.HOLDING.getStack()) ? Hand.MAIN_HAND
            : isTrapdoorItem(mc.player.getOffHandStack()) ? Hand.OFF_HAND : null;
    }

    /** Get hand if holding a block matching the list. */
    public static Hand getHand(List<Block> blocks) {
        return isBlockItem(Managers.HOLDING.getStack(), blocks) ? Hand.MAIN_HAND
            : isBlockItem(mc.player.getOffHandStack(), blocks) ? Hand.OFF_HAND : null;
    }

    public static FindItemResult findInHotbar(Predicate<ItemStack> predicate) {
        return InvUtils.findInHotbar(predicate);
    }

    public static FindItemResult findInInventory(Predicate<ItemStack> predicate) {
        return InvUtils.find(predicate);
    }

    // ---- Helpers ----

    public static boolean isOutOfRange(BlockPos pos, double range) {
        return range > 0 && mc.player.getEyePos().distanceTo(pos.toCenterPos()) > range;
    }

    public static boolean isOutOfRange(BlockPos pos) {
        return isOutOfRange(pos, SettingUtils.getPlaceRange());
    }

    // ---- Internals ----

    private static void placeBlock(Hand hand, Vec3d hit, Direction dir, BlockPos pos) {
        Vec3d eyes = mc.player.getEyePos();
        boolean inside = eyes.x > pos.getX() && eyes.x < pos.getX() + 1
            && eyes.y > pos.getY() && eyes.y < pos.getY() + 1
            && eyes.z > pos.getZ() && eyes.z < pos.getZ() + 1;

        SettingUtils.swing(SwingState.Pre, SwingType.Placing, hand);
        sendSequenced(id -> new PlayerInteractBlockC2SPacket(hand, new BlockHitResult(hit, dir, pos, inside), id));
        SettingUtils.swing(SwingState.Post, SwingType.Placing, hand);
    }

    private static void interactBlock(Hand hand, BlockPos pos, Direction side) {
        Vec3d center = pos.toCenterPos();
        SettingUtils.swing(SwingState.Pre, SwingType.Interact, hand);
        sendSequenced(id -> new PlayerInteractBlockC2SPacket(hand, new BlockHitResult(center, side, pos, false), id));
        SettingUtils.swing(SwingState.Post, SwingType.Interact, hand);
    }

    private static void sendSequenced(SequencedPacketCreator factory) {
        if (mc.getNetworkHandler() == null || mc.interactionManager == null || mc.world == null) return;
        var seq = mc.world.getPendingUpdateManager().incrementSequence();
        mc.getNetworkHandler().sendPacket(factory.predict(seq.getSequence()));
        seq.close();
    }
}
