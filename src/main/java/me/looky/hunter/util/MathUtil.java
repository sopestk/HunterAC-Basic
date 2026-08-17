package me.looky.hunter.util;

public final class MathUtil {

    public static final double MINIMUM_ROTATION_DIVISOR = (Math.pow(0.2, 3) * 8.0) * 0.15 - 1e-3;

    private MathUtil() {}

    public static double gcd(double a, double b) {
        if (a < b) {
            double t = a; a = b; b = t;
        }
        while (b > MINIMUM_ROTATION_DIVISOR) {
            double t = a % b;
            a = b;
            b = t;
        }
        return a;
    }

    public static double stepToSensitivity(double step) {
        double f3 = step / 0.15 / 8.0;
        double f = Math.cbrt(f3);
        return (f - 0.2) / 0.6;
    }

    public static double angleBetween(float yaw1, float pitch1, float yaw2, float pitch2) {
        double[] a = direction(yaw1, pitch1);
        double[] b = direction(yaw2, pitch2);
        double dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        dot = Math.max(-1.0, Math.min(1.0, dot));
        return Math.toDegrees(Math.acos(dot));
    }

    public static double[] direction(float yaw, float pitch) {
        double yawRad = Math.toRadians(yaw);
        double pitchRad = Math.toRadians(pitch);
        double xz = Math.cos(pitchRad);
        return new double[]{
                -xz * Math.sin(yawRad),
                -Math.sin(pitchRad),
                xz * Math.cos(yawRad)
        };
    }

    public static double rayIntersectsAABB(double ox, double oy, double oz,
                                           double dx, double dy, double dz,
                                           double minX, double minY, double minZ,
                                           double maxX, double maxY, double maxZ) {
        double tMin = Double.NEGATIVE_INFINITY;
        double tMax = Double.POSITIVE_INFINITY;

        double[] o = {ox, oy, oz};
        double[] d = {dx, dy, dz};
        double[] mins = {minX, minY, minZ};
        double[] maxs = {maxX, maxY, maxZ};

        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1e-12) {
                if (o[i] < mins[i] || o[i] > maxs[i]) return -1;
            } else {
                double inv = 1.0 / d[i];
                double t1 = (mins[i] - o[i]) * inv;
                double t2 = (maxs[i] - o[i]) * inv;
                if (t1 > t2) {
                    double t = t1; t1 = t2; t2 = t;
                }
                tMin = Math.max(tMin, t1);
                tMax = Math.min(tMax, t2);
                if (tMin > tMax) return -1;
            }
        }
        if (tMax < 0) return -1;
        return Math.max(tMin, 0.0);
    }
}
