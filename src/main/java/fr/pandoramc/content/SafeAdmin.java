package fr.pandoramc.content;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.staff.Grade;
import fr.pandoramc.staff.Staff;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Menu staff F6 › Gestion du serveur › Coffres-forts : la liste de tous les coffres, et pour chacun
 * changer le code, le retirer (le propriétaire en choisira un nouveau) ou s'y téléporter.
 * Réservé au staff (un grade, ou OP). Le joueur, lui, ne peut plus changer un code déjà choisi.
 */
public final class SafeAdmin {
    public static final int SET_CODE = 0;
    public static final int CLEAR_CODE = 1;
    public static final int TELEPORT = 2;

    private SafeAdmin() {}

    /** Un coffre dans la liste : position, nom du propriétaire, a-t-il un propriétaire, a-t-il un code, est-ce un digicode. */
    public record Entry(GlobalPos pos, String owner, boolean hasOwner, boolean code, boolean digicode) {
        public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                GlobalPos.STREAM_CODEC, Entry::pos,
                ByteBufCodecs.stringUtf8(64), Entry::owner,
                ByteBufCodecs.BOOL, Entry::hasOwner,
                ByteBufCodecs.BOOL, Entry::code,
                ByteBufCodecs.BOOL, Entry::digicode,
                Entry::new);
    }

    /** Client → serveur : envoie-moi la liste des coffres. */
    public record ListRequestPayload() implements CustomPacketPayload {
        public static final Type<ListRequestPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "coffres_demande"));
        public static final StreamCodec<ByteBuf, ListRequestPayload> STREAM_CODEC = StreamCodec.unit(new ListRequestPayload());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : la liste des coffres. */
    public record ListPayload(List<Entry> safes) implements CustomPacketPayload {
        public static final Type<ListPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "coffres_liste"));
        public static final StreamCodec<ByteBuf, ListPayload> STREAM_CODEC =
                Entry.STREAM_CODEC.apply(ByteBufCodecs.list()).map(ListPayload::new, ListPayload::safes);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : action du staff sur un coffre ({@code code} seulement pour SET_CODE). */
    public record ActionPayload(GlobalPos pos, int action, String code) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "coffres_action"));
        public static final StreamCodec<ByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.composite(
                GlobalPos.STREAM_CODEC, ActionPayload::pos,
                ByteBufCodecs.VAR_INT, ActionPayload::action,
                ByteBufCodecs.stringUtf8(8), ActionPayload::code,
                ActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(ListRequestPayload.TYPE, ListRequestPayload.STREAM_CODEC, SafeAdmin::handleRequest);
        registrar.playToClient(ListPayload.TYPE, ListPayload.STREAM_CODEC, SafeAdmin::handleList);
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, SafeAdmin::handleAction);
    }

    private static boolean isStaff(ServerPlayer player) {
        return Staff.shown(player) != Grade.AUCUN;
    }

    private static void handleList(ListPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> fr.pandoramc.content.client.ClientSafes.set(payload.safes()));
    }

    private static void handleRequest(ListRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && isStaff(player)) sendList(player);
        });
    }

    private static void sendList(ServerPlayer player) {
        MinecraftServer server = player.server;
        List<Entry> list = new ArrayList<>();
        Safes.get(server).all().forEach((pos, safe) ->
                list.add(new Entry(pos, ownerName(server, safe.owner()), safe.owner() != null, safe.code(), safe.digicode())));
        list.sort(Comparator.comparing((Entry e) -> e.owner().toLowerCase(Locale.ROOT)).thenComparing(e -> e.pos().pos()));
        PacketDistributor.sendToPlayer(player, new ListPayload(list));
    }

    static String ownerName(MinecraftServer server, @Nullable UUID owner) {
        if (owner == null) return "Sans propriétaire";
        ServerPlayer online = server.getPlayerList().getPlayer(owner);
        if (online != null) return online.getGameProfile().getName();
        var cache = server.getProfileCache();
        if (cache != null) {
            var profile = cache.get(owner);
            if (profile.isPresent()) return profile.get().getName();
        }
        return "Joueur inconnu";
    }

    private static void handleAction(ActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !isStaff(player)) return;
            ServerLevel level = player.server.getLevel(payload.pos().dimension());
            boolean ok = level != null && act(player, level, payload.pos().pos(), payload.action(), payload.code());
            if (payload.action() == SET_CODE) PacketDistributor.sendToPlayer(player, new Keypad.ResultPayload(payload.pos().pos(), ok));
            sendList(player);
        });
    }

    private static boolean act(ServerPlayer player, ServerLevel level, BlockPos pos, int action, String code) {
        level.getChunk(pos);   // charge la zone du coffre si personne n'y est
        BlockState state = level.getBlockState(pos);
        if (!(level.getBlockEntity(pos) instanceof ACode entity)) {
            Safes.remove(level, pos);
            player.displayClientMessage(Component.literal("Ce coffre-fort ou digicode n'existe plus."), true);
            return false;
        }
        String owner = ownerName(level.getServer(), entity.owner());
        String of = (entity instanceof DigicodeBlockEntity ? "digicode" : "coffre") + (entity.owner() == null ? " sans propriétaire" : " de " + owner);
        switch (action) {
            case SET_CODE -> {
                if (!code.matches("[0-9]{4}")) return false;
                entity.setCodeByStaff(code);
                player.displayClientMessage(Component.literal("Nouveau code enregistré pour le " + of), true);
                return true;
            }
            case CLEAR_CODE -> {
                entity.clearCode();
                player.displayClientMessage(Component.literal("Code retiré du " + of), true);
                return true;
            }
            case TELEPORT -> {
                // Devant la porte, tourné vers le coffre.
                Direction front = state.getValue(ContentDoorBlock.FACING);
                if (state.getBlock() instanceof PorteBlindee) front = front.getOpposite();   // dehors, côté digicode
                BlockPos to = pos.relative(front);
                player.teleportTo(level, to.getX() + 0.5, to.getY(), to.getZ() + 0.5, front.getOpposite().toYRot(), 10F);
                player.displayClientMessage(Component.literal("Téléporté au " + of), true);
                return true;
            }
            default -> {
                return false;
            }
        }
    }
}
