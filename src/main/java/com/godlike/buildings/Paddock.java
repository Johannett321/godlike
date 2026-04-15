package com.godlike.buildings;

import com.godlike.entities.Animal;
import com.godlike.systems.ResourceSystem;

import java.util.ArrayList;
import java.util.List;

/**
 * Animal farm: keeps up to 10 farm animals that produce food passively.
 * One Animal Farmer works here and may also slaughter animals for bonus food.
 */
public class Paddock extends Building {

    public static final int MAX_ANIMALS = 10;

    private final List<Animal> farmAnimals = new ArrayList<>();

    // Passive food production
    private float foodTimer = 0f;
    private static final float FOOD_INTERVAL = 60f; // seconds between food ticks

    public Paddock(int tileX, int tileZ) {
        super(BuildingType.PADDOCK, tileX, tileZ);
    }

    @Override
    public int maxOccupants() { return 1; } // one animal farmer

    public List<Animal> getFarmAnimals() { return farmAnimals; }
    public int getAnimalCount()          { return farmAnimals.size(); }

    public void addAnimal(Animal a) {
        farmAnimals.add(a);
        a.setPaddock(this);
    }

    public void removeAnimal(Animal a) {
        farmAnimals.remove(a);
        a.setPaddock(null);
    }

    @Override
    public void update(float tpf, ResourceSystem resources) {
        if (!isConstructed() || farmAnimals.isEmpty()) return;
        foodTimer += tpf;
        if (foodTimer >= FOOD_INTERVAL) {
            foodTimer = 0f;
            // Produce 1 food per 2 animals (rounded up)
            int produce = Math.max(1, (farmAnimals.size() + 1) / 2);
            resources.addFood(produce);
        }
    }
}
