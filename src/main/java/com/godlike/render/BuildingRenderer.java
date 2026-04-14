package com.godlike.render;

import com.godlike.buildings.Building;
import com.godlike.buildings.BuildingType;
import com.godlike.buildings.CarpenterWorkshop;
import com.godlike.buildings.Farm;
import com.godlike.world.WorldMap;
import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Box;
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
            });
        }
    }

    /** Removes a building's 3D node from the scene. */
    public void detach(Building b) {
        if (b.getSceneNode() != null) {
            b.getSceneNode().removeFromParent();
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
}
