# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

```bash
# Compile
mvn compile

# Run (fat jar — includes all jME deps)
mvn package -q && java -jar target/godlike-1.0-SNAPSHOT.jar

# Run directly from IDE or CLI (macOS requires -XstartOnFirstThread)
# Main.java handles this automatically via subprocess relaunch — just run Main.main()
```

There are no tests. No linter is configured.

## Architecture

**Engine**: jMonkeyEngine 3.6.1 (`SimpleApplication`). The game loop is `simpleInitApp()` + `simpleUpdate(float tpf)` in `Main.java`.

**macOS**: LWJGL3/GLFW requires `-XstartOnFirstThread`. `Main.relaunchWithFirstThread()` detects macOS and relaunches itself as a subprocess with that flag — this is why running `Main` directly works fine without manual JVM args.

### Data flow

```
WorldMap  ←──────────────────────────────────────────────┐
  ├── Tile[][]        (height, TileType, building ref)    │
  ├── List<Building>                                       │
  └── List<Villager>                                       │
                                                           │
Systems read/write WorldMap each frame:                    │
  PopulationSystem  → spawns new Villagers                 │
  JobSystem         → assigns workers to buildings         │
  HappinessSystem   → ticks happiness + consumes food      │
  ScoreSystem       → accumulates score from avg happiness │
  SkySystem         → day/night, weather, clouds, rain     │
                                                           │
Renderers mirror WorldMap into the JME scene graph:        │
  TerrainRenderer   → TerrainQuad (heightmap mesh)         │
  BuildingRenderer  → Box geometries per building          │
  VillagerRenderer  → Sphere body+head per villager        │
  TreeRenderer      → Box-based trees on FOREST tiles      │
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

### Tool mode system

`ToolMode` (enum in `input/`) is the single source of truth for what left-click does. `Main.currentTool` is read by `TerrainBrush` and `BuildingPlacer` via a `Supplier<ToolMode>`. ESC is handled centrally in `Main.registerBuildHotkeys()`: if a tool is active it cancels the tool; otherwise it toggles the pause menu.

**Hotkeys**: R=Raise, L=Lower, H=House, F=Farm, C=Stonecutter, P=Carpenter Workshop, ESC=cancel/pause.

### Buildings & jobs

| Building | Cost | Max workers | Job assigned | Production |
|---|---|---|---|---|
| House | 5W | 2 occupants | — | Enables reproduction |
| Farm | 8W | 1 | FARMER | Crop cycle → +1 food on harvest |
| Stonecutter Hut | 5W 2S | 1 | STONECUTTER | +1 stone every 15s |
| Carpenter Workshop | 6W | 1 | CARPENTER | Worker gathers wood from forests |

**`Job` enum**: `NONE, FARMER, STONECUTTER, WOODCUTTER, CARPENTER`

**`BuildingType` enum**: `HOUSE, FARM, STONECUTTER_HUT, CARPENTER_WORKSHOP` — order matters for save/load (ordinals used). Append only.

### Villager AI (`VillagerAI`)

State machine driven per-villager. Each villager gets its own `VillagerAI` instance (not shared).

**`VillagerState` enum**: `IDLE, WALKING, WORKING, SLEEPING, SOCIALIZING, GATHERING`

**Carpenter loop**: IDLE → find nearest FOREST tile (within 50 tiles) → WALKING → GATHERING (8s chopping) → WALKING back to workshop (`returningToWorkshop=true`) → deposit 1 wood → IDLE.

**Farmer loop**: IDLE → walk to Farm → on arrival:
- If `CropState.READY`: `farm.harvest()` (+1 food, resets to EMPTY) → IDLE (immediately replants on next visit)
- If `CropState.EMPTY`: `farm.startPlanting()` → GROWING starts, farmer enters WORKING (10s)
- If `CropState.GROWING`: WORKING (10s tending)

Farm grows EMPTY → GROWING → READY in 30 seconds. The farm's field quad colour updates live (brown=empty, green=growing, gold=ready) via a `Consumer<ColorRGBA>` set by `BuildingRenderer`.

**A\* pathfinding**: Full 129×129 grid, 4-directional, Manhattan heuristic. FOREST tiles are walkable but not buildable. Buildings block walking.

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

### Villager profile panel

Left-clicking a villager in NONE tool mode ray-casts against the scene graph (`rootNode.collideWith`), walks up the hit spatial's parent chain to find a node named `"villager_<id>"`, and calls `hud.showVillagerProfile(v)`. Clicking empty space dismisses it. The panel (top-right HUD overlay) shows: name, age + job, happiness %, home status, and current state. Updated every frame while a villager is selected.

### Pause / save

`Main.paused` gates the entire `simpleUpdate()`. The pause menu (`ui/PauseMenu`) renders as a guiNode overlay; clicks are routed to it via a separate `PauseClick` mapping checked only when `paused == true`.

Save data lives at `~/.godlike/save.dat` (Java serialization). `save/SaveData` is a flat parallel-array snapshot — no JME types. `Main.applySaveData()` tears down and rebuilds the full scene; after load the game resumes immediately.

### Audio

`SoundManager` synthesises all audio procedurally at runtime using `javax.sound.sampled` — no audio files. Ambient music runs on a daemon thread; SFX play on a cached daemon thread pool. All PCM buffers for SFX are pre-generated at startup.

### Shader

The terrain uses a custom GLSL 1.50 shader (`MatDefs/TerrainToon.j3md`, `Shaders/TerrainToon.*`). It must use `in`/`out` syntax (not `varying`) and `out vec4 fragColor` (not `gl_FragColor`) — macOS OpenGL 4.1 core profile enforces this. The shader implements elevation-band colouring + Godus-style contour lines + 5-level toon shading. `HeightScale` is passed as a material float param.
