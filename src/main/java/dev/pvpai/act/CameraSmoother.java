package dev.pvpai.act;

import dev.pvpai.config.ModConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * The camera. Every rendered frame it follows the opponent's LIVE position (not the position from the last tick), predicting where
 * they will be, and turns the camera with AimMath. Inside each frame the control loop runs at aimHz (default 240) steps.
 * Rotation goes through changeLookDirection, the same call real mouse movement makes.
 * A frame can only be shown at the screen's frame rate, so 240 updates per second of what you SEE needs 240 FPS; the internal
 * 240 Hz loop keeps the motion exact at any frame rate.
 */
public final class CameraSmoother {
    private CameraSmoother() { }

    // ---- what the controller asked for this tick ----
    private static volatile boolean active, track, fast;
    private static volatile float goalYaw, goalPitch;
    private static boolean frameSinceTick;

    // ---- the opponent, sampled at the start of every tick ----
    private static LivingEntity target;
    private static Vec3d center = Vec3d.ZERO, vel = Vec3d.ZERO;     // vel = blocks per tick
    private static boolean haveCenter;
    private static long tickNanos = System.nanoTime(), frameNanos = System.nanoTime();
    private static double lastWantYaw, lastWantPitch, leadMs;
    private static boolean haveWant;
    private static final double[] OUT = new double[2];

    public static void setGoal(float yaw, float pitch, boolean fastAim, boolean trackTarget) {
        goalYaw = yaw; goalPitch = pitch; fast = fastAim; track = trackTarget; active = true;
    }
    public static void clear() { active = false; haveWant = false; }

    /** Called at the start of every tick with the opponent (or null). Samples position and speed. */
    public static void markTick(ClientPlayerEntity p, LivingEntity t) {
        tickNanos = System.nanoTime();
        ModConfig cfg = ModConfig.get();
        leadMs = cfg.aimLeadMs;
        if (leadMs < 0) {                                           // auto: the opponent we see is about half a round trip behind
            ClientPlayNetworkHandler nh = MinecraftClient.getInstance().getNetworkHandler();
            PlayerListEntry entry = nh == null ? null : nh.getPlayerListEntry(p.getUuid());
            leadMs = entry == null ? 0 : entry.getLatency() / 2.0;
        }
        if (t == null || !t.isAlive()) { target = null; haveCenter = false; haveWant = false; return; }
        Vec3d c = t.getBoundingBox().getCenter();
        if (t == target && haveCenter) {
            Vec3d d = c.subtract(center);
            if (d.lengthSquared() < 4.0) vel = vel.multiply(0.2).add(d.multiply(0.8));     // a jump of 2+ blocks is a teleport: ignore it
        } else {
            vel = Vec3d.ZERO;
            haveWant = false;
        }
        target = t; center = c; haveCenter = true;
    }

    /** Exact lock at the start of the tick when the camera is already almost on the opponent, so the swing is 100% on target. */
    public static void tickLock(ClientPlayerEntity p, ModConfig cfg) {
        if (!active || !track || !cfg.aimLock || target == null || cfg.aimTickLock <= 0) return;
        Vec3d eye = p.getEyePos();
        double wy = AimMath.yawTo(center.x - eye.x, center.z - eye.z);
        double wp = AimMath.pitchTo(center.x - eye.x, center.y - eye.y, center.z - eye.z);
        double ey = AimMath.wrap(wy - p.getYaw()), ep = wp - p.getPitch();
        if (Math.hypot(ey, ep) <= cfg.aimTickLock) p.changeLookDirection(ey / 0.15, ep / 0.15);
    }

    /** Turns to the goal immediately (explicit flicks and look-downs only), through the same call real mouse movement uses. */
    public static void snap(ClientPlayerEntity p, float yaw, float pitch) {
        float dy = MathHelper.wrapDegrees(yaw - p.getYaw());
        float dp = MathHelper.clamp(pitch, -90f, 90f) - p.getPitch();
        p.changeLookDirection(dy / 0.15, dp / 0.15);
    }

    // The rotation sent to the server in the last movement packet. At the start of a tick that is what the server still has,
    // even though per-frame turning may already have moved the camera on.
    public static volatile float sentYaw, sentPitch;
    private static volatile boolean sentKnown;
    public static void recordSent(ClientPlayerEntity p) { sentYaw = p.getYaw(); sentPitch = p.getPitch(); sentKnown = true; }
    public static boolean sentKnown() { return sentKnown; }

    /** Called from the render callback every frame. */
    public static void frame(MinecraftClient mc) {
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - frameNanos) / 1e9);
        frameNanos = now;
        if (!active || mc.player == null || mc.currentScreen != null) return;
        frameSinceTick = true;
        advance(mc.player, dt, (now - tickNanos) / 5.0e7);
    }

    /** At tick start: if no frame ran (vanilla HUD hidden with F1), advance by one whole tick so aiming still works. */
    public static void tickFallback(MinecraftClient mc) {
        if (active && !frameSinceTick && mc.player != null) advance(mc.player, 0.05, 0.0);
        frameSinceTick = false;
    }

    /** Runs the control loop over one frame in steps of 1/aimHz seconds. alphaEnd = how far into the current tick the frame ends. */
    private static void advance(ClientPlayerEntity p, double dt, double alphaEnd) {
        ModConfig cfg = ModConfig.get();
        int n = Math.max(1, (int) Math.ceil(dt * Math.max(30, cfg.aimHz)));
        double h = dt / n;
        for (int i = 1; i <= n; i++) {
            double alpha = alphaEnd - (n - i) * h / 0.05;                       // tick progress at this sub-step
            one(p, cfg, h, Math.max(0.0, Math.min(1.5, alpha)));
        }
    }

    private static void one(ClientPlayerEntity p, ModConfig cfg, double h, double alpha) {
        boolean follow = track && cfg.aimLock && target != null && target.isAlive() && haveCenter;
        double wantYaw, wantPitch, ffY = 0, ffP = 0;
        if (follow) {
            double lead = alpha + leadMs / 50.0;                              // ticks ahead of the last sample
            Vec3d aim = center.add(vel.multiply(lead));
            Vec3d eye = p.getEyePos().add(p.getVelocity().multiply(alpha));
            wantYaw = AimMath.yawTo(aim.x - eye.x, aim.z - eye.z);
            wantPitch = MathHelper.clamp((float) AimMath.pitchTo(aim.x - eye.x, aim.y - eye.y, aim.z - eye.z), -89.9f, 89.9f);
            if (haveWant) {
                double cap = cfg.aimMaxSpeed * h;
                ffY = Math.max(-cap, Math.min(cap, AimMath.wrap(wantYaw - lastWantYaw)));
                ffP = Math.max(-cap, Math.min(cap, wantPitch - lastWantPitch));
            }
            lastWantYaw = wantYaw; lastWantPitch = wantPitch; haveWant = true;
        } else {
            wantYaw = goalYaw; wantPitch = goalPitch; haveWant = false;
        }
        AimMath.step(p.getYaw(), p.getPitch(), wantYaw, wantPitch, ffY, ffP, h, cfg.aimLockCone, cfg.aimStrength, cfg.aimMaxSpeed, fast ? 3.0 : 1.0, OUT);
        if (Math.abs(OUT[0]) < 1e-6 && Math.abs(OUT[1]) < 1e-6) return;
        p.changeLookDirection(OUT[0] / 0.15, OUT[1] / 0.15);                   // 0.15 = vanilla degrees per mouse unit
    }
}
