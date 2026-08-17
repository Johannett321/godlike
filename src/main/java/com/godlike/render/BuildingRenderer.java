package com.godlike.render;

import com.godlike.buildings.Building;
import com.godlike.buildings.BuildingType;
import com.godlike.buildings.CarpenterWorkshop;
import com.godlike.buildings.Farm;
import com.godlike.buildings.Fireplace;
import com.godlike.buildings.HunterHut;
import com.godlike.buildings.Paddock;
import com.godlike.world.WorldMap;
import com.jme3.asset.AssetManager;
import com.jme3.effect.ParticleEmitter;
import com.jme3.effect.ParticleMesh;
import com.jme3.effect.shapes.EmitterSphereShape;
import com.jme3.light.PointLight;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Box;
import com.jme3.scene.shape.Sphere;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Creates and positions 3D nodes for buildings.
 * Buildings are low-poly boxes with cartoon flat colours.
 */
public class BuildingRenderer {

    private static final ColorRGBA GHOST_VALID   = new ColorRGBA(0.65f, 0.85f, 1.00f, 0.42f);
    private static final ColorRGBA GHOST_INVALID = new ColorRGBA(1.00f, 0.30f, 0.25f, 0.42f);

    private final AssetManager assetManager;
    private final Node sceneNode;
    private final TerrainRenderer terrainRenderer;
    private final int mapSize;

    // Ghost preview node (null when not placing)
    private Node ghostNode;
    private Material ghostMat;

    /** Optional callback fired when any building finishes construction. */
    private Consumer<Building> onConstructed;

    // ── Fireplace lights ───────────────────────────────────────────────────────
    /** Live point-light per fireplace; tracked so we can remove them on detach. */
    private final Map<Fireplace, PointLight> fireLights     = new HashMap<>();
    /** Base radius per light (before flicker offset). */
    private final Map<Fireplace, Float>      fireBaseRadius = new HashMap<>();
    /** Warm glow sphere material per fireplace — faked ambient halo for Unshaded geometry. */
    private final Map<Fireplace, Material>   fireGlowMats   = new HashMap<>();
    /** Base alpha for the glow halo (0 = off, up to ~0.08 when fully lit). */
    private final Map<Fireplace, Float>      fireGlowBase   = new HashMap<>();
    /** Visible solid flame box per fireplace — flickered like house torch flames. */
    private final Map<Fireplace, Geometry>   fireFlameBoxes = new HashMap<>();
    /** Material for the solid flame box (flickered in updateFireLights). */
    private final Map<Fireplace, Material>   fireFlameBoxMats = new HashMap<>();
    private float flickerTime = 0f;

    public void setOnConstructed(Consumer<Building> cb) { this.onConstructed = cb; }

    public BuildingRenderer(AssetManager assetManager, Node sceneNode,
                            TerrainRenderer terrainRenderer, int mapSize) {
        this.assetManager = assetManager;
        this.sceneNode = sceneNode;
        this.terrainRenderer = terrainRenderer;
        this.mapSize = mapSize;
    }

    /** Creates and attaches the 3D node for a building. */
    public void attach(Building b) {
        Node buildingNode = createNode(b);
        b.setSceneNode(buildingNode);
        sceneNode.attachChild(buildingNode);

        if (!b.isConstructed()) {
            // Show scaffold now; swap to real building when done
            b.setOnConstructedCallback(() -> {
                buildingNode.detachAllChildren();
                populateNode(b, buildingNode);
                spawnConstructionBurst(buildingNode);
                if (onConstructed != null) onConstructed.accept(b);
            });
        }
    }

    /** Removes a building's 3D node from the scene. */
    public void detach(Building b) {
        if (b instanceof Fireplace fp) {
            PointLight light = fireLights.remove(fp);
            if (light != null) sceneNode.removeLight(light);
            fireBaseRadius.remove(fp);
            fireGlowMats.remove(fp);
            fireGlowBase.remove(fp);
            fireFlameBoxes.remove(fp);
            fireFlameBoxMats.remove(fp);
        }
        if (b.getSceneNode() != null) {
            b.getSceneNode().removeFromParent();
        }
    }

    /**
     * Flickers active fireplace point-lights. Call from simpleUpdate() each frame.
     * Keeps lights out of the sceneNode update loop (which is render-thread-bound).
     */
    public void updateFireLights(float tpf) {
        flickerTime += tpf;
        for (Map.Entry<Fireplace, PointLight> e : fireLights.entrySet()) {
            Fireplace fp  = e.getKey();
            Float base    = fireBaseRadius.get(fp);
            if (base == null || base <= 0f) continue;
            // Two-frequency flicker — each fireplace uses its id as a phase offset
            int id = fp.hashCode();
            float flicker = (float)(
                Math.sin(flickerTime * 8.1f + id) * 0.7f
              + Math.sin(flickerTime * 13.4f + id * 0.6f) * 0.35f);
            e.getValue().setRadius(Math.max(0f, base + flicker));

            // Flicker the warm glow halo alpha
            Material glowMat  = fireGlowMats.get(fp);
            Float    glowBase = fireGlowBase.get(fp);
            if (glowMat != null && glowBase != null && glowBase > 0f) {
                float alphaFlicker = (float)(
                    Math.sin(flickerTime * 7.3f + id * 1.1f) * 0.012f
                  + Math.sin(flickerTime * 11.7f + id * 0.8f) * 0.006f);
                float alpha = Math.max(0f, glowBase + alphaFlicker);
                glowMat.setColor("Color", new ColorRGBA(1.0f, 0.55f, 0.15f, alpha));
            }

            // Flicker the visible solid flame box (same technique as house torch flames)
            Geometry flameBox    = fireFlameBoxes.get(fp);
            Material flameBoxMat = fireFlameBoxMats.get(fp);
            if (flameBox != null && flameBoxMat != null
                    && flameBox.getCullHint() != Spatial.CullHint.Always) {
                // Colour flicker: warm yellow ↔ deep orange, luma kept ≤ 0.65 (safe for LightRays)
                float gFlicker = (float)(
                    Math.sin(flickerTime * 9.2f + id * 0.9f) * 0.08f
                  + Math.sin(flickerTime * 15.6f + id * 1.4f) * 0.04f);
                float g = Math.max(0.30f, Math.min(0.65f, 0.52f + gFlicker));
                flameBoxMat.setColor("Color", new ColorRGBA(1.0f, g, 0.04f, 1f));
                // Height flicker: ±0.04 world units
                float yFlicker = (float)(
                    Math.sin(flickerTime * 11.1f + id * 0.7f) * 0.03f
                  + Math.sin(flickerTime * 7.8f  + id * 1.2f) * 0.015f);
                flameBox.setLocalTranslation(0f, 0.26f + yFlicker, 0f);
            }
        }
    }

    // ── Factory ───────────────────────────────────────────────────────────────

    private Node createNode(Building b) {
        Node node = new Node("building_" + b.getType() + "_" + b.getTileX() + "_" + b.getTileZ());

        float worldX = b.getTileX() - mapSize / 2f;
        float worldZ = b.getTileZ() - mapSize / 2f;
        float groundY = terrainRenderer.getHeightAt(worldX, worldZ);
        node.setLocalTranslation(worldX, groundY, worldZ);

        if (b.isConstructed()) {
            populateNode(b, node);
        } else {
            attachScaffold(node, b);
        }

        return node;
    }

    /** Fills a node with the finished building geometry. Called at creation (if already built) or on completion. */
    private void populateNode(Building b, Node node) {
        if (b.getType() == BuildingType.HOUSE) {
            attachHouse(node);
        } else if (b.getType() == BuildingType.FARM) {
            attachFarm(node, (Farm) b);
        } else if (b.getType() == BuildingType.STONECUTTER_HUT) {
            attachStonecutterHut(node);
        } else if (b.getType() == BuildingType.CARPENTER_WORKSHOP) {
            attachCarpenterWorkshop(node, (CarpenterWorkshop) b);
        } else if (b.getType() == BuildingType.HUNTER_HUT) {
            attachHunterHut(node);
        } else if (b.getType() == BuildingType.PADDOCK) {
            attachPaddock(node);
        } else if (b.getType() == BuildingType.FIREPLACE) {
            attachFireplace(node, (Fireplace) b);
        } else if (b.getType() == BuildingType.FISHER_HUT) {
            attachFisherHut(node);
        }
    }

    /**
     * Low-poly construction scaffold — shown before building is complete.
     * A "rising wall" geometry grows from the ground up as constructionProgress advances.
     * Color transitions from raw scaffold wood toward the final building colour.
     */
    private void attachScaffold(Node node, Building b) {
        ColorRGBA wood = new ColorRGBA(0.55f, 0.38f, 0.12f, 1f);
        ColorRGBA rope = new ColorRGBA(0.80f, 0.72f, 0.30f, 1f);

        // 4 corner poles
        float[] px = {-0.38f,  0.38f, -0.38f,  0.38f};
        float[] pz = {-0.38f, -0.38f,  0.38f,  0.38f};
        for (int i = 0; i < 4; i++) {
            Geometry pole = box(0.04f, 0.50f, 0.04f, wood, "pole_" + i);
            pole.setLocalTranslation(px[i], 0.50f, pz[i]);
            node.attachChild(pole);
        }

        // Horizontal cross-beams
        Geometry beamFront = box(0.42f, 0.03f, 0.03f, wood, "beam_front");
        beamFront.setLocalTranslation(0f, 0.82f, -0.38f);
        node.attachChild(beamFront);
        Geometry beamBack = box(0.42f, 0.03f, 0.03f, wood, "beam_back");
        beamBack.setLocalTranslation(0f, 0.82f, 0.38f);
        node.attachChild(beamBack);

        // Foundation slab
        Geometry slab = box(0.44f, 0.06f, 0.44f, new ColorRGBA(0.55f, 0.52f, 0.48f, 1f), "slab");
        slab.setLocalTranslation(0f, 0.06f, 0f);
        node.attachChild(slab);

        // Yellow banner strip
        Geometry banner = box(0.42f, 0.04f, 0.02f, rope, "banner");
        banner.setLocalTranslation(0f, 0.55f, -0.38f);
        node.attachChild(banner);

        // ── Rising-wall progress geometry ─────────────────────────────────────
        // Starts flat (scale ~0), grows to full building height as progress → 1.
        // Color interpolates from raw scaffold wood to the building's final colour.
        float maxH = 0.48f; // half-height — matches most building wall boxes
        ColorRGBA finalColor = switch (b.getType()) {
            case HOUSE               -> new ColorRGBA(0.95f, 0.92f, 0.80f, 1f);
            case FARM                -> new ColorRGBA(0.72f, 0.48f, 0.22f, 1f);
            case STONECUTTER_HUT     -> new ColorRGBA(0.65f, 0.65f, 0.65f, 1f);
            case CARPENTER_WORKSHOP  -> new ColorRGBA(0.65f, 0.42f, 0.18f, 1f);
            case HUNTER_HUT          -> new ColorRGBA(0.32f, 0.45f, 0.20f, 1f);
            case PADDOCK             -> new ColorRGBA(0.58f, 0.40f, 0.18f, 1f);
            case FIREPLACE           -> new ColorRGBA(0.55f, 0.22f, 0.04f, 1f);
            case FISHER_HUT          -> new ColorRGBA(0.20f, 0.45f, 0.55f, 1f);
        };
        ColorRGBA startColor = new ColorRGBA(0.55f, 0.38f, 0.12f, 1f); // raw wood

        Material riseMat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        riseMat.setColor("Color", startColor.clone());
        Geometry riseBox = new Geometry("progressWall", new Box(0.44f, maxH, 0.44f));
        riseBox.setMaterial(riseMat);
        riseBox.setLocalScale(1f, 0.01f, 1f);
        riseBox.setLocalTranslation(0f, maxH * 0.01f + 0.06f, 0f);
        node.attachChild(riseBox);

        Consumer<Float> updater = p -> {
            float s = Math.max(0.01f, p);
            riseBox.setLocalScale(1f, s, 1f);
            riseBox.setLocalTranslation(0f, maxH * s + 0.06f, 0f);
            float r = startColor.r + p * (finalColor.r - startColor.r);
            float g = startColor.g + p * (finalColor.g - startColor.g);
            float bv = startColor.b + p * (finalColor.b - startColor.b);
            riseMat.setColor("Color", new ColorRGBA(r, g, bv, 1f));
        };
        b.setConstructionProgressUpdater(updater);
        // Apply current progress immediately (handles loaded saves mid-construction)
        updater.accept(b.getConstructionProgress());
    }

    private void attachHouse(Node node) {
        // Walls
        Geometry walls = box(0.45f, 0.45f, 0.45f, new ColorRGBA(0.95f, 0.92f, 0.80f, 1f), "walls");
        walls.setLocalTranslation(0, 0.45f, 0);
        node.attachChild(walls);

        // Roof (flattened box, red)
        Geometry roof = box(0.55f, 0.18f, 0.55f, new ColorRGBA(0.85f, 0.25f, 0.15f, 1f), "roof");
        roof.setLocalTranslation(0, 1.08f, 0);
        node.attachChild(roof);

        // Door
        Geometry door = box(0.12f, 0.22f, 0.02f, new ColorRGBA(0.50f, 0.32f, 0.10f, 1f), "door");
        door.setLocalTranslation(0, 0.22f, 0.47f);
        node.attachChild(door);

        // Torch: stick + flame (left side of door)
        Geometry torchL = box(0.025f, 0.14f, 0.025f, new ColorRGBA(0.30f, 0.18f, 0.06f, 1f), "torchL_stick");
        torchL.setLocalTranslation(-0.28f, 0.60f, 0.47f);
        node.attachChild(torchL);
        Geometry flameL = box(0.055f, 0.065f, 0.055f, new ColorRGBA(1.0f, 0.55f, 0.05f, 1f), "torchL_flame");
        flameL.setLocalTranslation(-0.28f, 0.80f, 0.47f);
        node.attachChild(flameL);

        // Torch: stick + flame (right side of door)
        Geometry torchR = box(0.025f, 0.14f, 0.025f, new ColorRGBA(0.30f, 0.18f, 0.06f, 1f), "torchR_stick");
        torchR.setLocalTranslation(0.28f, 0.60f, 0.47f);
        node.attachChild(torchR);
        Geometry flameR = box(0.055f, 0.065f, 0.055f, new ColorRGBA(1.0f, 0.55f, 0.05f, 1f), "torchR_flame");
        flameR.setLocalTranslation(0.28f, 0.80f, 0.47f);
        node.attachChild(flameR);
    }

    private void attachFarm(Node node, Farm farm) {
        // Barn-like structure
        Geometry barn = box(0.6f, 0.35f, 0.5f, new ColorRGBA(0.72f, 0.48f, 0.22f, 1f), "barn");
        barn.setLocalTranslation(0, 0.35f, 0);
        node.attachChild(barn);

        // Roof
        Geometry roof = box(0.65f, 0.14f, 0.55f, new ColorRGBA(0.60f, 0.38f, 0.16f, 1f), "roof");
        roof.setLocalTranslation(0, 0.84f, 0);
        node.attachChild(roof);

        // Soil field (always visible as bare soil base)
        Geometry field = box(0.9f, 0.03f, 0.9f, new ColorRGBA(0.38f, 0.24f, 0.10f, 1f), "field");
        field.setLocalTranslation(0, 0.03f, 1.0f);
        node.attachChild(field);

        // 3×3 grid of crop stalks on the field.
        // Use Y-scaling so we never call setMesh() each frame (avoids bounds issues).
        float MAX_H = 0.28f; // half-height at full growth (taller stalks)
        float GROUND_Y = 0.07f; // base position above soil
        float[] cropOffX = {-0.55f, 0f, 0.55f, -0.55f, 0f, 0.55f, -0.55f, 0f, 0.55f};
        float[] cropOffZ = { 0.30f, 0.30f, 0.30f, 1.00f, 1.00f, 1.00f, 1.70f, 1.70f, 1.70f};
        int n = cropOffX.length;

        Geometry[] stalks = new Geometry[n];
        Material[] stalkMats = new Material[n];

        // Field soil material — colour changes with crop state
        Material fieldMat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        fieldMat.setColor("Color", new ColorRGBA(0.38f, 0.24f, 0.10f, 1f)); // bare brown
        field.setMaterial(fieldMat);

        for (int i = 0; i < n; i++) {
            Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
            mat.setColor("Color", new ColorRGBA(0.20f, 0.60f, 0.15f, 1f));
            Geometry stalk = new Geometry("crop_" + i, new Box(0.07f, MAX_H, 0.07f));
            stalk.setMaterial(mat);
            stalk.setLocalTranslation(cropOffX[i], GROUND_Y + MAX_H, cropOffZ[i]);
            stalk.setCullHint(com.jme3.scene.Spatial.CullHint.Always);
            node.attachChild(stalk);
            stalks[i] = stalk;
            stalkMats[i] = mat;
        }

        // Wire dynamic crop updater
        farm.setCropProgressUpdater(progress -> {
            if (progress < 0f) {
                // EMPTY — bare brown soil, no stalks
                for (Geometry s : stalks) s.setCullHint(com.jme3.scene.Spatial.CullHint.Always);
                fieldMat.setColor("Color", new ColorRGBA(0.38f, 0.24f, 0.10f, 1f));
            } else {
                float p = Math.min(progress, 1f); // 2f (READY) clamped to 1
                float scaleY = 0.15f + p * 0.85f; // 15% → 100% (always somewhat visible)
                ColorRGBA stalkColor;
                if (p < 0.5f) {
                    float t = p / 0.5f;
                    stalkColor = new ColorRGBA(0.15f + t * 0.15f, 0.55f + t * 0.10f, 0.10f, 1f);
                } else {
                    float t = (p - 0.5f) / 0.5f;
                    stalkColor = new ColorRGBA(0.30f + t * 0.55f, 0.65f + t * 0.10f, 0.10f - t * 0.05f, 1f);
                }
                // Field soil also transitions: brown → dark green → golden
                ColorRGBA fieldColor;
                if (p < 0.5f) {
                    float t = p / 0.5f;
                    fieldColor = new ColorRGBA(0.25f + t * 0.05f, 0.18f + t * 0.22f, 0.06f + t * 0.04f, 1f);
                } else {
                    float t = (p - 0.5f) / 0.5f;
                    fieldColor = new ColorRGBA(0.30f + t * 0.40f, 0.40f - t * 0.10f, 0.10f - t * 0.04f, 1f);
                }
                fieldMat.setColor("Color", fieldColor);
                for (int i = 0; i < n; i++) {
                    stalks[i].setLocalScale(1f, scaleY, 1f);
                    stalks[i].setLocalTranslation(cropOffX[i], GROUND_Y + scaleY * MAX_H, cropOffZ[i]);
                    stalkMats[i].setColor("Color", stalkColor);
                    stalks[i].setCullHint(com.jme3.scene.Spatial.CullHint.Dynamic);
                }
            }
        });

        // ── Wheat / food storage pile beside the barn ─────────────────────────
        // Fixed max-height box, scaled Y based on global food level (0–1)
        float PILE_MAX_H = 0.22f;
        float PILE_BASE_Y = 0.03f;
        Material pileMat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        pileMat.setColor("Color", new ColorRGBA(0.82f, 0.68f, 0.22f, 1f)); // golden wheat
        Geometry foodPile = new Geometry("foodPile", new Box(0.30f, PILE_MAX_H, 0.28f));
        foodPile.setMaterial(pileMat);
        foodPile.setLocalTranslation(-0.92f, PILE_BASE_Y + PILE_MAX_H, 0.15f);
        foodPile.setLocalScale(1f, 0.01f, 1f); // start nearly flat
        node.attachChild(foodPile);

        farm.setFoodPileUpdater(fill -> {
            float f = Math.max(0.01f, fill);
            foodPile.setLocalScale(1f, f, 1f);
            foodPile.setLocalTranslation(-0.92f, PILE_BASE_Y + f * PILE_MAX_H, 0.15f);
        });
    }

    private void attachStonecutterHut(Node node) {
        // Stone hut
        Geometry hut = box(0.4f, 0.38f, 0.4f, new ColorRGBA(0.65f, 0.65f, 0.65f, 1f), "hut");
        hut.setLocalTranslation(0, 0.38f, 0);
        node.attachChild(hut);

        // Flat stone roof
        Geometry roof = box(0.48f, 0.10f, 0.48f, new ColorRGBA(0.50f, 0.50f, 0.50f, 1f), "roof");
        roof.setLocalTranslation(0, 0.86f, 0);
        node.attachChild(roof);

        // Stone pile decoration
        Geometry pile = box(0.2f, 0.15f, 0.2f, new ColorRGBA(0.70f, 0.70f, 0.70f, 1f), "pile");
        pile.setLocalTranslation(0.6f, 0.15f, 0.3f);
        node.attachChild(pile);
    }

    private void attachCarpenterWorkshop(Node node, CarpenterWorkshop cw) {
        // Workshop body — warm pine wood colour
        Geometry body = box(0.45f, 0.40f, 0.45f, new ColorRGBA(0.65f, 0.42f, 0.18f, 1f), "body");
        body.setLocalTranslation(0, 0.40f, 0);
        node.attachChild(body);

        // Peaked roof — dark brown
        Geometry roof = box(0.52f, 0.16f, 0.52f, new ColorRGBA(0.40f, 0.24f, 0.08f, 1f), "roof");
        roof.setLocalTranslation(0, 0.96f, 0);
        node.attachChild(roof);

        // Axe handle leaning against workshop
        Geometry handle = box(0.04f, 0.28f, 0.04f, new ColorRGBA(0.50f, 0.32f, 0.10f, 1f), "handle");
        handle.setLocalTranslation(0.52f, 0.38f, 0.25f);
        node.attachChild(handle);

        // ── Dynamic wood log pile ─────────────────────────────────────────────
        // Scaled Y to show how full the global wood storage is (wood / 100)
        float LOG_MAX_H = 0.28f; // half-height at full pile
        float LOG_BASE_Y = 0.03f;
        Material logMat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        logMat.setColor("Color", new ColorRGBA(0.55f, 0.35f, 0.14f, 1f));
        Geometry woodPile = new Geometry("woodPile", new Box(0.26f, LOG_MAX_H, 0.20f));
        woodPile.setMaterial(logMat);
        woodPile.setLocalTranslation(0.78f, LOG_BASE_Y + LOG_MAX_H, 0.20f);
        woodPile.setLocalScale(1f, 0.01f, 1f); // start nearly flat
        node.attachChild(woodPile);

        // Dark end-grain lines to look like stacked logs
        Geometry grain = box(0.26f, 0.01f, 0.01f, new ColorRGBA(0.38f, 0.22f, 0.08f, 1f), "grain");
        grain.setLocalTranslation(0.78f, LOG_BASE_Y + 0.02f, 0.20f);
        node.attachChild(grain);

        cw.setWoodPileUpdater(fill -> {
            float f = Math.max(0.01f, fill);
            woodPile.setLocalScale(1f, f, 1f);
            woodPile.setLocalTranslation(0.78f, LOG_BASE_Y + f * LOG_MAX_H, 0.20f);
            // Raise the grain line with the pile top
            grain.setLocalTranslation(0.78f, LOG_BASE_Y + f * LOG_MAX_H * 2f - 0.02f, 0.20f);
        });
    }

    private void attachHunterHut(Node node) {
        // Rustic forest hut — dark green with rough stone
        Geometry hut = box(0.38f, 0.36f, 0.42f, new ColorRGBA(0.32f, 0.45f, 0.20f, 1f), "hut");
        hut.setLocalTranslation(0, 0.36f, 0);
        node.attachChild(hut);

        // Low thatched roof — darker green
        Geometry roof = box(0.46f, 0.14f, 0.50f, new ColorRGBA(0.22f, 0.30f, 0.10f, 1f), "roof");
        roof.setLocalTranslation(0, 0.82f, 0);
        node.attachChild(roof);

        // Antler trophy above door (two small sticks)
        Geometry antlerL = box(0.02f, 0.12f, 0.02f, new ColorRGBA(0.70f, 0.58f, 0.32f, 1f), "antlerL");
        antlerL.setLocalTranslation(-0.10f, 0.76f, 0.43f);
        node.attachChild(antlerL);
        Geometry antlerR = box(0.02f, 0.12f, 0.02f, new ColorRGBA(0.70f, 0.58f, 0.32f, 1f), "antlerR");
        antlerR.setLocalTranslation(0.10f, 0.76f, 0.43f);
        node.attachChild(antlerR);

        // Quiver of arrows beside door
        Geometry quiver = box(0.05f, 0.22f, 0.05f, new ColorRGBA(0.48f, 0.30f, 0.10f, 1f), "quiver");
        quiver.setLocalTranslation(0.46f, 0.30f, 0.25f);
        node.attachChild(quiver);
    }

    private void attachPaddock(Node node) {
        // Dirt floor
        Geometry floor = box(0.90f, 0.04f, 0.90f, new ColorRGBA(0.52f, 0.35f, 0.18f, 1f), "floor");
        floor.setLocalTranslation(0, 0.04f, 0);
        node.attachChild(floor);

        // Fence posts and rails (4 sides)
        ColorRGBA postCol = new ColorRGBA(0.58f, 0.40f, 0.18f, 1f);
        ColorRGBA railCol = new ColorRGBA(0.65f, 0.48f, 0.22f, 1f);

        // Posts at corners
        float[] px = {-0.85f, 0.85f, -0.85f, 0.85f};
        float[] pz = {-0.85f, -0.85f, 0.85f, 0.85f};
        for (int i = 0; i < 4; i++) {
            Geometry post = box(0.04f, 0.22f, 0.04f, postCol, "post_" + i);
            post.setLocalTranslation(px[i], 0.26f, pz[i]);
            node.attachChild(post);
        }

        // Rails: front, back, left, right
        Geometry railFront = box(0.90f, 0.03f, 0.03f, railCol, "railF");
        railFront.setLocalTranslation(0, 0.38f, 0.86f);
        node.attachChild(railFront);
        Geometry railBack = box(0.90f, 0.03f, 0.03f, railCol, "railB");
        railBack.setLocalTranslation(0, 0.38f, -0.86f);
        node.attachChild(railBack);
        Geometry railLeft = box(0.03f, 0.03f, 0.86f, railCol, "railL");
        railLeft.setLocalTranslation(-0.86f, 0.38f, 0);
        node.attachChild(railLeft);
        Geometry railRight = box(0.03f, 0.03f, 0.86f, railCol, "railR");
        railRight.setLocalTranslation(0.86f, 0.38f, 0);
        node.attachChild(railRight);

        // Small barn in corner
        Geometry barn = box(0.28f, 0.30f, 0.28f, new ColorRGBA(0.65f, 0.40f, 0.18f, 1f), "barn");
        barn.setLocalTranslation(-0.62f, 0.34f, -0.62f);
        node.attachChild(barn);
    }

    private void attachFireplace(Node node, Fireplace fp) {
        ColorRGBA stoneCol = new ColorRGBA(0.55f, 0.52f, 0.48f, 1f);
        ColorRGBA logCol   = new ColorRGBA(0.32f, 0.18f, 0.06f, 1f);

        // Stone ring — 4 stones around the pit
        float[] sx = { 0.38f, -0.38f,  0.00f,  0.00f};
        float[] sz = { 0.00f,  0.00f,  0.38f, -0.38f};
        for (int i = 0; i < 4; i++) {
            Geometry stone = box(0.10f, 0.08f, 0.10f, stoneCol, "stone_" + i);
            stone.setLocalTranslation(sx[i], 0.08f, sz[i]);
            node.attachChild(stone);
        }

        // Two crossed logs
        Geometry logA = box(0.28f, 0.05f, 0.05f, logCol, "logA");
        logA.setLocalTranslation(0f, 0.05f, 0f);
        logA.rotate(0f, 0.45f, 0f);
        node.attachChild(logA);
        Geometry logB = box(0.28f, 0.05f, 0.05f, logCol, "logB");
        logB.setLocalTranslation(0f, 0.05f, 0f);
        logB.rotate(0f, -0.45f, 0f);
        node.attachChild(logB);

        // Ember bed — small glowing box sitting under the flames
        Geometry ember = box(0.14f, 0.025f, 0.14f,
                new ColorRGBA(0.15f, 0.06f, 0.01f, 1f), "ember");
        ember.setLocalTranslation(0f, 0.04f, 0f);
        Material emberMat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        emberMat.setColor("Color", new ColorRGBA(0.15f, 0.06f, 0.01f, 1f));
        ember.setMaterial(emberMat);
        node.attachChild(ember);

        // Visible solid flame body — same technique as house torch flames.
        // Bright orange box (luma ≤ 0.65, safe for LightRays threshold).
        // Hidden when unlit; flickered in updateFireLights() when active.
        Material flameBoxMat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        flameBoxMat.setColor("Color", new ColorRGBA(1.0f, 0.52f, 0.04f, 1f));
        Geometry flameBox = new Geometry("fireFlame", new com.jme3.scene.shape.Box(0.10f, 0.12f, 0.10f));
        flameBox.setMaterial(flameBoxMat);
        flameBox.setLocalTranslation(0f, 0.26f, 0f);
        flameBox.setCullHint(Spatial.CullHint.Always); // hidden until lit
        node.attachChild(flameBox);
        fireFlameBoxes.put(fp, flameBox);
        fireFlameBoxMats.put(fp, flameBoxMat);

        // Food indicator cube (hidden until food is cooking/ready)
        Geometry foodCube = box(0.07f, 0.07f, 0.07f,
                new ColorRGBA(0.85f, 0.65f, 0.20f, 1f), "food");
        foodCube.setLocalTranslation(0f, 0.44f, 0f);
        foodCube.setCullHint(Spatial.CullHint.Always);
        node.attachChild(foodCube);

        // Seating stones — 3 small flat stones around the fire
        float[] seatX = { 0.65f, -0.65f,  0.0f};
        float[] seatZ = {  0.0f,   0.0f, -0.65f};
        for (int i = 0; i < 3; i++) {
            Geometry seat = box(0.12f, 0.06f, 0.12f, stoneCol, "seat_" + i);
            seat.setLocalTranslation(seatX[i], 0.06f, seatZ[i]);
            node.attachChild(seat);
        }

        // ── Flame particle emitter ────────────────────────────────────────────
        Material flameMat = new Material(assetManager, "Common/MatDefs/Misc/Particle.j3md");
        flameMat.setTexture("Texture",
                assetManager.loadTexture("Common/Textures/dot.png"));
        flameMat.getAdditionalRenderState().setDepthWrite(false);
        // Alpha (not Additive) so stacked particles don't sum past the LightRaysFilter
        // luminance threshold (0.70) and accidentally create god-ray artefacts.
        flameMat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);

        ParticleEmitter flames = new ParticleEmitter("flames", ParticleMesh.Type.Triangle, 80);
        flames.setMaterial(flameMat);
        // Alpha 0.60 → luma ≈ 0.49 per particle layer, safely below the 0.70 threshold.
        flames.setStartColor(new ColorRGBA(1.0f, 0.80f, 0.18f, 0.60f)); // warm yellow
        flames.setEndColor(  new ColorRGBA(0.90f, 0.20f, 0.0f,  0.0f));  // red → transparent
        flames.setStartSize(0.22f);
        flames.setEndSize(0.04f);
        flames.setGravity(0f, -0.5f, 0f);   // slight upward pull (negative = up in jME particles)
        flames.setLowLife(0.45f);
        flames.setHighLife(1.10f);
        flames.getParticleInfluencer().setInitialVelocity(new Vector3f(0f, 1.1f, 0f));
        flames.getParticleInfluencer().setVelocityVariation(0.65f);
        flames.setShape(new EmitterSphereShape(Vector3f.ZERO, 0.10f));
        flames.setShadowMode(RenderQueue.ShadowMode.Off);
        flames.setParticlesPerSec(0); // off until lit
        flames.setLocalTranslation(0f, 0.14f, 0f);
        node.attachChild(flames);

        // Smoke emitter (above the flames, subtle grey wisps)
        Material smokeMat = new Material(assetManager, "Common/MatDefs/Misc/Particle.j3md");
        smokeMat.setTexture("Texture",
                assetManager.loadTexture("Common/Textures/dot.png"));
        smokeMat.getAdditionalRenderState().setDepthWrite(false);
        smokeMat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);

        ParticleEmitter smoke = new ParticleEmitter("smoke", ParticleMesh.Type.Triangle, 30);
        smoke.setMaterial(smokeMat);
        smoke.setStartColor(new ColorRGBA(0.3f, 0.3f, 0.3f, 0.18f));
        smoke.setEndColor(  new ColorRGBA(0.5f, 0.5f, 0.5f, 0.0f));
        smoke.setStartSize(0.12f);
        smoke.setEndSize(0.40f);
        smoke.setGravity(0f, -0.2f, 0f);
        smoke.setLowLife(1.2f);
        smoke.setHighLife(2.5f);
        smoke.getParticleInfluencer().setInitialVelocity(new Vector3f(0f, 0.5f, 0f));
        smoke.getParticleInfluencer().setVelocityVariation(0.45f);
        smoke.setShape(new EmitterSphereShape(Vector3f.ZERO, 0.05f));
        smoke.setShadowMode(RenderQueue.ShadowMode.Off);
        smoke.setParticlesPerSec(0);
        smoke.setLocalTranslation(0f, 0.55f, 0f);
        node.attachChild(smoke);

        // ── Point light ───────────────────────────────────────────────────────
        float wx  = fp.getTileX() - mapSize / 2f;
        float wz  = fp.getTileZ() - mapSize / 2f;
        float wy  = terrainRenderer.getHeightAt(wx, wz);
        PointLight fireLight = new PointLight();
        fireLight.setColor(new ColorRGBA(1.0f, 0.58f, 0.12f, 1.0f));
        fireLight.setPosition(new Vector3f(wx, wy + 0.5f, wz));
        fireLight.setRadius(0f); // off until lit
        sceneNode.addLight(fireLight);
        fireLights.put(fp, fireLight);
        fireBaseRadius.put(fp, 0f);

        // ── Warm glow halo ────────────────────────────────────────────────────
        // All game geometry uses Unshaded.j3md, which ignores PointLight entirely.
        // To fake a visible warm glow we overlay a large semi-transparent sphere
        // using Unshaded.j3md with BlendMode.Alpha.  Alpha is driven from the
        // state callback below and flickered each frame in updateFireLights().
        Material glowMat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        glowMat.setColor("Color", new ColorRGBA(1.0f, 0.55f, 0.15f, 0f)); // alpha=0 until lit
        glowMat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
        glowMat.getAdditionalRenderState().setDepthWrite(false);
        glowMat.getAdditionalRenderState().setFaceCullMode(RenderState.FaceCullMode.Front); // back-face only so interior stays clear
        Geometry glowSphere = new Geometry("fireGlow", new Sphere(8, 8, 2.8f));
        glowSphere.setMaterial(glowMat);
        glowSphere.setLocalTranslation(0f, 0.6f, 0f);
        glowSphere.setQueueBucket(RenderQueue.Bucket.Transparent);
        glowSphere.setShadowMode(RenderQueue.ShadowMode.Off);
        node.attachChild(glowSphere);
        fireGlowMats.put(fp, glowMat);
        fireGlowBase.put(fp, 0f);

        // ── State callback ────────────────────────────────────────────────────
        fp.setOnStateChanged(state -> {
            switch (state) {
                case UNLIT -> {
                    flames.setParticlesPerSec(0);
                    smoke.setParticlesPerSec(0);
                    emberMat.setColor("Color", new ColorRGBA(0.15f, 0.06f, 0.01f, 1f));
                    fireLight.setRadius(0f);
                    fireBaseRadius.put(fp, 0f);
                    fireGlowBase.put(fp, 0f);
                    glowMat.setColor("Color", new ColorRGBA(1.0f, 0.55f, 0.15f, 0f));
                    flameBox.setCullHint(Spatial.CullHint.Always);
                    foodCube.setCullHint(Spatial.CullHint.Always);
                }
                case LIGHTING -> {
                    flames.setParticlesPerSec(6);
                    smoke.setParticlesPerSec(2);
                    emberMat.setColor("Color", new ColorRGBA(0.70f, 0.28f, 0.04f, 1f));
                    fireLight.setRadius(3.5f);
                    fireBaseRadius.put(fp, 3.5f);
                    fireGlowBase.put(fp, 0.04f);
                    glowMat.setColor("Color", new ColorRGBA(1.0f, 0.55f, 0.15f, 0.04f));
                    flameBox.setCullHint(Spatial.CullHint.Dynamic);
                    flameBoxMat.setColor("Color", new ColorRGBA(1.0f, 0.40f, 0.04f, 1f));
                    foodCube.setCullHint(Spatial.CullHint.Always);
                }
                case LIT -> {
                    flames.setParticlesPerSec(16);
                    smoke.setParticlesPerSec(4);
                    emberMat.setColor("Color", new ColorRGBA(0.85f, 0.38f, 0.04f, 1f));
                    fireLight.setRadius(6.5f);
                    fireBaseRadius.put(fp, 6.5f);
                    fireGlowBase.put(fp, 0.055f);
                    glowMat.setColor("Color", new ColorRGBA(1.0f, 0.55f, 0.15f, 0.055f));
                    flameBox.setCullHint(Spatial.CullHint.Dynamic);
                    flameBoxMat.setColor("Color", new ColorRGBA(1.0f, 0.52f, 0.04f, 1f));
                    foodCube.setCullHint(Spatial.CullHint.Always);
                }
                case COOKING -> {
                    flames.setParticlesPerSec(22);
                    smoke.setParticlesPerSec(6);
                    emberMat.setColor("Color", new ColorRGBA(0.85f, 0.45f, 0.05f, 1f));
                    fireLight.setRadius(7.5f);
                    fireBaseRadius.put(fp, 7.5f);
                    fireGlowBase.put(fp, 0.07f);
                    glowMat.setColor("Color", new ColorRGBA(1.0f, 0.55f, 0.15f, 0.07f));
                    flameBox.setCullHint(Spatial.CullHint.Dynamic);
                    flameBoxMat.setColor("Color", new ColorRGBA(1.0f, 0.58f, 0.04f, 1f));
                    foodCube.setCullHint(Spatial.CullHint.Dynamic);
                }
                case FOOD_READY -> {
                    flames.setParticlesPerSec(26);
                    smoke.setParticlesPerSec(7);
                    emberMat.setColor("Color", new ColorRGBA(0.85f, 0.52f, 0.06f, 1f));
                    fireLight.setRadius(8.5f);
                    fireBaseRadius.put(fp, 8.5f);
                    fireGlowBase.put(fp, 0.08f);
                    glowMat.setColor("Color", new ColorRGBA(1.0f, 0.55f, 0.15f, 0.08f));
                    flameBox.setCullHint(Spatial.CullHint.Dynamic);
                    flameBoxMat.setColor("Color", new ColorRGBA(1.0f, 0.65f, 0.04f, 1f));
                    foodCube.setCullHint(Spatial.CullHint.Dynamic);
                }
            }
        });
    }

    private void attachFisherHut(Node node) {
        // Main hut body — blue-grey weathered wood
        Geometry hut = box(0.36f, 0.36f, 0.40f, new ColorRGBA(0.20f, 0.45f, 0.55f, 1f), "hut");
        hut.setLocalTranslation(0, 0.36f, 0);
        node.attachChild(hut);

        // Roof — darker teal
        Geometry roof = box(0.44f, 0.14f, 0.48f, new ColorRGBA(0.12f, 0.28f, 0.38f, 1f), "roof");
        roof.setLocalTranslation(0, 0.86f, 0);
        node.attachChild(roof);

        // Dock/pier platform extending toward +Z (toward water)
        Geometry dock = box(0.30f, 0.05f, 0.35f, new ColorRGBA(0.45f, 0.32f, 0.14f, 1f), "dock");
        dock.setLocalTranslation(0, 0.05f, 0.85f);
        node.attachChild(dock);

        // Dock support post left
        Geometry postL = box(0.04f, 0.18f, 0.04f, new ColorRGBA(0.35f, 0.22f, 0.08f, 1f), "dockPostL");
        postL.setLocalTranslation(-0.22f, 0.18f, 1.12f);
        node.attachChild(postL);

        // Dock support post right
        Geometry postR = box(0.04f, 0.18f, 0.04f, new ColorRGBA(0.35f, 0.22f, 0.08f, 1f), "dockPostR");
        postR.setLocalTranslation(0.22f, 0.18f, 1.12f);
        node.attachChild(postR);

        // Fishing rod leaning against hut
        Geometry rod = box(0.018f, 0.30f, 0.018f, new ColorRGBA(0.40f, 0.25f, 0.08f, 1f), "rod");
        rod.setLocalTranslation(0.40f, 0.46f, 0.25f);
        node.attachChild(rod);

        // Bucket (for fish)
        Geometry bucket = box(0.08f, 0.08f, 0.08f, new ColorRGBA(0.62f, 0.58f, 0.45f, 1f), "bucket");
        bucket.setLocalTranslation(-0.42f, 0.18f, 0.22f);
        node.attachChild(bucket);
    }

    // ── Ghost preview ─────────────────────────────────────────────────────────

    /**
     * Creates (or replaces) a semi-transparent ghost silhouette for the given
     * building type. Call once when the player selects a build tool.
     */
    public void showGhost(BuildingType type) {
        hideGhost();

        ghostMat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        ghostMat.setColor("Color", GHOST_VALID.clone());
        ghostMat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);

        ghostNode = new Node("buildGhost");
        ghostNode.setShadowMode(RenderQueue.ShadowMode.Off);
        attachGhostFor(type, ghostNode);
        ghostNode.setCullHint(Spatial.CullHint.Always); // hidden until first terrain hit
        sceneNode.attachChild(ghostNode);
    }

    /**
     * Moves the ghost to the given world position and tints it green/red based
     * on whether placement is valid. Call every frame while placing.
     */
    public void updateGhost(float wx, float wy, float wz, boolean valid) {
        if (ghostNode == null) return;
        ghostNode.setLocalTranslation(wx, wy, wz);
        ghostNode.setCullHint(Spatial.CullHint.Dynamic);
        ghostMat.setColor("Color", valid ? GHOST_VALID.clone() : GHOST_INVALID.clone());
    }

    /** Removes the ghost from the scene. Call when placement is cancelled or completed. */
    public void hideGhost() {
        if (ghostNode != null) {
            ghostNode.removeFromParent();
            ghostNode = null;
            ghostMat = null;
        }
    }

    /**
     * Simplified transparent silhouette matching the real building geometry.
     * All boxes share {@code ghostMat} so a single colour change affects all.
     */
    private void attachGhostFor(BuildingType type, Node node) {
        switch (type) {
            case HOUSE -> {
                ghostBox(node,  0f, 0.45f,  0f, 0.45f, 0.45f, 0.45f); // walls
                ghostBox(node,  0f, 1.08f,  0f, 0.55f, 0.18f, 0.55f); // roof
                ghostBox(node,  0f, 0.22f, 0.47f, 0.12f, 0.22f, 0.02f); // door
            }
            case FARM -> {
                ghostBox(node,  0f, 0.35f,  0f, 0.60f, 0.35f, 0.50f); // barn
                ghostBox(node,  0f, 0.84f,  0f, 0.65f, 0.14f, 0.55f); // roof
                ghostBox(node,  0f, 0.03f, 1.0f, 0.90f, 0.03f, 0.90f); // field
            }
            case STONECUTTER_HUT -> {
                ghostBox(node,  0f, 0.38f,  0f, 0.40f, 0.38f, 0.40f); // hut
                ghostBox(node,  0f, 0.86f,  0f, 0.48f, 0.10f, 0.48f); // roof
                ghostBox(node, 0.6f, 0.15f, 0.3f, 0.20f, 0.15f, 0.20f); // stone pile
            }
            case CARPENTER_WORKSHOP -> {
                ghostBox(node,  0f, 0.40f,  0f, 0.45f, 0.40f, 0.45f); // body
                ghostBox(node,  0f, 0.96f,  0f, 0.52f, 0.16f, 0.52f); // roof
                ghostBox(node, 0.52f, 0.38f, 0.25f, 0.04f, 0.28f, 0.04f); // axe handle
            }
            case HUNTER_HUT -> {
                ghostBox(node,  0f, 0.36f,  0f, 0.38f, 0.36f, 0.42f); // hut
                ghostBox(node,  0f, 0.82f,  0f, 0.46f, 0.14f, 0.50f); // roof
            }
            case PADDOCK -> {
                ghostBox(node,  0f, 0.06f,  0f, 0.90f, 0.06f, 0.90f); // floor
                ghostBox(node,  0f, 0.28f,  0.9f, 0.90f, 0.04f, 0.04f); // fence front
                ghostBox(node,  0f, 0.28f, -0.9f, 0.90f, 0.04f, 0.04f); // fence back
            }
            case FIREPLACE -> {
                ghostBox(node,  0.38f, 0.08f,  0.00f, 0.10f, 0.08f, 0.10f); // stone E
                ghostBox(node, -0.38f, 0.08f,  0.00f, 0.10f, 0.08f, 0.10f); // stone W
                ghostBox(node,  0.00f, 0.08f,  0.38f, 0.10f, 0.08f, 0.10f); // stone N
                ghostBox(node,  0.00f, 0.08f, -0.38f, 0.10f, 0.08f, 0.10f); // stone S
                ghostBox(node,  0.00f, 0.10f,  0.00f, 0.28f, 0.05f, 0.05f); // log
            }
            case FISHER_HUT -> {
                ghostBox(node,  0f, 0.36f,  0f, 0.36f, 0.36f, 0.40f); // hut body
                ghostBox(node,  0f, 0.82f,  0f, 0.44f, 0.14f, 0.48f); // roof
                ghostBox(node,  0f, 0.06f, 0.85f, 0.30f, 0.06f, 0.35f); // dock platform
            }
        }
    }

    private void ghostBox(Node node, float x, float y, float z,
                          float hx, float hy, float hz) {
        Geometry g = new Geometry("ghost", new Box(hx, hy, hz));
        g.setLocalTranslation(x, y, z);
        g.setMaterial(ghostMat);
        g.setQueueBucket(RenderQueue.Bucket.Transparent);
        g.setShadowMode(RenderQueue.ShadowMode.Off);
        node.attachChild(g);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private Geometry box(float hx, float hy, float hz, ColorRGBA color, String name) {
        Box mesh = new Box(hx, hy, hz);
        Geometry geo = new Geometry(name, mesh);
        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        mat.setColor("Color", color);
        geo.setMaterial(mat);
        return geo;
    }

    // ── Construction burst ────────────────────────────────────────────────────

    /**
     * Spawns a one-shot particle burst at the building's position to celebrate
     * construction completion. Gold star-like sparks shoot upward and fade out.
     * The emitter removes itself from the scene after the particles die.
     */
    private void spawnConstructionBurst(Node buildingNode) {
        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Particle.j3md");
        mat.setTexture("Texture", assetManager.loadTexture("Common/Textures/dot.png"));
        mat.getAdditionalRenderState().setDepthWrite(false);

        ParticleEmitter emitter = new ParticleEmitter("constructBurst", ParticleMesh.Type.Triangle, 40);
        emitter.setMaterial(mat);
        emitter.setStartColor(new ColorRGBA(1.0f, 0.88f, 0.20f, 1.0f));  // bright gold
        emitter.setEndColor(  new ColorRGBA(1.0f, 0.50f, 0.05f, 0.0f));  // orange, fully transparent
        emitter.setStartSize(0.18f);
        emitter.setEndSize(0.04f);
        emitter.setGravity(0f, 4f, 0f);
        emitter.setLowLife(0.6f);
        emitter.setHighLife(1.1f);
        emitter.getParticleInfluencer().setInitialVelocity(new Vector3f(0f, 5f, 0f));
        emitter.getParticleInfluencer().setVelocityVariation(1.0f);
        emitter.setShape(new EmitterSphereShape(Vector3f.ZERO, 0.4f));
        emitter.setNumParticles(40);
        emitter.setParticlesPerSec(0);   // no continuous emission
        emitter.setLocalTranslation(0f, 1.0f, 0f); // slightly above ground

        buildingNode.attachChild(emitter);
        emitter.emitAllParticles();      // fire the burst immediately

        // Detach the emitter after all particles have had time to die
        new java.util.Timer(true).schedule(new java.util.TimerTask() {
            @Override public void run() {
                emitter.removeFromParent();
            }
        }, 1500);
    }
}
