package me.looky.hunter.util;

public final class AABB {

    public double minX, minY, minZ;
    public double maxX, maxY, maxZ;

    public AABB(double minX, double minY, double minZ,
                double maxX, double maxY, double maxZ) {
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
    }

    public static AABB point(double x, double y, double z) {
        return new AABB(x, y, z, x, y, z);
    }

    public static AABB union(AABB a, AABB b) {
        return new AABB(
                Math.min(a.minX, b.minX), Math.min(a.minY, b.minY), Math.min(a.minZ, b.minZ),
                Math.max(a.maxX, b.maxX), Math.max(a.maxY, b.maxY), Math.max(a.maxZ, b.maxZ));
    }

    public AABB copy() {
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    public void include(AABB other) {
        minX = Math.min(minX, other.minX);
        minY = Math.min(minY, other.minY);
        minZ = Math.min(minZ, other.minZ);
        maxX = Math.max(maxX, other.maxX);
        maxY = Math.max(maxY, other.maxY);
        maxZ = Math.max(maxZ, other.maxZ);
    }

    public AABB expand(double d) {
        minX -= d; minY -= d; minZ -= d;
        maxX += d; maxY += d; maxZ += d;
        return this;
    }

    public AABB expandForEntity(double width, double height) {
        double half = width / 2.0;
        minX -= half; maxX += half;
        minZ -= half; maxZ += half;
        maxY += height;
        return this;
    }

    public boolean contains(double x, double y, double z) {
        return x >= minX && x <= maxX
                && y >= minY && y <= maxY
                && z >= minZ && z <= maxZ;
    }

    public double distanceToPoint(double x, double y, double z) {
        double cx = Math.max(minX, Math.min(x, maxX));
        double cy = Math.max(minY, Math.min(y, maxY));
        double cz = Math.max(minZ, Math.min(z, maxZ));
        return Math.sqrt((cx - x) * (cx - x) + (cy - y) * (cy - y) + (cz - z) * (cz - z));
    }

    public double centerX() {
        return (minX + maxX) / 2.0;
    }

    public double centerY() {
        return (minY + maxY) / 2.0;
    }

    public double centerZ() {
        return (minZ + maxZ) / 2.0;
    }

    @Override
    public String toString() {
        return String.format("[%.2f %.2f %.2f -> %.2f %.2f %.2f]",
                minX, minY, minZ, maxX, maxY, maxZ);
    }
}
