package com.godlike.buildings;

import com.godlike.systems.ResourceSystem;

public class StonecutterHut extends Building {

    public StonecutterHut(int tileX, int tileZ) {
        super(BuildingType.STONECUTTER_HUT, tileX, tileZ);
    }

    @Override
    public int maxOccupants() { return 1; }

    @Override
    public void update(float tpf, ResourceSystem resources) {
        // Stone is now produced by the stonecutter's dungeon-mining loop (VillagerAI)
    }
}
