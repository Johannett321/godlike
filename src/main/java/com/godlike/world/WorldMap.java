package com.godlike.world;

import com.godlike.buildings.Building;
import com.godlike.entities.Villager;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class WorldMap {

    public static final int SIZE = 129; // must be (2^n)+1 for TerrainQuad

    private final Tile[][] tiles = new Tile[SIZE][SIZE];
    private final float[][] heightMap = new float[SIZE][SIZE]; // raw 0-1 values

    private final List<Building> buildings = new ArrayList<>();
    private final List<Villager> villagers = new ArrayList<>();

    public WorldMap(long seed) {
        TerrainGenerator gen = new TerrainGenerator(seed);
        float[][] raw = gen.generate(SIZE);

        Random rng = new Random(seed + 99);
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                float h = raw[x][z];
                heightMap[x][z] = h;
                TileType type = TerrainGenerator.classify(h);

                // Sprinkle forests on some grass tiles
                if (type == TileType.GRASS && rng.nextFloat() < 0.12f) {
                    type = TileType.FOREST;
                }

                tiles[x][z] = new Tile(x, z, h, type);
            }
        }
    }

    // ── Accessors ──────────────────────────────────────────────────────────────

    public Tile getTile(int x, int z) {
        if (x < 0 || x >= SIZE || z < 0 || z >= SIZE) return null;
        return tiles[x][z];
    }

    public float getHeight(int x, int z) {
        if (x < 0 || x >= SIZE || z < 0 || z >= SIZE) return 0f;
        return heightMap[x][z];
    }

    /** Returns the raw height array (SIZE×SIZE) used to build TerrainQuad. */
    public float[] getHeightArray() {
        // TerrainQuad expects a flat array, row-major
        float[] arr = new float[SIZE * SIZE];
        for (int x = 0; x < SIZE; x++)
            for (int z = 0; z < SIZE; z++)
                arr[x + z * SIZE] = heightMap[x][z];
        return arr;
    }

    public void setHeight(int x, int z, float h) {
        if (x < 0 || x >= SIZE || z < 0 || z >= SIZE) return;
        h = Math.max(0f, Math.min(1f, h));
        heightMap[x][z] = h;
        tiles[x][z].height = h;
        tiles[x][z].type = TerrainGenerator.classify(h);
    }

    // ── Buildings ──────────────────────────────────────────────────────────────

    public void addBuilding(Building b) {
        buildings.add(b);
        Tile t = getTile(b.getTileX(), b.getTileZ());
        if (t != null) t.building = b;
    }

    public void removeBuilding(Building b) {
        buildings.remove(b);
        Tile t = getTile(b.getTileX(), b.getTileZ());
        if (t != null) t.building = null;
    }

    public List<Building> getBuildings() { return buildings; }

    // ── Villagers ─────────────────────────────────────────────────────────────

    public void addVillager(Villager v) { villagers.add(v); }
    public void removeVillager(Villager v) { villagers.remove(v); }
    public List<Villager> getVillagers() { return villagers; }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /** Height scale: world-space units per height unit. Must match TerrainRenderer.HEIGHT_SCALE. */
    public static final float HEIGHT_SCALE = 20f;

    /** World-space Y for a given tile coordinate. */
    public float worldY(int x, int z) {
        return heightMap[x][z] * HEIGHT_SCALE;
    }

    public int getSize() { return SIZE; }

    // ── Save / Load helpers ───────────────────────────────────────────────────

    /**
     * Restores a single tile's height and type without re-classifying from height.
     * Used by the save/load system to preserve FOREST and other overrides.
     */
    public void restoreTile(int x, int z, float h, TileType type) {
        if (x < 0 || x >= SIZE || z < 0 || z >= SIZE) return;
        heightMap[x][z] = h;
        tiles[x][z].height = h;
        tiles[x][z].type = type;
    }

    /** Removes all buildings and clears their tile occupation flags. */
    public void clearAllBuildings() {
        for (Building b : buildings) {
            Tile t = getTile(b.getTileX(), b.getTileZ());
            if (t != null) t.building = null;
        }
        buildings.clear();
    }

    /** Removes all villagers. */
    public void clearAllVillagers() {
        villagers.clear();
    }
}
