package com.godlike.buildings;

import com.godlike.systems.ResourceSystem;

public class StonecutterHut extends Building {

    public static final int STONE_CAP = 10;

    private int stoneStored = 0;

    public StonecutterHut(int tileX, int tileZ) {
        super(BuildingType.STONECUTTER_HUT, tileX, tileZ);
    }

    public int  getStoneStored() { return stoneStored; }
    public boolean isFull()      { return stoneStored >= STONE_CAP; }

    /** Adds up to {@code n} stone; returns amount actually accepted. */
    public int addStone(int n) {
        int space   = STONE_CAP - stoneStored;
        int accepted = Math.min(n, space);
        stoneStored += accepted;
        return accepted;
    }

    /** Removes up to {@code n} stone from storage; returns amount actually removed. */
    public int takeStone(int n) {
        int taken = Math.min(n, stoneStored);
        stoneStored -= taken;
        return taken;
    }

    public void setStoneStored(int n) { stoneStored = Math.max(0, Math.min(STONE_CAP, n)); }

    @Override
    public int maxOccupants() { return 1; }

    @Override
    public void update(float tpf, ResourceSystem resources) {
        // Stone is produced by the stonecutter's dungeon-mining loop (VillagerAI)
    }
}
