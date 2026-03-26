package kassuk.addon.blackout.modules;

import kassuk.addon.blackout.BlackOut;
import kassuk.addon.blackout.BlackOutModule;
import kassuk.addon.blackout.enums.RotationType;
import kassuk.addon.blackout.managers.Managers;
import kassuk.addon.blackout.utils.BOInvUtils;
import kassuk.addon.blackout.utils.PlaceData;
import kassuk.addon.blackout.utils.SettingUtils;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import it.unimi.dsi.fastutil.ints.Int2ObjectArrayMap;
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
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static kassuk.addon.blackout.utils.OLEPOSSUtils.replaceable;

/**
 * Basic AutoRegear port for BlackOut.
 */
public class AutoRegear extends BlackOutModule {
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
    private final Setting<Integer> takeSpeed = sgGeneral.add(new IntSetting.Builder()
        .name("Take Speed")
        .description("Max quick-move actions per tick.")
        .defaultValue(27)
        .range(1, 27)
        .sliderRange(1, 27)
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

    @Override
    public void onActivate() {
        opened.clear();
        placedPos = null;
        openingPos = null;
        lastPlaceMs = 0;
        lastOpenMs = 0;
        disableStartMs = System.currentTimeMillis();
        wasOpen = false;
    }

    @Override
    public void onDeactivate() {
        opened.clear();
        placedPos = null;
        openingPos = null;
        wasOpen = false;
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;

        if (smart.get()) updateNeed();

        opened.removeIf(pos -> !(mc.world.getBlockState(pos).getBlock() instanceof net.minecraft.block.ShulkerBoxBlock));

        if (handleOpenShulkerScreen()) return;

        if (open.get() && tryOpenNearby()) {
            disableStartMs = System.currentTimeMillis();
            return;
        }

        if (place.get() && shouldPlaceNow()) {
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
            return false;
        }

        wasOpen = true;
        if (openingPos != null) opened.add(openingPos);

        if (!take.get()) return true;

        boolean movedAny = false;
        int moved = 0;
        for (Slot slot : shulker.slots) {
            if (moved >= takeSpeed.get()) break;
            if (slot.id >= 27 || slot.getStack().isEmpty()) continue;
            if (smart.get() && !needSteal(slot.getStack())) continue;

            quickMove(shulker, slot.id);
            movedAny = true;
            moved++;
        }

        if (!movedAny) {
            mc.player.closeHandledScreen();
            wasOpen = false;
            disableStartMs = System.currentTimeMillis();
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

        if (target == null) return false;

        Direction dir = getInteractDirection(target);

        boolean rotated = !rotate.get() || Managers.ROTATION.start(target, priority - 0.1, RotationType.Interact, Objects.hash(name + "-open"));
        if (!rotated) return false;

        openingPos = target;
        interactBlock(Hand.MAIN_HAND, getInteractHitVec(target, dir), dir, target);
        lastOpenMs = System.currentTimeMillis();

        if (rotate.get()) Managers.ROTATION.end(Objects.hash(name + "-open"));
        return true;
    }

    private boolean tryPlaceShulker() {
        FindItemResult result = findShulker();
        if (!result.found()) return false;

        PlaceData data = findPlacePos();
        if (data == null || !data.valid()) return false;

        Hand hand = isHoldingShulker() ? Hand.MAIN_HAND : isOffhandShulker() ? Hand.OFF_HAND : null;
        boolean switched = hand != null;

        if (!switched) {
            switched = switch (switchMode.get()) {
                case Disabled -> false;
                case Silent, Normal -> {
                    InvUtils.swap(result.slot(), true);
                    yield true;
                }
                case PickSilent -> BOInvUtils.pickSwitch(result.slot());
                case InvSwitch -> BOInvUtils.invSwitch(result.slot());
            };
        }

        if (!switched) return false;

        Hand useHand = hand != null ? hand : Hand.MAIN_HAND;
        boolean rotated = !rotate.get() || Managers.ROTATION.start(data.pos(), priority, RotationType.BlockPlace, Objects.hash(name + "-place"));
        if (!rotated) return false;

        placeBlock(useHand, data.pos().toCenterPos(), data.dir(), data.pos());
        placedPos = data.pos();
        openingPos = data.pos();
        lastPlaceMs = System.currentTimeMillis();

        if (rotate.get()) Managers.ROTATION.end(Objects.hash(name + "-place"));
        if (hand == null) {
            switch (switchMode.get()) {
                case Silent -> InvUtils.swapBack();
                case PickSilent -> BOInvUtils.pickSwapBack();
                case InvSwitch -> BOInvUtils.swapBack();
                default -> {
                }
            }
        }

        return true;
    }

    private FindItemResult findShulker() {
        return switch (switchMode.get()) {
            case Silent, Normal, Disabled -> InvUtils.findInHotbar(this::isShulkerBoxItem);
            case PickSilent, InvSwitch -> InvUtils.find(this::isShulkerBoxItem);
        };
    }

    private boolean isHoldingShulker() {
        return isShulkerBoxItem(Managers.HOLDING.getStack());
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
        double bestDist = Double.MAX_VALUE;

        BlockPos eye = BlockPos.ofFloored(mc.player.getEyePos());
        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    BlockPos pos = eye.add(x, y, z);
                    if (!replaceable(pos)) continue;

                    double dist = mc.player.getPos().distanceTo(pos.toCenterPos());
                    if (dist < minRange.get() || dist > range.get()) continue;

                    PlaceData data = SettingUtils.getPlaceData(pos);
                    if (!data.valid()) continue;
                    if (!hasAnyOpenSide(pos)) continue;

                    if (dist < bestDist) {
                        best = data;
                        bestDist = dist;
                    }
                }
            }
        }

        return best;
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

    private void quickMove(ScreenHandler handler, int slotId) {
        if (!packetTake.get()) {
            mc.interactionManager.clickSlot(handler.syncId, slotId, 0, SlotActionType.QUICK_MOVE, mc.player);
            return;
        }

        Int2ObjectArrayMap<ItemStack> changed = new Int2ObjectArrayMap<>();
        changed.put(slotId, handler.getSlot(slotId).getStack().copy());
        sendPacket(new ClickSlotC2SPacket(
            handler.syncId,
            handler.getRevision(),
            PlayerInventory.MAIN_SIZE,
            slotId,
            SlotActionType.QUICK_MOVE,
            ItemStack.EMPTY,
            changed
        ));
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
        need[3] = gapple.get() - countItem(Items.ENCHANTED_GOLDEN_APPLE);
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

    private boolean needSteal(ItemStack stack) {
        Item item = stack.getItem();

        if (item == Items.END_CRYSTAL && need[0] > 0) return dec(0, stack.getCount());
        if (item == Items.EXPERIENCE_BOTTLE && need[1] > 0) return dec(1, stack.getCount());
        if (item == Items.TOTEM_OF_UNDYING && need[2] > 0) return dec(2, stack.getCount());
        if (item == Items.ENCHANTED_GOLDEN_APPLE && need[3] > 0) return dec(3, stack.getCount());
        if (item == Blocks.OBSIDIAN.asItem() && need[4] > 0) return dec(4, stack.getCount());
        if (item == Blocks.COBWEB.asItem() && need[5] > 0) return dec(5, stack.getCount());
        if (item == Blocks.GLOWSTONE.asItem() && need[6] > 0) return dec(6, stack.getCount());
        if (item == Blocks.RESPAWN_ANCHOR.asItem() && need[7] > 0) return dec(7, stack.getCount());
        if (item == Items.ENDER_PEARL && need[8] > 0) return dec(8, stack.getCount());
        if (item instanceof BlockItem bi && bi.getBlock() == Blocks.PISTON && need[9] > 0) return dec(9, stack.getCount());
        if (item instanceof BlockItem bi && bi.getBlock() == Blocks.STICKY_PISTON && need[9] > 0) return dec(9, stack.getCount());
        if (item == Blocks.REDSTONE_BLOCK.asItem() && need[10] > 0) return dec(10, stack.getCount());
        if (item instanceof BlockItem bi && bi.getBlock() instanceof BedBlock && need[11] > 0) return dec(11, stack.getCount());

        if (item == Items.SPLASH_POTION) {
            PotionContentsComponent comp = stack.getOrDefault(DataComponentTypes.POTION_CONTENTS, PotionContentsComponent.DEFAULT);
            for (StatusEffectInstance effect : comp.getEffects()) {
                if (effect.getEffectType() == StatusEffects.SPEED && need[12] > 0) return dec(12, stack.getCount());
                if (effect.getEffectType() == StatusEffects.RESISTANCE && need[13] > 0) return dec(13, stack.getCount());
                if (effect.getEffectType() == StatusEffects.STRENGTH && need[14] > 0) return dec(14, stack.getCount());
            }
        }

        return false;
    }

    private boolean dec(int index, int value) {
        need[index] -= value;
        return true;
    }

    public enum SwitchMode {
        Disabled,
        Normal,
        Silent,
        PickSilent,
        InvSwitch
    }
}

