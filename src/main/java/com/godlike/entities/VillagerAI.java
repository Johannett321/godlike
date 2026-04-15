package com.godlike.entities;

import com.godlike.buildings.Building;
import com.godlike.buildings.CarpenterWorkshop;
import com.godlike.buildings.Farm;
import com.godlike.buildings.Fireplace;
import com.godlike.buildings.FisherHut;
import com.godlike.buildings.House;
import com.godlike.buildings.HunterHut;
import com.godlike.buildings.Paddock;
import com.godlike.buildings.StonecutterHut;
import com.godlike.entities.Animal;
import com.godlike.entities.AnimalState;
import com.godlike.render.TreeRenderer;
import com.godlike.systems.ResourceSystem;
import com.godlike.systems.AnimalSystem;
import com.godlike.world.TileType;
import com.godlike.world.WorldMap;

import java.util.*;

/**
 * Drives the state machine for a single Villager.
 * Also contains the static A* pathfinder used by all villagers.
 */
public class VillagerAI {

    private static final float WANDER_INTERVAL_MIN  = 3f;
    private static final float WANDER_INTERVAL_MAX  = 6f;
    private static final float WORK_DURATION        = 10f;
    private static final float GATHER_DURATION      = 8f;  // seconds spent chopping at a forest tile
    private static final float HUNGER_CYCLE_SECS    = 360f; // seconds to drain hunger 100→0 (one game day)
    private static final float HUNGER_THRESHOLD     = 40f;  // hunger level that triggers eating
    private static final float EATING_DURATION      = 6f;   // seconds spent eating

    private enum FireplaceMode { NONE, LIGHTING, COOKING }

    private final WorldMap world;
    private final ResourceSystem resources;
    private final Random rng;
    private TreeRenderer treeRenderer; // nullable — set after construction
    private java.util.function.Supplier<Boolean> isNightFn = () -> false;

    private float workTimer = 0f;
    private float nextWanderTime = 3f;
    private boolean goingHome = false;
    private int postWorkWanders = 0; // forced random wanders before returning to workplace
    private com.godlike.buildings.Building constructionSite = null;
    private Runnable onWoodDeposited;

    // ── Fireplace / eating AI state ────────────────────────────────────────────
    private Fireplace    targetFireplace = null;
    private FireplaceMode fireplaceMode  = FireplaceMode.NONE;
    private float        eatingTimer     = 0f;
    private Runnable     onStarved;

    // ── Carpenter gather target ────────────────────────────────────────────────
    private int gatherTargetX = 0, gatherTargetZ = 0; // the forest tile being chopped

    // ── Chop impact callback (fires at peak downswing each cycle) ─────────────
    private static final float CHOP_CYCLE_PERIOD = 0.80f; // seconds per chop cycle
    private static final float CHOP_IMPACT_PHASE = 0.30f; // fraction into cycle when axe hits
    private float chopCycleTimer = 0f;
    private boolean chopImpactFired = false;
    private java.util.function.BiConsumer<Integer, Integer> onChopImpact; // (tileX, tileZ)

    // ── Hunter AI state ────────────────────────────────────────────────────────
    private static final float AIM_DURATION        = 2.0f;
    private static final float HIT_CHANCE          = 0.30f;
    private static final float HUNT_COOLDOWN_MIN   = 18f;
    private static final float HUNT_COOLDOWN_MAX   = 35f;
    private static final float HUNT_SEARCH_RANGE   = 40f; // tile radius
    private Animal huntTarget;
    private Animal draggedAnimal;
    private float  aimTimer = 0f;
    private float  huntCooldown = 5f;
    private int    huntDestX = -1, huntDestZ = -1; // last routed-to position
    private java.util.function.Consumer<Animal> onAnimalKilled; // callback: fires with the killed animal on deposit

    // ── Stonecutter AI state ───────────────────────────────────────────────────
    private static final float MINE_DURATION_MIN    = 30f;
    private static final float MINE_DURATION_MAX    = 60f;
    private static final int   MINE_STONE_YIELD     = 2;
    private static final float MINE_SEARCH_RANGE    = 80f;
    private boolean miningReturningToHut = false;
    private float   mineTimer = 0f;
    private float   mineDuration = 45f;
    private Runnable onStoneDeposited;

    // ── Animal farmer AI state ─────────────────────────────────────────────────
    private static final float BELLY_FLOP_DURATION  = 1.8f;
    private static final float CATCH_CHANCE         = 0.55f;
    private static final float FARMER_COOLDOWN_MIN  = 12f;
    private static final float FARMER_COOLDOWN_MAX  = 22f;
    private static final float CHASE_SPEED_MULT     = 1.6f;
    private static final float CARRY_SPEED_MULT     = 0.7f;
    private Animal chaseTarget;
    private Animal carriedAnimal;
    private float  bellyFlopTimer = 0f;
    private float  farmerCooldown = 8f;
    private Runnable onBellyFlop;

    // ── Fisher AI state ────────────────────────────────────────────────────────
    private static final float FISH_DURATION_MIN   = 12f;
    private static final float FISH_DURATION_MAX   = 18f;
    private static final float FISH_COOLDOWN_MIN   = 20f;
    private static final float FISH_COOLDOWN_MAX   = 35f;
    private static final int   FISH_SEARCH_RANGE   = 15; // tile radius around hut
    private float fishTimer    = 0f;
    private float fishDuration = 15f;
    private float fishCooldown = 5f;
    private boolean fishReturningToHut = false;

    public void setTreeRenderer(TreeRenderer tr) { this.treeRenderer = tr; }
    public void setNightFn(java.util.function.Supplier<Boolean> fn) { this.isNightFn = fn; }
    public void setOnWoodDeposited(Runnable cb) { this.onWoodDeposited = cb; }
    public void setOnAnimalKilled(java.util.function.Consumer<Animal> cb) { this.onAnimalKilled = cb; }
    public void setOnStoneDeposited(Runnable cb) { this.onStoneDeposited = cb; }
    public void setOnBellyFlop(Runnable cb)     { this.onBellyFlop = cb; }
    public void setOnStarved(Runnable cb)       { this.onStarved = cb; }
    /** Fires at the peak downswing of each axe chop (tileX, tileZ of the target tree). */
    public void setOnChopImpact(java.util.function.BiConsumer<Integer, Integer> cb) { this.onChopImpact = cb; }
    /** Called when the target construction site is demolished externally. */
    public void clearConstructionSite() { constructionSite = null; }
    /** Called when a villager is killed — releases any claimed fireplace. */
    public void clearEatingState(Villager v) {
        if (targetFireplace != null) { targetFireplace.release(v); targetFireplace = null; }
        fireplaceMode = FireplaceMode.NONE;
        eatingTimer = 0f;
    }

    public VillagerAI(WorldMap world, ResourceSystem resources, long seed) {
        this.world = world;
        this.resources = resources;
        this.rng = new Random(seed);
    }

    public void update(Villager v, float tpf) {
        // Drain hunger for adults; starvation fires immediately when it hits 0
        if (v.getAgeStage() == AgeStage.ADULT) {
            v.setHunger(v.getHunger() - (100f / HUNGER_CYCLE_SECS) * tpf);
            if (v.getHunger() <= 0f) {
                if (onStarved != null) onStarved.run();
                return; // villager is being removed from the world
            }
        }

        switch (v.getState()) {
            case IDLE        -> updateIdle(v, tpf);
            case WALKING     -> updateWalking(v, tpf);
            case WORKING     -> updateWorking(v, tpf);
            case SLEEPING    -> updateSleeping(v, tpf);
            case GATHERING   -> updateGathering(v, tpf);
            case BUILDING    -> updateBuilding(v, tpf);
            case SOCIALIZING -> updateIdle(v, tpf);
            case AIMING      -> updateAiming(v, tpf);
            case DRAGGING    -> updateDragging(v, tpf);
            case CHASING     -> updateChasing(v, tpf);
            case BELLY_FLOP  -> updateBellyFlop(v, tpf);
            case CARRYING    -> updateCarrying(v, tpf);
            case MINING      -> updateMining(v, tpf);
            case EATING      -> updateEating(v, tpf);
            case FISHING     -> updateFishing(v, tpf);
        }
    }

    // ── State handlers ────────────────────────────────────────────────────────

    private void updateIdle(Villager v, float tpf) {
        // Clear any leftover swim state from a previous walk
        if (v.isSwimming()) { v.setSwimming(false); v.setSpeedMult(1.0f); }

        // ── Priority 1: Eating ────────────────────────────────────────────────
        // Checked every frame, beats sleep and construction.
        if (v.getAgeStage() == AgeStage.ADULT && v.getHunger() < HUNGER_THRESHOLD) {
            Fireplace fp = findNearestFireplace(v);
            if (fp != null && fp.claim(v)) {
                targetFireplace = fp;
                walkTo(v, fp.getTileX(), fp.getTileZ());
                return;
            }
            // No unclaimed fireplace — hunger keeps draining; starvation fires at 0
        }

        // ── Priority 2: Sleeping ──────────────────────────────────────────────
        // Only if not hungry (eating wins at night too).
        if (isNightFn.get() && v.getAgeStage() == AgeStage.ADULT && v.getHome() != null) {
            goingHome = true;
            walkTo(v, v.getHome().getTileX(), v.getHome().getTileZ());
            return;
        }

        // ── Priority 3: Construction ──────────────────────────────────────────
        // Checked every frame so no idle-timer delay before volunteering to build.
        if (v.getAgeStage() == AgeStage.ADULT) {
            com.godlike.buildings.Building site = findConstructionSite(v);
            if (site != null) {
                site.setBuilder(v);
                constructionSite = site;
                walkTo(v, site.getTileX(), site.getTileZ());
                return;
            }
        }

        // ── Job-specific cooldown ticks (Priority 4) ──────────────────────────
        // Hunter: tick hunt cooldown; go hunt when ready
        if (v.getJob() == Job.HUNTER && v.getAgeStage() == AgeStage.ADULT) {
            huntCooldown -= tpf;
            if (huntCooldown <= 0f) {
                huntCooldown = HUNT_COOLDOWN_MIN + rng.nextFloat() * (HUNT_COOLDOWN_MAX - HUNT_COOLDOWN_MIN);
                Animal target = findNearestWildAnimal(v);
                if (target != null) {
                    huntTarget = target;
                    huntDestX = Math.round(target.getPosX());
                    huntDestZ = Math.round(target.getPosZ());
                    walkTo(v, huntDestX, huntDestZ);
                    return;
                }
            }
        }

        // Animal farmer: tick farm cooldown; go catch when paddock needs animals
        if (v.getJob() == Job.ANIMAL_FARMER && v.getAgeStage() == AgeStage.ADULT) {
            Paddock paddock = (v.getWorkplace() instanceof Paddock p) ? p : null;
            farmerCooldown -= tpf;
            if (paddock != null && paddock.getAnimalCount() < Paddock.MAX_ANIMALS && farmerCooldown <= 0f) {
                farmerCooldown = FARMER_COOLDOWN_MIN + rng.nextFloat() * (FARMER_COOLDOWN_MAX - FARMER_COOLDOWN_MIN);
                Animal target = findNearestWildAnimal(v);
                if (target != null) {
                    chaseTarget = target;
                    v.setSpeedMult(CHASE_SPEED_MULT);
                    walkTo(v, Math.round(target.getPosX()), Math.round(target.getPosZ()));
                    if (v.getState() == VillagerState.WALKING) {
                        v.setState(VillagerState.CHASING);
                    }
                    return;
                }
            }
        }

        // Stonecutter: head to dungeon or deposit stone at hut
        if (v.getJob() == Job.STONECUTTER && v.getAgeStage() == AgeStage.ADULT) {
            if (miningReturningToHut && v.getWorkplace() != null) {
                walkTo(v, v.getWorkplace().getTileX(), v.getWorkplace().getTileZ());
                return;
            }
            boolean hutFull = v.getWorkplace() instanceof StonecutterHut sh && sh.isFull();
            if (!hutFull) {
                int[] dungeon = findNearestDungeon(v.getTileX(), v.getTileZ());
                if (dungeon != null) {
                    walkTo(v, dungeon[0], dungeon[1]);
                    return;
                }
            }
        }

        // Fisher: tick cooldown; walk to nearest shore tile when ready
        if (v.getJob() == Job.FISHER && v.getAgeStage() == AgeStage.ADULT) {
            if (fishReturningToHut && v.getWorkplace() != null) {
                walkTo(v, v.getWorkplace().getTileX(), v.getWorkplace().getTileZ());
                return;
            }
            fishCooldown -= tpf;
            if (fishCooldown <= 0f) {
                fishCooldown = FISH_COOLDOWN_MIN + rng.nextFloat() * (FISH_COOLDOWN_MAX - FISH_COOLDOWN_MIN);
                Building wp = v.getWorkplace();
                if (wp instanceof FisherHut) {
                    int[] shore = findNearestShore(wp.getTileX(), wp.getTileZ());
                    if (shore != null) {
                        fishDuration = FISH_DURATION_MIN + rng.nextFloat() * (FISH_DURATION_MAX - FISH_DURATION_MIN);
                        walkTo(v, shore[0], shore[1]);
                        return;
                    }
                    // No shore found — idle longer
                    fishCooldown = FISH_COOLDOWN_MAX;
                }
            }
        }

        // ── Idle timer gate (Priority 5+) ─────────────────────────────────────
        v.setIdleTimer(v.getIdleTimer() + tpf);

        if (v.getIdleTimer() < nextWanderTime) return;
        v.setIdleTimer(0f);
        nextWanderTime = WANDER_INTERVAL_MIN + rng.nextFloat() * (WANDER_INTERVAL_MAX - WANDER_INTERVAL_MIN);

        // After finishing work, wander freely for a few ticks before returning.
        // Skip if farmer has a ready crop — harvest is time-sensitive.
        if (postWorkWanders > 0) {
            boolean urgentHarvest = v.getJob() == Job.FARMER
                    && v.getWorkplace() instanceof Farm f
                    && f.getCropState() == Farm.CropState.READY;
            if (!urgentHarvest) {
                postWorkWanders--;
                int tx = v.getTileX() + rng.nextInt(11) - 5;
                int tz = v.getTileZ() + rng.nextInt(11) - 5;
                walkTo(v, tx, tz);
                return;
            }
            postWorkWanders = 0;
        }

        // Adults with a workplace go to work
        if (v.getAgeStage() == AgeStage.ADULT && v.getWorkplace() != null) {
            if (v.getJob() == Job.CARPENTER) {
                // Don't chop wood if this workshop is already full
                boolean workshopFull = v.getWorkplace() instanceof CarpenterWorkshop cw && cw.isFull();
                if (!workshopFull) {
                    int[] forest = findNearestForest(v.getTileX(), v.getTileZ());
                    if (forest != null) {
                        v.setReturningToWorkshop(false);
                        gatherTargetX = forest[0];
                        gatherTargetZ = forest[1];
                        // Walk to a non-forest tile adjacent to the tree so the carpenter
                        // stands beside it (and can face toward it), matching building behaviour.
                        int[] adj = findAdjacentToForest(forest[0], forest[1]);
                        walkTo(v, adj != null ? adj[0] : forest[0], adj != null ? adj[1] : forest[1]);
                        return;
                    }
                }
                // Workshop full or no forest in range — fall through to wander
            } else if (v.getJob() == Job.FARMER) {
                // Go to farm when there is work to do: EMPTY (plant) or READY (harvest).
                // Only stay away while crop is actively GROWING and food is sufficient.
                if (v.getWorkplace() instanceof Farm farm) {
                    if (farm.getCropState() != Farm.CropState.GROWING || resources.getFood() < 100) {
                        walkTo(v, v.getWorkplace().getTileX(), v.getWorkplace().getTileZ());
                        return;
                    }
                } else {
                    walkTo(v, v.getWorkplace().getTileX(), v.getWorkplace().getTileZ());
                    return;
                }
            } else if (v.getJob() != Job.STONECUTTER && v.getJob() != Job.FISHER) {
                walkTo(v, v.getWorkplace().getTileX(), v.getWorkplace().getTileZ());
                return;
            }
        }

        // Otherwise wander to a random nearby tile
        int tx = v.getTileX() + rng.nextInt(7) - 3;
        int tz = v.getTileZ() + rng.nextInt(7) - 3;
        walkTo(v, tx, tz);
    }

    private void updateWalking(Villager v, float tpf) {
        // Interrupt walk if adult becomes hungry and isn't already heading to a fireplace
        if (v.getAgeStage() == AgeStage.ADULT && v.getHunger() < HUNGER_THRESHOLD
                && targetFireplace == null && !goingHome) {
            Fireplace fp = findNearestFireplace(v);
            if (fp != null && fp.claim(v)) {
                targetFireplace = fp;
                walkTo(v, fp.getTileX(), fp.getTileZ());
                return;
            }
        }

        // Detect shallow-water crossing — slow villager and flag for swim animation
        var curTile = world.getTile(v.getTileX(), v.getTileZ());
        boolean onWater = curTile != null && curTile.isWater();
        if (onWater != v.isSwimming()) {
            v.setSwimming(onWater);
            v.setSpeedMult(onWater ? 0.42f : 1.0f);
        }

        // At night, redirect to home instead of continuing to work destination
        if (isNightFn.get() && v.getAgeStage() == AgeStage.ADULT && v.getHome() != null
                && !goingHome && constructionSite == null) {
            // Only interrupt outbound work trips — let "returning to workshop" finish
            boolean goingToWork = v.getJob() == Job.CARPENTER && !v.isReturningToWorkshop();
            if (goingToWork) {
                goingHome = true;
                walkTo(v, v.getHome().getTileX(), v.getHome().getTileZ());
                return;
            }
        }

        // Hunter: re-target as animal moves
        if (v.getJob() == Job.HUNTER && huntTarget != null
                && huntTarget.getState() == AnimalState.WANDERING) {
            int tx = Math.round(huntTarget.getPosX());
            int tz = Math.round(huntTarget.getPosZ());
            // Check proximity — switch to AIMING
            float dx2 = v.getPosX() - huntTarget.getPosX();
            float dz2 = v.getPosZ() - huntTarget.getPosZ();
            if (dx2 * dx2 + dz2 * dz2 < 3f * 3f) {
                v.setState(VillagerState.AIMING);
                aimTimer = 0f;
                return;
            }
            // Re-path only when animal has moved far from the current destination
            if (!v.hasPath() || Math.abs(huntDestX - tx) + Math.abs(huntDestZ - tz) > 3) {
                walkTo(v, tx, tz);
                huntDestX = tx;
                huntDestZ = tz;
            }
        }

        // Chasing: animal farmer chasing a wild animal directly
        if (v.getJob() == Job.ANIMAL_FARMER && v.getState() == VillagerState.CHASING
                && chaseTarget != null) {
            // handled by updateChasing — but set CHASING after walkTo sets WALKING
        }

        boolean arrived = v.stepAlongPath(tpf);
        if (!arrived) return;

        // Fireplace arrival — takes priority over all other arrival logic
        if (targetFireplace != null) {
            boolean nearFP = Math.abs(v.getTileX() - targetFireplace.getTileX()) <= 1
                          && Math.abs(v.getTileZ() - targetFireplace.getTileZ()) <= 1;
            if (nearFP) {
                handleFireplaceArrival(v);
            } else {
                walkTo(v, targetFireplace.getTileX(), targetFireplace.getTileZ());
            }
            return;
        }

        // Carpenter-specific arrival logic
        if (v.getJob() == Job.CARPENTER) {
            if (v.isReturningToWorkshop()) {
                // Depositing wood at workshop — only accepted if the building has room
                if (v.getWorkplace() instanceof CarpenterWorkshop cw && cw.addWood()) {
                    resources.addWood(1);
                    if (onWoodDeposited != null) onWoodDeposited.run();
                }
                v.setReturningToWorkshop(false);
                v.setState(VillagerState.IDLE);
            } else {
                // Arrived at (or near) a forest tile — start gathering
                v.setState(VillagerState.GATHERING);
                workTimer = 0f;
                chopCycleTimer = 0f;
                chopImpactFired = false;
            }
            return;
        }

        // Stonecutter-specific arrival logic
        if (v.getJob() == Job.STONECUTTER) {
            if (miningReturningToHut) {
                // Depositing stone at hut — capped by the hut's remaining capacity
                if (v.getWorkplace() instanceof StonecutterHut sh) {
                    int accepted = sh.addStone(MINE_STONE_YIELD);
                    if (accepted > 0) {
                        resources.addStone(accepted);
                        if (onStoneDeposited != null) onStoneDeposited.run();
                    }
                } else {
                    resources.addStone(MINE_STONE_YIELD);
                    if (onStoneDeposited != null) onStoneDeposited.run();
                }
                miningReturningToHut = false;
                v.setState(VillagerState.IDLE);
            } else {
                // Arrived at dungeon — enter mining state
                var tile = world.getTile(v.getTileX(), v.getTileZ());
                if (tile != null && tile.isDungeon()) {
                    v.setState(VillagerState.MINING);
                    mineTimer = 0f;
                    mineDuration = MINE_DURATION_MIN + rng.nextFloat() * (MINE_DURATION_MAX - MINE_DURATION_MIN);
                } else {
                    v.setState(VillagerState.IDLE);
                }
            }
            return;
        }

        // Fisher-specific arrival logic
        if (v.getJob() == Job.FISHER) {
            if (fishReturningToHut) {
                // Depositing catch at hut
                if (v.getWorkplace() instanceof FisherHut) {
                    resources.addFood(2);
                }
                fishReturningToHut = false;
                v.setState(VillagerState.IDLE);
            } else {
                // Arrived at shore — start fishing
                var tile = world.getTile(v.getTileX(), v.getTileZ());
                boolean nearWater = false;
                if (tile != null) {
                    // Accept if on a shallow water tile or adjacent to one
                    int size2 = world.getSize();
                    outer2:
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz2 = -1; dz2 <= 1; dz2++) {
                            int nx = v.getTileX() + dx, nz = v.getTileZ() + dz2;
                            if (nx < 0 || nx >= size2 || nz < 0 || nz >= size2) continue;
                            var t2 = world.getTile(nx, nz);
                            if (t2 != null && t2.type == TileType.SHALLOW_WATER) { nearWater = true; break outer2; }
                        }
                    }
                }
                if (nearWater) {
                    v.setState(VillagerState.FISHING);
                    fishTimer = 0f;
                } else {
                    v.setState(VillagerState.IDLE);
                }
            }
            return;
        }

        // Arrived at construction site → start building
        if (constructionSite != null && !constructionSite.isConstructed()) {
            boolean nearSite = Math.abs(v.getTileX() - constructionSite.getTileX()) <= 1
                            && Math.abs(v.getTileZ() - constructionSite.getTileZ()) <= 1;
            if (nearSite) {
                v.setState(VillagerState.BUILDING);
                return;
            }
            // Not near yet — keep walking (should not normally reach here)
            walkTo(v, constructionSite.getTileX(), constructionSite.getTileZ());
            return;
        } else if (constructionSite != null && constructionSite.isConstructed()) {
            constructionSite = null; // already done, fall through
        }

        // Arrived near home at night → sleep
        // Use <=3 tile radius because findNearestWalkable searches up to radius 3,
        // so the path endpoint may be up to 3 tiles away from the house tile center.
        boolean nearHome = v.getHome() != null
                && Math.abs(v.getTileX() - v.getHome().getTileX()) <= 3
                && Math.abs(v.getTileZ() - v.getHome().getTileZ()) <= 3;
        if (goingHome && isNightFn.get() && nearHome) {
            goingHome = false;
            v.setState(VillagerState.SLEEPING);
            workTimer = 0f;
            return;
        }
        // If still going home at night but arrived at wrong tile, re-path rather
        // than clearing goingHome and falling through to IDLE.
        if (goingHome && isNightFn.get() && v.getHome() != null) {
            walkTo(v, v.getHome().getTileX(), v.getHome().getTileZ());
            return;
        }
        goingHome = false;

        // Default: arrived — go WORKING if near workplace, else IDLE
        // Use <=1 tile distance because building tiles are non-walkable and
        // pathfinding always routes to an adjacent tile, never the exact tile.
        Building wp = v.getWorkplace();
        boolean nearWorkplace = wp != null
                && Math.abs(v.getTileX() - wp.getTileX()) <= 1
                && Math.abs(v.getTileZ() - wp.getTileZ()) <= 1;

        if (nearWorkplace) {
            // Farmer: interact with crop cycle
            if (v.getJob() == Job.FARMER && wp instanceof Farm farm) {
                if (farm.getCropState() == Farm.CropState.READY) {
                    farm.harvest(resources); // addFood(1) + resets to EMPTY
                    v.setState(VillagerState.IDLE); // head back to replant
                } else {
                    farm.startPlanting(); // no-op if already GROWING
                    v.setState(VillagerState.WORKING);
                    workTimer = 0f;
                }
            } else {
                v.setState(VillagerState.WORKING);
                workTimer = 0f;
            }
        } else {
            v.setState(VillagerState.IDLE);
        }
    }

    private void updateWorking(Villager v, float tpf) {
        workTimer += tpf;

        // Fireplace LIGHTING mode — wait LIGHTING_DURATION then move to cooking
        if (fireplaceMode == FireplaceMode.LIGHTING) {
            if (workTimer >= Fireplace.LIGHTING_DURATION) {
                workTimer = 0f;
                if (targetFireplace != null) {
                    targetFireplace.finishLighting();
                    startCookingAtFireplace(v);
                } else {
                    fireplaceMode = FireplaceMode.NONE;
                    v.setState(VillagerState.IDLE);
                }
            }
            return;
        }

        // Fireplace COOKING mode — wait COOKING_DURATION then enter EATING
        if (fireplaceMode == FireplaceMode.COOKING) {
            if (workTimer >= Fireplace.COOKING_DURATION) {
                workTimer = 0f;
                if (targetFireplace != null) {
                    targetFireplace.foodReady();
                    eatingTimer = 0f;
                    v.setState(VillagerState.EATING);
                } else {
                    fireplaceMode = FireplaceMode.NONE;
                    v.setState(VillagerState.IDLE);
                }
            }
            return;
        }

        // Normal job work
        if (workTimer >= WORK_DURATION) {
            workTimer = 0f;
            postWorkWanders = 2 + rng.nextInt(3); // wander 2–4 times before going back
            v.setState(VillagerState.IDLE);
        }
    }

    private void updateGathering(Villager v, float tpf) {
        // Interrupt chopping at night — go home
        if (isNightFn.get() && v.getAgeStage() == AgeStage.ADULT && v.getHome() != null) {
            workTimer = 0f;
            v.clearFacingAngle();
            goingHome = true;
            walkTo(v, v.getHome().getTileX(), v.getHome().getTileZ());
            return;
        }
        // Always face the tree being chopped
        float fdx = gatherTargetX - v.getPosX();
        float fdz = gatherTargetZ - v.getPosZ();
        if (fdx * fdx + fdz * fdz > 0.01f) {
            v.setFacingAngle(com.jme3.math.FastMath.atan2(fdx, fdz));
        }
        // Chop cycle timer — fires onChopImpact once per cycle at CHOP_IMPACT_PHASE
        chopCycleTimer += tpf;
        if (chopCycleTimer >= CHOP_CYCLE_PERIOD) {
            chopCycleTimer -= CHOP_CYCLE_PERIOD;
            chopImpactFired = false; // new cycle — allow impact to fire again
        }
        float chopPhase = chopCycleTimer / CHOP_CYCLE_PERIOD; // 0..1
        if (!chopImpactFired && chopPhase >= CHOP_IMPACT_PHASE) {
            chopImpactFired = true;
            if (onChopImpact != null) onChopImpact.accept(gatherTargetX, gatherTargetZ);
        }

        workTimer += tpf;
        if (workTimer >= GATHER_DURATION) {
            workTimer = 0f;
            chopCycleTimer = 0f;
            chopImpactFired = false;
            v.clearFacingAngle();
            // Chopping done — fell the tree now (after the gathering period)
            if (treeRenderer != null) {
                treeRenderer.chopTree(gatherTargetX, gatherTargetZ);
            }
            // Head back to workshop to deposit wood
            Building wp = v.getWorkplace();
            if (wp != null) {
                v.setReturningToWorkshop(true);
                walkTo(v, wp.getTileX(), wp.getTileZ());
            } else {
                v.setState(VillagerState.IDLE);
            }
        }
    }

    private void updateMining(Villager v, float tpf) {
        mineTimer += tpf;
        if (mineTimer >= mineDuration) {
            mineTimer = 0f;
            // Emerge from dungeon and head back to deposit stone
            miningReturningToHut = true;
            Building wp = v.getWorkplace();
            if (wp != null) {
                walkTo(v, wp.getTileX(), wp.getTileZ());
            } else {
                miningReturningToHut = false;
                v.setState(VillagerState.IDLE);
            }
        }
    }

    private void updateFishing(Villager v, float tpf) {
        fishTimer += tpf;
        if (fishTimer >= fishDuration) {
            fishTimer = 0f;
            // Done fishing — head back to hut
            fishReturningToHut = true;
            Building wp = v.getWorkplace();
            if (wp != null) {
                walkTo(v, wp.getTileX(), wp.getTileZ());
            } else {
                fishReturningToHut = false;
                v.setState(VillagerState.IDLE);
            }
        }
    }

    private void updateBuilding(Villager v, float tpf) {
        if (constructionSite == null || constructionSite.isConstructed()) {
            constructionSite = null;
            v.setState(VillagerState.IDLE);
            return;
        }
        // Stay near site; tick construction
        boolean nearSite = Math.abs(v.getTileX() - constructionSite.getTileX()) <= 1
                        && Math.abs(v.getTileZ() - constructionSite.getTileZ()) <= 1;
        if (!nearSite) {
            walkTo(v, constructionSite.getTileX(), constructionSite.getTileZ());
            return;
        }
        // Face toward the construction site while building
        float dx = constructionSite.getTileX() - v.getPosX();
        float dz = constructionSite.getTileZ() - v.getPosZ();
        if (dx * dx + dz * dz > 0.01f) {
            v.setFacingAngle(com.jme3.math.FastMath.atan2(dx, dz));
        }

        constructionSite.tickConstruction(tpf);
        if (constructionSite.isConstructed()) {
            constructionSite = null;
            v.clearFacingAngle();
            v.setState(VillagerState.IDLE);
        }
    }

    private void updateSleeping(Villager v, float tpf) {
        // Emergency wake-up if critically hungry
        if (v.getAgeStage() == AgeStage.ADULT && v.getHunger() < HUNGER_THRESHOLD * 0.5f) {
            workTimer = 0f;
            v.setState(VillagerState.IDLE);
            return;
        }
        // Stay asleep while night; wake when day returns
        if (!isNightFn.get()) {
            workTimer = 0f;
            v.setState(VillagerState.IDLE);
        }
    }

    // ── Hunter state handlers ─────────────────────────────────────────────────

    private void updateAiming(Villager v, float tpf) {
        aimTimer += tpf;
        if (aimTimer >= AIM_DURATION) {
            // Resolve the shot
            boolean hit = huntTarget != null
                    && huntTarget.getState() != AnimalState.DEAD
                    && rng.nextFloat() < HIT_CHANCE;

            float targetX = huntTarget != null ? huntTarget.getPosX() : v.getPosX();
            float targetZ = huntTarget != null ? huntTarget.getPosZ() : v.getPosZ();
            v.fireArrow(targetX, targetZ, hit);

            if (hit && huntTarget != null) {
                huntTarget.setState(AnimalState.BEING_DRAGGED);
                huntTarget.setAttachedVillager(v);
                draggedAnimal = huntTarget;
                huntTarget = null;
                // Walk to nearest walkable tile beside where animal is
                v.setSpeedMult(0.8f);
                Building wp = v.getWorkplace();
                if (wp instanceof HunterHut) {
                    walkTo(v, wp.getTileX(), wp.getTileZ());
                    if (v.getState() == VillagerState.WALKING) {
                        v.setState(VillagerState.DRAGGING);
                    }
                } else {
                    v.setState(VillagerState.IDLE);
                }
            } else {
                // Miss — make animal flee
                if (huntTarget != null) {
                    AnimalSystem.triggerFlee(huntTarget, v.getPosX(), v.getPosZ());
                }
                huntTarget = null;
                v.setState(VillagerState.IDLE);
            }
        }
    }

    private void updateDragging(Villager v, float tpf) {
        // Keep dragged animal attached; detect arrival at hut
        if (draggedAnimal != null) {
            draggedAnimal.setPosX(v.getPosX());
            draggedAnimal.setPosZ(v.getPosZ());
        }
        boolean arrived = v.stepAlongPath(tpf);
        if (!arrived) return;

        Building wp = v.getWorkplace();
        boolean nearHut = wp instanceof HunterHut
                && Math.abs(v.getTileX() - wp.getTileX()) <= 3
                && Math.abs(v.getTileZ() - wp.getTileZ()) <= 3;
        if (nearHut) {
            resources.addFood(3);
            if (draggedAnimal != null) {
                draggedAnimal.setAttachedVillager(null);
                Animal toRemove = draggedAnimal;
                draggedAnimal = null;
                if (onAnimalKilled != null) onAnimalKilled.accept(toRemove);
            }
            v.setSpeedMult(1.0f);
            v.setState(VillagerState.IDLE);
        } else if (wp != null) {
            // Arrived somewhere but not near hut — re-route
            walkTo(v, wp.getTileX(), wp.getTileZ());
            if (v.getState() == VillagerState.WALKING) v.setState(VillagerState.DRAGGING);
        }
    }

    // ── Animal farmer state handlers ──────────────────────────────────────────

    private void updateChasing(Villager v, float tpf) {
        if (chaseTarget == null || chaseTarget.getState() == AnimalState.DEAD
                || chaseTarget.getState() == AnimalState.BEING_CARRIED
                || chaseTarget.getState() == AnimalState.IN_FARM) {
            chaseTarget = null;
            v.setSpeedMult(1.0f);
            v.setState(VillagerState.IDLE);
            return;
        }

        // Move directly toward the animal (bypasses pathfinding — "funny chase")
        float dx = chaseTarget.getPosX() - v.getPosX();
        float dz = chaseTarget.getPosZ() - v.getPosZ();
        float distSq = dx * dx + dz * dz;

        if (distSq < 2f * 2f) {
            // Close enough — belly flop!
            v.setState(VillagerState.BELLY_FLOP);
            bellyFlopTimer = 0f;
            return;
        }

        // Keep updating path toward animal
        if (!v.hasPath() || rng.nextFloat() < 0.05f) {
            walkTo(v, Math.round(chaseTarget.getPosX()), Math.round(chaseTarget.getPosZ()));
            if (v.getState() == VillagerState.WALKING) v.setState(VillagerState.CHASING);
        }
        v.stepAlongPath(tpf);
    }

    private void updateBellyFlop(Villager v, float tpf) {
        if (bellyFlopTimer == 0f && onBellyFlop != null) onBellyFlop.run();
        bellyFlopTimer += tpf;
        if (bellyFlopTimer >= BELLY_FLOP_DURATION) {
            if (chaseTarget != null
                    && (chaseTarget.getState() == AnimalState.WANDERING
                        || chaseTarget.getState() == AnimalState.FLEEING)) {
                // Check if still close enough
                float dx = chaseTarget.getPosX() - v.getPosX();
                float dz = chaseTarget.getPosZ() - v.getPosZ();
                float distSq = dx * dx + dz * dz;
                boolean caught = distSq < 3f * 3f && rng.nextFloat() < CATCH_CHANCE;
                if (caught) {
                    chaseTarget.setState(AnimalState.BEING_CARRIED);
                    chaseTarget.setAttachedVillager(v);
                    carriedAnimal = chaseTarget;
                    chaseTarget = null;
                    v.setSpeedMult(CARRY_SPEED_MULT);
                    v.setState(VillagerState.CARRYING);
                    Building wp = v.getWorkplace();
                    if (wp != null) {
                        walkTo(v, wp.getTileX(), wp.getTileZ());
                        if (v.getState() == VillagerState.WALKING) v.setState(VillagerState.CARRYING);
                    } else {
                        v.setState(VillagerState.IDLE);
                    }
                    return;
                }
            }
            // Miss — get up confused, go idle
            chaseTarget = null;
            v.setSpeedMult(1.0f);
            v.setState(VillagerState.IDLE);
        }
    }

    private void updateCarrying(Villager v, float tpf) {
        // Keep carried animal above villager head
        if (carriedAnimal != null) {
            carriedAnimal.setPosX(v.getPosX());
            carriedAnimal.setPosZ(v.getPosZ());
        }
        boolean arrived = v.stepAlongPath(tpf);
        if (!arrived) return;

        Building wp = v.getWorkplace();
        boolean nearPaddock = wp instanceof Paddock
                && Math.abs(v.getTileX() - wp.getTileX()) <= 2
                && Math.abs(v.getTileZ() - wp.getTileZ()) <= 2;
        if (nearPaddock) {
            if (carriedAnimal != null) {
                Paddock paddock = (Paddock) wp;
                carriedAnimal.setAttachedVillager(null);
                carriedAnimal.setState(AnimalState.IN_FARM);
                carriedAnimal.setPosX(wp.getTileX());
                carriedAnimal.setPosZ(wp.getTileZ());
                paddock.addAnimal(carriedAnimal);
                carriedAnimal = null;
            }
            v.setSpeedMult(1.0f);
            v.setState(VillagerState.IDLE);
        }
    }

    // ── Animal search helpers ─────────────────────────────────────────────────

    /** Finds the nearest wild (WANDERING or FLEEING) animal within HUNT_SEARCH_RANGE. */
    private Animal findNearestWildAnimal(Villager v) {
        Animal best = null;
        float bestDistSq = HUNT_SEARCH_RANGE * HUNT_SEARCH_RANGE;
        for (Animal a : world.getAnimals()) {
            if (a.getState() != AnimalState.WANDERING && a.getState() != AnimalState.FLEEING) continue;
            float dx = a.getPosX() - v.getPosX();
            float dz = a.getPosZ() - v.getPosZ();
            float distSq = dx * dx + dz * dz;
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = a;
            }
        }
        return best;
    }

    // ── Pathfinding ───────────────────────────────────────────────────────────

    public void walkTo(Villager v, int targetX, int targetZ) {
        int[] path = findPath(v.getTileX(), v.getTileZ(), targetX, targetZ);
        v.setPath(path);
        if (path == null || path.length == 0) {
            v.setState(VillagerState.IDLE);
        }
    }

    /**
     * A* on the WorldMap tile grid.
     * Returns a flat int array [x0,z0, x1,z1, ...] including the destination.
     * Returns null/empty if no path found.
     */
    public int[] findPath(int sx, int sz, int tx, int tz) {
        int size = world.getSize();
        if (tx < 0 || tx >= size || tz < 0 || tz >= size) return null;

        // Clamp target if unwalkable — find nearest walkable
        if (world.getTile(tx, tz) == null || !world.getTile(tx, tz).isWalkable()) {
            // try neighbours
            int[] found = findNearestWalkable(tx, tz, 3);
            if (found == null) return null;
            tx = found[0]; tz = found[1];
        }

        int start = sx + sz * size;
        int goal  = tx + tz * size;
        if (start == goal) return new int[0];

        int[] gScore = new int[size * size];
        int[] fScore = new int[size * size];
        int[] cameFrom = new int[size * size];
        Arrays.fill(gScore, Integer.MAX_VALUE);
        Arrays.fill(fScore, Integer.MAX_VALUE);
        Arrays.fill(cameFrom, -1);

        gScore[start] = 0;
        fScore[start] = heuristic(sx, sz, tx, tz);

        PriorityQueue<Integer> open = new PriorityQueue<>(Comparator.comparingInt(n -> fScore[n]));
        open.add(start);

        int[] dx = {1, -1, 0, 0};
        int[] dz = {0, 0, 1, -1};

        while (!open.isEmpty()) {
            int cur = open.poll();
            if (cur == goal) return reconstructPath(cameFrom, cur, size);

            int cx = cur % size;
            int cz = cur / size;

            for (int d = 0; d < 4; d++) {
                int nx = cx + dx[d];
                int nz = cz + dz[d];
                if (nx < 0 || nx >= size || nz < 0 || nz >= size) continue;

                var tile = world.getTile(nx, nz);
                if (tile == null || !tile.isWalkable()) continue;

                int nb = nx + nz * size;
                int tentative = gScore[cur] + 1;
                if (tentative < gScore[nb]) {
                    cameFrom[nb] = cur;
                    gScore[nb] = tentative;
                    fScore[nb] = tentative + heuristic(nx, nz, tx, tz);
                    if (!open.contains(nb)) open.add(nb);
                }
            }
        }
        return null; // no path
    }

    private int heuristic(int ax, int az, int bx, int bz) {
        return Math.abs(ax - bx) + Math.abs(az - bz);
    }

    private int[] reconstructPath(int[] cameFrom, int cur, int size) {
        List<Integer> path = new ArrayList<>();
        while (cur != -1) {
            path.add(cur % size);    // x
            path.add(cur / size);    // z
            cur = cameFrom[cur];
        }
        // Reverse (we built it backwards)
        int[] result = new int[path.size()];
        for (int i = 0; i < path.size(); i += 2) {
            result[path.size() - 2 - i] = path.get(i);
            result[path.size() - 1 - i] = path.get(i + 1);
        }
        return result;
    }

    private int[] findNearestWalkable(int cx, int cz, int radius) {
        for (int r = 1; r <= radius; r++) {
            for (int dx2 = -r; dx2 <= r; dx2++) {
                for (int dz2 = -r; dz2 <= r; dz2++) {
                    var t = world.getTile(cx + dx2, cz + dz2);
                    if (t != null && t.isWalkable()) return new int[]{cx + dx2, cz + dz2};
                }
            }
        }
        return null;
    }

    /** Returns an unbuilt building that has no assigned builder, or null. */
    private com.godlike.buildings.Building findConstructionSite(Villager v) {
        for (com.godlike.buildings.Building b : world.getBuildings()) {
            if (!b.isConstructed() && b.getBuilder() == null) return b;
        }
        return null;
    }

    /** Finds the nearest DUNGEON tile within MINE_SEARCH_RANGE tiles. */
    private int[] findNearestDungeon(int cx, int cz) {
        int size = world.getSize();
        int searchR = (int) MINE_SEARCH_RANGE;
        int bestDist = Integer.MAX_VALUE;
        int[] best = null;
        for (int dx = -searchR; dx <= searchR; dx++) {
            for (int dz = -searchR; dz <= searchR; dz++) {
                int nx = cx + dx, nz = cz + dz;
                if (nx < 0 || nx >= size || nz < 0 || nz >= size) continue;
                var tile = world.getTile(nx, nz);
                if (tile != null && tile.isDungeon()) {
                    int dist = Math.abs(dx) + Math.abs(dz);
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = new int[]{nx, nz};
                    }
                }
            }
        }
        return best;
    }

    /**
     * Returns a walkable, non-forest tile adjacent to (fx, fz) for the carpenter
     * to stand on while chopping, so they face the tree rather than standing on it.
     * Returns null if all four neighbours are blocked or forest.
     */
    private int[] findAdjacentToForest(int fx, int fz) {
        int size = world.getSize();
        int[][] dirs = {{1,0},{-1,0},{0,1},{0,-1}};
        for (int[] d : dirs) {
            int nx = fx + d[0], nz = fz + d[1];
            if (nx < 0 || nx >= size || nz < 0 || nz >= size) continue;
            var tile = world.getTile(nx, nz);
            if (tile != null && tile.isWalkable() && !tile.isForest()) {
                return new int[]{nx, nz};
            }
        }
        return null; // all neighbours blocked — caller falls back to forest tile itself
    }

    // ── Fireplace helpers ─────────────────────────────────────────────────────

    private void updateEating(Villager v, float tpf) {
        eatingTimer += tpf;
        if (eatingTimer >= EATING_DURATION) {
            eatingTimer = 0f;
            v.setHunger(100f); // fully fed
            if (targetFireplace != null) {
                targetFireplace.foodTaken(); // returns fire to LIT, releases claim
                targetFireplace = null;
            }
            fireplaceMode = FireplaceMode.NONE;
            v.setState(VillagerState.IDLE);
        }
    }

    private void handleFireplaceArrival(Villager v) {
        if (targetFireplace == null) { v.setState(VillagerState.IDLE); return; }
        switch (targetFireplace.getFireState()) {
            case UNLIT -> {
                targetFireplace.startLighting();
                fireplaceMode = FireplaceMode.LIGHTING;
                workTimer = 0f;
                v.setState(VillagerState.WORKING);
            }
            case LIGHTING -> {
                // Another villager is lighting it — release and retry later
                targetFireplace.release(v);
                targetFireplace = null;
                v.setState(VillagerState.IDLE);
            }
            case LIT -> startCookingAtFireplace(v);
            case COOKING -> {
                // Food is cooking — release and wait; will re-check next idle cycle
                targetFireplace.release(v);
                targetFireplace = null;
                v.setState(VillagerState.IDLE);
            }
            case FOOD_READY -> {
                // Food is ready — eat immediately
                eatingTimer = 0f;
                v.setState(VillagerState.EATING);
            }
        }
    }

    private void startCookingAtFireplace(Villager v) {
        if (targetFireplace == null) { v.setState(VillagerState.IDLE); return; }
        if (resources.getFood() <= 0) {
            // No food to cook — release and go idle; hunger keeps draining
            targetFireplace.release(v);
            targetFireplace = null;
            fireplaceMode = FireplaceMode.NONE;
            v.setState(VillagerState.IDLE);
            return;
        }
        resources.spend(0, 0, 1); // consume one food unit from global stock
        targetFireplace.startCooking();
        fireplaceMode = FireplaceMode.COOKING;
        workTimer = 0f;
        v.setState(VillagerState.WORKING);
    }

    /** Returns the nearest constructed, unclaimed (or already claimed by v) Fireplace. */
    private Fireplace findNearestFireplace(Villager v) {
        Fireplace best = null;
        float bestDistSq = Float.MAX_VALUE;
        for (Building b : world.getBuildings()) {
            if (!(b instanceof Fireplace fp)) continue;
            if (!fp.isConstructed()) continue;
            if (fp.isClaimed() && fp.getUser() != v) continue;
            float dx = b.getTileX() - v.getPosX();
            float dz = b.getTileZ() - v.getPosZ();
            float dSq = dx * dx + dz * dz;
            if (dSq < bestDistSq) { bestDistSq = dSq; best = fp; }
        }
        return best;
    }

    /**
     * Finds the nearest walkable tile adjacent to SHALLOW_WATER within FISH_SEARCH_RANGE
     * of the given centre (hut position). Returns the walkable shore tile.
     */
    private int[] findNearestShore(int cx, int cz) {
        int size = world.getSize();
        int bestDist = Integer.MAX_VALUE;
        int[] best = null;
        for (int dx = -FISH_SEARCH_RANGE; dx <= FISH_SEARCH_RANGE; dx++) {
            for (int dz = -FISH_SEARCH_RANGE; dz <= FISH_SEARCH_RANGE; dz++) {
                int nx = cx + dx, nz = cz + dz;
                if (nx < 0 || nx >= size || nz < 0 || nz >= size) continue;
                var tile = world.getTile(nx, nz);
                if (tile == null || !tile.isWalkable()) continue;
                // Must be adjacent to at least one SHALLOW_WATER tile
                boolean adjacentToWater = false;
                int[][] dirs = {{1,0},{-1,0},{0,1},{0,-1}};
                for (int[] d : dirs) {
                    var neighbor = world.getTile(nx + d[0], nz + d[1]);
                    if (neighbor != null && neighbor.type == TileType.SHALLOW_WATER) {
                        adjacentToWater = true;
                        break;
                    }
                }
                if (!adjacentToWater) continue;
                int dist = Math.abs(dx) + Math.abs(dz);
                if (dist < bestDist) {
                    bestDist = dist;
                    best = new int[]{nx, nz};
                }
            }
        }
        return best;
    }

    /** Finds the nearest FOREST tile within 50 tiles (Manhattan distance). */
    private int[] findNearestForest(int cx, int cz) {
        int size = world.getSize();
        int bestDist = Integer.MAX_VALUE;
        int[] best = null;
        int searchR = 50;
        for (int dx = -searchR; dx <= searchR; dx++) {
            for (int dz = -searchR; dz <= searchR; dz++) {
                int nx = cx + dx, nz = cz + dz;
                if (nx < 0 || nx >= size || nz < 0 || nz >= size) continue;
                var tile = world.getTile(nx, nz);
                if (tile != null && tile.isForest()) {
                    int dist = Math.abs(dx) + Math.abs(dz);
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = new int[]{nx, nz};
                    }
                }
            }
        }
        return best;
    }
}
