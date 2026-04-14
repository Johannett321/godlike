package com.godlike.buildings;

import com.godlike.systems.ResourceSystem;

import java.util.function.Consumer;

/**
 * Carpenter Workshop — employs one carpenter who gathers wood from forest tiles.
 * Wood is added to resources by the carpenter's AI when they return from the forest;
 * this building has no timer-based production of its own.
 */
public class CarpenterWorkshop extends Building {

    /**
     * Set by BuildingRenderer.
     * Called each frame with fill = wood / 100f (0–1).
     */
    private Consumer<Float> woodPileUpdater;

    public CarpenterWorkshop(int tileX, int tileZ) {
        super(BuildingType.CARPENTER_WORKSHOP, tileX, tileZ);
    }

    @Override
    public int maxOccupants() { return 1; }

    @Override
    public void update(float tpf, ResourceSystem resources) {
        if (woodPileUpdater != null) {
            woodPileUpdater.accept(resources.getWood() / 30f);
        }
    }

    public void setWoodPileUpdater(Consumer<Float> updater) {
        this.woodPileUpdater = updater;
        if (updater != null) updater.accept(0f); // start empty
    }
}
