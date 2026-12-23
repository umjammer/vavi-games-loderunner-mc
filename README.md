[![Fabric](https://img.shields.io/badge/Mod_Loader-Fabric-blue)](https://fabricmc.net/)
[![Minecraft](https://img.shields.io/badge/Minecraft-26.4-green)](https://www.minecraft.net/)
[![Java CI](https://github.com/umjammer/vavi-games-loderunner-mc/actions/workflows/build.yml/badge.svg)](https://github.com/umjammer/vavi-games-loderunner-mc/actions/workflows/build.yml)
[![GitHub Release Assets](https://github.com/umjammer/vavi-games-loderunner-mc/actions/workflows/publish.yml/badge.svg)](https://github.com/umjammer/vavi-games-loderunner-mc/actions/workflows/publish.yml)
![Java](https://img.shields.io/badge/Java-25-b07219)

# vavi-games-loderunner-mc

<img alt="logo" src="src/gametest/resources/loderunner_mc.png" width="256" />

play lode runner in minecraft (fabric mod)

the game engine is a headless port of [vavi-games-loderunner](../vavi-games-loderunner-slick2d)
(the 1997 java port of the 8086 version), so the runner movement, digging and the enemy AI
(`runner_search` / `search_dir`) behave like the original. minecraft is the view:

| game        | minecraft                                               |
|-------------|---------------------------------------------------------|
| brick       | bricks (diggable, refills after a while)                |
| block       | stone                                                   |
| ladder      | ladder                                                  |
| bar         | vines (never grow)                                      |
| trap        | bricks you fall through                                 |
| gold        | gold bar (gold block texture)                           |
| runner      | mannequin with an iron pickaxe (remote) / you (fpv)     |
| enemy       | pillager, creeper or zombie                             |
| status      | boss bar (level, score, men, gold)                      |

the board has 3 planes: black background, the level, glass foreground.
sizes: 26x16 (PC-8801/9801) or 28x16 (Apple II).

**3d mode**: maps like an adventure playground, made of the original elements only (bricks, blocks, ladders, bars, traps, gold),
in a glass box, 4 or 8 blocks deep: climbing walls, monkey bars, narrow beams, stepping stones, towers and tunnels.
it has its own levels and its own engine: you walk in any direction, enemies move from cell to cell. 3d is fpv only.

all board blocks are unbreakable, the engine owns them.

## usage

 1. get `Lode Runner Control Block` and `Lode Runner Controller` (creative tab: functional blocks)
 2. place the control block. **the board (≈30 x 18 blocks) is built right behind it and overwrites the terrain there** (3d: 3 or 7 blocks deeper)
 3. right click the control block → menu in the chat (clickable): start / stop / 3d / size / mode / enemy / minimap / level / pack / speed / remove
    * sneak + right click starts immediately
 4. modes
    * **remote**: stand in front of the board, hold the controller in the main hand
      * A / D: left / right, W / S or jump / sneak: up / down, attack / use: dig left / right
    * **fpv**: you become the runner (half size, inside the board)
      * W / S / A / D: move along the direction you look, jump / sneak: up / down
      * attack: dig the side you are looking at, use: dig the other side
      * 3d: walk in any direction, sneak also lets go a bar, the rest as above
      * the mini map can be switched off. in 3d there is also a floor plan of the floor you are on
 5. break the control block (or `[Remove]`) to remove the board

### command

```
/loderunner packs
/loderunner <x y z of the control block> menu|start|stop|remove
/loderunner <x y z> size 26|28
/loderunner <x y z> mode fpv|remote
/loderunner <x y z> level <n>
/loderunner <x y z> pack <name>
/loderunner <x y z> speed <ms per frame, original: 40>
/loderunner <x y z> enemy <0-6>
/loderunner <x y z> enemy pillager|creeper|zombie
/loderunner <x y z> 3d off|4|8          # 4, 8: switches to fpv
/loderunner <x y z> minimap on|off      # also while playing
/loderunner list                # boards in this dimension, nearest first, click one for its menu
/loderunner nearest <...>       # the nearest board instead of <x y z>, e.g. /loderunner nearest start
```

### levels

 * built-in pack `basic`: 5 original levels
 * your own packs: put files in `config/loderunner/`, the file name is the pack name
   * `*.mpf` ... the vavi-games-loderunner binary format (e.g. `sano.mpf`)
   * `*.txt` ... the common text format, 16 lines per level, `;` lines separate levels (and name them)
     ```
     ' ' space  '#' brick  '@' block  'H' ladder  '-' bar  'X' trap
     'S' escape ladder  '$' gold  '0' enemy  '&' runner
     ```
 * a level narrower than the board is centered
 * 3d packs: `*.3d`, floor plans seen from above with the same characters (and `.` for space). built-in: 5 levels for each depth
   ```
   ; name
   : 14             the height of the plan, 0 top ~ 15 bottom. several heights: `: 12 13 14`
   ..&....$..       4 or 8 lines, the last line is the front side
   ```
   heights without a plan are empty, put a floor (`@`) at 15

## development

```
./gradlew build                # build/libs/vavi-games-loderunner-mc-*.jar
./gradlew runClient
./gradlew runClientGameTest    # automated in-game test, screenshots in build/run/clientGameTest/screenshots
./gradlew checkLevels          # static solvability check of the built-in levels (also run by `check`)
./gradlew checkLevels -Plevels=config/loderunner/foo.txt,bar.mpf,baz.3d   # your own packs
```

## TODO

 * level editor (the original has one)
 * demo mode / key recording
 * save game progress
 * multiplayer: other players as additional runners?
 * a viewing platform in front of the board
 * restore the terrain when the board is removed

## references

 * [vavi-games-loderunner-slick2d](https://bitbucket.org/umjammer/vavi-games-loderunner-slick2d) 🔐
 * [vavi-test-mod](https://gitlab.com/umjammer/vavi-test-mod) 🔐 (fabric 26.3 setup)

---

<sub>image prompted by @umjammer, drawn by nano banana</sub>
