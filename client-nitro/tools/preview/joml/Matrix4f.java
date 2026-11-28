package org.joml;
/** Column-major like JOML: mCR (m30 = x translation). Enough for 2D GUI transforms. */
public class Matrix4f {
    public float m00 = 1, m01, m02, m03, m10, m11 = 1, m12, m13, m20, m21, m22 = 1, m23, m30, m31, m32, m33 = 1;
    public float m00() { return m00; }
    public float m01() { return m01; }
    public float m02() { return m02; }
    public float m03() { return m03; }
    public float m10() { return m10; }
    public float m11() { return m11; }
    public float m12() { return m12; }
    public float m13() { return m13; }
    public float m20() { return m20; }
    public float m21() { return m21; }
    public float m22() { return m22; }
    public float m23() { return m23; }
    public float m30() { return m30; }
    public float m31() { return m31; }
    public float m32() { return m32; }
    public float m33() { return m33; }
    public Matrix4f() {}
    public Matrix4f(Matrix4f m) { set(m); }
    public Matrix4f set(Matrix4f o) {
        m00 = o.m00; m01 = o.m01; m02 = o.m02; m03 = o.m03; m10 = o.m10; m11 = o.m11; m12 = o.m12; m13 = o.m13;
        m20 = o.m20; m21 = o.m21; m22 = o.m22; m23 = o.m23; m30 = o.m30; m31 = o.m31; m32 = o.m32; m33 = o.m33; return this;
    }
    public Matrix4f identity() { set(new Matrix4f()); return this; }
    public Matrix4f translate(float x, float y, float z) {
        m30 += m00 * x + m10 * y + m20 * z; m31 += m01 * x + m11 * y + m21 * z; m32 += m02 * x + m12 * y + m22 * z; m33 += m03 * x + m13 * y + m23 * z; return this;
    }
    public Matrix4f scale(float x, float y, float z) {
        m00 *= x; m01 *= x; m02 *= x; m03 *= x; m10 *= y; m11 *= y; m12 *= y; m13 *= y; m20 *= z; m21 *= z; m22 *= z; m23 *= z; return this;
    }
    public Matrix4f scale(float s) { return scale(s, s, s); }
    public Matrix4f mul(Matrix4f r) {
        Matrix4f l = new Matrix4f(this);
        m00 = l.m00 * r.m00 + l.m10 * r.m01 + l.m20 * r.m02 + l.m30 * r.m03;
        m01 = l.m01 * r.m00 + l.m11 * r.m01 + l.m21 * r.m02 + l.m31 * r.m03;
        m02 = l.m02 * r.m00 + l.m12 * r.m01 + l.m22 * r.m02 + l.m32 * r.m03;
        m03 = l.m03 * r.m00 + l.m13 * r.m01 + l.m23 * r.m02 + l.m33 * r.m03;
        m10 = l.m00 * r.m10 + l.m10 * r.m11 + l.m20 * r.m12 + l.m30 * r.m13;
        m11 = l.m01 * r.m10 + l.m11 * r.m11 + l.m21 * r.m12 + l.m31 * r.m13;
        m12 = l.m02 * r.m10 + l.m12 * r.m11 + l.m22 * r.m12 + l.m32 * r.m13;
        m13 = l.m03 * r.m10 + l.m13 * r.m11 + l.m23 * r.m12 + l.m33 * r.m13;
        m20 = l.m00 * r.m20 + l.m10 * r.m21 + l.m20 * r.m22 + l.m30 * r.m23;
        m21 = l.m01 * r.m20 + l.m11 * r.m21 + l.m21 * r.m22 + l.m31 * r.m23;
        m22 = l.m02 * r.m20 + l.m12 * r.m21 + l.m22 * r.m22 + l.m32 * r.m23;
        m23 = l.m03 * r.m20 + l.m13 * r.m21 + l.m23 * r.m22 + l.m33 * r.m23;
        m30 = l.m00 * r.m30 + l.m10 * r.m31 + l.m20 * r.m32 + l.m30 * r.m33;
        m31 = l.m01 * r.m30 + l.m11 * r.m31 + l.m21 * r.m32 + l.m31 * r.m33;
        m32 = l.m02 * r.m30 + l.m12 * r.m31 + l.m22 * r.m32 + l.m32 * r.m33;
        m33 = l.m03 * r.m30 + l.m13 * r.m31 + l.m23 * r.m32 + l.m33 * r.m33;
        return this;
    }
    public Matrix4f rotate(Object q) {
        if (!(q instanceof Quaternionf qf) || qf.az == 0f) return this;
        float c = (float) Math.cos(qf.az), s = (float) Math.sin(qf.az);
        Matrix4f r = new Matrix4f(); r.m00 = c; r.m01 = s; r.m10 = -s; r.m11 = c;
        return mul(r);
    }
    public Vector3f transformPosition(Vector3f v) { return transformPosition(v.x, v.y, v.z, v); }
    public Vector3f transformPosition(float x, float y, float z, Vector3f d) {
        float nx = m00 * x + m10 * y + m20 * z + m30, ny = m01 * x + m11 * y + m21 * z + m31, nz = m02 * x + m12 * y + m22 * z + m32;
        d.x = nx; d.y = ny; d.z = nz; return d;
    }
    public Matrix4f get(Matrix4f d) { return d.set(this); }
}
