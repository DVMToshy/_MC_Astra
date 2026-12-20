package fr.pandoramc.station;

import java.util.OptionalInt;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.FriendlyByteBuf;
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

    /** Client → serveur : item choisi dans la recherche de l'écran admin du marchand. */
    public record AdminItemPayload(boolean output, ResourceLocation item) implements CustomPacketPayload {
        public static final Type<AdminItemPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "admin_item"));
        public static final StreamCodec<ByteBuf, AdminItemPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, AdminItemPayload::output,
                ResourceLocation.STREAM_CODEC, AdminItemPayload::item,
                AdminItemPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client → serveur : habille le PNJ du menu admin. {@code slot} : 0 tête, 1 haut, 2 bas, 3 chaussures ;
     * {@code item} = minecraft:air pour retirer la pièce.
     */
    public record AdminOutfitPayload(int slot, ResourceLocation item) implements CustomPacketPayload {
        public static final Type<AdminOutfitPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "admin_outfit"));
        public static final StreamCodec<ByteBuf, AdminOutfitPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, AdminOutfitPayload::slot,
                ResourceLocation.STREAM_CODEC, AdminOutfitPayload::item,
                AdminOutfitPayload::new);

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

    /** Client → serveur : skin dessiné dans le jeu (PNG 64×64), à mettre sur le PNJ en cours de configuration. */
    public record SkinUploadPayload(byte[] png, boolean slim) implements CustomPacketPayload {
        public static final Type<SkinUploadPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "skin_upload"));
        public static final StreamCodec<FriendlyByteBuf, SkinUploadPayload> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeByteArray(payload.png());
                    buf.writeBoolean(payload.slim());
                },
                buf -> new SkinUploadPayload(buf.readByteArray(SkinLibrary.MAX_BYTES), buf.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur (menu admin F6) : mettre ce skin sur le PNJ visé. */
    public record ApplySkinPayload(int entityId, byte[] png, boolean slim) implements CustomPacketPayload {
        public static final Type<ApplySkinPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "skin_apply"));
        public static final StreamCodec<FriendlyByteBuf, ApplySkinPayload> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.entityId());
                    buf.writeByteArray(payload.png());
                    buf.writeBoolean(payload.slim());
                },
                buf -> new ApplySkinPayload(buf.readVarInt(), buf.readByteArray(SkinLibrary.MAX_BYTES), buf.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : « envoie-moi l'image du skin custom:… ». */
    public record SkinRequestPayload(String id) implements CustomPacketPayload {
        public static final Type<SkinRequestPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "skin_request"));
        public static final StreamCodec<ByteBuf, SkinRequestPayload> STREAM_CODEC =
                ByteBufCodecs.stringUtf8(64).map(SkinRequestPayload::new, SkinRequestPayload::id);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : l'image d'un skin dessiné dans le jeu. */
    public record SkinDataPayload(String id, byte[] png) implements CustomPacketPayload {
        public static final Type<SkinDataPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "skin_data"));
        public static final StreamCodec<FriendlyByteBuf, SkinDataPayload> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeUtf(payload.id(), 64);
                    buf.writeByteArray(payload.png());
                },
                buf -> new SkinDataPayload(buf.readUtf(64), buf.readByteArray(SkinLibrary.MAX_BYTES)));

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
        PayloadRegistrar registrar = event.registrar("10");
        registrar.playToServer(RenamePayload.TYPE, RenamePayload.STREAM_CODEC, StationNetwork::handleRename);
        registrar.playToServer(SkinPayload.TYPE, SkinPayload.STREAM_CODEC, StationNetwork::handleSkin);
        registrar.playToServer(SkinUploadPayload.TYPE, SkinUploadPayload.STREAM_CODEC, StationNetwork::handleUpload);
        registrar.playToServer(ApplySkinPayload.TYPE, ApplySkinPayload.STREAM_CODEC, StationNetwork::handleApply);
        registrar.playToServer(SkinRequestPayload.TYPE, SkinRequestPayload.STREAM_CODEC, StationNetwork::handleRequest);
        registrar.playToClient(SkinDataPayload.TYPE, SkinDataPayload.STREAM_CODEC, StationNetwork::handleSkinData);
        registrar.playToServer(MenuActionPayload.TYPE, MenuActionPayload.STREAM_CODEC, StationNetwork::handleAction);
        registrar.playToServer(AdminItemPayload.TYPE, AdminItemPayload.STREAM_CODEC, StationNetwork::handleAdminItem);
        registrar.playToServer(AdminOutfitPayload.TYPE, AdminOutfitPayload.STREAM_CODEC, StationNetwork::handleAdminOutfit);
        registrar.playToClient(RecipesPayload.TYPE, RecipesPayload.STREAM_CODEC, StationNetwork::handleRecipes);
        SaleChestMenu.registerPayloads(registrar);
        MerchantSettings.registerPayloads(registrar);
        NpcDirectory.registerPayloads(registrar);
        registrar.playToClient(fr.pandoramc.money.BalancePayload.TYPE, fr.pandoramc.money.BalancePayload.STREAM_CODEC,
                fr.pandoramc.money.BalancePayload::handle);
        registrar.playToClient(fr.pandoramc.staff.GradePayload.TYPE, fr.pandoramc.staff.GradePayload.STREAM_CODEC,
                fr.pandoramc.staff.GradePayload::handle);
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

    private static void handleAdminItem(AdminItemPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            var player = context.player();
            if (fr.pandoramc.staff.Staff.isOp(player) && player.containerMenu instanceof EditMenu menu && menu.stillValid(player)) {
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(payload.item())
                        .ifPresent(item -> menu.addItem(player, payload.output(), item));
            }
        });
    }

    private static void handleAdminOutfit(AdminOutfitPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            var player = context.player();
            if (fr.pandoramc.staff.Staff.isOp(player) && player.containerMenu instanceof EditMenu menu && menu.stillValid(player)
                    && menu.host() instanceof MerchantNpc npc) {
                npc.dress(payload.slot(), payload.item());
            }
        });
    }

    private static void handleRename(RenamePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (fr.pandoramc.staff.Staff.isOp(context.player()) && context.player().containerMenu instanceof EditMenu menu) {
                menu.rename(payload.name());
            }
        });
    }

    private static void handleSkin(SkinPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (fr.pandoramc.staff.Staff.isOp(context.player()) && context.player().containerMenu instanceof EditMenu menu) {
                menu.setSkin(payload.source(), payload.slim());
            }
        });
    }

    private static void handleUpload(SkinUploadPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            var player = context.player();
            if (!fr.pandoramc.staff.Staff.isOp(player) || !(player.containerMenu instanceof EditMenu menu)) return;
            if (!SkinLibrary.looksLikePng(payload.png()) || player.getServer() == null) return;
            String id = SkinLibrary.get(player.getServer()).add(payload.png());
            menu.setSkin(id, payload.slim());
        });
    }

    private static void handleApply(ApplySkinPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            var player = context.player();
            if (!fr.pandoramc.staff.Staff.isOp(player) || player.getServer() == null || !SkinLibrary.looksLikePng(payload.png())) return;
            if (!(player.level().getEntity(payload.entityId()) instanceof MerchantNpc npc)) return;
            if (npc.distanceToSqr(player) > 64 * 64) return;
            String id = SkinLibrary.get(player.getServer()).add(payload.png());
            npc.setSkin(id, payload.slim());
            player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    "Skin appliqué à « " + npc.config().name + " »."), true);
        });
    }

    private static void handleRequest(SkinRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || player.getServer() == null) return;
            byte[] png = SkinLibrary.get(player.getServer()).get(payload.id());
            if (png != null) PacketDistributor.sendToPlayer(player, new SkinDataPayload(payload.id(), png));
        });
    }

    private static void handleSkinData(SkinDataPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> fr.pandoramc.station.client.SkinCache.receive(payload.id(), payload.png()));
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
