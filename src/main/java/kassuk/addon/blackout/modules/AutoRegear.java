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
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.systems.modules.Modules;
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
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static kassuk.addon.blackout.utils.OLEPOSSUtils.replaceable;

/**
 * Basic AutoRegear port for BlackOut.
 */
public class AutoRegear extends BlackOutModule {
    private static final Map<Integer, List<BlockPos>> SPHERE_OFFSET_CACHE = new HashMap<>();
    private static final String INV_OWNER = "AutoRegear";

    public AutoRegear() {
        super(BlackOut.BLACKOUT, "Auto Regear", "Places, opens, and loots nearby shulker boxes.");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("Rotate")
        .description("Rotates before placing or opening a shulker.")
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
        .description("Places a shulker if one is not available to open.")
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
        .description("Opens a nearby shulker box.")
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
        .description("Takes items from the opened shulker box.")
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
        .description("How to switch to shulker items.")
        .defaultValue(SwitchMode.Silent)
        .visible(place::get)
        .build()
    );
    private final Setting<Boolean> inventoryShulkerFallback = sgGeneral.add(new BoolSetting.Builder()
        .name("Inventory Shulker Fallback")
        .description("Allows using shulkers from inventory when none are in hotbar.")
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
        .description("旋转失败后再次尝试放置的延迟(ms)。")
        .defaultValue(80)
        .range(0, 1000)
        .sliderRange(0, 300)
        .visible(place::get)
        .build()
    );
    private final Setting<Boolean> rotateFailBypass = sgGeneral.add(new BoolSetting.Builder()
        .name("Rotate Fail Bypass")
        .description("旋转连续失败时，直接尝试不旋转放置。")
        .defaultValue(true)
        .visible(rotate::get)
        .build()
    );
    private final Setting<Integer> rotateFailThreshold = sgGeneral.add(new IntSetting.Builder()
        .name("Rotate Fail Threshold")
        .description("触发不旋转放置前允许的连续旋转失败次数。")
        .defaultValue(4)
        .range(1, 20)
        .sliderRange(1, 10)
        .visible(() -> rotate.get() && rotateFailBypass.get())
        .build()
    );
    private final Setting<Integer> placeConfirmDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Place Confirm Delay")
        .description("How long to wait for placed shulker block-state confirmation before allowing another place.")
        .defaultValue(220)
        .range(0, 1000)
        .sliderRange(0, 500)
        .visible(place::get)
        .build()
    );
    private final Setting<Boolean> mineRebuild = sgGeneral.add(new BoolSetting.Builder()
        .name("Mine Rebuild")
        .description("Allows instant re-place when the placed shulker is being mined.")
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
        .description("Wait before deciding a shulker is empty, avoids closing before contents sync.")
        .defaultValue(200)
        .range(0, 2000)
        .sliderRange(0, 600)
        .visible(take::get)
        .build()
    );
    private final Setting<Boolean> packetTake = sgGeneral.add(new BoolSetting.Builder()
        .name("Packet Take")
        .description("Uses direct C2S click packets for faster/cleaner looting.")
        .defaultValue(true)
        .visible(take::get)
        .build()
    );
    private final Setting<Boolean> autoMinePlaced = sgGeneral.add(new BoolSetting.Builder()
        .name("Auto Mine Shulker")
        .description("After looting, briefly enables AutoMine and starts mining the opened shulker.")
        .defaultValue(true)
        .visible(take::get)
        .build()
    );
    private final Setting<Integer> autoMineDisableDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Auto Mine Disable Delay")
        .description("How long AutoMine stays enabled when started by AutoRegear (ms).")
        .defaultValue(500)
        .range(0, 5000)
        .sliderRange(0, 1500)
        .visible(() -> take.get() && autoMinePlaced.get())
        .build()
    );
    private final Setting<Integer> regearPauseAfterMine = sgGeneral.add(new IntSetting.Builder()
        .name("Regear Pause After Mine")
        .description("Pause AutoRegear briefly after starting AutoMine to keep action order stable.")
        .defaultValue(350)
        .range(0, 3000)
        .sliderRange(0, 1200)
        .visible(() -> take.get() && autoMinePlaced.get())
        .build()
    );
    private final Setting<Boolean> autoDisableAfterCycle = sgGeneral.add(new BoolSetting.Builder()
        .name("Auto Disable After Cycle")
        .description("Disables immediately after one successful open/loot/mine cycle completes.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> debugChat = sgGeneral.add(new BoolSetting.Builder()
        .name("Debug Chat")
        .description("在聊天栏输出自动补给流程的中文调试信息。")
        .defaultValue(false)
        .build()
    );
    private final Setting<Integer> debugCooldown = sgGeneral.add(new IntSetting.Builder()
        .name("Debug Cooldown")
        .description("同类调试信息最小输出间隔(ms)。")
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
    private final Setting<Integer> speed = addNeed("Speed Potion", 1);
    private final Setting<Integer> resistance = addNeed("Resistance Potion", 1);
    private final Setting<Integer> strength = addNeed("Strength Potion", 1);

    private final int[] need = new int[15];
    private final List<BlockPos> opened = new ArrayList<>();

    private BlockPos placedPos;
    private BlockPos openingPos;
    private long lastPlaceMs;
    private long lastOpenMs;
    private long disableStartMs;
    private boolean wasOpen;
    private boolean autoMineEnabledByRegear;
    private long autoMineDisableAt;
    private long shulkerOpenAtMs;
    private long regearPauseUntilMs;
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
        AutoEnderChest autoEnderChest = Modules.get().get(AutoEnderChest.class);
        if (autoEnderChest != null && autoEnderChest.isActive()) {
            autoEnderChest.forceCleanupSwitchState();
            autoEnderChest.toggle();
        }

        BOInvUtils.claimOwner(INV_OWNER);

        opened.clear();
        placedPos = null;
        openingPos = null;
        lastPlaceMs = 0;
        lastOpenMs = 0;
        disableStartMs = System.currentTimeMillis();
        wasOpen = false;
        autoMineEnabledByRegear = false;
        autoMineDisableAt = 0;
        shulkerOpenAtMs = 0;
        regearPauseUntilMs = 0;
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
        reportStep("activate", "已启用，开始执行自动补给流程");
    }

    @Override
    public void onDeactivate() {
        opened.clear();
        placedPos = null;
        openingPos = null;
        wasOpen = false;
        autoMineEnabledByRegear = false;
        autoMineDisableAt = 0;
        shulkerOpenAtMs = 0;
        regearPauseUntilMs = 0;
        disableAfterCycleAtMs = 0;
        forceCleanupSwitchState();
        placeConfirmUntilMs = 0;
        rotateFailStreak = 0;
        lastMinePos = null;
        lastMineProgress = -1;
        lastMineSeenAtMs = 0;
        reportStep("deactivate", "已关闭自动补给");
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

        AutoEnderChest autoEnderChest = Modules.get().get(AutoEnderChest.class);
        if (autoEnderChest != null && autoEnderChest.isActive()) {
            if (pendingHotbarSwapRestore || pendingInvSwitchRestore || pendingPickSwitchRestore) {
                forceCleanupSwitchState();
            }
            return;
        }

        if (!BOInvUtils.claimOwner(INV_OWNER)) {
            if (pendingHotbarSwapRestore || pendingInvSwitchRestore || pendingPickSwitchRestore) {
                forceCleanupSwitchState();
            }
            reportStep("owner-block", "库存控制被占用: " + BOInvUtils.explainOwnerBlock(INV_OWNER) + " | " + BOInvUtils.getDebugState());
            return;
        }

        // Recover from stale inventory transactions shared across modules.
        if (BOInvUtils.resetIfStale(900)) {
            pendingInvSwitchRestore = false;
            pendingPickSwitchRestore = false;
            pendingPlaceAfterSwitchAtMs = 0;
            pendingSwitchRetryAtMs = 0;
        }

        handleAutoMineDisable();

        if (disableAfterCycleAtMs > 0 && System.currentTimeMillis() >= disableAfterCycleAtMs) {
            disableAfterCycleAtMs = 0;
            toggle();
            return;
        }

        if (System.currentTimeMillis() < regearPauseUntilMs) {
            return;
        }

        if (smart.get()) updateNeed();

        if (smart.get() && take.get() && hasAnyNeed() && !hasReceivableNeed()) {
            reportStep("take-blocked", "背包已满且无法接收当前所需物资，等待空位");
            disableStartMs = System.currentTimeMillis();
            return;
        }

        opened.removeIf(pos -> !(mc.world.getBlockState(pos).getBlock() instanceof net.minecraft.block.ShulkerBoxBlock));

        if (handleOpenShulkerScreen()) return;

        // Avoid extra placement attempts while any non-shulker GUI is open (e.g. inventory key).
        if (mc.currentScreen != null) return;

        boolean hasOpenable = open.get() && hasOpenableShulkerInRange();
        if (hasOpenable) {
            if (tryOpenNearby()) {
                disableStartMs = System.currentTimeMillis();
            }
            return;
        }

        if (place.get() && shouldPlaceNow() && canPlaceAnotherShulker()) {
            if (tryPlaceShulker()) {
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
        long now = System.currentTimeMillis();
        return now - lastPlaceMs >= placeDelay.get();
    }

    private boolean handleOpenShulkerScreen() {
        if (!(mc.player.currentScreenHandler instanceof ShulkerBoxScreenHandler shulker)) {
            if (wasOpen) {
                wasOpen = false;
                disableStartMs = System.currentTimeMillis();
            }
            shulkerOpenAtMs = 0;
            return false;
        }

        wasOpen = true;
        if (shulkerOpenAtMs == 0) shulkerOpenAtMs = System.currentTimeMillis();
        if (openingPos != null) {
            opened.add(openingPos);
            if (openingPos.equals(placedPos)) placedPos = null;
        }

        if (!take.get()) return true;

        boolean movedAny = false;
        boolean blockedByInventory = false;
        int moved = 0;
        for (int i = 0; i < 27; i++) {
            if (moved >= takeSpeed.get()) break;
            Slot slot = shulker.getSlot(i);
            if (slot.getStack().isEmpty()) continue;
            int needIndex = smart.get() ? getNeedIndex(slot.getStack()) : -1;
            if (smart.get() && needIndex == -1) continue;

            if (smart.get() && !canReceiveStack(slot.getStack())) {
                blockedByInventory = true;
                continue;
            }

            int movedCount = slot.getStack().getCount();
            quickMove(shulker, i);
            if (smart.get()) dec(needIndex, movedCount);
            movedAny = true;
            moved++;
        }

        if (!movedAny) {
            if (blockedByInventory && !hasReceivableNeed()) {
                reportStep("take-full", "背包对剩余需求已无接收空间，关闭潜影盒");
                mc.player.closeHandledScreen();
                wasOpen = false;
                shulkerOpenAtMs = 0;
                disableStartMs = System.currentTimeMillis();
                queueDisableAfterCycle();
                return true;
            }

            if (System.currentTimeMillis() - shulkerOpenAtMs < takeGrace.get()) {
                reportStep("take-wait", "已开盒，等待内容同步后再拿取");
                return true;
            }
            if (openingPos != null) {
                tryMineShulker(openingPos);
            }
            reportStep("take-done", "潜影盒已拿完，关闭界面");
            mc.player.closeHandledScreen();
            wasOpen = false;
            shulkerOpenAtMs = 0;
            disableStartMs = System.currentTimeMillis();
            queueDisableAfterCycle();
        }

        return true;
    }

    private boolean tryOpenNearby() {
        if (System.currentTimeMillis() - lastOpenMs < openDelay.get()) return false;

        BlockPos target = null;
        double best = Double.MAX_VALUE;

        for (BlockPos pos : sphere(range.get())) {
            if (!(mc.world.getBlockState(pos).getBlock() instanceof net.minecraft.block.ShulkerBoxBlock)) continue;
            if (opened.contains(pos)) continue;
            if (!canOpenShulker(pos)) continue;

            double dist = mc.player.squaredDistanceTo(pos.toCenterPos());
            if (dist < best) {
                best = dist;
                target = pos;
            }
        }

        if (target == null) {
            reportStep("open-none", "附近没有可打开的潜影盒");
            return false;
        }

        Direction dir = getInteractDirection(target);

        boolean rotated = !rotate.get() || Managers.ROTATION.start(target, priority - 0.1, RotationType.Interact, Objects.hash(name + "-open"));
        if (!rotated) {
            reportStep("open-rot-fail", "打开失败：旋转未通过");
            return false;
        }

        openingPos = target;
        interactBlock(Hand.MAIN_HAND, getInteractHitVec(target, dir), dir, target);
        reportStep("open-try", "尝试打开潜影盒: " + target.toShortString());
        lastOpenMs = System.currentTimeMillis();

        if (rotate.get()) Managers.ROTATION.end(Objects.hash(name + "-open"));
        return true;
    }

    private boolean hasOpenableShulkerInRange() {
        for (BlockPos pos : sphere(range.get())) {
            if (!(mc.world.getBlockState(pos).getBlock() instanceof net.minecraft.block.ShulkerBoxBlock)) continue;
            if (opened.contains(pos)) continue;
            if (!canOpenShulker(pos)) continue;
            return true;
        }
        return false;
    }

    private boolean canPlaceAnotherShulker() {
        if (placedPos == null) return true;
        if (isPlacedPosNearBreak(placedPos)) {
            placedPos = null;
            placeConfirmUntilMs = 0;
            return true;
        }
        if (System.currentTimeMillis() < placeConfirmUntilMs) return false;
        if (!(mc.world.getBlockState(placedPos).getBlock() instanceof net.minecraft.block.ShulkerBoxBlock)) {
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

    private boolean tryPlaceShulker() {
        long now = System.currentTimeMillis();

        if (!isCursorClear()) {
            disableStartMs = now;
            return false;
        }

        FindItemResult result = findShulker();
        if (!result.found()) {
            reportStep("place-no-shulker", "放置失败：未找到潜影盒");
            return false;
        }

        if (result.isHotbar() && !pendingInvSwitchRestore && !pendingPickSwitchRestore) {
            // Hotbar path must not be blocked by stale inventory-switch state.
            if (pendingInvSwitchRestore) BOInvUtils.swapBack(INV_OWNER);
            if (pendingPickSwitchRestore) BOInvUtils.pickSwapBack(INV_OWNER);
            pendingInvSwitchRestore = false;
            pendingPickSwitchRestore = false;
            pendingPlaceAfterSwitchAtMs = 0;
            pendingSwitchRetryAtMs = 0;
        } else if (result.isHotbar()) {
            reportStep("switch-hold", "检测到热栏潜影盒，但仍保持已有背包切换事务，避免来回闪烁");
        }

        boolean holdingShulker = isHoldingShulker() || isOffhandShulker();
        if (holdingShulker) {
            pendingPlaceAfterSwitchAtMs = 0;
            pendingSwitchRetryAtMs = 0;
        }

        if (!holdingShulker && pendingPlaceAfterSwitchAtMs > now) {
            reportStep("place-wait-sync", "等待切换同步: " + (pendingPlaceAfterSwitchAtMs - now) + "ms");
            disableStartMs = now;
            return false;
        }
        if (!holdingShulker && pendingSwitchRetryAtMs > now) {
            reportStep("place-wait-retry", "等待切换重试: " + (pendingSwitchRetryAtMs - now) + "ms");
            disableStartMs = now;
            return false;
        }

        // Respect other BOInvUtils owners (e.g. ElytraFly firework/armor routines).
        if (!holdingShulker && BOInvUtils.isBusy() && !pendingInvSwitchRestore && !pendingPickSwitchRestore) {
            reportStep("place-busy", "切换被其他事务占用: " + BOInvUtils.getDebugState());
            disableStartMs = now;
            return false;
        }

        PlaceData data = findPlacePos();
        if (data == null || !data.valid()) {
            reportStep("place-no-pos", "放置失败：未找到可放置位置");
            return false;
        }

        Hand hand = isHoldingShulker() ? Hand.MAIN_HAND : isOffhandShulker() ? Hand.OFF_HAND : null;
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
                            reportStep("switch-hotbar", "切换到热栏潜影盒槽位: " + result.slot());
                            pendingHotbarSwapRestore = true;
                            pendingPlaceAfterSwitchAtMs = now + switchSyncDelay.get();
                            pendingSwitchRetryAtMs = now + switchRetryDelay.get();
                            switchPending = true;
                            yield false;
                        }
                        yield true;
                    }
                    if (inventoryShulkerFallback.get()) {
                        usedPickSwitch = BOInvUtils.pickSwitch(INV_OWNER, result.slot());
                        if (usedPickSwitch) {
                            reportStep("switch-inv", "从背包切出潜影盒: " + result.slot());
                            pendingPickSwitchRestore = true;
                            pendingPlaceAfterSwitchAtMs = now + switchSyncDelay.get();
                            pendingSwitchRetryAtMs = now + switchRetryDelay.get();
                            switchPending = true;
                        } else {
                            reportStep("switch-fail-pick", "背包Pick切换失败: " + BOInvUtils.getDebugState());
                        }
                        // Wait one sync window before attempting to place with the moved item.
                        yield false;
                    }
                    yield false;
                }
                case PickSilent -> {
                    usedPickSwitch = BOInvUtils.pickSwitch(INV_OWNER, result.slot());
                    if (usedPickSwitch) {
                        reportStep("switch-pick", "PickSilent切换潜影盒: " + result.slot());
                        pendingPickSwitchRestore = true;
                        pendingPlaceAfterSwitchAtMs = now + switchSyncDelay.get();
                        pendingSwitchRetryAtMs = now + switchRetryDelay.get();
                        switchPending = true;
                    } else {
                        reportStep("switch-fail-picksilent", "PickSilent切换失败: " + BOInvUtils.getDebugState());
                    }
                    yield false;
                }
                case InvSwitch -> {
                    usedInvSwitch = BOInvUtils.invSwitch(INV_OWNER, result.slot());
                    if (usedInvSwitch) {
                        reportStep("switch-invswap", "InvSwitch切换潜影盒: " + result.slot());
                        pendingInvSwitchRestore = true;
                        pendingPlaceAfterSwitchAtMs = now + switchSyncDelay.get();
                        pendingSwitchRetryAtMs = now + switchRetryDelay.get();
                        switchPending = true;
                    } else {
                        reportStep("switch-fail-invswitch", "InvSwitch切换失败: " + BOInvUtils.getDebugState());
                    }
                    // Wait one sync window before attempting to place with the switched item.
                    yield false;
                }
            };
        }

        if (!switched) {
            if (switchPending || pendingPlaceAfterSwitchAtMs > now || pendingSwitchRetryAtMs > now) {
                disableStartMs = now;
                return false;
            }

            reportStep("switch-fail", "切换失败：当前模式无法拿到潜影盒");
            return false;
        }

        if (pendingPlaceAfterSwitchAtMs > System.currentTimeMillis()) {
            disableStartMs = now;
            return false;
        }

        if (hand == null) {
            hand = isHoldingShulker() ? Hand.MAIN_HAND : isOffhandShulker() ? Hand.OFF_HAND : null;
            if (hand == null) {
                reportStep("place-no-hand", "放置失败：切换后手上仍没有潜影盒");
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
            reportStep("place-rot-fail", "放置失败：旋转未通过");

            if (rotate.get() && rotateFailBypass.get() && rotateFailStreak >= rotateFailThreshold.get()) {
                reportStep("place-rot-bypass", "旋转连续失败，尝试不旋转放置");
                placeBlock(useHand, data.pos().toCenterPos(), data.dir(), data.pos());
                placedPos = data.pos();
                openingPos = data.pos();
                lastPlaceMs = System.currentTimeMillis();
                placeConfirmUntilMs = lastPlaceMs + placeConfirmDelay.get();
                rotateFailStreak = 0;
                restoreSwitch(usedHotbarSwap || usedInvSwitch || usedPickSwitch, usedHotbarSwap, usedInvSwitch, usedPickSwitch);
                return true;
            }

            pendingPlaceAfterSwitchAtMs = System.currentTimeMillis() + rotateRetryDelay.get();
            // Keep switch state active until place succeeds; avoids hotbar swap flicker loops.
            disableStartMs = now;
            return false;
        }

        rotateFailStreak = 0;

        placeBlock(useHand, data.pos().toCenterPos(), data.dir(), data.pos());
        reportStep("place-try", "尝试放置潜影盒: " + data.pos().toShortString());
        placedPos = data.pos();
        openingPos = data.pos();
        lastPlaceMs = System.currentTimeMillis();
        placeConfirmUntilMs = lastPlaceMs + placeConfirmDelay.get();

        if (rotate.get()) Managers.ROTATION.end(Objects.hash(name + "-place"));
        restoreSwitch(usedHotbarSwap || usedInvSwitch || usedPickSwitch, usedHotbarSwap, usedInvSwitch, usedPickSwitch);

        return true;
    }

    private FindItemResult findShulker() {
        return switch (switchMode.get()) {
            case Silent, Normal, Disabled -> {
                FindItemResult hotbar = InvUtils.findInHotbar(this::isShulkerBoxItem);
                if (hotbar.found() || !inventoryShulkerFallback.get()) yield hotbar;
                yield InvUtils.find(this::isShulkerBoxItem);
            }
            case PickSilent, InvSwitch -> InvUtils.find(this::isShulkerBoxItem);
        };
    }

    private boolean isHoldingShulker() {
        return isShulkerBoxItem(mc.player.getMainHandStack()) || isShulkerBoxItem(Managers.HOLDING.getStack());
    }

    private boolean isOffhandShulker() {
        return isShulkerBoxItem(mc.player.getOffHandStack());
    }

    private boolean isShulkerBoxItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return isShulkerBoxItem(stack.getItem());
    }

    private boolean isShulkerBoxItem(Item item) {
        return item instanceof BlockItem bi && bi.getBlock() instanceof net.minecraft.block.ShulkerBoxBlock;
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
            if (isTooCloseToPlayerCollision(pos)) continue;

            double distSq = mc.player.squaredDistanceTo(pos.toCenterPos());
            if (distSq < minSq || distSq > maxSq || distSq >= bestDistSq) continue;

            PlaceData data = SettingUtils.getPlaceData(pos);
            if (!data.valid()) continue;
            if (!canOpenShulkerAfterPlace(pos, data.dir())) continue;

            best = data;
            bestDistSq = distSq;
        }

        return best;
    }

    // Simple collision-box offset guard to avoid selecting blocks intersecting or hugging the player.
    private boolean isTooCloseToPlayerCollision(BlockPos pos) {
        Box blockBox = new Box(pos);
        Box playerBox = mc.player.getBoundingBox();

        if (playerBox.intersects(blockBox)) return true;

        // Small horizontal expansion catches edge clips that often fail server-side placement checks.
        return playerBox.expand(0.08, 0.0, 0.08).intersects(blockBox);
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

    private boolean canOpenShulkerAfterPlace(BlockPos pos, Direction placeDir) {
        if (placeDir == null) return hasAnyOpenSide(pos);

        // Different place helpers can provide opposite direction conventions; accept either if clear.
        return isOpenSpace(pos.offset(placeDir)) || isOpenSpace(pos.offset(placeDir.getOpposite()));
    }

    private boolean isOpenSpace(BlockPos pos) {
        return mc.world.getBlockState(pos).getCollisionShape(mc.world, pos).isEmpty();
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

    private boolean hasAnyOpenSide(BlockPos pos) {
        for (Direction direction : Direction.values()) {
            BlockPos side = pos.offset(direction);
            if (mc.world.getBlockState(side).getCollisionShape(mc.world, side).isEmpty()) {
                return true;
            }
        }
        return false;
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

    private boolean isCursorClear() {
        return mc.player != null && mc.player.currentScreenHandler.getCursorStack().isEmpty();
    }

    private void quickMove(ScreenHandler handler, int slotId) {
        // 1.21+ requires synced revision/cursor/changed-slots; interactionManager builds valid C2S packets.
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

    private boolean canOpenShulker(BlockPos pos) {
        Block block = mc.world.getBlockState(pos).getBlock();
        if (!(block instanceof net.minecraft.block.ShulkerBoxBlock)) return false;

        Direction facing = mc.world.getBlockState(pos).get(net.minecraft.block.ShulkerBoxBlock.FACING);
        BlockPos front = pos.offset(facing);
        return mc.world.getBlockState(front).getCollisionShape(mc.world, front).isEmpty();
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

    private int countEmptyInventorySlots() {
        int empty = 0;
        for (int i = 0; i < 36; i++) {
            if (mc.player.getInventory().getStack(i).isEmpty()) empty++;
        }
        return empty;
    }

    private boolean canReceiveStack(ItemStack stack) {
        if (countEmptyInventorySlots() > 0) return true;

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

    private boolean dec(int index, int value) {
        need[index] -= value;
        return true;
    }

    private void tryMineShulker(BlockPos pos) {
        if (!autoMinePlaced.get()) return;
        AutoMine autoMine = Modules.get().get(AutoMine.class);
        if (autoMine == null) {
            reportStep("mine-null", "挖盒跳过：未找到AutoMine模块");
            return;
        }

        boolean wasActive = autoMine.isActive();
        if (!wasActive) {
            autoMine.toggle();
            autoMineEnabledByRegear = true;
            autoMineDisableAt = System.currentTimeMillis() + autoMineDisableDelay.get();
        }

        autoMine.onStart(pos);
        reportStep("mine-start", "已触发AutoMine挖潜影盒: " + pos.toShortString());
        regearPauseUntilMs = System.currentTimeMillis() + regearPauseAfterMine.get();
    }

    private void queueDisableAfterCycle() {
        if (!autoDisableAfterCycle.get()) {
            disableAfterCycleAtMs = 0;
            return;
        }

        long now = System.currentTimeMillis();
        long pauseDelay = Math.max(0, regearPauseUntilMs - now);
        disableAfterCycleAtMs = now + pauseDelay;
    }

    private void handleAutoMineDisable() {
        if (!autoMineEnabledByRegear) return;

        AutoMine autoMine = Modules.get().get(AutoMine.class);
        if (autoMine == null) {
            autoMineEnabledByRegear = false;
            autoMineDisableAt = 0;
            return;
        }

        if (System.currentTimeMillis() < autoMineDisableAt) return;
        if (autoMine.isActive()) autoMine.toggle();
        autoMineEnabledByRegear = false;
        autoMineDisableAt = 0;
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
