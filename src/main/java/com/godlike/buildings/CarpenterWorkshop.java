package com.godlike.buildings;

import com.godlike.systems.ResourceSystem;

import java.util.function.Consumer;

/**
 * Carpenter Workshop — employs one carpenter who gathers wood from forest tiles.
 * Wood is added to resources by the carpenter's AI when they return from the forest;
 * this building has no timer-based production of its own.
 */
public class CarpenterWorkshop extends Building {

    public static final int WOOD_CAP = 15;

    private int woodStored = 0;

    /**
     * Set by BuildingRenderer.
     * Called each frame with fill fraction (0–1).
     */
    private Consumer<Float> woodPileUpdater;

    public CarpenterWorkshop(int tileX, int tileZ) {
        super(BuildingType.CARPENTER_WORKSHOP, tileX, tileZ);
    }

    public int  getWoodStored()  { return woodStored; }
    public boolean isFull()      { return woodStored >= WOOD_CAP; }

    /** Adds one wood. Returns true if accepted (was not full). */
    public boolean addWood() {
        if (woodStored >= WOOD_CAP) return false;
        woodStored++;
        return true;
    }

    /** Removes up to {@code n} wood from storage; returns amount actually removed. */
    public int takeWood(int n) {
        int taken = Math.min(n, woodStored);
        woodStored -= taken;
        return taken;
    }

    public void setWoodStored(int n) { woodStored = Math.max(0, Math.min(WOOD_CAP, n)); }

    @Override
    public int maxOccupants() { return 1; }

    @Override
    public void update(float tpf, ResourceSystem resources) {
        if (woodPileUpdater != null) {
            woodPileUpdater.accept(woodStored / (float) WOOD_CAP);
        }
    }

    public void setWoodPileUpdater(Consumer<Float> updater) {
        this.woodPileUpdater = updater;
        if (updater != null) updater.accept(woodStored / (float) WOOD_CAP);
    }
}
