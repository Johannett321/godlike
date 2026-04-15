package com.godlike.systems;

import com.godlike.buildings.Building;
import com.godlike.buildings.CarpenterWorkshop;
import com.godlike.buildings.Farm;
import com.godlike.buildings.FisherHut;
import com.godlike.buildings.HunterHut;
import com.godlike.buildings.Paddock;
import com.godlike.buildings.StonecutterHut;
import com.godlike.entities.AgeStage;
import com.godlike.entities.Job;
import com.godlike.entities.Villager;
import com.godlike.entities.VillagerAI;
import com.godlike.entities.VillagerState;
import com.godlike.world.WorldMap;

import java.util.List;
import java.util.Map;

/**
 * Assigns idle adults to available workplaces and updates all buildings.
 */
public class JobSystem {

    private final WorldMap world;
    private final Map<Villager, VillagerAI> aiMap;

    public JobSystem(WorldMap world, Map<Villager, VillagerAI> aiMap) {
        this.world = world;
        this.aiMap = aiMap;
    }

    public void update(float tpf, ResourceSystem resources) {
        // Update all buildings (resource production)
        for (Building b : world.getBuildings()) {
            b.update(tpf, resources);
        }

        // Assign unassigned adults to empty workplaces
        List<Villager> idleAdults = world.getVillagers().stream()
            .filter(v -> v.getAgeStage() == AgeStage.ADULT
                      && v.getJob() == Job.NONE
                      && v.getWorkplace() == null)
            .toList();

        for (Villager v : idleAdults) {
            Building wp = findOpenWorkplace();
            if (wp == null) break;
            assignJob(v, wp);
        }
    }

    private Building findOpenWorkplace() {
        for (Building b : world.getBuildings()) {
            if (!b.isConstructed()) continue; // can't work in an unfinished building
            if ((b instanceof Farm || b instanceof StonecutterHut || b instanceof CarpenterWorkshop
                    || b instanceof HunterHut || b instanceof Paddock || b instanceof FisherHut)
                    && b.hasRoom()) {
                return b;
            }
        }
        return null;
    }

    private void assignJob(Villager v, Building b) {
        v.setWorkplace(b);
        b.getOccupants().add(v);
        if (b instanceof Farm)                   v.setJob(Job.FARMER);
        else if (b instanceof StonecutterHut)    v.setJob(Job.STONECUTTER);
        else if (b instanceof CarpenterWorkshop) v.setJob(Job.CARPENTER);
        else if (b instanceof HunterHut)         v.setJob(Job.HUNTER);
        else if (b instanceof Paddock)           v.setJob(Job.ANIMAL_FARMER);
        else if (b instanceof FisherHut)         v.setJob(Job.FISHER);
    }
}
