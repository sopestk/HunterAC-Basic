package me.looky.hunter.punish;

import me.looky.hunter.HunterPlugin;
import me.looky.hunter.player.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

public final class BadPunch {

    public enum Mode { DEFAULT, FRENZY, DEGRADATION, WATCHDOG }

    private static final long WINDOW_MS = 30_000;
    private static final int MAX_FLAGS = 40;

    private static final double BASE_PERCENT = 30.0;
    private static final double STEP_PERCENT = 5.0;
    private static final double GROWTH = 1.427;
    private static final double MAX_PERCENT = 95.0;

    private static final Set<String> SOURCES =
            Set.of("ARPrediction", "Track", "Cycle", "Aim");

    private static final String[] WHISPER_NAMES = {
            "AMBIENT_SOUL_SAND_VALLEY_ADDITIONS",
            "AMBIENT_SOUL_SAND_VALLEY_MOOD",
            "AMBIENT_SOUL_SAND_VALLEY_LOOP"
    };
    private static final int PARTICLE_COUNT = 12;
    private static final double PARTICLE_SPREAD = 0.45;
    private static final float SOUND_VOLUME = 1.0f;
    private static final int SOUND_EVERY_N_HITS = 2;

    private static volatile Sound[] resolvedWhispers = null;
    private static volatile Particle resolvedParticle = null;

    private final HunterPlugin plugin;
    private final PlayerData data;

    private final Deque<Long> flags = new ArrayDeque<>();

    private volatile long blockUntilMs = 0;

    private final Deque<double[]> damageDealt = new ArrayDeque<>();

    private final AtomicInteger pendingNullify = new AtomicInteger();

    private int blockedAttacks = 0;

    public BadPunch(HunterPlugin plugin, PlayerData data) {
        this.plugin = plugin;
        this.data = data;
    }

    public Mode mode() {
        String raw = plugin.getConfig().getString("punish.badpunch.mode", "default");
        Mode mode;
        try {
            mode = Mode.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return Mode.DEFAULT;
        }
        if (me.looky.hunter.Edition.BASIC
                && (mode == Mode.FRENZY || mode == Mode.WATCHDOG)) {
            return Mode.DEFAULT;
        }
        return mode;
    }

    private boolean silent() {
        return plugin.getConfig().getBoolean("punish.badpunch.silent", false);
    }

    private void prune() {
        long cutoff = System.currentTimeMillis() - WINDOW_MS;
        while (!flags.isEmpty() && flags.peekFirst() < cutoff) flags.pollFirst();
        if (flags.isEmpty()) blockedAttacks = 0;
    }

    public synchronized void onFlag(String checkName, long evidenceMs) {
        if (mode() == Mode.WATCHDOG) return;
        if (!SOURCES.contains(checkName)) return;
        long now = System.currentTimeMillis();
        prune();
        if (flags.size() >= MAX_FLAGS) flags.pollFirst();
        flags.addLast(now);
        blockUntilMs = Math.max(blockUntilMs, now + evidenceMs);

        if (plugin.getConfig().getBoolean("debug", false)) {
            plugin.getLogger().info(String.format(
                    "[badpunch] %s | mode=%s flag %s (evidence %dms) -> %d flags/30s -> block %.0f%%",
                    data.getPlayer().getName(), mode(), checkName, evidenceMs, flags.size(), blockPercent()));
        }
    }

    public synchronized int flagCount() {
        prune();
        return flags.size();
    }

    public synchronized double blockPercent() {
        int n = flagCount();
        if (n <= 0) return 0;
        double pct = BASE_PERCENT + STEP_PERCENT * (Math.pow(GROWTH, n - 1) - 1) / (GROWTH - 1);
        return Math.max(0, Math.min(MAX_PERCENT, pct));
    }

    public synchronized void recordDamageDealt(double amount) {
        if (amount <= 0) return;
        long now = System.currentTimeMillis();
        damageDealt.addLast(new double[]{now, amount});
        pruneDamage(now);
    }

    private void pruneDamage(long now) {
        long cutoff = now - WINDOW_MS;
        while (!damageDealt.isEmpty() && damageDealt.peekFirst()[0] < cutoff) damageDealt.pollFirst();
    }

    public synchronized double frenzyBonus() {
        if (flagCount() <= 0) return 0;
        pruneDamage(System.currentTimeMillis());
        double sum = 0;
        for (double[] d : damageDealt) sum += d[1];
        return sum;
    }

    public boolean consumeNullify() {
        return pendingNullify.get() > 0 && pendingNullify.decrementAndGet() >= 0;
    }

    public boolean onAttack(int targetId) {
        Mode mode = mode();
        if (mode == Mode.WATCHDOG) return false;

        boolean suppress;
        if (mode == Mode.DEFAULT) {

            suppress = System.currentTimeMillis() < blockUntilMs;
            if (!suppress) {
                synchronized (this) {
                    blockedAttacks = 0;
                }
                return false;
            }
        } else if (mode == Mode.DEGRADATION) {
            if (flagCount() <= 0) return false;
            suppress = ThreadLocalRandom.current().nextDouble() * 100.0 < blockPercent();
        } else {

            suppress = false;
        }
        if (!suppress) return false;

        if (silent()) {

            pendingNullify.incrementAndGet();
            return false;
        }

        int hits;
        synchronized (this) {
            hits = ++blockedAttacks;
        }
        feedback(targetId, hits);
        return true;
    }

    private void feedback(int targetId, int hits) {
        Player player = data.getPlayer();
        boolean playSound = hits % SOUND_EVERY_N_HITS == 0;

        me.looky.hunter.util.Scheduler.forEntity(plugin, player, () -> {
            if (!player.isOnline()) return;

            LivingEntity target = plugin.getEntityTracker().getEntity(targetId);
            Location at = target != null
                    ? target.getLocation().add(0, target.getHeight() / 2.0, 0)
                    : player.getLocation();

            player.spawnParticle(ominousParticle(), at, PARTICLE_COUNT,
                    PARTICLE_SPREAD, PARTICLE_SPREAD, PARTICLE_SPREAD, 0.0);

            if (playSound) {
                Sound[] whispers = resolveWhispers();
                if (whispers.length > 0) {
                    Sound whisper = whispers[ThreadLocalRandom.current().nextInt(whispers.length)];
                    float pitch = 0.6f + ThreadLocalRandom.current().nextFloat() * 0.8f;
                    player.playSound(at, whisper, SOUND_VOLUME, pitch);
                }
            }
        });
    }

    private Sound[] resolveWhispers() {
        Sound[] cached = resolvedWhispers;
        if (cached != null) return cached;
        List<Sound> found = new ArrayList<>();
        for (String n : WHISPER_NAMES) {
            try {
                found.add(Sound.valueOf(n));
            } catch (IllegalArgumentException ignored) {

            }
        }
        if (found.isEmpty()) {
            plugin.getLogger().warning("[badpunch] whisper-sounds not found");
        }
        cached = found.toArray(new Sound[0]);
        resolvedWhispers = cached;
        return cached;
    }

    private Particle ominousParticle() {
        Particle cached = resolvedParticle;
        if (cached != null) return cached;
        Particle found = null;
        for (String candidate : new String[]{"TRIAL_SPAWNER_DETECTION_OMINOUS",
                "TRIAL_SPAWNER_DETECTION", "SMOKE"}) {
            try {
                found = Particle.valueOf(candidate);
                break;
            } catch (IllegalArgumentException ignored) {

            }
        }
        if (found == null) found = Particle.CRIT;
        resolvedParticle = found;
        return found;
    }
}
