package org.joml;
/** Only rotations about Z matter for the GUI; stored as an angle (radians) per axis, applied Z only. */
public class Quaternionf {
    public float ax, ay, az;
    public Quaternionf() {}
    public Quaternionf rotateY(float a) { ay += a; return this; }
    public Quaternionf rotateX(float a) { ax += a; return this; }
    public Quaternionf rotateZ(float a) { az += a; return this; }
    public Quaternionf rotationYXZ(float a, float b, float c) { ay = a; ax = b; az = c; return this; }
}
