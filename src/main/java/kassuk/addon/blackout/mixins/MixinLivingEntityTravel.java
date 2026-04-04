package kassuk.addon.blackout.mixins;

import kassuk.addon.blackout.events.TravelEvent;
import meteordevelopment.meteorclient.MeteorClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class MixinLivingEntityTravel {
    @Inject(method = "travel(Lnet/minecraft/util/math/Vec3d;)V", at = @At("HEAD"), cancellable = true)
    private void onTravelPre(Vec3d movementInput, CallbackInfo ci) {
        Object self = this;
        if (!(self instanceof ClientPlayerEntity player) || player != MeteorClient.mc.player) return;

        TravelEvent.Pre event = TravelEvent.getPre(movementInput);
        MeteorClient.EVENT_BUS.post(event);

        if (!event.isCancelled()) return;

        player.move(MovementType.SELF, event.getMovement());
        ci.cancel();
    }

    @Inject(method = "travel(Lnet/minecraft/util/math/Vec3d;)V", at = @At("TAIL"))
    private void onTravelPost(Vec3d movementInput, CallbackInfo ci) {
        Object self = this;
        if (!(self instanceof ClientPlayerEntity player) || player != MeteorClient.mc.player) return;
        MeteorClient.EVENT_BUS.post(TravelEvent.getPost(movementInput));
    }
}

