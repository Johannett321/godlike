package com.godlike.buildings;

import com.godlike.systems.ResourceSystem;

import java.util.function.Consumer;

public class Farm extends Building {

    public enum CropState { EMPTY, GROWING, READY }

    private static final float GROW_TIME = 30f; // seconds from planted to harvest-ready

    private CropState cropState = CropState.EMPTY;
    private float cropTimer = 0f;

    /**
     * Set by BuildingRenderer.
     * Called with crop progress:
     *   -1f  = EMPTY  (bare soil, hide crops)
     *   0–1f = GROWING progress
     *   2f   = READY  (full golden stalks)
     */
    private Consumer<Float> cropProgressUpdater;

    /**
     * Set by BuildingRenderer.
     * Called each frame with fill = food / 100f (0–1).
     */
    private Consumer<Float> foodPileUpdater;

    public Farm(int tileX, int tileZ) {
        super(BuildingType.FARM, tileX, tileZ);
    }

    @Override
    public int maxOccupants() { return 1; }

    @Override
    public void update(float tpf, ResourceSystem resources) {
        if (cropState == CropState.GROWING) {
            cropTimer += tpf;
            if (cropTimer >= GROW_TIME) {
                cropState = CropState.READY;
                notifyUpdater(2f);
            } else {
                notifyUpdater(cropTimer / GROW_TIME);
            }
        }
        if (foodPileUpdater != null) {
            foodPileUpdater.accept(resources.getFood() / 100f);
        }
    }

    // ── Called by VillagerAI ──────────────────────────────────────────────────

    /** Farmer arrives and plants seeds. Returns true if planting started. */
    public boolean startPlanting() {
        if (cropState == CropState.EMPTY) {
            cropState = CropState.GROWING;
            cropTimer = 0f;
            notifyUpdater(0f);
            return true;
        }
        return false;
    }

    /** Farmer harvests the ready crop. Returns true if food was produced. */
    public boolean harvest(ResourceSystem resources) {
        if (cropState == CropState.READY) {
            resources.addFood(1);
            cropState = CropState.EMPTY;
            cropTimer = 0f;
            notifyUpdater(-1f);
            return true;
        }
        return false;
    }

    public CropState getCropState() { return cropState; }
    public float getCropTimer()     { return cropTimer; }

    public void setCropProgressUpdater(Consumer<Float> updater) {
        this.cropProgressUpdater = updater;
        notifyUpdater(-1f); // start bare
    }

    public void setFoodPileUpdater(Consumer<Float> updater) {
        this.foodPileUpdater = updater;
        if (updater != null) updater.accept(0f); // start empty
    }

    private void notifyUpdater(float progress) {
        if (cropProgressUpdater != null) cropProgressUpdater.accept(progress);
    }
}
