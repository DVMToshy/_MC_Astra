package fr.pandoramc.laptop;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import fr.pandoramc.PandoraMC;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Appli « Embauche » (offres d'emploi) : les comptes sont enregistrés avec le monde, indépendamment des PC.
 * On se connecte avec son e-mail et son mot de passe depuis n'importe quel ordinateur ; la session suit le joueur.
 * <p>Le client envoie une action ({@code emb_action}), le serveur vérifie, enregistre et renvoie le compte
 * (sans le mot de passe) avec un message ({@code emb_etat}).
 */
public class Embauche extends SavedData {
    private static final String NAME = "pandoramc_embauche";
    private static final Pattern MAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Statuts qu'un candidat peut choisir lui-même (les autres sont posés par l'employeur). */
    public static final Set<String> MINE = Set.of("entretien", "offre", "recrute", "nonrecrute", "plus");
    public static final Set<String> EMPLOYEUR = Set.of("consultee", "message", "refus");
    private static final Map<String, String> LABELS = Map.of("entretien", "Entretien en cours", "offre", "Offre reçue",
            "recrute", "Recruté", "nonrecrute", "Non recruté par l’employeur", "plus", "Le poste ne m’intéresse plus");
    public static final Set<String> DISPOS = Set.of("tout", "semaine", "plus");

    /** E-mail → compte (avec sel et mot de passe chiffré). */
    private final Map<String, CompoundTag> comptes = new LinkedHashMap<>();
    /** Joueur → e-mail du compte connecté. */
    private final Map<UUID, String> sessions = new HashMap<>();

    static Embauche get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(Embauche::new, Embauche::load, null), NAME);
    }

    private static Embauche load(CompoundTag tag, HolderLookup.Provider registries) {
        Embauche data = new Embauche();
        ListTag list = tag.getList("Comptes", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            data.comptes.put(c.getString("Mail"), c);
        }
        ListTag ses = tag.getList("Sessions", Tag.TAG_COMPOUND);
        for (int i = 0; i < ses.size(); i++) {
            CompoundTag s = ses.getCompound(i);
            if (s.hasUUID("Joueur") && data.comptes.containsKey(s.getString("Mail"))) data.sessions.put(s.getUUID("Joueur"), s.getString("Mail"));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        comptes.values().forEach(list::add);
        tag.put("Comptes", list);
        ListTag ses = new ListTag();
        sessions.forEach((player, mail) -> {
            CompoundTag s = new CompoundTag();
            s.putUUID("Joueur", player);
            s.putString("Mail", mail);
            ses.add(s);
        });
        tag.put("Sessions", ses);
        return tag;
    }

    private static String hash(String salt, String text) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest((salt + ":" + text).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // --- Réseau ----------------------------------------------------------------------------

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path);
    }

    /** Client → serveur : une action ({@code Op} + ses champs). */
    public record ActionPayload(CompoundTag tag) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(rl("emb_action"));
        public static final StreamCodec<ByteBuf, ActionPayload> STREAM_CODEC =
                ByteBufCodecs.COMPOUND_TAG.map(ActionPayload::new, ActionPayload::tag);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : le compte connecté (absent : déconnecté) et le résultat de l'action. */
    public record StatePayload(CompoundTag tag) implements CustomPacketPayload {
        public static final Type<StatePayload> TYPE = new Type<>(rl("emb_etat"));
        public static final StreamCodec<ByteBuf, StatePayload> STREAM_CODEC =
                ByteBufCodecs.COMPOUND_TAG.map(StatePayload::new, StatePayload::tag);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, Embauche::handle);
        registrar.playToClient(StatePayload.TYPE, StatePayload.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> fr.pandoramc.laptop.client.EmbaucheClient.receive(p.tag())));
    }

    private static void handle(ActionPayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            Embauche data = get(player.server);
            CompoundTag in = p.tag();
            String op = in.getString("Op");
            CompoundTag out = new CompoundTag();
            out.putString("Op", op);
            out.putString("Job", in.getString("Job"));
            String err = data.apply(player, op, in, out);
            out.putBoolean("Ok", err == null);
            if (err != null) out.putString("Msg", err);
            String mail = data.sessions.get(player.getUUID());
            CompoundTag c = mail == null ? null : data.comptes.get(mail);
            if (c != null) {
                CompoundTag shown = c.copy();
                shown.remove("Sel");
                shown.remove("Mdp");
                out.put("Compte", shown);
            }
            PacketDistributor.sendToPlayer(player, new StatePayload(out));
        });
    }

    private static String clip(String s, int max) {
        s = s.replace("\n", " ").strip();
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** Applique une action ; renvoie un message d'erreur, ou null si c'est bon (le message de réussite va dans {@code out}). */
    private String apply(ServerPlayer player, String op, CompoundTag in, CompoundTag out) {
        UUID id = player.getUUID();
        switch (op) {
            case "etat" -> {
                return null;
            }
            case "inscription" -> {
                String prenom = clip(in.getString("Prenom"), 20), nom = clip(in.getString("Nom"), 20);
                String mail = clip(in.getString("Mail"), 60).toLowerCase();
                String mdp = in.getString("Mdp"), mdp2 = in.getString("Mdp2");
                if (prenom.isEmpty() || nom.isEmpty()) return "Indique ton prénom et ton nom.";
                if (!MAIL.matcher(mail).matches()) return "Cette adresse e-mail n’est pas valide.";
                if (comptes.containsKey(mail)) return "Un compte existe déjà avec cette adresse.";
                if (mdp.length() < 4) return "Le mot de passe doit faire au moins 4 caractères.";
                if (mdp.length() > 32) return "Le mot de passe est trop long.";
                if (!mdp.equals(mdp2)) return "Les deux mots de passe ne sont pas identiques.";
                CompoundTag c = new CompoundTag();
                byte[] salt = new byte[12];
                RANDOM.nextBytes(salt);
                String sel = HexFormat.of().formatHex(salt);
                c.putString("Prenom", prenom);
                c.putString("Nom", nom);
                c.putString("Mail", mail);
                c.putString("Sel", sel);
                c.putString("Mdp", hash(sel, mdp));
                c.put("Saved", new ListTag());
                c.put("Hidden", new ListTag());
                c.put("Apps", new ListTag());
                c.put("Lus", new ListTag());
                comptes.put(mail, c);
                sessions.put(id, mail);
                setDirty();
                out.putString("Msg", "Compte créé. Bienvenue, " + prenom + " !");
                return null;
            }
            case "connexion" -> {
                String mail = clip(in.getString("Mail"), 60).toLowerCase();
                CompoundTag c = comptes.get(mail);
                if (c == null || !c.getString("Mdp").equals(hash(c.getString("Sel"), in.getString("Mdp"))))
                    return "E-mail ou mot de passe incorrect.";
                sessions.put(id, mail);
                setDirty();
                return null;
            }
            default -> {
            }
        }
        String mail = sessions.get(id);
        CompoundTag c = mail == null ? null : comptes.get(mail);
        if (c == null) return "Connecte-toi d’abord.";
        String job = in.getString("Job");
        boolean known = EmbaucheOffres.get(job) != null;
        ListTag apps = c.getList("Apps", Tag.TAG_COMPOUND);
        CompoundTag app = null;
        for (int i = 0; i < apps.size(); i++) if (apps.getCompound(i).getString("Job").equals(job)) app = apps.getCompound(i);
        switch (op) {
            case "deconnexion" -> {
                sessions.remove(id);
                setDirty();
                return null;
            }
            case "enregistrer" -> {
                if (!known) return "Offre introuvable.";
                ListTag saved = c.getList("Saved", Tag.TAG_STRING);
                boolean on = remove(saved, job);
                if (!on) saved.add(0, StringTag.valueOf(job));
                c.put("Saved", saved);
                out.putString("Msg", on ? "Offre retirée de tes emplois enregistrés." : "Offre enregistrée dans Mes emplois.");
            }
            case "masquer" -> {
                if (!known) return "Offre introuvable.";
                ListTag hidden = c.getList("Hidden", Tag.TAG_STRING);
                remove(hidden, job);
                if (in.getBoolean("On")) hidden.add(StringTag.valueOf(job));
                c.put("Hidden", hidden);
            }
            case "postuler" -> {
                if (!known) return "Offre introuvable.";
                if (!c.contains("Cv")) return "Crée d’abord ton CV : il est envoyé avec ta candidature.";
                if (app != null) return "Tu as déjà postulé à cette offre.";
                CompoundTag a = new CompoundTag();
                a.putString("Job", job);
                a.putString("Statut", "envoyee");
                a.putBoolean("Archive", false);
                a.putLong("Quand", System.currentTimeMillis());
                apps.add(0, a);
                c.put("Apps", apps);
                out.putString("Msg", "Candidature envoyée avec ton CV.");
            }
            case "statut" -> {
                String st = in.getString("Statut");
                if (app == null || !MINE.contains(st)) return "Impossible de changer ce statut.";
                app.putString("Statut", st);
                out.putString("Msg", "Statut mis à jour : " + LABELS.get(st) + ".");
            }
            case "archiver" -> {
                if (app == null) return "Candidature introuvable.";
                boolean was = app.getBoolean("Archive");
                app.putBoolean("Archive", !was);
                out.putString("Msg", was ? "Candidature remise dans tes candidatures." : "Candidature archivée.");
            }
            case "retirer" -> {
                if (app == null) return "Candidature introuvable.";
                apps.remove(app);
                c.put("Apps", apps);
                out.putString("Msg", "Candidature retirée.");
            }
            case "signaler" -> {
                if (!known) return "Offre introuvable.";
                PandoraMC.LOGGER.info("Embauche : {} a signalé l'offre {}", player.getGameProfile().getName(), job);
                out.putString("Msg", "Merci, l’offre a été signalée.");
                return null;
            }
            case "lus" -> {
                ListTag lus = new ListTag();
                for (int i = 0; i < apps.size(); i++) {
                    CompoundTag a = apps.getCompound(i);
                    if (EMPLOYEUR.contains(a.getString("Statut"))) lus.add(StringTag.valueOf(a.getString("Job") + a.getString("Statut")));
                }
                c.put("Lus", lus);
            }
            case "cv" -> {
                CompoundTag cv = cleanCv(in.getCompound("Cv"));
                if (cv.getString("Poste").isEmpty()) return "Indique le poste que tu recherches.";
                boolean first = !c.contains("Cv");
                c.put("Cv", cv);
                out.putString("Msg", first ? "CV créé. Tu peux maintenant postuler aux offres." : "CV mis à jour.");
            }
            default -> {
                return "Action inconnue.";
            }
        }
        setDirty();
        return null;
    }

    private static boolean remove(ListTag list, String value) {
        for (int i = 0; i < list.size(); i++) {
            if (list.getString(i).equals(value)) {
                list.remove(i);
                return true;
            }
        }
        return false;
    }

    private static CompoundTag cleanCv(CompoundTag in) {
        CompoundTag cv = new CompoundTag();
        cv.putString("Poste", clip(in.getString("Poste"), 40));
        cv.putString("Tel", clip(in.getString("Tel"), 20));
        String about = in.getString("Apropos").strip();
        cv.putString("Apropos", about.length() > 300 ? about.substring(0, 300) : about);
        ListTag exp = new ListTag();
        ListTag ein = in.getList("Exp", Tag.TAG_COMPOUND);
        for (int i = 0; i < ein.size() && exp.size() < 6; i++) {
            CompoundTag e = ein.getCompound(i), x = new CompoundTag();
            x.putString("Poste", clip(e.getString("Poste"), 40));
            x.putString("Employeur", clip(e.getString("Employeur"), 40));
            x.putString("Duree", clip(e.getString("Duree"), 20));
            if (!x.getString("Poste").isEmpty() || !x.getString("Employeur").isEmpty()) exp.add(x);
        }
        cv.put("Exp", exp);
        ListTag comp = new ListTag();
        ListTag cin = in.getList("Comp", Tag.TAG_STRING);
        for (int i = 0; i < cin.size() && comp.size() < 12; i++) {
            String s = clip(cin.getString(i), 24);
            if (!s.isEmpty()) comp.add(StringTag.valueOf(s));
        }
        cv.put("Comp", comp);
        CompoundTag permis = new CompoundTag();
        for (String k : new String[] {"voiture", "moto", "poids"}) permis.putBoolean(k, in.getCompound("Permis").getBoolean(k));
        cv.put("Permis", permis);
        String dispo = in.getString("Dispo");
        cv.putString("Dispo", DISPOS.contains(dispo) ? dispo : "tout");
        return cv;
    }
}
