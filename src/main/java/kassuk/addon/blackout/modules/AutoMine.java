package kassuk.addon.blackout.modules;

import kassuk.addon.blackout.BlackOut;
import kassuk.addon.blackout.BlackOutModule;
import kassuk.addon.blackout.utils.BOInvUtils;
import kassuk.addon.blackout.utils.EnchantmentUtils;
import kassuk.addon.blackout.utils.SettingUtils;
import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;

public class AutoMine extends BlackOutModule {
    private static final String INV_OWNER = "AutoMine";

    public AutoMine() {
        super(BlackOut.BLACKOUT, "Auto Mine", "Packet mine tuned for strict servers.");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Boolean> usingPause = sgGeneral.add(new BoolSetting.Builder()
        .name("Using Pause")
        .description("Pauses stop packet while using an item.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> onlyMain = sgGeneral.add(new BoolSetting.Builder()
        .name("Only Main")
        .description("Only pauses when the active hand is main hand.")
        .defaultValue(true)
        .visible(usingPause::get)
        .build()
    );

    private final Setting<AutoSwitchMode> autoSwitch = sgGeneral.add(new EnumSetting.Builder<AutoSwitchMode>()
        .name("Auto Switch")
        .description("Switch-back mode after automatic tool switching.")
        .defaultValue(AutoSwitchMode.Silent)
        .build()
    );

    private final Setting<Boolean> startSwitch = sgGeneral.add(new BoolSetting.Builder()
        .name("Start Switch")
        .description("Switches to best tool before START_DESTROY_BLOCK.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> endSwitch = sgGeneral.add(new BoolSetting.Builder()
        .name("End Switch")
        .description("Switches to best tool before near-break and stop packets.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> inventoryPickaxe = sgGeneral.add(new BoolSetting.Builder()
        .name("Inventory Pickaxe")
        .description("Uses inventory switch transactions for best tool selection.")
        .defaultValue(false)
        .visible(() -> startSwitch.get() || endSwitch.get())
        .build()
    );

    private final Setting<Boolean> debugLogs = sgGeneral.add(new BoolSetting.Builder()
        .name("Debug Logs")
        .description("Prints AutoMine switch/mine decision logs to chat.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> strictSide = sgGeneral.add(new BoolSetting.Builder()
        .name("Strict Side")
        .description("Uses a stricter clickable side for START/STOP packets.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> packetSync = sgGeneral.add(new BoolSetting.Builder()
        .name("Packet Sync")
        .description("Tracks real START/STOP packets to keep mining state in sync.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Double> endSwitchProgress = sgGeneral.add(new DoubleSetting.Builder()
        .name("End Switch Progress")
        .description("Progress ratio to pre-switch before the block is about to break.")
        .defaultValue(0.9)
        .range(0.1, 1.0)
        .sliderRange(0.1, 1.0)
        .visible(endSwitch::get)
        .build()
    );

    private final Setting<Integer> range = sgGeneral.add(new IntSetting.Builder()
        .name("Range")
        .defaultValue(6)
        .min(0)
        .sliderMax(12)
        .build()
    );

    private final Setting<Integer> maxBreaks = sgGeneral.add(new IntSetting.Builder()
        .name("Try Break Time")
        .defaultValue(3)
        .min(0)
        .sliderMax(10)
        .build()
    );

    private final Setting<Boolean> farCancel = sgGeneral.add(new BoolSetting.Builder()
        .name("Far Cancel")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> instantMine = sgGeneral.add(new BoolSetting.Builder()
        .name("Instant Mine")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> doubleMine = sgGeneral.add(new BoolSetting.Builder()
        .name("Double Mine")
        .description("Sends an extra START+STOP sequence after START to mimic double break behavior.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Integer> doubleMineDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Double Mine Delay")
        .description("Minimum delay between extra double-mine sequences (ms).")
        .defaultValue(120)
        .min(0)
        .sliderMax(1000)
        .visible(doubleMine::get)
        .build()
    );

    private final Setting<Integer> instantPacketsPerSecond = sgGeneral.add(new IntSetting.Builder()
        .name("Instant PPS")
        .description("How many STOP_DESTROY_BLOCK packets are sent per second while instant mining.")
        .defaultValue(20)
        .min(0)
        .sliderMax(40)
        .visible(instantMine::get)
        .build()
    );

    private final Setting<Integer> instantDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Instant Delay")
        .defaultValue(50)
        .min(0)
        .sliderMax(1000)
        .visible(() -> instantMine.get() && instantPacketsPerSecond.get() <= 0)
        .build()
    );

    private final Setting<Boolean> checkGround = sgGeneral.add(new BoolSetting.Builder()
        .name("Check Ground")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> bypassGround = sgGeneral.add(new BoolSetting.Builder()
        .name("Bypass Ground")
        .defaultValue(true)
        .build()
    );

    private final Setting<Integer> switchTime = sgGeneral.add(new IntSetting.Builder()
        .name("Switch Time")
        .defaultValue(100)
        .min(0)
        .sliderMax(1000)
        .visible(() -> autoSwitch.get() == AutoSwitchMode.Delay)
        .build()
    );

    private final Setting<Integer> switchSettleMs = sgGeneral.add(new IntSetting.Builder()
        .name("Switch Settle")
        .description("Wait time after switching to pickaxe before sending START/STOP packets.")
        .defaultValue(80)
        .min(0)
        .sliderMax(300)
        .visible(() -> startSwitch.get() || endSwitch.get())
        .build()
    );

    private final Setting<Integer> switchFailLimit = sgGeneral.add(new IntSetting.Builder()
        .name("Switch Fail Limit")
        .description("Max failed switch attempts per target before pausing auto-switch.")
        .defaultValue(6)
        .min(1)
        .sliderMax(30)
        .visible(() -> startSwitch.get() || endSwitch.get())
        .build()
    );

    private final Setting<Integer> switchRetryDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Switch Retry Delay")
        .description("Delay between failed switch retries (ms).")
        .defaultValue(120)
        .min(0)
        .sliderMax(1000)
        .visible(() -> startSwitch.get() || endSwitch.get())
        .build()
    );

    private final Setting<Integer> mineDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Mine Delay")
        .defaultValue(350)
        .min(0)
        .sliderMax(1000)
        .build()
    );

    private final Setting<Double> mineDamage = sgGeneral.add(new DoubleSetting.Builder()
        .name("Damage")
        .defaultValue(1.38)
        .sliderMax(2.0)
        .build()
    );

    private final Setting<Double> animationExp = sgRender.add(new DoubleSetting.Builder()
        .name("Animation Exponent")
        .defaultValue(3)
        .range(0, 10)
        .sliderRange(0, 10)
        .build()
    );

    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("Shape Mode")
        .defaultValue(ShapeMode.Both)
        .build()
    );

    private final Setting<SettingColor> sideStartColor = sgRender.add(new ColorSetting.Builder()
        .name("Side Start")
        .defaultValue(new SettingColor(255, 255, 255, 0))
        .build()
    );

    private final Setting<SettingColor> sideEndColor = sgRender.add(new ColorSetting.Builder()
        .name("Side End")
        .defaultValue(new SettingColor(255, 255, 255, 50))
        .build()
    );

    private final Setting<SettingColor> lineStartColor = sgRender.add(new ColorSetting.Builder()
        .name("Line Start")
        .defaultValue(new SettingColor(255, 255, 255, 0))
        .build()
    );

    private final Setting<SettingColor> lineEndColor = sgRender.add(new ColorSetting.Builder()
        .name("Line End")
        .defaultValue(new SettingColor(255, 255, 255, 255))
        .build()
    );

    private BlockPos targetPos;
    private int maxBreaksCount;
    private int publicProgress;
    private boolean completed;
    private float progress;
    private long lastTime;
    private boolean started;

    private long mineTimerMs;
    private long instantTimerMs;
    private long switchTimerMs;
    private SwitchTxn switchTxn;
    private int invStartSelectedSlot;
    private int restoreSlot;
    private boolean restorePending;
    private boolean endSwitchPrepared;
    private long lastDebugMs;
    private String lastDebugKey;
    private boolean startPacket;
    private int switchFailCount;
    private long nextSwitchAttemptMs;
    private boolean switchSuppressed;
    private long scheduledRollbackAtMs;
    private long lastDoubleMineMs;

    @Override
    public void onActivate() {
        maxBreaksCount = 0;
        publicProgress = 0;
        targetPos = null;
        started = false;
        completed = false;
        progress = 0;
        lastTime = System.currentTimeMillis();
        switchTxn = SwitchTxn.None;
        invStartSelectedSlot = -1;
        restoreSlot = -1;
        restorePending = false;
        endSwitchPrepared = false;
        lastDebugMs = 0L;
        lastDebugKey = "";
        startPacket = false;
        switchFailCount = 0;
        nextSwitchAttemptMs = 0L;
        switchSuppressed = false;
        scheduledRollbackAtMs = 0L;
        lastDoubleMineMs = 0L;
        BOInvUtils.clearOwnedState(INV_OWNER);

        long now = System.currentTimeMillis();
        mineTimerMs = now - mineDelay.get();
        instantTimerMs = now - instantDelay.get();
        switchTimerMs = now - switchTime.get();
    }

    @Override
    public void onDeactivate() {
        rollbackSwitch();
        BOInvUtils.releaseOwner(INV_OWNER);
    }

    @EventHandler
    private void onStartBreakingBlock(StartBreakingBlockEvent event) {
        if (!BlockUtils.canBreak(event.blockPos)) return;

        event.cancel();
        onStart(event.blockPos);
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.world == null || mc.player == null) return;

        if (scheduledRollbackAtMs > 0L && System.currentTimeMillis() >= scheduledRollbackAtMs) {
            rollbackSwitch();
            scheduledRollbackAtMs = 0L;
        }

        if (targetPos == null) {
            publicProgress = 0;
            return;
        }

        if (packetSync.get() && started && !completed && !startPacket) {
            debugLog("packet-sync", "start packet missing, resend START");
            sendStart();
            return;
        }

        if (maxBreaksCount >= maxBreaks.get() * 10) {
            clearTarget();
            return;
        }

        if (farCancel.get() && Math.sqrt(mc.player.getEyePos().squaredDistanceTo(targetPos.toCenterPos())) > range.get()) {
            clearTarget();
            return;
        }

        double maxTicks = getMineTicks(getToolForSpeed(targetPos));
        double requiredTicks = maxTicks * mineDamage.get();
        publicProgress = (int) (MathHelper.clamp(progress / requiredTicks, 0, 1) * 100);

        if (endSwitch.get() && !endSwitchPrepared && progress >= requiredTicks * endSwitchProgress.get()) {
            trySwitchToBestTool();
            endSwitchPrepared = true;
        }

        if (progress >= requiredTicks && completed) {
            if (isAir(targetPos) || mc.world.getBlockState(targetPos).isReplaceable()) maxBreaksCount = 0;
            if (!isAir(targetPos) && !mc.world.getBlockState(targetPos).isReplaceable() && !(usingPause.get() && checkPause(onlyMain.get()))) maxBreaksCount++;
        }

        if (instantMine.get() && completed) {
            Color side = getColor(sideStartColor.get(), sideEndColor.get(), 1);
            Color line = getColor(lineStartColor.get(), lineEndColor.get(), 1);
            event.renderer.box(new Box(targetPos), side, line, shapeMode.get(), 0);

            if (!mc.world.isAir(targetPos) && !mc.world.getBlockState(targetPos).isReplaceable() && passedMs(instantTimerMs, getInstantIntervalMs())) {
                if (endSwitch.get()) trySwitchToBestTool();
                sendStop();
                instantTimerMs = System.currentTimeMillis();
            }
            return;
        }

        double delta = (System.currentTimeMillis() - lastTime) / 1000d;
        lastTime = System.currentTimeMillis();

        if (!started) {
            sendStart();
            return;
        }

        if (!checkGround.get() || mc.player.isOnGround()) progress += delta * 20;
        else progress += delta * 4;

        renderAnimation(event, mineDamage.get());

        if (progress >= requiredTicks) {
            sendStop();
            completed = true;
            if (!instantMine.get()) clearTarget();
        }
    }

    public void onStart(BlockPos pos) {
        if (mc.world == null || mc.player == null || pos == null) return;
        if (!BlockUtils.canBreak(pos)) return;
        if (strictSide.get() && SettingUtils.getPlaceOnDirection(pos) == null) {
            debugLog("strict-side", "skip start: no strict side for " + pos.toShortString());
            return;
        }
        if (!passedMs(mineTimerMs, mineDelay.get()) && pos.equals(targetPos)) return;

        if (scheduledRollbackAtMs > 0L && (switchTxn != SwitchTxn.None || restorePending)) {
            rollbackSwitch();
            scheduledRollbackAtMs = 0L;
        }

        if (targetPos != null && !targetPos.equals(pos)) {
            debugLog("retarget", "retarget from=" + targetPos.toShortString() + " to=" + pos.toShortString());
            rollbackSwitch();
        }

        mineTimerMs = System.currentTimeMillis();
        targetPos = pos;
        maxBreaksCount = 0;
        completed = false;
        started = false;
        startPacket = false;
        progress = 0;
        lastTime = System.currentTimeMillis();
        endSwitchPrepared = false;
        switchFailCount = 0;
        nextSwitchAttemptMs = 0L;
        switchSuppressed = false;
        scheduledRollbackAtMs = 0L;
        lastDoubleMineMs = 0L;
    }

    public void onAbort(BlockPos pos) {
        if (targetPos == null || pos == null) return;
        if (targetPos.equals(pos)) clearTarget();
    }

    public void onStop(BlockPos pos) {
        if (targetPos == null || pos == null) return;
        if (!targetPos.equals(pos)) return;

        if (!started) sendStart();
    }

    public BlockPos targetPos() {
        return targetPos;
    }

    public double getMineProgress() {
        if (targetPos == null) return 0;

        double maxTicks = getMineTicks(getToolForSpeed(targetPos)) * mineDamage.get();
        if (maxTicks <= 0) return 0;

        return MathHelper.clamp(progress / maxTicks, 0, 1);
    }

    @Override
    public String getInfoString() {
        if (targetPos == null) return null;
        return "[" + publicProgress + "%]";
    }

    private void sendStart() {
        if (targetPos == null) return;
        if (startSwitch.get() && !isHoldingBestTool(targetPos) && !switchSuppressed) {
            trySwitchToBestTool();
            if (!isHoldingBestTool(targetPos) || !isSwitchSettled()) {
                debugLog("switch-wait", "wait settle before START");
                return;
            }
        }

        Direction dir = getMineSide(targetPos);
        sendSequenced(id -> new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, targetPos, dir, id));

        if (doubleMine.get() && passedMs(lastDoubleMineMs, doubleMineDelay.get())) {
            sendDoubleMine(dir);
            lastDoubleMineMs = System.currentTimeMillis();
        }

        mc.player.swingHand(Hand.MAIN_HAND);
        started = true;
        progress = 0;
    }

    private void sendStop() {
        if (targetPos == null) return;
        if (usingPause.get() && checkPause(onlyMain.get())) return;

        if (endSwitch.get() && !isHoldingBestTool(targetPos) && !switchSuppressed) {
            trySwitchToBestTool();
            if (!isHoldingBestTool(targetPos) || !isSwitchSettled()) {
                debugLog("switch-wait", "wait settle before STOP");
                return;
            }
        }

        if (bypassGround.get() && !mc.player.isFallFlying() && !isAir(targetPos)) {
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.Full(
                mc.player.getX(),
                mc.player.getY() + 1.0e-9,
                mc.player.getZ(),
                mc.player.getYaw(),
                mc.player.getPitch(),
                true
            ));
            mc.player.onLanding();
        }

        Direction dir = getMineSide(targetPos);
        mc.player.swingHand(Hand.MAIN_HAND);
        sendSequenced(id -> new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, targetPos, dir, id));
        started = false;

        if (switchTxn != SwitchTxn.None) {
            if (autoSwitch.get() == AutoSwitchMode.Silent) {
                rollbackSwitch();
                scheduledRollbackAtMs = 0L;
            } else if (autoSwitch.get() == AutoSwitchMode.Delay) {
                scheduledRollbackAtMs = System.currentTimeMillis() + Math.max(0, switchTime.get());
            }
        }
    }

    private void sendDoubleMine(Direction dir) {
        if (targetPos == null) return;

        sendSequenced(id -> new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, targetPos, dir, id));
        sendSequenced(id -> new PlayerActionC2SPacket(PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK, targetPos, dir, id));
        debugLog("double-mine", "extra START+STOP sent");
    }

    private Direction getMineSide(BlockPos pos) {
        if (strictSide.get()) {
            Direction strict = SettingUtils.getPlaceOnDirection(pos);
            if (strict != null) return strict;
            debugLog("strict-side", "fallback side for " + pos.toShortString());
        }

        Direction dir = Direction.UP;
        if (mc.player == null) return dir;

        Vec3dDelta delta = Vec3dDelta.from(mc.player.getEyePos(), pos.toCenterPos());
        if (Math.abs(delta.x) >= Math.abs(delta.y) && Math.abs(delta.x) >= Math.abs(delta.z)) {
            return delta.x > 0 ? Direction.WEST : Direction.EAST;
        }
        if (Math.abs(delta.y) >= Math.abs(delta.x) && Math.abs(delta.y) >= Math.abs(delta.z)) {
            return delta.y > 0 ? Direction.DOWN : Direction.UP;
        }
        return delta.z > 0 ? Direction.NORTH : Direction.SOUTH;
    }

    private boolean isAir(BlockPos pos) {
        return mc.world == null || mc.world.isAir(pos);
    }

    private float getMineTicks(int slot) {
        if (targetPos == null || mc.world == null || mc.player == null) return 20;

        BlockState state = mc.world.getBlockState(targetPos);
        float hardness = state.getHardness(mc.world, targetPos);
        if (hardness < 0) return Float.MAX_VALUE;
        if (hardness == 0) return 1;

        ItemStack stack = slot == -1 ? ItemStack.EMPTY : mc.player.getInventory().getStack(slot);
        boolean canHarvest = stack.isSuitableFor(state);

        float speed = stack.getMiningSpeedMultiplier(state);
        int efficiency = EnchantmentUtils.getLevel(stack, Enchantments.EFFICIENCY);
        if (efficiency > 0 && speed > 1.0f) speed += efficiency * efficiency + 1;

        StatusEffectInstance haste = mc.player.getStatusEffect(StatusEffects.HASTE);
        if (haste != null) speed *= 1.0f + (haste.getAmplifier() + 1) * 0.2f;

        StatusEffectInstance fatigue = mc.player.getStatusEffect(StatusEffects.MINING_FATIGUE);
        if (fatigue != null) {
            speed *= switch (fatigue.getAmplifier()) {
                case 0 -> 0.3f;
                case 1 -> 0.09f;
                case 2 -> 0.0027f;
                default -> 0.00081f;
            };
        }

        float damage = speed / hardness / (canHarvest ? 30f : 100f);
        if (damage <= 0) return Float.MAX_VALUE;
        return 1f / damage;
    }

    private void renderAnimation(Render3DEvent event, double damage) {
        if (targetPos == null) return;

        double max = getMineTicks(getToolForSpeed(targetPos));
        double p = 1 - MathHelper.clamp(progress / (max * damage), 0, 1);
        p = Math.pow(p, animationExp.get());
        p = 1 - p;

        double size = p / 2;
        Box box = new Box(
            targetPos.getX() + 0.5 - size,
            targetPos.getY() + 0.5 - size,
            targetPos.getZ() + 0.5 - size,
            targetPos.getX() + 0.5 + size,
            targetPos.getY() + 0.5 + size,
            targetPos.getZ() + 0.5 + size
        );

        Color side = getColor(sideStartColor.get(), sideEndColor.get(), p);
        Color line = getColor(lineStartColor.get(), lineEndColor.get(), p);

        event.renderer.box(box, side, line, shapeMode.get(), 0);
    }

    private Color getColor(Color start, Color end, double progress) {
        return new Color(
            lerp(start.r, end.r, progress),
            lerp(start.g, end.g, progress),
            lerp(start.b, end.b, progress),
            lerp(start.a, end.a, progress)
        );
    }

    private int lerp(double start, double end, double progress) {
        return (int) Math.round(start + (end - start) * progress);
    }

    private int getToolForSpeed(BlockPos pos) {
        if (mc.player == null) return -1;

        int start = inventoryPickaxe.get() ? 9 : 0;
        int end = inventoryPickaxe.get() ? 35 : 8;

        int bestSlot = getBestToolInRange(pos, start, end, true);
        if (bestSlot != -1) return bestSlot;

        bestSlot = getBestToolInRange(pos, start, end, false);
        if (bestSlot != -1) return bestSlot;

        // Inventory mode can still mine with hotbar tools; do not stall timing on empty-hand math.
        int hotbarSlot = getBestToolInRange(pos, 0, 8, true);
        if (hotbarSlot != -1) return hotbarSlot;

        hotbarSlot = getBestToolInRange(pos, 0, 8, false);
        if (hotbarSlot != -1) return hotbarSlot;

        return mc.player.getInventory().selectedSlot;
    }

    private int getToolForSwitch(BlockPos pos) {
        if (inventoryPickaxe.get()) {
            int invPick = getBestToolInRange(pos, 9, 35, true);
            if (invPick != -1) return invPick;

            int hotbarPick = getBestToolInRange(pos, 0, 8, true);
            if (hotbarPick != -1) {
                debugLog("switch-slot", "inventory mode fallback: use hotbar tool slot=" + hotbarPick);
                return hotbarPick;
            }

            debugLog("switch-slot", "inventory mode: no suitable tool in slots 9-35 and hotbar 0-8");
            return -1;
        }

        int hotbarPick = getBestToolInRange(pos, 0, 8, true);
        if (hotbarPick == -1) debugLog("switch-slot", "hotbar mode: no suitable tool in slots 0-8");
        return hotbarPick;
    }

    private int getBestToolInRange(BlockPos pos, int start, int end, boolean requireSuitable) {
        if (mc.player == null || mc.world == null) return -1;

        int bestSlot = -1;
        float fastest = 0.0f;
        BlockState state = mc.world.getBlockState(pos);

        for (int i = start; i <= end; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isEmpty()) continue;
            boolean suitable = stack.isSuitableFor(state);
            if (requireSuitable && !suitable) continue;

            float efficiency = EnchantmentUtils.getLevel(stack, Enchantments.EFFICIENCY);
            float destroySpeed = stack.getMiningSpeedMultiplier(state);
            if (!suitable && destroySpeed <= 1.0f) continue;

            float speed = destroySpeed + efficiency + (suitable ? 2.0f : 0.0f);
            if (speed > fastest) {
                fastest = speed;
                bestSlot = i;
            }
        }

        return bestSlot;
    }

    public boolean checkPause(boolean onlyMain) {
        if (mc.player == null) return false;
        return mc.options.useKey.isPressed() && (!onlyMain || mc.player.getActiveHand() == Hand.MAIN_HAND);
    }

    private void clearTarget() {
        if (switchTxn != SwitchTxn.None || restorePending) rollbackSwitch();
        maxBreaksCount = 0;
        publicProgress = 0;
        targetPos = null;
        started = false;
        startPacket = false;
        completed = false;
        progress = 0;
        endSwitchPrepared = false;
        switchFailCount = 0;
        nextSwitchAttemptMs = 0L;
        switchSuppressed = false;
        scheduledRollbackAtMs = 0L;
    }

    @EventHandler
    private void onPacketSend(PacketEvent.Send event) {
        if (!(event.packet instanceof PlayerActionC2SPacket packet)) return;
        if (targetPos == null) return;
        if (!packet.getPos().equals(targetPos)) return;

        if (packet.getAction() == PlayerActionC2SPacket.Action.START_DESTROY_BLOCK) {
            startPacket = true;
            debugLog("packet-sync", "ack START " + targetPos.toShortString());
        } else if (packet.getAction() == PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK) {
            // Ignore early STOP packets from double-mine while active mining has not finished.
            if (started && !completed) {
                debugLog("packet-sync", "ignore mid-mine STOP " + targetPos.toShortString());
                return;
            }
            startPacket = false;
            debugLog("packet-sync", "ack STOP " + targetPos.toShortString());
        }
    }

    private boolean passedMs(long since, long ms) {
        return System.currentTimeMillis() - since >= ms;
    }

    private long getInstantIntervalMs() {
        int pps = instantPacketsPerSecond.get();
        if (pps <= 0) return instantDelay.get();
        return Math.max(1, 1000L / pps);
    }

    private void trySwitchToBestTool() {
        if (mc.player == null || targetPos == null) return;

        if (System.currentTimeMillis() < nextSwitchAttemptMs) return;
        if (switchSuppressed) return;

        if (inventoryPickaxe.get()) {
            if (switchTxn == SwitchTxn.Pick) {
                // If user changed away from the picked slot, allow a fresh pickSwitch instead of stalling forever.
                if (isHoldingBestTool(targetPos)) return;

                debugLog("switch-pick", "stale pick txn detected, resetting");
                BOInvUtils.clearOwnedState(INV_OWNER);
                switchTxn = SwitchTxn.None;
                invStartSelectedSlot = -1;
            }

            if (BOInvUtils.isOwnedByOther(INV_OWNER)) {
                debugLog("switch-owner", "skip switch: " + BOInvUtils.explainOwnerBlock(INV_OWNER));
                onSwitchFailed("owner-busy");
                return;
            }
        }

        int bestSlot = getToolForSwitch(targetPos);
        if (bestSlot == -1) {
            debugLog("switch-slot", "no valid tool for switch. mode=" + (inventoryPickaxe.get() ? "inv" : "hotbar"));
            onSwitchFailed("no-slot");
            return;
        }

        boolean useInventoryTxn = inventoryPickaxe.get() && bestSlot >= 9;

        if (useInventoryTxn) {
            invStartSelectedSlot = mc.player.getInventory().selectedSlot;
            if (!BOInvUtils.invSwitch(INV_OWNER, bestSlot)) {
                debugLog("switch-inv", "invSwitch failed slot=" + bestSlot + " ownerState=" + BOInvUtils.getDebugState());
                invStartSelectedSlot = -1;
                onSwitchFailed("inv-fail");
                return;
            }

            switchTxn = SwitchTxn.Pick;
            debugLog("switch-inv", "invSwitch ok slot=" + bestSlot + " selected=" + invStartSelectedSlot);
            onSwitchSuccess();
        } else {
            int selectedSlot = mc.player.getInventory().selectedSlot;
            ItemStack selectedStack = mc.player.getInventory().getStack(mc.player.getInventory().selectedSlot);
            BlockState state = mc.world.getBlockState(targetPos);
            if (!selectedStack.isEmpty() && (selectedStack.isSuitableFor(state) || selectedStack.getMiningSpeedMultiplier(state) > 1.0f)) {
                debugLog("switch-hotbar", "skip switch: already holding suitable tool at slot=" + mc.player.getInventory().selectedSlot);
                return;
            }
            if (bestSlot == selectedSlot) return;
            if (!restorePending) {
                restoreSlot = selectedSlot;
                restorePending = true;
            }
            selectHotbarSlot(bestSlot);
            switchTxn = SwitchTxn.Hotbar;
            debugLog("switch-hotbar", "switch to hotbar slot=" + bestSlot + " restore=" + restoreSlot);
            onSwitchSuccess();
        }

        switchTimerMs = System.currentTimeMillis();
    }

    private void rollbackSwitch() {
        if (switchTxn == SwitchTxn.None) {
            if (restorePending) {
                debugLog("rollback", "clear dangling restore state");
            }
            invStartSelectedSlot = -1;
            restoreSlot = -1;
            restorePending = false;
            BOInvUtils.releaseOwner(INV_OWNER);
            return;
        }

        switch (switchTxn) {
            case Hotbar -> {
                if (restorePending) {
                    selectHotbarSlot(restoreSlot);
                    debugLog("rollback-hotbar", "restore to slot=" + restoreSlot);
                }
            }
            case Pick -> {
                BOInvUtils.swapBack(INV_OWNER);
                debugLog("rollback-inv", "inv swapBack");
            }
            default -> {
                return;
            }
        }

        switchTxn = SwitchTxn.None;
        invStartSelectedSlot = -1;
        restoreSlot = -1;
        restorePending = false;
        BOInvUtils.releaseOwner(INV_OWNER);
    }

    private void selectHotbarSlot(int slot) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;
        if (slot < 0 || slot > 8) return;
        if (mc.player.getInventory().selectedSlot == slot) return;

        mc.player.getInventory().selectedSlot = slot;
        sendPacket(new UpdateSelectedSlotC2SPacket(slot));
    }


    private boolean isHoldingBestTool(BlockPos pos) {
        if (mc.player == null || mc.world == null || pos == null) return false;
        ItemStack stack = mc.player.getMainHandStack();
        if (stack.isEmpty()) return false;

        BlockState state = mc.world.getBlockState(pos);
        return stack.isSuitableFor(state) || stack.getMiningSpeedMultiplier(state) > 1.0f;
    }

    private boolean isSwitchSettled() {
        return passedMs(switchTimerMs, switchSettleMs.get());
    }

    private void onSwitchSuccess() {
        switchFailCount = 0;
        nextSwitchAttemptMs = 0L;
        switchSuppressed = false;
    }

    private void onSwitchFailed(String reason) {
        switchFailCount++;
        nextSwitchAttemptMs = System.currentTimeMillis() + Math.max(0, switchRetryDelay.get());

        if (switchFailCount >= switchFailLimit.get()) {
            switchSuppressed = true;
            debugLog("switch-fail", "suppressed after " + switchFailCount + " failures, reason=" + reason);
        } else {
            debugLog("switch-fail", "count=" + switchFailCount + "/" + switchFailLimit.get() + ", reason=" + reason);
        }
    }

    private void debugLog(String key, String message) {
        if (!debugLogs.get()) return;

        long now = System.currentTimeMillis();
        if (key.equals(lastDebugKey) && now - lastDebugMs < 150) return;

        lastDebugKey = key;
        lastDebugMs = now;
        debug("[AutoMine] " + key + " | " + message + " | txn=" + switchTxn + " target=" + (targetPos == null ? "null" : targetPos.toShortString()));
    }

    private enum SwitchTxn {
        None,
        Hotbar,
        Pick
    }

    public enum AutoSwitchMode {
        None,
        Silent,
        Delay
    }

    private record Vec3dDelta(double x, double y, double z) {
        static Vec3dDelta from(net.minecraft.util.math.Vec3d from, net.minecraft.util.math.Vec3d to) {
            return new Vec3dDelta(from.x - to.x, from.y - to.y, from.z - to.z);
        }
    }
}
