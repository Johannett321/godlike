package com.godlike.buildings;

public enum BuildingType {
    HOUSE(            200, "House",              "Homes 2 villagers\nEnables reproduction"),
    FARM(             300, "Farm",               "Worker grows food\n+1 food per harvest"),
    STONECUTTER_HUT(  350, "Stonecutter Hut",    "Worker mines stone\n+1 stone every 15s"),
    CARPENTER_WORKSHOP(400,"Carpenter Workshop",  "Worker gathers wood\nfrom nearby forests");

    public final int    scoreCost;
    public final String label;
    public final String description;

    BuildingType(int scoreCost, String label, String description) {
        this.scoreCost   = scoreCost;
        this.label       = label;
        this.description = description;
    }
}
