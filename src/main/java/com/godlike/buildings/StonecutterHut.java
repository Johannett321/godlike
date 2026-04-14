package com.godlike.buildings;

import com.godlike.systems.ResourceSystem;

public class StonecutterHut extends Building {

    private static final float STONE_INTERVAL = 15f;
    private float timer = 0f;

    public StonecutterHut(int tileX, int tileZ) {
        super(BuildingType.STONECUTTER_HUT, tileX, tileZ);
    }

    @Override
    public int maxOccupants() { return 1; }

    @Override
    public void update(float tpf, ResourceSystem resources) {
        if (occupants.isEmpty()) return;
        timer += tpf;
        if (timer >= STONE_INTERVAL) {
            timer -= STONE_INTERVAL;
            resources.addStone(1);
        }
    }
}
