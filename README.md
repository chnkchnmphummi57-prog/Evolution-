# Evolution (Fabric 1.21.11)

Sword / axe / mace PvP AI for singleplayer and servers you own. Open the menu with `[` (rebindable): pick a category on the left,
left-click a module to switch it, right-click it for its settings. `]` toggles the AI, `\` the HUD.

Build: push to GitHub and run the workflow, or `gradle build`. Needs Fabric API and YACL (YACL is only used for the server allowlist editor).

## 0.9.0
- Movement fix: key presses follow the real key state every tick. Before, the bot kept a record of "keys I pressed"; when the game cleared
  the keys (focus change, respawn, a screen) the record went stale and the keys were never pressed again.
- Aim Lock: the camera follows the opponent's live position every frame with feed-forward, so a strafing opponent stays centred
  (about 0.3 deg off at 144 FPS). It turns smoothly with a speed cap and never teleports. Control loop 240 Hz inside each frame.
- Reach: hits from a 2.7-3.0 band (Min reach / Max reach), never walks closer. Ghost hits can no longer shrink the reach (it used to
  collapse to about 2.4).
- Mace: the wind charge is the held item between hits, so the mace swap is instant. Mid-air pearl aimed from distance and height,
  shield-or-pearl choice when the opponent is above, pearl catch after blocking, stun slam.
- Retreat: pearl away after a stun slam at low health or after a totem pop, then eat a golden apple, then boost potions.
- Menu: new Aim category, Input moved to Settings, Mace split into Wind Charge Smash / Mace Defense / Pearl Catch / Spear Lunge.
- dev-tests: 118 scripted checks.

## 0.8.0
- Uppercut: hit first, then jump N ticks later (adjustable: also together, or jump first), then S.
- KB displacement: the hit now goes out on the turn-back tick (before that tick's rotation packet), which is what displaces the knockback.
  Flick angle, flick length and hit delay are adjustable.
- Mace chain: adjustable wind cooldown, chain after a landed smash, stun slam (axe their shield in the air, then slam), shield up
  when the opponent is above, optional pearl catch (look up, throw a pearl, wind charge). The HUD shows why it is not running.
- Spear lunge: holds a wind charge before every lunge, repeats until the opponent is close, predicts the closing speed so it does
  not overshoot. Real click or STAB packet.
- Font selector (Roboto, Source Sans, Mono, Unicode, Minecraft). Fonts are bundled, licences in `licenses/`.
- `dev-tests/run.sh` runs 66 scripted checks of the combat logic.

## 0.7.0
- Kept: crit (low-charge jump start), crit response, jump reset (react / predict), W/S/shift taps, hit select, circle strafe,
  retreat (turn around, run N seconds, turn back), shield break, attribute swap, totem / eat / healing pots, ML, HUD, watermark.
- New: reach spacing (hit at the edge of reach), shift-tap on the hit tick, S-tap on the hit tick or one tick later,
  uppercut (jump + hit together, S), KB displacement (flick 180, turn back, hit), wind-charge smash rewritten.
- Real keyboard and click events in Mouse & keyboard mode, aim gate against ghost hits.
- Removed: block-hit, corner hit, delayed hit, sprint-cut, delayed crit, P-crit, wall-pin, crosshair shake, turn-back, sweep, auto web,
  and the Pot / NethPot / SMP / UHC kits (the pot, totem and eat features stay).
- ML: `ml/run.bat` or `ml/run.sh` trains and writes the model where the mod reloads it by itself. See `ml/README.md`.

Tick limit: Minecraft runs input once per 50 ms tick, so "instant" means the first tick the action is possible.
