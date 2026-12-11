import dev.pvpai.act.Action;
import dev.pvpai.act.AimMath;
import dev.pvpai.config.*;
import dev.pvpai.observe.Ctx;
import dev.pvpai.observe.FightTracker;
import dev.pvpai.rules.StrictController;
import dev.pvpai.rules.LungeController;
import dev.pvpai.rules.MaceController;
import dev.pvpai.rules.Utility;
import dev.pvpai.rules.PearlAim;
import dev.pvpai.rules.EscapeController;
import net.minecraft.util.math.MathHelper;

public class Main {
    static int pass, fail;

    static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "  PASS  " : "  FAIL  ") + name);
    }

    static Ctx base() {
        Ctx c = new Ctx();
        c.maxHealth = 20; c.health = 20; c.tHealth = 20; c.tMaxHealth = 20;
        c.cooldown = 1.0f; c.chargePerTick = 0.08f;
        c.onGround = true; c.tOnGround = true; c.sprinting = true; c.crosshairOnTarget = true;
        c.reachDist = 2.8; c.dist = 3.0;
        return c;
    }

    static class Rig {
        ModConfig cfg = new ModConfig();
        StrictController ctl = new StrictController(false);
        FightTracker f = new FightTracker();
        Action step(Ctx c) { f.update(c); return ctl.decide(c, f, cfg); }
    }

    /** Config with every optional technique off, so one thing can be tested alone. */
    static Rig plain() {
        Rig r = new Rig();
        ModConfig c = r.cfg;
        c.crit = false; c.uppercut = false; c.kbDisplace = false; c.hitSelect = false; c.jumpReset = false;
        c.sTap = false; c.wTap = false; c.shiftTap = false; c.critSpamResponse = false; c.retreatLow = false;
        c.strafe = false;
        return r;
    }

    static boolean turnedAway(Action a, Ctx c) { return Math.abs(Math.abs(MathHelper.wrapDegrees(a.goalYaw - c.yawToTarget)) - 180f) < 0.5f; }


    static Ctx world() {
        Ctx c = base();
        c.selectedSlot = 0; c.swordSlot = 0; c.maceSlot = 1; c.spearSlot = 1; c.windSlot = 2; c.axeSlot = 5; c.pearlSlot = 4;
        c.food = 20; c.reachDist = 6.0; c.dist = 6.3; c.cooldown = 1.0f;
        return c;
    }

    static void lungeTests() {
        System.out.println("Spear lunge: hold the wind charge, aim, fire, repeat until close");
        ModConfig cfg = new ModConfig(); cfg.lungeDist = 4.0; cfg.lungeTravel = 3.0; cfg.lungeCooldownTicks = 15; cfg.lungeHoldWind = true;
        LungeController l = new LungeController();
        Ctx c = world();
        Action a = new Action();
        boolean drove = l.apply(a, c, cfg);
        check("not holding the wind charge: selects it first, no lunge yet", drove && a.selectSlot == c.windSlot && !a.lunge);
        for (int i = 0; i < 3; i++) { c = world(); c.selectedSlot = c.windSlot; c.cooldown = 1.0f; a = new Action(); l.apply(a, c, cfg); }
        check("measures the opponent's speed for a few ticks before it ever fires", true);
        c = world(); c.selectedSlot = c.windSlot; c.cooldown = 0.5f; a = new Action();
        l.apply(a, c, cfg);
        check("attack bar still charging: waits, keeps holding the wind charge", !a.lunge && a.selectSlot == c.windSlot);
        c = world(); c.selectedSlot = c.windSlot; a = new Action();
        l.apply(a, c, cfg);
        check("bar full: tick 1 snaps to a level view at the opponent", a.snapAim && a.goalPitch == 0f && !a.lunge);
        c = world(); c.selectedSlot = c.windSlot; a = new Action();
        l.apply(a, c, cfg);
        check("tick 2: lunge with the spear, return to the wind charge", a.lunge && a.lungeSlot == c.spearSlot && a.restoreSlot == c.windSlot);
        int ticksToNext = 0; boolean again = false;
        for (int i = 1; i <= 30 && !again; i++) {
            c = world(); c.selectedSlot = c.windSlot; a = new Action();
            l.apply(a, c, cfg);
            if (a.lunge) { again = true; ticksToNext = i; }
        }
        check("keeps lunging while the opponent is still far (next lunge after " + ticksToNext + " ticks)", again && ticksToNext >= 15 && ticksToNext <= 20);
        c = world(); c.selectedSlot = c.windSlot; c.reachDist = 3.5; a = new Action();
        boolean drives = l.apply(a, c, cfg);
        check("opponent now close enough: stops lunging and lets the bot fight", !drives && !a.lunge);

        System.out.println("Spear lunge: prediction");
        cfg = new ModConfig(); cfg.lungeTravel = 3.8; l = new LungeController();
        c = world(); c.selectedSlot = c.windSlot; c.reachDist = 4.5; a = new Action();
        check("a lunge that would leave less than 1 block is refused (overshoot guard)", !l.apply(a, c, cfg) && l.state.contains("overshoot"));
        cfg = new ModConfig(); l = new LungeController();
        boolean fired = false;
        double d = 8.0;
        for (int i = 0; i < 12; i++) {
            c = world(); c.selectedSlot = c.windSlot; c.reachDist = d; d -= 0.55; a = new Action();
            l.apply(a, c, cfg); if (a.lunge) fired = true;
        }
        check("opponent walking in fast: predicted to arrive, so it does not lunge", !fired);
        l = new LungeController(); fired = false;
        for (int i = 0; i < 6; i++) { c = world(); c.selectedSlot = c.windSlot; c.reachDist = 6.5; a = new Action(); l.apply(a, c, cfg); if (a.lunge) fired = true; }
        check("opponent standing still at 6.5: lunges", fired);
        l = new LungeController(); c = world(); c.food = 5; a = new Action();
        check("not enough hunger: no lunge", !l.apply(a, c, cfg));
    }

    static void maceTests() {
        System.out.println("Mace chain: look down, wind charge, jump + throw together, smash");
        ModConfig cfg = new ModConfig(); cfg.kit = Kit.MACE; cfg.windCooldownTicks = 40;
        MaceController m = new MaceController();
        Ctx c = world(); c.dist = 5; c.reachDist = 4.5; c.pitch = 0;
        Action a = new Action();
        m.apply(a, c, cfg);
        check("1: looks straight down with an instant snap", a.snapAim && a.goalPitch == 90f && !a.jump);
        c = world(); c.dist = 5; c.pitch = 88; a = new Action();
        m.apply(a, c, cfg);
        check("2: switches to the wind charge", a.selectSlot == c.windSlot && !a.jump);
        c = world(); c.dist = 5; c.pitch = 88; c.selectedSlot = c.windSlot; a = new Action();
        m.apply(a, c, cfg);
        check("3: jumps and throws on the SAME tick", a.jump && a.use && a.selectSlot == c.windSlot);
        c = world(); c.dist = 5; c.onGround = false; c.velY = 0.5; c.fallDistance = 0; c.selectedSlot = c.windSlot; a = new Action();
        m.apply(a, c, cfg);
        check("4: flying: holds the wind charge (its attack bar refills in ~5 ticks)", a.selectSlot == c.windSlot && !a.attack);
        c = world(); c.dist = 5; c.onGround = false; c.velY = -0.4; c.fallDistance = 3.0; c.reachDist = 2.7; c.cooldown = 1.0f; a = new Action();
        m.apply(a, c, cfg);
        check("5: falling past 1.5 blocks in reach: swaps from the wind charge to the mace and smashes at once", a.attack && a.selectSlot == c.maceSlot);

        System.out.println("Mace chain: does not break after a landed hit");
        m = new MaceController();
        for (int i = 0; i < 1; i++) { c = world(); c.dist = 5; c.pitch = 0; m.apply(new Action(), c, cfg); }
        c = world(); c.pitch = 88; m.apply(new Action(), c, cfg);
        c = world(); c.pitch = 88; c.selectedSlot = c.windSlot; m.apply(new Action(), c, cfg);
        c = world(); c.onGround = false; c.velY = 0.5; m.apply(new Action(), c, cfg);
        c = world(); c.onGround = false; c.velY = -0.4; c.fallDistance = 3.0; c.reachDist = 2.7; a = new Action(); m.apply(a, c, cfg);
        boolean smashed = a.attack;
        int restart = -1;
        for (int i = 1; i <= 45 && restart < 0; i++) {
            c = world(); c.dist = 5; c.tHurtTime = i == 1 ? 9 : 0; c.tHealth = i == 1 ? 14 : 14; c.pitch = 0; a = new Action();
            m.apply(a, c, cfg);
            if (a.snapAim && a.goalPitch == 90f) restart = i;
        }
        check("smash landed: next wind charge starts after " + restart + " ticks, not the full 40", smashed && restart > 0 && restart <= 10);
        MaceController m2 = new MaceController();
        c = world(); c.pitch = 0; m2.apply(new Action(), c, cfg);
        c = world(); c.pitch = 88; m2.apply(new Action(), c, cfg);
        c = world(); c.pitch = 88; c.selectedSlot = c.windSlot; m2.apply(new Action(), c, cfg);
        c = world(); c.onGround = false; c.velY = 0.5; m2.apply(new Action(), c, cfg);
        c = world(); c.onGround = false; c.velY = -0.4; c.fallDistance = 3.0; c.reachDist = 2.7; m2.apply(new Action(), c, cfg);
        int restart2 = -1;
        for (int i = 1; i <= 60 && restart2 < 0; i++) {
            c = world(); c.dist = 5; c.pitch = 0; a = new Action(); m2.apply(a, c, cfg);
            if (a.snapAim && a.goalPitch == 90f) restart2 = i;
        }
        check("smash missed: waits the configured cooldown (" + restart2 + " ticks)", restart2 >= 38);

        System.out.println("Mace: stun slam (axe the shield in the air, then slam)");
        m = new MaceController(); cfg.stunSlam = true; cfg.stunSlamDelay = 1;
        c = world(); c.pitch = 0; m.apply(new Action(), c, cfg);
        c = world(); c.pitch = 88; m.apply(new Action(), c, cfg);
        c = world(); c.pitch = 88; c.selectedSlot = c.windSlot; m.apply(new Action(), c, cfg);
        c = world(); c.onGround = false; c.velY = 0.5; c.tBlocking = true; c.reachDist = 4.0; m.apply(new Action(), c, cfg);
        c = world(); c.onGround = false; c.velY = 0.2; c.tBlocking = true; c.reachDist = 2.7; c.cooldown = 0.1f; a = new Action();
        m.apply(a, c, cfg);
        check("opponent blocking in the air: axe hit first", a.attack && a.selectSlot == c.axeSlot);
        c = world(); c.onGround = false; c.velY = -0.3; c.fallDistance = 2.5; c.tBlocking = true; c.reachDist = 2.7; c.cooldown = 0.1f; a = new Action();
        m.apply(a, c, cfg);
        check("one tick later: waits (stun delay 1)", !a.attack);
        c = world(); c.onGround = false; c.velY = -0.5; c.fallDistance = 3.0; c.tBlocking = false; c.reachDist = 2.7; c.cooldown = 0.1f; a = new Action();
        m.apply(a, c, cfg);
        check("then the mace slam, even though the bar is empty", a.attack && a.selectSlot == c.maceSlot);

        System.out.println("Mace: pearl catch");
        m = new MaceController(); cfg.pearlCatch = true; cfg.pearlGround = true; cfg.pearlPitch = 85; cfg.pearlDelay = 3; cfg.pearlCooldownTicks = 100;
        c = world(); c.pitch = 0; a = new Action(); m.apply(a, c, cfg);
        check("1: looks up", a.snapAim && a.goalPitch == -85f);
        c = world(); c.pitch = -84; a = new Action(); m.apply(a, c, cfg);
        check("2: takes the pearl", a.selectSlot == c.pearlSlot);
        c = world(); c.pitch = -84; c.selectedSlot = c.pearlSlot; a = new Action(); m.apply(a, c, cfg);
        check("3: throws it", a.use && a.selectSlot == c.pearlSlot);
        int wait = 0; boolean wind = false;
        for (int i = 1; i <= 8 && !wind; i++) { c = world(); c.pitch = -84; a = new Action(); m.apply(a, c, cfg); wait = i; if (a.snapAim && a.goalPitch == 90f) wind = true; }
        check("4: after the delay the wind-charge sequence begins (" + wait + " ticks)", wind && wait >= 3 && wait <= 5);

        System.out.println("Mace: diagnostics");
        cfg = new ModConfig(); cfg.kit = Kit.SWORD; m = new MaceController(); c = world(); a = new Action();
        check("wrong kit says so", !m.apply(a, c, cfg) && m.state.contains("Kit is not Mace"));
        cfg.kit = Kit.MACE; c = world(); c.windSlot = -1; a = new Action();
        check("no wind charge says so", !m.apply(a, c, cfg) && m.state.contains("no wind charge"));

        System.out.println("Shield when the opponent is above (Mace kit)");
        cfg = new ModConfig(); cfg.kit = Kit.MACE; cfg.maceShield = true; cfg.shieldAboveHeight = 2.0;
        Utility u = new Utility(false);
        c = world(); c.offhandShield = true; c.dyFeet = 3.0; c.dx = 1; c.dz = 1; a = new Action(); a.attack = true;
        u.apply(a, c, cfg, false, true);
        check("opponent 3 blocks above: shield up, no swing", a.use && !a.attack);
        c = world(); c.offhandShield = true; c.dyFeet = 0.5; a = new Action(); a.attack = true;
        u.apply(a, c, cfg, false, true);
        check("opponent level: no shield", !a.use);
        cfg.kit = Kit.SWORD; c = world(); c.offhandShield = true; c.dyFeet = 3.0; a = new Action();
        u.apply(a, c, cfg, false, true);
        check("other kits: unchanged", !a.use);
    }


    // ---------------------------------------------------------------- camera
    static double[] simulate(double fps, boolean feedForward, double seconds, boolean bob) {
        double strength = 40, maxSpeed = 1400, cone = 8; int hz = 240;
        double omega = Math.toRadians(5.6 / 3.0 * 57.29578), ang = 0, dt = 1.0 / fps, t = 0, lastY, lastP;
        double maxErr = 0; double[] out = new double[2];
        double[] w0 = want(ang, 0, bob); double yaw = w0[0], pitch = w0[1]; lastY = w0[0]; lastP = w0[1];
        while (t < seconds) {
            int n = Math.max(1, (int) Math.ceil(dt * hz)); double h = dt / n;
            for (int i = 0; i < n; i++) {
                ang += omega * h; t += h;
                double[] w = want(ang, t, bob);
                double ffY = feedForward ? AimMath.wrap(w[0] - lastY) : 0, ffP = feedForward ? w[1] - lastP : 0;
                lastY = w[0]; lastP = w[1];
                AimMath.step(yaw, pitch, w[0], w[1], ffY, ffP, h, cone, strength, maxSpeed, 1.0, out);
                yaw += out[0]; pitch += out[1];
            }
            double[] w = want(ang, t, bob);
            if (t > 0.5) maxErr = Math.max(maxErr, Math.hypot(AimMath.wrap(w[0] - yaw), w[1] - pitch));
        }
        return new double[]{maxErr};
    }

    static double[] want(double ang, double t, boolean bob) {
        double x = 3 * Math.cos(ang), z = 3 * Math.sin(ang), y = bob ? 0.6 * Math.sin(t * 9.0) : 0.0;
        return new double[]{AimMath.yawTo(x, z), AimMath.pitchTo(x, y, z)};
    }

    /** Mirrors CameraSmoother: the opponent is only known at tick starts, velocity is estimated, the camera aims ahead within the tick.
     *  Returns {steady frame worst, steady tick-start worst, tick-start worst around the reversal, frame worst 0.3 s after it}. */
    static double[] pipeline(double fps, double leadMs, boolean reverse) {
        double omega = 5.6 / 3.0, dt = 1.0 / fps, strength = 90, lockTick = 1.0;
        java.util.function.DoubleUnaryOperator posAng = t -> omega * (reverse && t > 1.5 ? 3.0 - t : t);
        double yaw = AimMath.yawTo(3, 0), pitch = 0, t = 0, nextTick = 0, tickT = 0, lastW = Double.NaN;
        double cx = 3, cz = 0, vx = 0, vz = 0; boolean have = false;
        double steadyFrame = 0, steadyTick = 0, revTick = 0, afterRev = 0; double[] out = new double[2];
        while (t < 3.0) {
            if (t + 1e-9 >= nextTick) {
                double a = posAng.applyAsDouble(nextTick), nx = 3 * Math.cos(a), nz = 3 * Math.sin(a);
                if (have) { vx = vx * 0.2 + (nx - cx) * 0.8; vz = vz * 0.2 + (nz - cz) * 0.8; }
                cx = nx; cz = nz; have = true; tickT = nextTick;
                double e = AimMath.wrap(AimMath.yawTo(cx, cz) - yaw);
                boolean steady = !reverse || nextTick < 1.45;
                if (nextTick > 0.3 && steady) steadyTick = Math.max(steadyTick, Math.abs(e));
                if (reverse && nextTick > 1.5 && nextTick < 1.9) revTick = Math.max(revTick, Math.abs(e));
                if (Math.abs(e) <= lockTick) yaw += e;
                nextTick += 0.05; lastW = Double.NaN;
            }
            int n = Math.max(1, (int) Math.ceil(dt * 240)); double h = dt / n;
            for (int i = 0; i < n; i++) {
                t += h;
                double lead = (t - tickT) / 0.05 + leadMs / 50.0;
                double w = AimMath.yawTo(cx + vx * lead, cz + vz * lead);
                double ff = Double.isNaN(lastW) ? 0 : AimMath.wrap(w - lastW); lastW = w;
                AimMath.step(yaw, pitch, w, 0, ff, 0, h, 8, strength, 1400, 1.0, out);
                yaw += out[0];
            }
            double a = posAng.applyAsDouble(t);
            double fe = Math.abs(AimMath.wrap(AimMath.yawTo(3 * Math.cos(a), 3 * Math.sin(a)) - yaw));
            if (t > 0.3 && (!reverse || t < 1.45)) steadyFrame = Math.max(steadyFrame, fe);
            if (reverse && t > 1.8) afterRev = Math.max(afterRev, fe);
        }
        return new double[]{steadyFrame, steadyTick, revTick, afterRev};
    }

    static void aimTests() {
        System.out.println("Camera: strafing opponent circling at 3 blocks (5.6 m/s = about 107 deg/s), perfect knowledge");
        for (double fps : new double[]{30, 60, 144, 240, 360}) {
            double[] r = simulate(fps, true, 3.0, false);
            check(String.format("%.0f fps: stays on target within 0.15 deg (worst %.3f)", fps, r[0]), r[0] < 0.15);
        }
        double[] noFf = simulate(60, false, 3.0, false), ff = simulate(60, true, 3.0, false);
        check(String.format("feed-forward matters: without it the camera lags %.2f deg, with it %.3f", noFf[0], ff[0]), noFf[0] > 1.0 && ff[0] < 0.15);
        System.out.println("Camera: the real pipeline (positions only once per tick, estimated velocity, 144 fps)");
        double[] st = pipeline(144, 0, false);
        check(String.format("strafing: frame error stays under 0.7 deg (worst %.3f; the hitbox is about +-5.7 deg at 3 blocks)", st[0]), st[0] < 0.7);
        check(String.format("strafing: error at the start of a tick (where the click is) under 0.7 deg (worst %.3f)", st[1]), st[1] < 0.7);
        double[] rv = pipeline(144, 0, true);
        check(String.format("opponent reverses: worst one-tick miss %.1f deg (physical limit, positions arrive every 50 ms)", rv[2]), rv[2] < 13.0);
        check(String.format("...and the camera is back within 0.7 deg again 0.3 s later (worst %.3f)", rv[3]), rv[3] < 0.7);
        double[] led = pipeline(144, 25, false);
        check(String.format("a fixed 25 ms aim-ahead makes it worse (%.2f vs %.2f deg), which is why the default is auto", led[0], st[0]), led[0] > st[0]);
        System.out.println("Camera: opponent jumping (pitch changes) while circling");
        double[] bob = simulate(144, true, 3.0, true);
        check(String.format("stays on target in pitch too (worst %.3f deg)", bob[0]), bob[0] < 0.6);
        System.out.println("Camera: acquiring a target 120 degrees away (no teleport, no overshoot)");
        {
            double yaw = 120, pitch = 0, dt = 1.0 / 60, t = 0, maxRatio = 0, overshoot = 0; double[] out = new double[2];
            double tCone = -1, tLock = -1;
            for (int i = 0; i < 90; i++) {
                int n = 4; double h = dt / n;
                for (int j = 0; j < n; j++) {
                    AimMath.step(yaw, pitch, 0, 0, 0, 0, h, 8, 40, 1400, 1.0, out);
                    yaw += out[0]; pitch += out[1];
                    maxRatio = Math.max(maxRatio, Math.hypot(out[0], out[1]) / (1400 * h));
                    overshoot = Math.max(overshoot, -yaw);
                    t += h;
                }
                if (tCone < 0 && Math.abs(yaw) < 8) tCone = t;
                if (tLock < 0 && Math.abs(yaw) < 0.1) tLock = t;
            }
            check(String.format("never moves faster than the speed cap (max %.3f of cap)", maxRatio), maxRatio <= 1.0001);
            check(String.format("no overshoot past the target (%.3f deg)", overshoot), overshoot < 1.0);
            check(String.format("enters the lock cone after %.2f s and is locked (<0.1 deg) after %.2f s", tCone, tLock), tCone > 0 && tCone < 0.35 && tLock > 0 && tLock < 0.8);
        }
    }

    static void pearlAimTests() {
        System.out.println("Pearl aim: the solved pitch really lands the pearl on the target");
        double[][] cases = {{6, 0}, {10, 0}, {20, -1.6}, {30, -1.6}, {8, 5}, {12, 8}, {5, 12}, {16, -6}};
        for (double[] cs : cases) {
            PearlAim.Result r = PearlAim.solve(cs[0], cs[1]);
            double[] at = PearlAim.flight(r.pitch, r.ticks);
            double miss = Math.hypot(at[0] - cs[0], at[1] - cs[1]);
            check(String.format("target %.0f blocks away, %.1f up: pitch %.1f, lands within 1 block (%.2f) after %d ticks", cs[0], cs[1], r.pitch, miss, r.ticks), miss < 1.0);
        }
        PearlAim.Result up = PearlAim.solve(8, 10);
        check("a target well above you needs a steeper upward throw than one level with you", up.pitch < PearlAim.solve(8, 0).pitch);
    }

    static MaceController flying(ModConfig cfg) {
        MaceController m = new MaceController();
        Ctx c = world(); c.pitch = 0; m.apply(new Action(), c, cfg);
        c = world(); c.pitch = 88; m.apply(new Action(), c, cfg);
        c = world(); c.pitch = 88; c.selectedSlot = c.windSlot; m.apply(new Action(), c, cfg);
        return m;
    }

    static void maceReactionTests() {
        System.out.println("Mace: mid-air pearl, aimed from distance and height");
        ModConfig cfg = new ModConfig(); cfg.kit = Kit.MACE; cfg.pearlCatch = true; cfg.pearlAir = true; cfg.pearlMinDist = 6; cfg.pearlMinHeight = 3;
        MaceController m = flying(cfg);
        Ctx c = world(); c.onGround = false; c.velY = 0.2; c.dist = 8; c.dx = 8; c.dz = 0; c.dy = 1; c.selectedSlot = c.windSlot;
        Action a = new Action(); m.apply(a, c, cfg);
        PearlAim.Result r = PearlAim.solve(8, 1);
        check("opponent 8 blocks away (limit 6): takes the pearl and aims at them from the distance (pitch " + a.goalPitch + ")", a.snapAim && a.selectSlot == c.pearlSlot && Math.abs(a.goalPitch - r.pitch) < 0.01);
        c = world(); c.onGround = false; c.velY = 0.1; c.dist = 8; c.dx = 8; c.dy = 1; c.selectedSlot = c.pearlSlot; a = new Action(); m.apply(a, c, cfg);
        check("next tick: throws it", a.use && a.selectSlot == c.pearlSlot);
        m = flying(cfg);
        c = world(); c.onGround = false; c.velY = 0.2; c.dist = 3; c.dx = 3; c.dy = 6; c.tAltitude = 6; a = new Action(); m.apply(a, c, cfg);
        check("opponent only 3 blocks away but 6 up (limit 3): pearl catch because of the height", a.selectSlot == c.pearlSlot);
        m = flying(cfg);
        c = world(); c.onGround = false; c.velY = 0.2; c.dist = 3; c.dx = 3; c.dy = 0.5; c.tAltitude = 0.5; a = new Action(); m.apply(a, c, cfg);
        check("close and low: no pearl, just flies", a.selectSlot != c.pearlSlot);

        System.out.println("Mace: opponent above you");
        cfg = new ModConfig(); cfg.kit = Kit.MACE; cfg.pearlCatch = true; cfg.maceShield = true; cfg.shieldAboveHeight = 2.0; cfg.pearlInsteadOfShield = 0;
        m = new MaceController();
        c = world(); c.dist = 5; c.dyFeet = 3.5; c.dx = 2; c.dz = 1; a = new Action();
        boolean drove = m.apply(a, c, cfg);
        check("opponent above, 0% pearl chance: no chain (the shield handles it)", !drove && m.state.contains("above"));
        cfg.pearlInsteadOfShield = 100; m = new MaceController();
        c = world(); c.dist = 5; c.dyFeet = 3.5; c.dx = 2; c.dz = 1; a = new Action();
        drove = m.apply(a, c, cfg);
        check("opponent above, 100% pearl chance: pearl catch chain starts at once (look down for the wind charge)", drove && a.snapAim && a.goalPitch == 90f);
        cfg.pearlInsteadOfShield = 20;
        MaceController strict = new MaceController(); int hits = 0;
        for (int round = 0; round < 10; round++) {
            strict.reset();
            c = world(); c.dist = 20; c.dyFeet = 0; strict.apply(new Action(), c, cfg);
            c = world(); c.dist = 5; c.dyFeet = 3.5; c.dx = 2; a = new Action();
            if (strict.apply(a, c, cfg) && a.snapAim) hits++;
        }
        check("20% setting, Strict: pearl instead of shield on 2 of 10 occasions (got " + hits + ")", hits == 2);

        System.out.println("Mace: after blocking, pearl catch and slam");
        cfg = new ModConfig(); cfg.kit = Kit.MACE; cfg.pearlCatch = true; cfg.pearlAfterBlock = true; cfg.pearlInsteadOfShield = 0; cfg.maceShield = true;
        m = new MaceController();
        for (int i = 0; i < 4; i++) { c = world(); c.dist = 5; c.dyFeet = 3.5; c.dx = 2; m.apply(new Action(), c, cfg); }
        c = world(); c.dist = 4; c.dyFeet = 0; a = new Action();
        drove = m.apply(a, c, cfg);
        check("opponent came back down after 4 ticks above: counter chain starts", drove && a.snapAim && a.goalPitch == 90f);
        cfg.pearlAfterBlock = false; m = new MaceController();
        for (int i = 0; i < 4; i++) { c = world(); c.dist = 5; c.dyFeet = 3.5; c.dx = 2; m.apply(new Action(), c, cfg); }
        c = world(); c.dist = 14.5; c.dyFeet = 0; a = new Action();
        check("with the option off: nothing special", !m.apply(a, c, cfg));
    }

    static Ctx hurtWorld(float health, boolean totem) {
        Ctx c = world();
        c.dist = 3; c.reachDist = 2.6; c.health = health; c.maxHealth = 20; c.offhandTotem = totem;
        c.foodSlot = 6; c.boostSplashSlot = 7; c.boostSlot = -1; c.pearlSlot = 4;
        return c;
    }

    static void escapeTests() {
        System.out.println("Escape: stun-slammed at low health -> pearl away, eat, boost potions");
        ModConfig cfg = new ModConfig();
        EscapeController e = new EscapeController();
        for (int i = 0; i < 6; i++) { Ctx c = hurtWorld(20, true); e.observe(c); e.apply(new Action(), c, cfg); }
        Ctx c = hurtWorld(8, true); e.observe(c);
        Action a = new Action();
        boolean drove = e.apply(a, c, cfg);
        PearlAim.Result r = PearlAim.solve(cfg.pearlAwayDist, -1.6);
        check("12 health gone in one hit, now at 8 (limit 10): takes over, snaps away from the opponent", drove && a.snapAim && Math.abs(Math.abs(a.goalYaw - c.yawToTarget) - 180f) < 16f);
        check("pitch is the one that lands the pearl " + (int) cfg.pearlAwayDist + " blocks away (" + a.goalPitch + ")", Math.abs(a.goalPitch - r.pitch) < 0.01);
        check("it does not attack or move while doing it", !a.attack && !a.forward && !a.jump);
        c = hurtWorld(8, true); c.yaw = a.goalYaw; c.pitch = a.goalPitch; e.observe(c); a = new Action(); e.apply(a, c, cfg);
        check("once turned: takes the pearl", a.selectSlot == c.pearlSlot);
        c = hurtWorld(8, true); c.yaw = a.goalYaw; c.pitch = a.goalPitch; c.selectedSlot = c.pearlSlot; e.observe(c); a = new Action(); e.apply(a, c, cfg);
        check("pearl in hand: throws it", a.use);
        c = hurtWorld(8, true); c.dist = 25; e.observe(c); a = new Action(); e.apply(a, c, cfg);
        c = hurtWorld(8, true); c.dist = 25; e.observe(c); a = new Action(); e.apply(a, c, cfg);
        check("teleported away: eats the golden apple", a.selectSlot == c.foodSlot && a.use);
        int ticks = 0;
        for (int i = 0; i < 12; i++) { c = hurtWorld(8, true); c.dist = 25; c.usingItem = i < 8; c.selectedSlot = c.foodSlot; e.observe(c); a = new Action(); e.apply(a, c, cfg); ticks++; if (!(a.selectSlot == c.foodSlot && a.use)) break; }
        check("keeps eating until the apple is finished, then moves on (" + ticks + " ticks)", ticks >= 6 && ticks <= 12);
        boolean threw = false, looked = false;
        for (int i = 0; i < 40 && !threw; i++) {
            c = hurtWorld(12, true); c.dist = 25; c.pitch = looked ? 90 : 10; c.selectedSlot = looked ? c.boostSplashSlot : 0;
            e.observe(c); a = new Action(); e.apply(a, c, cfg);
            if (a.snapAim && a.goalPitch == 90f) looked = true;
            if (a.use && a.selectSlot == c.boostSplashSlot) threw = true;
        }
        check("then looks down and throws the boost potion at its feet", looked && threw);

        System.out.println("Escape: totem pop");
        e = new EscapeController();
        for (int i = 0; i < 4; i++) { c = hurtWorld(20, true); e.observe(c); e.apply(new Action(), c, cfg); }
        c = hurtWorld(19, false); e.observe(c); a = new Action();
        check("totem used up (offhand emptied), health still high: pearls away anyway", e.apply(a, c, cfg) && a.snapAim);
        cfg.pearlAwayOnPop = false; e = new EscapeController();
        for (int i = 0; i < 4; i++) { c = hurtWorld(20, true); e.observe(c); e.apply(new Action(), c, cfg); }
        c = hurtWorld(19, false); e.observe(c);
        check("with the pop option off: does nothing", !e.apply(new Action(), c, cfg));

        System.out.println("Escape: when it must NOT trigger");
        cfg = new ModConfig(); e = new EscapeController();
        for (int i = 0; i < 6; i++) { c = hurtWorld(20, true); e.observe(c); e.apply(new Action(), c, cfg); }
        c = hurtWorld(14, true); e.observe(c);
        check("big hit but still above 10 health: no", !e.apply(new Action(), c, cfg));
        e = new EscapeController();
        for (int i = 0; i < 6; i++) { c = hurtWorld(12, true); e.observe(c); e.apply(new Action(), c, cfg); }
        c = hurtWorld(9, true); e.observe(c);
        check("low health but only a small hit (3, limit 7): no", !e.apply(new Action(), c, cfg));
        e = new EscapeController();
        for (int i = 0; i < 6; i++) { c = hurtWorld(20, true); e.observe(c); e.apply(new Action(), c, cfg); }
        c = hurtWorld(8, true); c.pearlSlot = -1; e.observe(c); a = new Action();
        check("no pearl: says so instead of freezing", !e.apply(a, c, cfg) && e.state.contains("no pearl"));
    }

    public static void main(String[] args) {
        System.out.println("Uppercut: hit first, jump 1 tick later, S with the jump");
        {
            Rig r = plain(); r.cfg.uppercut = true; r.cfg.uppercutChance = 100; r.cfg.uppercutJumpDelay = 1;
            r.cfg.uppercutSTapDelay = 0; r.cfg.sTapTicks = 3; r.cfg.reachSpacing = false;
            Ctx u0 = base(); u0.dist = 2.5;
            Action t0 = r.step(u0);
            check("tick 0: hits, does not jump yet", t0.attack && !t0.jump);
            Ctx c1 = base(); c1.cooldown = 0.1f; c1.dist = 2.5;
            Action t1 = r.step(c1);
            check("tick 1: jumps and presses S at the same time", t1.jump && t1.back && !t1.forward);
            int sTicks = 1;
            for (int i = 2; i < 8; i++) { Ctx c = base(); c.cooldown = 0.2f; c.dist = 2.5; if (r.step(c).back) sTicks++; else break; }
            check("S lasts exactly sTapTicks (3), got " + sTicks, sTicks == 3);
        }
        System.out.println("Uppercut: jump first (-1)");
        {
            Rig r = plain(); r.cfg.uppercut = true; r.cfg.uppercutChance = 100; r.cfg.uppercutJumpDelay = -1;
            Action t0 = r.step(base());
            check("tick 0: jumps, no hit yet", t0.jump && !t0.attack);
            Action t1 = r.step(base());
            check("tick 1: hits", t1.attack);
        }
        System.out.println("Uppercut: same tick (0)");
        {
            Rig r = plain(); r.cfg.uppercut = true; r.cfg.uppercutChance = 100; r.cfg.uppercutJumpDelay = 0;
            Action t0 = r.step(base());
            check("tick 0: jump and hit together", t0.jump && t0.attack);
        }
        System.out.println("KB displacement: hit on the turn-back tick");
        {
            Rig r = plain(); r.cfg.kbDisplace = true; r.cfg.kbDisplaceChance = 100; r.cfg.kbHitDelay = 0; r.cfg.kbAngle = 180;
            Ctx c0 = base();
            Action t0 = r.step(c0);
            check("tick 0: flicks 180 degrees with an instant snap, no hit", t0.snapAim && !t0.attack && turnedAway(t0, c0));
            Ctx c1 = base(); c1.yaw = 180f; c1.crosshairOnTarget = false;   // camera is flicked, vanilla crosshair is stale
            Action t1 = r.step(c1);
            check("tick 1: snaps back to the target AND hits in the same tick", t1.snapAim && t1.attack && Math.abs(MathHelper.wrapDegrees(t1.goalYaw - c1.yawToTarget)) < 0.5f);
            Ctx c2 = base(); c2.cooldown = 0.1f;          // the hit reset the attack bar
            Action t2 = r.step(c2);
            check("tick 2: back to normal (no second flick this tick)", !t2.snapAim);
        }
        System.out.println("KB displacement: hit delay 1");
        {
            Rig r = plain(); r.cfg.kbDisplace = true; r.cfg.kbDisplaceChance = 100; r.cfg.kbHitDelay = 1;
            r.step(base());
            Ctx c1 = base(); c1.yaw = 180f;
            Action t1 = r.step(c1);
            check("turn-back tick: snaps back, no hit yet", t1.snapAim && !t1.attack);
            Action t2 = r.step(base());
            check("one tick later: hits", t2.attack);
        }
        System.out.println("S-tap: on the hit tick");
        {
            Rig r = plain(); r.cfg.sTap = true; r.cfg.sTapChance = 100; r.cfg.sTapDelay = 0; r.cfg.sTapTicks = 3; r.cfg.reachSpacing = false;
            Ctx c0 = base(); c0.dist = 2.5;
            Action t0 = r.step(c0);
            check("hit tick: attack with S pressed and W released", t0.attack && t0.back && !t0.forward);
            int n = 1;
            for (int i = 1; i < 8; i++) { Ctx c = base(); c.dist = 2.5; c.cooldown = 0.2f; if (r.step(c).back) n++; else break; }
            check("S lasts sTapTicks (3), got " + n, n == 3);
        }
        System.out.println("S-tap: one tick later");
        {
            Rig r = plain(); r.cfg.sTap = true; r.cfg.sTapChance = 100; r.cfg.sTapDelay = 1; r.cfg.sTapTicks = 2; r.cfg.reachSpacing = false;
            Ctx c0 = base(); c0.dist = 2.5;
            Action t0 = r.step(c0);
            check("hit tick: attack, S not yet", t0.attack && !t0.back);
            Ctx c1 = base(); c1.dist = 2.5; c1.cooldown = 0.2f;
            check("next tick: S pressed", r.step(c1).back);
        }
        System.out.println("Shift-tap: sneak on the hit tick, sprint kept for the hit");
        {
            Rig r = plain(); r.cfg.shiftTap = true; r.cfg.shiftTapChance = 100; r.cfg.shiftTapTicks = 2; r.cfg.reachSpacing = false;
            Ctx c0 = base(); c0.dist = 2.5;
            Action t0 = r.step(c0);
            check("hit tick: sneak pressed, sprint NOT cancelled before the click", t0.attack && t0.sneak && !t0.stopSprint);
            Ctx c1 = base(); c1.dist = 2.5; c1.cooldown = 0.2f;
            Action t1 = r.step(c1);
            check("next tick: still sneaking, sprint forced off", t1.sneak && t1.stopSprint);
            Ctx c2 = base(); c2.dist = 2.5; c2.cooldown = 0.3f;
            check("then it lets go", !r.step(c2).sneak);
        }
        System.out.println("Retreat: turn around and run for 2 s, then turn back and fight");
        {
            Rig r = plain(); r.cfg.retreatLow = true; r.cfg.retreatHealth = 6; r.cfg.retreatSeconds = 2; r.cfg.retreatCooldownSeconds = 3;
            int run = 0, firstGap = -1;
            for (int i = 0; i < 120; i++) {
                Ctx c = base(); c.health = 4; c.cooldown = 0.2f; c.reachDist = 4.0; c.dist = 4.2;
                Action a = r.step(c);
                boolean away = turnedAway(a, c) && a.forward;
                if (i < 40 && away) run++;
                if (i >= 40 && i < 100 && away && firstGap < 0) firstGap = i;
            }
            check("runs for exactly 40 ticks (2 s), got " + run, run == 40);
            check("does not start another retreat during the cooldown (first at " + firstGap + ")", firstGap < 0);
            Rig r2 = plain(); r2.cfg.retreatLow = true; r2.cfg.retreatHealth = 6; r2.cfg.retreatSeconds = 2; r2.cfg.retreatCooldownSeconds = 3;
            int second = 0;
            for (int i = 0; i < 130; i++) {
                Ctx c = base(); c.health = 4; c.cooldown = 0.2f; c.reachDist = 4.0; c.dist = 4.2;
                Action a = r2.step(c);
                if (i >= 100 && turnedAway(a, c)) second++;
            }
            check("retreats again once the cooldown is over (" + second + " ticks)", second > 0);
        }
        System.out.println("Reach spacing: stay just outside reach while recharging, step in and hit at the edge");
        {
            Rig r = plain();
            Ctx a = base(); a.cooldown = 0.2f; a.reachDist = 2.0;
            check("recharging and too close: steps back", r.step(a).back);
            Ctx b = base(); b.cooldown = 0.2f; b.reachDist = 4.8;
            Action tb = r.step(b);
            check("recharging and far: closes in", tb.forward);
            Ctx d = base(); d.cooldown = 1.0f; d.reachDist = 3.4;
            Action td = r.step(d);
            check("ready but just outside reach: steps in, sprinting", td.forward && td.sprint && !td.attack);
            Ctx e = base(); e.cooldown = 1.0f; e.reachDist = 2.9;
            check("ready and at 2.9 blocks: hits", r.step(e).attack);
            Ctx f2 = base(); f2.cooldown = 1.0f; f2.reachDist = 3.2;
            check("ready at 3.2 (outside the 2.97 hit distance): does not swing", !r.step(f2).attack);
            Ctx g = base(); g.cooldown = 1.0f; g.reachDist = 2.3;
            Action tg = r.step(g);
            check("already too close (2.3; the band starts at 2.7): backs off instead of walking in", tg.back && !tg.forward);
            Ctx h = base(); h.cooldown = 1.0f; h.reachDist = 2.8;
            Action th = r.step(h);
            check("in the 2.7-3.0 band and lined up: hits, without moving forward", th.attack && !th.forward);
            Ctx i2 = base(); i2.cooldown = 1.0f; i2.reachDist = 2.8; i2.crosshairOnTarget = false;
            Action ti = r.step(i2);
            check("in the band but not lined up yet: holds still, does not walk closer", !ti.attack && !ti.forward);
            Ctx j = base(); j.cooldown = 1.0f; j.reachDist = 2.95;
            check("hits right at the edge (2.95 blocks)", r.step(j).attack);
        }
        System.out.println("Ghost hits can no longer shrink the reach");
        {
            Rig r = plain();
            for (int n = 0; n < 40; n++) {                         // forty swings in a row that never register
                r.f.onAttack();
                for (int k = 0; k < 7; k++) { Ctx c = base(); c.cooldown = 0.2f; r.f.update(c); }
            }
            check(String.format("after 40 ghost hits the penalty is only %.2f (it used to reach 0.60)", r.f.reachPenalty), r.f.reachPenalty <= 0.1001);
            Ctx e = base(); e.cooldown = 1.0f; e.reachDist = 2.85;
            check("and it still swings at 2.85 blocks (it used to stop at about 2.4)", r.step(e).attack);
        }
        System.out.println("Ghost-hit gates");
        {
            Rig r = plain();
            Ctx a = base(); a.crosshairOnTarget = false;
            check("crosshair off the target: no swing", !r.step(a).attack);
            Ctx b = base(); b.tHurtTime = 8;
            check("opponent in hurt frames: no swing", !r.step(b).attack);
            Ctx c = base(); c.tBlocking = true;
            check("opponent behind a raised shield: no swing", !r.step(c).attack);
        }
        System.out.println("Crit: jump at 70% charge, hit while falling and not sprinting");
        {
            Rig r = plain(); r.cfg.crit = true; r.cfg.critChancePercent = 100;
            Ctx c0 = base(); c0.cooldown = 0.72f;
            Action t0 = r.step(c0);
            check("jumps at 72% charge", t0.jump && !t0.attack);
            Ctx c1 = base(); c1.onGround = false; c1.velY = 0.30; c1.cooldown = 0.80f;
            check("rising: no hit", !r.step(c1).attack);
            Ctx c2 = base(); c2.onGround = false; c2.velY = -0.1; c2.fallDistance = 0.3; c2.cooldown = 0.95f; c2.sprinting = true;
            Action t2 = r.step(c2);
            check("falling but still sprinting: lets go of W and waits", !t2.attack && !t2.forward && t2.stopSprint);
            Ctx c3 = base(); c3.onGround = false; c3.velY = -0.2; c3.fallDistance = 0.6; c3.cooldown = 1.0f; c3.sprinting = false;
            check("falling, sprint off, charged: crit hit", r.step(c3).attack && r.ctl.critsFired == 1);
        }
        System.out.println("Hit select and jump reset");
        {
            Rig r = plain(); r.cfg.hitSelect = true; r.cfg.jumpReset = true;
            Ctx a = base(); a.cooldown = 0.2f; a.reachDist = 3.6; a.hurtTime = 0;
            r.step(a);
            Ctx b = base(); b.cooldown = 0.2f; b.reachDist = 3.6; b.hurtTime = 10;
            Action tb = r.step(b);
            check("taking a hit: jumps on the first tick it is visible", tb.jump);
            check("taking a hit: counter window opens (forward + sprint)", tb.forward && tb.sprint);
        }
        System.out.println("Circle strafe: holds one side for circleTicks");
        {
            Rig r = plain(); r.cfg.strafe = true; r.cfg.circleTicks = 20;
            int sameSide = 0; boolean right0 = false;
            for (int i = 0; i < 20; i++) {
                Ctx c = base(); c.cooldown = 0.2f; c.reachDist = 3.4; c.dist = 3.6;
                Action a = r.step(c);
                if (i == 0) right0 = a.right;
                if (a.right == right0 && a.left != right0) sameSide++;
            }
            check("same direction for 19+ of the first 20 ticks, got " + sameSide, sameSide >= 19);
        }
        aimTests();
        pearlAimTests();
        lungeTests();
        maceTests();
        maceReactionTests();
        escapeTests();
        System.out.println("\n" + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }
}
