package com.godlike.entities;

import java.util.Random;

/**
 * A single animal roaming the world.
 *
 * Positions are in tile-space (0–128) just like Villager.posX/posZ.
 * World-space = posX − SIZE/2.
 */
public class Animal {

    private static long nextId = 0;

    private final long        id;
    private final AnimalType  type;
    private AnimalState       state = AnimalState.WANDERING;

    // Tile-space position
    private float posX, posZ;

    // Current movement direction (unit-ish vector in tile space)
    private float dirX = 1f, dirZ = 0f;

    // Flee: move away from this point
    private float fleeFromX, fleeFromZ;

    // Timers
    private float moveTimer  = 0f;  // time until next wander-target pick
    private float soundTimer = 0f;  // time until next ambient sound
    private float stateTimer = 0f;  // time in current state

    // Walk animation clock
    private float walkTime = 0f;

    // Wander target (tile-space)
    private float targetX, targetZ;
    private boolean hasTarget = false;

    // Villager currently dragging or carrying this animal
    private Villager attachedVillager;

    // Paddock this animal lives in (IN_FARM only)
    private com.godlike.buildings.Paddock paddock;

    // Scene graph node (set by AnimalRenderer)
    private com.jme3.scene.Node sceneNode;

    public Animal(AnimalType type, float posX, float posZ, long seed) {
        this.id    = nextId++;
        this.type  = type;
        this.posX  = posX;
        this.posZ  = posZ;
        Random rng = new Random(seed + id * 31L);
        soundTimer = 8f + rng.nextFloat() * 18f;
        moveTimer  = 2f + rng.nextFloat() * 5f;
        dirX = rng.nextFloat() * 2f - 1f;
        dirZ = rng.nextFloat() * 2f - 1f;
        float len = (float) Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (len > 0) { dirX /= len; dirZ /= len; }
    }

    // ── Accessors ─────────────────────────────────────────────────────────────

    public long getId()         { return id; }
    public AnimalType getType() { return type; }

    public AnimalState getState()       { return state; }
    public void setState(AnimalState s) { state = s; stateTimer = 0f; }

    public float getPosX() { return posX; }
    public float getPosZ() { return posZ; }
    public void setPosX(float x) { posX = x; }
    public void setPosZ(float z) { posZ = z; }

    public float getDirX() { return dirX; }
    public float getDirZ() { return dirZ; }
    public void setDir(float dx, float dz) { dirX = dx; dirZ = dz; }

    public float getFleeFromX() { return fleeFromX; }
    public float getFleeFromZ() { return fleeFromZ; }
    public void setFleeFrom(float x, float z) { fleeFromX = x; fleeFromZ = z; }

    public float getMoveTimer()      { return moveTimer; }
    public void  setMoveTimer(float t) { moveTimer = t; }

    public float getSoundTimer()       { return soundTimer; }
    public void  setSoundTimer(float t) { soundTimer = t; }

    public float getStateTimer()       { return stateTimer; }
    public void  setStateTimer(float t) { stateTimer = t; }

    public float  getWalkTime()       { return walkTime; }
    public void   addWalkTime(float d) { walkTime += d; }

    public float   getTargetX()                  { return targetX; }
    public float   getTargetZ()                  { return targetZ; }
    public void    setTarget(float x, float z)   { targetX = x; targetZ = z; hasTarget = true; }
    public boolean hasTarget()                   { return hasTarget; }
    public void    clearTarget()                 { hasTarget = false; }

    public Villager getAttachedVillager()           { return attachedVillager; }
    public void     setAttachedVillager(Villager v) { attachedVillager = v; }

    public com.godlike.buildings.Paddock getPaddock()                         { return paddock; }
    public void                          setPaddock(com.godlike.buildings.Paddock p) { paddock = p; }

    public com.jme3.scene.Node getSceneNode()               { return sceneNode; }
    public void                setSceneNode(com.jme3.scene.Node n) { sceneNode = n; }
}
