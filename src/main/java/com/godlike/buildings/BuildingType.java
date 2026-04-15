package com.godlike.buildings;

public enum BuildingType {
    //                    score  wood  stone  label                  description
    HOUSE(            200,  10,   5,  "House",              "Homes 2 villagers\nEnables reproduction"),
    FARM(             300,   8,   3,  "Farm",               "Worker grows food\n+1 food per harvest"),
    STONECUTTER_HUT(  350,   6,  10,  "Stonecutter Hut",    "Worker mines stone\n+1 stone every 15s"),
    CARPENTER_WORKSHOP(400, 15,   5,  "Carpenter Workshop", "Worker gathers wood\nfrom nearby forests"),
    HUNTER_HUT(      5000,  12,   8,  "Hunter's Hut",       "Hunter hunts wild\nanimals for food"),
    PADDOCK(        20000,  25,  12,  "Paddock",            "Animal farmer herds\nand breeds animals"),
    FIREPLACE(        150,   4,   4,  "Fireplace",          "Villagers cook food\nand eat here"),
    FISHER_HUT(       600,  10,   6,  "Fisher's Hut",       "Fisher catches fish\nfrom the shore (+2 food)");

    public final int    scoreCost;
    public final int    woodCost;
    public final int    stoneCost;
    public final String label;
    public final String description;

    BuildingType(int scoreCost, int woodCost, int stoneCost, String label, String description) {
        this.scoreCost  = scoreCost;
        this.woodCost   = woodCost;
        this.stoneCost  = stoneCost;
        this.label      = label;
        this.description = description;
    }
}
