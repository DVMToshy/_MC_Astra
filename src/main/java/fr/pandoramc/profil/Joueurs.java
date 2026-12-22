package fr.pandoramc.profil;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.dependance.Dependance;
import fr.pandoramc.immobilier.ImmobilierNetwork;
import fr.pandoramc.personnage.Personnage;
import fr.pandoramc.staff.Grade;
import fr.pandoramc.staff.Staff;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Registre de tous les joueurs déjà venus sur le serveur, pour F6 › Profils des joueurs (staff seulement).
 * Pour chacun : pseudo, fiche du personnage, skin, vêtements portés et dernière visite. Il est mis à jour à la
 * connexion et à la déconnexion. La première fois, il est rempli avec les fichiers des joueurs déjà venus.
 */
public final class Joueurs {
    private Joueurs() {}

    // --- Sauvegarde ----------------------------------------------------------------------------

    static final class Registre extends SavedData {
        final Map<UUID, CompoundTag> joueurs = new LinkedHashMap<>();
        boolean importe;

        static Registre get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Registre::new, Registre::load, null), "pandoramc_joueurs");
        }

        private static Registre load(CompoundTag tag, HolderLookup.Provider registries) {
            Registre r = new Registre();
            r.importe = tag.getBoolean("importe");
            CompoundTag tous = tag.getCompound("joueurs");
            for (String id : tous.getAllKeys()) {
                try {
                    r.joueurs.put(UUID.fromString(id), tous.getCompound(id));
                } catch (IllegalArgumentException e) {
                    PandoraMC.LOGGER.warn("PandoraMC : joueur illisible dans le registre : {}", id);
                }
            }
            return r;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            CompoundTag tous = new CompoundTag();
            joueurs.forEach((id, j) -> tous.put(id.toString(), j));
            tag.put("joueurs", tous);
            tag.putBoolean("importe", importe);
            return tag;
        }
    }

    private static final EquipmentSlot[] VETEMENTS = {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};

    /** Met à jour ce que le registre sait d'un joueur connecté. */
    public static void noter(ServerPlayer player) {
        CompoundTag vetements = new CompoundTag();
        for (int i = 0; i < VETEMENTS.length; i++) {
            ItemStack s = player.getItemBySlot(VETEMENTS[i]);
            if (!s.isEmpty()) vetements.put(String.valueOf(i), s.save(player.registryAccess()));
        }
        Registre r = Registre.get(player.server);
        r.joueurs.put(player.getUUID(), entree(player.getGameProfile().getName(), player.getData(Personnage.DATA), vetements, System.currentTimeMillis()));
        r.setDirty();
    }

    private static CompoundTag entree(String pseudo, CompoundTag personnage, CompoundTag vetements, long vu) {
        CompoundTag j = new CompoundTag();
        j.putString("pseudo", pseudo);
        j.put("fiche", Profil.identite(personnage));
        j.putString("skin", personnage.getString("skin"));
        j.putBoolean("slim", personnage.getBoolean("slim"));
        j.put("vetements", vetements);
        j.putLong("vu", vu);
        return j;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) noter(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) noter(player);
    }

    /** Une seule fois par monde : ajoute les joueurs venus avant l'existence du registre. */
    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        Registre r = Registre.get(server);
        if (r.importe) return;
        Path dossier = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        int n = 0;
        if (Files.isDirectory(dossier)) {
            try (DirectoryStream<Path> fichiers = Files.newDirectoryStream(dossier, "*.dat")) {
                for (Path f : fichiers) if (importer(server, r, f)) n++;
            } catch (Exception e) {
                PandoraMC.LOGGER.error("PandoraMC : dossier des joueurs illisible", e);
            }
        }
        r.importe = true;
        r.setDirty();
        PandoraMC.LOGGER.info("PandoraMC : {} joueur(s) déjà venu(s) ajouté(s) aux profils", n);
    }

    private static boolean importer(MinecraftServer server, Registre r, Path fichier) {
        try {
            String nom = fichier.getFileName().toString();
            UUID id = UUID.fromString(nom.substring(0, nom.length() - 4));
            if (r.joueurs.containsKey(id)) return false;
            CompoundTag tag = NbtIo.readCompressed(fichier, NbtAccounter.unlimitedHeap());
            CompoundTag personnage = tag.getCompound("neoforge:attachments").getCompound(PandoraMC.MODID + ":personnage");
            CompoundTag vetements = new CompoundTag();
            ListTag inventaire = tag.getList("Inventory", Tag.TAG_COMPOUND);
            for (int i = 0; i < inventaire.size(); i++) {
                CompoundTag s = inventaire.getCompound(i).copy();
                int place = (s.getByte("Slot") & 255) - 100;
                s.remove("Slot");
                if (place >= 0 && place < 4) vetements.put(String.valueOf(place), s);
            }
            var cache = server.getProfileCache();
            String pseudo = cache == null ? "" : cache.get(id).map(p -> p.getName()).orElse("");
            r.joueurs.put(id, entree(pseudo, personnage, vetements, Files.getLastModifiedTime(fichier).toMillis()));
            return true;
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : fichier de joueur ignoré : {}", fichier.getFileName());
            return false;
        }
    }

    /** Fichier d'un joueur absent (vide s'il n'existe pas ou est illisible). */
    private static CompoundTag fichier(MinecraftServer server, UUID id) {
        Path f = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id + ".dat");
        try {
            return Files.exists(f) ? NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap()) : new CompoundTag();
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : fichier de joueur illisible : {}", f.getFileName());
            return new CompoundTag();
        }
    }

    // --- Pour les autres systèmes --------------------------------------------------------------

    public static boolean connu(MinecraftServer server, UUID id) {
        return Registre.get(server).joueurs.containsKey(id);
    }

    public static String pseudo(MinecraftServer server, UUID id) {
        CompoundTag j = Registre.get(server).joueurs.get(id);
        return j == null ? "" : j.getString("pseudo");
    }

    /** Le joueur déjà venu qui porte ce pseudo, même absent ; null si personne. */
    public static UUID chercher(MinecraftServer server, String pseudo) {
        ServerPlayer enLigne = server.getPlayerList().getPlayerByName(pseudo);
        if (enLigne != null) return enLigne.getUUID();
        for (Map.Entry<UUID, CompoundTag> e : Registre.get(server).joueurs.entrySet()) {
            if (e.getValue().getString("pseudo").equalsIgnoreCase(pseudo)) return e.getKey();
        }
        return null;
    }

    // --- Paquets -------------------------------------------------------------------------------

    /** Client → serveur : la liste ({@code joueur} vide) ou le profil d'un joueur (UUID). */
    public record DemandePayload(String joueur) implements CustomPacketPayload {
        public static final Type<DemandePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "joueurs_demande"));
        public static final StreamCodec<FriendlyByteBuf, DemandePayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> buf.writeUtf(p.joueur(), 40), buf -> new DemandePayload(buf.readUtf(40)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : la liste (« joueurs ») ou le profil d'un joueur (« id »). */
    public record ReponsePayload(CompoundTag data) implements CustomPacketPayload {
        public static final Type<ReponsePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "joueurs_reponse"));
        public static final StreamCodec<FriendlyByteBuf, ReponsePayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> buf.writeNbt(p.data()), buf -> {
                    CompoundTag tag = buf.readNbt();
                    return new ReponsePayload(tag == null ? new CompoundTag() : tag);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(DemandePayload.TYPE, DemandePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player) || Staff.shown(player) == Grade.AUCUN) return;
            CompoundTag out = p.joueur().isEmpty() ? liste(player.server) : profil(player, p.joueur());
            if (out != null) PacketDistributor.sendToPlayer(player, new ReponsePayload(out));
        }));
        registrar.playToClient(ReponsePayload.TYPE, ReponsePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(
                () -> fr.pandoramc.profil.client.JoueursScreen.recevoir(p.data())));
    }

    private static CompoundTag liste(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) noter(p);
        ListTag tous = new ListTag();
        Registre.get(server).joueurs.forEach((id, j) -> {
            CompoundTag o = new CompoundTag(), f = j.getCompound("fiche");
            o.putUUID("id", id);
            o.putString("pseudo", j.getString("pseudo"));
            o.putString("nom", (f.getString("prenom") + " " + f.getString("nom")).strip());
            o.putBoolean("enligne", server.getPlayerList().getPlayer(id) != null);
            Profil.faction(server, id.toString(), o);
            tous.add(o);
        });
        CompoundTag out = new CompoundTag();
        out.put("joueurs", tous);
        return out;
    }

    /** Le profil complet, montré à {@code staff}. */
    private static CompoundTag profil(ServerPlayer staff, String uuid) {
        MinecraftServer server = staff.server;
        UUID id;
        try {
            id = UUID.fromString(uuid);
        } catch (IllegalArgumentException e) {
            return null;
        }
        ServerPlayer enLigne = server.getPlayerList().getPlayer(id);
        if (enLigne != null) noter(enLigne);
        CompoundTag j = Registre.get(server).joueurs.get(id);
        if (j == null) return null;
        CompoundTag out = j.copy();
        out.putUUID("id", id);
        out.putBoolean("enligne", enLigne != null);
        out.putLong("absent", Math.max(0, System.currentTimeMillis() - j.getLong("vu")));
        Profil.faction(server, uuid, out.getCompound("fiche"));
        out.put("dependances", enLigne != null ? Dependance.resume(enLigne)
                : Dependance.resume(fichier(server, id).getCompound("neoforge:attachments").get(PandoraMC.MODID + ":dependance")));
        ImmobilierNetwork.logements(staff, id, out);
        return out;
    }
}
