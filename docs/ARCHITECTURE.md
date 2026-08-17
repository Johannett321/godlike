# Architecture

This document explains how Godlike is put together: the data flow, the invariants that keep it
working, and what each subsystem is responsible for. Read it before making non-trivial changes.

- [The big picture](#the-big-picture)
- [Invariants](#invariants)
- [World](#world)
- [Systems](#systems)
- [Villager AI](#villager-ai)
- [Buildings](#buildings)
- [Renderers](#renderers)
- [Shaders](#shaders)
- [Input and tools](#input-and-tools)
- [UI](#ui)
- [Audio](#audio)
- [Save and load](#save-and-load)

---

## The big picture

Godlike is a single `SimpleApplication` (jMonkeyEngine 3.6.1). The whole game is
`simpleInitApp()` plus `simpleUpdate(float tpf)` in [`Main.java`](../src/main/java/com/godlike/Main.java).

The design is deliberately simple: **`WorldMap` is the single source of truth**, systems mutate it,
and renderers mirror it into the JME scene graph. Nothing renders from its own copy of the state.

```
WorldMap  ←──────────────────────────────────────────────┐
  ├── Tile[][]        (height, TileType, building ref)    │
  ├── List<Building>                                      │
  ├── List<Villager>                                      │
  └── List<Animal>                                        │
                                                          │
Systems read/write WorldMap each frame:                   │
  PopulationSystem  → spawns new Villagers                │
  JobSystem         → assigns workers to buildings        │
  HappinessSystem   → ticks happiness + consumes food     │
  ScoreSystem       → accumulates score from happiness    │
  SkySystem         → day/night, weather, clouds, rain    │
  AnimalSystem      → wander/flee/farm AI for all animals │
  ResourceSystem    → wood / stone / food ledger          │
                                                          │
Renderers mirror WorldMap into the JME scene graph:       │
  TerrainRenderer   → TerrainQuad (heightmap mesh)        │
  WaterRenderer     → animated translucent water plane    │
  RiverRenderer     → translucent quads along the contour │
  BuildingRenderer  → geometry per building               │
  VillagerRenderer  → body/head/limbs per villager        │
  TreeRenderer      → trees + stumps on FOREST tiles      │
  AnimalRenderer    → per-species low-poly animal nodes   │
  DecorationRenderer→ static rocks, flowers, grass tufts  │
  SeaLifeRenderer   → kelp, coral, swimming fish          │
  DungeonRenderer   → stone archways on DUNGEON tiles     │
                                                          │
Input gates on ToolMode (Main.currentTool):               │
  TerrainBrush      → active on TERRAIN_RAISE / _LOWER    │
  BuildingPlacer    → active on BUILD_* modes             │
  CameraController  → always active (unless paused)       │
```

`Main.paused` gates the entire `simpleUpdate()`. While paused, only the pause menu receives clicks,
via a separate `PauseClick` input mapping.

### macOS launch

LWJGL3/GLFW must own the first thread on macOS. `Main.relaunchWithFirstThread()` detects macOS and
relaunches the process with `-XstartOnFirstThread -Dgodlike.firstThread=true`, inheriting stdio. This
is why running `Main` from an IDE, or the packaged jar, works with no JVM arguments.

`mvn compile exec:exec` takes the other route: an OS-activated Maven profile passes the flag at JVM
launch and sets `-Dgodlike.firstThread=true`, so `Main` skips the relaunch entirely. `exec:exec` is
used rather than `exec:java` precisely because it forks a real JVM — `exec:java` runs in Maven's own
JVM, where the flag can no longer be applied and `java.class.path` is Maven's, not the project's.

---

## Invariants

These will break the game if violated:

- **`WorldMap.SIZE = 129`** — must be `(2^n)+1` for jME's `TerrainQuad`. Do not change.
- **`WorldMap.HEIGHT_SCALE = 20f`** — heights are stored as 0–1 floats. Multiply by `HEIGHT_SCALE`
  for world-space Y. Both `TerrainRenderer` and `VillagerRenderer` depend on this.
- **Never mutate `Tile.building` directly.** Use `WorldMap.addBuilding()` / `removeBuilding()`; they
  keep the tile reference and the building list in sync.
- **`TerrainRenderer.rebuildHeights()` is expensive** — it detaches and re-creates the whole
  `TerrainQuad`. Call it only after bulk height changes (e.g. loading a save). The terrain brush uses
  the incremental `terrain.setHeight(List, List)` API instead, to avoid per-frame rebuilds.
- **Shaders must not declare `#version`.** jME prepends `#version 150 core` automatically; declaring
  it again is a duplicate-version compile error on macOS OpenGL 4.1 core profile.
- **`BuildingType` ordinals are persisted in saves.** Append new types to the end of the enum only.
- **Don't mutate collections while `simpleUpdate` iterates them.** Villager AI callbacks can remove a
  villager mid-tick (starvation), so the AI loop iterates a snapshot.

---

## World

`WorldMap` holds a `Tile[129][129]` grid plus the live building, villager, and animal lists.
`TerrainGenerator` produces the heightmap procedurally from a seed, and tiles are classified into
`TileType` by elevation band.

**`TileType`**: `DEEP_WATER, SHALLOW_WATER, SAND, GRASS, HIGHLAND, ROCK, SNOW, FOREST,
CHOPPED_FOREST, DUNGEON`

Walkability and buildability differ. `FOREST`, `CHOPPED_FOREST`, `SHALLOW_WATER`, and `DUNGEON` are
walkable but **not** buildable. `DEEP_WATER` and occupied tiles block walking entirely.

---

## Systems

| System | Responsibility |
|---|---|
| `ResourceSystem` | Wood / stone / food ledger. Starts at 50 / 25 / 100. |
| `ScoreSystem` | Accrues score from average happiness. Starts at 1,500. |
| `PopulationSystem` | Reproduction. Requires both house occupants ≥ 60% happiness; the timer resets if either drops below. |
| `HappinessSystem` | Per-second happiness tick and food consumption. |
| `JobSystem` | Assigns idle adults to buildings with an open worker slot. |
| `AnimalSystem` | Wander / flee / paddock AI for every animal. |
| `SkySystem` | Day/night cycle, sun, moon, stars, clouds, weather, rain. |

**Happiness drivers** (per second): `+2` has a home, `−3` homeless adult, `+1` currently WORKING,
`−2` food is zero and adult, `+0.5` per nearby neighbour (capped at 3).

**Starvation**: every 30 s each adult individually consumes 1 food. If food is 0 when their turn
comes, `HappinessSystem.onVillagerStarved` fires and `Main.killVillager(v)` removes them from the
world, occupant lists, `aiMap`, and the scene graph.

**Sky**: `dayTime` is a 0–1 float over a `DAY_DURATION` of 360 s (0 = midnight, 0.25 = dawn,
0.5 = noon, 0.75 = dusk). It drives sky colour, a `DirectionalLight`, 150 stars, 14 cloud formations,
and a `CLEAR → PARTLY_CLOUDY → OVERCAST → RAINY` weather machine with 350 rain drops.

---

## Villager AI

Every villager owns its own `VillagerAI` instance (never shared). Pathing is **A\*** over the full
129×129 grid — 4-directional, Manhattan heuristic.

**`VillagerState`**: `IDLE, WALKING, WORKING, SLEEPING, SOCIALIZING, GATHERING, BUILDING, AIMING,
DRAGGING, CHASING, BELLY_FLOP, CARRYING, MINING, EATING, FISHING`

**`Job`**: `NONE, FARMER, STONECUTTER, WOODCUTTER, CARPENTER, HUNTER, ANIMAL_FARMER, FISHER`

Job loops, in brief:

- **Carpenter** — find nearest `FOREST` tile within 50 tiles → walk → `GATHERING` (8 s chop, axe
  animation) → walk back to the workshop → deposit 1 wood.
- **Farmer** — walk to the farm. If the crop is `READY`, harvest (+1 food) and reset to `EMPTY`; if
  `EMPTY`, start planting; if `GROWING`, tend it for 10 s. Crops run `EMPTY → GROWING → READY` in 30 s,
  and the field quad recolours live (brown → green → gold).
- **Stonecutter** — walks to a dungeon entrance and enters `MINING`, hidden from view while mining.
- **Fisher** — walks to the shore, enters `FISHING`, returns with +2 food.
- **Hunter** — walk toward the nearest wild animal (re-path if it moves >3 tiles) → `AIMING` (2 s bow
  draw, 30% hit chance) → on hit, `DRAGGING` the carcass back to the hut at 0.8× speed → +3 food.
- **Animal farmer** — `CHASING` a wild animal at 1.6× speed (direct movement, bypassing A\*) →
  `BELLY_FLOP` (0.38 s, 55% catch chance within 3 tiles) → `CARRYING` it on their head to the paddock.
- **Eating** — when hungry, claim a `Fireplace`, light it (4 s), cook (20 s), then sit and eat.

**Swimming**: when a path crosses `SHALLOW_WATER`, the AI sets `swimming = true` and speed to 0.42×.
`VillagerRenderer` then plays a breaststroke/flutter-kick animation and clamps Y to
`WaterRenderer.WATER_LEVEL`.

**Post-work wandering**: after any WORKING session, `postWorkWanders` is set to 2–4, so the villager
mills about randomly (±5 tiles) before returning to their workplace. It makes the village feel alive.

---

## Buildings

`Building` is the base class; each `BuildingType` has a subclass. `maxOccupants()` decides how many
workers `JobSystem` may assign.

Buildings are placed as **construction sites**, not finished structures. A nearby idle adult
volunteers as builder (`VillagerState.BUILDING`), walks over, and ticks
`Building.tickConstruction(tpf)` until `constructionProgress` reaches 1.0. `BuildingRenderer`
registers a `Consumer<Float>` via `Building.setConstructionProgressUpdater()` and raises a scaffold
from flat to full height, colour-interpolating from scaffold wood to the final building colour.

**Demolish** ray-casts for a spatial named `building_*`, evicts occupants, clears the builder's
construction site, then detaches the geometry and calls `WorldMap.removeBuilding()`.

`Fireplace` is the odd one out: `maxOccupants() == 0`, so no job is ever assigned to it. It is a
shared resource claimed by one villager at a time through `claim()` / `release()`, cycling
`UNLIT → LIGHTING → LIT → COOKING → FOOD_READY`.

---

## Renderers

Renderers own scene-graph nodes and are the only code that touches JME geometry. They read `WorldMap`
and never write to it.

All models are built from primitives (`Box`, `Sphere`, `Quad`) in code — there are no model files.

**Villager animation is translation-based**, with no skeleton. Each villager node has named children:
`body`, `head`, `armL`, `armR`, `legL`, `legR`, `footL`, `footR`, hat pieces, and an optional job
accessory. `VillagerRenderer` switches animation per `VillagerState` — leg swings while walking, an
axe arc while gathering, a hoe push-pull while farming, a bow draw while aiming, and so on. The node
is simply culled while `SLEEPING`.

**Trees are dynamic.** `TreeRenderer.chopTree(x, z)` removes the tree, flips the tile to
`CHOPPED_FOREST`, leaves a stump, and starts a ~60 s regrowth timer. Scale, offset, and canopy colour
are cached per tile (keyed `x + z * SIZE`) so a regrown tree matches the original.

---

## Shaders

Custom GLSL 1.50. macOS OpenGL 4.1 core profile requires `in`/`out` syntax and an explicit
`out vec4 fragColor`. **Never add `#version`** — jME prepends it.

| Shader | MatDef | Purpose |
|---|---|---|
| `TerrainToon` | `TerrainToon.j3md` | Elevation-band colour, contour lines, 5-level toon shading. Params: `HeightScale`, `SunDir`, `SunBrightness`. |
| `Water` | `Water.j3md` | Three analytic sine-wave normal layers plus Blinn-Phong sparkle. Params: `SunDir`, `SunBrightness`, `Time`. Alpha-blended, no depth write. |
| `NightDarkness` | `NightDarkness.j3md` | Post-process: darkens at night, warm glow around up to 8 light positions. |
| `LightRays` | `LightRays.j3md` | Screen-space crepuscular rays from the sun's screen-space UV. |

`WaterRenderer` computes waves analytically in the fragment shader, so the water is a plain
4-vertex `Quad` — no vertex subdivision. It sits at `WATER_LEVEL = 4.0f` in the `Transparent` queue
with depth-write off, so terrain rising above the waterline occludes it correctly.

---

## Input and tools

`ToolMode` is the single source of truth for what left-click does. `Main.currentTool` is read by
`TerrainBrush` and `BuildingPlacer` through a `Supplier<ToolMode>`.

**`ToolMode`**: `NONE, TERRAIN_RAISE, TERRAIN_LOWER, BUILD_HOUSE, BUILD_FARM, BUILD_STONECUTTER,
BUILD_CARPENTER, BUILD_HUNTER_HUT, BUILD_PADDOCK, BUILD_FIREPLACE, BUILD_FISHER_HUT, DEMOLISH`

ESC is handled centrally in `Main.registerBuildHotkeys()`: if a tool is active it cancels the tool,
otherwise it toggles the pause menu.

`CameraController` is an orbit camera (pivot + distance + yaw + pitch). Its Y is clamped each frame
to `terrainHeight(camX, camZ) + 3f` via a `BiFunction<Float,Float,Float>` wired from `Main`, so the
camera cannot clip into mountains. When clamping applies, `zoomTarget` is pushed out too, so the next
frame does not fight back in.

---

## UI

`HUD`, `BuildMenu`, and `PauseMenu` are `guiNode` overlays drawn from `Quad` geometries and bitmap
text — no UI framework.

Pressing **B** opens a scrollable floating card panel. Each card shows the building's name, score
cost, wood cost, and stone cost, and greys out when unaffordable. Clicking a card selects the build
tool and closes the menu — placement is **not** immediate. While a `BUILD_*` tool is active, a
translucent ghost follows the cursor (blue-grey = valid, red = invalid tile or unaffordable), and
left-clicking the terrain places the construction site. Score, wood, and stone are all checked and
deducted at placement time.

Left-clicking a villager in `NONE` mode ray-casts `rootNode.collideWith`, walks up the hit spatial's
parent chain looking for a node named `villager_<id>`, and opens the profile panel.

---

## Audio

**All audio is synthesised procedurally at runtime** with `javax.sound.sampled`. There are no audio
files in the repository. PCM buffers are pre-generated at startup; ambient music runs on a daemon
thread and SFX play on a cached daemon thread pool.

Two patterns keep it from becoming noise:

- **Throttling** — high-frequency effects (terrain brush, hammer, footsteps) track a `lastXxxMs`
  timestamp and gate on `System.currentTimeMillis()`.
- **Distance gating** — positional sounds only play when the camera is close enough. Footsteps use
  20 world units, animal calls 15, hammer/farming/chopping ~10.

---

## Save and load

Saves live at `~/.godlike/save.dat` (Java serialization). `SaveData` is a flat parallel-array
snapshot containing **no JME types** — this keeps the format independent of the scene graph.

`Main.applySaveData()` tears the scene down and rebuilds it from scratch, then resumes immediately.
Because `BuildingType` ordinals are written into the save, **new building types must be appended to
the end of the enum**, never inserted.
