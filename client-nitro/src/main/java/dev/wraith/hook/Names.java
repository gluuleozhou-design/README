package dev.wraith.hook;

/**
 * The named and intermediary identifiers of every Minecraft field and method the reflect edition
 * reaches into. Each constant is {@code {intermediaryOwner, intermediaryName, namedName, descriptor}}.
 * <p>
 * Filled from yarn's 1.21.4 mappings and checked against Fabric's published 1.21.4 intermediary
 * file (owner, name and descriptor all match): a shipped game runs on these intermediary names.
 * The tool that fills and checks them is {@code tools/mappings/fillnames.py}.
 */
final class Names {
    private Names() {}

    // KeyBinding.timesPressed : int
    static final String[] KB_TIMES_PRESSED = {"net/minecraft/class_304", "field_1661", "timesPressed", "I"};
    // MinecraftClient.attackCooldown : int
    static final String[] MC_ATTACK_COOLDOWN = {"net/minecraft/class_310", "field_1771", "attackCooldown", "I"};
    // Mouse.x / Mouse.y : double
    static final String[] MOUSE_X = {"net/minecraft/class_312", "field_1795", "x", "D"};
    static final String[] MOUSE_Y = {"net/minecraft/class_312", "field_1794", "y", "D"};
    // HandledScreen.focusedSlot : Slot ; .x : int ; .y : int
    static final String[] HS_FOCUSED_SLOT = {"net/minecraft/class_465", "field_2787", "focusedSlot", "Lnet/minecraft/class_1735;"};
    static final String[] HS_X = {"net/minecraft/class_465", "field_2776", "x", "I"};
    static final String[] HS_Y = {"net/minecraft/class_465", "field_2800", "y", "I"};
    // GameOptions.serverViewDistance : int
    static final String[] GO_SERVER_VIEW_DISTANCE = {"net/minecraft/class_315", "field_34784", "serverViewDistance", "I"};
    // SimpleOption.value : Object
    static final String[] SO_VALUE = {"net/minecraft/class_7172", "field_37868", "value", "Ljava/lang/Object;"};
    // BakedGlyph.minY / maxY : float
    static final String[] BG_MIN_Y = {"net/minecraft/class_382", "field_2279", "minY", "F"};
    static final String[] BG_MAX_Y = {"net/minecraft/class_382", "field_2278", "maxY", "F"};
    // Input (vanilla movement input) fields set during Freelook-still
    static final String[] IN_MOVEMENT_FORWARD = {"net/minecraft/class_744", "field_3905", "movementForward", "F"};
    static final String[] IN_MOVEMENT_SIDEWAYS = {"net/minecraft/class_744", "field_3907", "movementSideways", "F"};
    static final String[] IN_PLAYER_INPUT = {"net/minecraft/class_744", "field_54155", "playerInput", "Lnet/minecraft/class_10185;"};

    // TextRenderer.getFontStorage(Identifier) : FontStorage
    static final String[] TR_GET_FONT_STORAGE = {"net/minecraft/class_327", "method_27526", "getFontStorage", "(Lnet/minecraft/class_2960;)Lnet/minecraft/class_377;"};
    // FontStorage.getBaked(int) : BakedGlyph  and  FontStorage.getId() : Identifier
    static final String[] FS_GET_BAKED = {"net/minecraft/class_377", "method_2014", "getBaked", "(I)Lnet/minecraft/class_382;"};
    static final String[] FS_GET_ID = {"net/minecraft/class_377", "method_57034", "getId", "()Lnet/minecraft/class_2960;"};
    // ClientConnection.channel : Channel
    static final String[] CC_CHANNEL = {"net/minecraft/class_2535", "field_11651", "channel", "Lio/netty/channel/Channel;"};
    // Camera.setPos(double,double,double) / setRotation(float,float) / thirdPerson (for Freelook)
    static final String[] CAM_SET_POS = {"net/minecraft/class_4184", "method_19327", "setPos", "(DDD)V"};
    static final String[] CAM_SET_ROTATION = {"net/minecraft/class_4184", "method_19325", "setRotation", "(FF)V"};
    static final String[] CAM_THIRD_PERSON = {"net/minecraft/class_4184", "field_18719", "thirdPerson", "Z"};
}
