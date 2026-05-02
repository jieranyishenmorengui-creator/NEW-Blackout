package kassuk.addon.blackout.modules;

import kassuk.addon.blackout.BlackOut;
import kassuk.addon.blackout.BlackOutModule;
import kassuk.addon.blackout.enums.RotationType;
import kassuk.addon.blackout.managers.Managers;
import kassuk.addon.blackout.utils.BOInvUtils;
import kassuk.addon.blackout.utils.PlaceData;
import kassuk.addon.blackout.utils.SettingUtils;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.BlockBreakingProgressS2CPacket;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static kassuk.addon.blackout.utils.OLEPOSSUtils.replaceable;

public class AutoEnderChest extends BlackOutModule {
    private static final Map<Integer, List<BlockPos>> SPHERE_OFFSET_CACHE = new HashMap<>();
    private static final String INV_OWNER = "AutoEnderChest";

    public AutoEnderChest() {
        super(BlackOut.BLACKOUT, "Auto EnderChest", "Places, opens, and loots nearby ender chests.");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("Rotate")
        .description("Rotates before placing or opening an ender chest.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> autoDisable = sgGeneral.add(new BoolSetting.Builder()
        .name("Auto Disable")
        .description("Disables when no more actions are available.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Integer> disableDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Disable Delay")
        .description("Delay in ms before auto-disabling.")
        .defaultValue(500)
        .range(0, 5000)
        .sliderRange(0, 2000)
        .visible(autoDisable::get)
        .build()
    );
    private final Setting<Boolean> place = sgGeneral.add(new BoolSetting.Builder()
        .name("Place")
        .description("Places an ender chest if one is not available to open.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Integer> placeDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Place Delay")
        .description("Delay between placement attempts in ms.")
        .defaultValue(100)
        .range(0, 5000)
        .sliderRange(0, 1000)
        .build()
    );
    private final Setting<Boolean> open = sgGeneral.add(new BoolSetting.Builder()
        .name("Open")
        .description("Opens a nearby ender chest.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Integer> openDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Open Delay")
        .description("Delay between open attempts in ms.")
        .defaultValue(100)
        .range(0, 5000)
        .sliderRange(0, 1000)
        .visible(open::get)
        .build()
    );
    private final Setting<Boolean> take = sgGeneral.add(new BoolSetting.Builder()
        .name("Take")
        .description("Takes items from the opened ender chest.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> smart = sgGeneral.add(new BoolSetting.Builder()
        .name("Smart")
        .description("Only takes items below configured target amounts.")
        .defaultValue(true)
        .visible(take::get)
        .build()
    );
    private final Setting<Double> range = sgGeneral.add(new DoubleSetting.Builder()
        .name("Range")
        .description("Search range for placing and opening.")
        .defaultValue(4.0)
        .min(0.0)
        .sliderRange(0.0, 6.0)
        .build()
    );
    private final Setting<Double> minRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("Min Range")
        .description("Minimum distance for placement.")
        .defaultValue(1.0)
        .min(0.0)
        .sliderRange(0.0, 3.0)
        .build()
    );
    private final Setting<SwitchMode> switchMode = sgGeneral.add(new EnumSetting.Builder<SwitchMode>()
        .name("Switch Mode")
        .description("How to switch to ender chest items.")
        .defaultValue(SwitchMode.Silent)
        .visible(place::get)
        .build()
    );
    private final Setting<Boolean> inventoryFallback = sgGeneral.add(new BoolSetting.Builder()
        .name("Inventory Fallback")
        .description("Allows using ender chests from inventory when none are in hotbar.")
        .defaultValue(true)
        .visible(place::get)
        .build()
    );
    private final Setting<Integer> switchSyncDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Switch Sync Delay")
        .description("Delay after inventory switch before attempting place (ms).")
        .defaultValue(90)
        .range(0, 500)
        .sliderRange(0, 250)
        .visible(place::get)
        .build()
    );
    private final Setting<Integer> switchRetryDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Switch Retry Delay")
        .description("Delay before retrying a failed inventory switch sync (ms).")
        .defaultValue(140)
        .range(0, 1000)
        .sliderRange(0, 400)
        .visible(place::get)
        .build()
    );
    private final Setting<Integer> rotateRetryDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Rotate Retry Delay")
        .description("Delay before retrying place after rotation failure (ms).")
        .defaultValue(80)
        .range(0, 1000)
        .sliderRange(0, 300)
        .visible(place::get)
        .build()
    );
    private final Setting<Boolean> rotateFailBypass = sgGeneral.add(new BoolSetting.Builder()
        .name("Rotate Fail Bypass")
        .description("Bypasses rotate after repeated rotate failures.")
        .defaultValue(true)
        .visible(rotate::get)
        .build()
    );
    private final Setting<Integer> rotateFailThreshold = sgGeneral.add(new IntSetting.Builder()
        .name("Rotate Fail Threshold")
        .description("Consecutive rotation failures required before bypass.")
        .defaultValue(4)
        .range(1, 20)
        .sliderRange(1, 10)
        .visible(() -> rotate.get() && rotateFailBypass.get())
        .build()
    );
    private final Setting<Integer> placeConfirmDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Place Confirm Delay")
        .description("How long to wait for placed ender chest confirmation before allowing another place.")
        .defaultValue(220)
        .range(0, 1000)
        .sliderRange(0, 500)
        .visible(place::get)
        .build()
    );
    private final Setting<Boolean> mineRebuild = sgGeneral.add(new BoolSetting.Builder()
        .name("Mine Rebuild")
        .description("Allows instant re-place when the placed ender chest is being mined.")
        .defaultValue(true)
        .visible(place::get)
        .build()
    );
    private final Setting<Integer> mineProgressThreshold = sgGeneral.add(new IntSetting.Builder()
        .name("Mine Progress")
        .description("Arm re-place when observed mining progress reaches this stage.")
        .defaultValue(7)
        .range(0, 9)
        .sliderRange(0, 9)
        .visible(() -> place.get() && mineRebuild.get())
        .build()
    );
    private final Setting<Integer> mineProgressMemoryMs = sgGeneral.add(new IntSetting.Builder()
        .name("Mine Memory")
        .description("How long mining progress is remembered for re-place logic.")
        .defaultValue(1200)
        .range(100, 5000)
        .sliderRange(300, 3000)
        .visible(() -> place.get() && mineRebuild.get())
        .build()
    );
    private final Setting<Integer> takeSpeed = sgGeneral.add(new IntSetting.Builder()
        .name("Take Speed")
        .description("Max quick-move actions per tick.")
        .defaultValue(27)
        .range(1, 27)
        .sliderRange(1, 27)
        .visible(take::get)
        .build()
    );
    private final Setting<Integer> takeGrace = sgGeneral.add(new IntSetting.Builder()
        .name("Take Grace")
        .description("Wait before deciding chest is empty to avoid sync races.")
        .defaultValue(200)
        .range(0, 2000)
        .sliderRange(0, 600)
        .visible(take::get)
        .build()
    );
    private final Setting<Boolean> packetTake = sgGeneral.add(new BoolSetting.Builder()
        .name("Packet Take")
        .description("Uses click-slot packet path for looting.")
        .defaultValue(true)
        .visible(take::get)
        .build()
    );
    private final Setting<Boolean> autoDisableAfterCycle = sgGeneral.add(new BoolSetting.Builder()
        .name("Auto Disable After Cycle")
        .description("Disables immediately after one successful open/loot cycle.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> autoDisableOnOpen = sgGeneral.add(new BoolSetting.Builder()
        .name("Auto Disable On Open")
        .description("Disables when an ender chest opens (or after looting when Take is enabled).")
        .defaultValue(false)
        .visible(open::get)
        .build()
    );
    private final Setting<Boolean> debugChat = sgGeneral.add(new BoolSetting.Builder()
        .name("Debug Chat")
        .description("Prints debug flow messages to chat.")
        .defaultValue(false)
        .build()
    );
    private final Setting<Integer> debugCooldown = sgGeneral.add(new IntSetting.Builder()
        .name("Debug Cooldown")
        .description("Minimum interval between identical debug messages (ms).")
        .defaultValue(400)
        .range(0, 5000)
        .sliderRange(0, 1500)
        .visible(debugChat::get)
        .build()
    );

    private final Setting<Integer> crystal = addNeed("Crystal", 256);
    private final Setting<Integer> exp = addNeed("Exp", 256);
    private final Setting<Integer> totem = addNeed("Totem", 6);
    private final Setting<Integer> gapple = addNeed("Gapple", 128);
    private final Setting<Integer> obsidian = addNeed("Obsidian", 64);
    private final Setting<Integer> web = addNeed("Web", 64);
    private final Setting<Integer> glowstone = addNeed("Glowstone", 128);
    private final Setting<Integer> anchor = addNeed("Anchor", 128);
    private final Setting<Integer> pearl = addNeed("Pearl", 16);
    private final Setting<Integer> piston = addNeed("Piston", 64);
    private final Setting<Integer> redstone = addNeed("Redstone", 64);
    private final Setting<Integer> bed = addNeed("Bed", 256);
    private final Setting<Integer> shulker = addNeed("Shulker", 6);
    private final Setting<Integer> speed = addNeed("Speed Potion", 1);
    private final Setting<Integer> resistance = addNeed("Resistance Potion", 1);
    private final Setting<Integer> strength = addNeed("Strength Potion", 1);

    private final int[] need = new int[16];
    private final List<BlockPos> opened = new ArrayList<>();

    private BlockPos placedPos;
    private BlockPos openingPos;
    private long lastPlaceMs;
    private long lastOpenMs;
    private long disableStartMs;
    private long enderChestOpenAtMs;
    private long disableAfterCycleAtMs;
    private long pendingPlaceAfterSwitchAtMs;
    private long pendingSwitchRetryAtMs;
    private long placeConfirmUntilMs;
    private boolean pendingHotbarSwapRestore;
    private boolean pendingInvSwitchRestore;
    private boolean pendingPickSwitchRestore;
    private long lastDebugMs;
    private String lastDebugKey;
    private int rotateFailStreak;
    private BlockPos lastMinePos;
    private int lastMineProgress;
    private long lastMineSeenAtMs;

    @Override
    public void onActivate() {
        AutoRegear autoRegear = Modules.get().get(AutoRegear.class);
        if (autoRegear != null && autoRegear.isActive()) {
            autoRegear.forceCleanupSwitchState();
            autoRegear.toggle();
        }

        BOInvUtils.claimOwner(INV_OWNER);

        opened.clear();
        placedPos = null;
        openingPos = null;
        lastPlaceMs = 0;
        lastOpenMs = 0;
        disableStartMs = System.currentTimeMillis();
        enderChestOpenAtMs = 0;
        disableAfterCycleAtMs = 0;
        pendingPlaceAfterSwitchAtMs = 0;
        pendingSwitchRetryAtMs = 0;
        placeConfirmUntilMs = 0;
        pendingHotbarSwapRestore = false;
        pendingInvSwitchRestore = false;
        pendingPickSwitchRestore = false;
        lastDebugMs = 0;
        lastDebugKey = "";
        rotateFailStreak = 0;
        lastMinePos = null;
        lastMineProgress = -1;
        lastMineSeenAtMs = 0;
        reportStep("activate", "AutoEnderChest enabled");
    }

    @Override
    public void onDeactivate() {
        opened.clear();
        placedPos = null;
        openingPos = null;
        enderChestOpenAtMs = 0;
        disableAfterCycleAtMs = 0;
        forceCleanupSwitchState();
        placeConfirmUntilMs = 0;
        rotateFailStreak = 0;
        lastMinePos = null;
        lastMineProgress = -1;
        lastMineSeenAtMs = 0;
        reportStep("deactivate", "AutoEnderChest disabled");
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

    public void forceCleanupSwitchState() {
        restorePendingSwitches();
        BOInvUtils.clearOwnedState(INV_OWNER);
        BOInvUtils.pushCooldown(140);
        BOInvUtils.releaseOwner(INV_OWNER);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;

        AutoRegear autoRegear = Modules.get().get(AutoRegear.class);
        if (autoRegear != null && autoRegear.isActive()) {
            if (pendingHotbarSwapRestore || pendingInvSwitchRestore || pendingPickSwitchRestore) {
                forceCleanupSwitchState();
            }
            return;
        }

        if (!BOInvUtils.claimOwner(INV_OWNER)) {
            if (pendingHotbarSwapRestore || pendingInvSwitchRestore || pendingPickSwitchRestore) {
                forceCleanupSwitchState();
            }
            reportStep("owner-block", "Inventory control blocked: " + BOInvUtils.explainOwnerBlock(INV_OWNER) + " | " + BOInvUtils.getDebugState());
            return;
        }

        // Recover from stale inventory transactions shared across modules.
        if (BOInvUtils.resetIfStale(900)) {
            pendingInvSwitchRestore = false;
            pendingPickSwitchRestore = false;
            pendingPlaceAfterSwitchAtMs = 0;
            pendingSwitchRetryAtMs = 0;
        }

        if (disableAfterCycleAtMs > 0 && System.currentTimeMillis() >= disableAfterCycleAtMs) {
            disableAfterCycleAtMs = 0;
            toggle();
            return;
        }

        if (smart.get()) updateNeed();

        if (smart.get() && take.get() && hasAnyNeed() && !hasReceivableNeed()) {
            reportStep("take-blocked", "Inventory full for current needs, waiting for free space");
            disableStartMs = System.currentTimeMillis();
            return;
        }

        opened.removeIf(pos -> !mc.world.getBlockState(pos).isOf(Blocks.ENDER_CHEST));

        if (handleOpenEnderChestScreen()) return;

        if (mc.currentScreen != null) return;

        boolean hasOpenable = open.get() && hasOpenableEnderChestInRange();
        if (hasOpenable) {
            if (tryOpenNearby()) {
                disableStartMs = System.currentTimeMillis();
            }
            return;
        }

        if (place.get() && shouldPlaceNow() && canPlaceAnotherEnderChest()) {
            if (tryPlaceEnderChest()) {
                disableStartMs = System.currentTimeMillis();
            }
        }

        if (autoDisable.get() && System.currentTimeMillis() - disableStartMs >= disableDelay.get()) {
            toggle();
        }
    }

    private Setting<Integer> addNeed(String name, int value) {
        return sgGeneral.add(new IntSetting.Builder()
            .name(name)
            .defaultValue(value)
            .range(0, 512)
            .sliderRange(0, 512)
            .visible(() -> take.get() && smart.get())
            .build()
        );
    }

    private boolean shouldPlaceNow() {
        return System.currentTimeMillis() - lastPlaceMs >= placeDelay.get();
    }

    private boolean handleOpenEnderChestScreen() {
        if (!(mc.player.currentScreenHandler instanceof GenericContainerScreenHandler container)) {
            enderChestOpenAtMs = 0;
            return false;
        }

        if (!isLikelyEnderChestScreen(container)) {
            enderChestOpenAtMs = 0;
            return false;
        }

        if (openingPos != null) {
            opened.add(openingPos);
            if (openingPos.equals(placedPos)) placedPos = null;
        }

        if (enderChestOpenAtMs == 0) {
            enderChestOpenAtMs = System.currentTimeMillis();
            // If Take is enabled, defer auto-disable until loot flow finishes.
            if (autoDisableOnOpen.get() && !take.get()) {
                reportStep("open-disable", "Ender chest opened, auto-disabling module");
                toggle();
                return true;
            }
        }
        if (!take.get()) return true;

        boolean movedAny = false;
        boolean blockedByInventory = false;
        int moved = 0;
        for (int i = 0; i < 27; i++) {
            if (moved >= takeSpeed.get()) break;
            Slot slot = container.getSlot(i);
            if (slot.getStack().isEmpty()) continue;
            int needIndex = smart.get() ? getNeedIndex(slot.getStack()) : -1;
            if (smart.get() && needIndex == -1) continue;

            if (smart.get() && !canReceiveStack(slot.getStack())) {
                blockedByInventory = true;
                continue;
            }

            int movedCount = slot.getStack().getCount();
            quickMove(container, i);
            if (smart.get()) dec(needIndex, movedCount);
            movedAny = true;
            moved++;
        }

        if (!movedAny) {
            if (blockedByInventory && !hasReceivableNeed()) {
                reportStep("take-full", "Inventory full for all remaining needs, closing chest");
                mc.player.closeHandledScreen();
                enderChestOpenAtMs = 0;
                disableStartMs = System.currentTimeMillis();
                queueDisableAfterCycle();
                if (autoDisableOnOpen.get()) {
                    reportStep("open-disable", "Loot flow finished, auto-disabling module");
                    toggle();
                    return true;
                }
                return true;
            }

            if (System.currentTimeMillis() - enderChestOpenAtMs < takeGrace.get()) {
                reportStep("take-wait", "Ender chest opened, waiting for slot sync");
                return true;
            }

            reportStep("take-done", "Ender chest looted, closing screen");
            mc.player.closeHandledScreen();
            enderChestOpenAtMs = 0;
            disableStartMs = System.currentTimeMillis();
            queueDisableAfterCycle();
            if (autoDisableOnOpen.get()) {
                reportStep("open-disable", "Loot flow finished, auto-disabling module");
                toggle();
                return true;
            }
        }

        return true;
    }

    private boolean isLikelyEnderChestScreen(GenericContainerScreenHandler container) {
        if (container.getRows() != 3) return false;

        if (openingPos != null && mc.world.getBlockState(openingPos).isOf(Blocks.ENDER_CHEST)) return true;
        if (placedPos != null && mc.world.getBlockState(placedPos).isOf(Blocks.ENDER_CHEST)) return true;

        if (mc.currentScreen == null) return false;

        String title = mc.currentScreen.getTitle().getString().toLowerCase(Locale.ROOT);
        return title.contains("ender chest")
            || title.contains("enderchest")
            || title.contains("末影箱")
            || title.contains("末影储物箱");
    }

    private boolean tryOpenNearby() {
        if (System.currentTimeMillis() - lastOpenMs < openDelay.get()) return false;

        BlockPos target = null;
        double best = Double.MAX_VALUE;

        for (BlockPos pos : sphere(range.get())) {
            if (!mc.world.getBlockState(pos).isOf(Blocks.ENDER_CHEST)) continue;
            if (opened.contains(pos)) continue;
            if (!canOpenEnderChest(pos)) continue;

            double dist = mc.player.squaredDistanceTo(pos.toCenterPos());
            if (dist < best) {
                best = dist;
                target = pos;
            }
        }

        if (target == null) {
            reportStep("open-none", "No openable ender chest in range");
            return false;
        }

        Direction dir = getInteractDirection(target);
        boolean rotated = !rotate.get() || Managers.ROTATION.start(target, priority - 0.1, RotationType.Interact, Objects.hash(name + "-open"));
        if (!rotated) {
            reportStep("open-rot-fail", "Open failed: rotation not granted");
            return false;
        }

        openingPos = target;
        interactBlock(Hand.MAIN_HAND, getInteractHitVec(target, dir), dir, target);
        reportStep("open-try", "Trying ender chest: " + target.toShortString());
        lastOpenMs = System.currentTimeMillis();

        if (rotate.get()) Managers.ROTATION.end(Objects.hash(name + "-open"));
        return true;
    }

    private boolean hasOpenableEnderChestInRange() {
        for (BlockPos pos : sphere(range.get())) {
            if (!mc.world.getBlockState(pos).isOf(Blocks.ENDER_CHEST)) continue;
            if (opened.contains(pos)) continue;
            if (!canOpenEnderChest(pos)) continue;
            return true;
        }
        return false;
    }

    private boolean canPlaceAnotherEnderChest() {
        if (placedPos == null) return true;
        if (isPlacedPosNearBreak(placedPos)) {
            placedPos = null;
            placeConfirmUntilMs = 0;
            return true;
        }
        if (System.currentTimeMillis() < placeConfirmUntilMs) return false;
        if (!mc.world.getBlockState(placedPos).isOf(Blocks.ENDER_CHEST)) {
            placedPos = null;
            return true;
        }
        return false;
    }

    private boolean isPlacedPosNearBreak(BlockPos pos) {
        if (!mineRebuild.get()) return false;
        if (lastMinePos == null || !lastMinePos.equals(pos)) return false;
        if (System.currentTimeMillis() - lastMineSeenAtMs > mineProgressMemoryMs.get()) return false;
        return lastMineProgress >= mineProgressThreshold.get();
    }

    private boolean tryPlaceEnderChest() {
        long now = System.currentTimeMillis();

        if (smart.get() && take.get() && hasAnyNeed() && !hasReceivableNeed()) {
            reportStep("place-blocked", "Place blocked: inventory cannot receive remaining needed items");
            disableStartMs = now;
            return false;
        }

        FindItemResult result = findEnderChest();
        if (!result.found()) {
            reportStep("place-no-item", "Place failed: no ender chest found");
            return false;
        }

        if (result.isHotbar()) {
            if (pendingInvSwitchRestore) BOInvUtils.swapBack(INV_OWNER);
            if (pendingPickSwitchRestore) BOInvUtils.pickSwapBack(INV_OWNER);
            pendingInvSwitchRestore = false;
            pendingPickSwitchRestore = false;
            pendingPlaceAfterSwitchAtMs = 0;
            pendingSwitchRetryAtMs = 0;
        }

        boolean holding = isHoldingEnderChest() || isOffhandEnderChest();
        if (holding) {
            pendingPlaceAfterSwitchAtMs = 0;
            pendingSwitchRetryAtMs = 0;
        }

        // Respect other BOInvUtils owners (e.g. ElytraFly firework/armor routines).
        if (!holding && BOInvUtils.isBusy() && !pendingInvSwitchRestore && !pendingPickSwitchRestore) {
            reportStep("place-busy", "Switch busy by other txn: " + BOInvUtils.getDebugState());
            disableStartMs = now;
            return false;
        }

        if (!holding && pendingPlaceAfterSwitchAtMs > now) {
            reportStep("place-wait-sync", "Waiting for switch sync: " + (pendingPlaceAfterSwitchAtMs - now) + "ms");
            disableStartMs = now;
            return false;
        }
        if (!holding && pendingSwitchRetryAtMs > now) {
            reportStep("place-wait-retry", "Waiting for switch retry: " + (pendingSwitchRetryAtMs - now) + "ms");
            disableStartMs = now;
            return false;
        }

        PlaceData data = findPlacePos();
        if (data == null || !data.valid()) {
            reportStep("place-no-pos", "Place failed: no valid position");
            return false;
        }

        Hand hand = isHoldingEnderChest() ? Hand.MAIN_HAND : isOffhandEnderChest() ? Hand.OFF_HAND : null;
        boolean switched = hand != null;
        boolean usedHotbarSwap = pendingHotbarSwapRestore;
        boolean usedInvSwitch = pendingInvSwitchRestore;
        boolean usedPickSwitch = pendingPickSwitchRestore;
        boolean switchPending = false;

        if (!switched) {
            switched = switch (switchMode.get()) {
                case Disabled -> false;
                case Silent, Normal -> {
                    if (result.isHotbar()) {
                        if (mc.player.getInventory().selectedSlot != result.slot()) {
                            InvUtils.swap(result.slot(), true);
                            reportStep("switch-hotbar", "Switched to hotbar slot: " + result.slot());
                            pendingHotbarSwapRestore = true;
                            pendingPlaceAfterSwitchAtMs = now + switchSyncDelay.get();
                            pendingSwitchRetryAtMs = now + switchRetryDelay.get();
                            switchPending = true;
                            yield false;
                        }
                        yield true;
                    }
                    if (inventoryFallback.get()) {
                        usedPickSwitch = BOInvUtils.pickSwitch(INV_OWNER, result.slot());
                        if (usedPickSwitch) {
                            reportStep("switch-pick", "Picked from inventory slot: " + result.slot());
                            pendingPickSwitchRestore = true;
                            pendingPlaceAfterSwitchAtMs = now + switchSyncDelay.get();
                            pendingSwitchRetryAtMs = now + switchRetryDelay.get();
                            switchPending = true;
                        } else {
                            reportStep("switch-fail-pick", "Inventory pick switch failed: " + BOInvUtils.getDebugState());
                        }
                        yield false;
                    }
                    yield false;
                }
                case PickSilent -> {
                    usedPickSwitch = BOInvUtils.pickSwitch(INV_OWNER, result.slot());
                    if (usedPickSwitch) {
                        reportStep("switch-pick", "PickSilent switched ender chest: " + result.slot());
                        pendingPickSwitchRestore = true;
                        pendingPlaceAfterSwitchAtMs = now + switchSyncDelay.get();
                        pendingSwitchRetryAtMs = now + switchRetryDelay.get();
                        switchPending = true;
                    } else {
                        reportStep("switch-fail-picksilent", "PickSilent switch failed: " + BOInvUtils.getDebugState());
                    }
                    yield false;
                }
                case InvSwitch -> {
                    usedInvSwitch = BOInvUtils.invSwitch(INV_OWNER, result.slot());
                    if (usedInvSwitch) {
                        reportStep("switch-inv", "InvSwitch swapped ender chest: " + result.slot());
                        pendingInvSwitchRestore = true;
                        pendingPlaceAfterSwitchAtMs = now + switchSyncDelay.get();
                        pendingSwitchRetryAtMs = now + switchRetryDelay.get();
                        switchPending = true;
                    } else {
                        reportStep("switch-fail-invswitch", "InvSwitch failed: " + BOInvUtils.getDebugState());
                    }
                    yield false;
                }
            };
        }

        if (!switched) {
            if (switchPending || pendingPlaceAfterSwitchAtMs > now || pendingSwitchRetryAtMs > now) {
                disableStartMs = now;
                return false;
            }

            reportStep("switch-fail", "Switch failed: no usable ender chest in hand");
            return false;
        }

        if (pendingPlaceAfterSwitchAtMs > System.currentTimeMillis()) {
            disableStartMs = now;
            return false;
        }

        if (hand == null) {
            hand = isHoldingEnderChest() ? Hand.MAIN_HAND : isOffhandEnderChest() ? Hand.OFF_HAND : null;
            if (hand == null) {
                reportStep("place-no-hand", "Place failed: switch completed but hand still empty");
                pendingSwitchRetryAtMs = System.currentTimeMillis() + switchRetryDelay.get();
                disableStartMs = now;
                return false;
            }
        }

        Hand useHand = hand != null ? hand : Hand.MAIN_HAND;
        double placePriority = usedHotbarSwap || usedInvSwitch || usedPickSwitch ? priority + 5.0 : priority;
        boolean rotated = !rotate.get() || Managers.ROTATION.start(data.pos(), placePriority, RotationType.BlockPlace, Objects.hash(name + "-place"));
        if (!rotated) {
            rotateFailStreak++;
            reportStep("place-rot-fail", "Place failed: rotation not granted");

            if (rotate.get() && rotateFailBypass.get() && rotateFailStreak >= rotateFailThreshold.get()) {
                reportStep("place-rot-bypass", "Bypassing rotate after repeated fails");
                placeBlock(useHand, data.pos().toCenterPos(), data.dir(), data.pos());
                placedPos = data.pos();
                openingPos = data.pos();
                lastPlaceMs = System.currentTimeMillis();
                placeConfirmUntilMs = lastPlaceMs + placeConfirmDelay.get();
                rotateFailStreak = 0;
                restoreSwitch(hand == null || usedHotbarSwap || usedInvSwitch || usedPickSwitch, usedHotbarSwap, usedInvSwitch, usedPickSwitch);
                return true;
            }

            pendingPlaceAfterSwitchAtMs = System.currentTimeMillis() + rotateRetryDelay.get();
            if (!usedInvSwitch && !usedPickSwitch) {
                restoreSwitch(hand == null, false, false, false);
            }
            disableStartMs = now;
            return false;
        }

        rotateFailStreak = 0;

        placeBlock(useHand, data.pos().toCenterPos(), data.dir(), data.pos());
        reportStep("place-try", "Trying ender chest place at: " + data.pos().toShortString());
        placedPos = data.pos();
        openingPos = data.pos();
        lastPlaceMs = System.currentTimeMillis();
        placeConfirmUntilMs = lastPlaceMs + placeConfirmDelay.get();

        if (rotate.get()) Managers.ROTATION.end(Objects.hash(name + "-place"));
        restoreSwitch(hand == null || usedHotbarSwap || usedInvSwitch || usedPickSwitch, usedHotbarSwap, usedInvSwitch, usedPickSwitch);

        return true;
    }

    private void restoreSwitch(boolean shouldRestore, boolean usedHotbarSwap, boolean usedInvSwitch, boolean usedPickSwitch) {
        if (!shouldRestore) return;

        if (usedHotbarSwap) {
            InvUtils.swapBack();
            pendingPlaceAfterSwitchAtMs = 0;
            pendingSwitchRetryAtMs = 0;
            pendingHotbarSwapRestore = false;
            return;
        }

        if (usedInvSwitch) {
            BOInvUtils.swapBack(INV_OWNER);
            pendingInvSwitchRestore = false;
            pendingPlaceAfterSwitchAtMs = 0;
            pendingSwitchRetryAtMs = 0;
            return;
        }
        if (usedPickSwitch) {
            BOInvUtils.pickSwapBack(INV_OWNER);
            pendingPickSwitchRestore = false;
            pendingPlaceAfterSwitchAtMs = 0;
            pendingSwitchRetryAtMs = 0;
            return;
        }

        pendingPlaceAfterSwitchAtMs = 0;
        pendingSwitchRetryAtMs = 0;

        switch (switchMode.get()) {
            case Silent -> InvUtils.swapBack();
            case PickSilent -> BOInvUtils.pickSwapBack(INV_OWNER);
            case InvSwitch -> BOInvUtils.swapBack(INV_OWNER);
            default -> {
            }
        }
    }

    private void restorePendingSwitches() {
        if (pendingHotbarSwapRestore) InvUtils.swapBack();
        if (pendingInvSwitchRestore) BOInvUtils.swapBack(INV_OWNER);
        if (pendingPickSwitchRestore) BOInvUtils.pickSwapBack(INV_OWNER);

        pendingHotbarSwapRestore = false;
        pendingInvSwitchRestore = false;
        pendingPickSwitchRestore = false;
        pendingPlaceAfterSwitchAtMs = 0;
        pendingSwitchRetryAtMs = 0;
    }

    private FindItemResult findEnderChest() {
        return switch (switchMode.get()) {
            case Silent, Normal, Disabled -> {
                FindItemResult hotbar = InvUtils.findInHotbar(Items.ENDER_CHEST);
                if (hotbar.found() || !inventoryFallback.get()) yield hotbar;
                yield InvUtils.find(Items.ENDER_CHEST);
            }
            case PickSilent, InvSwitch -> InvUtils.find(Items.ENDER_CHEST);
        };
    }

    private boolean isHoldingEnderChest() {
        return mc.player.getMainHandStack().isOf(Items.ENDER_CHEST) || Managers.HOLDING.getStack().isOf(Items.ENDER_CHEST);
    }

    private boolean isOffhandEnderChest() {
        return mc.player.getOffHandStack().isOf(Items.ENDER_CHEST);
    }

    private PlaceData findPlacePos() {
        int radius = (int) Math.ceil(range.get());
        PlaceData best = null;
        double bestDistSq = Double.MAX_VALUE;
        double minSq = minRange.get() * minRange.get();
        double maxSq = range.get() * range.get();

        BlockPos center = mc.player.getBlockPos();
        for (BlockPos offset : sphereOffsets(radius)) {
            BlockPos pos = center.add(offset);
            if (!replaceable(pos) && !mc.world.getBlockState(pos).isReplaceable()) continue;

            double distSq = mc.player.squaredDistanceTo(pos.toCenterPos());
            if (distSq < minSq || distSq > maxSq || distSq >= bestDistSq) continue;

            PlaceData data = SettingUtils.getPlaceData(pos);
            if (!data.valid()) continue;
            if (!canOpenAfterPlace(pos)) continue;

            best = data;
            bestDistSq = distSq;
        }

        return best;
    }

    private boolean canOpenAfterPlace(BlockPos pos) {
        return isOpenSpace(pos.up());
    }

    private boolean isOpenSpace(BlockPos pos) {
        return mc.world.getBlockState(pos).getCollisionShape(mc.world, pos).isEmpty();
    }

    private List<BlockPos> sphereOffsets(int radius) {
        return SPHERE_OFFSET_CACHE.computeIfAbsent(radius, r -> {
            List<BlockPos> out = new ArrayList<>();
            int sq = r * r;

            for (int x = -r; x <= r; x++) {
                for (int y = -r; y <= r; y++) {
                    for (int z = -r; z <= r; z++) {
                        if (x * x + y * y + z * z > sq) continue;
                        out.add(new BlockPos(x, y, z));
                    }
                }
            }

            return out;
        });
    }

    private List<BlockPos> sphere(double radius) {
        List<BlockPos> out = new ArrayList<>();
        int r = (int) Math.ceil(radius);
        BlockPos center = BlockPos.ofFloored(mc.player.getPos());

        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                for (int z = -r; z <= r; z++) {
                    BlockPos pos = center.add(x, y, z);
                    if (mc.player.squaredDistanceTo(pos.toCenterPos()) <= radius * radius) {
                        out.add(pos);
                    }
                }
            }
        }

        return out;
    }

    private void quickMove(ScreenHandler handler, int slotId) {
        mc.interactionManager.clickSlot(handler.syncId, slotId, 0, SlotActionType.QUICK_MOVE, mc.player);
    }

    private Direction getInteractDirection(BlockPos pos) {
        Vec3d delta = mc.player.getEyePos().subtract(pos.toCenterPos());
        return Direction.getFacing(delta.x, delta.y, delta.z);
    }

    private Vec3d getInteractHitVec(BlockPos pos, Direction side) {
        Vec3d center = pos.toCenterPos();
        return center.add(side.getOffsetX() * 0.5, side.getOffsetY() * 0.5, side.getOffsetZ() * 0.5);
    }

    private boolean canOpenEnderChest(BlockPos pos) {
        Block block = mc.world.getBlockState(pos).getBlock();
        if (block != Blocks.ENDER_CHEST) return false;
        return mc.world.getBlockState(pos.up()).getCollisionShape(mc.world, pos.up()).isEmpty();
    }

    private void updateNeed() {
        need[0] = crystal.get() - countItem(Items.END_CRYSTAL);
        need[1] = exp.get() - countItem(Items.EXPERIENCE_BOTTLE);
        need[2] = totem.get() - countItem(Items.TOTEM_OF_UNDYING);
        need[3] = gapple.get() - (countItem(Items.ENCHANTED_GOLDEN_APPLE) + countItem(Items.GOLDEN_APPLE));
        need[4] = obsidian.get() - countItem(Blocks.OBSIDIAN.asItem());
        need[5] = web.get() - countItem(Blocks.COBWEB.asItem());
        need[6] = glowstone.get() - countItem(Blocks.GLOWSTONE.asItem());
        need[7] = anchor.get() - countItem(Blocks.RESPAWN_ANCHOR.asItem());
        need[8] = pearl.get() - countItem(Items.ENDER_PEARL);
        need[9] = piston.get() - countItem(Blocks.PISTON.asItem()) - countItem(Blocks.STICKY_PISTON.asItem());
        need[10] = redstone.get() - countItem(Blocks.REDSTONE_BLOCK.asItem());
        need[11] = bed.get() - countBeds();
        need[12] = speed.get() - countPotion(StatusEffects.SPEED);
        need[13] = resistance.get() - countPotion(StatusEffects.RESISTANCE);
        need[14] = strength.get() - countPotion(StatusEffects.STRENGTH);
        need[15] = shulker.get() - countShulkerBoxes();
    }

    private int countItem(Item item) {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() == item) count += stack.getCount();
        }
        if (mc.player.getOffHandStack().getItem() == item) count += mc.player.getOffHandStack().getCount();
        return count;
    }

    private int countBeds() {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof BedBlock) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private int countShulkerBoxes() {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof net.minecraft.block.ShulkerBoxBlock) {
                count += stack.getCount();
            }
        }

        ItemStack offhand = mc.player.getOffHandStack();
        if (offhand.getItem() instanceof BlockItem bi && bi.getBlock() instanceof net.minecraft.block.ShulkerBoxBlock) {
            count += offhand.getCount();
        }

        return count;
    }

    private int countPotion(net.minecraft.registry.entry.RegistryEntry<net.minecraft.entity.effect.StatusEffect> effect) {
        int count = 0;
        for (int i = 0; i < 36; i++) {
            count += countPotionInStack(mc.player.getInventory().getStack(i), effect);
        }
        count += countPotionInStack(mc.player.getOffHandStack(), effect);
        return count;
    }

    private int countPotionInStack(ItemStack stack, net.minecraft.registry.entry.RegistryEntry<net.minecraft.entity.effect.StatusEffect> effect) {
        if (stack.isEmpty() || stack.getItem() != Items.SPLASH_POTION) return 0;

        PotionContentsComponent comp = stack.getOrDefault(DataComponentTypes.POTION_CONTENTS, PotionContentsComponent.DEFAULT);
        for (StatusEffectInstance instance : comp.getEffects()) {
            if (instance.getEffectType() == effect) {
                return stack.getCount();
            }
        }
        return 0;
    }

    private int getNeedIndex(ItemStack stack) {
        Item item = stack.getItem();

        if (item == Items.END_CRYSTAL && need[0] > 0) return 0;
        if (item == Items.EXPERIENCE_BOTTLE && need[1] > 0) return 1;
        if (item == Items.TOTEM_OF_UNDYING && need[2] > 0) return 2;
        if (item == Items.ENCHANTED_GOLDEN_APPLE && need[3] > 0) return 3;
        if (item == Items.GOLDEN_APPLE && need[3] > 0) return 3;
        if (item == Blocks.OBSIDIAN.asItem() && need[4] > 0) return 4;
        if (item == Blocks.COBWEB.asItem() && need[5] > 0) return 5;
        if (item == Blocks.GLOWSTONE.asItem() && need[6] > 0) return 6;
        if (item == Blocks.RESPAWN_ANCHOR.asItem() && need[7] > 0) return 7;
        if (item == Items.ENDER_PEARL && need[8] > 0) return 8;
        if (item instanceof BlockItem bi && bi.getBlock() == Blocks.PISTON && need[9] > 0) return 9;
        if (item instanceof BlockItem bi && bi.getBlock() == Blocks.STICKY_PISTON && need[9] > 0) return 9;
        if (item == Blocks.REDSTONE_BLOCK.asItem() && need[10] > 0) return 10;
        if (item instanceof BlockItem bi && bi.getBlock() instanceof BedBlock && need[11] > 0) return 11;
        if (item instanceof BlockItem bi && bi.getBlock() instanceof net.minecraft.block.ShulkerBoxBlock && need[15] > 0) return 15;

        if (item == Items.SPLASH_POTION) {
            PotionContentsComponent comp = stack.getOrDefault(DataComponentTypes.POTION_CONTENTS, PotionContentsComponent.DEFAULT);
            for (StatusEffectInstance effect : comp.getEffects()) {
                if (effect.getEffectType() == StatusEffects.SPEED && need[12] > 0) return 12;
                if (effect.getEffectType() == StatusEffects.RESISTANCE && need[13] > 0) return 13;
                if (effect.getEffectType() == StatusEffects.STRENGTH && need[14] > 0) return 14;
            }
        }

        return -1;
    }

    private boolean hasAnyNeed() {
        for (int value : need) {
            if (value > 0) return true;
        }
        return false;
    }

    private boolean hasReceivableNeed() {
        if (!hasAnyNeed()) return false;
        if (countEmptyInventorySlots() > 0) return true;

        return (need[0] > 0 && hasStackSpace(Items.END_CRYSTAL))
            || (need[1] > 0 && hasStackSpace(Items.EXPERIENCE_BOTTLE))
            || (need[3] > 0 && (hasStackSpace(Items.GOLDEN_APPLE) || hasStackSpace(Items.ENCHANTED_GOLDEN_APPLE)))
            || (need[4] > 0 && hasStackSpace(Blocks.OBSIDIAN.asItem()))
            || (need[5] > 0 && hasStackSpace(Blocks.COBWEB.asItem()))
            || (need[6] > 0 && hasStackSpace(Blocks.GLOWSTONE.asItem()))
            || (need[7] > 0 && hasStackSpace(Blocks.RESPAWN_ANCHOR.asItem()))
            || (need[8] > 0 && hasStackSpace(Items.ENDER_PEARL))
            || (need[9] > 0 && (hasStackSpace(Blocks.PISTON.asItem()) || hasStackSpace(Blocks.STICKY_PISTON.asItem())))
            || (need[10] > 0 && hasStackSpace(Blocks.REDSTONE_BLOCK.asItem()));
    }

    private boolean canReceiveStack(ItemStack stack) {
        if (hasEmptyInventorySlot()) return true;

        Item item = stack.getItem();
        for (int i = 0; i < 36; i++) {
            ItemStack inventoryStack = mc.player.getInventory().getStack(i);
            if (inventoryStack.isEmpty()) continue;
            if (inventoryStack.getItem() != item) continue;
            if (inventoryStack.getCount() < inventoryStack.getMaxCount()) return true;
        }

        return false;
    }

    private boolean hasStackSpace(Item item) {
        for (int i = 0; i < 36; i++) {
            ItemStack inventoryStack = mc.player.getInventory().getStack(i);
            if (inventoryStack.isEmpty()) continue;
            if (inventoryStack.getItem() != item) continue;
            if (inventoryStack.getCount() < inventoryStack.getMaxCount()) return true;
        }
        return false;
    }

    private int countEmptyInventorySlots() {
        int empty = 0;
        for (int i = 0; i < 36; i++) {
            if (mc.player.getInventory().getStack(i).isEmpty()) empty++;
        }
        return empty;
    }

    private boolean hasEmptyInventorySlot() {
        return countEmptyInventorySlots() > 0;
    }

    private boolean isShulkerBoxItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof net.minecraft.block.ShulkerBoxBlock;
    }

    private boolean dec(int index, int value) {
        need[index] -= value;
        return true;
    }

    private void queueDisableAfterCycle() {
        if (!autoDisableAfterCycle.get()) {
            disableAfterCycleAtMs = 0;
            return;
        }

        disableAfterCycleAtMs = System.currentTimeMillis();
    }

    private void reportStep(String key, String message) {
        if (!debugChat.get()) return;
        long now = System.currentTimeMillis();
        if (key.equals(lastDebugKey) && now - lastDebugMs < debugCooldown.get()) return;
        lastDebugKey = key;
        lastDebugMs = now;
        debug(message);
    }

    public enum SwitchMode {
        Disabled,
        Normal,
        Silent,
        PickSilent,
        InvSwitch
    }
}

