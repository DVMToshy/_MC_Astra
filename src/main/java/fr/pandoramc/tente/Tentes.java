package fr.pandoramc.tente;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.assise.Assises;
import fr.pandoramc.content.ContentBlock;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Tentes et abris aménageables ("amenager" dans le JSON du bloc) : des emplacements prédéfinis où le joueur installe ses propres
 * meubles (lit, sac de couchage, lampe, caisse). Maj + clic droit ouvre l'écran ; un clic droit utilise le meuble visé :
 * les caisses et les coffres installés servent de rangement.
 */
public final class Tentes {
    /**
     * Un emplacement. x, y, z = milieu du dessous (pixels, tente tournée vers le nord, déjà agrandie) ; tour = rotation du
     * meuble en degrés ; boite = place disponible (largeur, hauteur, longueur) ; accepte = blocs qu'on peut y mettre ;
     * poses = place exacte de certains meubles (x, z, tour), calculée pour qu'ils tiennent à leur vraie taille.
     */
    public record Emplacement(String nom, String type, double x, double y, double z, float tour, double[] boite, Set<ResourceLocation> accepte,
                              Map<ResourceLocation, double[]> poses) {
        public boolean lit() {
            return type.equals("lit");
        }

        /** Où va ce meuble : x, z (milieu de son bloc) et rotation. */
        public double[] pose(ItemStack stack) {
            double[] p = poses.get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
            return p != null ? p : new double[] {x, z, tour};
        }

        public boolean accepte(ItemStack stack) {
            return stack.getItem() instanceof BlockItem && accepte.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        }
    }

    static List<Emplacement> lire(JsonArray liste) {
        List<Emplacement> out = new ArrayList<>();
        for (JsonElement e : liste) {
            JsonObject o = e.getAsJsonObject();
            JsonArray b = o.getAsJsonArray("boite");
            Set<ResourceLocation> accepte = new HashSet<>();
            o.getAsJsonArray("accepte").forEach(id -> accepte.add(id(id.getAsString())));
            Map<ResourceLocation, double[]> poses = new HashMap<>();
            if (o.has("poses")) o.getAsJsonObject("poses").entrySet().forEach(p -> {
                JsonArray a = p.getValue().getAsJsonArray();
                poses.put(id(p.getKey()), new double[] {a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()});
            });
            out.add(new Emplacement(o.get("nom").getAsString(), o.get("type").getAsString(), o.get("x").getAsDouble(), o.get("y").getAsDouble(),
                    o.get("z").getAsDouble(), o.get("tour").getAsFloat(),
                    new double[] {b.get(0).getAsDouble(), b.get(1).getAsDouble(), b.get(2).getAsDouble()}, accepte, poses));
        }
        return List.copyOf(out);
    }

    /** « caisse_militaire » = bloc du mod, « minecraft:chest » = bloc du jeu. */
    private static ResourceLocation id(String texte) {
        return texte.contains(":") ? ResourceLocation.parse(texte) : ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, texte);
    }

    // ---- Registres ----
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    private static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TenteBlockEntity>> TENTE = BLOCK_ENTITIES.register("tente",
            () -> BlockEntityType.Builder.of(TenteBlockEntity::new, BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static void add(DeferredBlock<? extends Block> block) {
        BLOCKS.add(block);
    }

    // ---- Réseau (client → serveur) ----
    /** Met l'objet de cette case d'inventaire dans l'emplacement (case -1 = reprendre ce qui y est). */
    public record Amenager(BlockPos pos, int emplacement, int casier) implements CustomPacketPayload {
        public static final Type<Amenager> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "tente_amenager"));
        public static final StreamCodec<ByteBuf, Amenager> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Amenager::pos,
                ByteBufCodecs.INT, Amenager::emplacement, ByteBufCodecs.INT, Amenager::casier, Amenager::new);

        @Override
        public Type<Amenager> type() {
            return TYPE;
        }
    }

    /** Clic droit sur un meuble de la tente : s'allonger, s'asseoir, ouvrir la caisse, allumer ou éteindre la lampe. */
    public record Utiliser(BlockPos pos, int emplacement) implements CustomPacketPayload {
        public static final Type<Utiliser> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "tente_utiliser"));
        public static final StreamCodec<ByteBuf, Utiliser> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Utiliser::pos,
                ByteBufCodecs.INT, Utiliser::emplacement, Utiliser::new);

        @Override
        public Type<Utiliser> type() {
            return TYPE;
        }
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToServer(Amenager.TYPE, Amenager.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> amenager((ServerPlayer) ctx.player(), p)));
        registrar.playToServer(Utiliser.TYPE, Utiliser.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> utiliser((ServerPlayer) ctx.player(), p)));
    }

    /** La tente à cet endroit si le joueur en est assez près pour y toucher, sinon null. */
    private static TenteBlockEntity proche(ServerPlayer player, BlockPos pos, int emplacement) {
        if (player.isSpectator() || !player.isAlive() || !player.level().isLoaded(pos) || player.distanceToSqr(Vec3.atCenterOf(pos)) > 64) return null;
        return player.level().getBlockEntity(pos) instanceof TenteBlockEntity t && emplacement >= 0 && emplacement < t.emplacements().size() ? t : null;
    }

    private static void amenager(ServerPlayer player, Amenager p) {
        TenteBlockEntity tente = proche(player, p.pos(), p.emplacement());
        if (tente == null) return;
        if (tente.plein(p.emplacement())) {   // jamais de rangement retiré avec son contenu
            player.displayClientMessage(Component.literal("Vide d'abord ce rangement."), true);
            return;
        }
        ItemStack nouveau = ItemStack.EMPTY;
        if (p.casier() >= 0) {
            if (p.casier() >= player.getInventory().items.size()) return;
            ItemStack source = player.getInventory().items.get(p.casier());
            if (!tente.emplacements().get(p.emplacement()).accepte(source)) return;
            // Le même meuble est déjà là : rien à faire.
            if (ItemStack.isSameItemSameComponents(source, tente.objet(p.emplacement()))) return;
            // Pris dans l'inventaire même en créatif : l'ancien meuble est toujours rendu, sinon on en fabriquerait à chaque échange.
            nouveau = source.split(1);
        }
        ItemStack ancien = tente.objet(p.emplacement());
        if (ancien.isEmpty() && nouveau.isEmpty()) return;
        // Quelqu'un est installé dessus : il se lève.
        ContentBlock.Seat place = siege(ancien);
        if (place != null) Assises.lever(player.level(), tente.point(p.emplacement(), place));
        tente.poser(p.emplacement(), nouveau);
        if (!ancien.isEmpty() && !player.getInventory().add(ancien)) player.drop(ancien, false);
        player.level().playSound(null, p.pos(), nouveau.isEmpty() ? SoundEvents.ITEM_PICKUP : SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 0.7F, 0.9F);
    }

    private static void utiliser(ServerPlayer player, Utiliser p) {
        TenteBlockEntity tente = proche(player, p.pos(), p.emplacement());
        if (tente == null) return;
        ItemStack objet = tente.objet(p.emplacement());
        ContentBlock.Seat place = siege(objet);
        if (place != null) {
            Assises.installer(player.level(), p.pos(), player, tente.point(p.emplacement(), place), tente.avant(p.emplacement()), place.lying());
            return;
        }
        if (cases(objet) > 0) {
            Container contenu = tente.rangement(p.emplacement());
            int rangees = contenu.getContainerSize() / 9;
            player.openMenu(new SimpleMenuProvider((id, inventaire, j) -> new ChestMenu(
                    rangees == 1 ? MenuType.GENERIC_9x1 : rangees == 2 ? MenuType.GENERIC_9x2 : MenuType.GENERIC_9x3, id, inventaire, contenu, rangees), objet.getHoverName()));
            player.level().playSound(null, p.pos(), SoundEvents.BARREL_OPEN, SoundSource.BLOCKS, 0.5F, 1.1F);
            return;
        }
        BlockItem autre = bascule(objet);
        if (autre != null) {
            tente.poser(p.emplacement(), new ItemStack(autre));
            player.level().playSound(null, p.pos(), SoundEvents.FLINTANDSTEEL_USE, SoundSource.BLOCKS, 0.5F, 1.3F);
        }
    }

    /** Où s'installer sur ce meuble (lit, sac de couchage, chaise), ou null. */
    static ContentBlock.Seat siege(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ContentBlock block ? block.seat() : null;
    }

    /** Nombre de cases de rangement de ce meuble une fois installé (0 = ce n'est pas un rangement). */
    public static int cases(ItemStack stack) {
        if (stack.is(Items.CHEST) || stack.is(Items.BARREL)) return 27;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!id.getNamespace().equals(PandoraMC.MODID)) return 0;
        String nom = id.getPath();
        if (nom.startsWith("caisse_militaire")) return 27;
        if (nom.startsWith("caisse_de_nourriture")) return 18;
        return nom.startsWith("boite_militaire") || nom.startsWith("boite_a_outils") || nom.startsWith("caisse_de_munitions") ? 9 : 0;
    }

    /** Lanterne allumée ↔ éteinte ; null pour les autres objets. */
    static BlockItem bascule(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!id.getNamespace().equals(PandoraMC.MODID)) return null;
        String autre = switch (id.getPath()) {
            case "lanterne" -> "lanterne_eteinte";
            case "lanterne_eteinte" -> "lanterne";
            default -> null;
        };
        return autre != null && BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, autre)) instanceof BlockItem item ? item : null;
    }

    /** Un clic droit sur ce meuble fait quelque chose. */
    public static boolean utilisable(ItemStack stack) {
        return siege(stack) != null || bascule(stack) != null || cases(stack) > 0;
    }

    private Tentes() {}
}
