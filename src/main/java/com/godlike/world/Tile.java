package com.godlike.world;

import com.godlike.buildings.Building;

public class Tile {
    public final int x;
    public final int z;
    public float height;       // 0.0 – 1.0 normalised world height
    public TileType type;
    public Building building;  // null if unoccupied

    public Tile(int x, int z, float height, TileType type) {
        this.x = x;
        this.z = z;
        this.height = height;
        this.type = type;
    }

    public boolean isBuildable() {
        return (type == TileType.GRASS || type == TileType.HIGHLAND || type == TileType.SAND)
                && building == null;
    }

    public boolean isWalkable() {
        return type != TileType.DEEP_WATER
                && building == null;
    }

    public boolean isWater() {
        return type == TileType.SHALLOW_WATER || type == TileType.DEEP_WATER;
    }

    /** True only for full FOREST tiles — CHOPPED_FOREST does not qualify. */
    public boolean isForest() {
        return type == TileType.FOREST;
    }

    public boolean isDungeon() {
        return type == TileType.DUNGEON;
    }
}
