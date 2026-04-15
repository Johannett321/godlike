package com.godlike.buildings;

import com.godlike.systems.ResourceSystem;

/**
 * Fisher's hut: one fisher walks to shore, fishes, and returns with food.
 * All food comes from the fisher's catch — no passive production.
 */
public class FisherHut extends Building {

    public FisherHut(int tileX, int tileZ) {
        super(BuildingType.FISHER_HUT, tileX, tileZ);
    }

    @Override
    public int maxOccupants() { return 1; }

    @Override
    public void update(float tpf, ResourceSystem resources) {
        // no passive production — driven by VillagerAI fisher loop
    }
}
