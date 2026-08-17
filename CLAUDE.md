# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

```bash
# Compile
mvn compile

# Run (fat jar — includes all jME deps)
mvn package -q && java -jar target/godlike-1.0-SNAPSHOT.jar

# Run in one command (preferred; forks a JVM with the right flags per-OS)
mvn compile exec:exec

# Run directly from IDE or CLI (macOS requires -XstartOnFirstThread)
# Main.java handles this automatically via subprocess relaunch — just run Main.main()
```

There are no tests. No linter is configured.

> **Note:** the public, contributor-facing version of this material lives in
> [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md). Keep both in sync when changing subsystems.

## Architecture

**Engine**: jMonkeyEngine 3.6.1 (`SimpleApplication`). The game loop is `simpleInitApp()` + `simpleUpdate(float tpf)` in `Main.java`.

**macOS**: LWJGL3/GLFW requires `-XstartOnFirstThread`. `Main.relaunchWithFirstThread()` detects macOS and relaunches itself as a subprocess with that flag — this is why running `Main` directly works fine without manual JVM args.

### Data flow

```
WorldMap  ←──────────────────────────────────────────────┐
  ├── Tile[][]        (height, TileType, building ref)    │
  ├── List<Building>                                       │
  ├── List<Villager>                                       │
  └── List<Animal>                                         │
                                                           │
Systems read/write WorldMap each frame:                    │
  PopulationSystem  → spawns new Villagers                 │
  JobSystem         → assigns workers to buildings         │
  HappinessSystem   → ticks happiness + consumes food      │
  ScoreSystem       → accumulates score from avg happiness │
  SkySystem         → day/night, weather, clouds, rain     │
  AnimalSystem      → wander/flee/farm AI for all animals  │
                                                           │
Renderers mirror WorldMap into the JME scene graph:        │
  TerrainRenderer   → TerrainQuad (heightmap mesh)         │
  WaterRenderer     → animated translucent water plane     │
  BuildingRenderer  → Box geometries per building          │
  VillagerRenderer  → Sphere body+head per villager        │
  TreeRenderer      → Box-based trees on FOREST tiles      │
  AnimalRenderer    → per-species low-poly animal nodes    │
                                                           │
Input gates on ToolMode enum (Main.currentTool):           │
  TerrainBrush      → active only on TERRAIN_RAISE/LOWER   │
  BuildingPlacer    → active only on BUILD_* modes         │
  CameraController  → always active (unless paused)        │
```

### Key invariants

- **`WorldMap.SIZE = 129`** — must be `(2^n)+1` for jME's `TerrainQuad`. Do not change.
- **`HEIGHT_SCALE = 20f`** — defined in `WorldMap`, used by both `TerrainRenderer` and `VillagerRenderer`. Heights stored as 0–1 floats; multiply by `HEIGHT_SCALE` for world-space Y.
- **`TerrainRenderer.rebuildHeights()`** detaches and re-creates the `TerrainQuad` from scratch. Call it after bulk height changes (e.g. after loading a save). The terrain brush uses the incremental `terrain.setHeight(List, List)` API instead to avoid per-frame rebuilds.
- **Tile.building** is set/cleared by `WorldMap.addBuilding()` / `removeBuilding()`. Always use those methods; never mutate `tile.building` directly.
- **`VillagerAI` constructor** takes `(WorldMap, ResourceSystem, long seed)` — ResourceSystem is needed for carpenter wood deposit and farmer harvest.
- **Shaders must not include `#version`** — jME prepends `#version 150 core` automatically. Including it in the shader source causes a duplicate-version compile error on macOS OpenGL 4.1 core.

### Tool mode system

`ToolMode` (enum in `input/`) is the single source of truth for what left-click does. `Main.currentTool` is read by `TerrainBrush` and `BuildingPlacer` via a `Supplier<ToolMode>`. ESC is handled centrally in `Main.registerBuildHotkeys()`: if a tool is active it cancels the tool; otherwise it toggles the pause menu.

**Hotkeys**: R=Raise, L=Lower, X=Demolish, B=Build menu toggle, ESC=cancel/pause.

**`ToolMode` enum**: `NONE, TERRAIN_RAISE, TERRAIN_LOWER, BUILD_HOUSE, BUILD_FARM, BUILD_STONECUTTER, BUILD_CARPENTER, BUILD_HUNTER_HUT, BUILD_PADDOCK, BUILD_FIREPLACE, BUILD_FISHER_HUT, DEMOLISH`

### Build menu

Pressing B (or clicking the Build button in the toolbar) opens a floating card panel (`ui/BuildMenu`). Each card shows the building name, score cost (★), wood cost, and stone cost. Clicking a card selects the build tool and closes the menu — placement is NOT immediate. While a `BUILD_*` tool is active, a translucent ghost preview follows the cursor (blue-grey = valid, red = invalid tile or can't afford). Left-clicking the terrain places the building.

Buildings cost **score + wood + stone**. All three are checked and deducted at placement time. Cards grey out when you can't afford them.

### Buildings & jobs

| Building | Score | Wood | Stone | Max workers | Job assigned | Production |
|---|---|---|---|---|---|---|
| House | 200 | 10 | 5 | 2 occupants | — | Enables reproduction |
| Farm | 300 | 8 | 3 | 1 | FARMER | Crop cycle → +1 food on harvest |
| Stonecutter Hut | 350 | 6 | 10 | 1 | STONECUTTER | +1 stone every 15s |
| Carpenter Workshop | 400 | 15 | 5 | 1 | CARPENTER | Worker gathers wood from forests |
| Hunter's Hut | 5000 | 12 | 8 | 1 | HUNTER | Hunter hunts animals → +3 food per kill |
| Paddock | 20000 | 25 | 12 | 1 | ANIMAL_FARMER | Farm animals produce food passively every 60s |
| Fireplace | 150 | 4 | 4 | 0 (no job) | — | Villagers cook + eat here; claimed by one villager at a time |
| Fisher's Hut | 600 | 10 | 6 | 1 | FISHER | Fisher fishes from the shore → +2 food |

**`Job` enum**: `NONE, FARMER, STONECUTTER, WOODCUTTER, CARPENTER, HUNTER, ANIMAL_FARMER, FISHER`

**`BuildingType` enum**: `HOUSE, FARM, STONECUTTER_HUT, CARPENTER_WORKSHOP, HUNTER_HUT, PADDOCK, FIREPLACE, FISHER_HUT` — order matters for save/load (ordinals used). Append only.

### Construction & demolish

Buildings are placed as **construction sites** (not immediately complete). A nearby idle adult villager volunteers as builder (`VillagerState.BUILDING`), walks to the site, and ticks `Building.tickConstruction(tpf)` until `constructionProgress` reaches 1.0. While under construction, a scaffold geometry rises from flat to full height, colour-interpolating from scaffold wood to the final building colour. `Building.setConstructionProgressUpdater(Consumer<Float>)` is called by `BuildingRenderer` to receive progress updates each tick.

**Demolish** (X key or toolbar button): ray-cast for a spatial named `"building_*"`, evict occupants, call `VillagerAI.clearConstructionSite()` on the builder if any, then `BuildingRenderer.detach()` + `WorldMap.removeBuilding()`. Plays a demolish sound.

### Villager AI (`VillagerAI`)

State machine driven per-villager. Each villager gets its own `VillagerAI` instance (not shared).

**`VillagerState` enum**: `IDLE, WALKING, WORKING, SLEEPING, SOCIALIZING, GATHERING, BUILDING, AIMING, DRAGGING, CHASING, BELLY_FLOP, CARRYING, MINING, EATING, FISHING`

**Carpenter loop**: IDLE → find nearest FOREST tile (within 50 tiles) → WALKING → GATHERING (8s chopping, axe-chop animation) → WALKING back to workshop (`returningToWorkshop=true`) → deposit 1 wood → IDLE. `onWoodDeposited` callback fires on deposit (plays wood-deposit sound).

**Farmer loop**: IDLE → walk to Farm → on arrival:
- If `CropState.READY`: `farm.harvest()` (+1 food, resets to EMPTY) → IDLE (immediately replants on next visit)
- If `CropState.EMPTY`: `farm.startPlanting()` → GROWING starts, farmer enters WORKING (10s, hoe animation)
- If `CropState.GROWING`: WORKING (10s tending)

Farm grows EMPTY → GROWING → READY in 30 seconds. The farm's field quad colour updates live (brown=empty, green=growing, gold=ready) via a `Consumer<ColorRGBA>` set by `BuildingRenderer`.

**Hunter loop**: IDLE (hunt cooldown 18–35s) → WALKING toward nearest wild animal (path updates when animal moves >3 tiles from last routed destination) → AIMING (2s bow-draw animation, 30% hit chance) → on hit: DRAGGING animal back to hut (0.8× speed) → deposit (+3 food, animal removed) → IDLE. On miss: animal flees, hunter goes IDLE. `onAnimalKilled(Consumer<Animal>)` callback handles world removal + renderer detach + sound.

**Animal Farmer loop**: IDLE (farmer cooldown 12–22s, only triggers if paddock has room) → CHASING wild animal (1.6× speed, direct movement bypassing A\*) → BELLY_FLOP catch attempt (0.38s fall animation, 55% catch chance if still within 3 tiles) → on catch: CARRYING animal on head (0.7× speed) → walk to paddock → deposit animal (IN_FARM state) → IDLE. On miss: farmer goes IDLE confused.

**Post-work wandering**: After any WORKING session ends, `postWorkWanders` is set to 2–4. The villager wanders randomly (±5 tiles) for that many idle ticks before returning to their workplace.

**A\* pathfinding**: Full 129×129 grid, 4-directional, Manhattan heuristic. FOREST and SHALLOW_WATER tiles are walkable but not buildable. DEEP_WATER and buildings block walking.

**Swimming**: When a villager's path crosses `SHALLOW_WATER` tiles, `VillagerAI.updateWalking()` sets `v.setSwimming(true)` and `v.setSpeedMult(0.42f)`. `VillagerRenderer` detects `v.isSwimming()` and plays a breaststroke arm + flutter-kick leg animation instead of the normal walk, and clamps the villager Y to `WaterRenderer.WATER_LEVEL`. Speed returns to 1.0 on reaching land.

### Population & happiness

- **Food consumption**: `HappinessSystem` deducts 1 food per adult every 30 seconds.
- **Happiness effects on reproduction**: `PopulationSystem` requires average happiness ≥ 60% for both house occupants before the reproduction timer starts. Timer resets if happiness drops below 60%.
- **Happiness drivers** (per second tick in `HappinessSystem`): +2 if has home, −3 if homeless adult, +1 if WORKING, −2 if food=0 and adult, +0.5 per nearby neighbour (max 3).

### Sky system (`SkySystem`)

Full 6-minute day/night cycle. `dayTime` is a 0–1 float (0=midnight, 0.25=dawn, 0.5=noon, 0.75=dusk).

- **Sky colour**: interpolates NIGHT→DAWN→DAY→DUSK→NIGHT; darkened during overcast/rain.
- **Sun**: Sphere geometry orbits at radius 280; drives `DirectionalLight` direction and intensity. Visible when above horizon.
- **Moon**: opposite side of orbit, pale white-blue, visible at night.
- **Clouds**: 14 flat box formations at y=32–37; move along +X, wrap around at ±180. Opacity adjusts smoothly based on weather.
- **Weather**: `CLEAR → PARTLY_CLOUDY → OVERCAST → RAINY`, transitions every ~1.5–4 minutes. Rain = 350 falling thin-box drops, only shown during RAINY.
- **Lights**: `Main.ambientLight` and `Main.sunLight` are fields shared with `SkySystem`, which updates their colour/intensity each frame. A static fill light remains for depth.

### Starvation

- **Per-eat-round**: Every 30 s each adult villager individually tries to consume 1 food. If food = 0 when it's their turn, `HappinessSystem.onVillagerStarved` fires.
- **`Main.killVillager(v)`**: removes the villager from world, building occupant lists, aiMap, scene. Plays `SoundManager.onVillagerDied()` and shows status message "X starved to death."
- `HappinessSystem.setOnVillagerStarved(Consumer<Villager>)` must be called from Main after construction.

### Trees (`TreeRenderer`)

Scans all `TileType.FOREST` tiles at startup and places per-tile tree nodes (brown trunk + 2-layer canopy). Trees are dynamic:

- **`chopTree(x, z)`** — called from `VillagerAI.updateGathering()` when GATHER_DURATION expires. Removes the tree geometry, sets tile type to `CHOPPED_FOREST`, and places a stump (short base + cut-top nub). Starts regrowth timer.
- **`update(tpf)`** — advances regrowth timers (~60 s). When ready: removes stump, restores tile type to `FOREST`, re-attaches a full tree node at the same position/scale/colour variant as the original.
- Tree scale, offset, and canopy-colour variant are stored per tile (keyed by `x + z*SIZE`) so regrown trees match originals.
- `TileType.CHOPPED_FOREST` is walkable but not buildable; `findNearestForest()` in VillagerAI uses `tile.isForest()` so stumps aren't retargeted.

### Water (`WaterRenderer`)

A full-map translucent quad at `WaterRenderer.WATER_LEVEL = 4.0f` world units (just below the sand elevation band). Rendered in the `Transparent` queue with depth-write off so opaque terrain correctly occludes it where it rises above water level.

- **Waves**: `Shaders/Water.frag` computes three overlapping sine-wave layers analytically to produce animated wave normals each frame — no vertex subdivision required (plain 4-vertex `Quad`). Two normal samples at different scales are blended (large slow swell + small fast ripple).
- **Sparkle**: Blinn-Phong specular with a high-frequency `sin(x) × sin(z)` glitter modulator creates brief sun-sparkle bursts. Both wave animation and sparkle intensity scale with `m_SunBrightness`, so the water dims at night.
- **`WaterRenderer.update(tpf, sunDir, brightness)`** advances the `m_Time` uniform and syncs sun parameters each frame. Called from `Main.simpleUpdate()` alongside `terrainRenderer.setSunDirection()`.

### Villager animations (`VillagerRenderer`)

All animation is translation-based (no skeleton). Each villager node has named child geometries: `body`, `head`, `armL`, `armR`, `legL`, `legR`, `footL`, `footR`, hat pieces, and an optional job accessory.

**Per-state animations:**

| State | Animation |
|---|---|
| WALKING | Legs swing fore/aft (±0.16 Z, 7 rad/s); arms counter-swing; footstep callback on sine sign-change |
| WALKING + swimming | Breaststroke arms (both sweep forward in sync, 2.2 rad/s); flutter-kick legs (±Y out of phase) |
| GATHERING (Carpenter) | Axe-chop: left arm makes large arc, axe accessory follows |
| WORKING (Farmer) | Hoe dig: alternate arms push-pull, hoe accessory follows |
| BUILDING | Hammer swing: right arm drives, left follows lightly |
| AIMING (Hunter) | Left arm extends forward holding bow, right arm draws back; bow + string repositioned to front |
| DRAGGING (Hunter) | Both arms hang low and back; hunter drags dead animal behind them |
| CHASING (Animal Farmer) | Exaggerated arm pump at 1.4× frequency; fast leg swing |
| BELLY_FLOP (Animal Farmer) | 0.38s: small hop with cubic ease-in forward rotation (lands belly-down); arms fling outward |
| CARRYING (Animal Farmer) | Both arms raised above head; animal positioned above carrier's head |
| SLEEPING | Node hidden (`CullHint.Always`) |

**Footstep callback**: `setOnFootstep(Consumer<Villager>)` — fires on each walk sine sign-change. Main.java distance-gates it to camera within 20 world units before playing sound.

### Villager profile panel

Left-clicking a villager in NONE tool mode ray-casts against the scene graph (`rootNode.collideWith`), walks up the hit spatial's parent chain to find a node named `"villager_<id>"`, and calls `hud.showVillagerProfile(v)`. Clicking empty space dismisses it. The panel (top-right HUD overlay) shows: name, age + job, happiness %, home status, and current state. Updated every frame while a villager is selected.

### Camera (`CameraController`)

Orbit camera: pivot + distance + yaw + pitch. Controls:
- **WASD** — pan pivot (speed scales with zoom distance)
- **Right-drag** — orbit (rotate) around pivot
- **Middle-drag** — pan pivot in screen plane
- **Scroll wheel** — zoom in/out (smooth lerp, `MIN_ZOOM=8`, `MAX_ZOOM=100`)

**Terrain collision**: `setTerrainHeightFn(BiFunction<Float,Float,Float>)` wired from Main after terrain build. Each frame in `applyCamera()`, the computed camera Y is clamped to `terrainHeight(camX, camZ) + 3f` so the camera cannot clip into mountains. If clamping is applied, `zoomTarget` is also pushed out to prevent the next frame from fighting back in.

### Pause / save

`Main.paused` gates the entire `simpleUpdate()`. The pause menu (`ui/PauseMenu`) renders as a guiNode overlay; clicks are routed to it via a separate `PauseClick` mapping checked only when `paused == true`.

Save data lives at `~/.godlike/save.dat` (Java serialization). `save/SaveData` is a flat parallel-array snapshot — no JME types. `Main.applySaveData()` tears down and rebuilds the full scene; after load the game resumes immediately.

### Animals (`AnimalSystem` + `AnimalRenderer`)

25 wild animals spawn at world start (`AnimalSystem.spawnInitialAnimals`). Animals are pigs, sheep, cows, and chickens — each with a distinct low-poly geometry in `AnimalRenderer`.

**`AnimalType` enum**: `PIG, SHEEP, COW, CHICKEN`

**`AnimalState` enum**: `WANDERING, FLEEING, DEAD, BEING_DRAGGED, BEING_CARRIED, IN_FARM`

**Animal AI** (driven by `AnimalSystem`, not A\*):
- `WANDERING` — random walk, new target every 2–7s within ±8 tiles. Animals never walk on water tiles (`!tile.isWater()` guard in `isWalkable`).
- `FLEEING` — sprints away from threat direction at 4.5 tiles/s for 8–14s, then resumes wandering.
- `IN_FARM` — wanders within ±1.8 tiles of paddock center; hard-clamped to paddock bounds every frame so animals can never escape.
- `DEAD / BEING_DRAGGED / BEING_CARRIED` — position controlled by attached villager, no self-movement.

**Sound distance gating**: Animal sounds only play when camera is within 15 world units. `AnimalSystem.setCameraXZFn(Supplier<float[]>)` is wired from Main after camera creation.

**Key callbacks**:
- `AnimalSystem.setOnAnimalRemoved(Consumer<Animal>)` → `animalRenderer.detach(a)` for AnimalSystem-managed removals (e.g. dead animals timing out).
- `VillagerAI.setOnAnimalKilled(Consumer<Animal>)` → `world.removeAnimal(a)` + `animalRenderer.detach(a)` + sound, fired when hunter deposits kill at hut. VillagerAI does NOT call `world.removeAnimal` directly.

### Audio (`SoundManager`)

All audio synthesised procedurally at runtime using `javax.sound.sampled` — no audio files. Ambient music runs on a daemon thread; SFX play on a cached daemon thread pool (`newCachedThreadPool`). All PCM buffers are pre-generated at startup.

**SFX catalogue:**

| Method | Sound | Notes |
|---|---|---|
| `onTerrainRaise/Lower()` | Earthy sweep | 6 pitch variants, throttled 140ms |
| `onBuildingPlaced()` | Placement chime | |
| `onHammerStrike()` | Hammer hit | Throttled 700ms, distance-gated 100 units² |
| `onDemolish()` | Crack + rumble | |
| `onAxeChop()` | Axe chop | Throttled + distance-gated |
| `onFarming()` | Hoe on soil | Throttled 1200ms, distance-gated |
| `onWoodDeposit()` | Log thud | Fired via `VillagerAI.onWoodDeposited` callback |
| `onFootstep()` | Soft earth footfall | Throttled 160ms; distance-gated to 20 world units in Main |
| `onVillagerBorn/GrowUp/Died()` | Life events | |
| `onChildLaugh()` | Child laugh | Distance-gated |
| `onPigSound/onSheepSound/onCowSound/onChickenSound()` | Animal vocalisations | Distance-gated to 15 world units via AnimalSystem |
| `onBowShot()` | Arrow release | Fired via `VillagerRenderer.setOnBowShot` |
| `onAnimalKilled()` | Kill sound | Fired via `VillagerAI.onAnimalKilled` callback |
| `onBellyFlop()` | Thud | Fired via `VillagerAI.onBellyFlop` on first frame of BELLY_FLOP |
| `startRain()` / `stopRain()` | Looping rain | |
| `startAmbient()` / `stopAmbient()` | Background music | |

**Throttle pattern**: high-frequency SFX (terrain, hammer, footstep) track `lastXxxMs` and gate on `System.currentTimeMillis()`. Distance-gated sounds also check camera proximity before playing.

### Starting resources

Game starts with: **1,500 score**, **50 wood**, **25 stone**, **100 food**.
(`ResourceSystem(50, 25, 100)` and `scoreSystem.setScore(1_500)` in `Main.simpleInitApp()`.)

### Shaders

Custom GLSL 1.50 shaders — macOS OpenGL 4.1 core profile enforces `in`/`out` syntax and `out vec4 fragColor`. **Do not add `#version` to shader files** — jME prepends it automatically.

| Shader | Material def | Purpose |
|---|---|---|
| `TerrainToon.vert/.frag` | `TerrainToon.j3md` | Elevation-band colour + Godus contour lines + 5-level toon shading. Params: `HeightScale`, `SunDir`, `SunBrightness`. |
| `Water.vert/.frag` | `Water.j3md` | Animated wave normals + Blinn-Phong sparkle. Params: `SunDir`, `SunBrightness`, `Time`. Rendered alpha-blended, no depth write. |
