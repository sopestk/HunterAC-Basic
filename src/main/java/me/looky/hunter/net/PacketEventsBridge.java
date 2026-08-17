package me.looky.hunter.net;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPong;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMoveAndRotation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityPositionSync;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import me.looky.hunter.HunterPlugin;
import me.looky.hunter.player.PlayerData;
import org.bukkit.entity.Player;

public final class PacketEventsBridge extends PacketListenerAbstract {

    private final HunterPlugin plugin;
    private final HunterRouter router;

    public PacketEventsBridge(HunterPlugin plugin, HunterRouter router) {
        super(PacketListenerPriority.LOWEST);
        this.plugin = plugin;
        this.router = router;
    }

    public void register() {
        PacketEvents.getAPI().getEventManager().registerListener(this);
        plugin.getLogger().info("[net] источник пакетов: PacketEvents");
    }

    public void unregister() {
        try {
            PacketEvents.getAPI().getEventManager().unregisterListener(this);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        PlayerData data = router.dataOf(player);
        if (data == null) return;

        var type = event.getPacketType();

        if (type == PacketType.Play.Client.PLAYER_POSITION
                || type == PacketType.Play.Client.PLAYER_ROTATION
                || type == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION
                || type == PacketType.Play.Client.PLAYER_FLYING) {
            WrapperPlayClientPlayerFlying w = new WrapperPlayClientPlayerFlying(event);
            boolean hasPos = w.hasPositionChanged();
            boolean hasRot = w.hasRotationChanged();
            double x = 0, y = 0, z = 0;
            float yaw = data.yaw, pitch = data.pitch;
            if (hasPos && w.getLocation() != null) {
                x = w.getLocation().getX();
                y = w.getLocation().getY();
                z = w.getLocation().getZ();
            }
            if (hasRot && w.getLocation() != null) {
                yaw = w.getLocation().getYaw();
                pitch = w.getLocation().getPitch();
            }
            router.onMove(data, hasPos, x, y, z, hasRot, yaw, pitch);
            return;
        }

        if (type == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity w = new WrapperPlayClientInteractEntity(event);
            if (w.getAction() == WrapperPlayClientInteractEntity.InteractAction.ATTACK) {
                if (router.onAttack(player, data, w.getEntityId())) event.setCancelled(true);
            } else {
                data.simulation.onAction("interact");
            }
            return;
        }

        if (type == PacketType.Play.Client.ANIMATION) {
            router.onSwing(data);
        } else if (type == PacketType.Play.Client.PONG) {
            router.onPong(data, new WrapperPlayClientPong(event).getId());
        } else if (type == PacketType.Play.Client.CLIENT_TICK_END) {
            router.onTickEnd(data);
        } else if (type == PacketType.Play.Client.USE_ITEM) {
            data.simulation.onAction("use item");
        } else if (type == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            data.simulation.onAction("block placement");
        } else if (type == PacketType.Play.Client.PLAYER_DIGGING) {
            data.simulation.onAction("digging");
        } else if (type == PacketType.Play.Client.HELD_ITEM_CHANGE) {
            data.simulation.onAction("held item change");
        } else if (type == PacketType.Play.Client.VEHICLE_MOVE
                || type == PacketType.Play.Client.TELEPORT_CONFIRM) {
            data.simulation.onExempt();
        }
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        PlayerData data = router.dataOf(player);
        if (data == null) return;

        var type = event.getPacketType();

        if (type == PacketType.Play.Server.ENTITY_RELATIVE_MOVE) {
            WrapperPlayServerEntityRelativeMove w = new WrapperPlayServerEntityRelativeMove(event);
            router.onEntityMove(data, w.getEntityId(), w.getDeltaX(), w.getDeltaY(), w.getDeltaZ());
        } else if (type == PacketType.Play.Server.ENTITY_RELATIVE_MOVE_AND_ROTATION) {
            WrapperPlayServerEntityRelativeMoveAndRotation w =
                    new WrapperPlayServerEntityRelativeMoveAndRotation(event);
            router.onEntityMove(data, w.getEntityId(), w.getDeltaX(), w.getDeltaY(), w.getDeltaZ());
        } else if (type == PacketType.Play.Server.ENTITY_TELEPORT) {
            WrapperPlayServerEntityTeleport w = new WrapperPlayServerEntityTeleport(event);
            router.onEntityTeleport(data, w.getEntityId(),
                    w.getPosition().getX(), w.getPosition().getY(), w.getPosition().getZ());
        } else if (type == PacketType.Play.Server.ENTITY_POSITION_SYNC) {
            WrapperPlayServerEntityPositionSync w = new WrapperPlayServerEntityPositionSync(event);
            var pos = w.getValues().getPosition();
            router.onEntityTeleport(data, w.getId(), pos.getX(), pos.getY(), pos.getZ());
        } else if (type == PacketType.Play.Server.SPAWN_ENTITY) {
            WrapperPlayServerSpawnEntity w = new WrapperPlayServerSpawnEntity(event);
            router.onEntitySpawn(data, w.getEntityId(),
                    w.getPosition().getX(), w.getPosition().getY(), w.getPosition().getZ());
        } else if (type == PacketType.Play.Server.DESTROY_ENTITIES) {
            for (int id : new WrapperPlayServerDestroyEntities(event).getEntityIds()) {
                router.onEntityDestroy(data, id);
            }
        }
    }
}
