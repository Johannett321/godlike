package com.godlike.systems;

import com.godlike.world.WorldMap;

public class ScoreSystem {

    private long score = 0;

    public void update(float tpf, WorldMap world, HappinessSystem happiness) {
        float avg = happiness.averageHappiness(world);
        // Score grows proportionally to average happiness (max 100 pts/s at full happiness)
        score += (long)(avg * tpf);
    }

    public long getScore()              { return score; }
    public void setScore(long s)        { score = s; }
    public void deductScore(long amount) { score = Math.max(0, score - amount); }
}
