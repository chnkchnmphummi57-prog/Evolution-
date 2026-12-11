package dev.pvpai.rules;

import dev.pvpai.act.Action;
import dev.pvpai.config.ModConfig;
import dev.pvpai.observe.Ctx;

import java.util.Random;

/**
 * Retreat, the Mace way: when you have just been stun-slammed (a big chunk of health gone within 10 ticks) and are at or below
 * pearlAwayHealth, or when your totem just popped, throw an ender pearl AWAY from the opponent, then eat a golden apple, then drink or
 * throw the boost potions you carry (strength, speed, resistance, regeneration, absorption) that you do not already have.
 * Ticks: aim away with the pitch that lands the pearl pearlAwayDist blocks away, take the pearl, throw, wait for the teleport,
 * eat, boost. Every step is written to `state`.
 */
public final class EscapeController {
    private enum P { IDLE, AIM, THROW, LAND, EAT, BOOST }

    private P p = P.IDLE;
    private int ticks, cooldown, popTicks, eatTicks, boosts, boostWait, drinkTicks, hi;
    private final float[] hist = new float[10];
    private boolean prevTotem, seenTotem;
    private double yawAway;
    private final Random rng = new Random();
    public boolean smart;
    public String state = "";

    public void reset() {
        p = P.IDLE; ticks = 0; cooldown = 0; popTicks = 0; eatTicks = 0; boosts = 0; boostWait = 0; drinkTicks = 0; hi = 0;
        java.util.Arrays.fill(hist, 0f); prevTotem = false; seenTotem = false; state = "";
    }

    /** Call every tick before apply: remembers recent health (to spot a stun slam) and notices a popped totem. */
    public void observe(Ctx c) {
        hist[hi] = c.health;
        hi = (hi + 1) % hist.length;
        if (c.offhandTotem) seenTotem = true;
        if (seenTotem && prevTotem && !c.offhandTotem) popTicks = 80;           // the offhand totem was used up
        prevTotem = c.offhandTotem;
        if (popTicks > 0) popTicks--;
    }

    private float peak() { float m = 0; for (float h : hist) m = Math.max(m, h); return m; }

    private void finish(ModConfig cfg) { p = P.IDLE; cooldown = cfg.escapeCooldownTicks; ticks = 0; }

    /** @return true while it is driving the action. */
    public boolean apply(Action a, Ctx c, ModConfig cfg) {
        if (cooldown > 0) cooldown--;
        if (p == P.IDLE) {
            state = "";
            if (!cfg.pearlAway || cooldown > 0 || c.dist > 14) return false;
            boolean stunned = peak() - c.health >= cfg.bigHitDamage && c.health <= cfg.pearlAwayHealth;
            boolean popped = cfg.pearlAwayOnPop && popTicks > 0;
            if (!stunned && !popped) return false;
            if (c.pearlSlot < 0) { state = "escape: no pearl in the hotbar"; return false; }
            popTicks = 0;
            p = P.AIM; ticks = 0;
            yawAway = c.yawToTarget + 180.0 + (smart ? rng.nextInt(31) - 15 : 0);
        }
        ticks++;
        a.attack = false; a.jump = false; a.use = false;
        a.forward = false; a.back = false; a.left = false; a.right = false; a.sprint = false;

        switch (p) {
            case AIM -> {
                PearlAim.Result r = PearlAim.solve(cfg.pearlAwayDist, -1.6);
                a.aim = true; a.snapAim = true; a.goalYaw = (float) yawAway; a.goalPitch = (float) r.pitch;
                double yawErr = Math.abs(((c.yaw - yawAway) % 360 + 540) % 360 - 180);
                if (yawErr < 4 && Math.abs(c.pitch - r.pitch) < 4) { a.selectSlot = c.pearlSlot; p = P.THROW; ticks = 0; }
                else if (ticks > 6) { finish(cfg); cooldown = 100; }
                state = "escape: aiming the pearl away";
            }
            case THROW -> {
                PearlAim.Result r = PearlAim.solve(cfg.pearlAwayDist, -1.6);
                a.aim = true; a.goalYaw = (float) yawAway; a.goalPitch = (float) r.pitch;
                a.selectSlot = c.pearlSlot;
                if (c.selectedSlot == c.pearlSlot) { a.use = true; p = P.LAND; ticks = 0; state = "escape: pearl thrown"; }
                else if (ticks > 6) { finish(cfg); cooldown = 100; state = "escape: pearl not in hand"; }
                else state = "escape: taking the pearl";
            }
            case LAND -> {
                if (c.dist > 8 || ticks > 40) { p = P.EAT; ticks = 0; eatTicks = 0; }
                state = "escape: waiting for the pearl to land";
            }
            case EAT -> {
                if (!cfg.escapeEat || c.foodSlot < 0 || c.health >= c.maxHealth - 1) { p = P.BOOST; ticks = 0; boosts = 0; boostWait = 0; drinkTicks = 0; }
                else {
                    eatTicks++;
                    a.selectSlot = c.foodSlot; a.use = true;
                    if (eatTicks > 45 || (eatTicks > 6 && !c.usingItem) || c.dist < 5) { p = P.BOOST; ticks = 0; boosts = 0; boostWait = 0; drinkTicks = 0; }
                    state = "escape: eating";
                }
            }
            case BOOST -> {
                boolean any = cfg.escapePots && boosts < 3 && (c.boostSplashSlot >= 0 || c.boostSlot >= 0);
                if (!any || ticks > 150) { finish(cfg); state = "escape: done"; return true; }
                if (boostWait > 0) { boostWait--; state = "escape: boosting"; return true; }
                if (c.boostSplashSlot >= 0 && drinkTicks == 0) {                         // splash: look down and throw at your feet
                    a.aim = true; a.snapAim = true; a.goalPitch = 90f; a.goalYaw = c.yaw;
                    if (c.pitch >= 75f) {
                        a.selectSlot = c.boostSplashSlot;
                        if (c.selectedSlot == c.boostSplashSlot) { a.use = true; boosts++; boostWait = 8; }
                    }
                    state = "escape: throwing a boost potion";
                } else {                                                                  // drinkable: hold use until it is finished
                    a.selectSlot = c.boostSlot; a.use = true;
                    drinkTicks++;
                    if (drinkTicks > 40 || (drinkTicks > 6 && !c.usingItem)) { boosts++; boostWait = 4; drinkTicks = 0; }
                    state = "escape: drinking a boost potion";
                }
            }
            default -> { }
        }
        return true;
    }
}
