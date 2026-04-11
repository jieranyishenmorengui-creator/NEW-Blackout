package kassuk.addon.blackout.modules;

import kassuk.addon.blackout.BlackOut;
import kassuk.addon.blackout.BlackOutModule;
import kassuk.addon.blackout.events.TravelEvent;
import kassuk.addon.blackout.mixins.IMutableVec3d;
import kassuk.addon.blackout.utils.BOInvUtils;
import kassuk.addon.blackout.utils.MovementUtils;
import meteordevelopment.meteorclient.events.entity.player.PlayerMoveEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixininterface.IVec3d;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.misc.Keybind;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.ElytraItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

public class ElytraFlyPlus extends BlackOutModule {
    public ElytraFlyPlus() {
        super(BlackOut.BLACKOUT, "ElytraFly+", "Alien-like ElytraFly with full mode set and packet/firework chains.");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgControl = settings.createGroup("Control");
    private final SettingGroup sgRotation = settings.createGroup("Rotation");
    private final SettingGroup sgPitch = settings.createGroup("Pitch");
    private final SettingGroup sgSafety = settings.createGroup("Safety");
    private final SettingGroup sgArmor = settings.createGroup("Armor Swap");
    private final SettingGroup sgFirework = settings.createGroup("Firework");

    private static final int CHEST_SLOT_ID = 6;

    // General / mode skeleton from Alien implementation.
    private final Setting<FlyMode> mode = sgGeneral.add(new EnumSetting.Builder<FlyMode>()
        .name("Mode")
        .description("Main ElytraFly mode.")
        .defaultValue(FlyMode.Control)
        .build()
    );
    private final Setting<Boolean> infiniteDura = sgGeneral.add(new BoolSetting.Builder()
        .name("Infinite Dura")
        .description("Recasts elytra by chest-slot actions while airborne.")
        .defaultValue(false)
        .build()
    );
    private final Setting<Boolean> packet = sgGeneral.add(new BoolSetting.Builder()
        .name("Packet")
        .description("Uses packet chest-slot recast path. Disables Auto Armor Swap logic while enabled.")
        .defaultValue(false)
        .build()
    );
    private final Setting<Integer> packetDelay = sgGeneral.add(new IntSetting.Builder()
        .name("Packet Delay")
        .description("Ticks between packet recast attempts.")
        .defaultValue(0)
        .min(0)
        .sliderRange(0, 20)
        .visible(packet::get)
        .build()
    );
    private final Setting<Boolean> packetFastRecover = sgGeneral.add(new BoolSetting.Builder()
        .name("Packet Fast Recover")
        .description("Immediately retries START_FALL_FLYING when glide drops mid-air.")
        .defaultValue(true)
        .visible(packet::get)
        .build()
    );
    private final Setting<Double> packetRecoverMinDownVel = sgGeneral.add(new DoubleSetting.Builder()
        .name("Packet Recover Min DownVel")
        .description("Minimum downward velocity required for packet fast recover.")
        .defaultValue(0.0)
        .min(0.0)
        .sliderRange(0.0, 0.3)
        .visible(() -> packet.get() && packetFastRecover.get())
        .build()
    );
    private final Setting<Boolean> setFlag = sgGeneral.add(new BoolSetting.Builder()
        .name("Set Flag")
        .description("Calls startFallFlying locally after packet recast.")
        .defaultValue(false)
        .visible(() -> mode.get() != FlyMode.Bounce)
        .build()
    );
    private final Setting<Boolean> autoStop = sgGeneral.add(new BoolSetting.Builder()
        .name("Auto Stop")
        .description("Stops movement edits when current chunk is not loaded.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> autoJump = sgGeneral.add(new BoolSetting.Builder()
        .name("Auto Jump")
        .description("Holds jump in bounce mode.")
        .defaultValue(true)
        .visible(() -> mode.get() == FlyMode.Bounce)
        .build()
    );
    private final Setting<Boolean> sprint = sgGeneral.add(new BoolSetting.Builder()
        .name("Sprint")
        .description("Controls sprint handling in bounce mode.")
        .defaultValue(true)
        .visible(() -> mode.get() == FlyMode.Bounce)
        .build()
    );
    private final Setting<Double> bouncePitch = sgGeneral.add(new DoubleSetting.Builder()
        .name("Bounce Pitch")
        .description("Pitch used in bounce mode.")
        .defaultValue(88)
        .sliderRange(-90, 90)
        .visible(() -> mode.get() == FlyMode.Bounce)
        .build()
    );
    private final Setting<Boolean> autoTakeoff = sgGeneral.add(new BoolSetting.Builder()
        .name("Auto Start")
        .description("Automatically starts elytra while falling.")
        .defaultValue(true)
        .visible(() -> mode.get() != FlyMode.Bounce)
        .build()
    );
    private final Setting<Boolean> checkSpeed = sgGeneral.add(new BoolSetting.Builder()
        .name("Check Speed")
        .description("Checks speed threshold before auto firework.")
        .defaultValue(false)
        .visible(() -> mode.get() != FlyMode.Bounce)
        .build()
    );
    private final Setting<Double> minSpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("Min Speed")
        .description("Speed threshold for check-speed logic.")
        .defaultValue(70)
        .min(0.1)
        .sliderRange(0.1, 200)
        .visible(() -> mode.get() != FlyMode.Bounce)
        .build()
    );
    private final Setting<Integer> delay = sgGeneral.add(new IntSetting.Builder()
        .name("Delay")
        .description("Milliseconds between auto firework uses.")
        .defaultValue(1000)
        .min(0)
        .sliderRange(0, 20000)
        .visible(() -> mode.get() != FlyMode.Bounce)
        .build()
    );
    private final Setting<Double> timeout = sgGeneral.add(new DoubleSetting.Builder()
        .name("Timeout")
        .description("Seconds between auto-start attempts.")
        .defaultValue(0)
        .min(0)
        .sliderRange(0, 1)
        .visible(() -> mode.get() != FlyMode.Bounce)
        .build()
    );
    private final Setting<Boolean> releaseSneak = sgGeneral.add(new BoolSetting.Builder()
        .name("Release Sneak")
        .description("Sends release-shift packet on disable.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Double> upPitch = sgControl.add(new DoubleSetting.Builder()
        .name("Up Pitch")
        .description("Pitch used for control look vector.")
        .defaultValue(0)
        .sliderRange(0, 90)
        .visible(() -> mode.get() == FlyMode.Control)
        .build()
    );
    private final Setting<Double> upFactor = sgControl.add(new DoubleSetting.Builder()
        .name("Up Factor")
        .description("Vertical gain while jumping in control mode.")
        .defaultValue(1)
        .min(0)
        .sliderRange(0, 10)
        .visible(() -> mode.get() == FlyMode.Control)
        .build()
    );
    private final Setting<Double> downFactor = sgControl.add(new DoubleSetting.Builder()
        .name("Fall Speed")
        .description("Passive down force factor in control mode.")
        .defaultValue(1)
        .min(0)
        .sliderRange(0, 10)
        .visible(() -> mode.get() == FlyMode.Control)
        .build()
    );
    private final Setting<Double> speed = sgControl.add(new DoubleSetting.Builder()
        .name("Speed")
        .description("Horizontal speed in control mode.")
        .defaultValue(1)
        .min(0.1)
        .sliderRange(0.1, 10)
        .visible(() -> mode.get() == FlyMode.Control)
        .build()
    );
    private final Setting<Boolean> speedLimit = sgControl.add(new BoolSetting.Builder()
        .name("Speed Limit")
        .description("Limits horizontal speed in advanced control branch.")
        .defaultValue(true)
        .visible(() -> mode.get() == FlyMode.Control)
        .build()
    );
    private final Setting<Double> maxSpeed = sgControl.add(new DoubleSetting.Builder()
        .name("Max Speed")
        .description("Horizontal speed cap for advanced control branch.")
        .defaultValue(2.5)
        .min(0.1)
        .sliderRange(0.1, 10)
        .visible(() -> mode.get() == FlyMode.Control && speedLimit.get())
        .build()
    );
    private final Setting<Boolean> noDrag = sgControl.add(new BoolSetting.Builder()
        .name("No Drag")
        .description("Disables drag in advanced control branch.")
        .defaultValue(false)
        .visible(() -> mode.get() == FlyMode.Control)
        .build()
    );
    private final Setting<Double> sneakDownSpeed = sgControl.add(new DoubleSetting.Builder()
        .name("Down Speed")
        .description("Downward speed while sneaking in control mode.")
        .defaultValue(1)
        .min(0.1)
        .sliderRange(0.1, 10)
        .visible(() -> mode.get() == FlyMode.Control)
        .build()
    );
    private final Setting<Double> boost = sgControl.add(new DoubleSetting.Builder()
        .name("Boost")
        .description("Forward acceleration in boost mode.")
        .defaultValue(1)
        .min(0.1)
        .sliderRange(0.1, 4)
        .visible(() -> mode.get() == FlyMode.Boost)
        .build()
    );

    private final Setting<Boolean> freeze = sgRotation.add(new BoolSetting.Builder()
        .name("Freeze")
        .description("Applies freeze rule inside rotation mode.")
        .defaultValue(false)
        .visible(() -> mode.get() == FlyMode.Rotation)
        .build()
    );
    private final Setting<Boolean> motionStop = sgRotation.add(new BoolSetting.Builder()
        .name("Motion Stop")
        .description("Stops motion while idling in rotation mode.")
        .defaultValue(false)
        .visible(() -> mode.get() == FlyMode.Rotation)
        .build()
    );

    private final Setting<Double> infiniteMaxSpeed = sgPitch.add(new DoubleSetting.Builder()
        .name("Infinite Max Speed")
        .description("Upper speed boundary for pitch cycle.")
        .defaultValue(150)
        .sliderRange(50, 170)
        .visible(() -> mode.get() == FlyMode.Pitch)
        .build()
    );
    private final Setting<Double> infiniteMinSpeed = sgPitch.add(new DoubleSetting.Builder()
        .name("Infinite Min Speed")
        .description("Lower speed boundary for pitch cycle.")
        .defaultValue(25)
        .sliderRange(10, 70)
        .visible(() -> mode.get() == FlyMode.Pitch)
        .build()
    );
    private final Setting<Double> infiniteMaxHeight = sgPitch.add(new DoubleSetting.Builder()
        .name("Infinite Max Height")
        .description("Max height used by pitch cycle.")
        .defaultValue(200)
        .sliderRange(-50, 360)
        .visible(() -> mode.get() == FlyMode.Pitch)
        .build()
    );

    private final Setting<Boolean> freezeOnlyIdle = sgSafety.add(new BoolSetting.Builder()
        .name("Freeze Only Idle")
        .description("Freeze only when movement and vertical keys are idle.")
        .defaultValue(true)
        .visible(() -> mode.get() == FlyMode.Freeze)
        .build()
    );
    private final Setting<Boolean> freezeVertical = sgSafety.add(new BoolSetting.Builder()
        .name("Freeze Vertical")
        .description("Freezes Y motion in freeze rule.")
        .defaultValue(true)
        .visible(() -> mode.get() == FlyMode.Freeze || mode.get() == FlyMode.Rotation)
        .build()
    );
    private final Setting<FreezeIdleVerticalMode> freezeIdleVerticalMode = sgSafety.add(new EnumSetting.Builder<FreezeIdleVerticalMode>()
        .name("Freeze Idle Vertical")
        .description("Idle vertical drift mode while freeze vertical lock is active.")
        .defaultValue(FreezeIdleVerticalMode.Fall)
        .visible(() -> (mode.get() == FlyMode.Freeze || mode.get() == FlyMode.Rotation) && freezeVertical.get())
        .build()
    );
    private final Setting<Double> freezeFallSpeed = sgSafety.add(new DoubleSetting.Builder()
        .name("Freeze Fall Speed")
        .description("Downward drift speed used by Freeze Idle Vertical = Fall.")
        .defaultValue(0.003)
        .min(0)
        .sliderRange(0, 0.08)
        .visible(() -> freezeIdleVerticalMode.get() == FreezeIdleVerticalMode.Fall && (mode.get() == FlyMode.Freeze || mode.get() == FlyMode.Rotation) && freezeVertical.get())
        .build()
    );
    private final Setting<Double> freezeMicroFallSpeedCap = sgSafety.add(new DoubleSetting.Builder()
        .name("Freeze Fall Cap")
        .description("Maximum allowed downward drift speed for Freeze Idle Vertical = Fall.")
        .defaultValue(0.08)
        .min(0)
        .sliderRange(0, 0.2)
        .visible(() -> freezeIdleVerticalMode.get() == FreezeIdleVerticalMode.Fall && (mode.get() == FlyMode.Freeze || mode.get() == FlyMode.Rotation) && freezeVertical.get())
        .build()
    );
    private final Setting<Double> freezeRiseSpeed = sgSafety.add(new DoubleSetting.Builder()
        .name("Freeze Rise Speed")
        .description("Upward drift speed used by Freeze Idle Vertical = Rise.")
        .defaultValue(0.003)
        .min(0)
        .sliderRange(0, 0.08)
        .visible(() -> freezeIdleVerticalMode.get() == FreezeIdleVerticalMode.Rise && (mode.get() == FlyMode.Freeze || mode.get() == FlyMode.Rotation) && freezeVertical.get())
        .build()
    );
    private final Setting<Double> freezeMicroRiseSpeedCap = sgSafety.add(new DoubleSetting.Builder()
        .name("Freeze Rise Cap")
        .description("Maximum allowed upward drift speed for Freeze Idle Vertical = Rise.")
        .defaultValue(0.08)
        .min(0)
        .sliderRange(0, 0.2)
        .visible(() -> freezeIdleVerticalMode.get() == FreezeIdleVerticalMode.Rise && (mode.get() == FlyMode.Freeze || mode.get() == FlyMode.Rotation) && freezeVertical.get())
        .build()
    );
    private final Setting<Boolean> freezeHorizontal = sgSafety.add(new BoolSetting.Builder()
        .name("Freeze Horizontal")
        .description("Freezes X/Z motion in freeze rule.")
        .defaultValue(true)
        .visible(() -> mode.get() == FlyMode.Freeze || mode.get() == FlyMode.Rotation)
        .build()
    );
    private final Setting<Boolean> stopInWater = sgSafety.add(new BoolSetting.Builder()
        .name("Stop In Water")
        .description("Pauses movement edits in water and lava.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> pauseSneak = sgSafety.add(new BoolSetting.Builder()
        .name("Pause Sneak")
        .description("Pauses movement edits while sneaking.")
        .defaultValue(false)
        .build()
    );
    private final Setting<LiquidMode> pauseWater = sgSafety.add(new EnumSetting.Builder<LiquidMode>()
        .name("Pause Water")
        .description("Water pause rule.")
        .defaultValue(LiquidMode.Both)
        .build()
    );
    private final Setting<LiquidMode> pauseLava = sgSafety.add(new EnumSetting.Builder<LiquidMode>()
        .name("Pause Lava")
        .description("Lava pause rule.")
        .defaultValue(LiquidMode.Both)
        .build()
    );

    // Kept as optional extension for your earlier request; defaults off to avoid changing Alien defaults.
    private final Setting<Boolean> autoArmorSwap = sgArmor.add(new BoolSetting.Builder()
        .name("Auto Armor Swap")
        .description("Swaps between chestplate and elytra automatically (requires Packet off).")
        .defaultValue(false)
        .build()
    );
    private final Setting<Boolean> swapBackGroundOnly = sgArmor.add(new BoolSetting.Builder()
        .name("Swap Back On Ground")
        .description("Only swaps back to chestplate while grounded. Disable this for airborne loop mode.")
        .defaultValue(true)
        .visible(autoArmorSwap::get)
        .build()
    );
    private final Setting<Boolean> swapBackOnDisable = sgArmor.add(new BoolSetting.Builder()
        .name("Swap Back On Disable")
        .description("Swaps back to chestplate when disabling module.")
        .defaultValue(true)
        .visible(autoArmorSwap::get)
        .build()
    );
    private final Setting<Integer> swapCooldownTicks = sgArmor.add(new IntSetting.Builder()
        .name("Swap Cooldown")
        .description("Minimum ticks between chest slot swaps.")
        .defaultValue(1)
        .min(0)
        .sliderRange(0, 10)
        .visible(autoArmorSwap::get)
        .build()
    );
    private final Setting<Integer> airSwapDelayTicks = sgArmor.add(new IntSetting.Builder()
        .name("Air Swap Delay")
        .description("Ticks to keep elytra equipped before swapping back while airborne (used when Swap Back On Ground is off).")
        .defaultValue(2)
        .min(0)
        .sliderRange(0, 20)
        .visible(autoArmorSwap::get)
        .build()
    );
    private final Setting<Integer> correctionBackoffTicks = sgArmor.add(new IntSetting.Builder()
        .name("Correction Backoff")
        .description("Pause armor loop for this many ticks after a server position correction.")
        .defaultValue(6)
        .min(0)
        .sliderRange(0, 40)
        .visible(autoArmorSwap::get)
        .build()
    );

    private final Setting<Boolean> firework = sgFirework.add(new BoolSetting.Builder()
        .name("Firework")
        .description("Enables auto/manual firework chain.")
        .defaultValue(false)
        .build()
    );
    private final Setting<Keybind> fireworkBind = sgFirework.add(new KeybindSetting.Builder()
        .name("Firework Bind")
        .description("Manual firework trigger key.")
        .defaultValue(Keybind.fromKey(-1))
        .visible(firework::get)
        .build()
    );
    private final Setting<Boolean> packetInteract = sgFirework.add(new BoolSetting.Builder()
        .name("Packet Interact")
        .description("Uses packet item interaction for fireworks.")
        .defaultValue(true)
        .visible(firework::get)
        .build()
    );
    private final Setting<Boolean> inventorySwap = sgFirework.add(new BoolSetting.Builder()
        .name("Inventory Swap")
        .description("Allows silent inventory swap when hotbar has no firework.")
        .defaultValue(true)
        .visible(firework::get)
        .build()
    );
    private final Setting<Boolean> onlyOne = sgFirework.add(new BoolSetting.Builder()
        .name("Only One")
        .description("Won't use new firework if one from you already exists.")
        .defaultValue(true)
        .visible(firework::get)
        .build()
    );
    private final Setting<Boolean> usingPause = sgFirework.add(new BoolSetting.Builder()
        .name("Using Pause")
        .description("Pauses firework while using an item.")
        .defaultValue(true)
        .visible(firework::get)
        .build()
    );
    private final Setting<Boolean> onlyMoving = sgFirework.add(new BoolSetting.Builder()
        .name("Only Moving")
        .description("Only uses auto firework when moving.")
        .defaultValue(true)
        .visible(firework::get)
        .build()
    );

    private long lastAutoStartMs;
    private long lastFireworkMs;

    private boolean hasElytra;
    private boolean flying;
    private int packetDelayInt;

    private float yaw;
    private float rotationPitch;

    private boolean prevPitchApplied;
    private float prePitch;

    private boolean down;
    private float lastInfinitePitch;
    private float infinitePitch;

    private boolean fireworkBindPressed;
    private final Vec3d dirScratch = new Vec3d(0, 0, 0);
    private final Vec3d rotScratch = new Vec3d(0, 0, 0);

    private int lastArmorSwapTick;
    private int lastElytraEquipTick;
    private int suppressArmorLoopUntilTick;

    @Override
    public void onActivate() {
        lastAutoStartMs = 0L;
        lastFireworkMs = 0L;
        hasElytra = false;
        flying = false;
        packetDelayInt = 0;
        down = false;
        lastInfinitePitch = 0;
        infinitePitch = 0;
        prevPitchApplied = false;
        fireworkBindPressed = false;
        lastArmorSwapTick = Integer.MIN_VALUE / 2;
        lastElytraEquipTick = Integer.MIN_VALUE / 2;
        suppressArmorLoopUntilTick = 0;

        if (mc.player != null) {
            yaw = mc.player.getYaw();
            rotationPitch = mc.player.getPitch();
        }
    }

    @Override
    public void onDeactivate() {
        if (mc.player == null || mc.world == null) return;

        if (autoJump.get() && mode.get() == FlyMode.Bounce) {
            mc.options.jumpKey.setPressed(false);
        }

        if (releaseSneak.get()) {
            sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.RELEASE_SHIFT_KEY));
        }

        if (autoArmorSwap.get() && swapBackOnDisable.get()) {
            trySwapToChestplate(true);
        }
    }

    @EventHandler
    private void onTickPre(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;

        handleManualFireworkBind();

        if (mode.get() == FlyMode.Bounce && hasElytra) {
            if (autoJump.get()) {
                mc.options.jumpKey.setPressed(true);
            }

            if (checkConditions() && sprint.get()) {
                mc.player.setSprinting(true);
            }
        }

        if (mode.get() == FlyMode.Rotation && isFallFlying()) {
            applyRotationModeAngles();
            mc.player.setYaw(yaw);
            mc.player.setPitch(rotationPitch);
        } else if (mode.get() == FlyMode.Pitch && isFallFlying()) {
            mc.player.setPitch(infinitePitch);
        } else if (mode.get() == FlyMode.Bounce && isFallFlying()) {
            mc.player.setPitch(bouncePitch.get().floatValue());
        }
    }

    @EventHandler
    private void onTickPost(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) return;

        getInfinitePitch();
        flying = false;

        hasElytra = packet.get()
            ? InvUtils.find(Items.ELYTRA).found()
            : isElytraEquipped();

        if (autoArmorSwap.get() && !packet.get()) {
            handleArmorSwap();
            hasElytra = isElytraEquipped();
        }

        // Keep one owner for chest-slot actions to avoid cursor/slot contention.
        boolean chestSlotOwnedByArmorSwap = autoArmorSwap.get() && !packet.get();
        if (infiniteDura.get() && !chestSlotOwnedByArmorSwap && !packet.get() && !mc.player.isOnGround() && hasElytra) {
            flying = true;
            if (mc.interactionManager != null) {
                ScreenHandler handler = mc.player.currentScreenHandler;
                mc.interactionManager.clickSlot(handler.syncId, CHEST_SLOT_ID, 0, SlotActionType.PICKUP, mc.player);
                mc.interactionManager.clickSlot(handler.syncId, CHEST_SLOT_ID, 0, SlotActionType.PICKUP, mc.player);
                startElytra(true);
                hasElytra = isElytraEquipped();
            }
        }

        if (mode.get() == FlyMode.Boost && hasElytra && isFallFlying()) {
            boostForward();
        }

        double alienSpeed = calculateAlienSpeed();

        if (packet.get()) {
            handlePacketMode(alienSpeed);
        } else {
            handleNormalFlow(alienSpeed);
        }

        if (mode.get() == FlyMode.Bounce && hasElytra) {
            if (!isFallFlying()) {
                startElytra(false);
            }

            if (checkConditions() && !sprint.get()) {
                if (isFallFlying()) {
                    mc.player.setSprinting(mc.player.isOnGround());
                } else {
                    mc.player.setSprinting(true);
                }
            }
        }
    }

    @EventHandler
    private void onTravelPre(TravelEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        if (isMovementSyncEnabled()) return;

        if (mode.get() == FlyMode.Bounce && hasElytra) {
            prevPitchApplied = true;
            prePitch = mc.player.getPitch();
            mc.player.setPitch(bouncePitch.get().floatValue());
        } else if (mode.get() == FlyMode.Pitch && isFallFlying()) {
            prevPitchApplied = true;
            prePitch = mc.player.getPitch();
            mc.player.setPitch(lastInfinitePitch);
        }
    }

    @EventHandler
    private void onTravelPost(TravelEvent.Post event) {
        if (mc.player == null || !prevPitchApplied || isMovementSyncEnabled()) return;

        prevPitchApplied = false;
        mc.player.setPitch(prePitch);
    }

    @EventHandler
    private void onPacketSend(PacketEvent.Send event) {
        if (mc.player == null || mc.world == null) return;

        if (mode.get() == FlyMode.Bounce
            && hasElytra
            && event.packet instanceof ClientCommandC2SPacket packet
            && packet.getMode() == ClientCommandC2SPacket.Mode.START_FALL_FLYING
            && !sprint.get()) {
            mc.player.setSprinting(true);
        }
    }

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (mc.player == null || mc.world == null) return;

        if (mode.get() == FlyMode.Bounce && hasElytra && event.packet instanceof PlayerPositionLookS2CPacket) {
            mc.player.stopFallFlying();
        }

        if (autoArmorSwap.get() && !packet.get() && event.packet instanceof PlayerPositionLookS2CPacket) {
            suppressArmorLoopUntilTick = mc.player.age + correctionBackoffTicks.get();
        }
    }

    @EventHandler
    private void onMove(PlayerMoveEvent event) {
        if (mc.player == null || mc.world == null) return;

        if (autoStop.get() && isFallFlying()) {
            int chunkX = (int) (mc.player.getX() / 16.0);
            int chunkZ = (int) (mc.player.getZ() / 16.0);
            if (!mc.world.getChunkManager().isChunkLoaded(chunkX, chunkZ)) {
                ((IVec3d) event.movement).set(0, 0, 0);
                return;
            }
        }

        if (!hasElytra || !isFallFlying() || shouldPause()) return;

        boolean freezeRule = mode.get() == FlyMode.Freeze || (mode.get() == FlyMode.Rotation && freeze.get());
        if (freezeRule && shouldFreezeNow()) {
            applyFreeze(event);
            return;
        }

        if (mode.get() == FlyMode.Control) {
            if (firework.get()) {
                applySimpleControl(event);
            } else {
                applyAdvancedControl(event);
            }
        }
    }

    private void handleNormalFlow(double alienSpeed) {
        if (shouldUseAutoFirework(alienSpeed)) {
            if (useFirework()) {
                lastFireworkMs = System.currentTimeMillis();
            }
        }

        if (!isFallFlying() && hasElytra) {
            if (!mc.player.isOnGround() && autoTakeoff.get() && mc.player.getVelocity().y < 0 && !infiniteDura.get()) {
                long timeoutMs = (long) (timeout.get() * 1000.0);
                if (System.currentTimeMillis() - lastAutoStartMs >= timeoutMs) {
                    startElytra(false);
                    lastAutoStartMs = System.currentTimeMillis();
                }
            }
        }
    }

    private void handlePacketMode(double alienSpeed) {
        if (mc.player.isOnGround()) {
            packetDelayInt = 0;
            return;
        }

        boolean fastRecover = packetFastRecover.get()
            && !mc.player.isFallFlying()
            && mc.player.getVelocity().y < -packetRecoverMinDownVel.get();
        if (fastRecover) {
            startElytra(true);
            if (mc.player.isFallFlying()) {
                if (shouldUseAutoFirework(alienSpeed) && canUseFireworkNow() && useFirework()) {
                    lastFireworkMs = System.currentTimeMillis();
                }
                packetDelayInt = 0;
                return;
            }
        }


        packetDelayInt++;
        if (!fastRecover && packetDelayInt <= packetDelay.get()) return;

        if (mc.interactionManager == null) {
            packetDelayInt = 0;
            return;
        }

        ScreenHandler handler = mc.player.currentScreenHandler;
        boolean autoFireworkNow = shouldUseAutoFirework(alienSpeed);

        FindItemResult hotbarElytra = InvUtils.findInHotbar(Items.ELYTRA);
        if (hotbarElytra.found()) {
            mc.interactionManager.clickSlot(handler.syncId, CHEST_SLOT_ID, hotbarElytra.slot(), SlotActionType.SWAP, mc.player);
            startElytra(true);
            mc.interactionManager.clickSlot(handler.syncId, CHEST_SLOT_ID, hotbarElytra.slot(), SlotActionType.SWAP, mc.player);
            if (autoFireworkNow && canUseFireworkNow() && useFirework()) {
                lastFireworkMs = System.currentTimeMillis();
            }
            packetDelayInt = 0;
            return;
        }

        FindItemResult invElytra = InvUtils.find(stack -> stack.isOf(Items.ELYTRA));
        if (!invElytra.found()) {
            packetDelayInt = 0;
            return;
        }

        int handlerSlot = toHandlerSlot(invElytra.slot(), handler);
        if (handlerSlot == -1) {
            packetDelayInt = 0;
            return;
        }

        mc.interactionManager.clickSlot(handler.syncId, handlerSlot, 0, SlotActionType.PICKUP, mc.player);
        mc.interactionManager.clickSlot(handler.syncId, CHEST_SLOT_ID, 0, SlotActionType.PICKUP, mc.player);
        startElytra(true);
        mc.interactionManager.clickSlot(handler.syncId, CHEST_SLOT_ID, 0, SlotActionType.PICKUP, mc.player);
        mc.interactionManager.clickSlot(handler.syncId, handlerSlot, 0, SlotActionType.PICKUP, mc.player);

        if (autoFireworkNow && canUseFireworkNow() && useFirework()) {
            lastFireworkMs = System.currentTimeMillis();
        }

        packetDelayInt = 0;
    }

    private void handleManualFireworkBind() {
        if (!firework.get()) {
            fireworkBindPressed = false;
            return;
        }

        boolean pressed = fireworkBind.get().isPressed();
        if (pressed
            && !fireworkBindPressed
            && System.currentTimeMillis() - lastFireworkMs >= delay.get()
            && (!mc.player.isUsingItem() || !usingPause.get())
            && isFallFlying()) {
            if (useFirework()) {
                lastFireworkMs = System.currentTimeMillis();
            }
        }

        fireworkBindPressed = pressed;
    }

    private boolean shouldUseAutoFirework(double alienSpeed) {
        if (!firework.get() || !isFallFlying()) return false;
        if (usingPause.get() && mc.player.isUsingItem()) return false;
        if (checkSpeed.get() && alienSpeed > minSpeed.get()) return false;

        boolean validMove = isMovingInput() || (mode.get() == FlyMode.Rotation && mc.options.jumpKey.isPressed());
        if (onlyMoving.get() && !validMove) return false;

        return System.currentTimeMillis() - lastFireworkMs >= delay.get();
    }

    private boolean useFirework() {
        if (mc.player == null || mc.world == null) return false;
        if (!isCursorClear()) return false;

        if (onlyOne.get()) {
            for (Entity entity : mc.world.getEntities()) {
                if (entity instanceof FireworkRocketEntity rocket && rocket.getOwner() == mc.player) {
                    return false;
                }
            }
        }

        if (mc.player.getMainHandStack().isOf(Items.FIREWORK_ROCKET)) {
            return interactFirework(Hand.MAIN_HAND);
        }

        if (mc.player.getOffHandStack().isOf(Items.FIREWORK_ROCKET)) {
            return interactFirework(Hand.OFF_HAND);
        }

        FindItemResult hotbar = InvUtils.findInHotbar(Items.FIREWORK_ROCKET);
        if (hotbar.found()) {
            InvUtils.swap(hotbar.slot(), true);
            boolean ok = interactFirework(Hand.MAIN_HAND);
            InvUtils.swapBack();
            return ok;
        }

        if (!inventorySwap.get() || BOInvUtils.isBusy()) return false;

        FindItemResult inventory = InvUtils.find(Items.FIREWORK_ROCKET);
        if (!inventory.found()) return false;
        if (!BOInvUtils.invSwitch(inventory.slot())) return false;

        boolean ok = interactFirework(Hand.MAIN_HAND);
        BOInvUtils.swapBack();
        return ok;
    }

    private boolean isCursorClear() {
        return mc.player != null && mc.player.currentScreenHandler.getCursorStack().isEmpty();
    }

    private boolean canUseFireworkNow() {
        return isCursorClear() && !BOInvUtils.isBusy();
    }

    private boolean interactFirework(Hand hand) {
        if (mc.player == null || mc.interactionManager == null) return false;

        if (packetInteract.get()) {
            useItem(hand);
            return true;
        }

        mc.interactionManager.interactItem(mc.player, hand);
        return true;
    }

    private void boostForward() {
        if (!mc.options.forwardKey.isPressed()) return;

        float yawRad = (float) Math.toRadians(mc.player.getYaw());
        mc.player.addVelocity(-MathHelper.sin(yawRad) * boost.get() / 10.0, 0, MathHelper.cos(yawRad) * boost.get() / 10.0);
    }

    private void applyRotationModeAngles() {
        if (isMovingInput()) {
            if (mc.options.jumpKey.isPressed()) {
                rotationPitch = -45;
            } else if (mc.options.sneakKey.isPressed()) {
                rotationPitch = 45;
            } else {
                rotationPitch = -1.9f;
                if (motionStop.get()) {
                    zeroMotionY();
                }
            }
        } else if (mc.options.jumpKey.isPressed()) {
            rotationPitch = -89;
        } else if (mc.options.sneakKey.isPressed()) {
            rotationPitch = 89;
        } else if (motionStop.get()) {
            zeroMotionY();
        }

        if (isMovingInput()) {
            yaw = (float) MovementUtils.resolveYaw(mc.player.input.movementForward, mc.player.input.movementSideways, mc.player.getYaw()).yaw;
        } else if (motionStop.get()) {
            zeroMotionXZ();
        }
    }

    private void zeroMotionY() {
        Vec3d vel = mc.player.getVelocity();
        ((IVec3d) mc.player.getVelocity()).set(vel.x, 0, vel.z);
    }

    private void zeroMotionXZ() {
        Vec3d vel = mc.player.getVelocity();
        ((IVec3d) mc.player.getVelocity()).set(0, vel.y, 0);
    }

    private void applyFreeze(PlayerMoveEvent event) {
        double x = freezeHorizontal.get() ? 0 : event.movement.x;
        double y = getFreezeVerticalMotion(event.movement.y);
        double z = freezeHorizontal.get() ? 0 : event.movement.z;

        ((IVec3d) event.movement).set(x, y, z);

        Vec3d velocity = mc.player.getVelocity();
        ((IVec3d) mc.player.getVelocity()).set(
            freezeHorizontal.get() ? 0 : velocity.x,
            getFreezeVerticalMotion(velocity.y),
            freezeHorizontal.get() ? 0 : velocity.z
        );
    }

    private double getFreezeVerticalMotion(double originalY) {
        if (!freezeVertical.get()) return originalY;
        if (!isFallFlying()) return 0;
        if (mc.options.jumpKey.isPressed() && mc.options.sneakKey.isPressed()) return 0;
        if (mc.options.jumpKey.isPressed()) return 0;
        if (mc.options.sneakKey.isPressed()) return -sneakDownSpeed.get();

        return switch (freezeIdleVerticalMode.get()) {
            case Off -> 0;
            case Rise -> {
                double rise = Math.min(Math.abs(freezeRiseSpeed.get()), Math.abs(freezeMicroRiseSpeedCap.get()));
                // Keep a tiny guaranteed lift so idle rise is visible in real flight.
                double minVisibleRise = Math.min(0.01, Math.abs(freezeMicroRiseSpeedCap.get()));
                rise = Math.max(rise, minVisibleRise);
                if (originalY < 0) {
                    // Compensate existing sink before applying the configured micro-rise.
                    yield Math.min(Math.abs(freezeMicroRiseSpeedCap.get()), rise + Math.abs(originalY));
                }
                yield rise;
            }
            case Fall -> -Math.min(Math.abs(freezeFallSpeed.get()), Math.abs(freezeMicroFallSpeedCap.get()));
        };
    }

    private void applySimpleControl(PlayerMoveEvent event) {
        Double guidedY = directionVertical(speed.get());
        double yMotion;
        if (guidedY != null) {
            yMotion = guidedY;
        } else if (mc.options.sneakKey.isPressed() && mc.options.jumpKey.isPressed()) {
            yMotion = 0;
        } else if (mc.options.sneakKey.isPressed()) {
            yMotion = -sneakDownSpeed.get();
        } else if (mc.options.jumpKey.isPressed()) {
            yMotion = upFactor.get();
        } else {
            yMotion = -3.0E-11 * downFactor.get();
        }

        Vec3d dir = directionSpeed(speed.get());
        ((IVec3d) event.movement).set(dir.x, yMotion, dir.z);
    }

    private void applyAdvancedControl(PlayerMoveEvent event) {
        Vec3d lookVec = getRotationVector((float) -upPitch.get().doubleValue(), mc.player.getYaw());
        double lookDist = Math.sqrt(lookVec.x * lookVec.x + lookVec.z * lookVec.z);
        Double guidedY = directionVertical(speed.get());

        double x = event.movement.x;
        double y = event.movement.y;
        double z = event.movement.z;

        double motionDist = Math.sqrt(x * x + z * z);

        if (guidedY != null) {
            y = guidedY;
        } else if (mc.options.sneakKey.isPressed()) {
            y = -sneakDownSpeed.get();
        } else if (!mc.options.jumpKey.isPressed()) {
            y = -3.0E-11 * downFactor.get();
        }

        if (guidedY == null && mc.options.jumpKey.isPressed()) {
            if (motionDist > upFactor.get() / 10.0) {
                double rawUpSpeed = motionDist * 0.01325;
                y += rawUpSpeed * 3.2;
                if (lookDist > 0) {
                    x -= lookVec.x * rawUpSpeed / lookDist;
                    z -= lookVec.z * rawUpSpeed / lookDist;
                }
            } else {
                Vec3d dir = directionSpeed(speed.get());
                x = dir.x;
                z = dir.z;
            }
        }

        if (lookDist > 0.0) {
            x += (lookVec.x / lookDist * motionDist - x) * 0.1;
            z += (lookVec.z / lookDist * motionDist - z) * 0.1;
        }

        if (!mc.options.jumpKey.isPressed()) {
            Vec3d dir = directionSpeed(speed.get());
            x = dir.x;
            z = dir.z;
        }

        if (!noDrag.get()) {
            y *= 0.99;
            x *= 0.98;
            z *= 0.99;
        }

        double finalDist = Math.sqrt(x * x + z * z);
        if (speedLimit.get() && finalDist > maxSpeed.get()) {
            double scale = maxSpeed.get() / finalDist;
            x *= scale;
            z *= scale;
        }

        ((IVec3d) event.movement).set(x, y, z);
    }

    private Vec3d directionSpeed(double moveSpeed) {
        Follower follower = Modules.get().get(Follower.class);
        if (follower != null && follower.isGuiding()) {
            return MovementUtils.horizontalVelocity(dirScratch, moveSpeed, follower.getGuideYaw());
        }

        MovementUtils.YawData yawData = MovementUtils.resolveYaw(
            mc.player.input.movementForward,
            mc.player.input.movementSideways,
            mc.player.getYaw()
        );

        if (!yawData.moving) return Vec3d.ZERO;
        return MovementUtils.horizontalVelocity(dirScratch, moveSpeed, yawData.yaw);
    }

    private Double directionVertical(double moveSpeed) {
        Follower follower = Modules.get().get(Follower.class);
        if (follower == null || !follower.isGuiding()) return null;

        // Mirror horizontal takeover: convert guide pitch directly into vertical speed.
        double vertical = -Math.sin(Math.toRadians(follower.getGuidePitch())) * moveSpeed;
        double deadZone = 0.015;
        if (Math.abs(vertical) < deadZone) return 0.0;

        return MathHelper.clamp(vertical, -sneakDownSpeed.get(), upFactor.get());
    }

    private Vec3d getRotationVector(float pitch, float yaw) {
        float f = pitch * (float) (Math.PI / 180.0);
        float g = -yaw * (float) (Math.PI / 180.0);
        float h = MathHelper.cos(g);
        float i = MathHelper.sin(g);
        float j = MathHelper.cos(f);
        float k = MathHelper.sin(f);

        ((IMutableVec3d) rotScratch).setX(i * j);
        ((IMutableVec3d) rotScratch).setY(-k);
        ((IMutableVec3d) rotScratch).setZ(h * j);
        return rotScratch;
    }

    private void getInfinitePitch() {
        if (mc.player == null) return;

        lastInfinitePitch = infinitePitch;
        double currentPlayerSpeed = Math.hypot(mc.player.getX() - mc.player.prevX, mc.player.getZ() - mc.player.prevZ);

        if (mc.player.getY() < infiniteMaxHeight.get()) {
            if (currentPlayerSpeed * 72.0 < infiniteMinSpeed.get() && !down) {
                down = true;
            }
            if (currentPlayerSpeed * 72.0 > infiniteMaxSpeed.get() && down) {
                down = false;
            }
        } else {
            down = true;
        }

        if (down) {
            infinitePitch += 3.0f;
        } else {
            infinitePitch -= 3.0f;
        }

        infinitePitch = MathHelper.clamp(infinitePitch, -40.0f, 40.0f);
    }

    private double calculateAlienSpeed() {
        double x = mc.player.getX() - mc.player.prevX;
        double y = mc.player.getY() - mc.player.prevY;
        double z = mc.player.getZ() - mc.player.prevZ;
        double dist = Math.sqrt(x * x + y * y + z * z) / 1000.0;
        return dist / 1.388888888888889E-5;
    }

    private void startElytra(boolean forceClientFlag) {
        sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
        if (forceClientFlag || setFlag.get()) {
            mc.player.startFallFlying();
        }
    }

    private boolean checkConditions() {
        ItemStack chest = mc.player.getEquippedStack(EquipmentSlot.CHEST);
        return !mc.player.getAbilities().flying
            && !mc.player.hasVehicle()
            && !mc.player.isClimbing()
            && chest.isOf(Items.ELYTRA)
            && ElytraItem.isUsable(chest);
    }

    private boolean shouldPause() {
        if (pauseSneak.get() && mc.player.isSneaking()) return true;
        if (stopInWater.get() && (mc.player.isTouchingWater() || mc.player.isInLava())) return true;

        if (shouldPauseLiquid(pauseWater.get(), true)) return true;
        return shouldPauseLiquid(pauseLava.get(), false);
    }

    private boolean shouldFreezeNow() {
        if (!freezeOnlyIdle.get()) return true;

        return !isMovingInput()
            && !mc.options.jumpKey.isPressed()
            && !mc.options.sneakKey.isPressed();
    }

    private boolean isMovingInput() {
        return mc.player.input.movementForward != 0 || mc.player.input.movementSideways != 0;
    }

    private boolean isMovementSyncEnabled() {
        return MovementSync.movementSync();
    }

    public boolean isFlightActiveForGuidance() {
        return isFallFlying();
    }

    private boolean shouldPauseLiquid(LiquidMode mode, boolean water) {
        return switch (mode) {
            case Disabled -> false;
            case Touching -> water ? mc.player.isTouchingWater() : mc.player.isInLava();
            case Submerged -> water ? mc.player.isSubmergedIn(FluidTags.WATER) : mc.player.isSubmergedIn(FluidTags.LAVA);
            case Both -> water
                ? mc.player.isTouchingWater() || mc.player.isSubmergedIn(FluidTags.WATER)
                : mc.player.isInLava() || mc.player.isSubmergedIn(FluidTags.LAVA);
        };
    }

    private boolean isFallFlying() {
        return mc.player != null && (mc.player.isFallFlying() || (packet.get() && hasElytra && !mc.player.isOnGround()) || flying);
    }

    private boolean isElytraEquipped() {
        if (mc.player == null) return false;
        ItemStack chest = mc.player.getEquippedStack(EquipmentSlot.CHEST);
        return chest.isOf(Items.ELYTRA) && ElytraItem.isUsable(chest);
    }

    private void handleArmorSwap() {
        BOInvUtils.resetIfStale(800);
        if (mc.player == null || mc.world == null) return;

        int now = mc.player.age;
        if (now < suppressArmorLoopUntilTick) return;
        if (BOInvUtils.isBusy()) return;
        if (now - lastArmorSwapTick < swapCooldownTicks.get()) return;

        ItemStack chest = mc.player.getEquippedStack(EquipmentSlot.CHEST);
        boolean wearingElytra = chest.isOf(Items.ELYTRA) && ElytraItem.isUsable(chest);
        boolean airLoopMode = !swapBackGroundOnly.get();
        boolean shouldEquipElytra = isFallFlying() || (!mc.player.isOnGround() && (mc.player.getVelocity().y < 0 || airLoopMode));

        if (shouldEquipElytra && !wearingElytra) {
            FindItemResult elytra = InvUtils.find(stack -> stack.isOf(Items.ELYTRA) && ElytraItem.isUsable(stack));
            if (elytra.found()) {
                if (BOInvUtils.equipNow(elytra.slot(), CHEST_SLOT_ID)) {
                    lastArmorSwapTick = now;
                    lastElytraEquipTick = now;
                    hasElytra = true;
                }
            }
            return;
        }

        if (!wearingElytra) return;

        if (swapBackGroundOnly.get()) {
            if (!mc.player.isOnGround() || isFallFlying()) return;
        } else {
            if (!mc.player.isOnGround() && now - lastElytraEquipTick < airSwapDelayTicks.get()) return;
        }

        if (trySwapToChestplate(false)) {
            lastArmorSwapTick = now;
            hasElytra = isElytraEquipped();
        }
    }

    private boolean trySwapToChestplate(boolean force) {
        if (mc.player == null || mc.world == null) return false;
        if (!force && BOInvUtils.isBusy()) return false;

        ItemStack chest = mc.player.getEquippedStack(EquipmentSlot.CHEST);
        if (!chest.isOf(Items.ELYTRA)) return false;

        FindItemResult chestplate = InvUtils.find(this::isChestplate);
        if (!chestplate.found()) return false;

        if (force) BOInvUtils.reset();
        return BOInvUtils.equipNow(chestplate.slot(), CHEST_SLOT_ID);
    }

    private boolean isChestplate(ItemStack stack) {
        if (!(stack.getItem() instanceof ArmorItem armorItem)) return false;
        return armorItem.getSlotType() == EquipmentSlot.CHEST && !stack.isOf(Items.ELYTRA);
    }

    private int toHandlerSlot(int inventorySlot, ScreenHandler handler) {
        if (handler == null || inventorySlot < 0 || inventorySlot > 35) return -1;

        if (handler.syncId == 0 && handler.slots.size() >= 45) {
            if (inventorySlot < 9) return 36 + inventorySlot;
            return inventorySlot;
        }

        int playerBase = handler.slots.size() - 36;
        if (playerBase < 0) return -1;

        if (inventorySlot < 9) return playerBase + 27 + inventorySlot;
        return playerBase + (inventorySlot - 9);
    }

    public enum FlyMode {
        Control,
        Boost,
        Bounce,
        Freeze,
        None,
        Rotation,
        Pitch
    }

    public enum LiquidMode {
        Disabled,
        Submerged,
        Touching,
        Both
    }

    public enum FreezeIdleVerticalMode {
        Off,
        Fall,
        Rise
    }
}

