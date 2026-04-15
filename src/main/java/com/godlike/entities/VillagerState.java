package com.godlike.entities;

public enum VillagerState {
    IDLE,
    WALKING,
    WORKING,
    SLEEPING,
    SOCIALIZING,
    GATHERING,    // carpenter chopping wood at a forest tile
    BUILDING,     // constructing a building
    AIMING,       // hunter drawing bow at an animal
    DRAGGING,     // hunter dragging dead animal back to hut
    CHASING,      // animal farmer running toward a wild animal
    BELLY_FLOP,   // animal farmer's catch attempt (flying/landed flat)
    CARRYING,     // animal farmer carrying animal on head to paddock
    MINING,       // stonecutter inside a dungeon, hidden from view
    EATING,       // sitting at a fireplace eating a cooked meal
    FISHING       // standing at the shore, fishing rod out
}
