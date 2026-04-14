package com.godlike.systems;

import com.godlike.entities.AgeStage;
import com.godlike.entities.Villager;
import com.godlike.entities.VillagerState;
import com.godlike.world.WorldMap;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class HappinessSystem {

    private static final float TICK = 1f;                    // happiness recalculation interval
    private static final float FOOD_CONSUMPTION_INTERVAL = 30f; // seconds between eating rounds

    /** Called with each villager who starves to death. Set by Main. */
    private Consumer<Villager> onVillagerStarved;

    private float timer = 0f;
    private float foodTimer = 0f;

    public void setOnVillagerStarved(Consumer<Villager> callback) {
        this.onVillagerStarved = callback;
    }

    public void update(float tpf, WorldMap world, ResourceSystem resources) {
        // ── Food consumption & starvation ─────────────────────────────────────
        foodTimer += tpf;
        if (foodTimer >= FOOD_CONSUMPTION_INTERVAL) {
            foodTimer -= FOOD_CONSUMPTION_INTERVAL;

            // Snapshot adults so we can safely modify the villager list inside the callback
            List<Villager> adults = new ArrayList<>();
            for (Villager v : world.getVillagers()) {
                if (v.getAgeStage() == AgeStage.ADULT) adults.add(v);
            }

            for (Villager adult : adults) {
                if (resources.getFood() > 0) {
                    resources.addFood(-1); // this villager eats
                } else {
                    // No food — villager starves
                    if (onVillagerStarved != null) onVillagerStarved.accept(adult);
                }
            }
        }

        // ── Per-second happiness tick ─────────────────────────────────────────
        timer += tpf;
        if (timer < TICK) return;
        timer -= TICK;

        List<Villager> villagers = world.getVillagers();
        int pop = villagers.size();
        float foodPerVillager = pop > 0 ? (float) resources.getFood() / pop : 0f;

        for (Villager v : villagers) {
            float delta = 0f;

            // Home
            if (v.getHome() != null) {
                delta += 2f;
            } else if (v.getAgeStage() == AgeStage.ADULT) {
                delta -= 3f;
            }

            // Working
            if (v.getState() == VillagerState.WORKING || v.getState() == VillagerState.GATHERING) {
                delta += 1f;
            }

            // Food availability per capita (adults care more)
            if (v.getAgeStage() == AgeStage.ADULT) {
                if (resources.getFood() <= 0) {
                    delta -= 4f;                    // starving — very unhappy
                } else if (foodPerVillager < 5f) {
                    delta -= 2f;                    // critically low reserves
                } else if (foodPerVillager < 10f) {
                    delta -= 0.5f;                  // a little tight
                } else if (foodPerVillager >= 20f) {
                    delta += 0.5f;                  // well-fed bonus
                }
            }

            // Social proximity (count neighbours within 5 tiles)
            int neighbours = 0;
            for (Villager other : villagers) {
                if (other == v) continue;
                float dx = v.getPosX() - other.getPosX();
                float dz = v.getPosZ() - other.getPosZ();
                if (dx * dx + dz * dz < 25f) neighbours++;
            }
            if (neighbours > 0) delta += 0.5f * Math.min(neighbours, 3);

            v.setHappiness(v.getHappiness() + delta);
        }
    }

    public float averageHappiness(WorldMap world) {
        List<Villager> vs = world.getVillagers();
        if (vs.isEmpty()) return 50f;
        float sum = 0f;
        for (Villager v : vs) sum += v.getHappiness();
        return sum / vs.size();
    }
}
