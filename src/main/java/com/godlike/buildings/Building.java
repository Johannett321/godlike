package com.godlike.buildings;

import com.godlike.entities.Villager;
import com.jme3.scene.Node;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public abstract class Building {

    protected final BuildingType type;
    protected final int tileX;
    protected final int tileZ;

    /** The scene node for this building (set by the renderer). */
    protected Node sceneNode;

    /** Villagers who occupy / work at this building. */
    protected final List<Villager> occupants = new ArrayList<>();

    // ── Construction ──────────────────────────────────────────────────────────
    public static final float CONSTRUCTION_TIME = 60f; // seconds to build

    private boolean constructed = false;
    private float   constructionProgress = 0f; // 0–1
    private Villager builder = null;            // villager currently building (runtime only)
    private Runnable onConstructedCallback;
    private Consumer<Float> constructionProgressUpdater; // fires each tick with progress 0–1

    protected Building(BuildingType type, int tileX, int tileZ) {
        this.type = type;
        this.tileX = tileX;
        this.tileZ = tileZ;
    }

    public BuildingType getType() { return type; }
    public int getTileX()         { return tileX; }
    public int getTileZ()         { return tileZ; }

    public Node getSceneNode()           { return sceneNode; }
    public void setSceneNode(Node node)  { sceneNode = node; }

    public List<Villager> getOccupants() { return occupants; }

    public boolean hasRoom() {
        return occupants.size() < maxOccupants();
    }

    // ── Construction API ──────────────────────────────────────────────────────

    public boolean isConstructed()              { return constructed; }
    public float   getConstructionProgress()    { return constructionProgress; }
    public Villager getBuilder()                { return builder; }
    public void setBuilder(Villager v)          { this.builder = v; }
    public void setOnConstructedCallback(Runnable cb) { this.onConstructedCallback = cb; }
    public void setConstructionProgressUpdater(Consumer<Float> cb) { this.constructionProgressUpdater = cb; }

    /** Called by the builder's AI each frame while they are working on site. */
    public void tickConstruction(float tpf) {
        if (constructed) return;
        constructionProgress = Math.min(1f, constructionProgress + tpf / CONSTRUCTION_TIME);
        if (constructionProgressUpdater != null) {
            constructionProgressUpdater.accept(constructionProgress);
        }
        if (constructionProgress >= 1f) {
            constructed = true;
            builder = null;
            if (onConstructedCallback != null) onConstructedCallback.run();
        }
    }

    /** Restore saved construction state without firing the callback. */
    public void restoreConstruction(boolean done, float progress) {
        this.constructed = done;
        this.constructionProgress = done ? 1f : progress;
    }

    /** Mark as instantly constructed (e.g. loaded save, debug). */
    public void forceConstructed() {
        constructed = true;
        constructionProgress = 1f;
        if (onConstructedCallback != null) onConstructedCallback.run();
    }

    /** Max number of villagers that can use this building simultaneously. */
    public abstract int maxOccupants();

    /** Called every game tick (tpf = time per frame in seconds). */
    public abstract void update(float tpf, com.godlike.systems.ResourceSystem resources);
}
