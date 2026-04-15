package com.godlike.world;

public enum TileType {
    DEEP_WATER,
    SHALLOW_WATER,
    SAND,
    GRASS,
    HIGHLAND,
    ROCK,
    SNOW,
    FOREST,        // grass tile with tree, walkable but not buildable
    CHOPPED_FOREST, // recently chopped; stump present, regrows to FOREST
    DUNGEON        // entrance to an underground dungeon; walkable, not buildable
}
