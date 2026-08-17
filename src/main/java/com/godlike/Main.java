package com.godlike;

import com.godlike.audio.SoundManager;
import com.godlike.buildings.Building;
import com.godlike.buildings.BuildingType;
import com.godlike.buildings.CarpenterWorkshop;
import com.godlike.buildings.Farm;
import com.godlike.buildings.House;
import com.godlike.buildings.StonecutterHut;
import com.godlike.entities.AgeStage;
import com.godlike.entities.Villager;
import com.godlike.entities.VillagerAI;
import com.godlike.input.BuildingPlacer;
import com.godlike.input.CameraController;
import com.godlike.input.TerrainBrush;
import com.godlike.input.ToolMode;
import com.godlike.render.AnimalRenderer;
import com.godlike.render.BuildingRenderer;
import com.godlike.render.DecorationRenderer;
import com.godlike.render.DungeonRenderer;
import com.godlike.render.NightDarknessFilter;
import com.godlike.render.SeaLifeRenderer;
import com.godlike.render.TerrainRenderer;
import com.godlike.render.TreeRenderer;
import com.godlike.render.VillagerRenderer;
import com.godlike.render.WaterRenderer;
import com.jme3.post.FilterPostProcessor;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.shadow.DirectionalLightShadowFilter;
import com.jme3.shadow.EdgeFilteringMode;
import com.godlike.save.SaveData;
import com.godlike.save.SaveSystem;
import com.godlike.entities.Animal;
import com.godlike.systems.*;
import com.godlike.ui.BuildMenu;
import com.godlike.ui.HUD;
import com.godlike.ui.PauseMenu;
import com.godlike.world.TileType;
import com.godlike.world.WorldMap;
import com.jme3.app.SimpleApplication;
import com.jme3.collision.CollisionResults;
import com.jme3.input.KeyInput;
import com.jme3.input.controls.ActionListener;
import com.jme3.input.controls.KeyTrigger;
import com.jme3.input.controls.MouseButtonTrigger;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.math.Ray;
import com.jme3.light.AmbientLight;
import com.jme3.light.DirectionalLight;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.system.AppSettings;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Main extends SimpleApplication {

    // ── World ─────────────────────────────────────────────────────────────────
    private WorldMap world;

    // ── Systems ───────────────────────────────────────────────────────────────
    private ResourceSystem resourceSystem;
    private HappinessSystem happinessSystem;
    private ScoreSystem scoreSystem;
    private PopulationSystem populationSystem;
    private JobSystem jobSystem;
    private AnimalSystem animalSystem;

    // ── Render ────────────────────────────────────────────────────────────────
    private TerrainRenderer terrainRenderer;
    private WaterRenderer waterRenderer;
    private BuildingRenderer buildingRenderer;
    private VillagerRenderer villagerRenderer;
    private TreeRenderer treeRenderer;
    private DecorationRenderer decorationRenderer;
    private AnimalRenderer animalRenderer;
    private DungeonRenderer dungeonRenderer;
    private SeaLifeRenderer seaLifeRenderer;

    // ── Input ─────────────────────────────────────────────────────────────────
    private CameraController cameraController;
    private TerrainBrush terrainBrush;
    private BuildingPlacer buildingPlacer;

    // ── UI ────────────────────────────────────────────────────────────────────
    private HUD hud;
    private PauseMenu pauseMenu;

    // ── Pause ─────────────────────────────────────────────────────────────────
    private boolean paused = false;

    // ── Audio ─────────────────────────────────────────────────────────────────
    private SoundManager soundManager;

    // ── Sky ───────────────────────────────────────────────────────────────────
    private SkySystem skySystem;

    // ── Post-processing ───────────────────────────────────────────────────────
    private NightDarknessFilter nightDarknessFilter;
    private DirectionalLightShadowFilter shadowFilter;
    private com.godlike.render.LightRaysFilter lightRaysFilter;
    private boolean fireCrackleActive = false;

    // ── Active tool ───────────────────────────────────────────────────────────
    private ToolMode currentTool = ToolMode.NONE;

    // ── Lights (shared with SkySystem) ────────────────────────────────────────
    private AmbientLight ambientLight;
    private DirectionalLight sunLight;

    // ── Villager AI map ───────────────────────────────────────────────────────
    private final Map<Villager, VillagerAI> aiMap = new HashMap<>();

    // ── Chopping sound throttle ───────────────────────────────────────────────
    private long lastChopSoundMs = 0;
    private static final long CHOP_SOUND_INTERVAL_MS = 1600;
    private static final float CHOP_SOUND_DIST_SQ   = 64f; // ~8 world units

    // ── Child laugh throttle ──────────────────────────────────────────────────
    private long lastChildLaughMs = 0;
    private static final long CHILD_LAUGH_INTERVAL_MS = 5000;
    private static final float CHILD_SOUND_DIST_SQ   = 100f; // ~10 world units

    // ── Hammer sound throttle ─────────────────────────────────────────────────
    private long lastHammerSoundMs = 0;
    private static final long HAMMER_SOUND_INTERVAL_MS = 700;
    private static final float BUILD_SOUND_DIST_SQ = 100f; // ~10 world units

    // ── Farming sound throttle ────────────────────────────────────────────────
    private long lastFarmSoundMs = 0;
    private static final long FARM_SOUND_INTERVAL_MS = 1200;
    private static final float FARM_SOUND_DIST_SQ = 100f;

    // ── Rain state tracking ───────────────────────────────────────────────────
    private boolean wasRaining = false;

    // ── Entry point ───────────────────────────────────────────────────────────

    public static void main(String[] args) throws Exception {
        // macOS + LWJGL3 requires -XstartOnFirstThread. If not set, relaunch automatically.
        if (isMac() && !Boolean.getBoolean("godlike.firstThread")) {
            relaunchWithFirstThread();
            return;
        }

        AppSettings settings = new AppSettings(true);
        settings.setTitle("Godlike");
        settings.setResolution(1280, 720);
        settings.setFrameRate(60);
        settings.setSamples(1); // MSAA off — custom filter requires sampler2D, not sampler2DMS
        settings.setAudioRenderer(null); // disable OpenAL — game uses javax.sound.sampled directly

        Main app = new Main();
        app.setSettings(settings);
        app.setShowSettings(false);
        app.start();
    }

    private static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase().contains("mac");
    }

    private static void relaunchWithFirstThread() throws Exception {
        String javaExe = ProcessHandle.current().info().command()
                .orElse(System.getProperty("java.home") + "/bin/java");
        String classpath = System.getProperty("java.class.path");

        List<String> cmd = new java.util.ArrayList<>();
        cmd.add(javaExe);
        cmd.add("-XstartOnFirstThread");
        cmd.add("-Dgodlike.firstThread=true");
        cmd.add("-cp");
        cmd.add(classpath);
        cmd.add(Main.class.getName());

        new ProcessBuilder(cmd)
                .inheritIO()
                .start()
                .waitFor();
    }

    @Override
    public void simpleInitApp() {
        // Disable default camera fly-by so we can drive it ourselves
        flyCam.setEnabled(false);

        // Remove jME's built-in ESC → exit mapping; we handle ESC ourselves
        inputManager.deleteMapping(INPUT_MAPPING_EXIT);

        // Hide debug overlays
        setDisplayStatView(false);
        setDisplayFps(false);

        // Show cursor
        inputManager.setCursorVisible(true);

        // ── World ─────────────────────────────────────────────────────────────
        long seed = System.currentTimeMillis();
        world = new WorldMap(seed);

        // ── Systems ───────────────────────────────────────────────────────────
        resourceSystem  = new ResourceSystem(50, 25, 100); // start resources
        happinessSystem = new HappinessSystem();
        scoreSystem     = new ScoreSystem();
        scoreSystem.setScore(1_500);

        // ── Lighting ──────────────────────────────────────────────────────────
        setupLighting();

        // ── Terrain ───────────────────────────────────────────────────────────
        terrainRenderer = new TerrainRenderer(world, assetManager, rootNode);
        terrainRenderer.build();

        // ── Water plane (animated waves + sparkle) ────────────────────────────
        waterRenderer = new WaterRenderer(assetManager, rootNode);

        // ── Building & Villager renderers ─────────────────────────────────────
        buildingRenderer = new BuildingRenderer(assetManager, rootNode, terrainRenderer, WorldMap.SIZE);
        buildingRenderer.setOnConstructed(b -> {
            if (soundManager != null) soundManager.onBuildingConstructed();
        });
        villagerRenderer = new VillagerRenderer(assetManager, rootNode, terrainRenderer, world);
        animalRenderer   = new AnimalRenderer(assetManager, rootNode, terrainRenderer, world);

        // ── Trees ─────────────────────────────────────────────────────────────
        treeRenderer = new TreeRenderer(assetManager, rootNode, terrainRenderer, world);
        treeRenderer.buildTrees();

        // ── Sea life (kelp, coral, fish) ──────────────────────────────────────
        seaLifeRenderer = new SeaLifeRenderer(assetManager, rootNode, terrainRenderer, world);
        seaLifeRenderer.build();
        decorationRenderer = new DecorationRenderer(assetManager, rootNode, terrainRenderer, world);
        decorationRenderer.buildDecorations();

        // ── Dungeon entrances ─────────────────────────────────────────────────
        dungeonRenderer = new DungeonRenderer(assetManager, rootNode, terrainRenderer, world);
        dungeonRenderer.buildAll();

        // ── River mask — colours river tiles blue in the terrain shader ───────
        applyRiverMask();

        // ── Camera ────────────────────────────────────────────────────────────
        cameraController = new CameraController(cam, inputManager);
        cameraController.setTerrainHeightFn((wx, wz) -> terrainRenderer.getHeightAt(wx, wz));
        cameraController.setCursorTerrainHitFn(() -> {
            // Ray from screen centre — rotate around what the camera is looking at
            com.jme3.math.Vector2f centre = new com.jme3.math.Vector2f(
                    cam.getWidth() / 2f, cam.getHeight() / 2f);
            Ray ray = new Ray(cam.getWorldCoordinates(centre, 0f),
                              cam.getWorldCoordinates(centre, 1f));
            ray.setDirection(ray.getDirection().subtract(ray.getOrigin()).normalizeLocal());
            com.jme3.terrain.geomipmap.TerrainQuad terrain = terrainRenderer.getTerrain();
            if (terrain == null) return null;
            CollisionResults results = new CollisionResults();
            terrain.collideWith(ray, results);
            if (results.size() == 0) return null;
            return results.getClosestCollision().getContactPoint();
        });

        // ── Terrain brush ─────────────────────────────────────────────────────
        terrainBrush = new TerrainBrush(world, terrainRenderer, cam, inputManager,
            () -> currentTool);

        // ── Building placer ───────────────────────────────────────────────────
        buildingPlacer = new BuildingPlacer(
            world, terrainRenderer, buildingRenderer, scoreSystem, resourceSystem,
            cam, inputManager,
            () -> currentTool,
            tool -> setTool(tool),
            msg -> { if (hud != null) hud.setStatus(msg); },
            () -> { if (soundManager != null) soundManager.onBuildingPlaced(); }
        );

        // ── Animal system + initial spawn ─────────────────────────────────────
        animalSystem = new AnimalSystem(world);
        animalSystem.spawnInitialAnimals(25, seed + 777L);
        // Attach renderer nodes for spawned animals
        for (Animal a : world.getAnimals()) {
            animalRenderer.attach(a);
        }
        animalSystem.setOnAnimalRemoved(a -> animalRenderer.detach(a));

        // ── Job system ────────────────────────────────────────────────────────
        jobSystem = new JobSystem(world, aiMap);

        // ── Starvation: now driven by VillagerAI hunger; callbacks wired in onNewVillager ──

        // ── Population system ─────────────────────────────────────────────────
        populationSystem = new PopulationSystem(world, resourceSystem, treeRenderer, this::onNewVillager);
        populationSystem.setNightFn(() -> skySystem != null && skySystem.isNight());

        // ── Hotkeys for building placement ────────────────────────────────────
        registerBuildHotkeys();

        // ── Spawn 2 starting villagers ────────────────────────────────────────
        spawnStartVillagers();

        // ── HUD ───────────────────────────────────────────────────────────────
        hud = new HUD(assetManager, guiNode, cam,
                      world, resourceSystem, scoreSystem, happinessSystem);
        hud.setPlacer(buildingPlacer);
        hud.setToolSupplier(() -> currentTool);

        // ── Build menu ────────────────────────────────────────────────────────
        BuildMenu buildMenu = new BuildMenu(assetManager, guiNode, cam,
            scoreSystem, resourceSystem,
            tool -> setTool(tool),
            () -> setTool(ToolMode.NONE));
        hud.setBuildMenu(buildMenu);
        cameraController.setScrollInterceptor(
            () -> buildMenu.isOpen(),
            delta -> buildMenu.onScroll(delta));

        // ── Sky system (day/night, clouds, rain) ─────────────────────────────
        skySystem = new SkySystem(assetManager, rootNode, viewPort, ambientLight, sunLight);

        // Wire night function to terrain brush + villager AIs now that skySystem exists
        terrainBrush.setScoreSystem(scoreSystem,
            () -> { if (hud != null) hud.setStatus("Not enough score to sculpt!"); });
        for (VillagerAI ai : aiMap.values()) {
            ai.setNightFn(() -> skySystem.isNight());
        }

        // ── Audio ─────────────────────────────────────────────────────────────
        soundManager = new SoundManager();
        soundManager.startAmbient();

        // Wire audio callbacks that need soundManager (created after sky)
        for (VillagerAI ai : aiMap.values()) {
            ai.setOnWoodDeposited(  () -> soundManager.onWoodDeposit());
            ai.setOnStoneDeposited( () -> soundManager.onStoneDeposit());
            ai.setOnAnimalKilled(a -> {
                world.removeAnimal(a);
                animalRenderer.detach(a);
                soundManager.onAnimalKilled();
            });
            ai.setOnBellyFlop(      () -> soundManager.onBellyFlop());
            ai.setOnChopImpact((tileX, tileZ) -> {
                if (treeRenderer != null) treeRenderer.spawnChopParticles(tileX, tileZ);
                if (cam != null) {
                    int half = WorldMap.SIZE / 2;
                    float wx = tileX - half;
                    float wz = tileZ - half;
                    float dx = cam.getLocation().x - wx;
                    float dz = cam.getLocation().z - wz;
                    if (dx * dx + dz * dz < CHOP_SOUND_DIST_SQ) soundManager.onAxeChop();
                }
            });
        }
        villagerRenderer.setOnFootstep(v -> {
            float mapHalf = world.getSize() / 2f;
            float wx = v.getPosX() - mapHalf;
            float wz = v.getPosZ() - mapHalf;
            float dx = cam.getLocation().x - wx;
            float dz = cam.getLocation().z - wz;
            if (dx * dx + dz * dz < 20f * 20f) soundManager.onFootstep();
        });
        villagerRenderer.setOnBowShot(  () -> soundManager.onBowShot());
        skySystem.setOnThunder(() -> soundManager.onThunder());

        // Wire animal sounds
        animalSystem.setOnPigSound(     () -> soundManager.onPigSound());
        animalSystem.setOnSheepSound(   () -> soundManager.onSheepSound());
        animalSystem.setOnCowSound(     () -> soundManager.onCowSound());
        animalSystem.setOnChickenSound( () -> soundManager.onChickenSound());
        animalSystem.setCameraXZFn(() -> new float[]{cam.getLocation().x, cam.getLocation().z});

        // ── Post-process: shadows + night darkness ────────────────────────────
        setupPostProcessing();

        // ── Pause menu ────────────────────────────────────────────────────────
        pauseMenu = new PauseMenu(assetManager, guiNode,
                settings.getWidth(), settings.getHeight());
        pauseMenu.setCallbacks(
            /* resume */ () -> { paused = false; pauseMenu.hide(); soundManager.startAmbient(); },
            /* save   */ this::saveGame,
            /* load   */ this::loadGame,
            /* quit   */ () -> stop()
        );

        // Left-click listener: route to pause menu when visible
        inputManager.addMapping("PauseClick",
                new com.jme3.input.controls.MouseButtonTrigger(
                        com.jme3.input.MouseInput.BUTTON_LEFT));
        inputManager.addListener((ActionListener)(n, pressed, t) -> {
            if (pressed && paused) pauseMenu.onClick(inputManager.getCursorPosition());
        }, "PauseClick");

        // Left-click dispatcher
        inputManager.addMapping("VillagerPick",
                new MouseButtonTrigger(com.jme3.input.MouseInput.BUTTON_LEFT));
        inputManager.addListener((ActionListener)(n, pressed, t) -> {
            if (!pressed || paused) return;
            com.jme3.math.Vector2f cursor = inputManager.getCursorPosition();

            // 1. Build menu open — consume the click (menu routes to setTool internally)
            if (hud != null && hud.getBuildMenu() != null && hud.getBuildMenu().isOpen()) {
                hud.getBuildMenu().onClick(cursor);
                return; // never fall through to placement
            }

            // 2. Build button in toolbar
            if (hud != null && hud.isBuildButtonClick(cursor)) {
                if (hud.getBuildMenu() != null) hud.getBuildMenu().toggle();
                return;
            }

            // 3. Active BUILD_* tool — place the building on terrain
            if (buildingPlacer.isPlacing()) {
                buildingPlacer.tryPlaceCurrentTool();
                return;
            }

            // 4. Other tool actions
            if (currentTool == ToolMode.DEMOLISH)  tryDemolishBuilding();
            else if (currentTool == ToolMode.NONE) tryPickVillager();
        }, "VillagerPick");
    }

    // ── Main loop ─────────────────────────────────────────────────────────────

    @Override
    public void simpleUpdate(float tpf) {
        if (paused) return;
        skySystem.update(tpf);
        updateNightFilter();
        updateLightRays();
        float sunB = skySystem.getSunBrightness();
        terrainRenderer.setSunDirection(sunLight.getDirection(), sunB);
        waterRenderer.update(tpf, sunLight.getDirection(), sunB);
        // Fade shadows out at night — no sun, no shadows
        if (shadowFilter != null) {
            shadowFilter.setShadowIntensity(Math.max(0f, sunB * 0.75f));
        }
        cameraController.update(tpf);
        terrainBrush.update(tpf);
        updateBuildGhost();

        // Terrain brush audio — only while actively painting (throttled inside SoundManager)
        if (terrainBrush.isPainting()) {
            if (currentTool == ToolMode.TERRAIN_RAISE) soundManager.onTerrainRaise();
            else if (currentTool == ToolMode.TERRAIN_LOWER) soundManager.onTerrainLower();
        }

        // Update villager AI.
        // Iterate a snapshot: a starving villager fires onStarved → killVillager(),
        // which removes it from aiMap mid-loop and would otherwise throw CME.
        for (Map.Entry<Villager, VillagerAI> e : new ArrayList<>(aiMap.entrySet())) {
            e.getValue().update(e.getKey(), tpf);
        }

        // Update villager scene nodes
        for (Villager v : world.getVillagers()) {
            villagerRenderer.update(v, tpf);
        }

        treeRenderer.update(tpf);
        if (seaLifeRenderer != null) seaLifeRenderer.update(tpf);
        animalSystem.update(tpf);
        // Update animal scene nodes
        for (Animal a : world.getAnimals()) {
            animalRenderer.update(a, tpf);
        }
        // Chop sound is now fired per-impact via VillagerAI.onChopImpact callback
        // playNearbyChoppingSound(); -- replaced
        playNearbyChildSound();
        playNearbyBuildingSound();
        playNearbyFarmingSound();
        updateRainSound();
        jobSystem.update(tpf, resourceSystem);
        populationSystem.update(tpf);
        happinessSystem.update(tpf, world, resourceSystem);
        scoreSystem.update(tpf, world, happinessSystem);

        // Fire crackle: start/stop based on proximity to any active fireplace (≤ 20 world units)
        if (soundManager != null) {
            float camX = cam.getLocation().x;
            float camZ = cam.getLocation().z;
            float maxDistSq = 20f * 20f;
            int   half     = world.getSize() / 2;
            boolean anyFireNearby = false;
            for (com.godlike.buildings.Building b : world.getBuildings()) {
                if (b instanceof com.godlike.buildings.Fireplace fp && fp.isConstructed()
                        && fp.getFireState() != com.godlike.buildings.Fireplace.FireState.UNLIT) {
                    float dx = (b.getTileX() - half) - camX;
                    float dz = (b.getTileZ() - half) - camZ;
                    if (dx * dx + dz * dz <= maxDistSq) {
                        anyFireNearby = true;
                        break;
                    }
                }
            }
            if (anyFireNearby && !fireCrackleActive) {
                soundManager.startFireCrackle();
                fireCrackleActive = true;
            } else if (!anyFireNearby && fireCrackleActive) {
                soundManager.stopFireCrackle();
                fireCrackleActive = false;
            }
        }

        // Flicker fireplace point-lights
        if (buildingRenderer != null) buildingRenderer.updateFireLights(tpf);

        if (hud != null) hud.update(tpf);
        if (hud != null && hud.getBuildMenu() != null && hud.getBuildMenu().isOpen()) {
            hud.getBuildMenu().update(inputManager.getCursorPosition());
        }
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    @Override
    public void destroy() {
        if (cameraController != null) cameraController.cleanup();
        if (terrainBrush     != null) terrainBrush.cleanup();
        if (buildingPlacer   != null) buildingPlacer.cleanup();
        if (soundManager     != null) soundManager.shutdown();
        if (waterRenderer    != null) waterRenderer.destroy();
        super.destroy();
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Builds a 129×129 greyscale image where river tiles are white (R=1) and
     * everything else is black (R=0), then hands it to the terrain shader as
     * a mask texture. The shader blends those pixels to a water-blue colour.
     */
    private void applyRiverMask() {
        int size = WorldMap.SIZE;
        java.awt.image.BufferedImage img =
                new java.awt.image.BufferedImage(size, size,
                        java.awt.image.BufferedImage.TYPE_BYTE_GRAY);
        for (int[] tile : world.getRiverTiles()) {
            // Flip Z: jME terrain UV origin is bottom-left, image origin is top-left
            img.getRaster().setSample(tile[0], size - 1 - tile[1], 0, 255);
        }
        com.jme3.texture.Image jmeImg = new com.jme3.texture.plugins.AWTLoader().load(img, false);
        com.jme3.texture.Texture2D mask = new com.jme3.texture.Texture2D(jmeImg);
        mask.setMagFilter(com.jme3.texture.Texture.MagFilter.Bilinear);
        mask.setMinFilter(com.jme3.texture.Texture.MinFilter.BilinearNoMipMaps);
        terrainRenderer.setRiverMask(mask);
    }

    private void setupLighting() {
        // Ambient light — updated each frame by SkySystem
        ambientLight = new AmbientLight();
        ambientLight.setColor(ColorRGBA.White.mult(0.45f));
        rootNode.addLight(ambientLight);

        // Main sun light — direction + intensity updated by SkySystem
        sunLight = new DirectionalLight();
        sunLight.setDirection(new Vector3f(-0.7f, -1f, -0.5f).normalizeLocal());
        sunLight.setColor(new ColorRGBA(1.0f, 0.95f, 0.85f, 1f));
        rootNode.addLight(sunLight);

        // Weak cool fill from opposite side for depth (static)
        DirectionalLight fill = new DirectionalLight();
        fill.setDirection(new Vector3f(0.5f, -0.3f, 0.4f).normalizeLocal());
        fill.setColor(new ColorRGBA(0.3f, 0.4f, 0.55f, 1f).mult(0.25f));
        rootNode.addLight(fill);
    }

    private void setupPostProcessing() {
        FilterPostProcessor fpp = new FilterPostProcessor(assetManager);

        // Directional shadow filter — PSSM, 3 splits, 2048px maps
        shadowFilter = new DirectionalLightShadowFilter(assetManager, 2048, 3);
        shadowFilter.setLight(sunLight);
        shadowFilter.setEdgeFilteringMode(EdgeFilteringMode.PCFPOISSON);
        shadowFilter.setShadowIntensity(0.55f);
        fpp.addFilter(shadowFilter);

        // God rays / light shafts from the sun
        lightRaysFilter = new com.godlike.render.LightRaysFilter(1.0f);
        fpp.addFilter(lightRaysFilter);

        // Night darkness filter + torch glow
        nightDarknessFilter = new NightDarknessFilter();
        fpp.addFilter(nightDarknessFilter);

        viewPort.addProcessor(fpp);

        // Enable shadow casting/receiving on scene geometry
        rootNode.setShadowMode(RenderQueue.ShadowMode.CastAndReceive);
    }

    private static final float TORCH_WORLD_RADIUS = 7f; // world units of torch glow

    private void updateNightFilter() {
        if (nightDarknessFilter == null) return;

        float dayFactor = skySystem.getSunBrightness();
        nightDarknessFilter.setDayFactor(dayFactor);

        // Collect house torch positions in screen UV space
        int count = 0;
        float[] lightData = new float[24];
        int half = WorldMap.SIZE / 2;

        for (com.godlike.buildings.Building b : world.getBuildings()) {
            if (!(b instanceof com.godlike.buildings.House)) continue;
            if (count >= 8) break;

            float worldX = b.getTileX() - half;
            float worldY = terrainRenderer.getHeightAt(worldX, b.getTileZ() - (float)half) + 1.2f;
            float worldZ = b.getTileZ() - half;

            com.jme3.math.Vector3f screenPt =
                    cam.getScreenCoordinates(new com.jme3.math.Vector3f(worldX, worldY, worldZ));

            // z in [0,1]: behind camera or clipped if outside
            if (screenPt.z <= 0f || screenPt.z >= 1f) continue;

            float screenU = screenPt.x / cam.getWidth();
            float screenV = screenPt.y / cam.getHeight();

            // Approximate screen-space radius by projecting a side point
            com.jme3.math.Vector3f sideWorld = new com.jme3.math.Vector3f(worldX + TORCH_WORLD_RADIUS, worldY, worldZ);
            com.jme3.math.Vector3f sideScreen = cam.getScreenCoordinates(sideWorld);
            float radiusPx = Math.abs(sideScreen.x - screenPt.x);
            float screenRadius = radiusPx / cam.getHeight(); // height-normalized

            lightData[count * 3 + 0] = screenU;
            lightData[count * 3 + 1] = screenV;
            lightData[count * 3 + 2] = Math.max(0.02f, screenRadius);
            count++;
        }

        nightDarknessFilter.setLights(lightData, count);
    }

    private void updateLightRays() {
        if (lightRaysFilter == null) return;

        com.jme3.math.Vector3f sunWorld = skySystem.getSunWorldPosition();
        com.jme3.math.Vector3f screen   = cam.getScreenCoordinates(sunWorld);

        // Only show rays when the sun is in front of the camera
        if (screen.z <= 0f || screen.z >= 1f) {
            lightRaysFilter.update(0.5f, 0.5f, 0f);
            return;
        }

        float u = screen.x / cam.getWidth();
        float v = screen.y / cam.getHeight();

        // Fade rays when sun is near the screen edge (avoid harsh clipping)
        float edgeDist = Math.min(Math.min(u, 1f - u), Math.min(v, 1f - v));
        float edgeFade = com.jme3.math.FastMath.clamp(edgeDist / 0.12f, 0f, 1f);

        float brightness = skySystem.getSunBrightness() * edgeFade;
        lightRaysFilter.update(u, v, brightness);
    }

    private void spawnStartVillagers() {
        int mid = WorldMap.SIZE / 2;

        // Find a walkable tile near centre
        int sx = mid, sz = mid;
        outer:
        for (int r = 0; r < 20; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    var tile = world.getTile(mid + dx, mid + dz);
                    if (tile != null && tile.isWalkable()) {
                        sx = mid + dx; sz = mid + dz;
                        break outer;
                    }
                }
            }
        }

        Villager v1 = new Villager(sx, sz, AgeStage.ADULT);
        Villager v2 = new Villager(sx + 1, sz, AgeStage.ADULT);
        world.addVillager(v1);
        world.addVillager(v2);

        VillagerAI ai1 = new VillagerAI(world, resourceSystem, v1.getId() * 7919L);
        VillagerAI ai2 = new VillagerAI(world, resourceSystem, v2.getId() * 7919L);
        // configureAI needs skySystem, which isn't ready yet; night/tree are wired after sky init
        ai1.setTreeRenderer(treeRenderer);
        ai2.setTreeRenderer(treeRenderer);
        wireStarvation(v1, ai1);
        wireStarvation(v2, ai2);
        aiMap.put(v1, ai1);
        aiMap.put(v2, ai2);

        villagerRenderer.attach(v1);
        villagerRenderer.attach(v2);
    }

    /** Ray-casts into the scene to find a clicked villager and shows their profile. */
    private void tryPickVillager() {
        com.jme3.math.Vector2f mousePos = inputManager.getCursorPosition();
        com.jme3.math.Vector3f near = cam.getWorldCoordinates(mousePos, 0f);
        com.jme3.math.Vector3f far  = cam.getWorldCoordinates(mousePos, 1f);
        Ray ray = new Ray(near, far.subtract(near).normalizeLocal());

        CollisionResults results = new CollisionResults();
        rootNode.collideWith(ray, results);

        for (int i = 0; i < results.size(); i++) {
            com.jme3.scene.Spatial hit = results.getCollision(i).getGeometry();
            // Walk up to find a node named "villager_<id>"
            while (hit != null) {
                String name = hit.getName();
                if (name != null && name.startsWith("villager_")) {
                    try {
                        int id = Integer.parseInt(name.substring("villager_".length()));
                        for (com.godlike.entities.Villager v : world.getVillagers()) {
                            if (v.getId() == id) {
                                hud.showVillagerProfile(v);
                                return;
                            }
                        }
                    } catch (NumberFormatException ignored) {}
                }
                hit = hit.getParent();
            }
        }
        // Nothing hit — dismiss profile
        if (hud.hasSelectedVillager()) hud.hideVillagerProfile();
    }

    /** Plays an axe-chop sound if a GATHERING carpenter is within ~8 units of the camera. */
    private void playNearbyChoppingSound() {
        long now = System.currentTimeMillis();
        if (now - lastChopSoundMs < CHOP_SOUND_INTERVAL_MS) return;

        float camX = cam.getLocation().x;
        float camZ = cam.getLocation().z;
        int half = WorldMap.SIZE / 2;

        for (Villager v : world.getVillagers()) {
            if (v.getState() != com.godlike.entities.VillagerState.GATHERING) continue;
            float wx = v.getPosX() - half;
            float wz = v.getPosZ() - half;
            float dx = camX - wx, dz = camZ - wz;
            if (dx * dx + dz * dz < CHOP_SOUND_DIST_SQ) {
                soundManager.onAxeChop();
                lastChopSoundMs = now;
                return;
            }
        }
    }

    /** Plays a child laugh if a CHILD villager is close to the camera. */
    private void playNearbyChildSound() {
        long now = System.currentTimeMillis();
        if (now - lastChildLaughMs < CHILD_LAUGH_INTERVAL_MS) return;

        float camX = cam.getLocation().x;
        float camZ = cam.getLocation().z;
        int half = WorldMap.SIZE / 2;

        for (Villager v : world.getVillagers()) {
            if (v.getAgeStage() != com.godlike.entities.AgeStage.CHILD) continue;
            float wx = v.getPosX() - half;
            float wz = v.getPosZ() - half;
            float dx = camX - wx, dz = camZ - wz;
            if (dx * dx + dz * dz < CHILD_SOUND_DIST_SQ) {
                soundManager.onChildLaugh();
                lastChildLaughMs = now;
                return;
            }
        }
    }

    /** Updates the ghost preview position/validity while a BUILD_* tool is active. */
    private void updateBuildGhost() {
        if (!buildingPlacer.isPlacing()) return;

        com.jme3.math.Vector2f mousePos = inputManager.getCursorPosition();
        Ray ray = new Ray(cam.getWorldCoordinates(mousePos, 0f),
                          cam.getWorldCoordinates(mousePos, 1f));
        ray.setDirection(ray.getDirection().subtract(ray.getOrigin()).normalizeLocal());

        TerrainQuad terrain = terrainRenderer.getTerrain();
        if (terrain == null) return;

        CollisionResults results = new CollisionResults();
        terrain.collideWith(ray, results);
        if (results.size() == 0) return;

        Vector3f contact = results.getClosestCollision().getContactPoint();
        int mapHalf = WorldMap.SIZE / 2;
        int tileX = (int)(contact.x + mapHalf);
        int tileZ = (int)(contact.z + mapHalf);

        var tile = world.getTile(tileX, tileZ);
        com.godlike.buildings.BuildingType type = switch (currentTool) {
            case BUILD_HOUSE       -> com.godlike.buildings.BuildingType.HOUSE;
            case BUILD_FARM        -> com.godlike.buildings.BuildingType.FARM;
            case BUILD_STONECUTTER -> com.godlike.buildings.BuildingType.STONECUTTER_HUT;
            case BUILD_CARPENTER   -> com.godlike.buildings.BuildingType.CARPENTER_WORKSHOP;
            case BUILD_HUNTER_HUT  -> com.godlike.buildings.BuildingType.HUNTER_HUT;
            case BUILD_PADDOCK     -> com.godlike.buildings.BuildingType.PADDOCK;
            case BUILD_FIREPLACE   -> com.godlike.buildings.BuildingType.FIREPLACE;
            case BUILD_FISHER_HUT  -> com.godlike.buildings.BuildingType.FISHER_HUT;
            default -> null;
        };
        boolean valid = tile != null && tile.isBuildable()
                     && type != null && scoreSystem.getScore() >= type.scoreCost
                     && resourceSystem.canAfford(type.woodCost, type.stoneCost, 0);

        float wx = tileX - mapHalf;
        float wz = tileZ - mapHalf;
        float wy = terrainRenderer.getHeightAt(wx, wz);
        buildingRenderer.updateGhost(wx, wy, wz, valid);
    }

    /** Plays a hammer-strike sound if a BUILDING villager is close to the camera. */
    private void playNearbyBuildingSound() {
        long now = System.currentTimeMillis();
        if (now - lastHammerSoundMs < HAMMER_SOUND_INTERVAL_MS) return;

        float camX = cam.getLocation().x;
        float camZ = cam.getLocation().z;
        int half = WorldMap.SIZE / 2;

        for (Villager v : world.getVillagers()) {
            if (v.getState() != com.godlike.entities.VillagerState.BUILDING) continue;
            float wx = v.getPosX() - half;
            float wz = v.getPosZ() - half;
            float dx = camX - wx, dz = camZ - wz;
            if (dx * dx + dz * dz < BUILD_SOUND_DIST_SQ) {
                soundManager.onHammerStrike();
                lastHammerSoundMs = now;
                return;
            }
        }
    }

    /** Plays a hoe-strike sound if a WORKING farmer is close to the camera. */
    private void playNearbyFarmingSound() {
        long now = System.currentTimeMillis();
        if (now - lastFarmSoundMs < FARM_SOUND_INTERVAL_MS) return;

        float camX = cam.getLocation().x;
        float camZ = cam.getLocation().z;
        int half = WorldMap.SIZE / 2;

        for (Villager v : world.getVillagers()) {
            if (v.getState() != com.godlike.entities.VillagerState.WORKING) continue;
            if (v.getJob()   != com.godlike.entities.Job.FARMER) continue;
            float wx = v.getPosX() - half;
            float wz = v.getPosZ() - half;
            float dx = camX - wx, dz = camZ - wz;
            if (dx * dx + dz * dz < FARM_SOUND_DIST_SQ) {
                soundManager.onFarming();
                lastFarmSoundMs = now;
                return;
            }
        }
    }

    /** Ray-casts for a building under the cursor and demolishes it. */
    private void tryDemolishBuilding() {
        com.jme3.math.Vector2f mousePos = inputManager.getCursorPosition();
        com.jme3.math.Vector3f near = cam.getWorldCoordinates(mousePos, 0f);
        com.jme3.math.Vector3f far  = cam.getWorldCoordinates(mousePos, 1f);
        Ray ray = new Ray(near, far.subtract(near).normalizeLocal());

        CollisionResults results = new CollisionResults();
        rootNode.collideWith(ray, results);

        for (int i = 0; i < results.size(); i++) {
            com.jme3.scene.Spatial hit = results.getCollision(i).getGeometry();
            while (hit != null) {
                String name = hit.getName();
                if (name != null && name.startsWith("building_")) {
                    // Find matching building by scene node
                    for (Building b : new ArrayList<>(world.getBuildings())) {
                        if (b.getSceneNode() != null && isAncestorOf(b.getSceneNode(), hit)) {
                            demolishBuilding(b);
                            return;
                        }
                    }
                }
                hit = hit.getParent();
            }
        }
        hud.setStatus("Click a building to demolish it  |  ESC to cancel");
    }

    /** Returns true if ancestor is the same node as child or contains child. */
    private boolean isAncestorOf(com.jme3.scene.Spatial ancestor, com.jme3.scene.Spatial child) {
        com.jme3.scene.Spatial cur = child;
        while (cur != null) {
            if (cur == ancestor) return true;
            cur = cur.getParent();
        }
        return false;
    }

    private void demolishBuilding(Building b) {
        // Clear any villager building this site
        if (b.getBuilder() != null) {
            VillagerAI builderAI = aiMap.get(b.getBuilder());
            if (builderAI != null) builderAI.clearConstructionSite();
        }

        // Evict all occupants
        for (Villager v : new ArrayList<>(b.getOccupants())) {
            if (v.getHome() == b)       v.setHome(null);
            if (v.getWorkplace() == b)  {
                v.setWorkplace(null);
                v.setJob(com.godlike.entities.Job.NONE);
            }
        }

        buildingRenderer.detach(b);
        world.removeBuilding(b);
        soundManager.onDemolish();
        hud.setStatus("Building demolished.");
    }

    /** Starts/stops rain sound in sync with SkySystem weather. */
    private void updateRainSound() {
        boolean raining = skySystem.isRaining();
        if (raining && !wasRaining) soundManager.startRain();
        else if (!raining && wasRaining) soundManager.stopRain();
        wasRaining = raining;
    }

    /** Removes a villager from all systems (called on starvation). */
    private void killVillager(Villager v) {
        // Release any claimed fireplace
        VillagerAI ai = aiMap.get(v);
        if (ai != null) ai.clearEatingState(v);

        // Remove from building occupant lists and clear their job
        for (Building b : world.getBuildings()) {
            if (b.getOccupants().remove(v) && v.getWorkplace() == b) {
                v.setWorkplace(null);
            }
        }
        if (v.getHome() != null) {
            v.getHome().getOccupants().remove(v);
            v.setHome(null);
        }
        aiMap.remove(v);
        villagerRenderer.detach(v);
        world.removeVillager(v);
        soundManager.onVillagerDied();
        if (hud != null) hud.setStatus(v.getName() + " starved to death.");
    }

    /** Applies all runtime callbacks to a freshly created VillagerAI. */
    private void configureAI(VillagerAI ai) {
        ai.setTreeRenderer(treeRenderer);
        ai.setNightFn(() -> skySystem != null && skySystem.isNight());
        ai.setOnWoodDeposited(() -> {
            if (soundManager != null) soundManager.onWoodDeposit();
        });
        ai.setOnStoneDeposited(() -> {
            if (soundManager != null) soundManager.onStoneDeposit();
        });
        ai.setOnAnimalKilled(a -> {
            world.removeAnimal(a);
            if (animalRenderer != null) animalRenderer.detach(a);
            if (soundManager != null) soundManager.onAnimalKilled();
        });
        ai.setOnBellyFlop(() -> {
            if (soundManager != null) soundManager.onBellyFlop();
        });
        ai.setOnChopImpact((tileX, tileZ) -> {
            // Spawn wood-chip particles at the tree
            if (treeRenderer != null) treeRenderer.spawnChopParticles(tileX, tileZ);
            // Play chop sound if camera is close enough (distance-gated)
            if (soundManager != null && cam != null) {
                int half = WorldMap.SIZE / 2;
                float wx = tileX - half;
                float wz = tileZ - half;
                float dx = cam.getLocation().x - wx;
                float dz = cam.getLocation().z - wz;
                if (dx * dx + dz * dz < CHOP_SOUND_DIST_SQ) {
                    soundManager.onAxeChop();
                }
            }
        });
    }

    /** Wires the starvation callback for a specific villager+AI pair. Must be called after configureAI. */
    private void wireStarvation(Villager v, VillagerAI ai) {
        ai.setOnStarved(() -> killVillager(v));
    }

    private void onNewVillager(Villager v, VillagerAI ai) {
        configureAI(ai);
        wireStarvation(v, ai);
        aiMap.put(v, ai);
        villagerRenderer.attach(v);
        soundManager.onVillagerBorn();
    }

    // ── Save / Load ───────────────────────────────────────────────────────────

    private void saveGame() {
        try {
            SaveSystem.save(createSaveData());
            pauseMenu.setStatus("Game saved!");
        } catch (Exception e) {
            pauseMenu.setStatus("Save failed: " + e.getMessage());
        }
    }

    private void loadGame() {
        if (!SaveSystem.hasSave()) {
            pauseMenu.setStatus("No save file found.");
            return;
        }
        try {
            SaveData data = SaveSystem.load();
            applySaveData(data);
            // Resume after load
            paused = false;
            pauseMenu.hide();
            soundManager.startAmbient();
        } catch (Exception e) {
            pauseMenu.setStatus("Load failed: " + e.getMessage());
        }
    }

    /** Captures the current game state into a flat SaveData snapshot. */
    private SaveData createSaveData() {
        SaveData d = new SaveData();
        int size = WorldMap.SIZE;

        // Terrain
        d.heightMap         = new float[size][size];
        d.tileTypeOrdinals  = new int[size][size];
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                d.heightMap[x][z] = world.getHeight(x, z);
                d.tileTypeOrdinals[x][z] = world.getTile(x, z).type.ordinal();
            }
        }

        // Resources & score
        d.wood  = resourceSystem.getWood();
        d.stone = resourceSystem.getStone();
        d.food  = resourceSystem.getFood();
        d.score = scoreSystem.getScore();

        // Buildings
        List<Building> buildings = world.getBuildings();
        int nb = buildings.size();
        d.buildingTypeOrdinals          = new int[nb];
        d.buildingTileX                 = new int[nb];
        d.buildingTileZ                 = new int[nb];
        d.houseReproductionTimer        = new float[nb];
        d.houseChildSpawned             = new boolean[nb];
        d.buildingConstructed           = new boolean[nb];
        d.buildingConstructionProgress  = new float[nb];
        d.buildingStoredAmount          = new int[nb];
        for (int i = 0; i < nb; i++) {
            Building b = buildings.get(i);
            d.buildingTypeOrdinals[i]         = b.getType().ordinal();
            d.buildingTileX[i]                = b.getTileX();
            d.buildingTileZ[i]                = b.getTileZ();
            d.buildingConstructed[i]          = b.isConstructed();
            d.buildingConstructionProgress[i] = b.getConstructionProgress();
            if (b instanceof House h) {
                d.houseReproductionTimer[i] = h.getReproductionTimer();
                d.houseChildSpawned[i]      = h.isChildSpawned();
            } else if (b instanceof com.godlike.buildings.CarpenterWorkshop cw) {
                d.buildingStoredAmount[i] = cw.getWoodStored();
            } else if (b instanceof com.godlike.buildings.StonecutterHut sh) {
                d.buildingStoredAmount[i] = sh.getStoneStored();
            }
        }

        // Villagers
        List<Villager> villagers = world.getVillagers();
        int nv = villagers.size();
        d.villagerNames            = new String[nv];
        d.villagerPosX             = new float[nv];
        d.villagerPosZ             = new float[nv];
        d.villagerAgeStageOrdinals = new int[nv];
        d.villagerAgeTimer         = new float[nv];
        d.villagerHappiness        = new float[nv];
        d.villagerJobOrdinals      = new int[nv];
        d.villagerHomeIndex        = new int[nv];
        d.villagerWorkplaceIndex   = new int[nv];
        d.villagerHunger           = new float[nv];
        for (int i = 0; i < nv; i++) {
            Villager v = villagers.get(i);
            d.villagerNames[i]            = v.getName();
            d.villagerPosX[i]             = v.getPosX();
            d.villagerPosZ[i]             = v.getPosZ();
            d.villagerAgeStageOrdinals[i] = v.getAgeStage().ordinal();
            d.villagerAgeTimer[i]         = v.getAgeTimer();
            d.villagerHappiness[i]        = v.getHappiness();
            d.villagerJobOrdinals[i]      = v.getJob().ordinal();
            d.villagerHomeIndex[i]        = v.getHome() != null
                    ? buildings.indexOf(v.getHome()) : -1;
            d.villagerWorkplaceIndex[i]   = v.getWorkplace() != null
                    ? buildings.indexOf(v.getWorkplace()) : -1;
            d.villagerHunger[i]           = v.getHunger();
        }

        // Fireplace fire states
        d.fireplaceFireState = new int[nb];
        for (int i = 0; i < nb; i++) {
            Building b = buildings.get(i);
            if (b instanceof com.godlike.buildings.Fireplace fp) {
                d.fireplaceFireState[i] = fp.getFireState().ordinal();
            } else {
                d.fireplaceFireState[i] = -1;
            }
        }
        return d;
    }

    /** Rebuilds the full game world from a SaveData snapshot. */
    private void applySaveData(SaveData d) {
        // 1. Detach all existing scene nodes
        for (Building b : world.getBuildings())  buildingRenderer.detach(b);
        for (Villager v : world.getVillagers())  villagerRenderer.detach(v);
        aiMap.clear();

        // 2. Clear world state
        world.clearAllBuildings();
        world.clearAllVillagers();

        // 3. Restore terrain
        TileType[] types = TileType.values();
        int size = WorldMap.SIZE;
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                world.restoreTile(x, z, d.heightMap[x][z], types[d.tileTypeOrdinals[x][z]]);
            }
        }
        terrainRenderer.rebuildHeights();
        if (seaLifeRenderer != null) seaLifeRenderer.rebuild();

        decorationRenderer = new DecorationRenderer(assetManager, rootNode, terrainRenderer, world);
        decorationRenderer.buildDecorations();

        decorationRenderer = new DecorationRenderer(assetManager, rootNode, terrainRenderer, world);
        decorationRenderer.buildDecorations();

        // 4. Restore resources & score
        resourceSystem.restore(d.wood, d.stone, d.food);
        scoreSystem.setScore(d.score);

        // 5. Recreate buildings
        BuildingType[] bTypes = BuildingType.values();
        List<Building> buildings = new ArrayList<>();
        for (int i = 0; i < d.buildingTypeOrdinals.length; i++) {
            Building b = switch (bTypes[d.buildingTypeOrdinals[i]]) {
                case HOUSE           -> {
                    House h = new House(d.buildingTileX[i], d.buildingTileZ[i]);
                    if (d.houseReproductionTimer != null) {
                        h.setReproductionTimer(d.houseReproductionTimer[i]);
                        h.setChildSpawned(d.houseChildSpawned[i]);
                    }
                    yield h;
                }
                case FARM                -> new Farm(d.buildingTileX[i], d.buildingTileZ[i]);
                case STONECUTTER_HUT     -> {
                    StonecutterHut sh = new StonecutterHut(d.buildingTileX[i], d.buildingTileZ[i]);
                    if (d.buildingStoredAmount != null) sh.setStoneStored(d.buildingStoredAmount[i]);
                    yield sh;
                }
                case CARPENTER_WORKSHOP  -> {
                    CarpenterWorkshop cw = new CarpenterWorkshop(d.buildingTileX[i], d.buildingTileZ[i]);
                    if (d.buildingStoredAmount != null) cw.setWoodStored(d.buildingStoredAmount[i]);
                    yield cw;
                }
                case HUNTER_HUT          -> new com.godlike.buildings.HunterHut(d.buildingTileX[i], d.buildingTileZ[i]);
                case PADDOCK             -> new com.godlike.buildings.Paddock(d.buildingTileX[i], d.buildingTileZ[i]);
                case FIREPLACE           -> {
                    com.godlike.buildings.Fireplace fp = new com.godlike.buildings.Fireplace(d.buildingTileX[i], d.buildingTileZ[i]);
                    if (d.fireplaceFireState != null && d.fireplaceFireState[i] >= 0) {
                        fp.restoreFireState(com.godlike.buildings.Fireplace.FireState.values()[d.fireplaceFireState[i]]);
                    }
                    yield fp;
                }
                case FISHER_HUT          -> new com.godlike.buildings.FisherHut(d.buildingTileX[i], d.buildingTileZ[i]);
            };
            // Restore construction state before attaching (so renderer shows right visual)
            if (d.buildingConstructed != null) {
                b.restoreConstruction(d.buildingConstructed[i], d.buildingConstructionProgress[i]);
            } else {
                b.forceConstructed(); // old save — assume all buildings were done
            }
            world.addBuilding(b);
            buildingRenderer.attach(b);
            buildings.add(b);
        }

        // 6. Recreate villagers
        AgeStage[] ages = AgeStage.values();
        com.godlike.entities.Job[] jobs = com.godlike.entities.Job.values();
        List<Villager> villagers = new ArrayList<>();
        for (int i = 0; i < d.villagerPosX.length; i++) {
            Villager v = new Villager(d.villagerPosX[i], d.villagerPosZ[i], ages[d.villagerAgeStageOrdinals[i]]);
            if (d.villagerNames != null) v.setName(d.villagerNames[i]);
            v.setAgeStage(ages[d.villagerAgeStageOrdinals[i]]);
            v.setAgeTimer(d.villagerAgeTimer[i]);
            v.setHappiness(d.villagerHappiness[i]);
            v.setJob(jobs[d.villagerJobOrdinals[i]]);
            if (d.villagerHunger != null) v.setHunger(d.villagerHunger[i]);
            world.addVillager(v);
            villagers.add(v);
        }

        // 7. Restore home / workplace cross-references
        for (int i = 0; i < villagers.size(); i++) {
            Villager v = villagers.get(i);
            int hi = d.villagerHomeIndex[i];
            if (hi >= 0 && hi < buildings.size() && buildings.get(hi) instanceof House house) {
                v.setHome(house);
                house.getOccupants().add(v);
            }
            int wi = d.villagerWorkplaceIndex[i];
            if (wi >= 0 && wi < buildings.size()) {
                v.setWorkplace(buildings.get(wi));
                buildings.get(wi).getOccupants().add(v);
            }
        }

        // 8. Attach villager scene nodes and create AI
        for (Villager v : villagers) {
            villagerRenderer.attach(v);
            VillagerAI ai = new VillagerAI(world, resourceSystem, v.getId() * 7919L);
            configureAI(ai);
            wireStarvation(v, ai);
            aiMap.put(v, ai);
        }
    }

    private void togglePause() {
        paused = !paused;
        if (paused) {
            setTool(ToolMode.NONE);
            pauseMenu.show();
            soundManager.stopAmbient();
            soundManager.stopFireCrackle();
            fireCrackleActive = false;
        } else {
            pauseMenu.hide();
            soundManager.startAmbient();
        }
    }

    /** Sets the active tool, shows/hides the ghost preview, and notifies the HUD. */
    private void setTool(ToolMode tool) {
        currentTool = tool;

        // Ghost preview — show when a BUILD_* tool is selected, hide otherwise
        if (buildingRenderer != null) {
            com.godlike.buildings.BuildingType ghostType = switch (tool) {
                case BUILD_HOUSE       -> com.godlike.buildings.BuildingType.HOUSE;
                case BUILD_FARM        -> com.godlike.buildings.BuildingType.FARM;
                case BUILD_STONECUTTER -> com.godlike.buildings.BuildingType.STONECUTTER_HUT;
                case BUILD_CARPENTER   -> com.godlike.buildings.BuildingType.CARPENTER_WORKSHOP;
                case BUILD_HUNTER_HUT  -> com.godlike.buildings.BuildingType.HUNTER_HUT;
                case BUILD_PADDOCK     -> com.godlike.buildings.BuildingType.PADDOCK;
                case BUILD_FIREPLACE   -> com.godlike.buildings.BuildingType.FIREPLACE;
                case BUILD_FISHER_HUT  -> com.godlike.buildings.BuildingType.FISHER_HUT;
                default -> null;
            };
            if (ghostType != null) buildingRenderer.showGhost(ghostType);
            else                   buildingRenderer.hideGhost();
        }

        if (hud != null) {
            String status = switch (tool) {
                case TERRAIN_RAISE     -> "Terrain: Raise  —  hold LMB to sculpt  |  ESC to cancel";
                case TERRAIN_LOWER     -> "Terrain: Lower  —  hold LMB to sculpt  |  ESC to cancel";
                case BUILD_HOUSE       -> "Place: House (200\u2605)  —  click to place  |  ESC to cancel";
                case BUILD_FARM        -> "Place: Farm (300\u2605)  —  click to place  |  ESC to cancel";
                case BUILD_STONECUTTER -> "Place: Stonecutter Hut (350\u2605)  —  click to place  |  ESC to cancel";
                case BUILD_CARPENTER   -> "Place: Carpenter Workshop (400\u2605)  —  click to place  |  ESC to cancel";
                case BUILD_HUNTER_HUT  -> "Place: Hunter's Hut (5000\u2605)  —  click to place  |  ESC to cancel";
                case BUILD_PADDOCK     -> "Place: Paddock (20000\u2605)  —  click to place  |  ESC to cancel";
                case BUILD_FIREPLACE   -> "Place: Fireplace (150\u2605)  —  click to place  |  ESC to cancel";
                case BUILD_FISHER_HUT  -> "Place: Fisher's Hut (600\u2605)  —  click to place  |  ESC to cancel";
                case DEMOLISH          -> "Demolish  —  click a building to remove it  |  ESC to cancel  [X]";
                case NONE              -> "";
            };
            hud.setStatus(status);
        }
    }

    private void registerBuildHotkeys() {
        // Terrain tools
        inputManager.addMapping("ToolRaise",    new KeyTrigger(KeyInput.KEY_R));
        inputManager.addMapping("ToolLower",    new KeyTrigger(KeyInput.KEY_L));
        inputManager.addMapping("ToolDemolish", new KeyTrigger(KeyInput.KEY_X));
        inputManager.addMapping("ToolBuild",    new KeyTrigger(KeyInput.KEY_B));
        // Cancel
        inputManager.addMapping("ToolCancel", new KeyTrigger(KeyInput.KEY_ESCAPE));

        inputManager.addListener((ActionListener)(name, pressed, tpf) -> {
            if (!pressed) return;
            switch (name) {
                case "ToolRaise"    -> setTool(ToolMode.TERRAIN_RAISE);
                case "ToolLower"    -> setTool(ToolMode.TERRAIN_LOWER);
                case "ToolDemolish" -> setTool(ToolMode.DEMOLISH);
                case "ToolBuild"    -> { if (hud != null) hud.getBuildMenu().toggle(); }
                case "ToolCancel"   -> {
                    if (hud != null && hud.getBuildMenu() != null && hud.getBuildMenu().isOpen()) {
                        hud.getBuildMenu().close();
                    } else if (currentTool != ToolMode.NONE) {
                        setTool(ToolMode.NONE);
                    } else {
                        togglePause();
                    }
                }
            }
        }, "ToolRaise", "ToolLower", "ToolDemolish", "ToolBuild", "ToolCancel");
    }
}
