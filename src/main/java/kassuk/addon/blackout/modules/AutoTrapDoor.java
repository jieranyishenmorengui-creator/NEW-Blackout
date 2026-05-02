package kassuk.addon.blackout.modules;

import kassuk.addon.blackout.BlackOut;
import kassuk.addon.blackout.BlackOutModule;
import kassuk.addon.blackout.enums.RotationType;
import kassuk.addon.blackout.managers.Managers;
import kassuk.addon.blackout.timers.TimerList;
import kassuk.addon.blackout.utils.BOInvUtils;
import kassuk.addon.blackout.utils.PlaceData;
import kassuk.addon.blackout.utils.SettingUtils;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.s2c.play.BlockBreakingProgressS2CPacket;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import static kassuk.addon.blackout.utils.OLEPOSSUtils.replaceable;

public class AutoTrapDoor extends BlackOutModule {
    public AutoTrapDoor() {
        super(BlackOut.BLACKOUT, "Auto TrapDoor", "Places a trapdoor above enemies, opens it, then closes it.");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    // ---- Switch & Timing ----

    private final Setting<SwitchMode> switchMode = sgGeneral.add(new EnumSetting.Builder<SwitchMode>()
        .name("Switch Mode")
        .description("How trapdoors are selected before placing.")
        .defaultValue(SwitchMode.Silent)
        .build()
    );

    private final Setting<Integer> actionDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Action Delay")
        .description("Delay between placement/interact actions in ms.")
        .defaultValue(100)
        .range(0, 500)
        .sliderRange(0, 500)
        .build()
    );

    private final Setting<Integer> actionsPerTick = sgGeneral.add(new IntSetting.Builder()
        .name("Actions Per Tick")
        .description("Max place/toggle actions per tick.")
        .defaultValue(2)
        .range(1, 5)
        .sliderRange(1, 4)
        .build()
    );

    // ---- Range ----

    private final Setting<Double> targetRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("Target Range")
        .description("Max distance to select a target.")
        .defaultValue(5.0)
        .range(0.0, 12.0)
        .sliderRange(0.0, 10.0)
        .build()
    );

    private final Setting<Double> placeRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("Place Range")
        .description("Max distance to place or interact with trapdoors.")
        .defaultValue(4.5)
        .range(0.0, 6.0)
        .sliderRange(0.0, 6.0)
        .build()
    );

    // ---- Rotation ----

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("Rotate")
        .description("Rotates before placing and interacting.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> rotateHold = sgGeneral.add(new IntSetting.Builder()
        .name("Rotate Hold")
        .description("Keep place rotation briefly after sending packet.")
        .defaultValue(45)
        .range(0, 250)
        .sliderRange(0, 120)
        .visible(rotate::get)
        .build()
    );

    private final Setting<Integer> rotateRetry = sgGeneral.add(new IntSetting.Builder()
        .name("Rotate Retry")
        .description("Retry delay when placement rotation is not granted.")
        .defaultValue(50)
        .range(0, 500)
        .sliderRange(0, 200)
        .visible(rotate::get)
        .build()
    );

    // ---- Behavior ----

    private final Setting<Boolean> pauseEat = sgGeneral.add(new BoolSetting.Builder()
        .name("Pause Eat")
        .description("Pauses while using an item.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> autoDisable = sgGeneral.add(new BoolSetting.Builder()
        .name("Auto Disable")
        .description("Disables the module when there is no target.")
        .defaultValue(false)
        .build()
    );

    // ---- Mode ----

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("Mode")
        .description("Trapdoor: place bottom-half closed trapdoor. Obsidian: fill with obsidian.")
        .defaultValue(Mode.Trapdoor)
        .build()
    );

    private final Setting<List<Block>> obsidianBlocks = sgGeneral.add(new BlockListSetting.Builder()
        .name("Obsidian Blocks")
        .description("Blocks used to fill head space in Obsidian mode.")
        .defaultValue(List.of(Blocks.OBSIDIAN))
        .visible(() -> mode.get() == Mode.Obsidian)
        .build()
    );

    // ---- Mine Rebuild ----

    private final Setting<Boolean> mineRebuild = sgGeneral.add(new BoolSetting.Builder()
        .name("Mine Rebuild")
        .description("React faster when enemies mine the leg lock.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> mineProgressThreshold = sgGeneral.add(new IntSetting.Builder()
        .name("Mine Progress")
        .description("Arm rebuild when mining progress reaches this (0-9).")
        .defaultValue(8)
        .range(0, 9)
        .sliderRange(0, 9)
        .visible(mineRebuild::get)
        .build()
    );

    private final Setting<Integer> mineMemoryMs = sgGeneral.add(new IntSetting.Builder()
        .name("Mine Memory")
        .description("How long to remember observed mining progress.")
        .defaultValue(1200)
        .range(100, 5000)
        .sliderRange(300, 3000)
        .visible(mineRebuild::get)
        .build()
    );

    private final Setting<Integer> mineBurstActions = sgGeneral.add(new IntSetting.Builder()
        .name("Mine Burst Actions")
        .description("Max actions per tick during mine-rebuild burst.")
        .defaultValue(3)
        .range(1, 5)
        .sliderRange(1, 4)
        .visible(mineRebuild::get)
        .build()
    );

    // ---- Debug ----

    private final Setting<Boolean> debug = sgGeneral.add(new BoolSetting.Builder()
        .name("Debug")
        .description("Print debug info to chat.")
        .defaultValue(false)
        .build()
    );

    // ---- Constants ----

    private static final double TOP_CLICK_Y = 0.82;
    private static final double BOTTOM_CLICK_Y = 0.18;
    private static final int PLACE_ROT_KEY = Objects.hash("AutoTrapDoor-place");
    private static final int INTERACT_ROT_KEY = Objects.hash("AutoTrapDoor-interact");

    // ---- State ----

    private enum Phase { CRASH, LOCK, CLEAR, REPLACE, KEEP }
    public enum Mode { Trapdoor, Obsidian }
    public enum SwitchMode { Disabled, Normal, Silent, PickSilent, InvSwitch }

    private Phase phase;
    private PlayerEntity target;
    private BlockPos legPos;
    private BlockPos headPos;
    private long lastActionMs;
    private long rotateRetryAtMs;
    private long pendingRotEndMs;
    private boolean mineRequested;

    // Mining progress tracking
    private BlockPos lastMinePos;
    private int lastMineProgress;
    private long lastMineSeenMs;

    // Placed tracker for placement avoidance
    private final TimerList<BlockPos> placed = new TimerList<>();
    private boolean headReplaced;

    @Override
    public void onActivate() {
        reset();
        if (mode.get() == Mode.Obsidian) {
            AutoMine am = Modules.get().get(AutoMine.class);
            if (am == null || !am.isActive()) {
                sendBOInfo("AutoMine is not enabled! Mining head will not work.");
            }
        }
    }

    @Override
    public void onDeactivate() {
        reset();
    }

    private void reset() {
        phase = Phase.CRASH;
        target = null;
        legPos = null;
        headPos = null;
        lastActionMs = 0;
        rotateRetryAtMs = 0;
        pendingRotEndMs = 0;
        lastMinePos = null;
        lastMineProgress = -1;
        lastMineSeenMs = 0;
        headReplaced = false;
        mineRequested = false;
        placed.clear();
    }

    // ---- Events ----

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (!mineRebuild.get() || mc.player == null) return;
        if (!(event.packet instanceof BlockBreakingProgressS2CPacket p)) return;
        if (p.getEntityId() == mc.player.getId()) return;

        lastMinePos = p.getPos();
        lastMineProgress = p.getProgress();
        lastMineSeenMs = System.currentTimeMillis();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;

        placed.update();
        long now = System.currentTimeMillis();
        endRotation(now, false);

        if (pauseEat.get() && mc.player.isUsingItem()) return;

        target = getTarget();
        if (target == null) {
            if (autoDisable.get()) toggle();
            return;
        }

        legPos = BlockPos.ofFloored(target.getX(), target.getY() + 0.2, target.getZ());
        headPos = legPos.up();

        // Re-evaluate phase from current world state (handles all edge cases)
        phase = resolvePhase();

        // Stop AutoMine once head-top trapdoor is gone
        if (mineRequested && !hasHeadTopTrapdoor()) {
            AutoMine am = Modules.get().get(AutoMine.class);
            if (am != null) am.onAbort(headPos);
            mineRequested = false;
        }

        // Execute phase
        int max = getMaxActions(now);
        for (int i = 0; i < max; i++) {
            if (now - lastActionMs < getEffectiveDelay(now)) break;
            if (!step(now)) break;
            lastActionMs = now;
        }
    }

    // ---- Phase Resolution ----

    private Phase resolvePhase() {
        if (!isProne()) {
            headReplaced = false;
            return Phase.CRASH;
        }
        if (!isLegTopClosed()) return Phase.LOCK;
        if (hasHeadTopTrapdoor()) return Phase.CLEAR;
        if (!isHeadReplaced()) return Phase.REPLACE;
        return Phase.KEEP;
    }

    // ---- Phase Execution ----

    private boolean step(long now) {
        return switch (phase) {
            case CRASH -> stepCrash(now);
            case LOCK -> stepLock(now);
            case CLEAR -> stepClear(now);
            case REPLACE -> stepReplace(now);
            case KEEP -> stepKeep(now);
        };
    }

    /** Place headPos top-half trapdoor → open it → target goes prone */
    private boolean stepCrash(long now) {
        Hand hand = getTrapdoorHand();
        FindItemResult hotbar = findTrapdoorHotbar();
        FindItemResult inventory = findTrapdoorInventory();
        if (!canUse(hand, hotbar, inventory)) return false;

        // Phase 1a: place top-half trapdoor at headPos
        if (!hasTrapdoorAt(headPos)) {
            return placeAt(headPos, true, now, hand, hotbar, inventory);
        }
        // Phase 1b: open it
        if (!isTrapdoorOpen(headPos)) {
            return openTrapdoor(headPos);
        }
        return false;
    }

    /** Place legPos top-half trapdoor → keep it closed → locks crawl */
    private boolean stepLock(long now) {
        Hand hand = getTrapdoorHand();
        FindItemResult hotbar = findTrapdoorHotbar();
        FindItemResult inventory = findTrapdoorInventory();
        if (!canUse(hand, hotbar, inventory)) return false;

        if (!hasTrapdoorAt(legPos)) {
            return placeAt(legPos, true, now, hand, hotbar, inventory);
        }
        if (isTrapdoorOpen(legPos)) {
            return closeTrapdoor(legPos);
        }
        return false;
    }

    /** Request AutoMine to mine headPos — one signal is enough, AutoMine handles the rest */
    private boolean stepClear(long now) {
        if (mineRequested) return false;
        if (requestMine(headPos)) {
            mineRequested = true;
            return true;
        }
        return false;
    }

    /** Place replacement at headPos: bottom-half closed trapdoor or obsidian */
    private boolean stepReplace(long now) {
        boolean ok;
        if (mode.get() == Mode.Obsidian) {
            ok = placeObsidianAt(headPos, now);
        } else {
            Hand hand = getTrapdoorHand();
            FindItemResult hotbar = findTrapdoorHotbar();
            FindItemResult inventory = findTrapdoorInventory();
            if (!canUse(hand, hotbar, inventory)) return false;

            if (!hasTrapdoorAt(headPos)) {
                ok = placeAt(headPos, false, now, hand, hotbar, inventory);
            } else if (isTrapdoorOpen(headPos)) {
                ok = closeTrapdoor(headPos);
            } else {
                return false;
            }
        }
        if (ok) headReplaced = true;
        return ok;
    }

    /** Maintain both layers */
    private boolean stepKeep(long now) {
        if (!hasTrapdoorAt(legPos)) {
            Hand hand = getTrapdoorHand();
            FindItemResult hotbar = findTrapdoorHotbar();
            FindItemResult inventory = findTrapdoorInventory();
            if (!canUse(hand, hotbar, inventory)) return false;
            return placeAt(legPos, true, now, hand, hotbar, inventory);
        }
        if (isTrapdoorOpen(legPos)) {
            return closeTrapdoor(legPos);
        }

        if (!isHeadReplaced()) {
            return stepReplace(now);
        }

        return false;
    }

    // ---- World Queries ----

    private boolean isProne() {
        if (target == null) return false;
        if (target.isCrawling()) return true;
        Box box = target.getBoundingBox();
        return (box.maxY - box.minY) < 1.5;
    }

    private boolean hasTrapdoorAt(BlockPos pos) {
        return mc.world.getBlockState(pos).getBlock() instanceof TrapdoorBlock;
    }

    /** Check if a trapdoor is in the top half of its block.
     *  Uses universal TrapdoorBlock.HALF + BlockHalf enum — works for ALL trapdoors (1.21 cherry/bamboo included). */
    private boolean isTrapdoorTopHalf(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        if (!(state.getBlock() instanceof TrapdoorBlock)) return false;
        if (!state.contains(TrapdoorBlock.HALF)) return false;
        return state.get(TrapdoorBlock.HALF) == BlockHalf.TOP;
    }

    private boolean isTrapdoorBottomHalf(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        if (!(state.getBlock() instanceof TrapdoorBlock)) return false;
        if (!state.contains(TrapdoorBlock.HALF)) return false;
        return state.get(TrapdoorBlock.HALF) == BlockHalf.BOTTOM;
    }

    private boolean isTrapdoorOpen(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        if (!(state.getBlock() instanceof TrapdoorBlock) || !state.contains(Properties.OPEN)) return false;
        return state.get(Properties.OPEN);
    }

    /** headPos has a top-half trapdoor that needs mining */
    private boolean hasHeadTopTrapdoor() {
        if (!hasTrapdoorAt(headPos)) return false;
        if (headReplaced) return false;
        return isTrapdoorTopHalf(headPos);
    }

    /** legPos has a closed top-half trapdoor → crawl is locked */
    private boolean isLegTopClosed() {
        if (!hasTrapdoorAt(legPos)) return false;
        if (isTrapdoorOpen(legPos)) return false;
        return isTrapdoorTopHalf(legPos);
    }

    /** headPos replacement is in place */
    private boolean isHeadReplaced() {
        if (!hasTrapdoorAt(headPos)) {
            if (mode.get() == Mode.Obsidian) {
                Block b = mc.world.getBlockState(headPos).getBlock();
                return obsidianBlocks.get().contains(b);
            }
            return false;
        }
        if (isTrapdoorOpen(headPos)) return false;
        return isTrapdoorBottomHalf(headPos);
    }

    private boolean isMiningLeg(long now) {
        if (!mineRebuild.get() || lastMinePos == null) return false;
        if (!lastMinePos.equals(legPos)) return false;
        if (now - lastMineSeenMs > mineMemoryMs.get()) return false;
        return lastMineProgress >= mineProgressThreshold.get();
    }

    // ---- Placement ----

    private boolean placeAt(BlockPos pos, boolean topHalf, long now, Hand hand, FindItemResult hotbar, FindItemResult inventory) {
        if (!replaceable(pos)) return false;
        if (isOutOfRange(pos)) return false;

        PlaceData data = getPlaceData(pos);
        if (!data.valid()) return false;

        if (!canUse(hand, hotbar, inventory)) return false;

        endRotation(now, true);
        if (!tryRotatePlace(pos)) return false;

        boolean switched = hand != null || doSwitch(hotbar, inventory);
        if (!switched) {
            endRotation(now, true);
            return false;
        }

        Hand useHand = hand == null ? Hand.MAIN_HAND : hand;
        double clickY = topHalf ? TOP_CLICK_Y : BOTTOM_CLICK_Y;
        Vec3d hit = new Vec3d(
            data.pos().getX() + 0.5 + data.dir().getVector().getX() * 0.35,
            data.pos().getY() + clickY,
            data.pos().getZ() + 0.5 + data.dir().getVector().getZ() * 0.35
        );
        placeBlock(useHand, hit, data.dir(), data.pos());
        placed.add(pos, 1);

        if (SettingUtils.shouldRotate(RotationType.BlockPlace)) {
            pendingRotEndMs = now + rotateHold.get();
        }
        if (hand == null) swapBack();
        dbg("place " + (topHalf ? "top" : "bottom") + " @ " + pos);
        return true;
    }

    private boolean placeObsidianAt(BlockPos pos, long now) {
        if (!replaceable(pos)) return false;
        if (isOutOfRange(pos)) return false;

        PlaceData data = getPlaceData(pos);
        if (!data.valid()) return false;

        // Find obsidian in inventory
        Hand hand = null;
        if (isObsidianItem(Managers.HOLDING.getStack())) hand = Hand.MAIN_HAND;
        else if (isObsidianItem(mc.player.getOffHandStack())) hand = Hand.OFF_HAND;

        FindItemResult hotbar = findObsidianHotbar();
        FindItemResult inventory = findObsidianInventory();

        if (hand == null && !hotbar.found() && !inventory.found()) {
            // Auto-disable if no obsidian
            if (autoDisable.get()) toggle();
            return false;
        }

        endRotation(now, true);
        if (!tryRotatePlace(pos)) return false;

        boolean switched = hand != null || doSwitchObsidian(hotbar, inventory);
        if (!switched) {
            endRotation(now, true);
            return false;
        }

        Hand useHand = hand == null ? Hand.MAIN_HAND : hand;
        placeBlock(useHand, data.pos().toCenterPos(), data.dir(), data.pos());
        placed.add(pos, 1);

        if (SettingUtils.shouldRotate(RotationType.BlockPlace)) {
            pendingRotEndMs = now + rotateHold.get();
        }
        if (hand == null) swapBack();
        dbg("place obsidian @ " + pos);
        return true;
    }

    private boolean openTrapdoor(BlockPos pos) {
        return toggleTrapdoor(pos, true);
    }

    private boolean closeTrapdoor(BlockPos pos) {
        return toggleTrapdoor(pos, false);
    }

    private boolean toggleTrapdoor(BlockPos pos, boolean open) {
        BlockState state = mc.world.getBlockState(pos);
        if (!(state.getBlock() instanceof TrapdoorBlock) || !state.contains(Properties.OPEN)) return false;
        if (state.get(Properties.OPEN) == open) return false;
        if (isOutOfRange(pos)) return false;

        boolean rotated = !rotate.get() || !SettingUtils.shouldRotate(RotationType.Interact)
            || Managers.ROTATION.start(pos, priority, RotationType.Interact, INTERACT_ROT_KEY);
        if (!rotated) return false;

        Direction side = SettingUtils.getPlaceOnDirection(pos);
        interactBlock(Hand.MAIN_HAND, new Vec3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5),
            side == null ? Direction.UP : side, pos);

        if (SettingUtils.shouldRotate(RotationType.Interact)) Managers.ROTATION.end(INTERACT_ROT_KEY);
        dbg((open ? "open" : "close") + " @ " + pos);
        return true;
    }

    private boolean requestMine(BlockPos pos) {
        AutoMine am = Modules.get().get(AutoMine.class);
        if (am == null || !am.isActive()) return false;

        am.onStart(pos);
        dbg("mine request @ " + pos);
        return true;
    }

    // ---- Rotation ----

    private boolean tryRotatePlace(BlockPos pos) {
        if (!rotate.get() || !SettingUtils.shouldRotate(RotationType.BlockPlace)) return true;

        boolean ok = Managers.ROTATION.start(getCardinalYaw(mc.player.getEyePos(), pos), 20f, priority, RotationType.BlockPlace, PLACE_ROT_KEY);
        if (!ok) {
            rotateRetryAtMs = System.currentTimeMillis() + rotateRetry.get();
            return false;
        }
        return true;
    }

    private float getCardinalYaw(Vec3d eye, BlockPos pos) {
        double dx = pos.getX() + 0.5 - eye.x;
        double dz = pos.getZ() + 0.5 - eye.z;

        if (Math.abs(dx) > Math.abs(dz)) {
            return dx > 0 ? -90f : 90f;
        } else {
            return dz > 0 ? 0f : 180f;
        }
    }

    private void endRotation(long now, boolean force) {
        if (pendingRotEndMs <= 0) return;
        if (!force && now < pendingRotEndMs) return;
        Managers.ROTATION.end(PLACE_ROT_KEY);
        pendingRotEndMs = 0;
    }

    // ---- Placement Data ----

    private PlaceData getPlaceData(BlockPos pos) {
        for (Direction dir : directionPriority(pos)) {
            PlaceData pd = SettingUtils.getPlaceDataANDDir(pos, d -> d == dir);
            if (pd.valid()) return pd;
            pd = SettingUtils.getPlaceDataAND(pos, d -> d == dir, placed::contains);
            if (pd.valid()) return pd;
        }
        return SettingUtils.getPlaceDataOR(pos, placed::contains);
    }

    private List<Direction> directionPriority(BlockPos pos) {
        if (target == null) return List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);
        Box box = target.getBoundingBox();

        List<DirScore> scores = new ArrayList<>();
        scores.add(new DirScore(Direction.EAST, Math.abs((pos.getX() + 1.0) - box.maxX)));
        scores.add(new DirScore(Direction.WEST, Math.abs(box.minX - pos.getX())));
        scores.add(new DirScore(Direction.SOUTH, Math.abs((pos.getZ() + 1.0) - box.maxZ)));
        scores.add(new DirScore(Direction.NORTH, Math.abs(box.minZ - pos.getZ())));
        scores.sort(Comparator.comparingDouble(DirScore::score));

        List<Direction> dirs = new ArrayList<>();
        for (DirScore s : scores) dirs.add(s.dir);
        return dirs;
    }

    private record DirScore(Direction dir, double score) {}

    // ---- Inventory ----

    private Hand getTrapdoorHand() {
        return isTrapdoorItem(Managers.HOLDING.getStack()) ? Hand.MAIN_HAND :
            isTrapdoorItem(mc.player.getOffHandStack()) ? Hand.OFF_HAND : null;
    }

    private FindItemResult findTrapdoorHotbar() {
        return InvUtils.findInHotbar(this::isTrapdoorItem);
    }

    private FindItemResult findTrapdoorInventory() {
        return InvUtils.find(this::isTrapdoorItem);
    }

    private boolean isTrapdoorItem(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem bi)) return false;
        return bi.getBlock() instanceof TrapdoorBlock;
    }

    private FindItemResult findObsidianHotbar() {
        return InvUtils.findInHotbar(s -> isObsidianItem(s));
    }

    private FindItemResult findObsidianInventory() {
        return InvUtils.find(s -> isObsidianItem(s));
    }

    private boolean isObsidianItem(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem bi)) return false;
        return obsidianBlocks.get().contains(bi.getBlock());
    }

    private boolean canUse(Hand hand, FindItemResult hotbar, FindItemResult inventory) {
        if (hand != null) return true;
        return switch (switchMode.get()) {
            case Disabled -> false;
            case Normal, Silent -> hotbar.found();
            case PickSilent, InvSwitch -> inventory.found();
        };
    }

    private boolean doSwitch(FindItemResult hotbar, FindItemResult inventory) {
        return switch (switchMode.get()) {
            case Disabled -> false;
            case Normal, Silent -> {
                if (!hotbar.found()) yield false;
                InvUtils.swap(hotbar.slot(), true);
                yield true;
            }
            case PickSilent -> inventory.found() && BOInvUtils.pickSwitch(inventory.slot());
            case InvSwitch -> inventory.found() && BOInvUtils.invSwitch(inventory.slot());
        };
    }

    private boolean doSwitchObsidian(FindItemResult hotbar, FindItemResult inventory) {
        if (hotbar.found()) {
            InvUtils.swap(hotbar.slot(), true);
            return true;
        }
        if (inventory.found()) {
            return switch (switchMode.get()) {
                case PickSilent -> BOInvUtils.pickSwitch(inventory.slot());
                case InvSwitch -> BOInvUtils.invSwitch(inventory.slot());
                default -> false;
            };
        }
        return false;
    }

    private void swapBack() {
        switch (switchMode.get()) {
            case Silent, Normal -> InvUtils.swapBack();
            case PickSilent -> BOInvUtils.pickSwapBack();
            case InvSwitch -> BOInvUtils.swapBack();
            case Disabled -> {}
        }
    }

    // ---- Target ----

    private PlayerEntity getTarget() {
        PlayerEntity best = null;
        double bestDist = Double.MAX_VALUE;

        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player || p.isSpectator() || p.getHealth() <= 0 || Friends.get().isFriend(p)) continue;
            double dist = mc.player.squaredDistanceTo(p);
            double max = targetRange.get() * targetRange.get();
            if (dist > max || dist >= bestDist) continue;
            best = p;
            bestDist = dist;
        }
        return best;
    }

    // ---- Helpers ----

    private boolean isOutOfRange(BlockPos pos) {
        return placeRange.get() > 0 && mc.player.getEyePos().distanceTo(pos.toCenterPos()) > placeRange.get();
    }

    private int getMaxActions(long now) {
        if (phase == Phase.KEEP && isMiningLeg(now)) return mineBurstActions.get();
        return actionsPerTick.get();
    }

    private int getEffectiveDelay(long now) {
        if (phase == Phase.KEEP && isMiningLeg(now)) return 0;
        if (now < rotateRetryAtMs) return Integer.MAX_VALUE;
        return actionDelay.get();
    }

    private void dbg(String msg) {
        if (!debug.get()) return;
        sendBOInfo(msg);
    }
}
