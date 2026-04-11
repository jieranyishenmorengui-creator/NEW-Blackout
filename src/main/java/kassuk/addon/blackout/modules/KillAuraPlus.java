package kassuk.addon.blackout.modules;

import kassuk.addon.blackout.BlackOut;
import kassuk.addon.blackout.BlackOutModule;
import kassuk.addon.blackout.enums.RotationType;
import kassuk.addon.blackout.enums.SwingHand;
import kassuk.addon.blackout.enums.SwingState;
import kassuk.addon.blackout.enums.SwingType;
import kassuk.addon.blackout.managers.Managers;
import kassuk.addon.blackout.utils.ExtrapolationUtils;
import kassuk.addon.blackout.utils.RotationUtils;
import kassuk.addon.blackout.utils.SettingUtils;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.friends.Friends;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.SlimeEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.passive.WanderingTraderEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.*;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * @author OLEPOSSU
 * GhostHand logic adaptation.
 */

public class KillAuraPlus extends BlackOutModule {
    public KillAuraPlus() {
        super(BlackOut.BLACKOUT, "Kill Aura+", "Aura-style KillAura with target filters and movement prediction.");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgTarget = settings.createGroup("Target");
    private final SettingGroup sgRotate = settings.createGroup("Rotate");

    // -------------------------- GHOSTHAND SETTINGS --------------------------
    private final Setting<SwitchMode> autoSwitch = sgGeneral.add(new EnumSetting.Builder<SwitchMode>()
        .name("AutoSwitch")
        .description("Automatically switches to the best weapon.")
        .defaultValue(SwitchMode.Silent)
        .build()
    );
    // -----------------------------------------------------------------------

    private final Setting<Double> range = sgGeneral.add(new DoubleSetting.Builder()
        .name("Range")
        .description("Attack range.")
        .defaultValue(4.5)
        .min(0.1)
        .sliderRange(0.1, 7.0)
        .build()
    );
    private final Setting<Double> targetRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("Target Range")
        .description("Range used to pre-select a target before it enters attack range.")
        .defaultValue(8.0)
        .min(0.1)
        .sliderRange(0.1, 14.0)
        .build()
    );
    private final Setting<CooldownMode> cooldownMode = sgGeneral.add(new EnumSetting.Builder<CooldownMode>()
        .name("Cooldown Mode")
        .description("Attack timing mode.")
        .defaultValue(CooldownMode.Delay)
        .build()
    );
    private final Setting<Boolean> reset = sgGeneral.add(new BoolSetting.Builder()
        .name("Reset")
        .description("Reset delay timer after each attack.")
        .defaultValue(true)
        .visible(() -> cooldownMode.get() == CooldownMode.Delay)
        .build()
    );
    private final Setting<Double> hurtTime = sgGeneral.add(new DoubleSetting.Builder()
        .name("Hurt Time")
        .description("Maximum target hurtTime allowed before attacking.")
        .defaultValue(10)
        .min(0)
        .sliderRange(0, 10)
        .build()
    );
    private final Setting<Double> cooldown = sgGeneral.add(new DoubleSetting.Builder()
        .name("Cooldown")
        .description("Attack cooldown multiplier.")
        .defaultValue(0.55)
        .min(0)
        .sliderRange(0, 1)
        .build()
    );
    private final Setting<Double> wallRange = sgGeneral.add(new DoubleSetting.Builder()
        .name("Wall Range")
        .description("Max hit range when target is behind walls.")
        .defaultValue(4.5)
        .min(0.1)
        .sliderRange(0.1, 7.0)
        .build()
    );
    private final Setting<Boolean> whileUsing = sgGeneral.add(new BoolSetting.Builder()
        .name("While Using")
        .description("Attack while using items.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Weapon> weapon = sgGeneral.add(new EnumSetting.Builder<Weapon>()
        .name("Weapon")
        .description("Required weapon type for attacks.")
        .defaultValue(Weapon.Sword)
        .build()
    );
    private final Setting<Boolean> weaponOnly = sgGeneral.add(new BoolSetting.Builder()
        .name("Weapon Only")
        .description("Only attack when the selected weapon type is in main hand.")
        .defaultValue(true)
        .build()
    );
    private final Setting<TargetMode> targetMode = sgGeneral.add(new EnumSetting.Builder<TargetMode>()
        .name("Target Mode")
        .description("How targets are prioritized.")
        .defaultValue(TargetMode.Distance)
        .build()
    );
    private final Setting<Boolean> swing = sgGeneral.add(new BoolSetting.Builder()
        .name("Swing")
        .description("Renders swing animation when attacking an entity.")
        .defaultValue(true)
        .build()
    );
    private final Setting<SwingHand> swingHand = sgGeneral.add(new EnumSetting.Builder<SwingHand>()
        .name("Swing Hand")
        .description("Which hand should be swung.")
        .defaultValue(SwingHand.RealHand)
        .visible(swing::get)
        .build()
    );

    private final Setting<Boolean> players = sgTarget.add(new BoolSetting.Builder()
        .name("Players")
        .description("Target players.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> armorLow = sgTarget.add(new BoolSetting.Builder()
        .name("Armor Low")
        .description("Prioritize players with low armor durability.")
        .defaultValue(true)
        .visible(players::get)
        .build()
    );
    private final Setting<Boolean> mobs = sgTarget.add(new BoolSetting.Builder()
        .name("Mobs")
        .description("Target hostile mobs.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> animals = sgTarget.add(new BoolSetting.Builder()
        .name("Animals")
        .description("Target animals.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> villagers = sgTarget.add(new BoolSetting.Builder()
        .name("Villagers")
        .description("Target villagers and wandering traders.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> slimes = sgTarget.add(new BoolSetting.Builder()
        .name("Slimes")
        .description("Target slimes.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> rotate = sgRotate.add(new BoolSetting.Builder()
        .name("Rotate")
        .description("Rotate to the target before attacking.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Boolean> checkFov = sgRotate.add(new BoolSetting.Builder()
        .name("Only Looking")
        .description("Only attack when target is inside FOV.")
        .defaultValue(true)
        .visible(rotate::get)
        .build()
    );
    private final Setting<Double> fov = sgRotate.add(new DoubleSetting.Builder()
        .name("Fov")
        .description("FOV limit in degrees.")
        .defaultValue(90)
        .min(0)
        .sliderRange(0, 360)
        .visible(() -> rotate.get() && checkFov.get())
        .build()
    );
    private final Setting<Boolean> prediction = sgRotate.add(new BoolSetting.Builder()
        .name("Movement Prediction")
        .description("Predicts movement before rotating/attacking.")
        .defaultValue(true)
        .build()
    );
    private final Setting<Integer> predictionTicks = sgRotate.add(new IntSetting.Builder()
        .name("Prediction Ticks")
        .description("How many ticks ahead to predict.")
        .defaultValue(2)
        .range(0, 12)
        .sliderRange(0, 12)
        .visible(() -> rotate.get() && prediction.get())
        .build()
    );
    private final Setting<Integer> smoothening = sgRotate.add(new IntSetting.Builder()
        .name("Prediction Smooth")
        .description("Motion smoothing samples for player extrapolation.")
        .defaultValue(3)
        .range(1, 20)
        .sliderRange(1, 20)
        .visible(() -> rotate.get() && prediction.get())
        .build()
    );

    private LivingEntity target;
    private long lastAttackTime;

    @EventHandler
    private void onRender(Render3DEvent event) {
        if (mc.player == null || mc.world == null || mc.player.isDead()) return;

        LivingEntity attackTarget = getTarget(range.get());
        if (attackTarget == null) {
            target = getTarget(targetRange.get());
            return;
        }

        target = attackTarget;

        Box predictedBox = getPredictedBox(target);
        Vec3d attackVec = getAttackVec(predictedBox);

        if (rotate.get()) {
            if (checkFov.get() && !inFov(attackVec)) return;

            boolean rotated = !SettingUtils.shouldRotate(RotationType.Attacking)
                || Managers.ROTATION.start(predictedBox, attackVec, priority, RotationType.Attacking, Objects.hash(name + "-attacking"));
            if (!rotated) return;
        }

        boolean attacked = attack(target);

        if (rotate.get()) {
            Managers.ROTATION.end(Objects.hash(name + "-attacking"));
        }

        if (!attacked) {
            target = null;
        }
    }

    // ========================== 鬼手攻击核心 ==========================
    private boolean attack(LivingEntity entity) {
        int prevSlot = -1;
        boolean switched = false;
        boolean hasWeapon = itemInHand();

        // 鬼手静默切剑
        if (autoSwitch.get() != SwitchMode.None && !hasWeapon) {
            Predicate<ItemStack> predicate = getWeaponPredicate();
            FindItemResult res = InvUtils.findInHotbar(predicate);

            if (res.found()) {
                prevSlot = mc.player.getInventory().selectedSlot;
                switchToSlot(res.slot());
                hasWeapon = itemInHand();
                switched = true;
            }
        }

        // 仅在开启 Weapon Only 时强制要求持有武器。
        if (weaponOnly.get() && !hasWeapon) {
            restoreSilentSlot(prevSlot, switched);
            return false;
        }

        if (!canAttackNow(entity)) {
            restoreSilentSlot(prevSlot, switched);
            return false;
        }

        // 攻击发包
        SettingUtils.swing(SwingState.Pre, SwingType.Attacking, Hand.MAIN_HAND);
        sendPacket(PlayerInteractEntityC2SPacket.attack(entity, mc.player.isSneaking()));
        mc.player.resetLastAttackedTicks();
        SettingUtils.swing(SwingState.Post, SwingType.Attacking, Hand.MAIN_HAND);

        if (swing.get()) clientSwing(swingHand.get(), Hand.MAIN_HAND);

        // 切回原物品
        restoreSilentSlot(prevSlot, switched);

        if (cooldownMode.get() == CooldownMode.Delay && reset.get()) {
            lastAttackTime = System.currentTimeMillis();
        }

        return true;
    }
    // ================================================================

    private Predicate<ItemStack> getWeaponPredicate() {
        return switch (weapon.get()) {
            case Axe -> stack -> stack.getItem() instanceof AxeItem;
            case Sword -> stack -> stack.getItem() instanceof SwordItem;
            case Mace -> stack -> stack.getItem() instanceof MaceItem;
            case Trident -> stack -> stack.getItem() instanceof TridentItem;
            case All -> stack -> stack.getItem() instanceof SwordItem || stack.getItem() instanceof AxeItem || stack.getItem() instanceof MaceItem || stack.getItem() instanceof TridentItem;
            default -> o -> true;
        };
    }

    private boolean canAttackNow(LivingEntity entity) {
        if (!whileUsing.get() && mc.player.isUsingItem()) return false;
        if (entity.hurtTime > hurtTime.get()) return false;

        if (cooldownMode.get() == CooldownMode.Vanilla) {
            return mc.player.getAttackCooldownProgress(0) >= cooldown.get().floatValue();
        }

        if (!reset.get()) {
            return true;
        }

        long requiredMs = (long) (cooldown.get() * 1000.0);
        return System.currentTimeMillis() - lastAttackTime >= requiredMs;
    }

    private LivingEntity getTarget(double maxRange) {
        LivingEntity best = null;
        double bestDistance = maxRange;
        double lowestHealth = Double.MAX_VALUE;

        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof LivingEntity living)) continue;
            if (!isEnemy(entity)) continue;
            if (living.isDead() || living.isRemoved()) continue;

            Box predicted = getPredictedBox(living);
            Vec3d hitVec = getAttackVec(predicted);
            double eyeDistance = mc.player.getEyePos().distanceTo(hitVec);

            if (eyeDistance > maxRange) continue;
            if (!mc.player.canSee(entity) && eyeDistance > wallRange.get()) continue;

            if (best == null) {
                best = living;
                bestDistance = eyeDistance;
                lowestHealth = living.getHealth() + living.getAbsorptionAmount();
                continue;
            }

            if (armorLow.get() && living instanceof PlayerEntity player && isArmorLow(player)) {
                best = living;
                break;
            }

            if (targetMode.get() == TargetMode.Health) {
                double hp = living.getHealth() + living.getAbsorptionAmount();
                if (hp < lowestHealth) {
                    best = living;
                    lowestHealth = hp;
                }
            } else {
                if (eyeDistance < bestDistance) {
                    best = living;
                    bestDistance = eyeDistance;
                }
            }
        }

        return best;
    }

    private boolean isEnemy(Entity entity) {
        if (entity == mc.player) return false;

        if (entity instanceof PlayerEntity player) {
            return players.get() && !player.isSpectator() && !Friends.get().isFriend(player);
        }
        if (entity instanceof SlimeEntity) {
            return slimes.get();
        }
        if (entity instanceof VillagerEntity || entity instanceof WanderingTraderEntity) {
            return villagers.get();
        }
        if (entity instanceof AnimalEntity) {
            return animals.get();
        }
        if (entity instanceof MobEntity) {
            return mobs.get();
        }

        return false;
    }

    private Box getPredictedBox(LivingEntity entity) {
        if (!prediction.get() || predictionTicks.get() <= 0) {
            return entity.getBoundingBox();
        }

        if (entity instanceof AbstractClientPlayerEntity player) {
            Box extrapolated = ExtrapolationUtils.extrapolate(player, predictionTicks.get(), smoothening.get());
            if (extrapolated != null) {
                return extrapolated;
            }
        }

        return entity.getBoundingBox().offset(entity.getVelocity().multiply(predictionTicks.get() * 0.05));
    }

    private Vec3d getAttackVec(Box box) {
        Vec3d eye = mc.player.getEyePos();
        double x = MathHelper.clamp(eye.x, box.minX, box.maxX);
        double y = MathHelper.clamp(eye.y, box.minY, box.maxY);
        double z = MathHelper.clamp(eye.z, box.minZ, box.maxZ);
        return new Vec3d(x, y, z);
    }

    private boolean inFov(Vec3d attackVec) {
        double targetYaw = RotationUtils.getYaw(mc.player.getEyePos(), attackVec);
        return Math.abs(RotationUtils.yawAngle(mc.player.getYaw(), targetYaw)) <= fov.get() / 2.0;
    }

    private boolean isArmorLow(PlayerEntity player) {
        for (ItemStack stack : player.getArmorItems()) {
            if (stack.isEmpty() || !stack.isDamageable()) return true;
            if ((double) (stack.getMaxDamage() - stack.getDamage()) / stack.getMaxDamage() > 0.1) continue;
            return true;
        }
        return false;
    }

    private boolean itemInHand() {
        return matchesWeapon(mc.player.getMainHandStack().getItem());
    }

    private void restoreSilentSlot(int prevSlot, boolean switched) {
        if (!switched || prevSlot == -1) return;
        if (autoSwitch.get() != SwitchMode.Silent) return;

        switchToSlot(prevSlot);
    }

    private void switchToSlot(int slot) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;
        if (slot < 0 || slot > 8) return;
        if (mc.player.getInventory().selectedSlot == slot) return;

        mc.player.getInventory().selectedSlot = slot;
        sendPacket(new UpdateSelectedSlotC2SPacket(slot));
    }

    private boolean matchesWeapon(Item item) {
        return switch (weapon.get()) {
            case Sword -> item instanceof SwordItem;
            case Axe -> item instanceof AxeItem;
            case Mace -> item instanceof MaceItem;
            case Trident -> item instanceof TridentItem;
            case All -> item instanceof SwordItem || item instanceof AxeItem || item instanceof MaceItem || item instanceof TridentItem;
            case Any -> true;
        };
    }

    @Override
    public void onDeactivate() {
        target = null;
        lastAttackTime = 0;
        Managers.ROTATION.end(Objects.hash(name + "-attacking"));
        super.onDeactivate();
    }

    // ---------------- 添加的枚举 ----------------
    public enum SwitchMode {
        Normal, Silent, None
    }
    // ------------------------------------------

    public enum CooldownMode {
        Vanilla,
        Delay
    }

    public enum TargetMode {
        Distance,
        Health
    }

    public enum Weapon {
        Sword,
        Axe,
        Mace,
        Trident,
        All,
        Any
    }
}
