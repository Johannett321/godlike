package com.godlike.render;

import com.godlike.world.TileType;
import com.godlike.world.WorldMap;
import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.FastMath;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Box;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Renders underwater sea life: kelp/seaweed on SHALLOW_WATER tiles,
 * coral formations in colour variants, and animated fish swimming
 * in slow circles across water tiles.
 *
 * All geometry is placed at seabed level (terrain height at that tile,
 * which is below WATER_LEVEL). Fish are updated every frame.
 */
public class SeaLifeRenderer {

    private static final ColorRGBA KELP_COLOR   = new ColorRGBA(0.10f, 0.45f, 0.25f, 1f);

    private static final ColorRGBA[] CORAL_COLORS = {
        new ColorRGBA(0.85f, 0.45f, 0.15f, 1f), // orange
        new ColorRGBA(0.90f, 0.40f, 0.55f, 1f), // pink
        new ColorRGBA(0.55f, 0.25f, 0.75f, 1f), // purple
    };

    private static final ColorRGBA[] FISH_COLORS = {
        new ColorRGBA(0.75f, 0.78f, 0.80f, 1f), // silver
        new ColorRGBA(0.40f, 0.55f, 0.80f, 1f), // blue
        new ColorRGBA(0.85f, 0.50f, 0.20f, 1f), // orange
    };

    private static final int   TOTAL_FISH = 40;
    private static final float FISH_BODY_HX = 0.08f, FISH_BODY_HY = 0.025f, FISH_BODY_HZ = 0.04f;
    private static final float TAIL_HX = 0.03f, TAIL_HY = 0.020f, TAIL_HZ = 0.025f;

    private final AssetManager assetManager;
    private final Node parentNode;
    private final TerrainRenderer terrainRenderer;
    private final WorldMap world;

    /** Root node for all static underwater geometry (kelp, coral). */
    private Node staticNode;

    /** Per-fish data: [centerWorldX, centerWorldZ, radius, angle, speed, depthY, nodeIndex] */
    private final List<float[]> fishData = new ArrayList<>();
    /** Scene node per fish (body + tail). */
    private final List<Node> fishNodes = new ArrayList<>();

    public SeaLifeRenderer(AssetManager assetManager, Node parentNode,
                           TerrainRenderer terrainRenderer, WorldMap world) {
        this.assetManager    = assetManager;
        this.parentNode      = parentNode;
        this.terrainRenderer = terrainRenderer;
        this.world           = world;
    }

    // ── Public API ─────────────────────────────────────────────────────────────

    /** Build initial sea life geometry. Call once after terrain is built. */
    public void build() {
        if (staticNode != null) staticNode.removeFromParent();
        staticNode = new Node("seaLife");
        parentNode.attachChild(staticNode);
        fishData.clear();
        removeFishNodes();

        Random rng = new Random(55443L);
        int size = world.getSize();
        int half = size / 2;

        // Collect water tiles for fish spawning
        List<int[]> waterTiles = new ArrayList<>();

        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                var tile = world.getTile(x, z);
                if (tile == null) { consumeRng(rng, 5); continue; }

                if (tile.type == TileType.SHALLOW_WATER) {
                    waterTiles.add(new int[]{x, z});
                    float decision = rng.nextFloat(); // 1st RNG per tile

                    float worldX = x - half;
                    float worldZ = z - half;
                    float groundY = terrainRenderer.getHeightAt(worldX, worldZ);

                    if (decision < 0.08f) {
                        // Kelp/seaweed
                        int count = 2 + rng.nextInt(2); // 2 or 3
                        for (int k = 0; k < count; k++) {
                            float ox = (rng.nextFloat() - 0.5f) * 0.6f;
                            float oz = (rng.nextFloat() - 0.5f) * 0.6f;
                            float height = 0.10f + rng.nextFloat() * 0.10f;
                            float lean   = (rng.nextFloat() - 0.5f) * 0.12f;
                            Geometry blade = box(0.02f, height, 0.02f, KELP_COLOR, "kelp");
                            blade.setLocalTranslation(worldX + ox + lean, groundY + height, worldZ + oz);
                            staticNode.attachChild(blade);
                        }
                        consumeRng(rng, 5 - count * 2); // keep consumption constant at ~10 calls
                    } else if (decision < 0.12f) {
                        // Coral
                        int colorIdx = rng.nextInt(CORAL_COLORS.length);
                        ColorRGBA coralColor = CORAL_COLORS[colorIdx];
                        float baseHX = 0.04f + rng.nextFloat() * 0.04f;
                        float baseHY = 0.05f + rng.nextFloat() * 0.04f;
                        // Base box
                        Geometry base = box(baseHX, baseHY, baseHX, coralColor, "coral_base");
                        base.setLocalTranslation(worldX, groundY + baseHY, worldZ);
                        staticNode.attachChild(base);
                        // 2-3 branch tips
                        int branches = 2 + rng.nextInt(2);
                        for (int b2 = 0; b2 < branches; b2++) {
                            float bx = (rng.nextFloat() - 0.5f) * 0.14f;
                            float bz = (rng.nextFloat() - 0.5f) * 0.14f;
                            float brH = 0.03f + rng.nextFloat() * 0.04f;
                            Geometry branch = box(0.025f, brH, 0.025f, coralColor, "coral_branch");
                            branch.setLocalTranslation(worldX + bx, groundY + baseHY * 2f + brH, worldZ + bz);
                            staticNode.attachChild(branch);
                        }
                        consumeRng(rng, 5 - branches * 3); // pad to consistent call count
                    } else {
                        consumeRng(rng, 8);
                    }
                } else if (tile.type == TileType.DEEP_WATER) {
                    waterTiles.add(new int[]{x, z});
                    consumeRng(rng, 9);
                } else {
                    consumeRng(rng, 9);
                }
            }
        }

        // Spawn fish
        spawnFish(waterTiles, rng, half);
    }

    /** Detach and rebuild (used after save/load resets the terrain). */
    public void rebuild() {
        build();
    }

    /** Advance fish animation each frame. */
    public void update(float tpf) {
        for (int i = 0; i < fishData.size(); i++) {
            float[] d = fishData.get(i);
            // d: [centerX, centerZ, radius, angle, speed, depthY]
            d[3] += d[4] * tpf; // advance angle
            float angle  = d[3];
            float newX   = d[0] + FastMath.cos(angle) * d[2];
            float newZ   = d[1] + FastMath.sin(angle) * d[2];
            float depthY = d[5];

            Node fish = fishNodes.get(i);
            fish.setLocalTranslation(newX, depthY, newZ);

            // Rotate fish to face swim direction (tangent of circle)
            float facing = angle + FastMath.HALF_PI;
            fish.setLocalRotation(
                new com.jme3.math.Quaternion().fromAngleAxis(facing, com.jme3.math.Vector3f.UNIT_Y));
        }
    }

    // ── Private helpers ─────────────────────────────────────────────────────────

    private void spawnFish(List<int[]> waterTiles, Random rng, int half) {
        if (waterTiles.isEmpty()) return;
        int spawned = 0;
        for (int attempt = 0; attempt < TOTAL_FISH * 5 && spawned < TOTAL_FISH; attempt++) {
            int[] tile = waterTiles.get(rng.nextInt(waterTiles.size()));
            int tx = tile[0], tz = tile[1];
            float worldX = tx - half;
            float worldZ = tz - half;
            float groundY = terrainRenderer.getHeightAt(worldX, worldZ);

            // Place fish above seabed but below water surface
            float maxY = WaterRenderer.WATER_LEVEL - 0.3f;
            float minY = groundY + 0.15f;
            if (minY >= maxY) continue; // tile too shallow

            float depthY = minY + rng.nextFloat() * (maxY - minY);
            float radius  = 0.8f + rng.nextFloat() * 2.5f;
            float speed   = 0.4f + rng.nextFloat() * 0.8f; // rad/s
            float startAngle = rng.nextFloat() * FastMath.TWO_PI;

            int colorIdx = rng.nextInt(FISH_COLORS.length);
            ColorRGBA fishColor = FISH_COLORS[colorIdx];

            Node fishNode = new Node("fish_" + spawned);
            // Body
            Geometry body = box(FISH_BODY_HX, FISH_BODY_HY, FISH_BODY_HZ, fishColor, "fishBody");
            fishNode.attachChild(body);
            // Tail (behind the body along -Z in local space)
            ColorRGBA tailColor = new ColorRGBA(
                fishColor.r * 0.75f, fishColor.g * 0.75f, fishColor.b * 0.75f, 1f);
            Geometry tail = box(TAIL_HX, TAIL_HY, TAIL_HZ, tailColor, "fishTail");
            tail.setLocalTranslation(0f, 0f, FISH_BODY_HZ + TAIL_HZ);
            fishNode.attachChild(tail);

            parentNode.attachChild(fishNode);
            fishNodes.add(fishNode);

            float[] data = {worldX, worldZ, radius, startAngle, speed, depthY};
            fishData.add(data);
            spawned++;
        }
    }

    private void removeFishNodes() {
        for (Node n : fishNodes) n.removeFromParent();
        fishNodes.clear();
    }

    /** Consume exactly n RNG calls to keep the sequence deterministic across code paths. */
    private static void consumeRng(Random rng, int n) {
        for (int i = 0; i < n; i++) rng.nextFloat();
    }

    private Geometry box(float hx, float hy, float hz, ColorRGBA color, String name) {
        Box mesh = new Box(hx, hy, hz);
        Geometry geo = new Geometry(name, mesh);
        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        mat.setColor("Color", color);
        geo.setMaterial(mat);
        return geo;
    }
}
