package com.godlike.world;

import java.util.Random;

/**
 * Generates a finite heightmap using layered Simplex-like noise (OpenSimplex is not available,
 * so we use a fast hand-rolled value-noise approach with cosine interpolation).
 */
public class TerrainGenerator {

    private final int seed;

    public TerrainGenerator(long seed) {
        this.seed = (int) seed;
    }

    /** Returns a SIZE×SIZE height array with values 0.0–1.0 */
    public float[][] generate(int size) {
        float[][] map = new float[size][size];

        // Layer multiple octaves
        float[][] o1 = noise(size, 4,  seed);
        float[][] o2 = noise(size, 8,  seed + 1);
        float[][] o3 = noise(size, 16, seed + 2);
        float[][] o4 = noise(size, 32, seed + 3);

        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                float h = o1[x][z] * 0.50f
                        + o2[x][z] * 0.25f
                        + o3[x][z] * 0.15f
                        + o4[x][z] * 0.10f;

                // Radial falloff so the map is island-shaped (ocean edges)
                float cx = (x / (float)(size - 1)) * 2f - 1f;
                float cz = (z / (float)(size - 1)) * 2f - 1f;
                float dist = (float) Math.sqrt(cx * cx + cz * cz);
                float falloff = 1f - Math.min(1f, dist * 1.2f);
                h = h * falloff;

                map[x][z] = Math.max(0f, Math.min(1f, h));
            }
        }
        return map;
    }

    /** Smooth value noise at given grid resolution */
    private float[][] noise(int size, int grid, int s) {
        Random rng = new Random(s);
        int cells = grid + 1;
        float[][] lattice = new float[cells][cells];
        for (int x = 0; x < cells; x++)
            for (int z = 0; z < cells; z++)
                lattice[x][z] = rng.nextFloat();

        float[][] out = new float[size][size];
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                float fx = (x / (float)(size - 1)) * (grid);
                float fz = (z / (float)(size - 1)) * (grid);
                int ix = (int) fx;
                int iz = (int) fz;
                float tx = fx - ix;
                float tz = fz - iz;

                int ix1 = Math.min(ix + 1, cells - 1);
                int iz1 = Math.min(iz + 1, cells - 1);

                // Cosine interpolation
                tx = (1f - (float) Math.cos(tx * Math.PI)) * 0.5f;
                tz = (1f - (float) Math.cos(tz * Math.PI)) * 0.5f;

                float v = lerp(
                        lerp(lattice[ix][iz],  lattice[ix1][iz],  tx),
                        lerp(lattice[ix][iz1], lattice[ix1][iz1], tx),
                        tz);
                out[x][z] = v;
            }
        }
        return out;
    }

    private float lerp(float a, float b, float t) {
        return a + t * (b - a);
    }

    /** Classify a normalised height into a TileType */
    public static TileType classify(float h) {
        if (h < 0.15f) return TileType.DEEP_WATER;
        if (h < 0.22f) return TileType.SHALLOW_WATER;
        if (h < 0.28f) return TileType.SAND;
        if (h < 0.58f) return TileType.GRASS;
        if (h < 0.72f) return TileType.HIGHLAND;
        if (h < 0.88f) return TileType.ROCK;
        return TileType.SNOW;
    }
}
