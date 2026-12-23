package fr.pandoramc.immobilier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.carnet.Carnet;
import fr.pandoramc.catalogue.Catalogues;
import fr.pandoramc.catalogue.Catalogues.Lot;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.generateur.Bases;
import fr.pandoramc.generateur.Comptes;
import fr.pandoramc.immobilier.Immobilier.Agent;
import fr.pandoramc.immobilier.Immobilier.Bien;
import fr.pandoramc.immobilier.Immobilier.Categorie;
import fr.pandoramc.immobilier.Immobilier.Choix;
import fr.pandoramc.immobilier.Immobilier.Etat;
import fr.pandoramc.immobilier.Immobilier.Photo;
import fr.pandoramc.immobilier.Immobilier.Reglages;
import fr.pandoramc.immobilier.Immobilier.Terrain;
import fr.pandoramc.profil.Joueurs;
import fr.pandoramc.staff.Grade;
import fr.pandoramc.staff.Staff;
import io.netty.buffer.ByteBuf;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Catalogue immobilier, côté serveur : qui a le droit de quoi, modifications, terrains et photos. Le client n'envoie que des demandes ;
 * chaque droit est revérifié ici.
 */
public final class ImmobilierNetwork {
    /** Ce qu'un joueur demande. {@code id} : le bien, la catégorie... */
    public static final int LIRE = 0, OUVRIR = 1, AJOUTER = 2, ECRIRE = 3, SUPPRIMER = 4, RESTAURER = 5, DELIMITER = 6, VISER = 7, ALLER = 8,
            REGLAGES = 9, CATEGORIE = 10, SANS_CATEGORIE = 11, AGENT = 12, SANS_AGENT = 13, HABITER = 14, CONFIER = 15;
    /** Ce que le client fait de l'état reçu : le garder, ouvrir le livre, ouvrir la fiche à modifier. */
    public static final int GARDER = 0, LIVRE = 1, FICHE = 2;

    private static final int MORCEAU = 30_000;
    /** Un objet demandé en échange n'est qu'une image : au-delà de ce poids, l'item de base suffit. */
    private static final int MAX_OBJET = 500;

    /** Branchés par le client. */
    public static Consumer<EtatPayload> surEtat = p -> {};
    public static Consumer<ImagePayload> surImage = p -> {};
    public static Consumer<ViserPayload> surViser = p -> {};
    public static Runnable surChange = () -> {};
    /** Côté client : terrain en train d'être délimité (null = aucun) et agences où ce joueur travaille. */
    public static DelimPayload delim;
    public static MetierPayload metiers = new MetierPayload(false, List.of());

    /** Terrain en cours : le bien, et le premier coin s'il est posé. */
    private record Delim(int bien, BlockPos coin) {}

    private static final Map<UUID, Delim> DELIMS = new HashMap<>();

    /** Photo en train d'arriver, morceau par morceau. */
    private static final class Arrivee {
        final int bien, total;
        final byte[] octets;
        int recu, suivant;

        Arrivee(int bien, int total, int taille) {
            this.bien = bien;
            this.total = total;
            this.octets = new byte[taille];
        }
    }

    private static final Map<UUID, Arrivee> ARRIVEES = new HashMap<>();
    /** Photos demandées pendant la seconde en cours : { seconde, points }. */
    private static final Map<UUID, long[]> DEMANDES = new HashMap<>();

    private ImmobilierNetwork() {}

    // ---------------------------------------------------------------- messages

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> genre(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "immobilier_" + path));
    }

    /** Serveur → client : le catalogue vu par ce joueur. */
    public record EtatPayload(int mode, int bien, CompoundTag etat) implements CustomPacketPayload {
        public static final Type<EtatPayload> TYPE = genre("etat");
        public static final StreamCodec<ByteBuf, EtatPayload> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, EtatPayload::mode,
                ByteBufCodecs.VAR_INT, EtatPayload::bien, ByteBufCodecs.TRUSTED_COMPOUND_TAG, EtatPayload::etat, EtatPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Serveur → client : une agence a changé (qui la regarde la redemande) ; {@code staff} : administrateur, {@code agences} : celles
     * où ce joueur travaille.
     */
    public record MetierPayload(boolean staff, List<String> agences) implements CustomPacketPayload {
        public static final Type<MetierPayload> TYPE = genre("metier");
        public static final StreamCodec<ByteBuf, MetierPayload> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.BOOL, MetierPayload::staff,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), MetierPayload::agences, MetierPayload::new);

        boolean dans(String cle) {
            return staff || agences.contains(cle);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : sortir l'appareil photo pour ce bien. */
    public record ViserPayload(int bien, String nom, int prises, int max, int taille, boolean cacher, boolean main) implements CustomPacketPayload {
        public static final Type<ViserPayload> TYPE = genre("viser");
        public static final StreamCodec<ByteBuf, ViserPayload> STREAM_CODEC = StreamCodec.of((b, p) -> {
            ByteBufCodecs.VAR_INT.encode(b, p.bien);
            ByteBufCodecs.STRING_UTF8.encode(b, p.nom);
            b.writeByte(p.prises).writeByte(p.max).writeByte(p.taille).writeBoolean(p.cacher).writeBoolean(p.main);
        }, b -> new ViserPayload(ByteBufCodecs.VAR_INT.decode(b), ByteBufCodecs.STRING_UTF8.decode(b), b.readByte(), b.readByte(), b.readByte(),
                b.readBoolean(), b.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : terrain en train d'être délimité ; bien 0 = c'est fini. */
    public record DelimPayload(int bien, String nom, boolean premier, BlockPos coin) implements CustomPacketPayload {
        public static final Type<DelimPayload> TYPE = genre("delimiter");
        public static final StreamCodec<ByteBuf, DelimPayload> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, DelimPayload::bien,
                ByteBufCodecs.STRING_UTF8, DelimPayload::nom, ByteBufCodecs.BOOL, DelimPayload::premier, BlockPos.STREAM_CODEC, DelimPayload::coin,
                DelimPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : une demande. */
    public record ActionPayload(int action, int id, CompoundTag data) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = genre("action");
        public static final StreamCodec<ByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, ActionPayload::action,
                ByteBufCodecs.VAR_INT, ActionPayload::id, ByteBufCodecs.COMPOUND_TAG, ActionPayload::data, ActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : un morceau de photo ({@code taille} = poids de la photo entière). */
    public record MorceauPayload(int bien, int rang, int total, int taille, byte[] octets) implements CustomPacketPayload {
        public static final Type<MorceauPayload> TYPE = genre("morceau");
        public static final StreamCodec<ByteBuf, MorceauPayload> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, MorceauPayload::bien,
                ByteBufCodecs.VAR_INT, MorceauPayload::rang, ByteBufCodecs.VAR_INT, MorceauPayload::total, ByteBufCodecs.VAR_INT, MorceauPayload::taille,
                ByteBufCodecs.byteArray(MORCEAU), MorceauPayload::octets, MorceauPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : envoie-moi cette photo. */
    public record DemandePayload(int photo, boolean mini) implements CustomPacketPayload {
        public static final Type<DemandePayload> TYPE = genre("demande");
        public static final StreamCodec<ByteBuf, DemandePayload> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, DemandePayload::photo,
                ByteBufCodecs.BOOL, DemandePayload::mini, DemandePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : une photo (vide = introuvable). */
    public record ImagePayload(int photo, boolean mini, byte[] octets) implements CustomPacketPayload {
        public static final Type<ImagePayload> TYPE = genre("image");
        public static final StreamCodec<ByteBuf, ImagePayload> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, ImagePayload::photo,
                ByteBufCodecs.BOOL, ImagePayload::mini, ByteBufCodecs.byteArray(Photos.MAX_OCTETS), ImagePayload::octets, ImagePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToClient(EtatPayload.TYPE, EtatPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> surEtat.accept(p)));
        r.playToClient(ImagePayload.TYPE, ImagePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> surImage.accept(p)));
        r.playToClient(ViserPayload.TYPE, ViserPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> surViser.accept(p)));
        r.playToClient(DelimPayload.TYPE, DelimPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> delim = p.bien() == 0 ? null : p));
        r.playToClient(MetierPayload.TYPE, MetierPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            metiers = p;
            surChange.run();
        }));
        r.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            // Le staff peut aller voir un logement ou l'attribuer même en spectateur.
            boolean staff = p.action() == ALLER || p.action() == HABITER;
            if (ctx.player() instanceof ServerPlayer sp && (staff || !sp.isSpectator())) action(sp, p);
        }));
        r.playToServer(MorceauPayload.TYPE, MorceauPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && !sp.isSpectator()) morceau(sp, p);
        }));
        r.playToServer(DemandePayload.TYPE, DemandePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) demande(sp, p);
        }));
    }

    /** Côté client : découpe et envoie une photo. */
    public static void envoyer(int bien, byte[] jpeg) {
        int total = (jpeg.length + MORCEAU - 1) / MORCEAU;
        for (int i = 0; i < total; i++) {
            PacketDistributor.sendToServer(new MorceauPayload(bien, i, total, jpeg.length,
                    java.util.Arrays.copyOfRange(jpeg, i * MORCEAU, Math.min(jpeg.length, (i + 1) * MORCEAU))));
        }
    }

    // ---------------------------------------------------------------- droits et envoi

    /** Ce joueur gère-t-il cette agence : le staff partout, sinon le grade de sa faction en décide. */
    private static boolean gerant(ServerPlayer p, String cle) {
        return ItemEditsNetwork.canEdit(p) || !cle.isEmpty() && Comptes.droitMembre(p.server, cle, p.getStringUUID(), "immobilier");
    }

    /** Son rôle d'agent dans cette agence, ou null ; il se perd en quittant la faction. */
    public static Agent agent(ServerPlayer p, String cle) {
        Etat e = ImmobilierData.get(p.server).agences.get(cle);
        Agent a = e == null ? null : e.agent(p.getUUID());
        return a == null || Comptes.created(p.server, cle) && !Comptes.isMemberOf(p.server, p.getStringUUID(), cle) ? null : a;
    }

    /** Les agences où ce joueur travaille (comme gérant ou agent). */
    private static MetierPayload metiers(ServerPlayer p) {
        String sienne = Comptes.cleDe(p.server, p.getStringUUID());
        List<String> out = new ArrayList<>();
        if (!sienne.isEmpty() && (Comptes.droitMembre(p.server, sienne, p.getStringUUID(), "immobilier") || agent(p, sienne) != null)) out.add(sienne);
        for (String k : ImmobilierData.get(p.server).agences.keySet()) if (!k.equals(sienne) && agent(p, k) != null) out.add(k);
        return new MetierPayload(ItemEditsNetwork.canEdit(p), out);
    }

    /** Travaille-t-il pour l'agence de ce livre ? */
    static boolean metier(ServerPlayer p, String cle) {
        String k = ImmobilierData.get(p.server).suivre(p.server, cle);
        return gerant(p, k) || agent(p, k) != null;
    }

    /**
     * L'agence d'un livre qu'un joueur pose, ou null s'il ne peut pas le poser : celle du livre s'il y travaille ; un livre neuf prend
     * celle de sa faction.
     */
    static String pourPoser(MetierPayload m, String cle) {
        if (!cle.isEmpty()) return m.dans(cle) ? cle : null;
        return !m.agences().isEmpty() ? m.agences().get(0) : m.staff() ? "" : null;
    }

    static String pourPoser(ServerPlayer p, String cle) {
        String k = cle.isEmpty() ? "" : ImmobilierData.get(p.server).suivre(p.server, cle);
        return pourPoser(metiers(p), k);
    }

    /** L'agence montrée par un livre tenu en main : la sienne si le livre est encore neuf. */
    static String pourLire(ServerPlayer p, String cle) {
        String sienne = cle.isEmpty() ? Comptes.cleDe(p.server, p.getStringUUID()) : cle;
        return sienne.isEmpty() ? cle : sienne;
    }

    private static boolean peut(ServerPlayer p, Bien b, int droit) {
        String cle = b == null ? null : ImmobilierData.get(p.server).cleDuBien(b.id);
        return cle != null && Etat.peut(gerant(p, cle), agent(p, cle), b, droit);
    }

    /** Nom de la faction qui tient cette agence, ou "". */
    private static String faction(MinecraftServer server, String cle, Etat e) {
        return cle.isEmpty() ? "" : e != null && !e.ancienne.isEmpty() ? e.ancienne : Bases.name(server, cle);
    }

    /** L'agence vue par ce joueur : sans les fiches cachées qui ne le regardent pas. */
    private static CompoundTag vue(ServerPlayer p, String cle) {
        MinecraftServer server = p.server;
        ImmobilierData data = ImmobilierData.get(server);
        cle = data.suivre(server, cle);
        Etat tout = data.agence(server, cle), vu = new Etat();
        vu.cle = cle;
        vu.serveur = ItemEditsNetwork.canEdit(p);
        vu.faction = faction(server, cle, tout);
        vu.fermee = tout == null || !cle.isEmpty() && !Comptes.created(server, cle);
        if (vu.serveur) vu.agences = agences(server, data);
        if (tout == null || vu.fermee && !vu.serveur) return vu.save(p.registryAccess());
        vu.admin = gerant(p, cle);
        vu.moi = agent(p, cle);
        vu.reglages = tout.reglages;
        vu.categories.addAll(tout.categories);
        for (Bien b : tout.biens) if (b.montre && b.supprime == 0 || Etat.peut(vu.admin, vu.moi, b, 0)) vu.biens.add(b);
        if (vu.admin) {
            vu.agents.addAll(tout.agents);
            vu.candidats = candidats(server, cle).entrySet().stream().filter(x -> tout.agent(x.getKey()) == null)
                    .map(x -> new Choix(x.getKey().toString(), x.getValue(), 0, false)).toList();
        }
        CompoundTag out = vu.save(p.registryAccess());
        // Qui habite où ne regarde que ceux qui tiennent la fiche.
        for (Tag t : out.getList("Biens", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            if (Etat.peut(vu.admin, vu.moi, tout.bien(c.getInt("Id")), 0)) continue;
            c.remove("Habitant");
            c.remove("HabitantNom");
        }
        return out;
    }

    /** Toutes les agences, pour le staff : celles des factions, celle du serveur, puis les fermées. */
    private static List<Choix> agences(MinecraftServer server, ImmobilierData data) {
        List<Choix> out = new ArrayList<>();
        for (String k : Comptes.creees(server)) out.add(choix(server, data, k, true));
        if (data.suivre(server, "").isEmpty()) out.add(choix(server, data, "", false));
        for (String k : data.agences.keySet()) if (!k.isEmpty() && !Comptes.created(server, k)) out.add(choix(server, data, k, false));
        return out;
    }

    private static Choix choix(MinecraftServer server, ImmobilierData data, String cle, boolean faction) {
        Etat e = data.agences.get(cle);
        int n = e == null ? 0 : (int) e.biens.stream().filter(b -> b.supprime == 0).count();
        return new Choix(cle, cle.isEmpty() ? "Sans faction" : faction(server, cle, e), n, faction);
    }

    /** Qui peut devenir agent : les membres de la faction ; sans faction, les joueurs connectés. */
    static Map<UUID, String> candidats(MinecraftServer server, String cle) {
        Map<UUID, String> out = new LinkedHashMap<>();
        if (Comptes.created(server, cle)) {
            Comptes.membres(server, cle).forEach((id, nom) -> {
                try {
                    out.put(UUID.fromString(id), nom);
                } catch (IllegalArgumentException e) {
                    PandoraMC.LOGGER.warn("PandoraMC : membre de faction illisible ({})", id);
                }
            });
        } else for (ServerPlayer q : server.getPlayerList().getPlayers()) out.put(q.getUUID(), q.getGameProfile().getName());
        return out;
    }

    static void envoyer(ServerPlayer p, int mode, int bien, String cle) {
        PacketDistributor.sendToPlayer(p, new EtatPayload(mode, bien, vue(p, cle)));
    }

    static void change(MinecraftServer server) {
        ImmobilierData.get(server).setDirty();
        droitsChanges(server);
    }

    /** Agences, grades ou membres ont changé : chacun reçoit la liste des agences où il travaille. */
    public static void droitsChanges(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) PacketDistributor.sendToPlayer(p, metiers(p));
    }

    /** Une faction est supprimée : son agence est mise de côté, le staff peut la confier à une autre. */
    public static void fermer(MinecraftServer server, String cle, String nom) {
        ImmobilierData.get(server).fermer(cle, nom);
        droitsChanges(server);
    }

    private static void dire(ServerPlayer p, String s) {
        p.displayClientMessage(Component.literal(s), true);
    }

    // ---------------------------------------------------------------- demandes

    private static void action(ServerPlayer p, ActionPayload a) {
        ImmobilierData data = ImmobilierData.get(p.server);
        // Un bien dit lui-même de quelle agence il est ; sinon, c'est celle que le joueur regarde.
        String duBien = a.action() >= REGLAGES && a.action() != HABITER || a.action() == AJOUTER || a.action() == LIRE ? null : data.cleDuBien(a.id());
        String cle = duBien != null ? duBien : data.suivre(p.server, a.data().getString("Agence"));
        if (a.action() == LIRE) {
            envoyer(p, GARDER, 0, a.data().getBoolean("Sienne") ? pourLire(p, "") : cle);
            return;
        }
        Etat etat = data.agence(p.server, cle);
        if (etat == null) return;
        boolean staff = ItemEditsNetwork.canEdit(p), admin = gerant(p, cle);
        Bien b = etat.bien(a.id());
        switch (a.action()) {
            case OUVRIR -> {
                if (peut(p, b, 0) && b.supprime == 0) envoyer(p, FICHE, b.id, cle);
            }
            case AJOUTER -> ajouter(p, cle, a.id());
            case ECRIRE -> {
                if (!peut(p, b, 0) || b.supprime > 0) return;
                ecrire(p, cle, etat, b, Bien.load(a.data(), p.registryAccess()), a.data(), admin);
                change(p.server);
            }
            case SUPPRIMER -> {
                if (!peut(p, b, Immobilier.SUPPRIMER)) return;
                // Déjà dans la corbeille : effacé pour de bon.
                b.supprime = b.supprime > 0 ? 1 : System.currentTimeMillis();
                purger(p.server);
                change(p.server);
            }
            case RESTAURER -> {
                if (!admin || b == null || b.supprime == 0) return;
                b.supprime = 0;
                change(p.server);
            }
            case DELIMITER -> {
                if (!peut(p, b, Immobilier.DELIMITER) || b.supprime > 0) return;
                DELIMS.put(p.getUUID(), new Delim(b.id, null));
                PacketDistributor.sendToPlayer(p, new DelimPayload(b.id, b.nom, false, BlockPos.ZERO));
            }
            case VISER -> {
                if (b != null) viser(p, b);
            }
            case ALLER -> {
                if (staff && b != null && b.terrain != null) aller(p, b.terrain);
            }
            case HABITER -> {
                if (!peut(p, b, Immobilier.ETAT) || b.supprime > 0) return;
                UUID qui = a.data().hasUUID("Joueur") ? a.data().getUUID("Joueur") : null;
                if (qui != null && !Joueurs.connu(p.server, qui)) return;
                loger(p.server, b, qui);
                change(p.server);
            }
            case REGLAGES -> {
                if (!admin) return;
                etat.reglages = Reglages.load(a.data());
                purger(p.server);
                change(p.server);
            }
            case CATEGORIE -> {
                if (!admin) return;
                Categorie c = Categorie.load(a.data());
                Categorie avant = etat.categorie(a.id());
                if (avant != null) etat.categories.set(etat.categories.indexOf(avant), avec(c, avant.id()));
                else if (etat.categories.size() < Immobilier.MAX_CATEGORIES) etat.categories.add(avec(c, data.numero()));
                change(p.server);
            }
            case SANS_CATEGORIE -> {
                if (!admin || etat.categories.size() < 2 || etat.categorie(a.id()) == null) return;
                if (etat.biens.stream().anyMatch(x -> x.categorie == a.id())) {
                    dire(p, "Des biens sont encore dans cette catégorie (corbeille comprise).");
                    return;
                }
                etat.categories.removeIf(c -> c.id() == a.id());
                change(p.server);
            }
            case AGENT -> {
                Agent n = admin ? Agent.load(a.data()) : null;
                if (n == null) return;
                nommer(p.server, cle, etat, n);
            }
            case SANS_AGENT -> {
                Agent n = admin ? Agent.load(a.data()) : null;
                if (n != null) demettre(p.server, etat, n.id());
            }
            case CONFIER -> {
                String vers = a.data().getString("Vers");
                // Seulement une agence qu'aucune faction ne tient, vers une faction qui existe.
                if (!staff || Comptes.created(p.server, cle) || !Comptes.created(p.server, vers)) return;
                if (!data.confier(p.server, cle, vers)) {
                    dire(p, "Impossible : " + Immobilier.MAX_BIENS + " biens au plus par agence.");
                    return;
                }
                change(p.server);
                envoyer(p, GARDER, 0, vers);
            }
            default -> {}
        }
    }

    private static Categorie avec(Categorie c, int id) {
        return new Categorie(id, c.nom(), c.couleur(), c.louer(), c.ceder(), c.periode(), c.photos(), c.infos());
    }

    /** Nomme un agent ou change ses droits ; faux s'il ne peut pas l'être. */
    static boolean nommer(MinecraftServer server, String cle, Etat etat, Agent n) {
        Agent avant = etat.agent(n.id());
        ServerPlayer lui = server.getPlayerList().getPlayer(n.id());
        // On ne nomme qu'un membre de la faction ; ensuite, ses droits se changent toujours.
        String candidat = candidats(server, cle).get(n.id());
        if (avant == null && candidat == null) return false;
        String nom = lui != null ? Carnet.rpName(lui) : avant != null ? avant.nom() : candidat;
        Agent ok = new Agent(n.id(), nom, n.droits(), n.categories(), n.max());
        if (avant == null) etat.agents.add(ok);
        else etat.agents.set(etat.agents.indexOf(avant), ok);
        change(server);
        if (avant == null) Comptes.actualiser(server, n.id().toString());
        return true;
    }

    /** Retire son rôle à un agent : ses biens n'ont plus d'agent. */
    static boolean demettre(MinecraftServer server, Etat etat, UUID id) {
        if (!etat.agents.removeIf(x -> x.id().equals(id))) return false;
        for (Bien x : etat.biens) {
            if (!id.equals(x.agent)) continue;
            x.agent = null;
            x.agentNom = "";
        }
        change(server);
        Comptes.actualiser(server, id.toString());
        return true;
    }

    /** Un bien tout neuf, ou null et la raison ("" = pas le droit). */
    record Cree(Bien bien, String refus) {}

    private static void ajouter(ServerPlayer p, String cle, int categorie) {
        Cree c = creer(p, cle, gerant(p, cle), agent(p, cle), categorie);
        if (c.bien() == null) {
            if (!c.refus().isEmpty()) dire(p, c.refus());
            return;
        }
        change(p.server);
        envoyer(p, FICHE, c.bien().id, cle);
    }

    /** Ajoute un bien à l'agence, au nom de l'agent {@code moi} s'il en est un. */
    static Cree creer(ServerPlayer p, String cle, boolean admin, Agent moi, int categorie) {
        ImmobilierData data = ImmobilierData.get(p.server);
        Etat etat = data.agence(p.server, cle);
        if (!admin && (moi == null || (moi.droits() & Immobilier.AJOUTER) == 0)) return new Cree(null, "");
        // La catégorie demandée, sinon la première qu'il gère.
        Categorie cat = etat.categories.stream().filter(c -> c.id() == categorie && (admin || moi.gere(c.id()))).findFirst()
                .or(() -> etat.categories.stream().filter(c -> admin || moi.gere(c.id())).findFirst()).orElse(null);
        if (cat == null) return new Cree(null, "");
        if (etat.biens.size() >= Immobilier.MAX_BIENS) {
            return new Cree(null, "Le catalogue est plein (" + Immobilier.MAX_BIENS + " biens).");
        }
        if (moi != null && !admin && etat.biens.stream().filter(x -> x.supprime == 0 && moi.id().equals(x.agent)).count() >= moi.max()) {
            return new Cree(null, "Tu tiens déjà " + moi.max() + (moi.max() > 1 ? " biens" : " bien") + ", ton maximum.");
        }
        Bien b = new Bien();
        b.id = data.numero();
        b.categorie = cat.id();
        if (moi != null) {
            b.agent = moi.id();
            b.agentNom = Carnet.rpName(p);
        }
        etat.biens.add(b);
        return new Cree(b, "");
    }

    /** Recopie dans {@code b} ce que le joueur a le droit de changer. */
    private static void ecrire(ServerPlayer p, String cle, Etat etat, Bien b, Bien n, CompoundTag brut, boolean admin) {
        Agent moi = agent(p, cle);
        boolean prix = peut(p, b, Immobilier.PRIX), statut = peut(p, b, Immobilier.ETAT), photos = peut(p, b, Immobilier.PHOTOS);
        b.nom = n.nom;
        b.lieu = n.lieu;
        b.desc = n.desc;
        b.note = n.note;
        System.arraycopy(n.infos, 1, b.infos, 1, b.infos.length - 1);
        b.montre = n.montre;
        if (statut) {
            b.etat = n.etat;
            if (!n.habitantNom.equalsIgnoreCase(b.habitantNom)) {
                UUID qui = n.habitantNom.isEmpty() ? null : Joueurs.chercher(p.server, n.habitantNom);
                if (qui == null && !n.habitantNom.isEmpty()) dire(p, "Aucun joueur connu ne s'appelle " + n.habitantNom + ".");
                else loger(p.server, b, qui);
            } else if (b.etat == Immobilier.LIBRE) loger(p.server, b, null);
        }
        if (etat.categorie(n.categorie) != null && (admin || moi.gere(n.categorie))) b.categorie = n.categorie;
        if (prix) {
            images(n.loyer, b.loyer, p.registryAccess());
            images(n.cession, b.cession, p.registryAccess());
        }
        if (admin && brut.getBoolean("ChangeAgent")) {
            Agent qui = n.agent == null ? null : etat.agent(n.agent);
            b.agent = qui == null ? null : qui.id();
            b.agentNom = qui == null ? "" : qui.nom();
        } else if (b.agent != null && b.agent.equals(p.getUUID())) b.agentNom = Carnet.rpName(p);
        // Seulement les photos que le bien a déjà : ordre et légendes, et celles qui manquent sont retirées. Une photo arrivée
        // pendant qu'il écrivait (il ne la connaît pas) est gardée.
        List<Photo> suite = new ArrayList<>();
        int[] connues = brut.getIntArray("Connues");
        for (Photo x : n.photos) {
            if (b.photos.stream().anyMatch(o -> o.id() == x.id()) && suite.stream().noneMatch(o -> o.id() == x.id())) suite.add(x);
        }
        for (Photo o : b.photos) {
            if (suite.stream().anyMatch(x -> x.id() == o.id())) continue;
            if (photos && java.util.Arrays.stream(connues).anyMatch(i -> i == o.id())) Photos.effacer(p.server, o.id());
            else suite.add(o);
        }
        b.photos.clear();
        b.photos.addAll(suite);
    }

    /** Donne le bien à ce joueur (null = plus personne). Un bien habité est occupé, un bien rendu redevient libre. */
    static void loger(MinecraftServer server, Bien b, UUID qui) {
        if (qui != null && b.etat == Immobilier.LIBRE) b.etat = Immobilier.OCCUPE;
        if (qui == null && b.habitant != null && b.etat == Immobilier.OCCUPE) b.etat = Immobilier.LIBRE;
        if (qui == null) b.acquis = false;
        b.habitant = qui;
        b.habitantNom = qui == null ? "" : Joueurs.pseudo(server, qui);
    }

    /**
     * Pour F6 › Profils des joueurs : les biens où ce joueur habite, avec leur catégorie ; et, si {@code p} peut en attribuer,
     * ceux où personne n'habite.
     */
    public static void logements(ServerPlayer p, UUID joueur, CompoundTag out) {
        boolean admin = ItemEditsNetwork.canEdit(p);
        ListTag chez = new ListTag(), vides = new ListTag();
        ImmobilierData.get(p.server).agences.forEach((cle, etat) -> {
            String faction = faction(p.server, cle, etat);
            for (Bien b : etat.ordre()) {
                if (joueur.equals(b.habitant)) {
                    CompoundTag t = b.save(p.registryAccess());
                    Categorie c = etat.categorie(b.categorie);
                    if (c != null) t.put("Categorie", c.save());
                    chez.add(t);
                } else if (admin && b.habitant == null) {
                    CompoundTag t = new CompoundTag();
                    t.putInt("Id", b.id);
                    t.putString("Nom", b.nom);
                    // Plusieurs agences : on dit aussi de laquelle il est.
                    t.putString("Lieu", faction.isEmpty() ? b.lieu : b.lieu.isEmpty() ? faction : b.lieu + " (" + faction + ")");
                    vides.add(t);
                }
            }
        });
        out.put("logements", chez);
        out.put("vides", vides);
        out.putBoolean("attribuer", admin);
    }

    static void images(List<Lot> from, List<Lot> to, HolderLookup.Provider registries) {
        to.clear();
        for (Lot l : from) to.add(image(l, registries));
    }

    /** L'objet demandé, réduit à son image (sans contenu ni données lourdes). */
    public static Lot image(Lot l, HolderLookup.Provider registries) {
        Lot ok = Catalogues.clean(l, registries);
        return ok.item().save(registries).sizeInBytes() > MAX_OBJET ? new Lot(new ItemStack(ok.item().getItem()), ok.qte()) : ok;
    }

    private static void aller(ServerPlayer p, Terrain t) {
        ResourceLocation dim = ResourceLocation.tryParse(t.dim());
        ServerLevel level = dim == null ? null : p.server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        if (level == null) return;
        double x = (t.x1() + t.x2() + 1) / 2.0, z = (t.z1() + t.z2() + 1) / 2.0;
        BlockPos pos = BlockPos.containing(x, t.y() + 1, z);
        // La place est prise (mur, meuble) : au-dessus du bien.
        level.getChunk(pos);
        boolean libre = level.getBlockState(pos).getCollisionShape(level, pos).isEmpty() && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty();
        int y = libre ? pos.getY() : level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ());
        p.teleportTo(level, x, y, z, p.getYRot(), p.getXRot());
    }

    /** Efface les biens supprimés depuis trop longtemps, avec leurs photos. */
    private static void purger(MinecraftServer server) {
        ImmobilierData data = ImmobilierData.get(server);
        for (Etat e : data.agences.values()) {
            long limite = System.currentTimeMillis() - e.reglages.garde() * 86_400_000L;
            e.biens.removeIf(b -> {
                if (b.supprime == 0 || b.supprime > limite) return false;
                for (Photo ph : b.photos) Photos.effacer(server, ph.id());
                data.setDirty();
                return true;
            });
        }
    }

    // ---------------------------------------------------------------- photos

    /** Le bien, et l'agence qui le tient. */
    private record Trouve(String cle, Etat etat, Bien bien) {}

    private static Trouve trouver(MinecraftServer server, int bien) {
        ImmobilierData data = ImmobilierData.get(server);
        String cle = data.cleDuBien(bien);
        return cle == null ? null : new Trouve(cle, data.agences.get(cle), data.agences.get(cle).bien(bien));
    }

    public static Item appareil(Reglages r) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(r.appareil()));
    }

    /** Pourquoi ce joueur ne peut pas photographier ce bien, ou null s'il peut. */
    private static String refus(ServerPlayer p, Bien b) {
        Trouve lieu = b == null ? null : trouver(p.server, b.id);
        if (lieu == null || b.supprime > 0 || !peut(p, b, Immobilier.PHOTOS)) return "Tu n'as pas le droit de photographier ce bien.";
        Etat etat = lieu.etat();
        Categorie c = etat.categorie(b.categorie);
        int max = c == null ? 1 : c.photos();
        if (b.photos.size() >= max) return "Déjà " + max + (max > 1 ? " photos" : " photo") + " : retires-en une d'abord.";
        // Un administrateur s'occupe du catalogue sans avoir l'objet sur lui.
        if (!ItemEditsNetwork.canEdit(p) && !p.getInventory().contains(s -> s.is(appareil(etat.reglages)))) {
            return "Il te faut un appareil photo : " + new ItemStack(appareil(etat.reglages)).getHoverName().getString() + ".";
        }
        if (etat.reglages.surTerrain()) {
            if (b.terrain == null) return "Délimite d'abord le terrain de ce bien.";
            if (!b.terrain.contient(p, etat.reglages.marge())) return "Tu es trop loin de ce bien.";
        }
        return null;
    }

    private static void viser(ServerPlayer p, Bien b) {
        String non = refus(p, b);
        if (non != null) {
            dire(p, non);
            return;
        }
        Trouve t = trouver(p.server, b.id);
        Etat etat = t.etat();
        Reglages r = etat.reglages;
        // Le viseur se sert des réglages de cette agence, qui n'est pas forcément celle qu'il regardait.
        envoyer(p, GARDER, 0, t.cle());
        PacketDistributor.sendToPlayer(p, new ViserPayload(b.id, b.nom, b.photos.size(), etat.categorie(b.categorie) == null ? 1 : etat.categorie(b.categorie).photos(), r.taille(), r.cacher(), r.main()));
    }

    private static void morceau(ServerPlayer p, MorceauPayload m) {
        Trouve t = trouver(p.server, m.bien());
        Bien b = t == null ? null : t.bien();
        if (m.rang() == 0) {
            ARRIVEES.remove(p.getUUID());
            String non = refus(p, b);
            if (non != null) {
                dire(p, non);
                return;
            }
            if (m.taille() < 1 || m.taille() > Photos.MAX_OCTETS || m.total() != (m.taille() + MORCEAU - 1) / MORCEAU) return;
            ARRIVEES.put(p.getUUID(), new Arrivee(m.bien(), m.total(), m.taille()));
        }
        Arrivee a = ARRIVEES.get(p.getUUID());
        if (a == null) return;
        if (a.bien != m.bien() || a.suivant != m.rang() || a.recu + m.octets().length > a.octets.length) {
            ARRIVEES.remove(p.getUUID());
            return;
        }
        System.arraycopy(m.octets(), 0, a.octets, a.recu, m.octets().length);
        a.recu += m.octets().length;
        if (++a.suivant < a.total) return;
        ARRIVEES.remove(p.getUUID());
        if (a.recu == a.octets.length) ranger(p, a);
    }

    /** Photo complète : vérifiée et réduite hors du fil du jeu, puis collée dans la fiche. */
    private static void ranger(ServerPlayer p, Arrivee a) {
        MinecraftServer server = p.server;
        Util.ioPool().execute(() -> {
            byte[] mini = Photos.miniature(a.octets);
            server.execute(() -> {
                ImmobilierData data = ImmobilierData.get(server);
                Trouve t = trouver(server, a.bien);
                Bien b = t == null ? null : t.bien();
                String non = mini == null ? "Photo illisible." : refus(p, b);
                if (non != null) {
                    dire(p, non);
                    return;
                }
                int id = data.numero();
                try {
                    Photos.ecrire(server, id, a.octets, mini);
                } catch (java.io.IOException e) {
                    PandoraMC.LOGGER.error("PandoraMC : photo impossible à enregistrer", e);
                    dire(p, "Le serveur n'a pas pu enregistrer la photo.");
                    return;
                }
                b.photos.add(new Photo(id, ""));
                change(server);
            });
        });
    }

    private static void demande(ServerPlayer p, DemandePayload d) {
        // Une grande photo compte comme dix petites : au plus 60 points par seconde. Le client redemande plus tard.
        long s = System.currentTimeMillis() / 1000;
        long[] n = DEMANDES.computeIfAbsent(p.getUUID(), k -> new long[2]);
        if (n[0] != s) {
            n[0] = s;
            n[1] = 0;
        }
        n[1] += d.mini() ? 1 : 10;
        if (n[1] > 60) return;
        boolean vue = ImmobilierData.get(p.server).agences.values().stream().flatMap(e -> e.biens.stream())
                .anyMatch(b -> b.photos.stream().anyMatch(ph -> ph.id() == d.photo())
                        && (b.montre && b.supprime == 0 || peut(p, b, 0) || b.habitant != null && Staff.shown(p) != Grade.AUCUN));
        MinecraftServer server = p.server;
        Util.ioPool().execute(() -> PacketDistributor.sendToPlayer(p,
                new ImagePayload(d.photo(), d.mini(), vue ? Photos.lire(server, d.photo(), d.mini()) : new byte[0])));
    }

    // ---------------------------------------------------------------- terrain et appareil en main

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void surBloc(PlayerInteractEvent.RightClickBlock event) {
        boolean client = event.getLevel().isClientSide;
        if (client ? delim == null : !DELIMS.containsKey(event.getEntity().getUUID())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (client || event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer p)) return;
        Delim d = DELIMS.get(p.getUUID());
        Trouve ou = trouver(p.server, d.bien());
        Bien b = ou == null ? null : ou.bien();
        BlockPos pos = event.getPos();
        if (!peut(p, b, Immobilier.DELIMITER) || b.supprime > 0) {
            finDelim(p, null);
            return;
        }
        if (d.coin() == null) {
            DELIMS.put(p.getUUID(), new Delim(b.id, pos.immutable()));
            PacketDistributor.sendToPlayer(p, new DelimPayload(b.id, b.nom, true, pos));
            return;
        }
        Terrain t = new Terrain(p.level().dimension().location().toString(), Math.min(d.coin().getX(), pos.getX()), Math.min(d.coin().getZ(), pos.getZ()),
                Math.max(d.coin().getX(), pos.getX()), Math.max(d.coin().getZ(), pos.getZ()), Math.min(d.coin().getY(), pos.getY()));
        if (t.largeur() > Immobilier.MAX_COTE || t.longueur() > Immobilier.MAX_COTE) {
            dire(p, "Trop grand : " + Immobilier.MAX_COTE + " blocs de côté au plus.");
            return;
        }
        b.terrain = t;
        finDelim(p, "Terrain délimité : " + t.largeur() + " × " + t.longueur() + " blocs, soit " + t.surface() + " m².");
        change(p.server);
        envoyer(p, FICHE, b.id, ou.cle());
    }

    /** Clic gauche : on abandonne la délimitation. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void surFrappe(PlayerInteractEvent.LeftClickBlock event) {
        boolean client = event.getLevel().isClientSide;
        if (client ? delim == null : !DELIMS.containsKey(event.getEntity().getUUID())) return;
        event.setCanceled(true);
        if (event.getEntity() instanceof ServerPlayer p) finDelim(p, "Terrain inchangé.");
    }

    private static void finDelim(ServerPlayer p, String message) {
        DELIMS.remove(p.getUUID());
        PacketDistributor.sendToPlayer(p, new DelimPayload(0, "", false, BlockPos.ZERO));
        if (message != null) dire(p, message);
    }

    /** Appareil photo en main, clic droit : on vise le bien le plus proche (le plus petit terrain à égalité). */
    @SubscribeEvent
    public static void surAppareil(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        // Les biens des agences où il travaille et dont cet objet est l'appareil photo.
        boolean appareil = false;
        Bien b = null;
        for (Map.Entry<String, Etat> x : ImmobilierData.get(p.server).agences.entrySet()) {
            Etat etat = x.getValue();
            if (!event.getItemStack().is(appareil(etat.reglages))) continue;
            boolean gerant = gerant(p, x.getKey());
            Agent moi = agent(p, x.getKey());
            if (!gerant && moi == null) continue;
            appareil = true;
            int marge = etat.reglages.surTerrain() ? etat.reglages.marge() : 0;
            for (Bien y : etat.biens) {
                if (y.supprime > 0 || y.terrain == null || !y.terrain.contient(p, marge) || !Etat.peut(gerant, moi, y, Immobilier.PHOTOS)) continue;
                if (b == null || plusPres(y.terrain, b.terrain, p)) b = y;
            }
        }
        if (!appareil) return;
        if (b == null) dire(p, "Aucun de tes biens n'est délimité ici.");
        else viser(p, b);
    }

    private static boolean plusPres(Terrain a, Terrain b, ServerPlayer p) {
        double x = a.distance(p), y = b.distance(p);
        return x < y || x == y && a.surface() < b.surface();
    }

    @SubscribeEvent
    public static void surConnexion(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) PacketDistributor.sendToPlayer(p, metiers(p));
    }

    @SubscribeEvent
    public static void surDepart(PlayerEvent.PlayerLoggedOutEvent event) {
        DELIMS.remove(event.getEntity().getUUID());
        ARRIVEES.remove(event.getEntity().getUUID());
        DEMANDES.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void surDemarrage(ServerStartedEvent event) {
        purger(event.getServer());
    }

    @SubscribeEvent
    public static void surArret(ServerStoppedEvent event) {
        DELIMS.clear();
        ARRIVEES.clear();
        DEMANDES.clear();
    }
}
