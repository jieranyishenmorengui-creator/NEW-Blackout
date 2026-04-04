package kassuk.addon.blackout.modules;

import kassuk.addon.blackout.BlackOut;
import kassuk.addon.blackout.BlackOutModule;

public class MovementSync extends BlackOutModule {
    public static MovementSync INSTANCE;

    public MovementSync() {
        super(BlackOut.BLACKOUT, "Movement Sync", "Syncs movement-modifying modules with movement packet timing.");
        INSTANCE = this;
    }

    public static boolean movementSync() {
        return INSTANCE != null && INSTANCE.isActive();
    }
}

