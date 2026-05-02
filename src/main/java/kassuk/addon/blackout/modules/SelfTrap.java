package kassuk.addon.blackout.modules;

import kassuk.addon.blackout.BlackOut;
import kassuk.addon.blackout.BlackOutModule;
import kassuk.addon.blackout.enums.RotationType;
import kassuk.addon.blackout.managers.Managers;
import kassuk.addon.blackout.timers.TimerList;
import kassuk.addon.blackout.utils.BOInvUtils;
import kassuk.addon.blackout.utils.OLEPOSSUtils;
import kassuk.addon.blackout.utils.PlaceData;
import kassuk.addon.blackout.utils.SettingUtils;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BlockListSetting;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.utils.entity.EntityUtils;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.s2c.play.BlockBreakingProgressS2CPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

public class SelfTrap extends BlackOutModule {
    public static boolean placing = false;

    public SelfTrap() {
        super(BlackOut.BLACKOUT, "Self Trap", "Fast self-trap with mining-aware rebuild priority.");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgPlacing = settings.createGroup("Placing");
    private final SettingGroup sgToggle = settings.createGroup("Toggle");

    private final Setting<Boolean> pauseEat = sgGeneral.add(new BoolSetting.Builder()
        .name("Pause Eat")
        .description("Pauses while you are using an item.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> onlyConfirmed = sgGeneral.add(new BoolSetting.Builder()
        .name("Only Confirmed")
        .description("Only places on confirmed server-side blocks.")
        .defaultValue(true)
        .build()
    );
    private final Setting<SwitchMode> switchMode = sgGeneral.add(new EnumSetting.Builder<SwitchMode>()
        .name("Switch Mode")
        .description("How to switch to placement blocks.")
        .defaultValue(SwitchMode.Silent)
        .build()
    );
    private final Setting<TrapMode> trapMode = sgGeneral.add(new EnumSetting.Builder<TrapMode>()
        .name("Trap Mode")
        .description("Where to place blocks around you.")
        .defaultValue(TrapMode.Both)
        .build()
    );
    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("Rotate")
        .description("Rotates before placing.")
        .defaultValue(true)
        .build()
    );

    private final Setting<List<Block>> blocks = sgPlacing.add(new BlockListSetting.Builder()
        .name("Blocks")
        .description("Blocks used for trapping.")
        .defaultValue(Blocks.OBSIDIAN, Blocks.CRYING_OBSIDIAN, Blocks.ENDER_CHEST)
        .build()
    );
    private final Setting<Integer> placesPerTick = sgPlacing.add(new IntSetting.Builder()
        .name("Places")
        .description("Maximum placements per tick.")
        .defaultValue(3)
        .range(1, 10)
        .sliderRange(1, 8)
        .build()
    );
    private final Setting<Integer> placeDelayMs = sgPlacing.add(new IntSetting.Builder()
        .name("Place Delay")
        .description("Delay between placement bursts.")
        .defaultValue(0)
        .range(0, 500)
        .sliderRange(0, 200)
        .build()
    );
    private final Setting<Integer> posDelayMs = sgPlacing.add(new IntSetting.Builder()
        .name("Pos Delay")
        .description("Delay before retrying the same position.")
        .defaultValue(70)
        .range(0, 800)
        .sliderRange(0, 300)
        .build()
    );
    private final Setting<Boolean> mineRebuild = sgPlacing.add(new BoolSetting.Builder()
        .name("Mine Rebuild")
        .description("Prioritizes replacing positions being mined.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Integer> mineProgress = sgPlacing.add(new IntSetting.Builder()
        .name("Mine Progress")
        .description("Prioritize when mining progress reaches this value.")
        .defaultValue(7)
        .range(0, 9)
        .sliderRange(0, 9)
        .visible(mineRebuild::get)
        .build()
    );
    private final Setting<Integer> mineMemoryMs = sgPlacing.add(new IntSetting.Builder()
        .name("Mine Memory")
        .description("How long mined positions stay prioritized.")
        .defaultValue(1200)
        .range(100, 5000)
        .sliderRange(300, 3000)
        .visible(mineRebuild::get)
        .build()
    );

    private final Setting<Boolean> toggleMove = sgToggle.add(new BoolSetting.Builder()
        .name("Toggle Move")
        .description("Disables when you move horizontally.")
        .defaultValue(true)
        .build()
    );
    private final Setting<ToggleYMode> toggleY = sgToggle.add(new EnumSetting.Builder<ToggleYMode>()
        .name("Toggle Y")
        .description("Disables on vertical movement.")
        .defaultValue(ToggleYMode.Full)
        .build()
    );
    private final Setting<Boolean> toggleSneak = sgToggle.add(new BoolSetting.Builder()
        .name("Toggle Sneak")
        .description("Disables when sneak is pressed.")
        .defaultValue(false)
        .build()
    );

    private final TimerList<BlockPos> retryTimers = new TimerList<>();
    private final TimerList<BlockPos> placed = new TimerList<>();

    private BlockPos startPos = BlockPos.ORIGIN;
    private boolean lastSneak;
    private long lastBurstMs;
    private BlockPos lastMinePos;
    private int lastMineProgress;
    private long lastMineSeenAtMs;

    @Override
    public void onActivate() {
        if (mc.player == null || mc.world == null) {
            toggle();
            return;
        }

        retryTimers.clear();
        placed.clear();
        startPos = mc.player.getBlockPos();
        lastSneak = false;
        lastBurstMs = 0;
        lastMinePos = null;
        lastMineProgress = -1;
        lastMineSeenAtMs = 0;
        placing = false;
    }

    @Override
    public void onDeactivate() {
        placing = false;
    }

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (!mineRebuild.get() || mc.player == null) return;
        if (!(event.packet instanceof BlockBreakingProgressS2CPacket packet)) return;
        if (packet.getEntityId() == mc.player.getId()) return;

        lastMinePos = packet.getPos();
        lastMineProgress = packet.getProgress();
        lastMineSeenAtMs = System.currentTimeMillis();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;

        retryTimers.update();
        placed.update();
        placing = false;

        if (pauseEat.get() && mc.player.isUsingItem()) return;
        if (shouldToggle()) return;

        long now = System.currentTimeMillis();
        if (now - lastBurstMs < placeDelayMs.get()) return;

        FindItemResult hotbar = InvUtils.findInHotbar(this::isValidItem);
        FindItemResult inventory = InvUtils.find(this::isValidItem);
        Hand hand = getBlockHand();
        if (!canUse(hand, hotbar, inventory)) return;

        List<BlockPos> plan = buildPlacementPlan(mc.player.getBlockPos());
        if (plan.isEmpty()) return;

        // Mine-priority keeps contested holes at the front so rebuild happens before enemy stands up.
        plan.sort(Comparator
            .comparing((BlockPos pos) -> !isNearBreak(pos, now))
            .thenComparingDouble(pos -> mc.player.squaredDistanceTo(pos.toCenterPos())));

        boolean switched = false;
        if (hand == null) {
            switched = doSwitch(hotbar, inventory);
            if (!switched) return;
        }

        Hand useHand = hand == null ? Hand.MAIN_HAND : hand;
        int placedNow = 0;

        for (BlockPos pos : plan) {
            if (placedNow >= placesPerTick.get()) break;
            if (!OLEPOSSUtils.replaceable(pos)) continue;
            if (retryTimers.contains(pos)) continue;
            if (EntityUtils.intersectsWithEntity(Box.from(new BlockBox(pos)), e -> !e.isSpectator() && !(e instanceof ItemEntity) && e.getType() != EntityType.END_CRYSTAL)) {
                continue;
            }

            PlaceData data = onlyConfirmed.get() ? SettingUtils.getPlaceData(pos) : SettingUtils.getPlaceDataOR(pos, placed::contains);
            if (!data.valid() || !SettingUtils.inPlaceRange(data.pos())) continue;

            boolean rotated = !rotate.get() || !SettingUtils.shouldRotate(RotationType.BlockPlace)
                || Managers.ROTATION.start(data.pos(), priority, RotationType.BlockPlace, Objects.hash(name + "-place"));
            if (!rotated) continue;

            placeBlock(useHand, data.pos().toCenterPos(), data.dir(), data.pos());
            retryTimers.add(pos, posDelayMs.get() / 1000d);
            placed.add(pos, 1);
            placing = true;
            placedNow++;

            if (SettingUtils.shouldRotate(RotationType.BlockPlace)) {
                Managers.ROTATION.end(Objects.hash(name + "-place"));
            }
        }

        if (switched) swapBack();
        if (placedNow > 0) lastBurstMs = now;
    }

    private boolean shouldToggle() {
        if (mc.player == null) return false;

        if (toggleMove.get() && (mc.player.getBlockPos().getX() != startPos.getX() || mc.player.getBlockPos().getZ() != startPos.getZ())) {
            sendDisableMsg("moved");
            toggle();
            return true;
        }

        switch (toggleY.get()) {
            case Full -> {
                if (mc.player.getBlockPos().getY() != startPos.getY()) {
                    sendDisableMsg("moved vertically");
                    toggle();
                    return true;
                }
            }
            case Up -> {
                if (mc.player.getBlockPos().getY() > startPos.getY()) {
                    sendDisableMsg("moved up");
                    toggle();
                    return true;
                }
            }
            case Down -> {
                if (mc.player.getBlockPos().getY() < startPos.getY()) {
                    sendDisableMsg("moved down");
                    toggle();
                    return true;
                }
            }
        }

        if (toggleSneak.get()) {
            boolean isSneaking = mc.options.sneakKey.isPressed();
            if (isSneaking && !lastSneak) {
                sendDisableMsg("sneaked");
                toggle();
                return true;
            }
            lastSneak = isSneaking;
        }

        return false;
    }

    private List<BlockPos> buildPlacementPlan(BlockPos playerPos) {
        List<BlockPos> out = new ArrayList<>();
        int y = top() ? 2 : 1;

        if (eye()) {
            for (Direction d : Direction.values()) {
                if (d == Direction.UP || d == Direction.DOWN) continue;
                tryAdd(out, playerPos.up(y).offset(d));
            }
        }

        if (top()) {
            tryAdd(out, playerPos.up(2));
        }

        return out;
    }

    private void tryAdd(List<BlockPos> out, BlockPos target) {
        if (!OLEPOSSUtils.replaceable(target) || retryTimers.contains(target)) return;

        PlaceData direct = onlyConfirmed.get() ? SettingUtils.getPlaceData(target) : SettingUtils.getPlaceDataOR(target, placed::contains);
        if (direct.valid() && SettingUtils.inPlaceRange(direct.pos())) {
            out.add(target);
            return;
        }

        Direction support = getSupport(target);
        if (support != null) out.add(target.offset(support));
    }

    private Direction getSupport(BlockPos position) {
        Direction best = null;
        double bestDist = Double.MAX_VALUE;

        for (Direction dir : Direction.values()) {
            BlockPos supportPos = position.offset(dir);
            if (!OLEPOSSUtils.replaceable(supportPos) || retryTimers.contains(supportPos)) continue;

            PlaceData supportData = onlyConfirmed.get() ? SettingUtils.getPlaceData(supportPos) : SettingUtils.getPlaceDataOR(supportPos, placed::contains);
            if (!supportData.valid() || !SettingUtils.inPlaceRange(supportData.pos())) continue;

            if (EntityUtils.intersectsWithEntity(Box.from(new BlockBox(supportPos)), e -> !e.isSpectator() && e.getType() != EntityType.ITEM && e.getType() != EntityType.END_CRYSTAL)) {
                continue;
            }

            double dist = mc.player.getEyePos().distanceTo(supportPos.toCenterPos());
            if (dist < bestDist) {
                bestDist = dist;
                best = dir;
            }
        }

        return best;
    }

    private boolean isNearBreak(BlockPos pos, long now) {
        if (!mineRebuild.get()) return false;
        if (lastMinePos == null || !lastMinePos.equals(pos)) return false;
        if (now - lastMineSeenAtMs > mineMemoryMs.get()) return false;
        return lastMineProgress >= mineProgress.get();
    }

    private boolean top() {
        return trapMode.get() == TrapMode.Both || trapMode.get() == TrapMode.Top;
    }

    private boolean eye() {
        return trapMode.get() == TrapMode.Both || trapMode.get() == TrapMode.Eyes;
    }

    private Hand getBlockHand() {
        return isValidItem(Managers.HOLDING.getStack()) ? Hand.MAIN_HAND : isValidItem(mc.player.getOffHandStack()) ? Hand.OFF_HAND : null;
    }

    private boolean isValidItem(ItemStack stack) {
        return stack.getItem() instanceof BlockItem bi && blocks.get().contains(bi.getBlock());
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

    private void swapBack() {
        switch (switchMode.get()) {
            case Silent, Normal -> InvUtils.swapBack();
            case PickSilent -> BOInvUtils.pickSwapBack();
            case InvSwitch -> BOInvUtils.swapBack();
            case Disabled -> {
            }
        }
    }

    public enum SwitchMode {
        Disabled,
        Normal,
        Silent,
        PickSilent,
        InvSwitch
    }

    public enum TrapMode {
        Top,
        Eyes,
        Both
    }

    public enum ToggleYMode {
        Disabled,
        Up,
        Down,
        Full
    }
}

