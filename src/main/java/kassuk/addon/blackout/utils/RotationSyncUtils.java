package kassuk.addon.blackout.utils;

public class RotationSyncUtils {
    public static double yawDelta(double fromYaw, double toYaw) {
        return Math.abs(RotationUtils.yawAngle(fromYaw, toYaw));
    }

    public static double stepYaw(double fromYaw, double toYaw, double maxStep) {
        double diff = RotationUtils.yawAngle(fromYaw, toYaw);
        double step = Math.min(Math.abs(diff), Math.max(0, maxStep));
        return fromYaw + Math.copySign(step, diff);
    }
}

