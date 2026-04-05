package kassuk.addon.blackout.modules;

import kassuk.addon.blackout.BlackOut;
import kassuk.addon.blackout.BlackOutModule;
import kassuk.addon.blackout.enums.RotationType;
import kassuk.addon.blackout.managers.Managers;
import kassuk.addon.blackout.utils.MovementUtils;
import kassuk.addon.blackout.utils.RotationUtils;
import meteordevelopment.meteorclient.events.entity.player.PlayerMoveEvent;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Objects;

public class Follower extends BlackOutModule {
    public Follower() {
        super(BlackOut.BLACKOUT, "Follower", "Automatically follows the selected player target.");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRotation = settings.createGroup("Rotation");
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>()
        .name("Mode")
        .description("How targets are prioritized.")
        .defaultValue(Mode.LowestDistance)
        .build()
    );
    private final Setting<Double> range = sgGeneral.add(new DoubleSetting.Builder()
        .name("Range")
        .description("Maximum target range.")
        .defaultValue(50)
        .min(1)
        .sliderRange(1, 100)
        .build()
    );
    private final Setting<Double> speed = sgGeneral.add(new DoubleSetting.Builder()
        .name("Speed")
        .description("Follow movement speed.")
        .defaultValue(0.2873)
        .min(0)
        .sliderRange(0, 1)
        .build()
    );
    private final Setting<Double> keepDistance = sgGeneral.add(new DoubleSetting.Builder()
        .name("Keep Distance")
        .description("Stops moving when closer than this distance.")
        .defaultValue(2.0)
        .min(0)
        .sliderRange(0, 8)
        .build()
    );
    private final Setting<Boolean> onlyElytraFly = sgGeneral.add(new BoolSetting.Builder()
        .name("Only ElytraFly")
        .description("Only follows while ElytraFly+ is active.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Double> stepCooldown = sgGeneral.add(new DoubleSetting.Builder()
        .name("Step Cooldown")
        .description("Seconds between movement step assists.")
        .defaultValue(0.1)
        .min(0)
        .sliderRange(0, 1)
        .build()
    );
    private final Setting<Double> reverseStepCooldown = sgGeneral.add(new DoubleSetting.Builder()
        .name("Reverse Step Cooldown")
        .description("Seconds between reverse step assists.")
        .defaultValue(0.1)
        .min(0)
        .sliderRange(0, 1)
        .build()
    );

    private final Setting<Boolean> rotate = sgRotation.add(new BoolSetting.Builder()
        .name("Rotate")
        .description("Rotates towards the followed target.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> render = sgRender.add(new BoolSetting.Builder()
        .name("Render")
        .description("Renders the selected target.")
        .defaultValue(true)
        .build()
    );
    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>()
        .name("Shape Mode")
        .description("How the target box is rendered.")
        .defaultValue(ShapeMode.Both)
        .visible(render::get)
        .build()
    );
    private final Setting<SettingColor> sideColor = sgRender.add(new ColorSetting.Builder()
        .name("Side Color")
        .description("Color of the target fill.")
        .defaultValue(new SettingColor(160, 0, 225, 50))
        .visible(render::get)
        .build()
    );
    private final Setting<SettingColor> lineColor = sgRender.add(new ColorSetting.Builder()
        .name("Line Color")
        .description("Color of the target outline.")
        .defaultValue(new SettingColor(255, 255, 255, 120))
        .visible(render::get)
        .build()
    );

    private PlayerEntity target;
    private float guideYaw;
    private float guidePitch;
    private long lastStep;
    private long lastReverse;

    @Override
    public void onDeactivate() {
        target = null;
        guideYaw = 0;
        guidePitch = 0;
        Managers.ROTATION.end(Objects.hash(name + "-follow"));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || !canFollow()) {
            target = null;
            return;
        }

        if (target != null && !isValidTarget(target)) target = null;
        if (target == null) target = findTarget();

        if (target != null) {
            guideYaw = (float) RotationUtils.getYaw(mc.player.getPos(), target.getPos());
            guidePitch = (float) RotationUtils.getPitch(mc.player.getEyePos(), getFollowAimPos(target));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onMove(PlayerMoveEvent event) {
        if (mc.player == null || mc.world == null || target == null || !canFollow()) return;
        if (!isValidTarget(target)) {
            target = null;
            return;
        }

        Vec3d followPos = target.getPos();
        guideYaw = (float) RotationUtils.getYaw(mc.player.getPos(), followPos);
        guidePitch = (float) RotationUtils.getPitch(mc.player.getEyePos(), getFollowAimPos(target));
        if (mc.player.getPos().distanceTo(followPos) <= keepDistance.get()) return;

        MovementUtils.moveTowards(
            event.movement,
            speed.get(),
            followPos,
            System.currentTimeMillis() - lastStep > stepCooldown.get() * 1000 ? 2 : 0,
            System.currentTimeMillis() - lastReverse > reverseStepCooldown.get() * 1000 ? 3 : 0
        );

        if (event.movement.y >= 0.6) lastStep = System.currentTimeMillis();
        if (event.movement.y <= -0.6) lastReverse = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.world == null || target == null) return;

        if (rotate.get()) {
            Managers.ROTATION.start(target.getBoundingBox(), getHitVec(target), priority, RotationType.Other, Objects.hash(name + "-follow"));
        }

        if (render.get()) {
            event.renderer.box(target.getBoundingBox(), sideColor.get(), lineColor.get(), shapeMode.get(), 0);
        }
    }

    private boolean canFollow() {
        if (mc.player == null || mc.world == null) return false;
        if (!onlyElytraFly.get()) return true;

        ElytraFlyPlus elytraFly = Modules.get().get(ElytraFlyPlus.class);
        return elytraFly != null && elytraFly.isActive();
    }

    public boolean isGuiding() {
        return isActive() && mc.player != null && mc.world != null && target != null && isValidTarget(target) && canFollow();
    }

    public float getGuideYaw() {
        return isGuiding() ? guideYaw : (mc.player != null ? mc.player.getYaw() : 0);
    }

    public float getGuidePitch() {
        return isGuiding() ? guidePitch : 0;
    }

    private PlayerEntity findTarget() {
        PlayerEntity bestTarget = null;

        for (PlayerEntity player : mc.world.getPlayers()) {
            if (!isValidTarget(player)) continue;

            if (bestTarget == null) {
                bestTarget = player;
                continue;
            }

            double distance = mc.player.squaredDistanceTo(player);
            double bestDistance = mc.player.squaredDistanceTo(bestTarget);
            float health = player.getHealth() + player.getAbsorptionAmount();
            float bestHealth = bestTarget.getHealth() + bestTarget.getAbsorptionAmount();

            switch (mode.get()) {
                case LowestDistance -> {
                    if (distance < bestDistance) bestTarget = player;
                }
                case LowestHealth -> {
                    if (health < bestHealth || (health == bestHealth && distance < bestDistance)) {
                        bestTarget = player;
                    }
                }
            }
        }

        return bestTarget;
    }

    private boolean isValidTarget(PlayerEntity player) {
        if (player == null || !player.isAlive() || player == mc.player || player.isSpectator()) return false;
        if (Friends.get().isFriend(player)) return false;

        return mc.player.distanceTo(player) <= range.get();
    }

    private Vec3d getHitVec(Entity entity) {
        Vec3d eyePos = mc.player.getEyePos();
        Box box = entity.getBoundingBox();

        double targetY = box.minY + entity.getHeight() * 0.5;
        double closestX = MathHelper.clamp(eyePos.x, box.minX, box.maxX);
        double closestZ = MathHelper.clamp(eyePos.z, box.minZ, box.maxZ);

        return new Vec3d(closestX, targetY, closestZ);
    }

    private Vec3d getFollowAimPos(PlayerEntity player) {
        return player.getPos().add(0, player.getHeight() * 0.5, 0);
    }

    public enum Mode {
        LowestDistance,
        LowestHealth
    }
}

