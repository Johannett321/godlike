package com.godlike.buildings;

import com.godlike.systems.ResourceSystem;

public class House extends Building {

    private float reproductionTimer = 0f;
    public static final float REPRODUCTION_TIME = 120f; // seconds

    private boolean childSpawned = false;

    public House(int tileX, int tileZ) {
        super(BuildingType.HOUSE, tileX, tileZ);
    }

    @Override
    public int maxOccupants() { return 2; }

    @Override
    public void update(float tpf, ResourceSystem resources) {
        // Reproduction logic is handled by PopulationSystem; nothing resource-related here.
    }

    public float getReproductionTimer()              { return reproductionTimer; }
    public void  setReproductionTimer(float t)       { reproductionTimer = t; }
    public void  tickReproduction(float tpf)         { reproductionTimer += tpf; }
    public void resetReproductionTimer() { reproductionTimer = 0f; childSpawned = false; }

    public boolean isChildSpawned() { return childSpawned; }
    public void setChildSpawned(boolean v) { childSpawned = v; }
}
