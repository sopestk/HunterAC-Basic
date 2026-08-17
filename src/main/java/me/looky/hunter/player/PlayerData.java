package me.looky.hunter.player;

import me.looky.hunter.HunterPlugin;
import me.looky.hunter.check.Check;
import me.looky.hunter.checks.combat.reservesimulation.*;
import me.looky.hunter.checks.combat.simulation.*;
import me.looky.hunter.tracker.ClientEntity;
import me.looky.hunter.util.AABB;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class PlayerData {

    private final HunterPlugin plugin;
    private final Player player;

    public double x, y, z;
    public boolean hasPosition = false;

    public float yaw, pitch;
    public float lastYaw, lastPitch;
    public boolean hasRotation = false;

    public float lastDeltaYaw, lastDeltaPitch;

    public boolean lastMovementHadPosition = false;

    public boolean tickEndSeen = false;

    public boolean swungThisTick = false;
    public boolean attackedThisTick = false;
    public int attacksThisTick = 0;
    public int distinctTargetsThisTick = 0;
    public int lastAttackedEntityThisTick = -1;

    public boolean pendingSwing = false;

    public volatile long lastAckedTick = -1;

    public int ticksSinceLastAttack = 0;

    public final Map<Integer, ClientEntity> clientEntities = new ConcurrentHashMap<>();



    public int lastTargetId = -1;
    public long lastAttackTimeMs = 0;
    public float lastAttackYaw, lastAttackPitch;

    public final SimulationCheck simulation;
    public final RSimulationCheck rsimulation;

    public final me.looky.hunter.punish.BadPunch badPunch;
    public final me.looky.hunter.punish.BanHammer banHammer;
    private final List<Check> checks;

    private final Map<String, Integer> violations = new ConcurrentHashMap<>();

    public static final class PendingAttack {
        public final int targetId;
        public final double x, y, z;
        public final float yawAtk, pitchAtk;
        public final AABB box;
        public final boolean fromReplica;

        public PendingAttack(int targetId, double x, double y, double z,
                             float yawAtk, float pitchAtk, AABB box, boolean fromReplica) {
            this.targetId = targetId;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yawAtk = yawAtk;
            this.pitchAtk = pitchAtk;
            this.box = box;
            this.fromReplica = fromReplica;
        }
    }

    private static final int MAX_PENDING = 8;
    public final List<PendingAttack> pendingAttacks = new ArrayList<>(4);

    public static final double[] EYE_HEIGHTS = {1.62, 1.27, 0.4};

    public PlayerData(HunterPlugin plugin, Player player) {
        this.plugin = plugin;
        this.player = player;
        this.simulation = new SimulationCheck(plugin, this);
        this.rsimulation = new RSimulationCheck(plugin, this);
        this.badPunch = new me.looky.hunter.punish.BadPunch(plugin, this);
        this.banHammer = new me.looky.hunter.punish.BanHammer(plugin, this);
        this.checks = List.of(simulation, rsimulation);

        this.x = player.getLocation().getX();
        this.y = player.getLocation().getY();
        this.z = player.getLocation().getZ();
        this.yaw = this.lastYaw = player.getLocation().getYaw();
        this.pitch = this.lastPitch = player.getLocation().getPitch();
    }

    public Player getPlayer() {
        return player;
    }





    public boolean enqueueAttack(PendingAttack attack) {
        if (pendingAttacks.size() >= MAX_PENDING) return false;
        pendingAttacks.add(attack);
        return true;
    }

    public void onClientTick() {

        judgePendingAttacks();

        if (ticksSinceLastAttack < 10000) ticksSinceLastAttack++;

        long serverNow = plugin.getEntityTracker().getCurrentTick();
        long acked = lastAckedTick;
        for (ClientEntity e : clientEntities.values()) e.tick(serverNow, acked);
        for (Check check : checks) check.onClientTickEnd();
        swungThisTick = false;
        attackedThisTick = false;
        attacksThisTick = 0;
        distinctTargetsThisTick = 0;
        lastAttackedEntityThisTick = -1;
    }

    private void judgePendingAttacks() {
        if (pendingAttacks.isEmpty()) return;

        for (PendingAttack pa : pendingAttacks) {
            float[][] looks = {
                    {yaw, pitch},
                    {pa.yawAtk, pitch},
                    {pa.yawAtk, pa.pitchAtk}
            };

            boolean intersected = false;
            double best = Double.MAX_VALUE;

            for (double eye : EYE_HEIGHTS) {
                if (pa.box.contains(pa.x, pa.y + eye, pa.z)) {
                    intersected = true;
                    best = 0;
                    break;
                }
            }

            if (best > 0) {
                for (float[] look : looks) {
                    double[] dir = me.looky.hunter.util.MathUtil.direction(look[0], look[1]);
                    for (double eye : EYE_HEIGHTS) {
                        double d = me.looky.hunter.util.MathUtil.rayIntersectsAABB(
                                pa.x, pa.y + eye, pa.z,
                                dir[0], dir[1], dir[2],
                                pa.box.minX, pa.box.minY, pa.box.minZ,
                                pa.box.maxX, pa.box.maxY, pa.box.maxZ);
                        if (d >= 0) {
                            intersected = true;
                            if (d < best) best = d;
                        }
                    }
                }
            }

            simulation.onJudge(pa, looks, EYE_HEIGHTS);
        }
        pendingAttacks.clear();
    }

    public int addViolation(String check) {
        return violations.merge(check, 1, Integer::sum);
    }

    public int getViolations(String check) {
        return violations.getOrDefault(check, 0);
    }

    public Map<String, Integer> getViolationSnapshot() {
        return new java.util.HashMap<>(violations);
    }

    public double eyeHeight() {
        return player.isSneaking() ? 1.27 : 1.62;
    }
}
