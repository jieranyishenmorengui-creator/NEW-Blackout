package kassuk.addon.blackout.modules;

import kassuk.addon.blackout.BlackOut;
import kassuk.addon.blackout.BlackOutModule;
import meteordevelopment.meteorclient.events.entity.player.PlayerMoveEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixininterface.IVec3d;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;

public class NoFallPlus extends BlackOutModule {
    public NoFallPlus() {
        super(BlackOut.BLACKOUT, "No Fall+", "Prevents fall damage with packet and grim-style sync modes.");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgGrim = settings.createGroup("Grim");
    private final SettingGroup sgPause = settings.createGroup("Pause");

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("Mode")
        .description("Packet uses onGround spoof. Grim sync freezes movement and sends false-ground sync packets.")
        .defaultValue(Mode.Packet)
        .build()
    );
    private final Setting<Double> distance = sgGeneral.add(new DoubleSetting.Builder()
        .name("Distance")
        .description("Fall distance required to trigger no-fall.")
        .defaultValue(3.0)
        .range(0.0, 12.0)
        .sliderRange(0.0, 8.0)
        .build()
    );
    private final Setting<Double> landingProbe = sgGeneral.add(new DoubleSetting.Builder()
        .name("Landing Probe")
        .description("How close to ground counts as about-to-land.")
        .defaultValue(0.35)
        .range(0.05, 1.5)
        .sliderRange(0.1, 1.0)
        .build()
    );

    private final Setting<Boolean> freezeMovement = sgGrim.add(new BoolSetting.Builder()
        .name("Freeze Movement")
        .description("Sets movement XZ and Y to 0 while grim handling is active.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.GrimSync)
        .build()
    );
    private final Setting<Boolean> syncFalseGround = sgGrim.add(new BoolSetting.Builder()
        .name("One Shot Sync")
        .description("Sends one PositionAndOnGround(false) packet when about to land.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.GrimSync)
        .build()
    );
    private final Setting<Double> grimStartHeight = sgGrim.add(new DoubleSetting.Builder()
        .name("Grim Start Height")
        .description("In GrimSync, start freeze/sync only when ground is this close.")
        .defaultValue(1.25)
        .range(0.2, 6.0)
        .sliderRange(0.5, 4.0)
        .visible(() -> mode.get() == Mode.GrimSync)
        .build()
    );
    private final Setting<Boolean> grimSafeGround = sgGrim.add(new BoolSetting.Builder()
        .name("Grim Safe Ground")
        .description("Sends one onGround=true packet very close to ground to prevent fall damage.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.GrimSync)
        .build()
    );
    private final Setting<Double> grimSafeDistance = sgGrim.add(new DoubleSetting.Builder()
        .name("Grim Safe Distance")
        .description("Distance-to-ground threshold for Grim Safe Ground.")
        .defaultValue(0.2)
        .range(0.05, 1.0)
        .sliderRange(0.05, 0.5)
        .visible(() -> mode.get() == Mode.GrimSync && grimSafeGround.get())
        .build()
    );
    private final Setting<Boolean> grimElytraPulse = sgGrim.add(new BoolSetting.Builder()
        .name("Grim Elytra Pulse")
        .description("Near ground, sends START_FALL_FLYING once like ElytraFly freeze bypass.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.GrimSync)
        .build()
    );
    private final Setting<Double> grimElytraDistance = sgGrim.add(new DoubleSetting.Builder()
        .name("Grim Elytra Distance")
        .description("Distance-to-ground threshold for Elytra pulse.")
        .defaultValue(0.35)
        .range(0.05, 1.5)
        .sliderRange(0.1, 0.8)
        .visible(() -> mode.get() == Mode.GrimSync && grimElytraPulse.get())
        .build()
    );
    private final Setting<Boolean> grimElytraClientFlag = sgGrim.add(new BoolSetting.Builder()
        .name("Grim Elytra Client Flag")
        .description("Also toggles client fall-flying flag when pulsing.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.GrimSync && grimElytraPulse.get())
        .build()
    );
    private final Setting<Double> grimElytraWindowHeight = sgGrim.add(new DoubleSetting.Builder()
        .name("Grim Elytra Window Height")
        .description("Starts a short Elytra pulse window when this close to ground.")
        .defaultValue(0.9)
        .range(0.1, 3.0)
        .sliderRange(0.2, 2.0)
        .visible(() -> mode.get() == Mode.GrimSync && grimElytraPulse.get())
        .build()
    );
    private final Setting<Integer> grimElytraWindowTicks = sgGrim.add(new meteordevelopment.meteorclient.settings.IntSetting.Builder()
        .name("Grim Elytra Window Ticks")
        .description("How many ticks to keep pulsing START_FALL_FLYING once the window starts.")
        .defaultValue(6)
        .range(1, 30)
        .sliderRange(1, 20)
        .visible(() -> mode.get() == Mode.GrimSync && grimElytraPulse.get())
        .build()
    );
    private final Setting<Boolean> autoEnableEfly = sgGrim.add(new BoolSetting.Builder()
        .name("Auto Enable ElytraFly")
        .description("When falling and near ground, automatically enables ElytraFly.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.GrimSync)
        .build()
    );
    private final Setting<Double> autoEflyHeight = sgGrim.add(new DoubleSetting.Builder()
        .name("Auto ElytraFly Height")
        .description("Ground distance to auto-enable ElytraFly.")
        .defaultValue(8.0)
        .range(0.5, 30.0)
        .sliderRange(1.0, 20.0)
        .visible(() -> mode.get() == Mode.GrimSync && autoEnableEfly.get())
        .build()
    );
    private final Setting<Boolean> autoDisableEfly = sgGrim.add(new BoolSetting.Builder()
        .name("Auto Disable ElytraFly")
        .description("Automatically disables ElytraFly if it was enabled by NoFall.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.GrimSync && autoEnableEfly.get())
        .build()
    );
    private final Setting<Integer> autoDisableMaxTicks = sgGrim.add(new meteordevelopment.meteorclient.settings.IntSetting.Builder()
        .name("Auto Disable Max Ticks")
        .description("Fail-safe: disables auto-enabled ElytraFly after this many ticks even if never touching ground.")
        .defaultValue(50)
        .range(5, 200)
        .sliderRange(10, 120)
        .visible(() -> mode.get() == Mode.GrimSync && autoEnableEfly.get() && autoDisableEfly.get())
        .build()
    );
    private final Setting<Boolean> hoverFreeze = sgGrim.add(new BoolSetting.Builder()
        .name("Hover Freeze")
        .description("In PacketHover mode, freezes movement when near landing.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.PacketHover)
        .build()
    );
    private final Setting<Boolean> hoverSync = sgGrim.add(new BoolSetting.Builder()
        .name("Hover Sync")
        .description("In PacketHover mode, sends one PositionAndOnGround(false) packet near landing.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.PacketHover)
        .build()
    );
    private final Setting<Double> hoverStartHeight = sgGrim.add(new DoubleSetting.Builder()
        .name("Hover Start Height")
        .description("Start hover lock when ground is this close.")
        .defaultValue(1.25)
        .range(0.2, 6.0)
        .sliderRange(0.5, 4.0)
        .visible(() -> mode.get() == Mode.PacketHover)
        .build()
    );
    private final Setting<Integer> hoverHoldTicks = sgGrim.add(new meteordevelopment.meteorclient.settings.IntSetting.Builder()
        .name("Hover Hold Ticks")
        .description("How many ticks to freeze when hover starts.")
        .defaultValue(2)
        .range(1, 10)
        .sliderRange(1, 6)
        .visible(() -> mode.get() == Mode.PacketHover)
        .build()
    );
    private final Setting<Integer> hoverDropTicks = sgGrim.add(new meteordevelopment.meteorclient.settings.IntSetting.Builder()
        .name("Hover Drop Ticks")
        .description("How many ticks to release and continue falling after each hover hold.")
        .defaultValue(2)
        .range(1, 20)
        .sliderRange(1, 10)
        .visible(() -> mode.get() == Mode.PacketHover)
        .build()
    );
    private final Setting<Double> riseStartHeight = sgGrim.add(new DoubleSetting.Builder()
        .name("Rise Start Height")
        .description("In FreezeRise mode, starts micro-rise when ground is this close.")
        .defaultValue(2.5)
        .range(0.2, 8.0)
        .sliderRange(0.5, 6.0)
        .visible(() -> mode.get() == Mode.FreezeRise)
        .build()
    );
    private final Setting<Double> riseSpeed = sgGrim.add(new DoubleSetting.Builder()
        .name("Rise Speed")
        .description("Base upward drift speed for FreezeRise.")
        .defaultValue(0.003)
        .min(0)
        .sliderRange(0, 0.08)
        .visible(() -> mode.get() == Mode.FreezeRise)
        .build()
    );
    private final Setting<Double> riseCap = sgGrim.add(new DoubleSetting.Builder()
        .name("Rise Cap")
        .description("Maximum allowed upward drift speed in FreezeRise.")
        .defaultValue(0.08)
        .min(0)
        .sliderRange(0, 0.2)
        .visible(() -> mode.get() == Mode.FreezeRise)
        .build()
    );
    private final Setting<Boolean> riseFreezeHorizontal = sgGrim.add(new BoolSetting.Builder()
        .name("Rise Freeze Horizontal")
        .description("Freezes X/Z while FreezeRise is active.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.FreezeRise)
        .build()
    );
    private final Setting<Boolean> riseSafeGround = sgGrim.add(new BoolSetting.Builder()
        .name("Rise Safe Ground")
        .description("Sends one onGround=true packet very close to ground in FreezeRise.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.FreezeRise)
        .build()
    );
    private final Setting<Double> riseSafeDistance = sgGrim.add(new DoubleSetting.Builder()
        .name("Rise Safe Distance")
        .description("Ground distance for FreezeRise safe-ground spoof.")
        .defaultValue(0.2)
        .range(0.05, 1.0)
        .sliderRange(0.05, 0.5)
        .visible(() -> mode.get() == Mode.FreezeRise && riseSafeGround.get())
        .build()
    );
    private final Setting<Double> risePreZeroHeight = sgGrim.add(new DoubleSetting.Builder()
        .name("Rise Pre-Zero Height")
        .description("Before rise, starts a short hard-stop stage when ground is this close.")
        .defaultValue(1.4)
        .range(0.1, 6.0)
        .sliderRange(0.2, 4.0)
        .visible(() -> mode.get() == Mode.FreezeRise)
        .build()
    );
    private final Setting<Integer> risePreZeroTicks = sgGrim.add(new meteordevelopment.meteorclient.settings.IntSetting.Builder()
        .name("Rise Pre-Zero Ticks")
        .description("How many ticks to force zero motion before rise starts.")
        .defaultValue(2)
        .range(0, 10)
        .sliderRange(0, 6)
        .visible(() -> mode.get() == Mode.FreezeRise)
        .build()
    );
    private final Setting<Boolean> risePreZeroSync = sgGrim.add(new BoolSetting.Builder()
        .name("Rise Pre-Zero Sync")
        .description("Sends one PositionAndOnGround(false) packet at pre-zero start.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.FreezeRise && risePreZeroTicks.get() > 0)
        .build()
    );

    private final Setting<Boolean> pauseElytra = sgPause.add(new BoolSetting.Builder()
        .name("Pause Elytra")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> pausePacketFly = sgPause.add(new BoolSetting.Builder()
        .name("Pause PacketFly")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> pauseFlight = sgPause.add(new BoolSetting.Builder()
        .name("Pause Flight")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> pauseElytraFly = sgPause.add(new BoolSetting.Builder()
        .name("Pause ElytraFly")
        .defaultValue(true)
        .build()
    );

    private boolean grimCheck;
    private boolean grimS08Check;
    private boolean grimJump;
    private boolean grimReceiveS08;
    private boolean grimJumpSuccess;
    private int grimTicks;
    private boolean grimOneShotSent;
    private boolean packetOneShotSent;
    private boolean replacingPacket;
    private int hoverCycleTick;
    private boolean hoverSyncSent;
    private boolean grimSyncSent;
    private boolean grimGroundSpoofSent;
    private boolean grimElytraPulseSent;
    private int grimElytraWindowLeft;
    private boolean autoEflyTriggered;
    private boolean autoEnabledEfly;
    private int autoEnabledEflyTicks;
    private boolean riseGroundSpoofSent;
    private int risePreZeroLeft;
    private boolean risePreZeroSynced;

    @Override
    public void onActivate() {
        resetGrim();
        replacingPacket = false;
        grimOneShotSent = false;
        packetOneShotSent = false;
        hoverCycleTick = 0;
        hoverSyncSent = false;
        grimSyncSent = false;
        grimGroundSpoofSent = false;
        grimElytraPulseSent = false;
        grimElytraWindowLeft = 0;
        autoEflyTriggered = false;
        autoEnabledEfly = false;
        autoEnabledEflyTicks = 0;
        riseGroundSpoofSent = false;
        risePreZeroLeft = 0;
        risePreZeroSynced = false;
    }

    @Override
    public void onDeactivate() {
        resetGrim();
        replacingPacket = false;
        grimOneShotSent = false;
        packetOneShotSent = false;
        hoverCycleTick = 0;
        hoverSyncSent = false;
        grimSyncSent = false;
        grimGroundSpoofSent = false;
        grimElytraPulseSent = false;
        grimElytraWindowLeft = 0;
        autoEflyTriggered = false;
        autoEnabledEfly = false;
        autoEnabledEflyTicks = 0;
        riseGroundSpoofSent = false;
        risePreZeroLeft = 0;
        risePreZeroSynced = false;
    }

    @Override
    public String getInfoString() {
        return mode.get().name();
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        if (mc.player.isOnGround() || mc.player.fallDistance <= 0) {
            disableAutoEnabledEflyIfNeeded();
            grimOneShotSent = false;
            packetOneShotSent = false;
            hoverCycleTick = 0;
            hoverSyncSent = false;
            grimSyncSent = false;
            grimGroundSpoofSent = false;
            grimElytraPulseSent = false;
            grimElytraWindowLeft = 0;
            autoEflyTriggered = false;
            autoEnabledEfly = false;
            autoEnabledEflyTicks = 0;
            riseGroundSpoofSent = false;
            risePreZeroLeft = 0;
            risePreZeroSynced = false;
        }

        if (mode.get() == Mode.FreezeRise && risePreZeroLeft > 0) {
            mc.player.setVelocity(0, 0, 0);
        }

        // If ElytraFly is currently off, allow re-triggering auto enable.
        if (!Modules.get().isActive(ElytraFlyPlus.class) && !autoEnabledEfly) {
            autoEflyTriggered = false;
        }

        tryAutoEnableEflyNearGround();
        tryAutoDisableEfly();

        if (shouldPause()) {
            resetGrim();
            return;
        }

        if (mode.get() == Mode.GrimSync && grimElytraWindowLeft > 0) {
            if (canPulseElytra()) {
                sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
                if (grimElytraClientFlag.get()) {
                    mc.player.startFallFlying();
                }
            }
            grimElytraWindowLeft--;
        }

        if (mode.get() != Mode.GrimSync) return;

        if (grimReceiveS08) {
            if (mc.player.getVelocity().y > 0.2 && mc.options.jumpKey.isPressed() && !mc.player.isOnGround()) {
                grimJumpSuccess = true;
            }
            if (grimJumpSuccess && ++grimTicks >= 20) {
                resetGrim();
            }
        }

        if (mc.player.fallDistance >= distance.get().floatValue()) {
            grimCheck = true;
        }

        if (mc.player.isOnGround() && mc.player.verticalCollision && grimCheck) {
            grimJump = true;
            grimS08Check = true;
            sendGrimStartFallFlying();
        }
    }

    @EventHandler(priority = 200)
    private void onMove(PlayerMoveEvent event) {
        if (mc.player == null || mc.world == null) return;
        if (shouldPause()) return;

        if (mode.get() == Mode.PacketHover) {
            if (mc.player.fallDistance < distance.get().floatValue()) {
                hoverCycleTick = 0;
                hoverSyncSent = false;
                return;
            }

            double groundDistance = distanceToGround(Math.max(hoverStartHeight.get() + 0.75, landingProbe.get() + 0.75));
            boolean inHoverWindow = groundDistance <= hoverStartHeight.get() && groundDistance > landingProbe.get();
            if (!inHoverWindow) {
                hoverCycleTick = 0;
                hoverSyncSent = false;
                return;
            }

            int cycleLen = hoverHoldTicks.get() + hoverDropTicks.get();
            int cyclePos = hoverCycleTick % cycleLen;
            boolean shouldHold = cyclePos < hoverHoldTicks.get();

            if (hoverFreeze.get() && shouldHold) {
                ((IVec3d) event.movement).setY(0);
                ((IVec3d) event.movement).setXZ(0, 0);
            }

            if (hoverSync.get() && shouldHold && !hoverSyncSent) {
                sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                    mc.player.getX(),
                    mc.player.getY(),
                    mc.player.getZ(),
                    false
                ));
                hoverSyncSent = true;
            }

            if (!shouldHold) {
                hoverSyncSent = false;
            }

            hoverCycleTick++;
            return;
        }

        if (mode.get() == Mode.FreezeRise) {
            if (mc.player.fallDistance < distance.get().floatValue()) {
                riseGroundSpoofSent = false;
                risePreZeroLeft = 0;
                risePreZeroSynced = false;
                return;
            }

            double groundDistance = distanceToGround(Math.max(riseStartHeight.get() + 0.75, landingProbe.get() + 0.75));
            if (groundDistance > riseStartHeight.get()) {
                riseGroundSpoofSent = false;
                risePreZeroLeft = 0;
                risePreZeroSynced = false;
                return;
            }

            if (risePreZeroTicks.get() > 0 && risePreZeroLeft <= 0 && groundDistance <= risePreZeroHeight.get()) {
                risePreZeroLeft = risePreZeroTicks.get();
                risePreZeroSynced = false;
            }

            if (risePreZeroLeft > 0) {
                if (riseFreezeHorizontal.get()) {
                    ((IVec3d) event.movement).setXZ(0, 0);
                }
                ((IVec3d) event.movement).setY(0);

                if (risePreZeroSync.get() && !risePreZeroSynced) {
                    sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                        mc.player.getX(),
                        mc.player.getY(),
                        mc.player.getZ(),
                        false
                    ));
                    risePreZeroSynced = true;
                }

                risePreZeroLeft--;
                return;
            }

            if (riseFreezeHorizontal.get()) {
                ((IVec3d) event.movement).setXZ(0, 0);
            }

            double currentY = event.movement.y;
            double cap = Math.abs(riseCap.get());
            double rise = Math.min(Math.abs(riseSpeed.get()), cap);
            double minVisibleRise = Math.min(0.01, cap);
            rise = Math.max(rise, minVisibleRise);
            if (currentY < 0) {
                rise = Math.min(cap, rise + Math.abs(currentY));
            }
            ((IVec3d) event.movement).setY(rise);

            if (riseSafeGround.get()) {
                if (!riseGroundSpoofSent && groundDistance <= riseSafeDistance.get() && !mc.player.isOnGround()) {
                    sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                        mc.player.getX(),
                        mc.player.getY(),
                        mc.player.getZ(),
                        true
                    ));
                    riseGroundSpoofSent = true;
                }
                if (groundDistance > riseSafeDistance.get()) {
                    riseGroundSpoofSent = false;
                }
            }
            return;
        }

        if (mode.get() != Mode.GrimSync) return;

        if (!isGrimHandlingActive()) return;

        double groundDistance = distanceToGround(Math.max(grimStartHeight.get() + 0.75, landingProbe.get() + 0.75));

        if (grimElytraPulse.get() && !grimElytraPulseSent && groundDistance <= grimElytraDistance.get() && canPulseElytra()) {
            sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
            if (grimElytraClientFlag.get()) {
                mc.player.startFallFlying();
            }
            grimElytraPulseSent = true;
        }

        if (grimElytraPulse.get() && groundDistance <= grimElytraWindowHeight.get() && grimElytraWindowLeft <= 0) {
            grimElytraWindowLeft = grimElytraWindowTicks.get();
        }

        if (grimSafeGround.get() && !grimGroundSpoofSent && groundDistance <= grimSafeDistance.get() && !mc.player.isOnGround()) {
            sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                mc.player.getX(),
                mc.player.getY(),
                mc.player.getZ(),
                true
            ));
            grimGroundSpoofSent = true;
        }

        if (groundDistance > grimStartHeight.get()) return;

        if (freezeMovement.get()) {
            ((IVec3d) event.movement).setY(0);
            ((IVec3d) event.movement).setXZ(0, 0);
        }

        if (syncFalseGround.get() && !grimSyncSent && isAboutToLand()) {
            sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                mc.player.getX(),
                mc.player.getY(),
                mc.player.getZ(),
                false
            ));
            grimSyncSent = true;
        }
    }

    @EventHandler
    private void onPacketSend(PacketEvent.Send event) {
        if (mc.player == null || mc.world == null) return;
        if (shouldPause()) return;
        if (!(event.packet instanceof PlayerMoveC2SPacket packet)) return;

        if (mode.get() == Mode.Packet) {
            if (replacingPacket) return;
            if (mc.player.fallDistance < distance.get().floatValue()) return;
            if (packetOneShotSent || !isAboutToLand()) return;

            event.cancel();
            replacingPacket = true;
            sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                packet.getX(mc.player.getX()),
                packet.getY(mc.player.getY()),
                packet.getZ(mc.player.getZ()),
                true
            ));
            replacingPacket = false;
            packetOneShotSent = true;
            return;
        }

        if (mode.get() == Mode.GrimSync && grimJump && packet.changesPosition()) {
            grimJump = false;
        }
    }

    @EventHandler
    private void onPacketReceive(PacketEvent.Receive event) {
        if (mode.get() != Mode.GrimSync) return;
        if (mc.player == null || mc.world == null) return;
        if (shouldPause()) return;
        if (!(event.packet instanceof PlayerPositionLookS2CPacket)) return;

        if (grimS08Check) {
            grimReceiveS08 = true;
        }
    }

    private boolean isGrimHandlingActive() {
        if (!grimCheck) return false;
        if (mc.player.fallDistance >= distance.get().floatValue()) return true;
        return grimS08Check || grimReceiveS08;
    }

    private boolean shouldPause() {
        if (mc.player == null || mc.world == null) return true;
        if (pauseElytra.get() && hasElytra()) return true;
        if (pauseElytraFly.get() && Modules.get().isActive(ElytraFlyPlus.class)) return true;
        if (pauseFlight.get() && Modules.get().isActive(FlightPlus.class)) return true;
        return pausePacketFly.get() && Modules.get().isActive(PacketFly.class);
    }

    private boolean hasElytra() {
        for (ItemStack stack : mc.player.getArmorItems()) {
            if (stack.getItem() == Items.ELYTRA) return true;
        }
        return false;
    }

    private void resetGrim() {
        grimCheck = false;
        grimS08Check = false;
        grimJump = false;
        grimReceiveS08 = false;
        grimJumpSuccess = false;
        grimTicks = 0;
        grimOneShotSent = false;
        grimSyncSent = false;
        grimGroundSpoofSent = false;
        grimElytraPulseSent = false;
        grimElytraWindowLeft = 0;
        risePreZeroLeft = 0;
        risePreZeroSynced = false;
    }

    private boolean canPulseElytra() {
        return !mc.player.getAbilities().flying
            && !mc.player.hasVehicle()
            && !mc.player.isClimbing()
            && !mc.player.isOnGround();
    }

    private void tryAutoEnableEflyNearGround() {
        if (mc.player == null || mc.world == null) return;
        if (mode.get() != Mode.GrimSync) return;
        if (!autoEnableEfly.get()) return;
        if (autoEflyTriggered) return;
        if (mc.player.isOnGround() || mc.player.getVelocity().y >= 0) return;

        double threshold = autoEflyHeight.get();
        double searchDistance = Math.max(20.0, threshold + 2.0);
        double groundDistance = distanceToGround(searchDistance);
        if (groundDistance > threshold) return;

        if (!Modules.get().isActive(ElytraFlyPlus.class)) {
            Modules.get().get(ElytraFlyPlus.class).toggle();
            autoEnabledEfly = true;
            autoEnabledEflyTicks = 0;
        }
        autoEflyTriggered = true;
    }


    private void tryAutoDisableEfly() {
        if (!autoDisableEfly.get()) return;
        if (!autoEnabledEfly) return;

        autoEnabledEflyTicks++;

        if (mc.player.isOnGround() || mc.player.fallDistance <= 0 || autoEnabledEflyTicks >= autoDisableMaxTicks.get()) {
            disableAutoEnabledEflyIfNeeded();
            autoEnabledEfly = false;
            autoEnabledEflyTicks = 0;
            autoEflyTriggered = false;
        }
    }

    private void disableAutoEnabledEflyIfNeeded() {
        if (autoEnabledEfly && Modules.get().isActive(ElytraFlyPlus.class)) {
            Modules.get().get(ElytraFlyPlus.class).toggle();
        }
        if (!Modules.get().isActive(ElytraFlyPlus.class)) {
            autoEflyTriggered = false;
        }
    }

    private void sendGrimStartFallFlying() {
        try {
            sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
        } catch (Throwable ignored) {
        }
    }

    private boolean isAboutToLand() {
        if (mc.player == null || mc.world == null) return false;
        if (mc.player.isOnGround()) return false;
        if (mc.player.getVelocity().y >= 0) return false;
        double probe = landingProbe.get();
        return !mc.world.isSpaceEmpty(mc.player, mc.player.getBoundingBox().offset(0, -probe, 0));
    }

    private double distanceToGround(double maxDistance) {
        if (mc.player == null || mc.world == null) return maxDistance;
        if (mc.player.isOnGround()) return 0;

        double step = 0.05;
        for (double d = step; d <= maxDistance; d += step) {
            if (!mc.world.isSpaceEmpty(mc.player, mc.player.getBoundingBox().offset(0, -d, 0))) {
                return d;
            }
        }
        return maxDistance + step;
    }

    public enum Mode {
        Packet,
        GrimSync,
        PacketHover,
        FreezeRise
    }
}
