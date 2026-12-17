package fr.pandoramc.carnet;

import java.util.List;
import java.util.function.Consumer;

import com.mojang.serialization.Codec;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Carnet de recettes et pages de recette.
 * - Une page pliée (vierge) tire au hasard une recette « page à trouver » (selon sa rareté) au premier clic droit,
 *   puis s'ouvre. Le pourcentage de loot ne décide que si une page tombe.
 * - S'il n'existe aucune recette, la page reste pliée et un message d'erreur s'affiche quand on la tient.
 * - Dans l'inventaire, on lâche la page sur le carnet pour y ajouter sa recette (voir {@link RecipeBookItem}).
 */
public final class Carnet {
    public static final String NO_RECIPE = "Il n'existe aucune recette pour l'instant.";

    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);

    /** Recettes ajoutées au carnet (ids), dans l'ordre où on les a trouvées. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<List<String>>> BOOK_RECIPES =
            COMPONENTS.registerComponentType("carnet_recettes", builder -> builder
                    .persistent(Codec.STRING.listOf())
                    .networkSynchronized(ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list())));

    /** Recette écrite sur une page (id) ; absente = page vierge. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> PAGE_RECIPE =
            COMPONENTS.registerComponentType("page_recette", builder -> builder
                    .persistent(Codec.STRING)
                    .networkSynchronized(ByteBufCodecs.STRING_UTF8));

    /** Côté client : ouvre l'écran du carnet (branché par le client, rien sur un serveur). */
    public static Consumer<ItemStack> openBook = stack -> {};
    /** Côté client : lit une page de recette seule (branché par le client, rien sur un serveur). */
    public static Consumer<Recipes.Recipe> openPage = r -> {};
    /** Côté client : affiche une petite notification (branché par le client). */
    public static Consumer<ToastPayload> showToast = p -> {};

    private Carnet() {}

    public static void register(IEventBus modEventBus) {
        COMPONENTS.register(modEventBus);
        modEventBus.addListener(Carnet::registerPayloads);
        modEventBus.addListener(Recipes::register);
    }

    // ---- notification ----

    /** Serveur → client : notification « carnet » (titre, texte, icône = id d'item, couleur du titre). */
    public record ToastPayload(String title, String text, String icon, int color) implements CustomPacketPayload {
        public static final Type<ToastPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "carnet_note"));
        public static final StreamCodec<ByteBuf, ToastPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), ToastPayload::title,
                ByteBufCodecs.stringUtf8(256), ToastPayload::text,
                ByteBufCodecs.stringUtf8(256), ToastPayload::icon,
                ByteBufCodecs.INT, ToastPayload::color,
                ToastPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : ouvre la page qu'on vient de déplier (id de la recette tirée). */
    public record OpenPagePayload(String id) implements CustomPacketPayload {
        public static final Type<OpenPagePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "carnet_ouvrir_page"));
        public static final StreamCodec<ByteBuf, OpenPagePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(64), OpenPagePayload::id,
                OpenPagePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(ToastPayload.TYPE, ToastPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> showToast.accept(p)));
        registrar.playToClient(OpenPagePayload.TYPE, OpenPagePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            Recipes.Recipe r = Recipes.get(p.id());
            if (r != null) openPage.accept(r);
        }));
    }

    public static final int GOLD = 0xFFD27A, RED = 0xFF8A80;

    static void toast(Player player, String title, String text, String icon, int color) {
        if (player instanceof ServerPlayer sp) PacketDistributor.sendToPlayer(sp, new ToastPayload(title, text, icon, color));
    }

    static void pageSound(Player player) {
        player.level().playSound(player.level().isClientSide ? player : null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1.0F, 1.0F);
    }

    /**
     * Notification d'un clic dans l'inventaire, fait des deux côtés : en créatif c'est le client qui la montre
     * (le serveur ne voit pas ces clics), sinon le serveur.
     */
    static void notify(Player player, String title, String text, String icon, int color, boolean sound) {
        boolean client = player.level().isClientSide;
        if (client != player.isCreative()) return;
        if (client) showToast.accept(new ToastPayload(title, text, icon, color));
        else toast(player, title, text, icon, color);
        if (sound) pageSound(player);
    }

    /** Bruit de page pour un clic dans l'inventaire, joué une seule fois (client en créatif, sinon serveur). */
    static void clickSound(Player player) {
        if (player.level().isClientSide == player.isCreative()) pageSound(player);
    }

    // ---- tirage des pages ----

    public static boolean isBlankPage(ItemStack stack) {
        return stack.getItem() instanceof RecipePageItem && Recipes.get(stack.get(PAGE_RECIPE.get())) == null;
    }

    /** Serveur : déplie une page vierge = tire sa recette (selon la rareté). Renvoie null s'il n'existe aucune recette. */
    static Recipes.Recipe unfold(ServerPlayer player, ItemStack stack) {
        Recipes.Recipe r = Recipes.draw(player.getRandom());
        if (r == null) return null;
        stack.set(PAGE_RECIPE.get(), r.id());
        pageSound(player);
        PacketDistributor.sendToPlayer(player, new OpenPagePayload(r.id()));
        return r;
    }

    /** Chaque seconde : erreur si on tient une page vierge et qu'il n'existe aucune recette. */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 20 != 0) return;
        if (!Recipes.pageRecipes().isEmpty()) return;
        for (InteractionHand hand : InteractionHand.values()) {
            if (isBlankPage(player.getItemInHand(hand))) {
                player.displayClientMessage(Component.literal(NO_RECIPE).withStyle(ChatFormatting.RED), true);
                break;
            }
        }
    }
}
