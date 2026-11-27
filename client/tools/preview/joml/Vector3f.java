package org.joml;
public class Vector3f {
    public float x, y, z;
    public Vector3f() {}
    public Vector3f(float x, float y, float z) { this.x = x; this.y = y; this.z = z; }
    public Vector3f normalize() { float l = (float) Math.sqrt(x * x + y * y + z * z); if (l > 0) { x /= l; y /= l; z /= l; } return this; }
    public Vector3f set(float x, float y, float z) { this.x = x; this.y = y; this.z = z; return this; }
    public float x() { return x; } public float y() { return y; } public float z() { return z; }
}
