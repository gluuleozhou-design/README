package dev.aegis.anticheat.packet;

/** The packets AEGIS looks at. Anything else passes through untouched. */
enum PacketKind {
    // client to server
    MOVE, ACCEPT_TELEPORT, TICK_END, PONG, INTERACT, SWING, PLAYER_ACTION, PLAYER_COMMAND, PLAYER_INPUT,
    USE_ITEM_ON, USE_ITEM, SET_CARRIED_ITEM, CONTAINER_CLICK, CONTAINER_CLOSE_IN,
    // server to client
    ENTITY_MOTION, EXPLODE, PLAYER_POSITION, RESPAWN, BLOCK_UPDATE, SECTION_UPDATE, OPEN_SCREEN,
    SCREEN_REPLACED, BUNDLE
}
