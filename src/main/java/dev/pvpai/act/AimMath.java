package dev.pvpai.act;

/**
 * The camera control law, with no Minecraft types so it can be tested on its own.
 *
 * Two regimes, chosen by how far the camera is from where it wants to be:
 *  - ACQUIRE (error above the lock cone): an eased turn with a speed cap. The camera swings toward the target quickly but never
 *    jumps: the most it moves in one step is maxSpeed * dt.
 *  - LOCK (error inside the cone): first-order pursuit plus FEED-FORWARD. The feed-forward is how far the target's direction itself
 *    moved this step. Pursuit alone always lags a moving target by (target speed / strength); feed-forward cancels that lag, so a
 *    strafing opponent stays dead centre in the crosshair.
 * Everything is in degrees and seconds, and is independent of the step size (the filters are exact exponentials).
 */
public final class AimMath {
    private AimMath() { }

    public static double wrap(double d) {
        d = d % 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }

    public static double yawTo(double dx, double dz) { return Math.toDegrees(Math.atan2(dz, dx)) - 90.0; }

    public static double pitchTo(double dx, double dy, double dz) { return -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))); }

    /**
     * One step. out[0] = yaw change, out[1] = pitch change (degrees).
     * @param lockCone  degrees; inside it the camera locks on
     * @param strength  pursuit stiffness per second (higher = tighter)
     * @param maxSpeed  degrees per second while acquiring
     * @param speedMul  1 normally, larger for "fast aim" moments
     */
    public static void step(double curYaw, double curPitch, double wantYaw, double wantPitch, double ffYaw, double ffPitch,
                            double dt, double lockCone, double strength, double maxSpeed, double speedMul, double[] out) {
        double ey = wrap(wantYaw - curYaw), ep = wantPitch - curPitch;
        double err = Math.hypot(ey, ep);
        double dy, dp;
        if (err <= lockCone) {
            double k = 1.0 - Math.exp(-strength * speedMul * dt);
            dy = ey * k + (1.0 - k) * ffYaw;
            dp = ep * k + (1.0 - k) * ffPitch;
        } else {
            double k = 1.0 - Math.exp(-strength * 0.6 * speedMul * dt);
            dy = ey * k;
            dp = ep * k;
            double cap = maxSpeed * speedMul * dt, len = Math.hypot(dy, dp);
            if (len > cap && len > 1e-9) { dy *= cap / len; dp *= cap / len; }
        }
        out[0] = dy;
        out[1] = dp;
    }
}
