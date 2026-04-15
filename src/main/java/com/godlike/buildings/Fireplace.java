package com.godlike.buildings;

import com.godlike.entities.Villager;
import com.godlike.systems.ResourceSystem;

import java.util.function.Consumer;

/**
 * Fireplace — communal cooking structure. Villagers walk here when hungry,
 * light the fire, cook one unit of food, then sit and eat for a few seconds.
 *
 * Only one villager can use a fireplace at a time; others will retry later.
 */
public class Fireplace extends Building {

    public enum FireState { UNLIT, LIGHTING, LIT, COOKING, FOOD_READY }

    /** Seconds the villager spends lighting the fire. */
    public static final float LIGHTING_DURATION = 4f;
    /** Seconds food spends cooking once placed on the fire. */
    public static final float COOKING_DURATION  = 20f;

    private FireState fireState = FireState.UNLIT;
    private Villager  user      = null; // who is currently using this fireplace

    private Consumer<FireState> onStateChanged;

    public Fireplace(int tileX, int tileZ) {
        super(BuildingType.FIREPLACE, tileX, tileZ);
    }

    @Override public int maxOccupants() { return 0; } // no job assignment

    @Override public void update(float tpf, ResourceSystem resources) { }

    // ── Claim / release ───────────────────────────────────────────────────────

    /** Tries to claim this fireplace for villager {@code v}.
     *  Returns true if successful (was free, or already owned by v). */
    public boolean claim(Villager v) {
        if (user == null) { user = v; return true; }
        return user == v;
    }

    public void release(Villager v) {
        if (user == v) user = null;
    }

    public boolean isClaimed() { return user != null; }
    public Villager getUser()  { return user; }

    // ── State transitions (called by VillagerAI) ──────────────────────────────

    public void startLighting()  { fireState = FireState.LIGHTING;   notifyStateChange(); }
    public void finishLighting() { fireState = FireState.LIT;        notifyStateChange(); }
    public void startCooking()   { fireState = FireState.COOKING;    notifyStateChange(); }
    public void foodReady()      { fireState = FireState.FOOD_READY; notifyStateChange(); }

    /** Called when the eating villager finishes their meal; fire keeps burning. */
    public void foodTaken() {
        fireState = FireState.LIT;
        user = null;
        notifyStateChange();
    }

    public FireState getFireState() { return fireState; }

    /** For save/load — restore state without triggering callbacks. */
    public void restoreFireState(FireState s) { fireState = s; }

    // ── Renderer callback ─────────────────────────────────────────────────────

    public void setOnStateChanged(Consumer<FireState> cb) {
        onStateChanged = cb;
        if (cb != null) cb.accept(fireState); // sync on registration
    }

    private void notifyStateChange() {
        if (onStateChanged != null) onStateChanged.accept(fireState);
    }
}
