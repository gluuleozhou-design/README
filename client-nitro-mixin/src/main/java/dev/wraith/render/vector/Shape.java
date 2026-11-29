package dev.wraith.render.vector;

import java.util.List;

/** A filled vector picture: its parts, drawn in order (later parts on top). */
public final class Shape {
    public final List<Part> parts;

    Shape(List<Part> parts) { this.parts = List.copyOf(parts); }
}
