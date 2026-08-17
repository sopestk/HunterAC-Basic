<div align="center">

<img width="1080" height="200" alt="Hunter" src="https://github.com/user-attachments/assets/489ce81e-1885-455e-ac64-71e9aab64593" />


# Hunter (AC)

**English** · [Русский](README.ru.md)

**A next-generation low-level Minecraft anti-cheat that detects combat cheats using several methods of simulation.**
Unlike many other anti-cheats it uses no AI at runtime; it works by reverse prediction.

[![Minecraft](https://img.shields.io/badge/Minecraft-1.20%2B-4c8c4a?style=for-the-badge)](https://github.com/)
[![Java](https://img.shields.io/badge/Java-17%2B-e76f00?style=for-the-badge)](https://adoptium.net/)


</div>

---

## How it works

Hunter is built on packet-level reverse and ordinary simulation. On every hit it simulates whether that hit was possible at all, computing hitbox trajectories, the mouse quantisation grid and more.
Reverse simulation does most of the work, ordinary simulation comes next, and static checks are in the minority.

> The project is inspired by GrimAC, an anti-cheat that simulates player movement 1:1 against vanilla physics and catches the smallest movement cheats.
> That kind of simulation cannot be applied to combat: there is no reference for the player's mouse, because mouse movement obeys no physics and cannot be computed in advance. So I developed the reverse simulation method, explained below.

### ❗ Reverse Simulation

The anti-cheat imitates the cheat server-side against the opponent, with different hit patterns and mouse curves (Lerp, Easing, Interpolation), and then compares how closely the player's hits and rotations match what was predicted. If the behaviour and the hits line up, the cheat is detected.
Reverse simulation is capable of catching cheats of the highest tier, including auras that inject interference to knock the anti-cheat off track.

The main advantage of this anti-cheat.
(The check is not instant: it needs time to fill a window of packets and analyse it.)

### Simulation

The anti-cheat computes mouse quantisation and whether the hitbox could be reached at all, which gives a hard verdict on cheat usage.
Downsides: only crude cheats run into this check, plus cheats that extend reach to the hitbox.
Upside: instant detection.

### Static checks

The anti-cheat looks at aim scatter on hit, click frequency and the like.
Downsides: unstable checks.

> The anti-cheat has been tested against several popular cheat clients and performed well against all of them.
> Testing was done on live moving players in real combat. Note that testing against motionless mobs or players **does not trigger reverse simulation.**

> Hunter does **not** perform movement checks (fly, speedhack). I recommend running GrimAC alongside it for a strong combination.
---

## Hunter Plus

A more advanced edition of the anti-cheat carrying the latest experimental checks compared to the regular Hunter.

[**Hunter Plus**](https://funpay.com/lots/offer?id=75114002) unlocks the **Noise** and **AI cheat** detections that are absent from the regular version, adds **Folia** support, and offers wider configuration with extra modes including `watchdog` and `frenzy`.

[**Available on FunPay as a one-time purchase, forever**](https://funpay.com/lots/offer?id=75114002)

## Hunter vs Hunter Plus

| Feature | Hunter | Hunter Plus |
|---|:---:|:---:|
| Simulation | ✅ | ✅ |
| Static checks | ✅ | ✅ |
| Reverse simulation | ✅ | ✅ |
| Advanced reverse simulation — AI cheat detection | ❌ | ✅ |
| Noise detections | ❌ | ✅ |
| Wider configuration modes, including `watchdog` and `frenzy` | ❌ | ✅ |
| Folia support | ❌ | ✅ |
| Combat cheat detection | ~90% | ~100% |

## Support

| |                                       |
|:--|:--------------------------------------|
| **Server** | Paper            |
| **Server version** | `1.20` and above                      |
| **Client versions** | `1.8` and above *(ViaVersion/ViaRewind)* |
| **Java** | `17` and above                        |

> Spigot support is not guaranteed.
---

## Commands

| Command | What it does |
|:--|:--|
| `/hunter` | Show plugin status |
| `/hunter info <player>` | Violations of a specific player |
| `/hunter alerts` | Toggle alerts for yourself |
| `/hunter reload` | Reload the config |

Permission - `hunter.alerts`

---

## Configuration

`plugins/Hunter/config.yml`

```aiignore
# Hunter AC

# Verbose telemetry of every check to console
# (developers only)
debug: true

alerts:
  # %player%, %category%, %check%, %vl%, %info%
  # %category% — detection section: Combat | Simulation, Combat | RSimulation, Combat | Static
  # Colours are written as &#RRGGBB
  format: "&#9E9E9E[&#FFFFFFHunter&#9E9E9E] &#FFFFFF%player% &#9E9E9Eflagged %category% &#9E9E9E(&#FFFFFF%check%&#9E9E9E) &#9E9E9EVL &#FFFFFF%vl% &#9E9E9E| (%info%)"
  # Permission that grants detection alerts
  permission: hunter.alerts
  broadcast-to-console: true

checks: #checks..
  #Reverse Simulation

  arprediction:
    enabled: true
  
  
  and others..
  
  
```


```aiignore
# Hunter BadPunch technology - suppressing the cheater's hits
#
# Default     - Hits are cancelled for exactly the evidence window of the check
#               that fired (~1.5-3 sec), new detections extend the block.
# Degradation - Progressive hit blocking based on the number of detections over a period of time
#               1 = 30%, 2 = 35%, 3 = 42%, 4 = 52%, 5 = 67%, 6 = 88%, 7+ = 95% - share of hits blocked

punish:
  badpunch:
    mode: degradation
    # false - the cheater sees particles and hears a sound when the AC blocks hits
    # true  - no particles or sound; the AC plays the hit animation for the cheater while the damage is cut to zero
    silent: false
```
**Hunter BadPunch technology offers several ways to suppress cheaters** - `punish.badpunch.mode`

| mode          | how it works                                                |
|:--------------|:------------------------------------------------------------|
| `default`     | The cheater's hits do not land while he is cheating *(recommended)* |
| `degradation` | The longer he cheats, the more hits he loses                 |
| `frenzy` | ([**Hunter Plus**](https://funpay.com/lots/offer?id=75114002) only) Honest players hit the cheater harder the more detections he collects |
| `watchdog` | ([**Hunter Plus**](https://funpay.com/lots/offer?id=75114002) only) Never suppress the cheater's hits, only watch |

silent:

- `false` - the cheater sees particles and hears a sound when hits are cancelled
- `true` - hits appear to land for the cheater, with no sign that the anti-cheat blocked them


---

## Alerts

```
[Hunter] Player Steve flagged Combat | Simulation (Reach) (VL 3) [dist=3.48 blocks]
```

The permission is configurable, `hunter.alerts` by default.

Can also be turned off personally with
`/hunter alerts`.

---

## Misc

The plugin sends anonymous statistics to
[bStats](https://bstats.org/plugin/bukkit/Hunter/33287)
Disable it in
`plugins/bStats/config.yml`.

The [bStats](https://github.com/Bastian/bStats) library is distributed under
the MIT licence and is bundled with the plugin.

---

## Licence

**Copyright (C) 2026 by Looky. All rights reserved under its own terms**

**Allowed:** distributing, downloading and running the plugin on your own
servers, including commercial ones.

**Not allowed:** reselling, modifying and publishing modified versions,
using the code in other projects.
