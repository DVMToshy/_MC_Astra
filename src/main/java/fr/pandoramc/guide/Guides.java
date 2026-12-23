package fr.pandoramc.guide;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Livres tutoriels. Un livre = un item {@code guide_<nom>} (content/items) et ses pages, {@code assets/pandoramc/guides/<nom>.json}.
 * Les pages peuvent citer les réglages du serveur : ce qui est inscrit ici sous un nom s'écrit {@code {nom}} dans le texte.
 */
public final class Guides {
    /** Une ligne d'une liste calculée : objets, titre et sa couleur, explication. */
    public record Ligne(List<String> items, String titre, int couleur, String texte) {}

    private static final Map<String, Supplier<String>> VALEURS = new HashMap<>();
    private static final Map<String, BooleanSupplier> CONDITIONS = new HashMap<>();
    private static final Map<String, Supplier<List<Ligne>>> LISTES = new HashMap<>();
    private static final Map<String, Supplier<List<String>>> OBJETS = new HashMap<>();

    /** Côté client : ouvre un livre (branché par le client). */
    public static Consumer<String> ouvreur = nom -> {};

    private Guides() {}

    /** Valeur citée dans les textes : {@code {nom}}. */
    public static void valeur(String nom, Supplier<String> v) {
        VALEURS.put(nom, v);
    }

    /** Condition d'un élément : {@code "si": "nom"} ou {@code "sauf": "nom"}. */
    public static void condition(String nom, BooleanSupplier c) {
        CONDITIONS.put(nom, c);
    }

    /** Liste calculée : {@code {"liste": "nom"}}. */
    public static void liste(String nom, Supplier<List<Ligne>> l) {
        LISTES.put(nom, l);
    }

    /** Objets réglables : {@code @nom} dans une chaîne ou une fiche ({@code @+nom} : tous, avec des « + »). */
    public static void objets(String nom, Supplier<List<String>> l) {
        OBJETS.put(nom, l);
    }

    public static List<String> objets(String nom) {
        Supplier<List<String>> l = OBJETS.get(nom);
        if (l == null) PandoraMC.LOGGER.warn("PandoraMC : objets de guide inconnus « {} »", nom);
        return l == null ? List.of() : l.get();
    }

    @Nullable
    public static String valeur(String nom) {
        Supplier<String> v = VALEURS.get(nom);
        return v == null ? null : v.get();
    }

    public static boolean vrai(String nom) {
        BooleanSupplier c = CONDITIONS.get(nom);
        if (c == null) PandoraMC.LOGGER.warn("PandoraMC : condition de guide inconnue « {} »", nom);
        return c != null && c.getAsBoolean();
    }

    public static List<Ligne> liste(String nom) {
        Supplier<List<Ligne>> l = LISTES.get(nom);
        return l == null ? List.of() : l.get();
    }

    /** Client → serveur : un administrateur demande un exemplaire du livre. */
    public record Donner(String nom) implements CustomPacketPayload {
        public static final Type<Donner> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "guide_donner"));
        public static final StreamCodec<ByteBuf, Donner> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.stringUtf8(40), Donner::nom, Donner::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Donner.TYPE, Donner.STREAM_CODEC, (p, c) -> c.enqueueWork(() -> {
            if (!(c.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent se donner ce livre."), true);
                return;
            }
            ResourceLocation id = ResourceLocation.tryBuild(PandoraMC.MODID, "guide_" + p.nom());
            Item item = id == null ? null : BuiltInRegistries.ITEM.get(id);
            if (!(item instanceof GuideItem)) return;
            ItemStack s = new ItemStack(item);
            if (!player.getInventory().add(s)) player.drop(s, false);
        }));
    }
}
