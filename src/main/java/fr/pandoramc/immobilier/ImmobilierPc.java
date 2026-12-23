package fr.pandoramc.immobilier;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.catalogue.Catalogues;
import fr.pandoramc.generateur.Bases;
import fr.pandoramc.generateur.Comptes;
import fr.pandoramc.immobilier.Immobilier.Agent;
import fr.pandoramc.immobilier.Immobilier.Bien;
import fr.pandoramc.immobilier.Immobilier.Choix;
import fr.pandoramc.immobilier.Immobilier.Etat;
import fr.pandoramc.imprimante.Printers;
import fr.pandoramc.laptop.LaptopNetwork;
import fr.pandoramc.profil.Joueurs;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * L'appli « Immobilier » des PC de faction, côté serveur : l'agence de la faction du PC. Les droits sont ceux du compte connecté :
 * voir tous les biens, gérer l'agence, nommer les agents, expulser un habitant. Un agent garde en plus ses propres droits sur ses biens.
 */
public final class ImmobilierPc {
    /** Branché par le client. */
    public static Consumer<EtatPc> surEtat = p -> {};

    private ImmobilierPc() {}

    /** Client → serveur : une demande faite sur ce PC. */
    public record ActionPc(BlockPos pos, String op, int id, CompoundTag data) implements CustomPacketPayload {
        public static final Type<ActionPc> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "immobilier_pc_action"));
        public static final StreamCodec<ByteBuf, ActionPc> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, ActionPc::pos,
                ByteBufCodecs.stringUtf8(16), ActionPc::op, ByteBufCodecs.VAR_INT, ActionPc::id, ByteBufCodecs.COMPOUND_TAG, ActionPc::data, ActionPc::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Serveur → client : l'agence vue par ce compte (vide = inchangée), un message, et le bien à montrer (0 = aucun). */
    public record EtatPc(CompoundTag etat, String msg, int bien) implements CustomPacketPayload {
        public static final Type<EtatPc> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "immobilier_pc_etat"));
        public static final StreamCodec<ByteBuf, EtatPc> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.TRUSTED_COMPOUND_TAG, EtatPc::etat,
                ByteBufCodecs.STRING_UTF8, EtatPc::msg, ByteBufCodecs.VAR_INT, EtatPc::bien, EtatPc::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToServer(ActionPc.TYPE, ActionPc.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) recevoir(sp, p);
        }));
        r.playToClient(EtatPc.TYPE, EtatPc.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> surEtat.accept(p)));
    }

    /** Ce que peut faire le compte connecté : {@code moi} = son rôle d'agent, ou null. */
    record Acces(String cle, boolean voir, boolean gerer, boolean nommer, boolean expulser, Agent moi) {
        boolean peut(Bien b, int droit) {
            return b != null && Etat.peut(gerer, moi, b, droit);
        }
    }

    /** Les droits du joueur sur ce PC, ou null s'il n'a rien à y faire. */
    private static Acces acces(ServerPlayer p, BlockPos pos) {
        if (!LaptopNetwork.usingTerminal(p, pos)) return null;
        String cle = Bases.baseOf(p.serverLevel(), pos);
        if (!Comptes.created(p.server, cle)) return null;
        boolean gerer = Comptes.has(p, pos, "immobilier"), nommer = Comptes.has(p, pos, "immobilier.agents");
        boolean expulser = Comptes.has(p, pos, "immobilier.expulser");
        boolean voir = gerer || nommer || expulser || Comptes.has(p, pos, "immobilier.voir");
        Agent moi = ImmobilierNetwork.agent(p, cle);
        return voir || moi != null ? new Acces(cle, voir, gerer, nommer, expulser, moi) : null;
    }

    private static void recevoir(ServerPlayer p, ActionPc a) {
        Acces acces = acces(p, a.pos());
        if (acces == null) {
            CompoundTag t = new CompoundTag();
            t.putBoolean("Refus", true);
            PacketDistributor.sendToPlayer(p, new EtatPc(t, "", 0));
            return;
        }
        if (a.op().equals("lire")) {
            PacketDistributor.sendToPlayer(p, new EtatPc(vue(p, acces), "", 0));
            return;
        }
        int[] montrer = new int[1];
        String msg = agir(p, acces, a, montrer);
        // Un changement prévient tous les écrans, qui relisent l'agence : ici, on ne répond qu'un message.
        if (!msg.isEmpty() || montrer[0] != 0) PacketDistributor.sendToPlayer(p, new EtatPc(new CompoundTag(), msg, montrer[0]));
    }

    /** L'agence vue sur le PC : tous les biens et leurs habitants avec le droit de voir, sinon ceux du catalogue et les siens. */
    static CompoundTag vue(ServerPlayer p, Acces a) {
        Etat tout = ImmobilierData.get(p.server).agence(p.server, a.cle()), vu = new Etat();
        vu.cle = a.cle();
        vu.faction = Bases.name(p.server, a.cle());
        vu.admin = a.gerer();
        vu.moi = a.moi();
        vu.reglages = tout.reglages;
        vu.categories.addAll(tout.categories);
        // Les biens supprimés n'y sont pas : seul le staff les voit et les restaure (F6).
        for (Bien b : tout.biens) if (b.supprime == 0 && (a.voir() || b.montre || a.peut(b, 0))) vu.biens.add(b);
        if (a.voir()) vu.agents.addAll(tout.agents);
        if (a.nommer()) {
            vu.candidats = ImmobilierNetwork.candidats(p.server, a.cle()).entrySet().stream().filter(x -> tout.agent(x.getKey()) == null)
                    .map(x -> new Choix(x.getKey().toString(), x.getValue(), 0, false)).toList();
        }
        CompoundTag out = vu.save(p.registryAccess());
        for (Tag t : out.getList("Biens", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            c.remove("Tous");
            c.remove("Invites");
            if (a.voir() || a.peut(tout.bien(c.getInt("Id")), 0)) continue;
            c.remove("Habitant");
            c.remove("HabitantNom");
            c.remove("Acquis");
            c.remove("Expulsion");
        }
        out.putBoolean("Voir", a.voir());
        out.putBoolean("Nommer", a.nommer());
        out.putBoolean("Expulser", a.expulser());
        return out;
    }

    private static final String REFUS = "Ton grade ne permet pas ça.", HABITE = "Ce logement est habité : il faut d'abord expulser son habitant.";

    /** Fait ce qui est demandé et rend le message à afficher ("" = rien à dire). */
    private static String agir(ServerPlayer p, Acces a, ActionPc d, int[] montrer) {
        ImmobilierData data = ImmobilierData.get(p.server);
        Etat etat = data.agence(p.server, a.cle());
        Bien b = etat.bien(d.id());
        CompoundTag t = d.data();
        switch (d.op()) {
            case "ajouter" -> {
                ImmobilierNetwork.Cree c = ImmobilierNetwork.creer(p, a.cle(), a.gerer(), a.moi(), d.id());
                if (c.bien() == null) return c.refus().isEmpty() ? REFUS : c.refus();
                c.bien().nom = "Nouveau bien";
                montrer[0] = c.bien().id;
                ImmobilierNetwork.change(p.server);
                return "Bien ajouté. Il reste caché tant que tu ne le publies pas.";
            }
            case "metre" -> {
                if (!a.gerer() && a.moi() == null) return REFUS;
                return Metre.donnerMetre(p) ? "Voici un mètre : mesure un logement pour l'ajouter." : "Tu as déjà un mètre sur toi.";
            }
            case "nommer", "virer" -> {
                Agent n = Agent.load(t);
                if (!a.nommer() || n == null) return REFUS;
                // Sans gérer l'agence, on ne se donne pas de droits à soi-même.
                if (!a.gerer() && n.id().equals(p.getUUID())) return "Tu ne peux pas changer ton propre rôle.";
                boolean fait = d.op().equals("nommer") ? ImmobilierNetwork.nommer(p.server, a.cle(), etat, n)
                        : ImmobilierNetwork.demettre(p.server, etat, n.id());
                return fait ? "" : "Ce joueur n'est plus dans la faction.";
            }
            default -> {}
        }
        // Le reste touche un bien de cette agence.
        if (b == null || b.supprime > 0) return "Ce bien n'existe plus.";
        switch (d.op()) {
            case "expulser" -> {
                return a.expulser() ? Expulsions.decider(p.server, b, t.getInt("Jours"), Catalogues.clean(t.getString("Message"), Expulsions.MESSAGE)) : REFUS;
            }
            case "annuler" -> {
                return a.expulser() ? Expulsions.annuler(p.server, b) : REFUS;
            }
            case "avis" -> {
                if (!a.expulser()) return REFUS;
                if (b.expulsion == null || b.expulsion.fin() > 0) return "Aucun avis à imprimer.";
                String non = Printers.print(p.serverLevel(), d.pos(), Expulsions.avis(p.server, a.cle(), b), 1);
                return non != null ? non : "Impression lancée : récupère l'avis dans l'imprimante.";
            }
            default -> {}
        }
        if (!a.peut(b, 0)) return REFUS;
        switch (d.op()) {
            case "fiche" -> {
                b.nom = Catalogues.clean(t.getString("Nom"), Immobilier.NOM);
                b.lieu = Catalogues.clean(t.getString("Lieu"), Immobilier.LIEU);
            }
            case "sonnette" -> {
                return Metre.reprendreSonnette(p, b);
            }
            case "publier" -> b.montre = t.getBoolean("Montre");
            case "etat" -> {
                if (!a.peut(b, Immobilier.ETAT)) return REFUS;
                if (Expulsions.habite(b) && t.getInt("Etat") != b.etat) return HABITE;
                b.etat = Math.clamp(t.getInt("Etat"), Immobilier.LIBRE, Immobilier.OCCUPE);
                if (b.etat == Immobilier.LIBRE) ImmobilierNetwork.loger(p.server, b, null);
            }
            case "loger" -> {
                if (!a.peut(b, Immobilier.ETAT)) return REFUS;
                String nom = Catalogues.clean(t.getString("Nom"), Immobilier.PSEUDO);
                UUID qui = nom.isEmpty() ? null : Joueurs.chercher(p.server, nom);
                if (qui == null && !nom.isEmpty()) return "Aucun joueur connu ne s'appelle " + nom + ".";
                if (Expulsions.habite(b) && !b.habitant.equals(qui)) return HABITE;
                ImmobilierNetwork.loger(p.server, b, qui);
                b.acquis = qui != null && t.getBoolean("Acquis");
            }
            case "prix" -> {
                if (!a.peut(b, Immobilier.PRIX)) return REFUS;
                Bien n = Bien.load(t, p.registryAccess());
                if (t.contains("Loyer")) ImmobilierNetwork.images(n.loyer, b.loyer, p.registryAccess());
                if (t.contains("Cession")) ImmobilierNetwork.images(n.cession, b.cession, p.registryAccess());
            }
            case "categorie" -> {
                int c = t.getInt("Cat");
                if (etat.categorie(c) == null || !a.gerer() && !a.moi().gere(c)) return REFUS;
                b.categorie = c;
            }
            case "agent" -> {
                if (!a.gerer()) return REFUS;
                Agent n = t.hasUUID("Agent") ? etat.agent(t.getUUID("Agent")) : null;
                b.agent = n == null ? null : n.id();
                b.agentNom = n == null ? "" : n.nom();
            }
            case "supprimer" -> {
                if (!a.peut(b, Immobilier.SUPPRIMER)) return REFUS;
                if (Expulsions.habite(b)) return HABITE;
                b.supprime = System.currentTimeMillis();
                ImmobilierNetwork.change(p.server);
                return "« " + b.nom + " » est supprimé. Seul le staff peut le restaurer.";
            }
            default -> {
                return "";
            }
        }
        ImmobilierNetwork.change(p.server);
        return "";
    }
}
