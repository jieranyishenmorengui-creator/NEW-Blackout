package kassuk.addon.blackout.modules;

import kassuk.addon.blackout.BlackOut;
import kassuk.addon.blackout.BlackOutModule;
import kassuk.addon.blackout.utils.MovementUtils;
import meteordevelopment.meteorclient.events.entity.player.PlayerMoveEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.mixininterface.IVec3d;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.world.Timer;
import meteordevelopment.orbit.EventHandler;

/**
 * @author KassuK
 */

public class
FlightPlus extends BlackOutModule {
    public FlightPlus() {
        super(BlackOut.BLACKOUT, "Flight+", "KasumsSoft Flight.");
    }

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<FlightMode> flyMode = sgGeneral.add(new EnumSetting.Builder<FlightMode>()
        .name("Flight Mode")
        .description("Method of flying.")
        .defaultValue(FlightMode.Momentum)
        .build()
    );
    private final Setting<Boolean> useTimer = sgGeneral.add(new BoolSetting.Builder()
        .name("Use Timer")
        .description("Should we use timer.")
        .defaultValue(false)
        .build()
    );
    private final Setting<Double> timer = sgGeneral.add(new DoubleSetting.Builder()
        .visible(useTimer::get)
        .name("Timer")
        .description("How many times more packets should be sent.")
        .defaultValue(1.088)
        .min(0)
        .sliderMax(10)
        .visible(useTimer::get)
        .build()
    );
    private final Setting<Double> speed = sgGeneral.add(new DoubleSetting.Builder()
        .name("Speed")
        .description("How many blocks should be moved each tick.")
        .defaultValue(0.6)
        .min(0)
        .sliderMax(10)
        .visible(() -> flyMode.get() == FlightMode.Momentum)
        .build()
    );
    private final Setting<Double> ySpeed = sgGeneral.add(new DoubleSetting.Builder()
        .name("Y Speed")
        .description("DA Y SPEEDOS.")
        .defaultValue(0.5)
        .min(0)
        .sliderMax(10)
        .visible(() -> flyMode.get() == FlightMode.Momentum)
        .build()
    );
    private final Setting<Double> antiKickDelay = sgGeneral.add(new DoubleSetting.Builder()
        .name("Anti-Kick Delay")
        .description("How many ticks should be waited between antikick packets.")
        .defaultValue(10)
        .min(0)
        .sliderMax(100)
        .visible(() -> flyMode.get() == FlightMode.Momentum)
        .build()
    );
    private final Setting<Double> antiKickAmount = sgGeneral.add(new DoubleSetting.Builder()
        .name("Anti-Kick Amount")
        .description("How much to move down.")
        .defaultValue(1)
        .min(0)
        .sliderMax(10)
        .visible(() -> flyMode.get() == FlightMode.Momentum)
        .build()
    );
    private final Setting<Boolean> keepY = sgGeneral.add(new BoolSetting.Builder()
        .name("KeepY")
        .description("Should we try to keep the same y level when jump flying.")
        .defaultValue(true)
        .visible(() -> flyMode.get() == FlightMode.Jump)
        .build()
    );
    private final Setting<Double> glideAmount = sgGeneral.add(new DoubleSetting.Builder()
        .name("Glide amount")
        .description("How much to glide down.")
        .defaultValue(0.2)
        .min(0)
        .sliderMax(1)
        .visible(() -> flyMode.get() == FlightMode.Glide)
        .build()
    );

    private double startY = 0.0;
    private int tick = 0;
    private final MovementUtils.MutableYawData yawData = new MovementUtils.MutableYawData();

    @Override
    public void onActivate() {
        if (mc.player != null && mc.world != null){
            startY = mc.player.getY();
            Modules.get().get(Timer.class).setOverride(timer.get());
        }
    }

    @EventHandler
    private void onMove(PlayerMoveEvent event){
        if (mc.player != null && mc.world != null){
            MovementUtils.resolveYawInto(mc.player.input.movementForward, mc.player.input.movementSideways, mc.player.getYaw(), yawData);
            double x = 0, y = tick % antiKickDelay.get() == 0 ? antiKickAmount.get() * -0.04 : 0, z = 0;
            if (flyMode.get().equals(FlightMode.Momentum)){
                if (mc.options.jumpKey.isPressed() && y == 0){
                    y = ySpeed.get();
                }
                else if (mc.options.sneakKey.isPressed()){
                    y = -ySpeed.get();
                }
                if (yawData.moving){
                    x = MovementUtils.xMovement(speed.get(), yawData.yaw);
                    z = MovementUtils.zMovement(speed.get(), yawData.yaw);

                }
                ((IVec3d) event.movement).set(x, y, z);
            }
            if (flyMode.get().equals(FlightMode.Jump)){
                if (mc.options.jumpKey.wasPressed()){
                    mc.player.jump();
                    startY += 0.4;
                }
                if (mc.options.sneakKey.wasPressed() && !mc.options.sneakKey.isPressed()){
                    startY = mc.player.getY();
                }

                if (keepY.get() && mc.player.getY() <= startY && !mc.options.sneakKey.isPressed())
                    mc.player.jump();
                if (yawData.moving){
                    x = MovementUtils.xMovement(speed.get(), yawData.yaw);
                    z = MovementUtils.zMovement(speed.get(), yawData.yaw);

                }
                ((IVec3d) event.movement).setXZ(x, z);
            }
            if (flyMode.get().equals(FlightMode.Glide)){
                if (!mc.player.isOnGround())
                    ((IVec3d) event.movement).setY(-glideAmount.get());

            }
        }
    }

    @EventHandler
    private void onTick(TickEvent.Pre event){
        tick++;
    }

    @Override
    public void onDeactivate(){
        if (mc.player != null && mc.world != null){
            Modules.get().get(Timer.class).setOverride(1);
        }
    }


    public enum FlightMode {
        Momentum,
        Jump,
        Glide,
    }
}
