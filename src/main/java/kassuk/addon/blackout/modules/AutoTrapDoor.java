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
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.thrown.ExperienceBottleEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.s2c.play.BlockBreakingProgressS2CPacket;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockBox;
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

    private final Setting<SwitchMode> switchMode = sgGeneral.add(new EnumSetting.Builder<SwitchMode>()
        .name("Switch Mode")
        .description("How trapdoors are selected before placing.")
        .defaultValue(SwitchMode.Silent)
        .build()
    );
    private final Setting<Integer> delayMs = sgGeneral.add(new IntSetting.Builder()
        .name("Delay")
        .description("Delay between place/toggle cycles in milliseconds.")
        .defaultValue(100)
        .range(0, 500)
        .sliderRange(0, 500)
        .build()
    );
    private final Setting<Integer> toggleSpeedMs = sgGeneral.add(new IntSetting.Builder()
        .name("Toggle Speed")
        .description("How long to wait before closing after opening.")
        .defaultValue(75)
        .range(0, 500)
        .sliderRange(0, 500)
        .build()
    );
    private final Setting<Integer> crawlDelayMs = sgGeneral.add(new IntSetting.Builder()
        .name("Crawl Delay")
        .description("Delay after opening upper trapdoor before placing lower trapdoor.")
        .defaultValue(140)
        .range(0, 1000)
        .sliderRange(0, 500)
        .build()
    );
    private final Setting<Boolean> fastLowerToggle = sgGeneral.add(new BoolSetting.Builder()
        .name("Fast Lower Toggle")
        .description("Use a faster open-close delay for the original lower layer trapdoor.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Integer> lowerToggleSpeedMs = sgGeneral.add(new IntSetting.Builder()
        .name("Lower Toggle Speed")
        .description("Open-close delay for lower layer fast toggle.")
        .defaultValue(40)
        .range(0, 500)
        .sliderRange(0, 200)
        .visible(fastLowerToggle::get)
        .build()
    );
    private final Setting<Double> targetRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("Target Range")
        .description("Maximum target range.")
        .defaultValue(5.0)
        .range(0.0, 12.0)
        .sliderRange(0.0, 10.0)
        .build()
    );
    private final Setting<Double> placeRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("Place Range")
        .description("Max distance to place/toggle trapdoors.")
        .defaultValue(4.5)
        .range(0.0, 6.0)
        .sliderRange(0.0, 6.0)
        .build()
    );
    private final Setting<Double> clickHeight = sgGeneral.add(new DoubleSetting.Builder()
        .name("Click Height")
        .description("Y click position inside the block (0-1). Upper fifth is around 0.8-1.0.")
        .defaultValue(0.82)
        .range(0.0, 1.0)
        .sliderRange(0.6, 0.98)
        .build()
    );
    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
        .name("Rotate")
        .description("Rotates before placing and interacting.")
        .defaultValue(true)
        .build()
    );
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
    private final Setting<Boolean> cnDebug = sgGeneral.add(new BoolSetting.Builder()
        .name("中文Debug")
        .description("在聊天栏输出自动活板门调试信息。")
        .defaultValue(false)
        .build()
    );
    private final Setting<Integer> debugDelayMs = sgGeneral.add(new IntSetting.Builder()
        .name("Debug间隔")
        .description("两条调试消息之间的最小间隔。")
        .defaultValue(350)
        .range(0, 3000)
        .sliderRange(0, 1500)
        .visible(cnDebug::get)
        .build()
    );
    private final Setting<Boolean> mineRebuild = sgGeneral.add(new BoolSetting.Builder()
        .name("Mine Rebuild")
        .description("Rebuild lower trapdoor when enemies are about to mine it.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Integer> mineProgressThreshold = sgGeneral.add(new IntSetting.Builder()
        .name("Mine Progress")
        .description("Arm rebuild when enemy mining progress reaches this stage (0-9).")
        .defaultValue(8)
        .range(0, 9)
        .sliderRange(0, 9)
        .visible(mineRebuild::get)
        .build()
    );
    private final Setting<Integer> mineProgressMemoryMs = sgGeneral.add(new IntSetting.Builder()
        .name("Mine Memory")
        .description("How long to remember observed mining progress.")
        .defaultValue(1200)
        .range(100, 5000)
        .sliderRange(300, 3000)
        .visible(mineRebuild::get)
        .build()
    );

    private long lastActionMs;
    private boolean waitingClose;
    private long closeAtMs;
    private BlockPos pendingClosePos;
    private long lastDebugMs;
    private boolean upperPrimed;
    private BlockPos lastBasePos;
    private long upperOpenedAtMs;
    private boolean lowerRebuildArmed;
    private BlockPos lastMinePos;
    private int lastMineProgress;
    private long lastMineSeenAtMs;
    private final TimerList<BlockPos> placed = new TimerList<>();

    @Override
    public void onActivate() {
        resetState();
    }

    @Override
    public void onDeactivate() {
        resetState();
    }

    private void resetState() {
        lastActionMs = 0;
        waitingClose = false;
        closeAtMs = 0;
        pendingClosePos = null;
        lastDebugMs = 0;
        upperPrimed = false;
        lastBasePos = null;
        upperOpenedAtMs = -1;
        lowerRebuildArmed = false;
        lastMinePos = null;
        lastMineProgress = -1;
        lastMineSeenAtMs = 0;
        placed.clear();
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

        placed.update();

        long now = System.currentTimeMillis();
        if (waitingClose) {
            if (pendingClosePos != null && now >= closeAtMs) {
                if (toggleTrapdoor(pendingClosePos, false)) {
                    lastActionMs = now;
                    debugCN(now, "已自动关闭活板门: " + pendingClosePos);
                }
                pendingClosePos = null;
                waitingClose = false;
            }
            return;
        }

        if (pauseEat.get() && mc.player.isUsingItem()) return;
        if (now - lastActionMs < delayMs.get()) return;

        PlayerEntity target = getClosestTarget();
        if (target == null) {
            debugCN(now, "未找到目标，等待中...");
            if (autoDisable.get()) toggle();
            return;
        }

        Hand hand = getTrapdoorHand();
        FindItemResult hotbar = findTrapdoorHotbar();
        FindItemResult inventory = findTrapdoorInventory();
        if (!canUseTrapdoor(hand, hotbar, inventory)) {
            debugCN(now, "未找到可用活板门(主手/副手/背包)，本tick不执行选面与放置");
            return;
        }

        BlockPos headBasePos = resolveStrictHeadBasePos(target, now);
        if (lastBasePos == null || !lastBasePos.equals(headBasePos)) {
            upperPrimed = false;
            lastBasePos = headBasePos;
            lowerRebuildArmed = false;
        }

        if (!tryAtBase(headBasePos, target, now, hand, hotbar, inventory)) {
            debugCN(now, "目标头部位置未成功执行放置/开关");
        }
    }

    private boolean tryAtBase(BlockPos basePos, PlayerEntity target, long now, Hand hand, FindItemResult hotbar, FindItemResult inventory) {
        BlockPos headPos = basePos;
        BlockPos upperPos = basePos.up();
        if (upperPos.getY() >= 320) return false;

        boolean hasUpper = isTrapdoor(upperPos);
        boolean hasHead = isTrapdoor(headPos);
        debugCN(now, "存在检查: 头层=" + hasHead + " 二层=" + hasUpper + " 头层位=" + headPos + " 二层位=" + upperPos);

        if (hasHead && isLowerNearBreak(headPos, now)) {
            lowerRebuildArmed = true;
            debugCN(now, "检测到敌人即将挖掉头层活板门，已准备重放");
        }

        // 二层先压趴：先保证二层存在。
        if (!hasUpper) {
            upperPrimed = false;
            upperOpenedAtMs = -1;
            if (placeTrapdoorAt(upperPos, target, now, "二层", hand, hotbar, inventory)) {
                lastActionMs = now;
                return true;
            }
            return false;
        }

        // 一层补位：一层不存在时先开关二层压趴，再尝试补一层。
        if (!hasHead) {
            if (upperPrimed && !isTrapdoorOpen(upperPos)) {
                upperPrimed = false;
                upperOpenedAtMs = -1;
            }

            if (!upperPrimed) {
                if (openUpperForCrawl(upperPos, now, "二层")) {
                    upperPrimed = true;
                    upperOpenedAtMs = now;
                    lastActionMs = now;
                    return true;
                }
                return false;
            }

            if (!lowerRebuildArmed && upperOpenedAtMs > 0 && now - upperOpenedAtMs < crawlDelayMs.get()) {
                debugCN(now, "等待趴下延迟: " + (crawlDelayMs.get() - (now - upperOpenedAtMs)) + "ms");
                return false;
            }

            if (placeTrapdoorAt(headPos, target, now, "头层", hand, hotbar, inventory)) {
                upperPrimed = false;
                upperOpenedAtMs = -1;
                lowerRebuildArmed = false;
                lastActionMs = now;
                return true;
            }

            if (openUpperForCrawl(upperPos, now, "二层")) {
                upperOpenedAtMs = now;
                lastActionMs = now;
                return true;
            }
            return false;
        }

        // 一层快开关。
        int headToggleDelay = fastLowerToggle.get() ? lowerToggleSpeedMs.get() : toggleSpeedMs.get();
        if (pulseTrapdoor(headPos, now, "头层", headToggleDelay)) {
            upperPrimed = false;
            lastActionMs = now;
            return true;
        }

        return false;
    }

    private boolean isLowerNearBreak(BlockPos headPos, long now) {
        if (!mineRebuild.get()) return false;
        if (lastMinePos == null || !lastMinePos.equals(headPos)) return false;
        if (now - lastMineSeenAtMs > mineProgressMemoryMs.get()) return false;
        return lastMineProgress >= mineProgressThreshold.get();
    }

    private boolean openUpperForCrawl(BlockPos pos, long now, String layerName) {
        if (!isTrapdoor(pos)) {
            debugCN(now, layerName + "打开失败: 该位置不是活板门 @ " + pos);
            return false;
        }

        if (isTrapdoorOpen(pos)) {
            debugCN(now, layerName + "已保持开启(不自动关闭): " + pos);
            return true;
        }

        boolean opened = toggleTrapdoor(pos, true);
        if (opened) {
            debugCN(now, layerName + "已打开并保持开启: " + pos);
        } else {
            debugCN(now, layerName + "打开失败: " + pos);
        }
        return opened;
    }

    private BlockPos resolveStrictHeadBasePos(PlayerEntity target, long now) {
        // Lock to the exact target block column to avoid 107->108 drift.
        BlockPos center = target.getBlockPos();

        debugCN(now, "强制头顶中心: " + center);
        return center;
    }

    private boolean placeTrapdoorAt(BlockPos trapdoorPos, PlayerEntity target, long now, String layerName, Hand hand, FindItemResult hotbar, FindItemResult inventory) {
        String skipReason = getSkipReason(trapdoorPos);
        if (skipReason != null) {
            debugCN(now, layerName + "跳过放置: " + skipReason + " @ " + trapdoorPos);
            return false;
        }

        PlaceData placeData = getDirectionalPlaceData(trapdoorPos, target);
        if (!placeData.valid()) {
            debugCN(now, layerName + "放置失败: 同一位置四方向均无可用面 @ " + trapdoorPos);
            return false;
        }

        if (!canUseTrapdoor(hand, hotbar, inventory)) {
            debugCN(now, layerName + "未找到可用活板门(主手/副手/背包)");
            return false;
        }

        boolean rotated = !rotate.get() || !SettingUtils.shouldRotate(RotationType.BlockPlace)
            || Managers.ROTATION.start(placeData.pos().offset(placeData.dir()), priority, RotationType.BlockPlace, Objects.hash(name + "-place"));
        if (!rotated) {
            debugCN(now, layerName + "旋转失败，取消本次放置");
            return false;
        }

        boolean switched = hand != null || doSwitch(hotbar, inventory);
        if (!switched) {
            if (SettingUtils.shouldRotate(RotationType.BlockPlace)) Managers.ROTATION.end(Objects.hash(name + "-place"));
            debugCN(now, layerName + "切槽失败，取消本次放置");
            return false;
        }

        Hand placeHand = hand == null ? Hand.MAIN_HAND : hand;
        // Click near the upper third of the target block instead of exact center.
        Vec3d hitVec = new Vec3d(
            placeData.pos().getX() + 0.5 + placeData.dir().getVector().getX() * 0.35,
            placeData.pos().getY() + clickHeight.get(),
            placeData.pos().getZ() + 0.5 + placeData.dir().getVector().getZ() * 0.35
        );
        placeBlock(placeHand, hitVec, placeData.dir(), placeData.pos());
        placed.add(trapdoorPos, 1);

        if (SettingUtils.shouldRotate(RotationType.BlockPlace)) Managers.ROTATION.end(Objects.hash(name + "-place"));
        if (hand == null) swapBack();

        debugCN(now, layerName + "已发送放置包: " + trapdoorPos);
        if (!isTrapdoor(trapdoorPos)) {
            debugCN(now, layerName + "放置包已发送，但方块未出现(可能被服务端/实体阻止)");
        }

        return true;
    }

    private PlaceData getDirectionalPlaceData(BlockPos pos, PlayerEntity target) {
        // Trapdoors must be placed from horizontal faces; try all four sides on the same block.
        for (Direction direction : getDirectionPriority(pos, target)) {
            PlaceData sideData = SettingUtils.getPlaceDataANDDir(pos, d -> d == direction);
            if (sideData.valid()) return sideData;

            PlaceData sideOrData = SettingUtils.getPlaceDataAND(pos, d -> d == direction, placed::contains);
            if (sideOrData.valid()) return sideOrData;
        }

        return SettingUtils.getPlaceDataOR(pos, placed::contains);
    }

    private List<Direction> getDirectionPriority(BlockPos pos, PlayerEntity target) {
        Box box = target.getBoundingBox();

        List<DirectionScore> scored = new ArrayList<>();
        scored.add(new DirectionScore(Direction.EAST, Math.abs((pos.getX() + 1.0) - box.maxX)));
        scored.add(new DirectionScore(Direction.WEST, Math.abs(box.minX - pos.getX())));
        scored.add(new DirectionScore(Direction.SOUTH, Math.abs((pos.getZ() + 1.0) - box.maxZ)));
        scored.add(new DirectionScore(Direction.NORTH, Math.abs(box.minZ - pos.getZ())));
        scored.sort(Comparator.comparingDouble(DirectionScore::score));

        List<Direction> dirs = new ArrayList<>();
        for (DirectionScore score : scored) dirs.add(score.direction());
        return dirs;
    }

    private record DirectionScore(Direction direction, double score) {
    }

    private boolean pulseTrapdoor(BlockPos pos, long now, String layerName, int closeDelayMs) {
        if (!isTrapdoor(pos)) {
            debugCN(now, layerName + "开关失败: 该位置不是活板门 @ " + pos);
            return false;
        }

        if (isTrapdoorOpen(pos)) {
            boolean closed = toggleTrapdoor(pos, false);
            if (closed) debugCN(now, layerName + "已执行关闭: " + pos);
            return closed;
        }

        boolean opened = toggleTrapdoor(pos, true);
        if (!opened) {
            debugCN(now, layerName + "打开失败: " + pos);
            return false;
        }

        waitingClose = true;
        pendingClosePos = pos;
        closeAtMs = now + closeDelayMs;
        debugCN(now, layerName + "已打开，等待" + closeDelayMs + "ms后关闭: " + pos);
        return true;
    }

    private void debugCN(long now, String msg) {
        if (!cnDebug.get()) return;
        if (debugDelayMs.get() > 0 && now - lastDebugMs < debugDelayMs.get()) return;
        lastDebugMs = now;
        sendBOInfo("[调试] " + msg);
    }


    private PlayerEntity getClosestTarget() {
        PlayerEntity best = null;
        double bestDist = Double.MAX_VALUE;

        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player == mc.player || player.isSpectator() || player.getHealth() <= 0 || Friends.get().isFriend(player)) continue;

            double dist = mc.player.squaredDistanceTo(player);
            double max = targetRange.get() * targetRange.get();
            if (dist > max || dist >= bestDist) continue;

            best = player;
            bestDist = dist;
        }

        return best;
    }


    private boolean isTrapdoor(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        return state.getBlock() instanceof TrapdoorBlock;
    }

    private boolean isTrapdoorOpen(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        if (!(state.getBlock() instanceof TrapdoorBlock) || !state.contains(Properties.OPEN)) return false;
        return state.get(Properties.OPEN);
    }

    private boolean toggleTrapdoor(BlockPos pos, boolean desiredOpen) {
        BlockState state = mc.world.getBlockState(pos);
        if (!(state.getBlock() instanceof TrapdoorBlock) || !state.contains(Properties.OPEN)) return false;

        boolean open = state.get(Properties.OPEN);
        if (open == desiredOpen) return false;
        if (placeRange.get() > 0 && mc.player.getEyePos().distanceTo(pos.toCenterPos()) > placeRange.get()) return false;

        boolean rotated = !rotate.get() || !SettingUtils.shouldRotate(RotationType.Interact)
            || Managers.ROTATION.start(pos, priority, RotationType.Interact, Objects.hash(name + "-interact"));
        if (!rotated) return false;

        Direction side = SettingUtils.getPlaceOnDirection(pos);
        interactBlock(Hand.MAIN_HAND, pos.toCenterPos(), side == null ? Direction.UP : side, pos);

        if (SettingUtils.shouldRotate(RotationType.Interact)) Managers.ROTATION.end(Objects.hash(name + "-interact"));
        return true;
    }

    private String getSkipReason(BlockPos pos) {
        if (!replaceable(pos)) return "目标位置不可替换";
        if (placeRange.get() > 0 && mc.player.getEyePos().distanceTo(pos.toCenterPos()) > placeRange.get()) return "超出放置距离";
        return null;
    }


    private boolean canUseTrapdoor(Hand hand, FindItemResult hotbar, FindItemResult inventory) {
        if (hand != null) return true;
        return switch (switchMode.get()) {
            case Disabled -> false;
            case Normal, Silent -> hotbar.found();
            case PickSilent, InvSwitch -> inventory.found();
        };
    }

    private Hand getTrapdoorHand() {
        return isTrapdoorItem(Managers.HOLDING.getStack()) ? Hand.MAIN_HAND : isTrapdoorItem(mc.player.getOffHandStack()) ? Hand.OFF_HAND : null;
    }

    private FindItemResult findTrapdoorHotbar() {
        return InvUtils.findInHotbar(this::isTrapdoorItem);
    }

    private FindItemResult findTrapdoorInventory() {
        return InvUtils.find(this::isTrapdoorItem);
    }

    private boolean isTrapdoorItem(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem blockItem)) return false;
        Block block = blockItem.getBlock();
        return block instanceof TrapdoorBlock;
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

}
