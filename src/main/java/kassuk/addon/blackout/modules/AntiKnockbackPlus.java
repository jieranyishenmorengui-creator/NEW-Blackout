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
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.FishingBobberEntity;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;

public class AntiKnockbackPlus extends BlackOutModule {
    public AntiKnockbackPlus() {
        super(BlackOut.BLACKOUT, "Anti Knockback+", "Velocity-style anti knockback with optional PacketFly-like sync.");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgPause = settings.createGroup("Pause");
    private final SettingGroup sgPacket = settings.createGroup("Packet Sync");

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("Mode")
        .description("Plain scales/cancels knockback, Grim/Wall adds delayed PacketFly-like sync behavior.")
        .defaultValue(Mode.Plain)
        .build()
    );
    private final Setting<Boolean> cancelAll = sgGeneral.add(new BoolSetting.Builder()
        .name("Cancel All")
        .description("Fully cancel velocity effects.")
        .defaultValue(true)
        .visible(() -> mode.get() != Mode.None)
        .build()
    );
    private final Setting<Double> horizontal = sgGeneral.add(new DoubleSetting.Builder()
        .name("Horizontal")
        .description("Horizontal knockback multiplier in percent.")
        .defaultValue(0)
        .range(0, 100)
        .sliderRange(0, 100)
        .visible(() -> mode.get() != Mode.None && !cancelAll.get())
        .build()
    );
    private final Setting<Double> vertical = sgGeneral.add(new DoubleSetting.Builder()
        .name("Vertical")
        .description("Vertical knockback multiplier in percent.")
        .defaultValue(0)
        .range(0, 100)
        .sliderRange(0, 100)
        .visible(() -> mode.get() != Mode.None && !cancelAll.get())
        .build()
    );
    private final Setting<Boolean> handleVelocity = sgGeneral.add(new BoolSetting.Builder()
        .name("Handle Velocity")
        .description("Handle EntityVelocityUpdate packets.")
        .defaultValue(true)
        .visible(() -> mode.get() != Mode.None)
        .build()
    );
    private final Setting<Boolean> handleExplosions = sgGeneral.add(new BoolSetting.Builder()
        .name("Handle Explosions")
        .description("Handle Explosion velocity.")
        .defaultValue(false)
        .visible(() -> mode.get() != Mode.None)
        .build()
    );
    private final Setting<Boolean> fishBob = sgGeneral.add(new BoolSetting.Builder()
        .name("No Fish Bob")
        .description("Cancels fishing hook pull packets targeting the player.")
        .defaultValue(true)
        .visible(() -> mode.get() != Mode.None)
        .build()
    );

    private final Setting<Integer> lagPause = sgPacket.add(new IntSetting.Builder()
        .name("Lag Pause")
        .description("Milliseconds to wait after lagback before sync logic can trigger.")
        .defaultValue(50)
        .min(0)
        .sliderRange(0, 500)
        .visible(() -> mode.get() == Mode.Grim || mode.get() == Mode.Wall)
        .build()
    );
    private final Setting<Boolean> packetSync = sgPacket.add(new BoolSetting.Builder()
        .name("Packet Sync")
        .description("Send one packet-sync move when a Grim/Wall trigger happens.")
        .defaultValue(true)
        .visible(() -> mode.get() == Mode.Grim || mode.get() == Mode.Wall)
        .build()
    );
    private final Setting<Boolean> falseGround = sgPacket.add(new BoolSetting.Builder()
        .name("False Ground")
        .description("Use onGround=false in packet sync.")
        .defaultValue(false)
        .visible(() -> (mode.get() == Mode.Grim || mode.get() == Mode.Wall) && packetSync.get())
        .build()
    );
    private final Setting<Integer> syncCooldown = sgPacket.add(new IntSetting.Builder()
        .name("Sync Cooldown")
        .description("Minimum ticks between packet-sync sends.")
        .defaultValue(2)
        .min(0)
        .sliderRange(0, 20)
        .visible(() -> (mode.get() == Mode.Grim || mode.get() == Mode.Wall) && packetSync.get())
        .build()
    );

    private final Setting<Boolean> whileLiquid = sgPause.add(new BoolSetting.Builder()
        .name("While Liquid")
        .description("Apply anti-knockback while in liquids.")
        .defaultValue(false)
        .build()
    );
    private final Setting<Boolean> whileElytra = sgPause.add(new BoolSetting.Builder()
        .name("While Elytra")
        .description("Apply anti-knockback while elytra flying.")
        .defaultValue(false)
        .build()
    );
    private final Setting<Boolean> pausePacketFly = sgPause.add(new BoolSetting.Builder()
        .name("Pause PacketFly")
        .description("Disables anti-knockback while PacketFly is active.")
        .defaultValue(false)
        .build()
    );
    private final Setting<Boolean> hoverLock = sgPacket.add(new BoolSetting.Builder()
        .name("Hover Lock")
        .description("When PacketFly is hovering, fully freeze against knockback for a few ticks.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> hoverOnlyIdle = sgPacket.add(new BoolSetting.Builder()
        .name("Hover Only Idle")
        .description("Only apply hover lock when PacketFly reports not moving.")
        .defaultValue(true)
        .visible(hoverLock::get)
        .build()
    );
    private final Setting<Integer> hoverLockTicks = sgPacket.add(new IntSetting.Builder()
        .name("Hover Lock Ticks")
        .description("How long to keep hard freeze after receiving knockback.")
        .defaultValue(4)
        .range(1, 20)
        .sliderRange(1, 10)
        .visible(hoverLock::get)
        .build()
    );
    private final Setting<Boolean> hoverForceSync = sgPacket.add(new BoolSetting.Builder()
        .name("Hover Force Sync")
        .description("Sends PositionAndOnGround packets every lock tick to keep server in sync.")
        .defaultValue(true)
        .visible(hoverLock::get)
        .build()
    );
    private final Setting<Boolean> hitLock = sgPacket.add(new BoolSetting.Builder()
        .name("Hit Lock")
        .description("After knockback packets, hard lock movement for a few ticks.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Integer> hitLockTicks = sgPacket.add(new IntSetting.Builder()
        .name("Hit Lock Ticks")
        .description("How long to force zero motion after knockback packet.")
        .defaultValue(2)
        .range(1, 20)
        .sliderRange(1, 8)
        .visible(hitLock::get)
        .build()
    );

    private int ticks;
    private int lastSyncTick;
    private long lastLagbackMs;
    private boolean syncFlag;
    private int hoverLockUntilTick;
    private int hitLockUntilTick;

    @Override
    public void onActivate() {
        ticks = 0;
        lastSyncTick = -999;
        lastLagbackMs = 0;
        syncFlag = false;
        hoverLockUntilTick = -1;
        hitLockUntilTick = -1;
    }

    @EventHandler
    private void onTickPre(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null) return;
        if (isHoverLocked() || isHitLocked()) {
            mc.player.setVelocity(0, 0, 0);
        }
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        ticks++;
        if (mc.player == null || mc.world == null) return;

        if (isHoverLocked()) {
            mc.player.setVelocity(0, 0, 0);
            if (hoverForceSync.get()) {
                sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
                    mc.player.getX(),
                    mc.player.getY(),
                    mc.player.getZ(),
                    !falseGround.get() && mc.player.isOnGround()
                ));
            }
        }

        if (isHitLocked()) {
            mc.player.setVelocity(0, 0, 0);
        }

        if (!syncFlag) return;
        if (!packetSync.get()) {
            syncFlag = false;
            return;
        }
        if (ticks - lastSyncTick < syncCooldown.get()) return;

        sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(
            mc.player.getX(),
            mc.player.getY(),
            mc.player.getZ(),
            !falseGround.get() && mc.player.isOnGround()
        ));

        lastSyncTick = ticks;
        syncFlag = false;
    }

    @EventHandler
    private void onMove(PlayerMoveEvent event) {
        if (mc.player == null || mc.world == null) return;
        if (!isHoverLocked() && !isHitLocked()) return;

        ((IVec3d) event.movement).setXZ(0, 0);
        ((IVec3d) event.movement).setY(0);
    }

    @EventHandler
    private void onReceive(PacketEvent.Receive event) {
        if (mc.player == null || mc.world == null) return;
        if (mode.get() == Mode.None) return;
        if (isPaused()) return;

        if (event.packet instanceof PlayerPositionLookS2CPacket) {
            lastLagbackMs = System.currentTimeMillis();
            return;
        }

        if (fishBob.get() && event.packet instanceof EntityStatusS2CPacket statusPacket && statusPacket.getStatus() == 31) {
            Entity entity = statusPacket.getEntity(mc.world);
            if (entity instanceof FishingBobberEntity hook && hook.getHookedEntity() == mc.player) {
                event.cancel();
                return;
            }
        }

        if (handleVelocity.get() && event.packet instanceof EntityVelocityUpdateS2CPacket packet) {
            if (packet.getEntityId() == mc.player.getId()) {
                event.cancel();
                if (shouldUseHoverLock()) {
                    startHoverLock();
                    startHitLock();
                    return;
                }
                applyVelocity(packet.getVelocityX() / 8000.0, packet.getVelocityY() / 8000.0, packet.getVelocityZ() / 8000.0);
                maybeFlagSync(packet.getVelocityX() / 8000.0, packet.getVelocityZ() / 8000.0);
                startHitLock();
            }
            return;
        }

        if (handleExplosions.get() && event.packet instanceof ExplosionS2CPacket packet) {
            if (packet.getPlayerVelocityX() != 0 || packet.getPlayerVelocityY() != 0 || packet.getPlayerVelocityZ() != 0) {
                event.cancel();
                if (shouldUseHoverLock()) {
                    startHoverLock();
                    startHitLock();
                    return;
                }
                applyVelocity(packet.getPlayerVelocityX(), packet.getPlayerVelocityY(), packet.getPlayerVelocityZ());
                maybeFlagSync(packet.getPlayerVelocityX(), packet.getPlayerVelocityZ());
                startHitLock();
            }
        }
    }

    private boolean isPaused() {
        if (!whileLiquid.get() && (mc.player.isTouchingWater() || mc.player.isSubmergedInWater() || mc.player.isInLava())) return true;
        if (!whileElytra.get() && mc.player.isFallFlying()) return true;
        return pausePacketFly.get() && Modules.get().isActive(PacketFly.class);
    }

    private void applyVelocity(double x, double y, double z) {
        if (cancelAll.get()) return;

        double h = horizontal.get() / 100.0;
        double v = vertical.get() / 100.0;
        mc.player.addVelocity(x * h, y * v, z * h);
    }

    private void maybeFlagSync(double x, double z) {
        if (!packetSync.get()) return;
        if (mode.get() != Mode.Grim && mode.get() != Mode.Wall) return;
        if (System.currentTimeMillis() - lastLagbackMs < lagPause.get()) return;
        if (x == 0 && z == 0) return;

        boolean inside = isInsideBlock();
        if (mode.get() == Mode.Grim) {
            if (inside) syncFlag = true;
            return;
        }

        if (mode.get() == Mode.Wall && inside) {
            syncFlag = true;
        }
    }

    private boolean isInsideBlock() {
        return !mc.world.isSpaceEmpty(mc.player, mc.player.getBoundingBox().contract(0.0625, 0.0, 0.0625));
    }

    private boolean shouldUseHoverLock() {
        if (!hoverLock.get()) return false;
        if (!Modules.get().isActive(PacketFly.class)) return false;
        PacketFly packetFly = Modules.get().get(PacketFly.class);
        return !hoverOnlyIdle.get() || !packetFly.moving;
    }

    private void startHoverLock() {
        hoverLockUntilTick = ticks + hoverLockTicks.get();
        mc.player.setVelocity(0, 0, 0);
        if (packetSync.get()) {
            syncFlag = true;
        }
    }

    private void startHitLock() {
        if (!hitLock.get()) return;
        hitLockUntilTick = ticks + hitLockTicks.get();
        mc.player.setVelocity(0, 0, 0);
        if (packetSync.get() && (mode.get() == Mode.Grim || mode.get() == Mode.Wall)) {
            syncFlag = true;
        }
    }

    private boolean isHoverLocked() {
        return ticks <= hoverLockUntilTick;
    }

    private boolean isHitLocked() {
        return ticks <= hitLockUntilTick;
    }

    @Override
    public String getInfoString() {
        return mode.get().name();
    }

    public enum Mode {
        Plain,
        Grim,
        Wall,
        None
    }
}

