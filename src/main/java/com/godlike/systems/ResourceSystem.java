package com.godlike.systems;

public class ResourceSystem {

    private int wood;
    private int stone;
    private int food;

    public ResourceSystem(int startWood, int startStone, int startFood) {
        this.wood  = startWood;
        this.stone = startStone;
        this.food  = startFood;
    }

    public int getWood()  { return wood; }
    public int getStone() { return stone; }
    public int getFood()  { return food; }

    public void addWood(int n)  { wood  = Math.max(0, wood  + n); }
    public void addStone(int n) { stone = Math.max(0, stone + n); }
    public void addFood(int n)  { food  = Math.max(0, food  + n); }

    public boolean canAfford(int w, int s, int f) {
        return wood >= w && stone >= s && food >= f;
    }

    public void spend(int w, int s, int f) {
        wood  -= w;
        stone -= s;
        food  -= f;
    }

    public void restore(int w, int s, int f) {
        wood = w; stone = s; food = f;
    }
}
