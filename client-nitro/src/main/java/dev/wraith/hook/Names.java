package dev.wraith.hook;

/**
 * The named and intermediary identifiers of every Minecraft field and method the reflect edition
 * reaches into. Each constant is {@code {intermediaryOwner, intermediaryName, namedName, descriptor}}.
 * <p>
 * The intermediary slots are {@code null}: they can't be generated offline and aren't needed for a
 * named (dev) runtime, where {@link Mapped} falls back to the named name. To ship against a remapped
 * production jar, fill them from the 1.21.4 intermediary mapping — e.g. {@code KB_TIMES_PRESSED}
 * becomes {@code {"net/minecraft/class_304", "field_1657", "timesPressed", "I"}}. This is the only
 * file that needs those names.
 */
final class Names {
    private Names() {}

    // KeyBinding.timesPressed : int
    static final String[] KB_TIMES_PRESSED = {"net/minecraft/class_304", null, "timesPressed", "I"};
    // MinecraftClient.attackCooldown : int
    static final String[] MC_ATTACK_COOLDOWN = {"net/minecraft/class_310", null, "attackCooldown", "I"};
    // Mouse.x / Mouse.y : double
    static final String[] MOUSE_X = {"net/minecraft/class_312", null, "x", "D"};
    static final String[] MOUSE_Y = {"net/minecraft/class_312", null, "y", "D"};
    // HandledScreen.focusedSlot : Slot ; .x : int ; .y : int
    static final String[] HS_FOCUSED_SLOT = {"net/minecraft/class_465", null, "focusedSlot", "Lnet/minecraft/class_1735;"};
    static final String[] HS_X = {"net/minecraft/class_465", null, "x", "I"};
    static final String[] HS_Y = {"net/minecraft/class_465", null, "y", "I"};
    // GameOptions.serverViewDistance : int
    static final String[] GO_SERVER_VIEW_DISTANCE = {"net/minecraft/class_315", null, "serverViewDistance", "I"};
    // SimpleOption.value : Object
    static final String[] SO_VALUE = {"net/minecraft/class_7172", null, "value", "Ljava/lang/Object;"};
    // BakedGlyph.minY / maxY : float
    static final String[] BG_MIN_Y = {"net/minecraft/class_382", null, "minY", "F"};
    static final String[] BG_MAX_Y = {"net/minecraft/class_382", null, "maxY", "F"};
    // Input (vanilla movement input) fields set during Freelook-still
    static final String[] IN_MOVEMENT_FORWARD = {"net/minecraft/class_4213", null, "movementForward", "F"};
    static final String[] IN_MOVEMENT_SIDEWAYS = {"net/minecraft/class_4213", null, "movementSideways", "F"};
    static final String[] IN_PLAYER_INPUT = {"net/minecraft/class_4213", null, "playerInput", "Lnet/minecraft/class_8042;"};

    // TextRenderer.getFontStorage(Identifier) : FontStorage
    static final String[] TR_GET_FONT_STORAGE = {"net/minecraft/class_327", null, "getFontStorage", "(Lnet/minecraft/class_2960;)Lnet/minecraft/class_377;"};
    // FontStorage.getBaked(int) : BakedGlyph  and  FontStorage.getId() : Identifier
    static final String[] FS_GET_BAKED = {"net/minecraft/class_377", null, "getBaked", "(I)Lnet/minecraft/class_382;"};
    static final String[] FS_GET_ID = {"net/minecraft/class_377", null, "getId", "()Lnet/minecraft/class_2960;"};
    // ClientConnection.channel : Channel
    static final String[] CC_CHANNEL = {"net/minecraft/class_2535", null, "channel", "Lio/netty/channel/Channel;"};
    // Camera.setPos(double,double,double) / setRotation(float,float) / thirdPerson (for Freelook)
    static final String[] CAM_SET_POS = {"net/minecraft/class_4184", null, "setPos", "(DDD)V"};
    static final String[] CAM_SET_ROTATION = {"net/minecraft/class_4184", null, "setRotation", "(FF)V"};
    static final String[] CAM_THIRD_PERSON = {"net/minecraft/class_4184", null, "thirdPerson", "Z"};
}
