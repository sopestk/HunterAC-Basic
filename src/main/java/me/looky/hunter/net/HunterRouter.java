package me.looky.hunter.net;

import me.looky.hunter.HunterPlugin;
import me.looky.hunter.player.PlayerData;
import me.looky.hunter.tracker.ClientEntity;
import me.looky.hunter.tracker.EntityTracker.HitboxSnapshot;
import me.looky.hunter.util.AABB;
import org.bukkit.GameMode;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

public final class HunterRouter {

    private final HunterPlugin plugin;

    public HunterRouter(HunterPlugin plugin) {
        this.plugin = plugin;
    }

    public void onMove(PlayerData data, boolean hasPos, double x, double y, double z,
                       boolean hasRot, float yaw, float pitch) {
        if (hasRot) {
            float deltaYaw = yaw - data.yaw;
            float deltaPitch = pitch - data.pitch;

            data.lastYaw = data.yaw;
            data.lastPitch = data.pitch;
            data.yaw = yaw;
            data.pitch = pitch;
            data.hasRotation = true;

            data.simulation.onRotation(deltaYaw, deltaPitch);
        }

        if (hasPos) {
            data.x = x;
            data.y = y;
            data.z = z;
            data.hasPosition = true;
        }
        data.lastMovementHadPosition = hasPos;
        data.simulation.onMovement();

        if (!data.tickEndSeen) {
            data.onClientTick();
        }
    }

    public void onTickEnd(PlayerData data) {
        data.tickEndSeen = true;
        data.simulation.onTickEnd();
        data.onClientTick();
    }

    public void onPong(PlayerData data, int id) {
        data.lastAckedTick = Integer.toUnsignedLong(id);
        data.simulation.onPong();
    }

    public void onSwing(PlayerData data) {
        data.swungThisTick = true;
        data.simulation.onSwing();
    }

    public boolean onAttack(Player player, PlayerData data, int targetId) {
        data.simulation.onAction("attack");
        return handleAttack(player, data, targetId);
    }

    public PlayerData dataOf(Player player) {
        return plugin.getDataManager().get(player);
    }

    public void onEntitySpawn(PlayerData data, int entityId, double x, double y, double z) {
        data.clientEntities.put(entityId,
                new ClientEntity(x, y, z, plugin.getEntityTracker().getCurrentTick()));
    }

    public void onEntityTeleport(PlayerData data, int entityId, double x, double y, double z) {
        long tick = plugin.getEntityTracker().getCurrentTick();
        ClientEntity ce = data.clientEntities.get(entityId);
        if (ce == null) {
            data.clientEntities.put(entityId, new ClientEntity(x, y, z, tick));
        } else {
            ce.teleport(x, y, z, tick);
        }
    }

    public void onEntityMove(PlayerData data, int entityId, double dx, double dy, double dz) {
        ClientEntity ce = data.clientEntities.get(entityId);
        if (ce != null) ce.relMove(dx, dy, dz, plugin.getEntityTracker().getCurrentTick());
    }

    public void onEntityDestroy(PlayerData data, int entityId) {
        data.clientEntities.remove(entityId);
    }

    private HitboxSnapshot[] augmentWithMidpoints(HitboxSnapshot[] h) {
        if (h.length < 2) return h;
        HitboxSnapshot[] out = new HitboxSnapshot[h.length * 2 - 1];
        for (int i = 0; i < h.length; i++) {
            out[i * 2] = h[i];
            if (i + 1 < h.length) {
                HitboxSnapshot a = h[i], b = h[i + 1];
                out[i * 2 + 1] = new HitboxSnapshot(
                        (a.x() + b.x()) / 2, (a.y() + b.y()) / 2, (a.z() + b.z()) / 2,
                        Math.max(a.width(), b.width()), Math.max(a.height(), b.height()),
                        a.tick());
            }
        }
        return out;
    }

    private boolean handleAttack(Player player, PlayerData data, int targetId) {
        if (player.getGameMode() == GameMode.CREATIVE
                || player.getGameMode() == GameMode.SPECTATOR) return false;

        if (targetId == player.getEntityId()) return true;

        long now = plugin.getEntityTracker().getCurrentTick();
        long acked = data.lastAckedTick;

        double width = 0.6, height = 1.8;
        LivingEntity live = plugin.getEntityTracker().getEntity(targetId);
        if (live != null) {
            width = live.getWidth();
            height = live.getHeight();
        }

        AABB posBox = null;
        boolean fromReplica = false;
        HitboxSnapshot[] pointHistory;

        ClientEntity ce = data.clientEntities.get(targetId);
        if (ce != null) {
            posBox = ce.possiblePositionBox(acked, now);
            fromReplica = true;
            pointHistory = new HitboxSnapshot[]{
                    new HitboxSnapshot(ce.prevX, ce.prevY, ce.prevZ, width, height, now),
                    new HitboxSnapshot((ce.prevX + ce.curX) / 2, (ce.prevY + ce.curY) / 2,
                            (ce.prevZ + ce.curZ) / 2, width, height, now),
                    new HitboxSnapshot(ce.curX, ce.curY, ce.curZ, width, height, now)
            };
        } else {
            HitboxSnapshot[] hist = acked > 0
                    ? plugin.getEntityTracker().getHistory(targetId, acked - 3, acked + 1)
                    : plugin.getEntityTracker().getHistory(targetId);
            if (hist.length == 0) {
                hist = plugin.getEntityTracker().getHistory(targetId);
            }
            pointHistory = augmentWithMidpoints(hist);
            for (HitboxSnapshot s : hist) {
                AABB p = AABB.point(s.x(), s.y(), s.z());
                if (posBox == null) posBox = p;
                else posBox.include(p);
            }
        }

        AABB hitbox = null;
        if (posBox != null) {
            double margin = 0.0005;
            margin += (!data.tickEndSeen || !data.lastMovementHadPosition) ? 0.03 : 0.0002;
            hitbox = posBox.copy().expandForEntity(width, height).expand(margin);
        }

        if (plugin.getConfig().getBoolean("debug", false)) {
            plugin.getLogger().info("[debug] attack: " + player.getName() + " -> entity " + targetId
                    + " | pos=" + String.format("%.2f %.2f %.2f", data.x, data.y, data.z)
                    + " | rot=" + String.format("%.1f/%.1f", data.yaw, data.pitch)
                    + " | box=" + (hitbox == null ? "none" : hitbox.toString())
                    + (fromReplica ? " (client-replica)" : " (server-fallback)")
                    + " | acked=" + acked + "/" + now);
        }

        boolean cancel = false;
        cancel |= data.simulation.onAttack();
        cancel |= data.simulation.onAttack(targetId);

        data.lastTargetId = targetId;
        data.lastAttackTimeMs = System.currentTimeMillis();
        data.lastAttackYaw = data.yaw;
        data.lastAttackPitch = data.pitch;
        data.rsimulation.onAttack(targetId);

        if (hitbox != null) {
            data.enqueueAttack(new PlayerData.PendingAttack(
                    targetId, data.x, data.y, data.z, data.yaw, data.pitch, hitbox, fromReplica));
        }

        cancel |= data.badPunch.onAttack(targetId);
        return cancel;
    }
}
