package me.looky.hunter.tracker;

import me.looky.hunter.util.AABB;

public final class ClientEntity {

    private static final int LERP_STEPS = 3;

    public double curX, curY, curZ;

    public double prevX, prevY, prevZ;

    public double targetX, targetY, targetZ;
    public int interpSteps = 0;

    public long lastUpdateTick;

    private static final class InterpState {
        final AABB start;
        final double tx, ty, tz;
        final long updateTick;
        int lowSteps;

        InterpState(AABB start, double tx, double ty, double tz, long updateTick) {
            this.start = start;
            this.tx = tx;
            this.ty = ty;
            this.tz = tz;
            this.updateTick = updateTick;
        }

        private AABB boxAt(int k) {
            double f = Math.min(1.0, k / (double) LERP_STEPS);
            return new AABB(
                    start.minX + (tx - start.minX) * f,
                    start.minY + (ty - start.minY) * f,
                    start.minZ + (tz - start.minZ) * f,
                    start.maxX + (tx - start.maxX) * f,
                    start.maxY + (ty - start.maxY) * f,
                    start.maxZ + (tz - start.maxZ) * f);
        }

        AABB possible(long serverNow) {
            int high = (int) Math.max(lowSteps,
                    Math.min(LERP_STEPS, serverNow - updateTick + 1));
            AABB box = boxAt(lowSteps);
            box.include(boxAt(high));
            return box;
        }

        void confirmTick() {
            lowSteps = Math.min(LERP_STEPS, lowSteps + 1);
        }
    }

    private InterpState oldState;

    private InterpState newState;

    public ClientEntity(double x, double y, double z, long tick) {
        curX = prevX = targetX = x;
        curY = prevY = targetY = y;
        curZ = prevZ = targetZ = z;
        lastUpdateTick = tick;
        newState = new InterpState(AABB.point(x, y, z), x, y, z, tick);
        newState.lowSteps = LERP_STEPS;
    }

    public void teleport(double x, double y, double z, long tick) {
        targetX = x;
        targetY = y;
        targetZ = z;
        interpSteps = LERP_STEPS;
        lastUpdateTick = tick;
        pushBoxUpdate(x, y, z, tick);
    }

    public void relMove(double dx, double dy, double dz, long tick) {
        targetX += dx;
        targetY += dy;
        targetZ += dz;
        interpSteps = LERP_STEPS;
        lastUpdateTick = tick;
        pushBoxUpdate(targetX, targetY, targetZ, tick);
    }

    private void pushBoxUpdate(double tx, double ty, double tz, long tick) {

        AABB start = newState.possible(tick);
        if (oldState != null) start.include(oldState.possible(tick));
        oldState = newState;
        newState = new InterpState(start, tx, ty, tz, tick);
    }

    public void tick(long serverNow, long ackedTick) {
        prevX = curX;
        prevY = curY;
        prevZ = curZ;
        if (interpSteps > 0) {
            curX += (targetX - curX) / interpSteps;
            curY += (targetY - curY) / interpSteps;
            curZ += (targetZ - curZ) / interpSteps;
            interpSteps--;
        }

        maybeDropOld(ackedTick);
        if (oldState != null) {
            oldState.confirmTick();

            newState.start.include(oldState.possible(serverNow));
        } else {
            newState.confirmTick();
        }
    }

    private void maybeDropOld(long ackedTick) {

        if (oldState != null && ackedTick > newState.updateTick) {
            oldState = null;
        }
    }

    public AABB possiblePositionBox(long ackedTick, long serverNow) {
        maybeDropOld(ackedTick);
        AABB box = newState.possible(serverNow);
        if (oldState != null) box.include(oldState.possible(serverNow));
        return box;
    }

    public double bearingUncertaintyDeg(double eyeX, double eyeZ, long ackedTick, long serverNow) {
        AABB box = possiblePositionBox(ackedTick, serverNow);
        double centerBearing = bearingTo(box.centerX() - eyeX, box.centerZ() - eyeZ);
        double worst = 0;
        for (double bx : new double[]{box.minX, box.maxX}) {
            for (double bz : new double[]{box.minZ, box.maxZ}) {
                double dx = bx - eyeX, dz = bz - eyeZ;
                if (dx * dx + dz * dz < 1e-6) return MAX_BEARING_UNCERTAINTY;
                double diff = Math.abs(wrapDeg(bearingTo(dx, dz) - centerBearing));
                if (diff > worst) worst = diff;
            }
        }
        return Math.min(worst, MAX_BEARING_UNCERTAINTY);
    }

    public static final double MAX_BEARING_UNCERTAINTY = 8.0;

    private static double bearingTo(double dx, double dz) {
        return Math.toDegrees(Math.atan2(-dx, dz));
    }

    private static double wrapDeg(double d) {
        d %= 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }
}
