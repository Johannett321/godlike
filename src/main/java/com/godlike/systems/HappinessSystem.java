package com.godlike.systems;

import com.godlike.entities.AgeStage;
import com.godlike.entities.Villager;
import com.godlike.entities.VillagerState;
import com.godlike.world.WorldMap;

import java.util.List;

public class HappinessSystem {

    private static final float TICK = 1f; // happiness recalculation interval

    private float timer = 0f;

    public void update(float tpf, WorldMap world, ResourceSystem resources) {
        // ── Per-second happiness tick ─────────────────────────────────────────
        timer += tpf;
        if (timer < TICK) return;
        timer -= TICK;

        List<Villager> villagers = world.getVillagers();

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

            // Hunger-based happiness (adults only)
            if (v.getAgeStage() == AgeStage.ADULT) {
                float hunger = v.getHunger();
                if (hunger < 10f) {
                    delta -= 5f; // critically starving
                } else if (hunger < 25f) {
                    delta -= 3f; // very hungry
                } else if (hunger < 40f) {
                    delta -= 1f; // hungry
                } else if (hunger >= 80f) {
                    delta += 0.5f; // well-fed bonus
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
