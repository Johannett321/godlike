package com.godlike.render;

import com.godlike.world.TileType;
import com.godlike.world.WorldMap;
import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Box;

import java.util.Random;

/**
 * Scatters small static decorative objects (rocks, flowers, grass tufts, pebbles)
 * across the terrain at startup. All geometry is placed once and never changes.
 */
public class DecorationRenderer {

    private static final ColorRGBA ROCK_MAIN  = new ColorRGBA(0.52f, 0.50f, 0.48f, 1f);
    private static final ColorRGBA ROCK_DARK  = new ColorRGBA(0.42f, 0.40f, 0.38f, 1f);

    private static final ColorRGBA FLOWER_YELLOW = new ColorRGBA(0.95f, 0.85f, 0.10f, 1f);
    private static final ColorRGBA FLOWER_WHITE  = new ColorRGBA(0.95f, 0.95f, 0.90f, 1f);
    private static final ColorRGBA FLOWER_PINK   = new ColorRGBA(0.95f, 0.55f, 0.65f, 1f);
    private static final ColorRGBA FLOWER_PURPLE = new ColorRGBA(0.65f, 0.35f, 0.85f, 1f);
    private static final ColorRGBA STEM_GREEN    = new ColorRGBA(0.25f, 0.62f, 0.20f, 1f);

    private static final ColorRGBA GRASS_LIGHT = new ColorRGBA(0.35f, 0.58f, 0.22f, 1f);
    private static final ColorRGBA GRASS_DARK  = new ColorRGBA(0.28f, 0.50f, 0.16f, 1f);

    private static final ColorRGBA PEBBLE_COLOR = new ColorRGBA(0.72f, 0.68f, 0.55f, 1f);

    private static final ColorRGBA[] FLOWER_COLORS = {
        FLOWER_YELLOW, FLOWER_WHITE, FLOWER_PINK, FLOWER_PURPLE
    };

    private final AssetManager assetManager;
    private final Node parentNode;
    private final TerrainRenderer terrainRenderer;
    private final WorldMap world;

    public DecorationRenderer(AssetManager assetManager, Node parentNode,
                              TerrainRenderer terrainRenderer, WorldMap world) {
        this.assetManager = assetManager;
        this.parentNode = parentNode;
        this.terrainRenderer = terrainRenderer;
        this.world = world;
    }

    /** Scans all tiles and places decorative geometry. Call once after terrain is built. */
    public void buildDecorations() {
        int size = world.getSize();
        int half = size / 2;
        Random rng = new Random(77331L);

        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                var tile = world.getTile(x, z);
                TileType type = (tile != null) ? tile.type : null;

                // --- Rock (GRASS, ROCK, HIGHLAND) ~4% ---
                float rockRoll     = rng.nextFloat();
                float rockOffX     = (rng.nextFloat() - 0.5f) * 0.6f;
                float rockOffZ     = (rng.nextFloat() - 0.5f) * 0.6f;
                float rockMainSize = 0.06f + rng.nextFloat() * 0.08f;   // 0.06–0.14
                boolean rockExtra  = rng.nextBoolean();
                float rockSmall1   = 0.04f + rng.nextFloat() * 0.05f;   // 0.04–0.09
                float rockSmall2   = 0.04f + rng.nextFloat() * 0.05f;
                float rockS1offX   = (rng.nextFloat() - 0.5f) * 0.18f;
                float rockS1offZ   = (rng.nextFloat() - 0.5f) * 0.18f;
                float rockS2offX   = (rng.nextFloat() - 0.5f) * 0.18f;
                float rockS2offZ   = (rng.nextFloat() - 0.5f) * 0.18f;

                // --- Flower (GRASS only) ~3% ---
                float flowerRoll  = rng.nextFloat();
                float flowerOffX  = (rng.nextFloat() - 0.5f) * 0.70f;
                float flowerOffZ  = (rng.nextFloat() - 0.5f) * 0.70f;
                int   flowerColor = (int)(rng.nextFloat() * 4);

                // --- Grass tuft (GRASS, HIGHLAND) ~6% ---
                float grassRoll   = rng.nextFloat();
                float grassOffX   = (rng.nextFloat() - 0.5f) * 0.60f;
                float grassOffZ   = (rng.nextFloat() - 0.5f) * 0.60f;
                int   grassBlades = 2 + (int)(rng.nextFloat() * 2); // 2 or 3
                boolean grassDark = rng.nextBoolean();
                float[] bladeOffX = { (rng.nextFloat() - 0.5f) * 0.10f,
                                      (rng.nextFloat() - 0.5f) * 0.10f,
                                      (rng.nextFloat() - 0.5f) * 0.10f };
                float[] bladeOffZ = { (rng.nextFloat() - 0.5f) * 0.10f,
                                      (rng.nextFloat() - 0.5f) * 0.10f,
                                      (rng.nextFloat() - 0.5f) * 0.10f };

                // --- Pebble (SAND) ~5% ---
                float pebbleRoll  = rng.nextFloat();
                int   pebbleCount = 2 + (int)(rng.nextFloat() * 3); // 2–4
                float[] pebOffX   = new float[4];
                float[] pebOffZ   = new float[4];
                float[] pebSize   = new float[4];
                for (int p = 0; p < 4; p++) {
                    pebOffX[p] = (rng.nextFloat() - 0.5f) * 0.70f;
                    pebOffZ[p] = (rng.nextFloat() - 0.5f) * 0.70f;
                    pebSize[p] = 0.03f + rng.nextFloat() * 0.03f; // 0.03–0.06
                }

                // Now actually place things (only if tile matches and roll passes)
                if (type == null) continue;
                if (type == TileType.DEEP_WATER || type == TileType.SHALLOW_WATER
                        || type == TileType.FOREST || type == TileType.CHOPPED_FOREST) continue;

                // Rocks
                if (rockRoll < 0.04f && (type == TileType.GRASS || type == TileType.ROCK || type == TileType.HIGHLAND)) {
                    float wx = x - half + rockOffX;
                    float wz = z - half + rockOffZ;
                    float gy = terrainRenderer.getHeightAt(wx, wz);

                    Geometry main = box(rockMainSize, rockMainSize, rockMainSize, ROCK_MAIN, "rock_main");
                    main.setLocalTranslation(wx, gy + rockMainSize, wz);
                    parentNode.attachChild(main);

                    // always place at least one small rock next to the main one
                    Geometry small1 = box(rockSmall1, rockSmall1, rockSmall1, ROCK_DARK, "rock_s1");
                    small1.setLocalTranslation(wx + rockS1offX, gy + rockSmall1, wz + rockS1offZ);
                    parentNode.attachChild(small1);

                    if (rockExtra) {
                        Geometry small2 = box(rockSmall2, rockSmall2, rockSmall2, ROCK_MAIN, "rock_s2");
                        small2.setLocalTranslation(wx + rockS2offX, gy + rockSmall2, wz + rockS2offZ);
                        parentNode.attachChild(small2);
                    }
                }

                // Flowers
                if (flowerRoll < 0.03f && type == TileType.GRASS) {
                    float wx = x - half + flowerOffX;
                    float wz = z - half + flowerOffZ;
                    float gy = terrainRenderer.getHeightAt(wx, wz);

                    // Stem
                    Geometry stem = box(0.01f, 0.06f, 0.01f, STEM_GREEN, "flower_stem");
                    stem.setLocalTranslation(wx, gy + 0.06f, wz);
                    parentNode.attachChild(stem);

                    // Petal head
                    ColorRGBA petalColor = FLOWER_COLORS[flowerColor % 4];
                    Geometry petal = box(0.06f, 0.01f, 0.06f, petalColor, "flower_petal");
                    petal.setLocalTranslation(wx, gy + 0.13f, wz);
                    parentNode.attachChild(petal);
                }

                // Grass tufts
                if (grassRoll < 0.06f && (type == TileType.GRASS || type == TileType.HIGHLAND)) {
                    float wx = x - half + grassOffX;
                    float wz = z - half + grassOffZ;
                    float gy = terrainRenderer.getHeightAt(wx, wz);
                    ColorRGBA grassCol = grassDark ? GRASS_DARK : GRASS_LIGHT;

                    for (int b = 0; b < grassBlades; b++) {
                        float bx = wx + bladeOffX[b];
                        float bz = wz + bladeOffZ[b];
                        Geometry blade = box(0.015f, 0.10f, 0.015f, grassCol, "grass_blade");
                        blade.setLocalTranslation(bx, gy + 0.10f, bz);
                        parentNode.attachChild(blade);
                    }
                }

                // Pebbles
                if (pebbleRoll < 0.05f && type == TileType.SAND) {
                    float baseWx = x - half;
                    float baseWz = z - half;
                    for (int p = 0; p < pebbleCount; p++) {
                        float wx = baseWx + pebOffX[p];
                        float wz = baseWz + pebOffZ[p];
                        float gy = terrainRenderer.getHeightAt(wx, wz);
                        float ps = pebSize[p];
                        Geometry peb = box(ps, ps * 0.6f, ps, PEBBLE_COLOR, "pebble");
                        peb.setLocalTranslation(wx, gy + ps * 0.6f, wz);
                        parentNode.attachChild(peb);
                    }
                }
            }
        }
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
