package fr.pandoramc.station;

import java.util.OptionalInt;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Paquets réseau des stations et PNJ. */
public final class StationNetwork {
    private StationNetwork() {}

    /** Client → serveur : nouveau nom tapé par l'admin dans le menu de configuration. */
    public record RenamePayload(String name) implements CustomPacketPayload {
        public static final Type<RenamePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "station_rename"));
        public static final StreamCodec<ByteBuf, RenamePayload> STREAM_CODEC =
                ByteBufCodecs.stringUtf8(StationConfig.MAX_NAME_LENGTH * 4).map(RenamePayload::new, RenamePayload::name);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : skin tapé par l'admin (pseudo Minecraft ou lien vers une image). */
    public record SkinPayload(String source, boolean slim) implements CustomPacketPayload {
        public static final Type<SkinPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "merchant_skin"));
        public static final StreamCodec<ByteBuf, SkinPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(StationConfig.MAX_SKIN_LENGTH * 4), SkinPayload::source,
                ByteBufCodecs.BOOL, SkinPayload::slim,
                SkinPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : toutes les recettes du menu qui vient de s'ouvrir (aucune limite de nombre). */
    public record RecipesPayload(int containerId, StationConfig config) implements CustomPacketPayload {
        public static final Type<RecipesPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "station_recipes"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RecipesPayload> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.containerId());
                    payload.config().write(buf);
                },
                buf -> new RecipesPayload(buf.readVarInt(), StationConfig.read(buf)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client → serveur : clic sur un bouton d'un menu (achat, recette choisie...).
     * Remplace le paquet de Minecraft, dont le numéro de bouton est trop petit pour des listes sans limite.
     */
    public record MenuActionPayload(int containerId, int action) implements CustomPacketPayload {
        public static final Type<MenuActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "menu_action"));
        public static final StreamCodec<ByteBuf, MenuActionPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, MenuActionPayload::containerId,
                ByteBufCodecs.VAR_INT, MenuActionPayload::action,
                MenuActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("3");
        registrar.playToServer(RenamePayload.TYPE, RenamePayload.STREAM_CODEC, StationNetwork::handleRename);
        registrar.playToServer(SkinPayload.TYPE, SkinPayload.STREAM_CODEC, StationNetwork::handleSkin);
        registrar.playToServer(MenuActionPayload.TYPE, MenuActionPayload.STREAM_CODEC, StationNetwork::handleAction);
        registrar.playToClient(RecipesPayload.TYPE, RecipesPayload.STREAM_CODEC, StationNetwork::handleRecipes);
    }

    /** Ouvre un menu puis envoie ses recettes au joueur. */
    public static void open(ServerPlayer player, MenuProvider provider, StationConfig config) {
        OptionalInt id = player.openMenu(provider);
        if (id.isPresent()) {
            sendRecipes(player, id.getAsInt(), config);
        }
    }

    /** Envoie une copie des recettes au menu ouvert du joueur. */
    public static void sendRecipes(ServerPlayer player, int containerId, StationConfig config) {
        PacketDistributor.sendToPlayer(player, new RecipesPayload(containerId, config.copy()));
    }

    private static void handleRename(RenamePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().hasPermissions(2) && context.player().containerMenu instanceof EditMenu menu) {
                menu.rename(payload.name());
            }
        });
    }

    private static void handleSkin(SkinPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().hasPermissions(2) && context.player().containerMenu instanceof EditMenu menu) {
                menu.setSkin(payload.source(), payload.slim());
            }
        });
    }

    private static void handleAction(MenuActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            var player = context.player();
            var menu = player.containerMenu;
            if (menu.containerId == payload.containerId() && menu instanceof ConfigMenu
                    && !player.isSpectator() && menu.stillValid(player)) {
                if (menu.clickMenuButton(player, payload.action())) menu.broadcastChanges();
            }
        });
    }

    private static void handleRecipes(RecipesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player().containerMenu.containerId == payload.containerId()
                    && context.player().containerMenu instanceof ConfigMenu menu) {
                menu.receiveConfig(payload.config());
            }
        });
    }
}
