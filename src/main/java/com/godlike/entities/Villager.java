package com.godlike.entities;

import com.godlike.buildings.Building;
import com.godlike.buildings.House;
import com.jme3.math.Vector3f;
import com.jme3.scene.Node;

import java.util.concurrent.atomic.AtomicInteger;

public class Villager {

    private static final AtomicInteger ID_COUNTER = new AtomicInteger(0);
    private static final String[] NAMES = {
        "Alice", "Bob", "Clara", "David", "Eva", "Frank",
        "Grace", "Henry", "Iris", "Jack", "Kate", "Liam",
        "Mia", "Noah", "Olivia", "Pete", "Quinn", "Rose",
        "Sam", "Tina", "Uma", "Victor", "Wendy", "Xander"
    };

    private final int id;
    private String name;

    // Position in tile-space (float for smooth movement)
    private float posX;
    private float posZ;

    private AgeStage ageStage;
    private float ageTimer = 0f;
    public static final float CHILD_GROW_TIME = 90f;

    private VillagerState state = VillagerState.IDLE;
    private Job job = Job.NONE;

    private House home;
    private Building workplace;

    private float happiness = 50f;
    private float idleTimer = 0f;

    // Hunger: 100 = full, 0 = starved. Drains over time; children don't eat.
    private float hunger = 80f;
    // Offset so villagers don't all get hungry at the same time (seconds)
    private float hungerOffset;

    // Carpenter AI flag: true while walking back to workshop with wood
    private boolean returningToWorkshop = false;

    // Swimming state: set by VillagerAI when crossing shallow water
    private boolean swimming = false;
    private float speedMult = 1.0f;

    // Movement direction (updated by stepAlongPath — used by drag animation)
    private float dirX = 0f, dirZ = 1f;

    // Facing override: Float.NaN = derive from movement; any other value = use this angle (radians, Y-axis)
    private float facingAngle = Float.NaN;

    // Arrow fire event: VillagerAI sets these; VillagerRenderer creates the geometry
    private boolean arrowPending = false;
    private float   arrowTargetX, arrowTargetZ;
    private boolean arrowHit = false;

    private Node sceneNode;

    // Pathfinding
    private int[] path;         // flat tileX/tileZ pairs: [x0,z0, x1,z1, ...]
    private int pathIndex = 0;
    private static final float MOVE_SPEED = 3.5f; // tiles per second

    public Villager(float startX, float startZ, AgeStage ageStage) {
        this.id = ID_COUNTER.getAndIncrement();
        this.name = NAMES[id % NAMES.length];
        this.posX = startX;
        this.posZ = startZ;
        this.ageStage = ageStage;
    }

    // ── Getters / Setters ─────────────────────────────────────────────────────

    public int getId()          { return id; }
    public String getName()     { return name; }
    public float getPosX()      { return posX; }
    public float getPosZ()      { return posZ; }
    public int getTileX()       { return Math.round(posX); }
    public int getTileZ()       { return Math.round(posZ); }
    public AgeStage getAgeStage() { return ageStage; }
    public VillagerState getState() { return state; }
    public void setState(VillagerState s) { state = s; }
    public Job getJob()         { return job; }
    public void setJob(Job j)   { job = j; }
    public House getHome()      { return home; }
    public void setHome(House h){ home = h; }
    public Building getWorkplace()        { return workplace; }
    public void setWorkplace(Building b)  { workplace = b; }
    public float getHappiness() { return happiness; }
    public void setHappiness(float h) { happiness = Math.max(0, Math.min(100, h)); }
    public Node getSceneNode()          { return sceneNode; }
    public void setSceneNode(Node node) { sceneNode = node; }
    public float getIdleTimer()          { return idleTimer; }
    public void setIdleTimer(float t)    { idleTimer = t; }
    public float getAgeTimer()           { return ageTimer; }
    public void setAgeTimer(float t)     { ageTimer = t; }
    public void setName(String n)        { name = n; }
    public void setAgeStage(AgeStage a)  { ageStage = a; }
    public boolean isReturningToWorkshop()       { return returningToWorkshop; }
    public void setReturningToWorkshop(boolean b){ returningToWorkshop = b; }
    public boolean isSwimming()                  { return swimming; }
    public void setSwimming(boolean s)           { swimming = s; }
    public void setSpeedMult(float m)            { speedMult = m; }
    public float getDirX()                       { return dirX; }
    public float getDirZ()                       { return dirZ; }
    public boolean isArrowPending()              { return arrowPending; }
    public void fireArrow(float tx, float tz, boolean hit) {
        arrowPending = true; arrowTargetX = tx; arrowTargetZ = tz; arrowHit = hit;
    }
    public void consumeArrow()                   { arrowPending = false; }
    public float getArrowTargetX()               { return arrowTargetX; }
    public float getArrowTargetZ()               { return arrowTargetZ; }
    public boolean isArrowHit()                  { return arrowHit; }
    public float getFacingAngle()                { return facingAngle; }
    public void setFacingAngle(float a)          { facingAngle = a; }
    public void clearFacingAngle()               { facingAngle = Float.NaN; }
    public float getHunger()                     { return hunger; }
    public void  setHunger(float h)              { hunger = Math.max(0f, Math.min(100f, h)); }
    public float getHungerOffset()               { return hungerOffset; }
    public void  setHungerOffset(float o)        { hungerOffset = o; }

    // ── Path & Movement ───────────────────────────────────────────────────────

    public void setPath(int[] path) {
        this.path = path;
        this.pathIndex = 0;
        if (path != null && path.length > 0) {
            setState(VillagerState.WALKING);
        }
    }

    public boolean hasPath() { return path != null && pathIndex < path.length; }

    /**
     * Advances along the path. Returns true when the destination is reached.
     */
    public boolean stepAlongPath(float tpf) {
        if (path == null || pathIndex >= path.length) return true;

        float targetX = path[pathIndex];
        float targetZ = path[pathIndex + 1];

        float dx = targetX - posX;
        float dz = targetZ - posZ;
        float dist = (float) Math.sqrt(dx * dx + dz * dz);
        float step = MOVE_SPEED * speedMult * tpf;

        if (dist > 0.001f) {
            dirX = dx / dist;
            dirZ = dz / dist;
        }

        if (dist <= step) {
            posX = targetX;
            posZ = targetZ;
            pathIndex += 2;
            return pathIndex >= path.length;
        } else {
            posX += (dx / dist) * step;
            posZ += (dz / dist) * step;
            return false;
        }
    }

    // ── Age ───────────────────────────────────────────────────────────────────

    public void tickAge(float tpf) {
        if (ageStage == AgeStage.CHILD) {
            ageTimer += tpf;
        }
    }

    public boolean isReadyToGrowUp() {
        return ageStage == AgeStage.CHILD && ageTimer >= CHILD_GROW_TIME;
    }

    public void growUp() {
        ageStage = AgeStage.ADULT;
        ageTimer = 0f;
    }

    // ── Utility ───────────────────────────────────────────────────────────────

    public Vector3f getWorldPosition(float heightScale, float[] heightMap, int mapSize) {
        // Bilinear sample of height at fractional tile position
        int ix = (int) posX;
        int iz = (int) posZ;
        ix = Math.max(0, Math.min(mapSize - 1, ix));
        iz = Math.max(0, Math.min(mapSize - 1, iz));
        float h = heightMap[ix + iz * mapSize];
        float worldX = posX - mapSize / 2f;
        float worldZ = posZ - mapSize / 2f;
        return new Vector3f(worldX, h * heightScale + 0.5f, worldZ);
    }
}
