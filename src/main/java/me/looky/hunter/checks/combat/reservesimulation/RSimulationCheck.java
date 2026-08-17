package me.looky.hunter.checks.combat.reservesimulation;

import me.looky.hunter.HunterPlugin;
import me.looky.hunter.check.Check;
import me.looky.hunter.player.PlayerData;
import me.looky.hunter.tracker.ClientEntity;
import me.looky.hunter.tracker.EntityTracker.HitboxSnapshot;
import me.looky.hunter.util.MathUtil;

public final class RSimulationCheck extends Check {

    public RSimulationCheck(HunterPlugin plugin, PlayerData data) {
        super(plugin, data, "RSimulation", "rsimulation");
    }

    private boolean hit(String subName, long evidenceMs, String info) {
        return flag(subName, evidenceMs, false, info);
    }

    @Override
    public void onClientTickEnd() {
        mimicTick();
        trackTick();
        cycleTick();
    }

    // mimic


    private static final int mimicWINDOW = 36;
    private static final int mimicMAX_LAG = 4;

    private static final int MIN_FILL = 19;

    private static final int SHORT_WINDOW = 24;
    private static final double SHORT_PENALTY = 0.07;

    private static final double[] SPEEDS = {3, 5, 8, 10, 12, 15, 20, 25, 30, 40, 60, 180};
    private static final double[] FACTORS = {0.15, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0};

    private static final double MIN_TARGET_GAIN = 0.35;

    private static final double MAX_EVIDENCE_RESIDUAL = 2.5;

    private static final double FALLBACK_SIGMA = 2.0;

    private static final double SIGMA_HALF_CONFIDENCE = 1.2;

    private static final double MAX_SIGMA_RELIEF = 0.8;

    private static final double SLUGGISH_TIER1_RSQ = 0.88;

    private static final double SLUGGISH_TIGHT_RESIDUAL = 1.45;
    private static final double SLUGGISH_TIGHT_RSQ = 0.60;
    private static final int SLUGGISH_TIGHT_RUN = 3;
    private int tightRun = 0;

    private final double[] bearings = new double[mimicWINDOW];

    private final double[] bearingSigmas = new double[mimicWINDOW];
    private final double[] yaws = new double[mimicWINDOW];
    private final double[] targetXs = new double[mimicWINDOW];
    private final double[] targetZs = new double[mimicWINDOW];
    private final double[] playerXs = new double[mimicWINDOW];
    private final double[] playerZs = new double[mimicWINDOW];
    private int mimicIndex = 0;
    private int mimicFilled = 0;

    private double mimicLastBearing = Double.NaN;
    private int mimicLastTarget = -1;
    private int mimicEvaluateCooldown = 0;

    private final java.util.ArrayDeque<double[]> accWindows = new java.util.ArrayDeque<>();

    private double llr = 0;
    private int llrWindows = 0;
    private static final double LLR_FLAG = 9.5;
    private static final double LLR_FLOOR = -8;

    

    private static double mimicWrap(double d) {
        d %= 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }

    private double at(double[] buf, int t) {
        return buf[((mimicIndex - mimicFilled + t) % mimicWINDOW + mimicWINDOW) % mimicWINDOW];
    }

    private double bearingAt(int t) {
        return at(bearings, t);
    }

    private double yawAt(int t) {
        return at(yaws, t);
    }
    private void mimicTick() {
        if (!isEnabled("arprediction")) return;

        long combatMs = 3000;
        if (data.lastTargetId == -1
                || System.currentTimeMillis() - data.lastAttackTimeMs > combatMs) {
            mimicReset();
            return;
        }
        if (data.lastTargetId != mimicLastTarget) {

            resetRing();
            mimicLastTarget = data.lastTargetId;
        }
        if (!data.hasPosition || !data.hasRotation) return;

        double tx, tz, sigma;
        ClientEntity ce = data.clientEntities.get(data.lastTargetId);
        if (ce != null) {
            tx = ce.curX;
            tz = ce.curZ;

            sigma = ce.bearingUncertaintyDeg(data.x, data.z, data.lastAckedTick,
                    plugin.getEntityTracker().getCurrentTick());
        } else {
            HitboxSnapshot[] h = plugin.getEntityTracker().getHistory(data.lastTargetId);
            if (h.length == 0) return;
            tx = h[h.length - 1].x();
            tz = h[h.length - 1].z();

            sigma = FALLBACK_SIGMA;
        }

        double dx = tx - data.x;
        double dz = tz - data.z;
        if (dx * dx + dz * dz < 0.25) return;
        double bearing = Math.toDegrees(Math.atan2(-dx, dz));

        if (!Double.isNaN(mimicLastBearing) && Math.abs(mimicWrap(bearing - mimicLastBearing)) > 60) {
            resetRing();
        }

        bearings[mimicIndex] = bearing;
        bearingSigmas[mimicIndex] = sigma;
        yaws[mimicIndex] = data.yaw;
        targetXs[mimicIndex] = tx;
        targetZs[mimicIndex] = tz;
        playerXs[mimicIndex] = data.x;
        playerZs[mimicIndex] = data.z;
        mimicIndex = (mimicIndex + 1) % mimicWINDOW;
        if (mimicFilled < mimicWINDOW) mimicFilled++;

        if (mimicFilled >= MIN_FILL && mimicEvaluateCooldown-- <= 0) {
            mimicEvaluate();
            mimicEvaluateCooldown = 5;
        }

        mimicLastBearing = bearing;
    }

    private double targetOnlySignal(int n) {
        double sum = 0;
        int count = 0;
        for (int t = 1; t < n; t++) {
            int i = t + mimicMAX_LAG;
            double px = at(playerXs, i - 1), pz = at(playerZs, i - 1);
            double b1 = Math.toDegrees(Math.atan2(-(at(targetXs, i) - px), at(targetZs, i) - pz));
            double b0 = Math.toDegrees(Math.atan2(-(at(targetXs, i - 1) - px), at(targetZs, i - 1) - pz));
            double d = Math.abs(mimicWrap(b1 - b0));
            if (d < 45) {
                sum += d;
                count++;
            }
        }
        return count > 0 ? sum / count : 0;
    }

    private void mimicEvaluate() {
        int n = mimicFilled - mimicMAX_LAG - 1;
        if (n < MIN_FILL - mimicMAX_LAG - 1) return;

        double activity = 0, signal = 0, actMean = 0;
        double[] actuals = new double[n];
        for (int t = 0; t < n; t++) {
            int i = t + mimicMAX_LAG + 1;
            double actual = mimicWrap(yawAt(i) - yawAt(i - 1));
            actuals[t] = actual;
            activity += Math.abs(actual);
            signal += Math.abs(mimicWrap(bearingAt(i) - bearingAt(i - 1)));
            actMean += actual;
        }
        activity /= n;
        signal /= n;
        actMean /= n;
        double minActivity = 1.0;
        if (activity < minActivity || signal < minActivity * 0.5) return;

        double targetSignal = targetOnlySignal(n);
        double minTargetSignal = 1.8;
        boolean targetMoves = targetSignal >= minTargetSignal;

        double ssTot = 0;
        for (double a : actuals) ssTot += (a - actMean) * (a - actMean);
        if (ssTot < 1e-6) return;

        double sigma = 0;
        for (int t = 0; t < n; t++) sigma += at(bearingSigmas, t + mimicMAX_LAG + 1);
        sigma /= n;
        double confidence = 1.0 / (1.0 + sigma / SIGMA_HALF_CONFIDENCE);
        double sigmaRelief = Math.min(sigma, MAX_SIGMA_RELIEF);

        double step = data.simulation.calibratedStep();

        double bestResidual = Double.MAX_VALUE;
        double bestRsq = 0;
        int bestLag = -1;
        String bestModel = "";

        boolean bestAggressive = false;

        int bestFam = -1;
        double bestParam = 0;

        boolean bestQuantized = false;
        double quantGain = 0;

        for (int lag = 0; lag <= mimicMAX_LAG; lag++) {
            double[] required = new double[n];
            for (int t = 0; t < n; t++) {
                int i = t + mimicMAX_LAG + 1;

                required[t] = mimicWrap(bearingAt(i - lag) - yawAt(i - 1));
            }

            for (int model = 0; model < SPEEDS.length + FACTORS.length; model++) {
                double sq = 0;
                double sqQuant = 0;
                for (int t = 0; t < n; t++) {
                    double predicted;
                    if (model < SPEEDS.length) {
                        double sp = SPEEDS[model];
                        predicted = Math.max(-sp, Math.min(sp, required[t]));
                    } else {
                        predicted = FACTORS[model - SPEEDS.length] * required[t];
                    }
                    double r = actuals[t] - predicted;
                    sq += r * r;
                    if (step > 0) {

                        double rq = actuals[t] - Math.round(predicted / step) * step;
                        sqQuant += rq * rq;
                    }
                }
                boolean quantWins = step > 0 && sqQuant < sq;
                double useSq = quantWins ? sqQuant : sq;
                double std = Math.sqrt(useSq / n);
                if (std < bestResidual) {
                    bestResidual = std;
                    bestRsq = 1.0 - useSq / ssTot;
                    bestLag = lag;
                    bestQuantized = quantWins;
                    quantGain = step > 0 ? Math.sqrt(sq / n) - Math.sqrt(sqQuant / n) : 0;
                    if (model < SPEEDS.length) {
                        bestModel = String.format("linear %.0f°/t", SPEEDS[model]);
                        bestAggressive = SPEEDS[model] >= 8;
                        bestFam = 0;
                        bestParam = SPEEDS[model];
                    } else {
                        double k = FACTORS[model - SPEEDS.length];
                        bestModel = String.format("lerp k=%.2f", k);
                        bestAggressive = k >= 0.4;
                        bestFam = 1;
                        bestParam = k;
                    }
                }
            }

            int m = n - 1;
            if (m >= 8) {
                double sxx = 0, sxz = 0, szz = 0, sxy = 0, szy = 0, sy = 0;
                for (int t = 1; t < n; t++) {
                    double r = required[t], p = actuals[t - 1], d = actuals[t];
                    sxx += r * r;
                    sxz += r * p;
                    szz += p * p;
                    sxy += r * d;
                    szy += p * d;
                    sy += d;
                }
                double det = sxx * szz - sxz * sxz;
                if (det > 1e-9 && szz > 1e-9) {
                    double alpha = (sxy * szz - szy * sxz) / det;
                    double beta = (szy * sxx - sxy * sxz) / det;
                    if (alpha >= 0.05 && alpha <= 1.2 && beta >= -0.3 && beta <= 0.95) {
                        double meanSub = sy / m;
                        double ssTotSub = 0, sqAr = 0, sqMom = 0;
                        double beta0 = szy / szz;
                        for (int t = 1; t < n; t++) {
                            double d = actuals[t];
                            ssTotSub += (d - meanSub) * (d - meanSub);
                            double rAr = d - (alpha * required[t] + beta * actuals[t - 1]);
                            sqAr += rAr * rAr;
                            double rM = d - beta0 * actuals[t - 1];
                            sqMom += rM * rM;
                        }
                        if (ssTotSub > 1e-6) {
                            double rsqAr = 1.0 - sqAr / ssTotSub;
                            double rsqMom = 1.0 - sqMom / ssTotSub;
                            double gain = rsqAr - rsqMom;
                            double std = Math.sqrt(sqAr / m);

                            if (gain >= MIN_TARGET_GAIN && std < bestResidual) {
                                bestResidual = std;
                                bestRsq = rsqAr;
                                bestLag = lag;
                                bestModel = String.format("ar a=%.2f b=%.2f gain=%.2f",
                                        alpha, beta, gain);

                                bestAggressive = alpha / (1 - beta) >= 0.4;
                                bestFam = 2;
                                bestParam = alpha / (1 - beta);
                                bestQuantized = false;
                                quantGain = 0;
                            }
                        }
                    }
                }
            }
        }

        if (bestLag < 0) return;

        boolean shortWindow = n < SHORT_WINDOW;
        double adjRsq = bestRsq - (shortWindow ? SHORT_PENALTY : 0);

        double evidenceResidual = MAX_EVIDENCE_RESIDUAL + sigmaRelief;

        if (plugin.getConfig().getBoolean("debug", false)) {
            plugin.getLogger().info(String.format(
                    "[arprediction-telemetry] %s | n=%d best=[%s @lag%d]%s%s residual=%.2f° (env %.2f°, %s dots) rsq=%.2f adjRsq=%.2f sigma=%.2f° conf=%.2f activity=%.1f°/t targetSignal=%.2f°/t llr=%.2f%s",
                    data.getPlayer().getName(), n, bestModel, bestLag,
                    bestAggressive ? "" : " [sluggish]",
                    bestQuantized ? String.format(" [quantized +%.2f°]", quantGain) : "",
                    bestResidual, evidenceResidual,
                    step > 0 ? String.format("%.1f", bestResidual / step) : "n/a",
                    bestRsq, adjRsq, sigma, confidence,
                    activity, targetSignal, llr, targetMoves ? "" : " [self-motion, skipped]"));
        }

        int maxBotLag = 1;
        double maxResidual = 1.8 + sigmaRelief;
        double minRsq = 0.78;

        if (!targetMoves) return;

        boolean tierOne = bestAggressive
                ? (bestResidual <= maxResidual && adjRsq >= minRsq)
                : (bestResidual <= 1.2 + sigmaRelief && adjRsq >= SLUGGISH_TIER1_RSQ);
        if (bestLag <= maxBotLag && tierOne) {
            hit("ARPrediction", 2500, String.format(
                    "rotations reproduce aimbot model [%s%s @lag%d] residual=%.2f° (envelope %.2f°) rsq=%.2f over %d combat ticks",
                    bestModel, bestQuantized ? ", mouse-grid quantized" : "",
                    bestLag, bestResidual, maxResidual, bestRsq, n));
            clearEvidence();
            resetRing();
            return;
        }

        if (bestLag <= maxBotLag && !bestAggressive
                && adjRsq >= SLUGGISH_TIGHT_RSQ && bestResidual <= SLUGGISH_TIGHT_RESIDUAL) {
            tightRun++;
            if (tightRun >= SLUGGISH_TIGHT_RUN) {
                hit("ARPrediction", 2500, String.format(
                        "smoothed aimbot: %d consecutive windows fit [%s @lag%d] with residual %.2f° "
                                + "(human hand never tracks a formula tighter than %.2f°)",
                        tightRun, bestModel, bestLag, bestResidual, SLUGGISH_TIGHT_RESIDUAL));
                tightRun = 0;
                clearEvidence();
                return;
            }
        } else {
            tightRun = 0;
        }

        double c;
        if (bestLag <= maxBotLag) {
            if (!bestAggressive) {

                c = 0.0;
            } else if (adjRsq >= 0.78) c = 3.0;
            else if (adjRsq >= 0.65) c = 1.8;
            else if (adjRsq >= 0.5) c = 1.0;
            else if (adjRsq >= 0.35) c = 0.2;
            else c = -0.3;
        } else {
            c = adjRsq >= 0.5 ? -0.6 : -1.0;
        }
        if (shortWindow) c *= 0.6;

        if (c > 0 && bestResidual > evidenceResidual) c = 0;

        if (c > 0) c *= confidence;
        llr = Math.max(LLR_FLOOR, llr + c);
        llrWindows++;


        if (llr >= LLR_FLAG) {
            hit("ARPrediction", 2500, String.format(
                    "sequential likelihood test: aimbot evidence %.1f nats over %d windows (threshold %.1f)",
                    llr, llrWindows, LLR_FLAG));
            clearEvidence();
            return;
        }

        int accWindow = 8;
        double bandARsq = 0.65;
        int bandAHits = 4;
        double bandBRsq = 0.5;
        int bandBWindow = 4;
        int bandBHits = 3;

        double effectiveRsq = (bestResidual <= evidenceResidual && bestAggressive)
                ? adjRsq
                : -1;
        accWindows.addLast(new double[]{bestLag, effectiveRsq, bestFam, bestParam});
        while (accWindows.size() > accWindow) accWindows.pollFirst();

        int seenB = 0;
        java.util.List<double[]> hitsB = new java.util.ArrayList<>(4);
        java.util.Iterator<double[]> itB = accWindows.descendingIterator();
        while (itB.hasNext() && seenB < bandBWindow) {
            double[] w = itB.next();
            seenB++;
            if (w[0] <= maxBotLag && w[1] >= bandBRsq) hitsB.add(w);
        }
        if (seenB == bandBWindow && hitsB.size() >= bandBHits && consistentRun(hitsB)) {
            hit("ARPrediction", 2500, String.format(
                    "sustained aimbot-model fit [dense run]: %d/%d consecutive windows of one model at lag<=%d with rsq>=%.2f (human runs <=2)",
                    hitsB.size(), bandBWindow, maxBotLag, bandBRsq));
            clearEvidence();
            return;
        }

        if (accWindows.size() == accWindow) {
            java.util.List<double[]> hitsA = new java.util.ArrayList<>(accWindow);
            for (double[] w : accWindows) {
                if (w[0] <= maxBotLag && w[1] >= bandARsq) hitsA.add(w);
            }
            if (hitsA.size() >= bandAHits && consistentRun(hitsA)) {
                hit("ARPrediction", 2500, String.format(
                        "sustained aimbot-model fit [quality band]: %d/%d windows of one model at lag<=%d with rsq>=%.2f (human ~3%%)",
                        hitsA.size(), accWindow, maxBotLag, bandARsq));
                clearEvidence();
            }
        }
    }

    private static boolean sameModel(double[] a, double[] b) {
        if ((int) a[2] != (int) b[2]) return false;
        switch ((int) a[2]) {
            case 0: {
                double lo = Math.min(a[3], b[3]), hi = Math.max(a[3], b[3]);
                return hi <= lo * 2 + 1e-9;
            }
            case 1:
                return Math.abs(a[3] - b[3]) <= 0.151;
            default:
                return Math.abs(a[3] - b[3]) <= 0.25;
        }
    }

    private static boolean consistentRun(java.util.List<double[]> hits) {
        for (int i = 0; i < hits.size(); i++) {
            for (int j = i + 1; j < hits.size(); j++) {
                if (!sameModel(hits.get(i), hits.get(j))) return false;
            }
        }
        return true;
    }

    private void clearEvidence() {
        accWindows.clear();
        llr = 0;
        llrWindows = 0;
        tightRun = 0;
    }

    private void resetRing() {
        mimicFilled = 0;
        mimicIndex = 0;
        mimicLastBearing = Double.NaN;
    }

    private void mimicReset() {
        if (mimicFilled > 0) {
            llr = Math.max(LLR_FLOOR, llr * 0.6);
        }
        resetRing();
    }

    // track


    private static final int trackWINDOW = 60;
    private static final int trackMAX_LAG = 6;

    private static final double MAX_TRACK_SIGMA = 2.5;

    private static final double PERSIST_MIN_CORR = 0.78;

    private final double[] required = new double[trackWINDOW];
    private final double[] actual = new double[trackWINDOW];

    private final double[] requiredPitch = new double[trackWINDOW];
    private final double[] actualPitch = new double[trackWINDOW];
    private double lastVertBearing = Double.NaN;
    private float lastPitchSample = Float.NaN;

    private int trackIndex = 0;
    private int trackFilled = 0;

    private double trackLastBearing = Double.NaN;
    private float lastYawSample = Float.NaN;
    private int lastSampledTarget = -1;
    private int trackEvaluateCooldown = 0;

    private final java.util.ArrayDeque<double[]> evalHistory = new java.util.ArrayDeque<>();

    

    private static double trackWrap(double degrees) {
        degrees %= 360.0;
        if (degrees >= 180.0) degrees -= 360.0;
        if (degrees < -180.0) degrees += 360.0;
        return degrees;
    }
    private static final double TRACK_MIN_TARGET_SIGNAL = 1.8;

    private void trackTick() {
        if (!isEnabled("track")) return;

        long combatWindowMs = 3000;
        if (data.lastTargetId == -1
                || System.currentTimeMillis() - data.lastAttackTimeMs > combatWindowMs) {
            trackReset();
            return;
        }

        if (data.lastTargetId != lastSampledTarget) {
            trackReset();
            lastSampledTarget = data.lastTargetId;
        }

        if (!data.hasPosition || !data.hasRotation) return;

        double tx, tz, aimY;
        me.looky.hunter.tracker.ClientEntity ce = data.clientEntities.get(data.lastTargetId);
        if (ce != null) {
            tx = ce.curX;
            tz = ce.curZ;
            aimY = ce.curY + 0.9;

            double sigma = ce.bearingUncertaintyDeg(data.x, data.z, data.lastAckedTick,
                    plugin.getEntityTracker().getCurrentTick());
            if (sigma > MAX_TRACK_SIGMA) {
                trackLastBearing = Double.NaN;
                lastVertBearing = Double.NaN;
                return;
            }
        } else {
            HitboxSnapshot[] history = plugin.getEntityTracker().getHistory(data.lastTargetId);
            if (history.length == 0) return;
            HitboxSnapshot box = history[history.length - 1];
            tx = box.x();
            tz = box.z();
            aimY = box.y() + box.height() / 2.0;
        }
        double dx = tx - data.x;
        double dz = tz - data.z;
        if (dx * dx + dz * dz < 0.25) return;

        double bearing = Math.toDegrees(Math.atan2(-dx, dz));

        double eyeY = data.y + 1.62;
        double vertBearing = -Math.toDegrees(Math.atan2(aimY - eyeY, Math.sqrt(dx * dx + dz * dz)));

        if (!Double.isNaN(trackLastBearing) && !Float.isNaN(lastYawSample)) {
            double req = trackWrap(bearing - trackLastBearing);
            double act = trackWrap(data.yaw - lastYawSample);

            if (Math.abs(req) < 30 && Math.abs(act) < 60) {
                required[trackIndex] = req;
                actual[trackIndex] = act;
                requiredPitch[trackIndex] = Double.isNaN(lastVertBearing) ? 0 : trackWrap(vertBearing - lastVertBearing);
                actualPitch[trackIndex] = Float.isNaN(lastPitchSample) ? 0 : data.pitch - lastPitchSample;
                trackIndex = (trackIndex + 1) % trackWINDOW;
                if (trackFilled < trackWINDOW) trackFilled++;

                int minSamples = 30;
                if (trackFilled >= minSamples && trackEvaluateCooldown-- <= 0) {
                    trackEvaluate(Math.min(trackFilled, trackWINDOW));
                    trackEvaluateCooldown = 5;
                }
            }
        }

        trackLastBearing = bearing;
        lastYawSample = data.yaw;
        lastVertBearing = vertBearing;
        lastPitchSample = data.pitch;
    }

    private double correlationAtLag(double[] reqBuf, double[] actBuf, int lag, int n) {
        int count = n - lag;
        if (count < 8) return 0;
        double meanR = 0, meanA = 0;
        for (int t = lag; t < n; t++) {
            meanR += trackGet(reqBuf, t - lag, n);
            meanA += trackGet(actBuf, t, n);
        }
        meanR /= count;
        meanA /= count;

        double cov = 0, varR = 0, varA = 0;
        for (int t = lag; t < n; t++) {
            double r = trackGet(reqBuf, t - lag, n) - meanR;
            double a = trackGet(actBuf, t, n) - meanA;
            cov += r * a;
            varR += r * r;
            varA += a * a;
        }
        if (varR < 1e-9 || varA < 1e-9) return 0;
        return cov / Math.sqrt(varR * varA);
    }

    private double trackGet(double[] buffer, int logicalIndex, int n) {
        return buffer[((trackIndex - n + logicalIndex) % trackWINDOW + trackWINDOW) % trackWINDOW];
    }

    private void trackEvaluate(int n) {

        double meanR = 0;
        for (int i = 0; i < n; i++) meanR += trackGet(required, i, n);
        meanR /= n;
        double varR = 0;
        for (int i = 0; i < n; i++) {
            double d = trackGet(required, i, n) - meanR;
            varR += d * d;
        }
        double stdR = Math.sqrt(varR / n);

        double minSignal = 3.0;
        if (stdR < minSignal) return;

        double bestCorr = -2;
        int bestLag = -1;
        StringBuilder profile = new StringBuilder();
        for (int lag = 0; lag <= trackMAX_LAG; lag++) {
            double c = correlationAtLag(required, actual, lag, n);
            if (c > bestCorr) {
                bestCorr = c;
                bestLag = lag;
            }
            if (profile.length() > 0) profile.append(' ');
            profile.append(String.format("%d:%.2f", lag, c));
        }

        if (plugin.getConfig().getBoolean("debug", false)) {
            plugin.getLogger().info(String.format(
                    "[track-telemetry] %s | n=%d peakLag=%d peakCorr=%.3f signalStd=%.2f\u00b0 | profile: %s",
                    data.getPlayer().getName(), n, bestLag, bestCorr, stdR, profile));

            double meanP = 0;
            for (int i = 0; i < n; i++) meanP += trackGet(requiredPitch, i, n);
            meanP /= n;
            double varP = 0;
            for (int i = 0; i < n; i++) {
                double d = trackGet(requiredPitch, i, n) - meanP;
                varP += d * d;
            }
            double stdP = Math.sqrt(varP / n);
            if (stdP >= 0.5) {
                double bestCorrP = -2;
                int bestLagP = -1;
                StringBuilder profileP = new StringBuilder();
                for (int lag = 0; lag <= trackMAX_LAG; lag++) {
                    double c = correlationAtLag(requiredPitch, actualPitch, lag, n);
                    if (c > bestCorrP) {
                        bestCorrP = c;
                        bestLagP = lag;
                    }
                    if (profileP.length() > 0) profileP.append(' ');
                    profileP.append(String.format("%d:%.2f", lag, c));
                }
                plugin.getLogger().info(String.format(
                        "[track-pitch-telemetry] %s | n=%d peakLag=%d peakCorr=%.3f signalStd=%.2f\u00b0 | profile: %s",
                        data.getPlayer().getName(), n, bestLagP, bestCorrP, stdP, profileP));
            }
        }

        int maxBotLag = 1;
        double minCorr = 0.85;

        double sharpCorr = 0.50;
        double sharpDominance = 0.30;

        double humanBest = -2;
        for (int lag = 2; lag <= trackMAX_LAG; lag++) {
            humanBest = Math.max(humanBest, correlationAtLag(required, actual, lag, n));
        }
        double dominance = 0.125;

        if (mimicFilled >= MIN_FILL + mimicMAX_LAG + 1
                && targetOnlySignal(mimicFilled - mimicMAX_LAG - 1) < TRACK_MIN_TARGET_SIGNAL) {
            return;
        }

        boolean tierOne = bestCorr >= minCorr && bestCorr - humanBest >= dominance;
        boolean tierTwo = bestCorr >= sharpCorr && bestCorr - humanBest >= sharpDominance;

        double drop = bestCorr - humanBest;

        boolean strongEnough = bestCorr >= PERSIST_MIN_CORR;
        evalHistory.addLast(new double[]{strongEnough ? bestLag : 99, drop});

        if (bestLag <= maxBotLag && drop >= 0.18) {
        }
        int persistWindow = 12;
        while (evalHistory.size() > persistWindow) evalHistory.pollFirst();

        boolean tierThree = false;
        if (evalHistory.size() == persistWindow) {
            int zeroLag = 0;
            double dropSum = 0;
            for (double[] e : evalHistory) {
                if (e[0] <= maxBotLag) {
                    zeroLag++;
                    dropSum += e[1];
                }
            }
            int persistMin = 9;
            double persistDrop = 0.18;
            if (zeroLag >= persistMin && dropSum / Math.max(1, zeroLag) >= persistDrop) {
                tierThree = true;
                hit("Track", 3000, String.format("persistent zero-lag tracking: %d/%d windows peaked at lag<=%d, avg drop %.2f",
                        zeroLag, persistWindow, maxBotLag, dropSum / zeroLag));
                evalHistory.clear();
            }
        }

        if (!tierThree && bestLag <= maxBotLag && (tierOne || tierTwo)) {
            hit("Track", 3000, String.format("zero-lag tracking: peak corr %.3f at lag %d over %d ticks (human lags max %.3f, drop %.2f)",
                    bestCorr, bestLag, n, humanBest, bestCorr - humanBest));
            trackReset();
        }
    }

    private void trackReset() {
        trackFilled = 0;
        trackIndex = 0;
        trackLastBearing = Double.NaN;
        lastYawSample = Float.NaN;
        lastVertBearing = Double.NaN;
        lastPitchSample = Float.NaN;
    }

    // cycle


    private static final int RING = 64;
    private static final int MAX_DWELL = 24;

    private static final double AIM_MARGIN = 1.0;

    private static final int MACHINE_DWELL = 2;
    private static final int MACHINE_LEAVE = 2;

    private static final int EVIDENCE_WINDOW = 10;
    private static final int MACHINE_HITS = 6;
    private static final int MIN_EVENTS = 8;

    private static final double MIN_OFF_TARGET_RATE = 0.75;

    private static final double PHASE_LEAVE_FRAC = 0.50;
    private static final double PHASE_DWELL_FRAC = 0.60;
    private static final int PHASE_HITS = 2;
    private int phaseStreak = 0;
    private static final int SETTLE_TICKS = 4;

    private final boolean[] onTarget = new boolean[RING];
    private final boolean[] sampled = new boolean[RING];
    private long tick = 0;

    private final java.util.ArrayDeque<long[]> pending = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<int[]> events = new java.util.ArrayDeque<>();

    private int cycleLastTarget = -1;
    private int onTargetTicks = 0;
    private int combatTicks = 0;

    

    private int idx(long t) {
        return (int) ((t % RING + RING) % RING);
    }

    public void onAttack(int targetId) {
        if (!isEnabled("cycle")) return;
        if (targetId != data.lastTargetId && data.lastTargetId != -1) return;
        pending.addLast(new long[]{tick + 1, targetId});
        while (pending.size() > 16) pending.pollFirst();
    }
    private void cycleTick() {
        if (!isEnabled("cycle")) return;

        long combatMs = 3000;
        if (data.lastTargetId == -1
                || System.currentTimeMillis() - data.lastAttackTimeMs > combatMs) {
            cycleReset();
            return;
        }
        if (data.lastTargetId != cycleLastTarget) {
            cycleReset();
            cycleLastTarget = data.lastTargetId;
        }
        if (!data.hasPosition || !data.hasRotation) return;

        tick++;
        boolean hit = rayOnTarget(data.lastTargetId);
        onTarget[idx(tick)] = hit;
        sampled[idx(tick)] = true;
        combatTicks++;
        if (hit) onTargetTicks++;

        judgeSettled();
    }

    private void judgeSettled() {
        while (!pending.isEmpty() && tick - pending.peekFirst()[0] >= SETTLE_TICKS) {
            long[] rec = pending.pollFirst();
            long at = rec[0];
            if (at <= 0 || tick - at >= RING - SETTLE_TICKS) continue;

            int dwell = 0;
            for (long t = at; t > at - MAX_DWELL && t > 0; t--) {
                if (!sampled[idx(t)] || !onTarget[idx(t)]) break;
                dwell++;
            }

            int leave = 0;
            for (long t = at + 1; t <= tick; t++) {
                if (!sampled[idx(t)] || !onTarget[idx(t)]) break;
                leave++;
            }

            events.addLast(new int[]{dwell, leave});
            while (events.size() > EVIDENCE_WINDOW) events.pollFirst();
            cycleEvaluate(dwell, leave);
        }
    }

    private void cycleEvaluate(int lastDwell, int lastLeave) {
        int machine = 0, instantLeave = 0, instantDwell = 0;
        for (int[] e : events) {
            if (e[0] <= MACHINE_DWELL && e[1] <= MACHINE_LEAVE) machine++;
            if (e[1] == 0) instantLeave++;
            if (e[0] <= 1) instantDwell++;
        }
        double offRate = combatTicks == 0 ? 0 : 1.0 - onTargetTicks / (double) combatTicks;
        double leaveFrac = instantLeave / (double) events.size();
        double dwellFrac = instantDwell / (double) events.size();

        if (plugin.getConfig().getBoolean("debug", false)) {
            plugin.getLogger().info(String.format(
                    "[cycle-telemetry] %s | dwell=%d leave=%d | machine=%d/%d offTarget=%.2f (%d/%d ticks)"
                            + " | phase leave0=%.2f dwell1=%.2f",
                    data.getPlayer().getName(), lastDwell, lastLeave,
                    machine, events.size(), offRate, combatTicks - onTargetTicks, combatTicks,
                    leaveFrac, dwellFrac));
        }

        if (events.size() < MIN_EVENTS) return;

        if (events.size() >= EVIDENCE_WINDOW
                && leaveFrac >= PHASE_LEAVE_FRAC && dwellFrac >= PHASE_DWELL_FRAC) {
            if (++phaseStreak >= PHASE_HITS) {
                hit("Cycle", 3000, String.format(
                        "attack phase locked to target acquisition: %.0f%% of hits released the target the same tick "
                                + "and %.0f%% landed within 1 tick of arriving, held %d windows (human scatters)",
                        leaveFrac * 100, dwellFrac * 100, phaseStreak));
                phaseStreak = 0;
                events.clear();
                return;
            }
        } else {
            phaseStreak = 0;
        }

        if (machine >= MACHINE_HITS && offRate >= MIN_OFF_TARGET_RATE) {
            hit("Cycle", 3000, String.format(
                    "aim-and-leave cycle: %d/%d attacks landed within %d ticks of arriving on target and left within %d "
                            + "(crosshair off target %.0f%% of combat)",
                    machine, events.size(), MACHINE_DWELL, MACHINE_LEAVE, offRate * 100));
            events.clear();
        }
    }

    private boolean rayOnTarget(int targetId) {
        double tx, ty, tz, width = 0.6, height = 1.8;

        ClientEntity ce = data.clientEntities.get(targetId);
        if (ce != null) {
            tx = ce.curX;
            ty = ce.curY;
            tz = ce.curZ;
        } else {
            HitboxSnapshot[] h = plugin.getEntityTracker().getHistory(targetId);
            if (h.length == 0) return false;
            HitboxSnapshot s = h[h.length - 1];
            tx = s.x();
            ty = s.y();
            tz = s.z();
            width = s.width();
            height = s.height();
        }

        org.bukkit.entity.LivingEntity live = plugin.getEntityTracker().getEntity(targetId);
        if (live != null) {
            width = live.getWidth();
            height = live.getHeight();
        }

        double ex = data.x, ey = data.y + data.eyeHeight(), ez = data.z;
        double cx = tx, cy = ty + height / 2.0, cz = tz;
        double dx = cx - ex, dy = cy - ey, dz = cz - ez;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 0.5) return true;

        double half = Math.hypot(width / 2.0, height / 2.0);
        double angularRadius = Math.toDegrees(Math.atan(half / dist)) * AIM_MARGIN;

        double[] look = MathUtil.direction(data.yaw, data.pitch);
        double dot = (look[0] * dx + look[1] * dy + look[2] * dz) / dist;
        dot = Math.max(-1, Math.min(1, dot));
        return Math.toDegrees(Math.acos(dot)) <= angularRadius;
    }

    private void cycleReset() {
        pending.clear();
        events.clear();
        phaseStreak = 0;
        onTargetTicks = 0;
        combatTicks = 0;
        for (int i = 0; i < RING; i++) sampled[i] = false;
    }
}
