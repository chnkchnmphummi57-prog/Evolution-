package dev.pvpai.rules;

/**
 * Ender pearl aiming. A thrown pearl leaves at 1.5 blocks per tick, then every tick it moves, loses 1% of its speed and drops
 * 0.03 blocks per tick of speed. This simulates throws at many pitches and returns the one that lands closest to a point given as
 * horizontal distance and height relative to the eye (negative pitch = looking up). Pure maths, so it is tested on its own.
 */
public final class PearlAim {
    private PearlAim() { }

    public static final double SPEED = 1.5, GRAVITY = 0.03, DRAG = 0.99;

    public static final class Result {
        public final double pitch, miss;
        public final int ticks;
        Result(double pitch, double miss, int ticks) { this.pitch = pitch; this.miss = miss; this.ticks = ticks; }
    }

    /** Where a pearl thrown at this pitch is after n ticks, as {horizontal, vertical} relative to the throw point. */
    public static double[] flight(double pitchDeg, int ticks) {
        double r = Math.toRadians(pitchDeg);
        double vx = Math.cos(r) * SPEED, vy = -Math.sin(r) * SPEED, x = 0, y = 0;
        for (int i = 0; i < ticks; i++) {
            x += vx; y += vy;
            vx *= DRAG; vy *= DRAG;
            vy -= GRAVITY;
        }
        return new double[]{x, y};
    }

    /**
     * Best pitch to hit a point hd blocks away horizontally and dy blocks up (negative = below the eye).
     * Several pitches can reach the same spot (a flat throw and a high lob), so among all throws that land within half a block of
     * the best one it takes the FASTEST, because a pearl that is 80 ticks in the air is no use in a fight.
     */
    public static Result solve(double hd, double dy) {
        int n = (int) ((60.0 + 89.0) / 0.5) + 1;
        double[] pitches = new double[n], miss = new double[n];
        int[] at = new int[n];
        double best = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double pitch = -89.0 + i * 0.5;
            double r = Math.toRadians(pitch);
            double vx = Math.cos(r) * SPEED, vy = -Math.sin(r) * SPEED, x = 0, y = 0;
            double m = Double.MAX_VALUE; int t0 = 0;
            for (int t = 1; t <= 150; t++) {
                x += vx; y += vy;
                vx *= DRAG; vy *= DRAG;
                vy -= GRAVITY;
                double d = Math.hypot(x - hd, y - dy);
                if (d < m) { m = d; t0 = t; }
                if (x > hd + 3 && vy < 0 && y < dy - 3) break;      // past the target and falling away
            }
            pitches[i] = pitch; miss[i] = m; at[i] = t0;
            best = Math.min(best, m);
        }
        int pick = 0, fastest = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            if (miss[i] <= best + 0.45 && at[i] < fastest) { fastest = at[i]; pick = i; }
        }
        return new Result(pitches[pick], miss[pick], at[pick]);
    }
}
