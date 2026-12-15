package fr.pandoramc.content;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.staff.Grade;
import fr.pandoramc.staff.Staff;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Menu Systèmes › Items : le serveur garde les modifications, les applique et les envoie à
 * tous les joueurs dès qu'un administrateur clique sur « Actualiser ».
 */
public final class ItemEditsNetwork {
    private static final int MAX = 1 << 20;

    private ItemEditsNetwork() {}

    /** Serveur → client : toutes les modifications ({@code changed} = item qui vient d'être actualisé, ou ""). */
    public record AllPayload(String json, String changed, String by) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "items_modifs"));
        public static final StreamCodec<ByteBuf, AllPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(MAX), AllPayload::json,
                ByteBufCodecs.stringUtf8(64), AllPayload::changed,
                ByteBufCodecs.stringUtf8(64), AllPayload::by,
                AllPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : nouvelles valeurs d'un item ({@code json} vide = remettre comme sur la plateforme). */
    public record SavePayload(String id, String json) implements CustomPacketPayload {
        public static final Type<SavePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "items_actualiser"));
        public static final StreamCodec<ByteBuf, SavePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), SavePayload::id,
                ByteBufCodecs.stringUtf8(65536), SavePayload::json,
                SavePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : renomme un dossier, en crée un ({@code tabId} vide) ou le supprime ({@code name} vide). */
    public record FolderPayload(String tabId, String name) implements CustomPacketPayload {
        public static final Type<FolderPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "items_dossier"));
        public static final StreamCodec<ByteBuf, FolderPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), FolderPayload::tabId,
                ByteBufCodecs.stringUtf8(64), FolderPayload::name,
                FolderPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, ItemEditsNetwork::handleAll);
        registrar.playToServer(SavePayload.TYPE, SavePayload.STREAM_CODEC, ItemEditsNetwork::handleSave);
        registrar.playToServer(FolderPayload.TYPE, FolderPayload.STREAM_CODEC, ItemEditsNetwork::handleFolder);
    }

    public static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(ItemEdits::install);
    }

    /** Seuls les administrateurs (ou OP) modifient les items. */
    public static boolean canEdit(ServerPlayer player) {
        return Staff.shown(player) == Grade.ADMINISTRATEUR;
    }

    private static void handleAll(AllPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            ItemEdits.loadState(payload.json());
            ItemEdits.lastChanged = payload.changed();
            ItemEdits.lastChangedBy = payload.by();
            ItemEdits.listener.run();
        });
    }

    private static void handleSave(SavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les items."), true);
                return;
            }
            JsonObject edit = null;
            if (!payload.json().isBlank()) {
                try {
                    edit = JsonParser.parseString(payload.json()).getAsJsonObject();
                } catch (Exception e) {
                    return;
                }
            }
            ItemEdits.set(payload.id(), edit);
            ItemEditsData.get(player.server).store(ItemEdits.stateJson());
            PandoraMC.LOGGER.info("PandoraMC : {} a actualisé l'item {}", player.getGameProfile().getName(), payload.id());
            PacketDistributor.sendToAllPlayers(new AllPayload(ItemEdits.stateJson(), payload.id(), player.getGameProfile().getName()));
        });
    }

    private static void handleFolder(FolderPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !canEdit(player)) return;
            String tabId = payload.tabId();
            if (tabId.isEmpty()) {
                tabId = ItemEdits.freeExtra();
                if (tabId == null) {
                    player.displayClientMessage(Component.literal("Plus de place pour un nouveau dossier (" + ItemEdits.EXTRA_TABS + " au plus)."), true);
                    return;
                }
            }
            ItemEdits.setFolder(tabId, payload.name());
            ItemEditsData.get(player.server).store(ItemEdits.stateJson());
            PacketDistributor.sendToAllPlayers(new AllPayload(ItemEdits.stateJson(), "dossier:" + tabId, player.getGameProfile().getName()));
        });
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        ItemEdits.loadState(ItemEditsData.get(event.getServer()).state());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ItemEdits.loadState("");
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new AllPayload(ItemEdits.stateJson(), "", ""));
        }
    }
}
