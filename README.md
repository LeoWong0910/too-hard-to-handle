# Too Hard To Handle

A multiplayer prank mod for **Minecraft 26.3** (Fabric). Hold a key to charge up a bottle of something
unpleasant in your hand, shake it until it is about to burst, then let it go — whoever is standing in
front of you gets a face full of white foam.

No damage is dealt on purpose. It is all about the humiliation.

---

## Features

| | |
|---|---|
| **Hold-to-charge** | Hold the key (default **G**, rebindable) to charge. Charge leaks away if you let go early. |
| **Real hand shake** | First person: the hand sinks to the bottom of the screen and shakes with a layered, non-repeating motion that gets wilder as the charge builds. Third person: your arm hangs down and shakes where everyone can see it. |
| **White particle blast** | A 6.5 block cone of snowflakes, white smoke and poof particles, with a short recoil kick. |
| **Screen full of foam** | Anyone hit gets a 5 second white overlay: an initial flash, then foam streaks slowly running down the screen. |
| **Foam on the face** | White particles keep coming off the victim's head for 4 seconds, visible to every nearby player. |
| **Nausea debuff** | Nausea II for 7 seconds plus Slowness, so they have to stand there and suffer. |
| **Foam cloud on the ground** | Missing and hitting a block leaves a dragon's-breath style cloud for 3 seconds that shrinks away. Standing in it makes you queasy. |
| **Daily limit** | 3 pranks per in-game day. The 4th attempt is refused, shows an `OUCH!` title and costs you half a heart. |
| **Custom sounds** | Hand-synthesised `.ogg` files: fizzing charge, spray burst, wet splat, plus a chaotic six-layer slime squelch on impact. |
| **Localised** | English, 繁體中文（台灣）, 繁體中文（香港）and 简体中文. |

---

## Requirements

* **Minecraft 26.3**
* **Fabric Loader** 0.20.1 or newer
* **Fabric API** (any version matching 26.3)
* **Java 25**

## Installation

1. Install Fabric Loader for Minecraft 26.3.
2. Drop [Fabric API](https://modrinth.com/mod/fabric-api) into your `mods/` folder.
3. Drop `toohardtohandle-1.0.1.jar` into the same `mods/` folder.
4. **Multiplayer:** the mod must be installed on the server *and* on every client that wants to see the fun.

## Usage

| Action | Default |
|---|---|
| Charge | Hold **G** (change it in *Options → Controls → Key Binds → Too Hard To Handle*) |
| Fire | Automatic when the charge bar is full |
| Aim | At players, or at the ground for a foam cloud |

A charge bar appears above the hotbar while charging; a thin line underneath shows the cooldown.
Action bar messages tell you how many pranks you have left today.

## Commands

All of these require cheats / operator permissions.

| Command | Description |
|---|---|
| `/thth demo` | Prank yourself — full white overlay, foam and debuffs. Handy for previewing the effect. |
| `/thth blast` | Fire once immediately, ignoring the cooldown (still counts against the daily limit). |
| `/thth stress <1-10>` | Fire N times in a row. Used to test the daily-limit punishment. |
| `/ththshake` | Client-side: preview the hand shake for 10 seconds without holding a key. |

## Configuration

Everything is a constant at the top of
`src/main/java/com/leowong0910/toohardtohandle/TooHardToHandle.java`:

| Constant | Default | Meaning |
|---|---|---|
| `CHARGE_TICKS` | `40` | Ticks of holding for a full charge (20 = 1 second) |
| `COOLDOWN_TICKS` | `60` | Cooldown after firing |
| `BLAST_RANGE` | `6.5` | Cone range in blocks |
| `CONE_COS` | `0.90` | Cosine of the cone half-angle (~25°, higher = narrower) |
| `BURST_PARTICLES` | `60` | Particles per blast |
| `HIT_BLUR_TICKS` | `100` | How long the victim's screen stays white |
| `HIT_BLUR_OPACITY` | `0.92` | Maximum opacity of the white overlay |
| `HIT_NAUSEA_TICKS` / `HIT_NAUSEA_AMPLIFIER` | `140` / `1` | Nausea duration / level |
| `HIT_SLOWNESS_TICKS` | `70` | Slowness duration |
| `HIT_FOAM_TICKS` | `80` | Face-foam particle duration |
| `CLOUD_DURATION_TICKS` / `CLOUD_RADIUS` | `60` / `2.2` | Ground foam cloud lifetime and radius |
| `DAILY_LIMIT` | `3` | Pranks per in-game day |
| `HAND_DROP_BASE` / `HAND_DROP_EXTRA` | `0.40` / `0.28` | How far the first-person hand sinks |
| `THIRD_PERSON_ARM_XROT` / `THIRD_PERSON_ARM_ZROT` | `-0.40` / `-0.22` | Third-person arm pose |

## Building from source

```bash
git clone https://github.com/leowong0910/too-hard-to-handle.git
cd too-hard-to-handle
./gradlew build
# -> build/libs/toohardtohandle-1.0.1.jar
```

Useful development tasks:

```bash
./gradlew runClient    # launch Minecraft with the mod loaded
./gradlew runDatagen   # headless smoke test
```

The Gradle build expects **JDK 25** (see `org.gradle.java.home` in `gradle.properties`).

## Project structure

```
src/main/java/com/leowong0910/toohardtohandle/
  TooHardToHandle.java          server side: packets, cone hit detection, effects, daily limit
  network/PrankPayloads.java    three record-based packets (charge pulse, blast, hit)
src/client/java/com/leowong0910/toohardtohandle/client/
  TooHardToHandleClient.java    key binding, charge logic, HUD (bars + white overlay), face particles
  OtherPlayerCharge.java        tracks which other players are charging
  ChargingState.java            duck interface used to pass the flag through render states
  mixin/                        first-person hand pose, third-person arm pose
src/main/resources/assets/toohardtohandle/
  lang/                         en_us, zh_tw, zh_hk, zh_cn
  sounds/                       generated .ogg files
```

### How the animation works on 26.3

Minecraft 26.3 renders the first-person hand from a render state and no longer has a `HeldItemRenderer`,
so the hand motion is applied in two places:

* `FirstPersonHandHeightMixin` lowers `mainHandHeight` / `xBob` / `yBob` in the render state
* `FirstPersonShakeMixin` adds the layered shake (and the recoil kick) to the `PoseStack` right before
  `FirstPersonHandsAndItemsRenderer.submitHandsWithItems` submits the hands

The third-person arm is posed in `PlayerArmPoseMixin` (`PlayerModel.setupAnim`), driven by a charge flag
the server broadcasts to nearby clients.

## License

MIT — see [LICENSE](LICENSE). In short: use it, fork it, ship it in modpacks, sell it if you want,
as long as you keep the copyright notice and this permission notice with the software.

## Credits

* Leo Wong — idea and everything else
* Built with [Fabric](https://fabricmc.net/) and [Fabric Loom](https://github.com/FabricMC/fabric-loom)
