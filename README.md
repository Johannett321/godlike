# Godlike

A god-game village simulator built from scratch in Java with [jMonkeyEngine](https://jmonkeyengine.org/).
Sculpt an island, place buildings, and watch autonomous villagers path around the world, chop wood,
farm, fish, hunt, cook, sleep, and raise families under a live day/night cycle and dynamic weather.

Everything you see is generated at runtime — the terrain, the low-poly models, the shaders, and even
the audio. There are no art assets, no model files, and no sound files in this repository.

![Godlike — island overview](docs/images/overview.png)

**Free and open source, forever.** No accounts, no telemetry, no analytics, no purchases.

---

## Quick start

You need **Java 21+** and **Maven**. That's it.

```bash
git clone https://github.com/Johannett321/godlike.git
cd godlike
mvn compile exec:exec
```

That single command compiles and launches the game. There is no server, no database, and no
configuration to fill in — it is one desktop process.

<details>
<summary>Alternative: build a standalone jar</summary>

```bash
mvn package
java -jar target/godlike-1.0-SNAPSHOT.jar
```

`mvn package` produces a fat jar containing every dependency, so the jar runs anywhere with a JRE 21+.
</details>

> **macOS note:** LWJGL3 requires the JVM flag `-XstartOnFirstThread`. You do **not** need to pass it.
> Maven applies it automatically via an OS-activated profile, and when you run the jar directly,
> `Main.main()` detects macOS and relaunches itself as a subprocess with the flag set.

---

## Screenshots

| Build menu | Night, with a lit fireplace |
|---|---|
| ![Build menu](docs/images/build-menu.png) | ![Night](docs/images/night.png) |

---

## Controls

| Input | Action |
|---|---|
| **W / A / S / D** | Pan the camera |
| **Right-drag** | Orbit the camera around its pivot |
| **Middle-drag** | Pan in the screen plane |
| **Scroll wheel** | Zoom in / out |
| **R** | Raise terrain brush |
| **L** | Lower terrain brush |
| **B** | Toggle the build menu |
| **X** | Demolish tool |
| **Left-click** | Apply the active tool — or, with no tool active, select a villager |
| **ESC** | Cancel the active tool; if none, open the pause menu |

Selecting a villager with left-click opens a profile panel showing their name, age, job, happiness,
home, and what they are currently doing.

---

## How the game works

You start with **1,500 score**, **50 wood**, **25 stone**, **100 food**, and two villagers on a
procedurally generated island.

**Score is the god-currency.** It accrues over time from your population's average happiness, and it is
spent — alongside wood and stone — to place buildings. Happier villagers means more score means more
buildings.

### Buildings

| Building | Score | Wood | Stone | What it does |
|---|--:|--:|--:|---|
| Fireplace | 150 | 4 | 4 | Villagers cook and eat here |
| House | 200 | 10 | 5 | Homes 2 villagers; enables reproduction |
| Farm | 300 | 8 | 3 | A farmer grows crops — +1 food per harvest |
| Stonecutter Hut | 350 | 6 | 10 | A stonecutter mines stone underground |
| Carpenter Workshop | 400 | 15 | 5 | A carpenter fells trees and hauls wood back |
| Fisher's Hut | 600 | 10 | 6 | A fisher catches fish from the shore — +2 food |
| Hunter's Hut | 5,000 | 12 | 8 | A hunter stalks and shoots wild animals — +3 food |
| Paddock | 20,000 | 25 | 12 | An animal farmer catches and herds livestock |

Buildings are not placed instantly. They go down as **construction sites**, and a nearby idle adult
walks over and hammers a scaffold up from flat to full height before the building becomes active.

### Villagers

Each villager runs its own state machine and A\* path through the 129×129 tile grid. They are born as
children, grow into adults, take a job when a workplace has an opening, and go home to sleep at night.

Adults eat 1 food every 30 seconds. **If the food runs out, villagers starve and die** — so keep the
farms and fishing huts staffed.

Happiness rises when a villager has a home, is working, and has neighbours nearby; it falls when they
are homeless or hungry. Two housemates both above 60% happiness will eventually have a child.

### The world

A 6-minute day/night cycle drives the sun, moon, stars, and lighting. Weather cycles between clear,
partly cloudy, overcast, and rainy. Trees regrow about a minute after being chopped. Wild pigs, sheep,
cows, and chickens wander the island and flee when hunted.

Progress is saved to `~/.godlike/save.dat` from the pause menu.

---

## Project layout

```
src/main/java/com/godlike/
├── Main.java          # SimpleApplication — game loop, input wiring, callbacks
├── world/             # WorldMap, Tile, TileType, procedural TerrainGenerator
├── entities/          # Villager, VillagerAI (state machine + A*), Animal, enums
├── buildings/         # Building base class + one subclass per BuildingType
├── systems/           # Population, Job, Happiness, Score, Resource, Animal, Sky
├── render/            # One renderer per visual concern; mirrors WorldMap into the scene graph
├── input/             # CameraController, TerrainBrush, BuildingPlacer, ToolMode
├── ui/                # HUD, BuildMenu, PauseMenu (guiNode overlays)
├── audio/             # SoundManager — all audio synthesised at runtime
└── save/              # SaveData snapshot + SaveSystem serialisation

src/main/resources/
├── Shaders/           # GLSL 1.50 — terrain toon shading, water, light rays, night
└── MatDefs/           # jME material definitions binding those shaders
```

For the design behind all of this — the data flow, the invariants you must not break, and how each
subsystem fits together — see **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**.

---

## Contributing

Contributions are welcome. See **[CONTRIBUTING.md](CONTRIBUTING.md)** for how to build, where things
live, and the conventions this codebase follows.

## License

[MIT](LICENSE) — free for any use, including commercial.
