package dev.wraith.theme;

import java.util.List;

/** Built-in palettes. Add a new theme by appending one line here. */
public final class Themes {
    private Themes() {}

    public static List<Theme> builtIn() {
        return List.of(
                new Theme("Wraith", "Cold glass and pale blue light",
                        0xFF07090D, 0xFF0D1118, 0xFF151B25, 0xFFE8F1FA, 0xFF93A1B3, 0xFF566273,
                        0xFF8FD3FF, 0xFF3E8FD8, 0xFF6EE7FF, 0xFFFF7A8A),
                new Theme("Ice", "Bright frost over deep water",
                        0xFF081018, 0xFF0E1924, 0xFF162636, 0xFFF2FAFF, 0xFF9DB7CC, 0xFF5B7489,
                        0xFFBDEBFF, 0xFF5FB8F0, 0xFFA8F0FF, 0xFFFF8A9A),
                new Theme("Ghost", "Soft lilac haze",
                        0xFF0A0A0F, 0xFF121219, 0xFF1B1B25, 0xFFEEEDF8, 0xFFA3A1B8, 0xFF62607A,
                        0xFFCBC7F7, 0xFF8C86E0, 0xFFE0DEFF, 0xFFFF8FA3),
                new Theme("Void", "Near-black with violet embers",
                        0xFF050407, 0xFF0C0A12, 0xFF15111E, 0xFFEDE8F7, 0xFF9E94B5, 0xFF5E5573,
                        0xFFA98BFF, 0xFF6A48E8, 0xFFC4A8FF, 0xFFFF7A95),
                new Theme("Emerald", "Deep emerald, like light through jade",
                        0xFF030A07, 0xFF07130F, 0xFF0C1E17, 0xFFE5F4EC, 0xFF8DB09F, 0xFF51705F,
                        0xFF1FC287, 0xFF036A49, 0xFF57E3AA, 0xFFFF7A85),
                new Theme("Blood Moon", "Soft crimson on charcoal",
                        0xFF111012, 0xFF19171A, 0xFF242124, 0xFFF4EEEF, 0xFFAFA4A7, 0xFF6E6568,
                        0xFFD65A64, 0xFF9E2E3A, 0xFFE98890, 0xFFF0A866),
                new Theme("Monochrome", "Pure greyscale",
                        0xFF08080A, 0xFF101012, 0xFF19191C, 0xFFF4F4F4, 0xFFA0A0A6, 0xFF606066,
                        0xFFF0F0F0, 0xFF8E8E94, 0xFFFFFFFF, 0xFFFF7A7A),
                new Theme("Gilded Obsidian", "Polished gold on volcanic glass",
                        0xFF070605, 0xFF0E0C09, 0xFF18140E, 0xFFF7EEDB, 0xFFBFAE88, 0xFF75684C,
                        0xFFE4BC5E, 0xFF8C6421, 0xFFFFD98A, 0xFFFF7B6B).gilded());
    }
}
