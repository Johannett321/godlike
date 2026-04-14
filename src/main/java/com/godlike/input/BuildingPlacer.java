package com.godlike.input;

import com.godlike.buildings.*;
import com.godlike.buildings.CarpenterWorkshop;
import com.godlike.render.BuildingRenderer;
import com.godlike.render.TerrainRenderer;
import com.godlike.systems.ScoreSystem;
import com.godlike.world.WorldMap;
import com.jme3.collision.CollisionResults;
import com.jme3.input.InputManager;
import com.jme3.input.controls.ActionListener;
import com.jme3.math.Ray;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.terrain.geomipmap.TerrainQuad;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Handles building placement.
 * Only fires when the active ToolMode is a BUILD_* mode.
 * Costs are deducted from the score (not from resources).
 */
public class BuildingPlacer implements ActionListener {

    private final WorldMap world;
    private final TerrainRenderer terrainRenderer;
    private final BuildingRenderer buildingRenderer;
    private final ScoreSystem score;
    private final Camera cam;
    private final InputManager input;
    private final Consumer<String> statusCallback;
    private final Supplier<ToolMode> toolSupplier;
    private final Consumer<ToolMode> toolSetter;
    private final Runnable onPlaced;

    public BuildingPlacer(WorldMap world, TerrainRenderer terrainRenderer,
                          BuildingRenderer buildingRenderer, ScoreSystem score,
                          Camera cam, InputManager input,
                          Supplier<ToolMode> toolSupplier, Consumer<ToolMode> toolSetter,
                          Consumer<String> statusCallback, Runnable onPlaced) {
        this.world = world;
        this.terrainRenderer = terrainRenderer;
        this.buildingRenderer = buildingRenderer;
        this.score = score;
        this.cam = cam;
        this.input = input;
        this.toolSupplier = toolSupplier;
        this.toolSetter = toolSetter;
        this.statusCallback = statusCallback;
        this.onPlaced = onPlaced;
        // No self-registered click listener — Main routes clicks here explicitly.
    }

    public void cleanup() { /* nothing to unregister */ }

    @Override
    public void onAction(String name, boolean isPressed, float tpf) { /* unused */ }

    public void cancel() {
        toolSetter.accept(ToolMode.NONE);
        statusCallback.accept("");
    }

    public boolean isPlacing() {
        ToolMode m = toolSupplier.get();
        return m == ToolMode.BUILD_HOUSE || m == ToolMode.BUILD_FARM
                || m == ToolMode.BUILD_STONECUTTER || m == ToolMode.BUILD_CARPENTER;
    }

    /** Called by Main when the user left-clicks while a BUILD_* tool is active. */
    public void tryPlaceCurrentTool() {
        ToolMode mode = toolSupplier.get();
        BuildingType type = switch (mode) {
            case BUILD_HOUSE       -> BuildingType.HOUSE;
            case BUILD_FARM        -> BuildingType.FARM;
            case BUILD_STONECUTTER -> BuildingType.STONECUTTER_HUT;
            case BUILD_CARPENTER   -> BuildingType.CARPENTER_WORKSHOP;
            default -> null;
        };
        if (type != null) tryPlace(type);
    }

    private void tryPlace(BuildingType selectedType) {
        Vector2f mousePos = input.getCursorPosition();
        Ray ray = new Ray(cam.getWorldCoordinates(mousePos, 0f),
                          cam.getWorldCoordinates(mousePos, 1f));
        ray.setDirection(ray.getDirection().subtract(ray.getOrigin()).normalizeLocal());

        TerrainQuad terrain = terrainRenderer.getTerrain();
        if (terrain == null) return;

        CollisionResults results = new CollisionResults();
        terrain.collideWith(ray, results);
        if (results.size() == 0) return;

        Vector3f contact = results.getClosestCollision().getContactPoint();
        int mapHalf = world.getSize() / 2;
        int tileX = (int)(contact.x + mapHalf);
        int tileZ = (int)(contact.z + mapHalf);

        var tile = world.getTile(tileX, tileZ);
        if (tile == null || !tile.isBuildable()) {
            statusCallback.accept("Can't build there!");
            return;
        }

        if (score.getScore() < selectedType.scoreCost) {
            statusCallback.accept("Not enough score! Need " + selectedType.scoreCost + " ★");
            return;
        }

        score.deductScore(selectedType.scoreCost);

        Building b = switch (selectedType) {
            case HOUSE                -> new House(tileX, tileZ);
            case FARM                 -> new Farm(tileX, tileZ);
            case STONECUTTER_HUT      -> new StonecutterHut(tileX, tileZ);
            case CARPENTER_WORKSHOP   -> new CarpenterWorkshop(tileX, tileZ);
        };

        world.addBuilding(b);
        buildingRenderer.attach(b);
        onPlaced.run();

        if (b instanceof House house) {
            world.getVillagers().stream()
                .filter(v -> v.getAgeStage() == com.godlike.entities.AgeStage.ADULT
                          && v.getHome() == null
                          && house.hasRoom())
                .limit(2)
                .forEach(v -> {
                    v.setHome(house);
                    house.getOccupants().add(v);
                });
        }

        cancel();
    }
}
