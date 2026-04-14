package com.godlike.systems;

import com.godlike.buildings.House;
import com.godlike.entities.AgeStage;
import com.godlike.entities.Villager;
import com.godlike.entities.VillagerAI;
import com.godlike.entities.VillagerState;
import com.godlike.render.TreeRenderer;
import com.godlike.world.WorldMap;
import com.jme3.scene.Node;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * Handles birth, growing-up, and job re-assignment triggers.
 * Calls a callback when a new villager needs to be added to the scene.
 */
public class PopulationSystem {

    private final WorldMap world;
    private final ResourceSystem resources;
    private final TreeRenderer treeRenderer;
    private final BiConsumer<Villager, VillagerAI> onNewVillager;
    private Supplier<Boolean> isNightFn = () -> false;

    private final List<Villager> pendingAdd = new ArrayList<>();

    public PopulationSystem(WorldMap world, ResourceSystem resources,
                            TreeRenderer treeRenderer,
                            BiConsumer<Villager, VillagerAI> onNewVillager) {
        this.world = world;
        this.resources = resources;
        this.treeRenderer = treeRenderer;
        this.onNewVillager = onNewVillager;
    }

    public void setNightFn(Supplier<Boolean> fn) { this.isNightFn = fn; }

    public void update(float tpf) {
        // Age all children
        for (Villager v : world.getVillagers()) {
            v.tickAge(tpf);
            if (v.isReadyToGrowUp()) {
                v.growUp();
                // Resize their scene node (handled visually by VillagerRenderer refresh)
            }
        }

        // Reproduction only happens at night when both adults are sleeping in the same house
        boolean night = isNightFn.get();
        world.getBuildings().stream()
            .filter(b -> b instanceof House)
            .map(b -> (House) b)
            .forEach(house -> {
                List<Villager> adults = house.getOccupants().stream()
                    .filter(v -> v.getAgeStage() == AgeStage.ADULT)
                    .toList();

                if (adults.size() >= 2 && !house.isChildSpawned()) {
                    boolean allSleeping = adults.stream()
                            .allMatch(v -> v.getState() == VillagerState.SLEEPING);
                    double avgHappiness = adults.stream()
                            .mapToDouble(Villager::getHappiness).average().orElse(0.0);

                    if (night && allSleeping && avgHappiness >= 60.0) {
                        house.tickReproduction(tpf);
                        if (house.getReproductionTimer() >= House.REPRODUCTION_TIME) {
                            spawnChild(house);
                            house.setChildSpawned(true);
                            house.resetReproductionTimer();
                        }
                    } else if (!night) {
                        house.resetReproductionTimer(); // reset each morning
                    }
                } else if (adults.size() < 2) {
                    house.resetReproductionTimer();
                }
            });
    }

    private void spawnChild(House house) {
        float cx = house.getTileX();
        float cz = house.getTileZ();
        Villager child = new Villager(cx, cz, AgeStage.CHILD);
        world.addVillager(child);
        VillagerAI ai = new VillagerAI(world, resources, child.getId() * 7919L);
        ai.setTreeRenderer(treeRenderer);
        onNewVillager.accept(child, ai);
    }
}
