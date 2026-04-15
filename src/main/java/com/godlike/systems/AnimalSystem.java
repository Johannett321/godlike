package com.godlike.systems;

import com.godlike.entities.Animal;
import com.godlike.entities.AnimalState;
import com.godlike.entities.AnimalType;
import com.godlike.world.WorldMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Updates all animals each frame:
 *   • WANDERING  — random walk; pick new target every few seconds
 *   • FLEEING    — sprint away from threat; resume wandering after 8–12 s
 *   • IN_FARM    — wander within ±3 tiles of the owning paddock
 *   • DEAD/BEING_DRAGGED/BEING_CARRIED — no self-movement
 *
 * Fires per-type sound callbacks when the animal's sound timer fires.
 */
public class AnimalSystem {

    private static final float WANDER_SPEED   = 1.5f; // tiles per second
    private static final float FLEE_SPEED     = 4.5f;
    private static final float FARM_SPEED     = 1.0f;

    private static final float FLEE_DURATION_MIN = 8f;
    private static final float FLEE_DURATION_MAX = 14f;

    private final WorldMap world;
    private final Random   rng = new Random(424242L);

    // Sound callbacks — one per animal type (may be null)
    private Runnable onPigSound;
    private Runnable onSheepSound;
    private Runnable onCowSound;
    private Runnable onChickenSound;

    /** Max world-unit distance at which animal sounds are audible. */
    private static final float SOUND_RADIUS_SQ = 15f * 15f; // ~15 world units

    /** Supplies current camera world-space XZ. Set by Main after camera is created. */
    private Supplier<float[]> cameraXZFn;

    // Called when an animal is removed (so renderer can detach it)
    private Consumer<Animal> onAnimalRemoved;

    // Dead animals pending removal — accumulated this frame, removed after iteration
    private final List<Animal> toRemove = new ArrayList<>();

    public AnimalSystem(WorldMap world) {
        this.world = world;
    }

    public void setOnPigSound(Runnable cb)          { onPigSound      = cb; }
    public void setOnSheepSound(Runnable cb)        { onSheepSound    = cb; }
    public void setOnCowSound(Runnable cb)          { onCowSound      = cb; }
    public void setOnChickenSound(Runnable cb)      { onChickenSound  = cb; }
    public void setOnAnimalRemoved(Consumer<Animal> cb) { onAnimalRemoved = cb; }
    /** Provide a function returning [camWorldX, camWorldZ] for distance gating. */
    public void setCameraXZFn(Supplier<float[]> fn) { cameraXZFn = fn; }

    // ── Update ─────────────────────────────────────────────────────────────────

    public void update(float tpf) {
        toRemove.clear();
        for (Animal a : world.getAnimals()) {
            tickSound(a, tpf);
            switch (a.getState()) {
                case WANDERING     -> updateWandering(a, tpf);
                case FLEEING       -> updateFleeing(a, tpf);
                case IN_FARM       -> updateInFarm(a, tpf);
                case DEAD          -> updateDead(a, tpf);
                case BEING_DRAGGED, BEING_CARRIED -> {} // villager AI controls position
            }
        }
        for (Animal a : toRemove) {
            world.removeAnimal(a);
            if (onAnimalRemoved != null) onAnimalRemoved.accept(a);
        }
    }

    // ── Per-state handlers ────────────────────────────────────────────────────

    private void updateWandering(Animal a, float tpf) {
        a.setMoveTimer(a.getMoveTimer() - tpf);
        if (a.getMoveTimer() <= 0f || !a.hasTarget()) {
            a.setMoveTimer(2f + rng.nextFloat() * 5f);
            pickWanderTarget(a, 0, 0, 0, 0, 8);
        }
        moveTowardTarget(a, WANDER_SPEED, tpf);
        a.addWalkTime(tpf);
    }

    private void updateFleeing(Animal a, float tpf) {
        a.setStateTimer(a.getStateTimer() + tpf);
        float maxFlee = FLEE_DURATION_MIN + rng.nextFloat() * (FLEE_DURATION_MAX - FLEE_DURATION_MIN);
        if (a.getStateTimer() >= maxFlee) {
            a.setState(AnimalState.WANDERING);
            return;
        }
        // Move away from threat
        float awayX = a.getPosX() - a.getFleeFromX();
        float awayZ = a.getPosZ() - a.getFleeFromZ();
        float len = (float) Math.sqrt(awayX * awayX + awayZ * awayZ);
        if (len > 0) { awayX /= len; awayZ /= len; }
        else         { awayX = 1; awayZ = 0; }

        float nx = a.getPosX() + awayX * FLEE_SPEED * tpf;
        float nz = a.getPosZ() + awayZ * FLEE_SPEED * tpf;
        if (isWalkable(nx, nz)) {
            a.setPosX(nx);
            a.setPosZ(nz);
            a.setDir(awayX, awayZ);
        } else {
            // Can't flee that way — pick a random escape
            a.setState(AnimalState.WANDERING);
        }
        a.addWalkTime(tpf);
    }

    /** Half-width of the paddock enclosure in tiles. */
    private static final float PADDOCK_HALF = 1.8f;

    private void updateInFarm(Animal a, float tpf) {
        if (a.getPaddock() == null) { a.setState(AnimalState.WANDERING); return; }
        float cx = a.getPaddock().getTileX();
        float cz = a.getPaddock().getTileZ();

        a.setMoveTimer(a.getMoveTimer() - tpf);
        if (a.getMoveTimer() <= 0f || !a.hasTarget()) {
            a.setMoveTimer(2f + rng.nextFloat() * 4f);
            pickWanderTarget(a, cx, cz, -PADDOCK_HALF, PADDOCK_HALF, 0);
        }
        moveTowardTarget(a, FARM_SPEED, tpf);

        // Hard-clamp: animal can never leave the paddock bounds
        a.setPosX(Math.max(cx - PADDOCK_HALF, Math.min(cx + PADDOCK_HALF, a.getPosX())));
        a.setPosZ(Math.max(cz - PADDOCK_HALF, Math.min(cz + PADDOCK_HALF, a.getPosZ())));

        a.addWalkTime(tpf);
    }

    private void updateDead(Animal a, float tpf) {
        // Dead animals linger briefly, then are cleaned up by the hunter dragging them
        // (once dragged they switch to BEING_DRAGGED; after deposit they're removed)
        // If somehow still DEAD for > 30s with no dragger, remove automatically
        a.setStateTimer(a.getStateTimer() + tpf);
        if (a.getStateTimer() > 30f && a.getAttachedVillager() == null) {
            toRemove.add(a);
        }
    }

    // ── Movement helpers ──────────────────────────────────────────────────────

    private void moveTowardTarget(Animal a, float speed, float tpf) {
        if (!a.hasTarget()) return;
        float dx = a.getTargetX() - a.getPosX();
        float dz = a.getTargetZ() - a.getPosZ();
        float distSq = dx * dx + dz * dz;
        if (distSq < 0.2f) { a.clearTarget(); return; }
        float len = (float) Math.sqrt(distSq);
        float step = speed * tpf;
        if (step >= len) {
            a.setPosX(a.getTargetX());
            a.setPosZ(a.getTargetZ());
            a.clearTarget();
            a.setDir(dx / len, dz / len);
        } else {
            float nx = a.getPosX() + (dx / len) * step;
            float nz = a.getPosZ() + (dz / len) * step;
            if (isWalkable(nx, nz)) {
                a.setPosX(nx);
                a.setPosZ(nz);
                a.setDir(dx / len, dz / len);
            } else {
                a.clearTarget();
            }
        }
    }

    private void pickWanderTarget(Animal a, float cx, float cz,
                                  float minOff, float maxOff, int radius) {
        int size = world.getSize();
        for (int attempt = 0; attempt < 10; attempt++) {
            float tx, tz;
            if (radius > 0) {
                // free wander — ±radius around current pos
                tx = a.getPosX() + (rng.nextFloat() * 2 - 1) * radius;
                tz = a.getPosZ() + (rng.nextFloat() * 2 - 1) * radius;
            } else {
                // farm wander — within [cx+minOff, cx+maxOff]
                tx = cx + minOff + rng.nextFloat() * (maxOff - minOff);
                tz = cz + minOff + rng.nextFloat() * (maxOff - minOff);
            }
            tx = Math.max(1, Math.min(size - 2, tx));
            tz = Math.max(1, Math.min(size - 2, tz));
            if (isWalkable(tx, tz)) { a.setTarget(tx, tz); return; }
        }
        // fallback: stay put
        a.setTarget(a.getPosX(), a.getPosZ());
    }

    private boolean isWalkable(float posX, float posZ) {
        int ix = (int) posX, iz = (int) posZ;
        var tile = world.getTile(ix, iz);
        return tile != null && tile.isWalkable() && !tile.isWater();
    }

    // ── Sound tick ────────────────────────────────────────────────────────────

    private void tickSound(Animal a, float tpf) {
        if (a.getState() == AnimalState.DEAD
                || a.getState() == AnimalState.BEING_DRAGGED) return;
        a.setSoundTimer(a.getSoundTimer() - tpf);
        if (a.getSoundTimer() > 0f) return;
        // Reset timer with random interval
        a.setSoundTimer(8f + rng.nextFloat() * 20f);
        // Distance gate — only play if camera is close enough
        if (cameraXZFn != null) {
            float[] cam = cameraXZFn.get();
            float mapHalf = world.getSize() / 2f;
            float wx = a.getPosX() - mapHalf;
            float wz = a.getPosZ() - mapHalf;
            float dx = cam[0] - wx, dz = cam[1] - wz;
            if (dx * dx + dz * dz > SOUND_RADIUS_SQ) return;
        }
        switch (a.getType()) {
            case PIG     -> { if (onPigSound     != null) onPigSound.run(); }
            case SHEEP   -> { if (onSheepSound   != null) onSheepSound.run(); }
            case COW     -> { if (onCowSound     != null) onCowSound.run(); }
            case CHICKEN -> { if (onChickenSound != null) onChickenSound.run(); }
        }
    }

    // ── Public helpers called by VillagerAI ───────────────────────────────────

    /**
     * Makes the animal flee from the given tile-space position.
     * Switches state to FLEEING.
     */
    public static void triggerFlee(Animal a, float fromX, float fromZ) {
        a.setState(AnimalState.FLEEING);
        a.setFleeFrom(fromX, fromZ);
        a.clearTarget();
    }

    /**
     * Spawns the initial wild animals at world load time.
     * Called once from Main after the world is generated.
     */
    public void spawnInitialAnimals(int count, long seed) {
        Random spawnRng = new Random(seed);
        int size = world.getSize();
        AnimalType[] types = AnimalType.values();
        int spawned = 0;
        int attempts = 0;
        while (spawned < count && attempts < count * 20) {
            attempts++;
            int tx = 5 + spawnRng.nextInt(size - 10);
            int tz = 5 + spawnRng.nextInt(size - 10);
            var tile = world.getTile(tx, tz);
            if (tile == null || !tile.isWalkable()) continue;
            AnimalType type = types[spawnRng.nextInt(types.length)];
            Animal a = new Animal(type, tx, tz, seed + spawned * 1337L);
            world.addAnimal(a);
            spawned++;
        }
    }
}
