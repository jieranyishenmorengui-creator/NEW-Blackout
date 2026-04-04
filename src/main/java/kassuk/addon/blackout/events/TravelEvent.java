package kassuk.addon.blackout.events;

import net.minecraft.util.math.Vec3d;

public class TravelEvent {
    public static final Pre PRE = new Pre();
    public static final Post POST = new Post();

    public static Pre getPre(Vec3d movement) {
        PRE.set(movement);
        return PRE;
    }

    public static Post getPost(Vec3d movement) {
        POST.set(movement);
        return POST;
    }

    public static class Pre {
        private double x;
        private double y;
        private double z;
        private boolean cancelled;

        private void set(Vec3d movement) {
            x = movement.x;
            y = movement.y;
            z = movement.z;
            cancelled = false;
        }

        public double getX() {
            return x;
        }

        public double getY() {
            return y;
        }

        public double getZ() {
            return z;
        }

        public Vec3d getMovement() {
            return new Vec3d(x, y, z);
        }

        public void setX(double x) {
            this.x = x;
        }

        public void setY(double y) {
            this.y = y;
        }

        public void setZ(double z) {
            this.z = z;
        }

        public void setMovement(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public void setMovement(Vec3d movement) {
            this.x = movement.x;
            this.y = movement.y;
            this.z = movement.z;
        }

        public boolean isCancelled() {
            return cancelled;
        }

        public void cancel() {
            cancelled = true;
        }
    }

    public static class Post {
        private double x;
        private double y;
        private double z;

        private void set(Vec3d movement) {
            x = movement.x;
            y = movement.y;
            z = movement.z;
        }

        public double getX() {
            return x;
        }

        public double getY() {
            return y;
        }

        public double getZ() {
            return z;
        }

        public Vec3d getMovement() {
            return new Vec3d(x, y, z);
        }
    }
}

