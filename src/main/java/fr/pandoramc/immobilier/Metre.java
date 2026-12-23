package fr.pandoramc.immobilier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.generateur.Bases;
import fr.pandoramc.generateur.Comptes;
import fr.pandoramc.immobilier.Immobilier.Agent;
import fr.pandoramc.immobilier.Immobilier.Bien;
import fr.pandoramc.immobilier.Immobilier.Etat;
import fr.pandoramc.immobilier.Immobilier.Terrain;
import fr.pandoramc.content.ItemEditsNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Mesure d'un logement : deux coins opposés, une hauteur, puis on valide. Avec le mètre, l'agent crée ainsi un nouveau bien et reçoit
 * sa sonnette ; avec Maj + molette, il choisit d'abord un bien déjà créé qui n'est pas encore mesuré.
 */
public final class Metre {
    /** Côté le plus long et hauteur la plus grande d'un logement. */
    private static final int MAX_COTE = 64, MAX_HAUT = 32, HAUT_NORMAL = 5, PLAFOND = 12;
    /** Où en est la mesure : rien, premier coin à poser, coin opposé à poser, prête à valider. */
    public static final int RIEN = 0, PREMIER = 1, OPPOSE = 2, PRET = 3;

    /** {@code bien} 0 = un nouveau bien de l'agence {@code cle}. */
    private record Mesure(int bien, String cle, BlockPos a, BlockPos b, int haut) {
        int etape() {
            return a == null ? PREMIER : b == null ? OPPOSE : PRET;
        }
    }

    private static final Map<UUID, Mesure> MESURES = new HashMap<>();
    /** Côté client : la mesure en cours, ou null. */
    public static MesurePayload encours;

    private Metre() {}

    /** Serveur → client : la mesure en cours, à dessiner. */
    public record MesurePayload(int etape, String nom, BlockPos a, BlockPos b, int haut) implements CustomPacketPayload {
        public static final Type<MesurePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "immobilier_mesure"));
        public static final StreamCodec<ByteBuf, MesurePayload> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, MesurePayload::etape,
                ByteBufCodecs.STRING_UTF8, MesurePayload::nom, BlockPos.STREAM_CODEC, MesurePayload::a,
                BlockPos.STREAM_CODEC, MesurePayload::b, ByteBufCodecs.VAR_INT, MesurePayload::haut, MesurePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void suivre(ServerPlayer p, Mesure m) {
        if (m == null) MESURES.remove(p.getUUID());
        else MESURES.put(p.getUUID(), m);
        Bien b = m == null || m.bien == 0 ? null : bien(p, m);
        PacketDistributor.sendToPlayer(p, m == null ? new MesurePayload(RIEN, "", BlockPos.ZERO, BlockPos.ZERO, 0)
                : new MesurePayload(m.etape(), b == null ? "" : b.nom.isEmpty() ? "Bien n° " + b.id : b.nom, m.a == null ? BlockPos.ZERO : m.a, m.b == null ? BlockPos.ZERO : m.b, m.haut));
    }

    private static void dire(ServerPlayer p, String s) {
        p.displayClientMessage(Component.literal(s), true);
    }

    private static Bien bien(ServerPlayer p, Mesure m) {
        Etat e = ImmobilierData.get(p.server).agences.get(m.cle);
        return e == null ? null : e.bien(m.bien);
    }

    // ---------------------------------------------------------------- droits

    /** L'agence pour laquelle il peut créer un bien au mètre, ou null. */
    private static String agence(ServerPlayer p) {
        String cle = ImmobilierNetwork.pourPoser(p, "");
        return cle != null && peutCreer(p, cle) ? cle : null;
    }

    private static boolean peutCreer(ServerPlayer p, String cle) {
        int droits = Immobilier.AJOUTER | Immobilier.DELIMITER;
        Agent a = ImmobilierNetwork.agent(p, cle);
        return ImmobilierNetwork.gerant(p, cle) || a != null && (a.droits() & droits) == droits;
    }

    private static boolean permis(ServerPlayer p, Mesure m) {
        if (m.bien == 0) return peutCreer(p, m.cle);
        Bien b = bien(p, m);
        return b != null && b.supprime == 0 && ImmobilierNetwork.peut(p, b, Immobilier.DELIMITER);
    }

    // ---------------------------------------------------------------- mesure

    /** Le mètre en main : les clics lui sont réservés. */
    private static boolean concerne(Player p) {
        return p.getMainHandItem().getItem() instanceof MetreItem;
    }

    /** Jamais mesuré, ou délimité avant le mètre, sur toute la hauteur. */
    private static boolean aMesurer(Bien b) {
        return b.supprime == 0 && (b.terrain == null || b.terrain.haut() == 0);
    }

    /** Maj + molette avant le premier coin : un nouveau bien, puis chacun de ceux qui restent à mesurer. */
    private static void choisir(ServerPlayer p, Mesure m, int sens) {
        String cle = ImmobilierNetwork.pourPoser(p, "");
        Etat e = cle == null ? null : ImmobilierData.get(p.server).agence(p.server, cle);
        if (e == null) return;
        List<Integer> ids = new ArrayList<>();
        if (peutCreer(p, cle)) ids.add(0);
        for (Bien b : e.ordre()) if (aMesurer(b) && ImmobilierNetwork.peut(p, b, Immobilier.DELIMITER)) ids.add(b.id);
        if (ids.isEmpty() || ids.size() == 1 && ids.get(0) == 0) {
            dire(p, "Tous tes biens sont déjà mesurés.");
            return;
        }
        int i = ids.indexOf(m == null ? 0 : m.bien);
        int id = ids.get(i < 0 ? 0 : Math.floorMod(i - Integer.signum(sens), ids.size()));
        suivre(p, new Mesure(id, cle, null, null, 0));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void surBloc(PlayerInteractEvent.RightClickBlock event) {
        if (!concerne(event.getEntity())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getHand() == InteractionHand.MAIN_HAND && event.getEntity() instanceof ServerPlayer p) clic(p, event.getPos().immutable());
    }

    private static void clic(ServerPlayer p, BlockPos pos) {
        Mesure m = MESURES.get(p.getUUID());
        if (m == null) {
            if (p.level().getBlockEntity(pos) instanceof SonnetteBlockEntity s) {
                // Sur une sonnette : on mesure à nouveau son logement.
                String cle = ImmobilierData.get(p.server).cleDuBien(s.bien());
                Mesure n = cle == null ? null : new Mesure(s.bien(), cle, null, null, 0);
                if (n == null || !permis(p, n)) dire(p, "Tu ne t'occupes pas de ce logement.");
                else suivre(p, n);
                return;
            }
            String cle = agence(p);
            if (cle == null) {
                dire(p, ImmobilierNetwork.pourPoser(p, "") == null ? "Seul un agent immobilier sait s'en servir." : "Maj + molette : choisis le bien à mesurer.");
                return;
            }
            m = new Mesure(0, cle, null, null, 0);
        }
        if (!permis(p, m)) {
            suivre(p, null);
            return;
        }
        if (m.a == null) {
            son(p, 1.5F);
            suivre(p, new Mesure(m.bien, m.cle, pos, null, 0));
        } else if (m.b == null) {
            int x = Math.abs(pos.getX() - m.a.getX()) + 1, z = Math.abs(pos.getZ() - m.a.getZ()) + 1;
            if (x > MAX_COTE || z > MAX_COTE || Math.abs(pos.getY() - m.a.getY()) >= MAX_HAUT) {
                dire(p, "Trop grand : " + MAX_COTE + " blocs de côté et " + MAX_HAUT + " de haut au plus.");
                return;
            }
            if (x < 2 || z < 2) {
                dire(p, "Choisis le coin opposé, en diagonale.");
                return;
            }
            son(p, 1.8F);
            suivre(p, new Mesure(m.bien, m.cle, m.a, pos, hauteur(p.level(), m.a, pos)));
        } else valider(p);
    }

    /** Deux coins au même niveau : on monte jusqu'au plafond ; sinon, la hauteur est celle entre les deux coins. */
    private static int hauteur(Level level, BlockPos a, BlockPos b) {
        int bas = Math.min(a.getY(), b.getY()), ecart = Math.abs(a.getY() - b.getY());
        if (ecart >= 2) return ecart + 1;
        BlockPos milieu = new BlockPos((a.getX() + b.getX()) / 2, bas, (a.getZ() + b.getZ()) / 2);
        for (int i = 3; i <= PLAFOND; i++) {
            BlockPos q = milieu.above(i);
            if (!level.getBlockState(q).getCollisionShape(level, q).isEmpty()) return i + 1;
        }
        return HAUT_NORMAL;
    }

    /** Maj + molette : plus haut ou plus bas ; avant de commencer, quel bien on mesure. */
    static void hauteur(ServerPlayer p, int sens) {
        Mesure m = MESURES.get(p.getUUID());
        if (!concerne(p)) return;
        if (m == null || m.a == null) {
            choisir(p, m, sens);
            return;
        }
        if (m.b == null) return;
        suivre(p, new Mesure(m.bien, m.cle, m.a, m.b, Math.clamp(m.haut + Integer.signum(sens), 3, MAX_HAUT)));
    }

    /** Pourquoi ce terrain ne convient pas, ou null. */
    private static String refus(ServerPlayer p, Mesure m, Terrain t) {
        Etat sienne = ImmobilierData.get(p.server).agences.get(m.cle);
        for (Etat e : ImmobilierData.get(p.server).agences.values()) {
            for (Bien b : e.biens) {
                // Un ancien terrain de la même agence prend toute la hauteur : il ne gêne pas les autres étages.
                if (b.id != m.bien && b.supprime == 0 && b.terrain != null && b.terrain.empiete(t) && !(aMesurer(b) && e == sienne)) {
                    return "Ça déborde sur « " + (b.nom.isEmpty() ? "un autre bien" : b.nom) + " ».";
                }
            }
        }
        if (ItemEditsNetwork.canEdit(p)) return null;
        // Pas de logement chez une autre faction, près de son générateur.
        for (int i = 0; i < 5; i++) {
            BlockPos q = i == 4 ? new BlockPos((t.x1() + t.x2()) / 2, t.y(), (t.z1() + t.z2()) / 2)
                    : new BlockPos(i % 2 == 0 ? t.x1() : t.x2(), t.y(), i < 2 ? t.z1() : t.z2());
            String base = Bases.baseOf(p.serverLevel(), q);
            if (!base.isEmpty() && !base.equals(m.cle) && Comptes.created(p.server, base)) return "C'est le territoire de « " + Bases.name(p.server, base) + " ».";
        }
        return null;
    }

    static void valider(ServerPlayer p) {
        Mesure m = MESURES.get(p.getUUID());
        if (m == null || m.b == null) {
            if (m == null) dire(p, agence(p) == null ? "Seul un agent immobilier sait s'en servir." : "Clic droit au sol, dans un coin du logement, murs compris.");
            return;
        }
        if (!permis(p, m)) {
            suivre(p, null);
            return;
        }
        Terrain t = new Terrain(p.level().dimension().location().toString(), Math.min(m.a.getX(), m.b.getX()), Math.min(m.a.getZ(), m.b.getZ()),
                Math.max(m.a.getX(), m.b.getX()), Math.max(m.a.getZ(), m.b.getZ()), Math.min(m.a.getY(), m.b.getY()), m.haut);
        if (m.bien == 0) {
            // Un seul bien délimité avant le mètre à cet endroit : c'est lui qu'on mesure à nouveau.
            Etat e = ImmobilierData.get(p.server).agences.get(m.cle);
            List<Bien> anciens = e == null ? List.of() : e.biens.stream().filter(x -> aMesurer(x) && x.terrain != null && x.terrain.empiete(t)
                    && ImmobilierNetwork.peut(p, x, Immobilier.DELIMITER)).toList();
            if (anciens.size() == 1) m = new Mesure(anciens.get(0).id, m.cle, m.a, m.b, m.haut);
        }
        String non = refus(p, m, t);
        if (non != null) {
            dire(p, non);
            return;
        }
        Bien b = bien(p, m);
        if (m.bien == 0) {
            ImmobilierNetwork.Cree c = ImmobilierNetwork.creer(p, m.cle, ImmobilierNetwork.gerant(p, m.cle), ImmobilierNetwork.agent(p, m.cle), 0);
            if (c.bien() == null) {
                dire(p, c.refus().isEmpty() ? "Tu ne peux pas ajouter de bien." : c.refus());
                return;
            }
            b = c.bien();
        }
        b.terrain = t;
        suivre(p, null);
        son(p, 1F);
        boolean donnee = b.sonnette.isEmpty() && donnerSonnette(p, b);
        dire(p, t.largeur() + " × " + t.longueur() + " blocs, soit " + t.surface() + " m²." + (donnee ? " Pose la sonnette devant l'entrée." : ""));
        ImmobilierNetwork.change(p.server);
        ImmobilierNetwork.envoyer(p, ImmobilierNetwork.FICHE, b.id, m.cle);
    }

    private static void son(ServerPlayer p, float ton) {
        p.level().playSound(null, p.blockPosition(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 0.6F, ton);
    }

    /** Clic gauche : on abandonne. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void surFrappe(PlayerInteractEvent.LeftClickBlock event) {
        boolean client = event.getLevel().isClientSide;
        if (!concerne(event.getEntity()) || (client ? encours == null : !MESURES.containsKey(event.getEntity().getUUID()))) return;
        event.setCanceled(true);
        if (event.getEntity() instanceof ServerPlayer p) {
            suivre(p, null);
            dire(p, "Mesure annulée.");
        }
    }

    // ---------------------------------------------------------------- objets donnés

    private static ItemStack objet(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id)));
    }

    private static void donner(ServerPlayer p, ItemStack stack) {
        if (!p.getInventory().add(stack)) p.drop(stack, false);
    }

    /** Un mètre, s'il n'en a pas déjà un. */
    static boolean donnerMetre(ServerPlayer p) {
        if (p.getInventory().contains(s -> s.getItem() instanceof MetreItem)) return false;
        donner(p, objet("metre_ruban"));
        return true;
    }

    /** Il redemande la sonnette de ce bien ; renvoie ce qu'il faut lui dire. */
    static String reprendreSonnette(ServerPlayer p, Bien b) {
        if (b.terrain == null || b.terrain.haut() == 0) return "Mesure d'abord ce logement avec le mètre ruban.";
        BlockPos posee = SonnetteBlock.posee(p.server, b);
        if (posee != null) return "Sa sonnette est déjà posée en " + posee.getX() + " " + posee.getY() + " " + posee.getZ() + ".";
        return donnerSonnette(p, b) ? "Voici sa sonnette : pose-la devant l'entrée." : "Tu as déjà sa sonnette sur toi.";
    }

    /** La sonnette de ce bien, s'il ne l'a pas déjà sur lui. */
    static boolean donnerSonnette(ServerPlayer p, Bien b) {
        if (p.getInventory().contains(s -> s.getItem() instanceof SonnetteItem && SonnetteItem.bien(s) == b.id)) return false;
        ItemStack s = objet("sonnette");
        SonnetteItem.lier(s, b);
        donner(p, s);
        return true;
    }

    // ---------------------------------------------------------------- oubli

    @SubscribeEvent
    public static void surDepart(PlayerEvent.PlayerLoggedOutEvent event) {
        MESURES.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void surDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && MESURES.containsKey(p.getUUID())) suivre(p, null);
    }

    @SubscribeEvent
    public static void surArret(ServerStoppedEvent event) {
        MESURES.clear();
    }
}
