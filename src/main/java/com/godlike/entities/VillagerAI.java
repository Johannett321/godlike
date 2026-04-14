package com.godlike.entities;

import com.godlike.buildings.Building;
import com.godlike.buildings.Farm;
import com.godlike.buildings.House;
import com.godlike.render.TreeRenderer;
import com.godlike.systems.ResourceSystem;
import com.godlike.world.TileType;
import com.godlike.world.WorldMap;

import java.util.*;

/**
 * Drives the state machine for a single Villager.
 * Also contains the static A* pathfinder used by all villagers.
 */
public class VillagerAI {

    private static final float WANDER_INTERVAL_MIN = 3f;
    private static final float WANDER_INTERVAL_MAX = 6f;
    private static final float WORK_DURATION = 10f;
    private static final float GATHER_DURATION = 8f; // seconds spent chopping at a forest tile

    private final WorldMap world;
    private final ResourceSystem resources;
    private final Random rng;
    private TreeRenderer treeRenderer; // nullable — set after construction
    private java.util.function.Supplier<Boolean> isNightFn = () -> false;

    private float workTimer = 0f;
    private float nextWanderTime = 3f;
    private boolean goingHome = false;
    private com.godlike.buildings.Building constructionSite = null;
    private Runnable onWoodDeposited;

    public void setTreeRenderer(TreeRenderer tr) { this.treeRenderer = tr; }
    public void setNightFn(java.util.function.Supplier<Boolean> fn) { this.isNightFn = fn; }
    public void setOnWoodDeposited(Runnable cb) { this.onWoodDeposited = cb; }
    /** Called when the target construction site is demolished externally. */
    public void clearConstructionSite() { constructionSite = null; }

    public VillagerAI(WorldMap world, ResourceSystem resources, long seed) {
        this.world = world;
        this.resources = resources;
        this.rng = new Random(seed);
    }

    public void update(Villager v, float tpf) {
        switch (v.getState()) {
            case IDLE        -> updateIdle(v, tpf);
            case WALKING     -> updateWalking(v, tpf);
            case WORKING     -> updateWorking(v, tpf);
            case SLEEPING    -> updateSleeping(v, tpf);
            case GATHERING   -> updateGathering(v, tpf);
            case BUILDING    -> updateBuilding(v, tpf);
            case SOCIALIZING -> updateIdle(v, tpf);
        }
    }

    // ── State handlers ────────────────────────────────────────────────────────

    private void updateIdle(Villager v, float tpf) {
        // Clear any leftover swim state from a previous walk
        if (v.isSwimming()) { v.setSwimming(false); v.setSpeedMult(1.0f); }

        // At night, adults go home to sleep
        if (isNightFn.get() && v.getAgeStage() == AgeStage.ADULT && v.getHome() != null) {
            goingHome = true;
            walkTo(v, v.getHome().getTileX(), v.getHome().getTileZ());
            return;
        }

        v.setIdleTimer(v.getIdleTimer() + tpf);

        if (v.getIdleTimer() < nextWanderTime) return;
        v.setIdleTimer(0f);
        nextWanderTime = WANDER_INTERVAL_MIN + rng.nextFloat() * (WANDER_INTERVAL_MAX - WANDER_INTERVAL_MIN);

        // Adults with a workplace go to work
        if (v.getAgeStage() == AgeStage.ADULT && v.getWorkplace() != null) {
            if (v.getJob() == Job.CARPENTER) {
                // Don't chop wood if storage is already full
                if (resources.getWood() >= 30) {
                    // Just wander; check again next idle tick
                } else {
                    int[] forest = findNearestForest(v.getTileX(), v.getTileZ());
                    if (forest != null) {
                        v.setReturningToWorkshop(false);
                        walkTo(v, forest[0], forest[1]);
                        return;
                    }
                }
                // No forest in range or storage full — fall through to wander
            } else if (v.getJob() == Job.FARMER) {
                // Always go to farm when field is EMPTY; only skip if food full AND not empty
                if (v.getWorkplace() instanceof Farm farm) {
                    boolean fieldEmpty = farm.getCropState() == Farm.CropState.EMPTY;
                    if (fieldEmpty || resources.getFood() < 100) {
                        walkTo(v, v.getWorkplace().getTileX(), v.getWorkplace().getTileZ());
                        return;
                    }
                } else {
                    walkTo(v, v.getWorkplace().getTileX(), v.getWorkplace().getTileZ());
                    return;
                }
            } else {
                walkTo(v, v.getWorkplace().getTileX(), v.getWorkplace().getTileZ());
                return;
            }
        }

        // Any adult can volunteer to construct an unbuilt building
        if (v.getAgeStage() == AgeStage.ADULT) {
            com.godlike.buildings.Building site = findConstructionSite(v);
            if (site != null) {
                site.setBuilder(v);
                constructionSite = site;
                walkTo(v, site.getTileX(), site.getTileZ());
                return;
            }
        }

        // Otherwise wander to a random nearby tile
        int tx = v.getTileX() + rng.nextInt(7) - 3;
        int tz = v.getTileZ() + rng.nextInt(7) - 3;
        walkTo(v, tx, tz);
    }

    private void updateWalking(Villager v, float tpf) {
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

        boolean arrived = v.stepAlongPath(tpf);
        if (!arrived) return;

        // Carpenter-specific arrival logic
        if (v.getJob() == Job.CARPENTER) {
            if (v.isReturningToWorkshop()) {
                // Depositing wood at workshop
                resources.addWood(1);
                if (onWoodDeposited != null) onWoodDeposited.run();
                v.setReturningToWorkshop(false);
                v.setState(VillagerState.IDLE);
            } else {
                // Arrived at (or near) a forest tile — start gathering
                v.setState(VillagerState.GATHERING);
                workTimer = 0f;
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
        // Use <=1 tile because house tiles are non-walkable
        boolean nearHome = v.getHome() != null
                && Math.abs(v.getTileX() - v.getHome().getTileX()) <= 1
                && Math.abs(v.getTileZ() - v.getHome().getTileZ()) <= 1;
        if (goingHome && isNightFn.get() && nearHome) {
            goingHome = false;
            v.setState(VillagerState.SLEEPING);
            workTimer = 0f;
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
        if (workTimer >= WORK_DURATION) {
            workTimer = 0f;
            v.setState(VillagerState.IDLE);
        }
    }

    private void updateGathering(Villager v, float tpf) {
        // Interrupt chopping at night — go home
        if (isNightFn.get() && v.getAgeStage() == AgeStage.ADULT && v.getHome() != null) {
            workTimer = 0f;
            goingHome = true;
            walkTo(v, v.getHome().getTileX(), v.getHome().getTileZ());
            return;
        }
        workTimer += tpf;
        if (workTimer >= GATHER_DURATION) {
            workTimer = 0f;
            // Chopping done — fell the tree now (after the gathering period)
            if (treeRenderer != null) {
                treeRenderer.chopTree(v.getTileX(), v.getTileZ());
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
        constructionSite.tickConstruction(tpf);
        if (constructionSite.isConstructed()) {
            constructionSite = null;
            v.setState(VillagerState.IDLE);
        }
    }

    private void updateSleeping(Villager v, float tpf) {
        // Stay asleep while night; wake when day returns
        if (!isNightFn.get()) {
            workTimer = 0f;
            v.setState(VillagerState.IDLE);
        }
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
