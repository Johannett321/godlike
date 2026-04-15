package com.godlike.entities;

public enum AnimalState {
    WANDERING,
    FLEEING,
    DEAD,
    BEING_DRAGGED,   // dead; hunter drags it back to hut
    BEING_CARRIED,   // alive; animal farmer carries on head to paddock
    IN_FARM          // alive; wandering inside paddock
}
