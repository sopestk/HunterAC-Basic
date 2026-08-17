package me.looky.hunter.checks.combat.simulation;

import me.looky.hunter.HunterPlugin;
import me.looky.hunter.check.Check;
import me.looky.hunter.player.PlayerData;
import me.looky.hunter.player.PlayerData.PendingAttack;
import me.looky.hunter.util.AABB;
import me.looky.hunter.util.MathUtil;
import me.looky.hunter.util.RunningMode;

public final class SimulationCheck extends Check {

    private static final long EVIDENCE_MS = 1500;

    public SimulationCheck(HunterPlugin plugin, PlayerData data) {
        super(plugin, data, "Simulation", "simulation");
    }

    private boolean hit(String subName, boolean cancel, String info) {
        return flag(subName, EVIDENCE_MS, cancel, info);
    }

    // order

    public boolean onAttack() {
        if (!isEnabled("order")) return false;
        boolean cancel = false;
        if (data.pendingSwing) {

            cancel = hit("Order", true, "attack chained without swing");
        }
        data.pendingSwing = true;
        return cancel;
    }

    public void onSwing() {
        data.pendingSwing = false;
    }

    // multi

    public boolean onAttack(int entityId) {
        if (!isEnabled("multi")) return false;

        boolean cancel = false;
        if (data.attackedThisTick && entityId != data.lastAttackedEntityThisTick) {
            data.distinctTargetsThisTick++;
            cancel = hit("MultiInteract", true,
                    "attacked " + (data.distinctTargetsThisTick + 1) + " entities in one tick");
        }
        data.attackedThisTick = true;
        data.attacksThisTick++;
        data.lastAttackedEntityThisTick = entityId;
        return cancel;
    }

    // fov

    public void onJudge(PendingAttack pa, float[][] looks, double[] eyeHeights) {
        if (!isEnabled("fov")) return;

        double multiplier = 1.5;
        double slackDeg = 10.0;

        double cx = pa.box.centerX();
        double cy = pa.box.centerY();
        double cz = pa.box.centerZ();

        double halfW = Math.max(pa.box.maxX - pa.box.minX, pa.box.maxZ - pa.box.minZ) / 2.0;
        double halfH = (pa.box.maxY - pa.box.minY) / 2.0;
        double halfDiag = Math.hypot(halfW, halfH);

        double bestErr = Double.MAX_VALUE;
        double bestAllowed = 0;
        double bestDist = 0;

        for (double eye : eyeHeights) {
            double ex = pa.x, ey = pa.y + eye, ez = pa.z;
            double dx = cx - ex, dy = cy - ey, dz = cz - ez;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist < 1.0) return;

            double angularRadius = Math.toDegrees(Math.atan(halfDiag / dist));
            double allowed = angularRadius * multiplier + slackDeg;

            dx /= dist; dy /= dist; dz /= dist;

            for (float[] rot : looks) {
                double[] look = MathUtil.direction(rot[0], rot[1]);
                double dot = Math.max(-1, Math.min(1, look[0] * dx + look[1] * dy + look[2] * dz));
                double err = Math.toDegrees(Math.acos(dot));
                if (err < bestErr) {
                    bestErr = err;
                    bestAllowed = allowed;
                    bestDist = dist;
                }
            }
        }

        if (bestErr == Double.MAX_VALUE) return;

        if (plugin.getConfig().getBoolean("debug", false)) {
            plugin.getLogger().info(String.format(
                    "[fov-debug] %s | err=%.1f° allowed=%.1f° dist=%.2f",
                    data.getPlayer().getName(), bestErr, bestAllowed, bestDist));
        }

        if (bestErr > bestAllowed) {
            bufferUp(1);
            if (buffer >= 2) {
                hit("Fov", true, String.format(
                        "attacked target %.1f° outside view (allowed %.1f°, dist %.2f)",
                        bestErr, bestAllowed, bestDist));
                bufferDown(1);
            }
        } else {
            bufferDown(0.25);
        }
    }

    // post

    private boolean movedThisTick = false;

    private boolean exemptThisTick = false;

    private boolean sentFlying = false;
    private String pendingAction = null;
    private int legacyStreak = 0;

    public void onMovement() {
        movedThisTick = true;
        sentFlying = true;
        pendingAction = null;
    }

    public void onTickEnd() {
        movedThisTick = false;
        exemptThisTick = false;

        sentFlying = false;
        pendingAction = null;
    }

    public void onAction(String name) {
        if (!isEnabled("post") || exemptThisTick) return;

        if (data.tickEndSeen) {
            if (movedThisTick) {
                hit("Post", false, String.format("%s sent after movement, before tick end", name));
                movedThisTick = false;
            }
        } else {
            if (sentFlying && pendingAction == null) {
                pendingAction = name;
            }
        }
    }

    public void onPong() {
        if (data.tickEndSeen) return;
        exemptThisTick = false;
        if (!isEnabled("post")) {
            sentFlying = false;
            pendingAction = null;
            return;
        }
        if (sentFlying && pendingAction != null) {
            legacyStreak++;
            if (legacyStreak >= 2) {
                hit("Post", false, String.format(
                        "%s sent after movement, before tick boundary (streak %d)",
                        pendingAction, legacyStreak));
                legacyStreak = 0;
            }
        } else if (pendingAction == null && sentFlying) {
            legacyStreak = Math.max(0, legacyStreak - 1);
        }
        sentFlying = false;
        pendingAction = null;
    }

    public void onExempt() {
        exemptThisTick = true;
        movedThisTick = false;
        sentFlying = false;
        pendingAction = null;
    }

    // aim

    private static final int MODE_WINDOW = 60;
    private static final int MODE_MIN_SAMPLES = 20;
    private static final int MODE_MIN_COUNT = 12;

    private static final double HARMONIC_TOL = 0.03;
    private static final double MAX_ANALYZED_DELTA = 8;

    private final RunningMode yawDivisors = new RunningMode(MODE_WINDOW);
    private final RunningMode pitchDivisors = new RunningMode(MODE_WINDOW);

    private double stepYaw = -1;
    private double stepPitch = -1;

    private float lastDeltaYaw;
    private float lastDeltaPitch;

    private int invalidStreak = 0;

    private int subMinimumStreak = 0;

    private int rotationCounter = 0;

    private static final int RECENT = 8;
    private final double[] recentYaw = new double[RECENT];
    private final double[] recentPitch = new double[RECENT];
    private int recentYawCount = 0;
    private int recentPitchCount = 0;
    private int cinematicVetoes = 0;

    private static final long AIM_COMBAT_MS = 2000;
    private boolean aimCalibrated = false;

    private void resetAimCalibration() {
        yawDivisors.clear();
        pitchDivisors.clear();
        stepYaw = -1;
        stepPitch = -1;
        invalidStreak = 0;
        subMinimumStreak = 0;
        recentYawCount = 0;
        recentPitchCount = 0;
        lastDeltaYaw = 0;
        lastDeltaPitch = 0;
        aimCalibrated = false;
    }

    private static boolean looksSmoothed(double[] ring, int count) {
        int m = Math.min(RECENT, count);
        if (m < 6) return false;
        double[] v = new double[m];
        for (int i = 0; i < m; i++) {
            v[i] = ring[(count - m + i) % RECENT];
        }
        int flips = 0;
        double sumAbs = 0, sumJerk = 0;
        for (int i = 0; i < m; i++) sumAbs += Math.abs(v[i]);
        for (int i = 1; i < m; i++) {
            if (Math.signum(v[i]) != Math.signum(v[i - 1])) flips++;
        }
        for (int i = 2; i < m; i++) {
            sumJerk += Math.abs(v[i] - 2 * v[i - 1] + v[i - 2]);
        }
        double meanAbs = sumAbs / m;
        if (meanAbs < 1e-4) return false;
        double jerkRatio = (sumJerk / (m - 2)) / meanAbs;
        return flips <= 1 && jerkRatio < 0.4;
    }

    public void onRotation(float deltaYaw, float deltaPitch) {
        if (!isEnabled("aim")) return;

        boolean inCombat = data.lastTargetId != -1
                && System.currentTimeMillis() - data.lastAttackTimeMs <= AIM_COMBAT_MS;
        if (!inCombat && aimCalibrated) {
            resetAimCalibration();
        }
        aimCalibrated = inCombat;

        float dYaw = Math.abs(deltaYaw);
        float dPitch = Math.abs(deltaPitch);

        if (dYaw > 0) recentYaw[recentYawCount++ % RECENT] = deltaYaw;
        if (dPitch > 0) recentPitch[recentPitchCount++ % RECENT] = deltaPitch;
        boolean cinematicYaw = looksSmoothed(recentYaw, recentYawCount);
        boolean cinematicPitch = looksSmoothed(recentPitch, recentPitchCount);

        boolean subMinimum = false;
        if (dYaw > 0 && dYaw < 5 && lastDeltaYaw > 0 && lastDeltaYaw < 5) {
            double div = MathUtil.gcd(dYaw, lastDeltaYaw);
            if (div > MathUtil.MINIMUM_ROTATION_DIVISOR) {
                yawDivisors.add(div);
            } else if (dYaw > 0.05 && !cinematicYaw) {
                subMinimum = true;
            } else if (dYaw > 0.05) {
                cinematicVetoes++;
            }
        }
        if (dPitch > 0 && dPitch < 5 && lastDeltaPitch > 0 && lastDeltaPitch < 5) {
            double div = MathUtil.gcd(dPitch, lastDeltaPitch);
            if (div > MathUtil.MINIMUM_ROTATION_DIVISOR) {
                pitchDivisors.add(div);
            } else if (dPitch > 0.05 && !cinematicPitch) {
                subMinimum = true;
            } else if (dPitch > 0.05) {
                cinematicVetoes++;
            }
        }

        if (subMinimum) {
            subMinimumStreak++;
            int minSub = 5;
            if (subMinimumStreak >= minSub && inCombat) {
                hit("Aim", false, String.format(
                        "incommensurate rotations: gcd below minimum sensitivity step, streak=%d",
                        subMinimumStreak));
                subMinimumStreak = 0;
            }
        } else if (dYaw > 0.05 || dPitch > 0.05) {
            subMinimumStreak = Math.max(0, subMinimumStreak - 1);
        }

        if (yawDivisors.size() >= MODE_MIN_SAMPLES) {
            double[] mode = yawDivisors.getMode();
            if (mode != null && mode[1] >= MODE_MIN_COUNT) stepYaw = mode[0];
        }
        if (pitchDivisors.size() >= MODE_MIN_SAMPLES) {
            double[] mode = pitchDivisors.getMode();
            if (mode != null && mode[1] >= MODE_MIN_COUNT) stepPitch = mode[0];
        }

        double step = trueStep();

        boolean invalid = false;
        String detail = null;

        double tolerance = 0.2;

        if (step > MathUtil.MINIMUM_ROTATION_DIVISOR) {
            if (dPitch > step * 0.5 && dPitch < MAX_ANALYZED_DELTA) {
                double dots = dPitch / step;
                if (offGrid(dPitch, step) > tolerance) {
                    if (cinematicPitch) {
                        cinematicVetoes++;
                    } else {
                        invalid = true;
                        detail = String.format("pitch %.4f° off-grid (step %.4f°, %.2f dots)",
                                dPitch, step, dots);
                    }
                }
            }
            if (!invalid && dYaw > step * 0.5 && dYaw < MAX_ANALYZED_DELTA) {
                double dots = dYaw / step;
                if (offGrid(dYaw, step) > tolerance) {
                    if (cinematicYaw) {
                        cinematicVetoes++;
                    } else {
                        invalid = true;
                        detail = String.format("yaw %.4f° off-grid (step %.4f°, %.2f dots)",
                                dYaw, step, dots);
                    }
                }
            }
        }

        if (invalid) {
            invalidStreak++;
            int minStreak = 3;
            if (invalidStreak >= minStreak && inCombat) {
                hit("Aim", false, detail + ", streak=" + invalidStreak);
                invalidStreak = 0;
            }
        } else if (dYaw > 0 || dPitch > 0) {
            invalidStreak = Math.max(0, invalidStreak - 1);
        }

        lastDeltaYaw = dYaw;
        lastDeltaPitch = dPitch;

        if (plugin.getConfig().getBoolean("debug", false) && ++rotationCounter % 40 == 0) {
            double ts = trueStep();
            plugin.getLogger().info(String.format(
                    "[aim-telemetry] %s | stepYaw=%s stepPitch=%s trueStep=%s%s | dYaw=%.4f (%s) dPitch=%.4f (%s) | samplesYaw=%d samplesPitch=%d | invalidStreak=%d subMinStreak=%d",
                    data.getPlayer().getName(),
                    stepYaw > 0 ? String.format("%.5f", stepYaw) : "uncalibrated",
                    stepPitch > 0 ? String.format("%.5f", stepPitch) : "uncalibrated",
                    ts > 0 ? String.format("%.5f", ts) : "uncalibrated",
                    axisNote(),
                    dYaw, gridNote(dYaw, ts),
                    dPitch, gridNote(dPitch, ts),
                    yawDivisors.size(), pitchDivisors.size(),
                    invalidStreak, subMinimumStreak)
                    + String.format(" cinematicVetoes=%d%s%s", cinematicVetoes,
                            cinematicYaw ? " [cinYaw]" : "", cinematicPitch ? " [cinPitch]" : ""));
        }
    }

    public double calibratedStep() {
        double step = trueStep();
        return step > MathUtil.MINIMUM_ROTATION_DIVISOR ? step : -1;
    }

    private String axisNote() {
        if (stepYaw <= 0 || stepPitch <= 0) return "";
        if (stepYaw == stepPitch) return " [axes=equal]";
        double lo = Math.min(stepYaw, stepPitch);
        double hi = Math.max(stepYaw, stepPitch);
        long ratio = Math.round(hi / lo);
        if (ratio >= 2 && Math.abs(hi - ratio * lo) / hi < HARMONIC_TOL) {
            return String.format(" [axes=HARMONIC %dx]", ratio);
        }
        String dirty = stepYaw < stepPitch ? "yaw" : "pitch";
        return String.format(" [axes=MISMATCH, %s занижен на %.3f%%]",
                dirty, (hi - lo) / hi * 100.0);
    }

    private String gridNote(double delta, double step) {
        if (step <= MathUtil.MINIMUM_ROTATION_DIVISOR || delta <= step * 0.5
                || delta >= MAX_ANALYZED_DELTA) {
            return "n/a";
        }
        return String.format("%.2f dots, off=%.3f", delta / step, offGrid(delta, step));
    }

    private double trueStep() {
        if (stepYaw <= 0) return stepPitch;
        if (stepPitch <= 0) return stepYaw;

        double lo = Math.min(stepYaw, stepPitch);
        double hi = Math.max(stepYaw, stepPitch);

        long ratio = Math.round(hi / lo);
        if (ratio >= 2 && Math.abs(hi - ratio * lo) / hi < HARMONIC_TOL) return lo;

        return hi;
    }

    private double offGrid(double delta, double step) {
        double dots = delta / step;
        double off = Math.abs(dots - Math.round(dots));
        if (Math.abs(off - 0.5) < HARMONIC_TOL) {
            double halved = delta / (step * 0.5);
            if (Math.abs(halved - Math.round(halved)) < HARMONIC_TOL) {
                return 0;
            }
        }
        return off;
    }

    @Override
    public void onClientTickEnd() {
        if (!isEnabled("order")) {
            data.pendingSwing = false;
            return;
        }
        if (data.pendingSwing) {
            hit("Order", true, "no swing after attack (NoSwing)");
            data.pendingSwing = false;
        }
    }
}
