package fr.pandoramc.catalogue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.carnet.Carnet;
import fr.pandoramc.food.Expiry;
import fr.pandoramc.staff.Grade;
import fr.pandoramc.staff.Staff;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Catalogue de troc (champ "catalogue" des blocs) : un joueur y présente des articles (n'importe quel item, une description,
 * une annotation au crayon et ce qu'il veut en échange). Tenu en main ou posé, son propriétaire le modifie ; une fois posé,
 * tout le monde peut le parcourir. C'est une vitrine : rien ne s'échange dedans, les items affichés ne sont que des images.
 *
 * Le contenu est un {@link CompoundTag} (composant de l'item, NBT du bloc) : Proprio (uuid), Nom, Titre, Accueil (mot libre), Articles. Le serveur
 * vérifie et nettoie tout ce qu'il reçoit. Un article illisible (mod retiré) reste dans le livre sans casser les autres.
 */
public final class Catalogues {
    public static final int MAX_ARTICLES = 48, MAX_PRIX = 3, MAX_QTE = 999;
    public static final int MAX_TITRE = 28, MAX_DESC = 160, MAX_NOTE = 60, MAX_ACCUEIL = 200, LIGNES_ACCUEIL = 7;
    /** Taille max (octets) d'un item enregistré : au-delà, on ne garde que l'item de base. */
    private static final int MAX_ITEM_NBT = 6000;

    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, PandoraMC.MODID);
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<CustomData>> CONTENU =
            COMPONENTS.registerComponentType("catalogue", b -> b.persistent(CustomData.CODEC).networkSynchronized(CustomData.STREAM_CODEC));

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    private static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CatalogueBlockEntity>> CATALOGUE =
            BLOCK_ENTITIES.register("catalogue", () -> BlockEntityType.Builder.of(CatalogueBlockEntity::new,
                    BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    /** Côté client : montre le catalogue reçu (branché par PandoraMCClient). */
    public static Consumer<OuvrirPayload> opener = p -> {};

    private Catalogues() {}

    public static void add(DeferredBlock<? extends Block> block) {
        BLOCKS.add(block);
    }

    public static void register(IEventBus modEventBus) {
        COMPONENTS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);
        modEventBus.addListener(Catalogues::registerPayloads);
    }

    // ---------------------------------------------------------------- contenu

    /** Un item demandé (ou proposé) et sa quantité. */
    public record Lot(ItemStack item, int qte) {
        public CompoundTag save(HolderLookup.Provider registries) {
            CompoundTag t = new CompoundTag();
            if (!item.isEmpty()) t.put("Item", item.save(registries));
            t.putInt("Qte", qte);
            return t;
        }

        public static Lot load(CompoundTag t, HolderLookup.Provider registries) {
            ItemStack stack = t.contains("Item", Tag.TAG_COMPOUND)
                    ? ItemStack.parse(registries, t.getCompound("Item")).orElse(ItemStack.EMPTY) : ItemStack.EMPTY;
            return new Lot(stack, Math.clamp(t.getInt("Qte"), 1, MAX_QTE));
        }
    }

    /** Un article ; prix vide = à discuter. */
    public record Article(Lot objet, String description, String note, List<Lot> prix) {
        public CompoundTag save(HolderLookup.Provider registries) {
            CompoundTag t = objet.save(registries);
            t.putString("Desc", description);
            t.putString("Note", note);
            ListTag list = new ListTag();
            for (Lot l : prix) list.add(l.save(registries));
            t.put("Prix", list);
            return t;
        }

        public static Article load(CompoundTag t, HolderLookup.Provider registries) {
            List<Lot> prix = new ArrayList<>();
            ListTag list = t.getList("Prix", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size() && prix.size() < MAX_PRIX; i++) {
                Lot l = Lot.load(list.getCompound(i), registries);
                if (!l.item().isEmpty()) prix.add(l);
            }
            return new Article(Lot.load(t, registries), t.getString("Desc"), t.getString("Note"), List.copyOf(prix));
        }
    }

    public static ListTag articles(CompoundTag data) {
        return data.getList("Articles", Tag.TAG_COMPOUND);
    }

    public static CompoundTag data(ItemStack stack) {
        CustomData d = stack.get(CONTENU.get());
        return d == null ? new CompoundTag() : d.copyTag();
    }

    public static void setData(ItemStack stack, CompoundTag data) {
        if (data.isEmpty()) stack.remove(CONTENU.get());
        else stack.set(CONTENU.get(), CustomData.of(data));
    }

    public static Optional<UUID> owner(CompoundTag data) {
        return data.hasUUID("Proprio") ? Optional.of(data.getUUID("Proprio")) : Optional.empty();
    }

    /** Serveur : le premier qui ouvre (ou pose) un catalogue vierge en devient le propriétaire ; son nom RP est tenu à jour. */
    static boolean bind(CompoundTag data, Player player) {
        Optional<UUID> owner = owner(data);
        if (owner.isPresent() && !owner.get().equals(player.getUUID())) return false;
        String name = Carnet.rpName(player);
        if (owner.isPresent() && data.getString("Nom").equals(name)) return false;
        data.putUUID("Proprio", player.getUUID());
        data.putString("Nom", name);
        return true;
    }

    /** Propriétaire du catalogue, ou administrateur (modération). */
    static boolean canEdit(CompoundTag data, ServerPlayer player) {
        return owner(data).map(player.getUUID()::equals).orElse(true) || Staff.shown(player) == Grade.ADMINISTRATEUR;
    }

    public static String clean(String s, int max) {
        StringBuilder b = new StringBuilder();
        s.codePoints().filter(c -> c >= ' ' && c != 127 && c != '§').forEach(b::appendCodePoint);
        String out = b.toString().strip();
        return out.length() > max ? out.substring(0, max) : out;
    }

    /** Comme {@link #clean(String, int)}, en gardant les retours à la ligne ({@code lines} lignes au plus). */
    static String clean(String s, int max, int lines) {
        String out = s.lines().limit(lines).map(l -> clean(l, max)).collect(Collectors.joining("\n")).strip();
        return out.length() > max ? out.substring(0, max) : out;
    }

    /** L'image d'un item : sans son contenu (coffre rempli, livre écrit...), ni sa date de péremption. */
    private static ItemStack picture(ItemStack stack, HolderLookup.Provider registries) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        ItemStack s = Expiry.withoutExpiry(stack.copyWithCount(1));
        for (DataComponentType<?> type : List.of(DataComponents.CONTAINER, DataComponents.BUNDLE_CONTENTS, DataComponents.BLOCK_ENTITY_DATA,
                DataComponents.ENTITY_DATA, DataComponents.BUCKET_ENTITY_DATA, DataComponents.CHARGED_PROJECTILES, DataComponents.CONTAINER_LOOT,
                DataComponents.WRITTEN_BOOK_CONTENT, DataComponents.WRITABLE_BOOK_CONTENT, DataComponents.BEES, CONTENU.get(),
                fr.pandoramc.ecriture.Ecriture.CONTENU.get())) {
            if (s.has(type)) s.remove(type);
        }
        return s.save(registries).sizeInBytes() > MAX_ITEM_NBT ? new ItemStack(s.getItem()) : s;
    }

    public static Lot clean(Lot lot, HolderLookup.Provider registries) {
        return new Lot(picture(lot.item(), registries), Math.clamp(lot.qte(), 1, MAX_QTE));
    }

    // ---------------------------------------------------------------- réseau

    public static final int EN_MAIN = 0, AUTRE_MAIN = 1, POSE = 2;

    /** Où est le catalogue : dans une main du joueur, ou posé en {@code pos}. */
    public record Lieu(int genre, BlockPos pos) {
        public static final StreamCodec<ByteBuf, Lieu> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Lieu::genre, BlockPos.STREAM_CODEC, Lieu::pos, Lieu::new);

        static Lieu main(InteractionHand hand) {
            return new Lieu(hand == InteractionHand.MAIN_HAND ? EN_MAIN : AUTRE_MAIN, BlockPos.ZERO);
        }
    }

    /** Serveur → client : le contenu du catalogue ; {@code ouvrir} = ouvrir l'écran, sinon seulement le mettre à jour. */
    public record OuvrirPayload(Lieu lieu, CompoundTag data, boolean modifiable, boolean ouvrir) implements CustomPacketPayload {
        public static final Type<OuvrirPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "catalogue_ouvrir"));
        public static final StreamCodec<ByteBuf, OuvrirPayload> STREAM_CODEC = StreamCodec.composite(
                Lieu.STREAM_CODEC, OuvrirPayload::lieu, ByteBufCodecs.COMPOUND_TAG, OuvrirPayload::data,
                ByteBufCodecs.BOOL, OuvrirPayload::modifiable, ByteBufCodecs.BOOL, OuvrirPayload::ouvrir, OuvrirPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Relire (le livre a changé), titre, écrire l'article n (n = nombre d'articles : l'ajouter), le retirer, le monter ou le descendre, mot d'accueil. */
    public static final int LIRE = 0, TITRE = 1, ECRIRE = 2, RETIRER = 3, MONTER = 4, DESCENDRE = 5, ACCUEIL = 6;

    /** Client → serveur : une modification du catalogue. */
    public record ActionPayload(Lieu lieu, int action, int index, CompoundTag data) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "catalogue_action"));
        public static final StreamCodec<ByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.composite(
                Lieu.STREAM_CODEC, ActionPayload::lieu, ByteBufCodecs.VAR_INT, ActionPayload::action,
                ByteBufCodecs.VAR_INT, ActionPayload::index, ByteBufCodecs.COMPOUND_TAG, ActionPayload::data, ActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(OuvrirPayload.TYPE, OuvrirPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> opener.accept(p)));
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) handle(sp, p);
        }));
    }

    static void send(ServerPlayer player, Lieu lieu, CompoundTag data, boolean open) {
        PacketDistributor.sendToPlayer(player, new OuvrirPayload(lieu, data, canEdit(data, player), open));
    }

    /** Clic droit, catalogue en main. */
    static void openHeld(ServerPlayer player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        CompoundTag data = data(stack);
        if (bind(data, player)) setData(stack, data);
        send(player, Lieu.main(hand), data, true);
    }

    private static void handle(ServerPlayer player, ActionPayload p) {
        ItemStack held = ItemStack.EMPTY;
        CatalogueBlockEntity block = null;
        CompoundTag data;
        if (p.lieu().genre() == POSE) {
            BlockPos pos = p.lieu().pos();
            if (!player.level().isLoaded(pos) || !player.canInteractWithBlock(pos, 4.0)
                    || !(player.level().getBlockEntity(pos) instanceof CatalogueBlockEntity be)) return;
            block = be;
            data = be.data().copy();
        } else {
            held = player.getItemInHand(p.lieu().genre() == EN_MAIN ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND);
            if (!(held.getItem() instanceof CatalogueItem)) return;
            data = data(held);
        }
        if (p.action() != LIRE) {
            if (player.isSpectator() || !canEdit(data, player) || !apply(data, p, player.registryAccess())) {
                send(player, p.lieu(), data, false);
                return;
            }
            if (block != null) block.setData(data);
            else setData(held, data);
        }
        send(player, p.lieu(), data, false);
    }

    private static boolean apply(CompoundTag data, ActionPayload p, HolderLookup.Provider registries) {
        ListTag list = articles(data);
        int i = p.index();
        switch (p.action()) {
            case TITRE -> data.putString("Titre", clean(p.data().getString("Titre"), MAX_TITRE));
            case ACCUEIL -> data.putString("Accueil", clean(p.data().getString("Accueil"), MAX_ACCUEIL, LIGNES_ACCUEIL));
            case ECRIRE -> {
                if (i < 0 || i > list.size() || i >= MAX_ARTICLES) return false;
                Article a = Article.load(p.data(), registries);
                if (a.objet().item().isEmpty()) return false;
                CompoundTag t = new Article(clean(a.objet(), registries), clean(a.description(), MAX_DESC), clean(a.note(), MAX_NOTE),
                        a.prix().stream().map(l -> clean(l, registries)).toList()).save(registries);
                if (i == list.size()) list.add(t);
                else list.set(i, t);
            }
            case RETIRER -> {
                if (i < 0 || i >= list.size()) return false;
                list.remove(i);
            }
            case MONTER, DESCENDRE -> {
                int j = p.action() == MONTER ? i - 1 : i + 1;
                if (i < 0 || j < 0 || i >= list.size() || j >= list.size()) return false;
                Tag a = list.get(i).copy(), b = list.get(j).copy();
                list.set(i, b);
                list.set(j, a);
            }
            default -> {
                return false;
            }
        }
        data.put("Articles", list);
        return true;
    }
}
