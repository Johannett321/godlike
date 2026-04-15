package com.godlike.save;

import java.io.Serializable;

/**
 * Flat serializable snapshot of all mutable game state.
 * Uses parallel primitive arrays (no JME types) so there are zero
 * serialization surprises across sessions.
 */
public class SaveData implements Serializable {
    private static final long serialVersionUID = 1L;

    // ── Terrain ───────────────────────────────────────────────────────────────
    /** Raw 0-1 height values, indexed [x][z]. */
    public float[][] heightMap;
    /** TileType.ordinal() for each tile, indexed [x][z]. */
    public int[][] tileTypeOrdinals;

    // ── Resources ─────────────────────────────────────────────────────────────
    public int wood, stone, food;

    // ── Score ─────────────────────────────────────────────────────────────────
    public long score;

    // ── Buildings (parallel arrays, same index = same building) ───────────────
    public int[]     buildingTypeOrdinals;
    public int[]     buildingTileX;
    public int[]     buildingTileZ;
    /** Reproduction timer — only meaningful for HOUSE type buildings. */
    public float[]   houseReproductionTimer;
    public boolean[] houseChildSpawned;
    /** Construction state — false = still being built. */
    public boolean[] buildingConstructed;
    public float[]   buildingConstructionProgress;
    /** Per-building stored resource: wood for CARPENTER_WORKSHOP, stone for STONECUTTER_HUT, 0 otherwise. */
    public int[]     buildingStoredAmount;

    // ── Villagers (parallel arrays, same index = same villager) ───────────────
    public String[]  villagerNames;
    public float[]   villagerPosX;
    public float[]   villagerPosZ;
    public int[]     villagerAgeStageOrdinals;
    public float[]   villagerAgeTimer;
    public float[]   villagerHappiness;
    public int[]     villagerJobOrdinals;
    /** Index into buildings array; -1 = no home. */
    public int[]     villagerHomeIndex;
    /** Index into buildings array; -1 = no workplace. */
    public int[]     villagerWorkplaceIndex;
    /** Per-villager hunger level (0–100). Null-safe on load — old saves default to 80. */
    public float[]   villagerHunger;
    /** FireState.ordinal() for each FIREPLACE building (same index as buildingTypeOrdinals). -1 if not a fireplace. */
    public int[]     fireplaceFireState;
}
