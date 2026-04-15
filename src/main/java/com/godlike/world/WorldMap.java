package com.godlike.world;

import com.godlike.buildings.Building;
import com.godlike.buildings.CarpenterWorkshop;
import com.godlike.buildings.StonecutterHut;
import com.godlike.entities.Animal;
import com.godlike.entities.Villager;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class WorldMap {

    public static final int SIZE = 129; // must be (2^n)+1 for TerrainQuad

    private final Tile[][] tiles = new Tile[SIZE][SIZE];
    private final float[][] heightMap = new float[SIZE][SIZE]; // raw 0-1 values

    private final List<Building> buildings  = new ArrayList<>();
    private final List<Villager> villagers  = new ArrayList<>();
    private final List<Animal>   animals    = new ArrayList<>();
    private final List<int[]>    riverTiles = new ArrayList<>(); // [tileX, tileZ] pairs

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

        carveRivers(new Random(seed + 777), 4);
        placeDungeons(new Random(seed + 333), 5);
    }

    /**
     * Traces river paths from highland/rocky areas down to the coast.
     * Heights are NOT modified — rivers are purely visual overlays rendered
     * by RiverRenderer. Tile type is set to SHALLOW_WATER so villagers swim.
     */
    private void carveRivers(Random rng, int count) {
        int[] dx = {1, -1, 0, 0};
        int[] dz = {0, 0, 1, -1};

        for (int r = 0; r < count; r++) {
            // Pick any ROCK or HIGHLAND tile as the river's source
            int startX = -1, startZ = -1;
            for (int attempt = 0; attempt < 500; attempt++) {
                int tx = 5 + rng.nextInt(SIZE - 10);
                int tz = 5 + rng.nextInt(SIZE - 10);
                TileType t = tiles[tx][tz].type;
                if (t == TileType.ROCK || t == TileType.HIGHLAND) {
                    startX = tx;
                    startZ = tz;
                    break;
                }
            }
            if (startX < 0) continue;

            int cx = startX, cz = startZ;
            for (int step = 0; step < 120; step++) {
                if (cx < 1 || cx >= SIZE - 1 || cz < 1 || cz >= SIZE - 1) break;
                if (tiles[cx][cz].isWater()) break;

                // Mark tile as river — does NOT change height, only type + visual list
                if (tiles[cx][cz].type != TileType.DUNGEON) {
                    tiles[cx][cz].type = TileType.SHALLOW_WATER;
                    riverTiles.add(new int[]{cx, cz});
                }

                // Widen: also mark one random adjacent tile
                int nx2 = cx + dx[rng.nextInt(4)];
                int nz2 = cz + dz[rng.nextInt(4)];
                if (nx2 >= 1 && nx2 < SIZE - 1 && nz2 >= 1 && nz2 < SIZE - 1
                        && !tiles[nx2][nz2].isWater() && tiles[nx2][nz2].type != TileType.DUNGEON) {
                    tiles[nx2][nz2].type = TileType.SHALLOW_WATER;
                    riverTiles.add(new int[]{nx2, nz2});
                }

                // Flow toward the lowest neighbour with slight random wandering
                int bestX = -1, bestZ = -1;
                float bestH = Float.MAX_VALUE;
                for (int d = 0; d < 4; d++) {
                    int nx = cx + dx[d], nz = cz + dz[d];
                    if (nx < 0 || nx >= SIZE || nz < 0 || nz >= SIZE) continue;
                    float score = heightMap[nx][nz] + rng.nextFloat() * 0.04f;
                    if (score < bestH) {
                        bestH = score;
                        bestX = nx;
                        bestZ = nz;
                    }
                }
                if (bestX < 0) break;
                cx = bestX;
                cz = bestZ;
            }
        }
    }

    /**
     * Places dungeon entrances on ROCK or HIGHLAND tiles spread across the map.
     * Dungeons are walkable points where stonecutters go to mine stone.
     */
    private void placeDungeons(Random rng, int count) {
        List<int[]> placed = new ArrayList<>();
        for (int attempt = 0; attempt < 800 && placed.size() < count; attempt++) {
            int tx = 5 + rng.nextInt(SIZE - 10);
            int tz = 5 + rng.nextInt(SIZE - 10);
            // Accept ROCK or HIGHLAND — these are the elevated inner island tiles
            TileType t = tiles[tx][tz].type;
            if (t != TileType.ROCK && t != TileType.HIGHLAND) continue;

            // Keep dungeons spread out — at least 15 tiles apart from each other
            boolean tooClose = false;
            for (int[] p : placed) {
                if (Math.abs(p[0] - tx) + Math.abs(p[1] - tz) < 15) {
                    tooClose = true;
                    break;
                }
            }
            if (tooClose) continue;

            tiles[tx][tz].type = TileType.DUNGEON;
            placed.add(new int[]{tx, tz});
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

    public List<Building> getBuildings()  { return buildings; }
    public List<int[]>   getRiverTiles() { return riverTiles; }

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

    /**
     * Drains up to {@code amount} wood from carpenter workshops (oldest-first).
     * Called when the player spends wood so per-building storage stays in sync.
     */
    public void drainWoodFromWorkshops(int amount) {
        for (Building b : buildings) {
            if (amount <= 0) break;
            if (b instanceof CarpenterWorkshop cw) {
                amount -= cw.takeWood(amount);
            }
        }
    }

    /**
     * Drains up to {@code amount} stone from stonecutter huts (oldest-first).
     * Called when the player spends stone so per-building storage stays in sync.
     */
    public void drainStoneFromHuts(int amount) {
        for (Building b : buildings) {
            if (amount <= 0) break;
            if (b instanceof StonecutterHut sh) {
                amount -= sh.takeStone(amount);
            }
        }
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

    // ── Animals ───────────────────────────────────────────────────────────────

    public void addAnimal(Animal a)    { animals.add(a); }
    public void removeAnimal(Animal a) { animals.remove(a); }
    public List<Animal> getAnimals()   { return animals; }

    /** Removes all animals. */
    public void clearAllAnimals() { animals.clear(); }
}
