package com.godlike.buildings;

import com.godlike.systems.ResourceSystem;

/**
 * Hunter's hut: one hunter brings home animals here for food.
 * No automated production — all food comes from the hunter's kills.
 */
public class HunterHut extends Building {

    public HunterHut(int tileX, int tileZ) {
        super(BuildingType.HUNTER_HUT, tileX, tileZ);
    }

    @Override
    public int maxOccupants() { return 1; }

    @Override
    public void update(float tpf, ResourceSystem resources) {
        // no passive production
    }
}
