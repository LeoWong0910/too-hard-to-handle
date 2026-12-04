# Too Hard To Handle

A multiplayer prank mod for **Minecraft 26.3** (Fabric). Hold a key to charge up a bottle of something
unpleasant in your hand, shake it until it is about to burst, then let it go — whoever is standing in
front of you gets a face full of white foam.

No damage is dealt on purpose. It is all about the humiliation.

---

## Features

| | |
|---|---|
| **Hold-to-charge** | Hold the key (default **G**, rebindable) to charge. Releasing early bleeds the charge away and smoothly retracts your arm for everyone nearby. |
| **Smooth hand shake (1st & 3rd person)** | Tick-interpolated, FPS-independent animation for both right-handed and left-handed players, including instant local F5 third-person preview. |
| **Crosshair HUD & daily pips** | Compact frosted bubble-gradient bar directly under the crosshair (clears the attack indicator; configurable back above the hotbar), with cooldown bar, ready flash, and daily remaining pips. |
| **Line-of-sight white foam blast** | A 6.5 block cone emitted from your main hand with solid-block raycasting (passes through grass/flowers, blocked by walls), hitting players, animals, and mobs. |
| **Pixel-art foam overlay** | Anyone hit gets a smooth 60+ FPS pixel-art overlay: initial white splash flash, radial edge vignette, organic foam blobs, and stratified teardrop gravity drips. |
| **Animal panic & gross foam** | Hitting animals or mobs deals a half-heart hit impact, makes peaceful mobs panic and flee, applies Nausea II + Slowness, and leaves gross white foam (`SPIT`, `SNOWFLAKE`, `WHITE_SMOKE`) dripping off them for 4 seconds. |
| **Ground foam cloud** | Hitting a solid block leaves a shrinking dragon's-breath style foam cloud for 3 seconds that inflicts Nausea and Slowness on anyone inside. |
| **Daily limit (overworld day)** | 3 pranks per in-game overworld day (sleeping overnight resets the count and refills HUD pips). The 4th attempt is refused with a sound, an `OUCH!` title, and configured `overuseDamage` (default half a heart). |
| **Expressive layered audio** | Accelerating high-pitched slime-step charging rhythm layered with custom `charge_fizz.ogg`, followed by a punchy 3-stage cork-pop + pressurized foam burst (`spray_burst.ogg`) and six-layer slime squelch on hit. |
| **JSON config & hot reload** | Generates `config/toohardtohandle.json` on startup, synced to clients and reloadable live via `/thth reload`. |
| **Localised** | English, 繁體中文（台灣）, 繁體中文（香港）and 简体中文. |

---

## Requirements

* **Minecraft 26.3**
* **Fabric Loader** 0.20.1 or newer
* **Fabric API** (`0.167.0+26.3` or matching 26.3)
* **Java 25**

## Installation

1. Install Fabric Loader for Minecraft 26.3.
2. Drop [Fabric API](https://modrinth.com/mod/fabric-api) into your `mods/` folder.
3. Drop `toohardtohandle-1.1.0+mc26.3.jar` into the same `mods/` folder.
4. **Multiplayer:** the mod must be installed on the server *and* on every client that wants to see the fun.

## Usage

| Action | Default |
|---|---|
| Charge | Hold **G** (change it in *Options → Controls → Key Binds → Too Hard To Handle*) |
| Fire | Automatic when the charge bar is full |
| Aim | At players or animals/mobs (line-of-sight checked), or at blocks for a lingering foam cloud |

While charging or cooling down, a compact foam bar and daily remaining pips appear just below the crosshair.
Single merged Action Bar messages show hit/miss results along with your remaining daily uses.

## Commands

| Command | Permission | Description |
|---|---|---|
| `/thth status` | All players | Check remaining daily pranks and current cooldown. |
| `/thth demo` | Operator (level 2) | Prank yourself — full foam overlay, face splash, particles, and debuffs. |
| `/thth blast` | Operator (level 2) | Fire once immediately, ignoring cooldown (still counts against daily limit). |
| `/thth stress <1-10>` | Operator (level 2) | Fire N times in a row to test the daily-limit punishment. |
| `/thth reset [player]` | Operator (level 2) | Reset daily prank count and cooldown for yourself or a target player. |
| `/thth reload` | Operator (level 2) | Reload `config/toohardtohandle.json` and sync settings to online players. |
| `/ththshake` | Client-side | Preview the hand shake for 10 seconds without holding a key. |

## Configuration (`config/toohardtohandle.json`)

Generated automatically on first launch and editable without recompiling. Run `/thth reload` in-game to apply changes immediately.

| Key | Default | Meaning |
|---|---|---|
| `chargeTicks` | `40` | Ticks of holding for a full charge (`20` = 1 second) |
| `cooldownTicks` | `60` | Cooldown ticks after firing |
| `dailyLimit` | `3` | Pranks per overworld day (`0` = unlimited) |
| `overuseDamage` | `1.0` | Damage dealt when exceeding `dailyLimit` (`1.0` = half a heart, `0` = no damage) |
| `blastRange` | `6.5` | Cone range in blocks |
| `coneCos` | `0.90` | Cosine of cone half-angle (~25°, higher = narrower) |
| `burstParticles` | `60` | Particles per blast |
| `hitBlurTicks` | `100` | How long the victim's foam overlay lasts |
| `hitBlurOpacity` | `0.92` | Maximum opacity of the foam overlay |
| `hitNauseaTicks` / `hitNauseaAmplifier` | `140` / `1` | Nausea duration / level (`1` = Nausea II) |
| `hitSlownessTicks` | `70` | Slowness duration |
| `hitFoamTicks` | `80` | Lingering white foam particle duration |
| `mobHitDamage` | `1.0` | Hit damage on animals/mobs (`1.0` = half a heart, `0` = no damage) |
| `cloudDurationTicks` / `cloudRadius` | `60` / `2.2` | Ground foam cloud lifetime and radius |
| `handDropBase` / `handDropExtra` | `0.38` / `0.26` | How far the first-person hand sinks |
| `thirdPersonArmXRot` / `thirdPersonArmZRot` | `-0.40` / `-0.22` | Third-person dominant arm pose |
| `hudBelowCrosshair` | `true` | Place HUD below crosshair (`false` moves it above the hotbar) |

## Building from source

```bash
git clone https://github.com/leowong0910/too-hard-to-handle.git
cd too-hard-to-handle
./gradlew build
# -> build/libs/toohardtohandle-1.1.0.jar
```

Useful development tasks:

```bash
./gradlew runClient    # launch Minecraft with the mod loaded
./gradlew runDatagen   # headless smoke test
```

The Gradle toolchain expects **JDK 25** (configured automatically via `toolchain.languageVersion = 25` in `build.gradle`, or set `JAVA_HOME` to JDK 25).

## Project structure

```
src/main/java/com/leowong0910/toohardtohandle/
  TooHardToHandle.java          server side: packets, LOS cone hit detection, audio, effects, daily limit, commands
  config/PrankConfig.java       JSON configuration (config/toohardtohandle.json) + validation & hot reload
  network/PrankPayloads.java    five record-based packets (charge pulse, blast, charge state, hit, sync state)
src/client/java/com/leowong0910/toohardtohandle/client/
  TooHardToHandleClient.java    key binding, tick-interpolated charge/recoil state, sync, face particles
  PrankHudRenderer.java         crosshair charge/cooldown bar, daily pips, procedural pixel-art foam overlay
  OtherPlayerCharge.java        smooth third-person charge blend/retract tracker for nearby players
  ChargingState.java            duck interface used to pass blend, ratio, and handedness through render states
  mixin/                        first-person hand pose/shake, third-person dominant arm pose
src/main/resources/assets/toohardtohandle/
  lang/                         en_us, zh_tw, zh_hk, zh_cn
  sounds/                       custom synthesized .ogg files
```

### How the animation works on 26.3

Minecraft 26.3 renders the first-person hand from a render state and no longer has a `HeldItemRenderer`,
so the hand motion is applied cleanly in two non-overlapping places:

* `FirstPersonHandHeightMixin` lowers `mainHandHeight` / `oldMainHandHeight` and adds view bob using tick-interpolated blend weights
* `FirstPersonShakeMixin` adds lateral pull-in, 3D multi-frequency wrist shake, continuous thump pulses, and recoil kick to the `PoseStack` right before `FirstPersonHandsAndItemsRenderer.submitHandsWithItems`

The third-person arm pose is driven by `AvatarChargingMixin` + `PlayerArmPoseMixin` (`PlayerModel.setupAnim`), mirroring automatically for left-handed players and reading local state directly in F5.

## License

MIT — see [LICENSE](LICENSE). In short: use it, fork it, ship it in modpacks, sell it if you want,
as long as you keep the copyright notice and this permission notice with the software.

## Tasks

- ✅ Bugbot: block blasts from spectators / dead players (server + client)
- ✅ Bugbot: mob cone LOS accepts any clear in-cone aim point (eye or body)
- ✅ Bugbot: overuse subtitle uses `overuseDamage` (and a no-damage variant)
- ✅ CI: Gradle dependency cache + one retry to survive Maven Central HTTP 429
- ✅ GitHub Release `v1.1.0` published with `toohardtohandle-1.1.0+mc26.3.jar`

## Credits

* Leo Wong — idea and everything else
* Built with [Fabric](https://fabricmc.net/) and [Fabric Loom](https://github.com/FabricMC/fabric-loom)
