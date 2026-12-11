package dev.pvpai.rules;

import dev.pvpai.act.Action;
import dev.pvpai.config.Kit;
import dev.pvpai.config.ModConfig;
import dev.pvpai.observe.Ctx;

import java.util.Random;

/**
 * Mace chain, one step per tick:
 *  (optional, pearlGround) look up, throw a pearl, wait pearlDelay ticks
 *  AIM    look straight down (an instant snap, so the charge lands at your feet)
 *  SELECT switch to the wind charge, then jump and throw on the SAME tick
 *  FLY    steer at the opponent while holding the wind charge (its attack bar refills in ~5 ticks, so the swap to the mace is instant).
 *         Mid-air pearl (pearlAir): when the opponent is far or high, throw a pearl at them, aimed from distance and height.
 *         If the opponent is blocking: axe their shield first (stun slam), then slam.
 *  SMASH  hit while falling more than 1.5 blocks
 * Reactions when the opponent is ABOVE you: shield up, or with pearlInsteadOfShield % a pearl catch instead; when they come back
 * down (you blocked), pearl catch and slam them (pearlAfterBlock).
 * After a smash that lands the chain keeps going with a short cooldown. Every reason it is NOT running is written to `state`.
 */
public final class MaceController {
    private enum P { IDLE, PAIM, PSEL, PWAIT, AIM, SELECT, FLY }

    private P p = P.IDLE;
    private int ticks, cooldown, awaitHit, stunWait, chain, pearlCooldown, pearlWait, aboveTicks, air, rollCtr;
    private boolean stunDone, wasAbove, airDone, airForce;
    private float smashHealth;
    private final Random rng = new Random();
    public boolean smart;
    public String state = "";

    public void reset() {
        p = P.IDLE; ticks = 0; cooldown = 0; awaitHit = 0; stunWait = 0; chain = 0; pearlCooldown = 0; pearlWait = 0;
        aboveTicks = 0; air = 0; stunDone = false; wasAbove = false; airDone = false; airForce = false; state = "";
    }

    private boolean chance(int pct) {
        if (pct <= 0) return false;
        if (pct >= 100) return true;
        if (smart) return rng.nextInt(100) < pct;
        return (rollCtr++ % Math.max(1, Math.round(100f / pct))) == 0;
    }

    /** @return true while the combo is driving the action. */
    public boolean apply(Action a, Ctx c, ModConfig cfg) {
        if (!cfg.useWindCharge) { p = P.IDLE; state = ""; return false; }
        if (cfg.kit != Kit.MACE) {
            p = P.IDLE;
            state = (c.windSlot >= 0 || c.maceSlot >= 0) ? "mace: Kit is not Mace" : "";
            return false;
        }
        if (c.windSlot < 0) { p = P.IDLE; state = "mace: no wind charge in the hotbar"; return false; }
        if (cooldown > 0) cooldown--;
        if (pearlCooldown > 0) pearlCooldown--;
        ticks++;

        // Did the last smash land? Then keep the chain going.
        if (awaitHit > 0) {
            awaitHit--;
            if (c.tHurtTime >= 7 || c.tHealth < smashHealth - 0.01f) {
                awaitHit = 0; chain++;
                if (cfg.maceChain) cooldown = Math.min(cooldown, 8);
            }
        }

        // The opponent above us: the shield (Utility) is the default. Sometimes a pearl catch instead, and one after we blocked.
        boolean above = c.dyFeet >= cfg.shieldAboveHeight && Math.hypot(c.dx, c.dz) <= 8.0;
        boolean rising = above && !wasAbove, falling = !above && wasAbove && aboveTicks >= 3;
        aboveTicks = above ? aboveTicks + 1 : 0;
        wasAbove = above;
        boolean pearlReady = cfg.pearlCatch && c.pearlSlot >= 0 && pearlCooldown == 0;
        boolean force = false;
        if (p == P.IDLE && pearlReady && c.onGround) {
            if (rising && chance(cfg.pearlInsteadOfShield)) force = true;          // pearl catch instead of the shield
            else if (falling && cfg.pearlAfterBlock) force = true;                  // we blocked it: counter
        }

        int smashSlot = c.maceSlot >= 0 ? c.maceSlot : Utility.weaponSlot(c, cfg);
        int holder = Utility.holderSlot(c, cfg);                                  // wind charge (bar refills in ~5 ticks) or sword
        boolean swap = cfg.attributeSwap && holder >= 0 && smashSlot >= 0 && smashSlot != holder;
        int hold = swap ? holder : smashSlot;                                      // what we hold while the weapon "charges"

        if (p == P.IDLE) {
            String why = cooldown > 0 ? "cooldown " + cooldown
                    : !c.onGround ? "not on the ground"
                    : c.dist < 1.5 ? "opponent too close"
                    : c.dist > 14.0 ? String.format("opponent too far (%.0f)", c.dist)
                    : c.health <= cfg.retreatHealth ? "health too low"
                    : (cfg.maceShield && above) ? "opponent above, shield up"
                    : c.tHurtTime > 1 ? "opponent in hurt frames"
                    : null;
            if (!force && why != null) { state = "mace: waiting (" + why + ")" + (chain > 0 ? ", chain " + chain : ""); return false; }
            airForce = force;                                                      // a reaction chain always uses the mid-air pearl
            p = (cfg.pearlGround && pearlReady && !force) ? P.PAIM : P.AIM;
            ticks = 0; stunDone = false; airDone = false; air = 0;
        }

        a.attack = false; a.use = false;
        if (p == P.PAIM || p == P.PSEL || p == P.PWAIT || p == P.AIM || p == P.SELECT) {        // stand still while setting up
            a.forward = false; a.back = false; a.left = false; a.right = false; a.sprint = false; a.jump = false;
        }
        switch (p) {
            case PAIM -> {
                a.aim = true; a.snapAim = true; a.goalPitch = -cfg.pearlPitch; a.goalYaw = c.yawToTarget;     // look up, instantly
                if (c.pitch <= -(cfg.pearlPitch - 8)) { a.selectSlot = c.pearlSlot; p = P.PSEL; ticks = 0; }
                else if (ticks > 6) { p = P.AIM; pearlCooldown = 40; ticks = 0; }
                state = "mace: look up (pearl)";
            }
            case PSEL -> {
                a.aim = true; a.snapAim = true; a.goalPitch = -cfg.pearlPitch; a.goalYaw = c.yawToTarget;
                a.selectSlot = c.pearlSlot;
                if (c.selectedSlot == c.pearlSlot) {
                    a.use = true;                                                                           // throw it straight up
                    pearlWait = Math.max(0, cfg.pearlDelay); pearlCooldown = cfg.pearlCooldownTicks;
                    p = P.PWAIT; ticks = 0;
                    state = "mace: pearl thrown";
                } else if (ticks > 6) { p = P.AIM; pearlCooldown = 40; ticks = 0; }
                else state = "mace: pearl";
            }
            case PWAIT -> {
                a.selectSlot = c.windSlot;                                                                  // wind charge in hand, AFTER the pearl
                if (--pearlWait <= 0) { p = P.AIM; ticks = 0; }
                state = "mace: waiting for the pearl (" + Math.max(0, pearlWait) + ")";
            }
            case AIM -> {
                a.aim = true; a.snapAim = true; a.goalPitch = 90f; a.goalYaw = c.yawToTarget;               // 1: look down, instantly
                if (c.pitch >= 80f) { a.selectSlot = c.windSlot; p = P.SELECT; ticks = 0; }                 // 2: arrived: switch to the wind charge
                else if (ticks > 6) { p = P.IDLE; cooldown = cfg.windCooldownTicks / 2; }
                state = "mace: look down";
            }
            case SELECT -> {
                a.aim = true; a.snapAim = true; a.goalPitch = 90f; a.goalYaw = c.yawToTarget;
                a.selectSlot = c.windSlot;
                if (c.selectedSlot == c.windSlot) {                                                         // 3: in hand: jump and throw together
                    a.jump = true; a.use = true;
                    p = P.FLY; ticks = 0;
                    state = "mace: jump + throw";
                } else if (ticks > 6) { p = P.IDLE; cooldown = cfg.windCooldownTicks / 2; }
                else state = "mace: wind charge";
            }
            case FLY -> {
                a.selectSlot = hold; a.forward = true; a.sprint = false; a.fastAim = true;
                boolean aimed = !cfg.requireCrosshair || c.crosshairOnTarget;
                boolean hurtOk = !cfg.hurtGuard || c.tHurtTime <= 1;
                boolean inReach = c.reachDist <= cfg.reach - cfg.reachMargin;

                // Mid-air pearl, aimed from how far and how high the opponent is.
                boolean airWanted = pearlReady && (cfg.pearlAir || airForce) && !airDone && !c.onGround && c.velY < 0.3
                        && (airForce || c.dist >= cfg.pearlMinDist || c.tAltitude >= cfg.pearlMinHeight);
                if (airWanted || air == 1) {
                    PearlAim.Result r = PearlAim.solve(Math.hypot(c.dx, c.dz), c.dy);
                    a.aim = true; a.snapAim = true; a.goalYaw = c.yawToTarget; a.goalPitch = (float) r.pitch;
                    a.selectSlot = c.pearlSlot;
                    if (air == 0) { air = 1; state = "mace: pearl (mid-air), aiming"; }
                    else if (c.selectedSlot == c.pearlSlot) {
                        a.use = true; air = 0; airDone = true; pearlCooldown = cfg.pearlCooldownTicks;
                        state = "mace: pearl thrown (mid-air)";
                    } else state = "mace: pearl (mid-air)";
                    return true;
                }

                // Stun slam: opponent blocking in the air -> axe their shield first (works at any charge), then slam.
                if (cfg.stunSlam && c.tBlocking && !stunDone && c.axeSlot >= 0 && !c.onGround && inReach && aimed) {
                    a.selectSlot = c.axeSlot; a.attack = true;
                    stunDone = true; stunWait = Math.max(0, cfg.stunSlamDelay);
                    state = "mace: stun (axe)";
                    return true;
                }
                if (stunDone && stunWait > 0) { stunWait--; a.selectSlot = hold; state = "mace: stun slam wait"; return true; }

                boolean charged = stunDone || (swap ? c.cooldown >= 0.92f : (c.cooldown >= 0.6f || ticks > 30));
                boolean shielded = c.tBlocking && !stunDone;                                      // a slam into a raised shield does nothing
                boolean smash = !c.onGround && c.velY < 0 && c.fallDistance > 1.5 && inReach && aimed && hurtOk && charged && !shielded;
                boolean teleported = airDone && inReach && aimed && hurtOk && c.cooldown >= 0.92f && !shielded;   // pearled next to them: just hit
                if (smash || teleported) {
                    if (swap || stunDone) a.selectSlot = smashSlot;                               // attribute swap: borrowed bar, mace hit
                    a.attack = true;
                    p = P.IDLE; cooldown = cfg.windCooldownTicks;
                    awaitHit = 10; smashHealth = c.tHealth;
                    state = "mace: smash";
                } else if ((c.onGround && ticks > 3) || ticks > 80) {
                    p = P.IDLE; cooldown = cfg.windCooldownTicks / 2;
                    state = "mace: no smash (landed)";
                } else {
                    state = !(c.fallDistance > 1.5) ? "mace: rising" : !aimed ? "mace: aiming" : !charged ? "mace: charging" : shielded ? "mace: opponent blocking" : "mace: smash";
                }
            }
            default -> { }
        }
        return true;
    }
}
