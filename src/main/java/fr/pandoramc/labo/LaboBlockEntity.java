package fr.pandoramc.labo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import fr.pandoramc.generateur.Bases;
import fr.pandoramc.labo.LaboReglages.Cle;
import fr.pandoramc.labo.LaboReglages.Objet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Ce qu'il y a dans une machine du labo, et qui s'en sert. Le serveur garde le contenu, le séchage et la réservation ;
 * le geste en cours ({@link #geste}) n'est que de l'affichage, partagé avec les joueurs autour.
 */
public class LaboBlockEntity extends BlockEntity {
    public static final int CLAIES = 9, DOSES = 3, INGREDIENTS = 2;
    /** Au-delà, un joueur qui n'a plus donné de nouvelles ne tient plus la machine. */
    private static final int SILENCE = 60;
    static final double PORTEE = 6;

    /** Séchoir : les 9 places de la claie. Autres machines : ce qu'on a versé (chapeaux, poudre puis ingrédients, mélange). */
    private final NonNullList<ItemStack> contenu = NonNullList.withSize(CLAIES, ItemStack.EMPTY);
    // séchoir
    private int retournes;
    private float avance;
    private int fenetre, attente;
    /** Ce qui a été installé pour sécher plus vite, à rendre tel quel. */
    private ItemStack aide = ItemStack.EMPTY;
    private boolean ventilateur, courant, oublie, sonne;
    // autres machines
    private long repos;
    private boolean casse;
    private float tours;

    // réservation (serveur)
    private UUID joueur;
    private long depuis, vu;
    private boolean lance;

    /** Geste en cours, pour l'affichage (client) : angle ou course de la pièce, avancement, force, étape. */
    public static final class Geste {
        public float angle, avance, force;
        public int etape, joueur = -1;
        /** Presse : motif choisi (seulement chez celui qui presse). */
        public String motif = "";
        public float butAngle, butAvance, butForce;
        public long recu;
        /** Dernière image dessinée, pour lisser entre deux envois. */
        public long image;
    }

    public final Geste geste = new Geste();
    /** Client : heure où chaque chapeau a été retourné (petit saut). */
    public final long[] sauts = new long[CLAIES];

    public LaboBlockEntity(BlockPos pos, BlockState state) {
        super(Labo.MACHINE.get(), pos, state);
    }

    public Machine machine() {
        return getBlockState().getBlock() instanceof LaboBlock b ? b.machine() : Machine.SECHOIR;
    }

    // ---- lecture (affichage) ----

    public ItemStack contenu(int i) {
        return contenu.get(i);
    }

    public int nombre() {
        int n = 0;
        for (ItemStack s : contenu) if (!s.isEmpty()) n++;
        return n;
    }

    public boolean retourne(int i) {
        return (retournes >> i & 1) != 0;
    }

    /** Séchage, de 0 à 1. */
    public float sechage(float partialTick) {
        return Math.min(1F, avance + (avance < 1 && nombre() > 0 ? partialTick * pas() : 0));
    }

    public boolean aRetourner() {
        return fenetre > 0;
    }

    public boolean oublie() {
        return oublie;
    }

    public boolean ventilateur() {
        return ventilateur;
    }

    /** Le ventilateur tourne. */
    public boolean souffle() {
        return ventilateur && courant && nombre() > 0 && avance < 1;
    }

    public boolean casse() {
        return casse;
    }

    public float tours() {
        return tours;
    }

    /** Effets de ce qu'il y a dans la cuve (ingrédients versés), ou du mélange dans la presse et l'alambic. */
    public List<String> effets() {
        if (machine() != Machine.CUVE) return nombre() == 0 ? List.of() : Lot.de(contenu.get(0)).effets();
        List<String> out = new ArrayList<>();
        for (int i = DOSES; i < DOSES + INGREDIENTS; i++) {
            Effet e = Effet.de(contenu.get(i));
            if (e != null && !out.contains(e.id())) out.add(e.id());
        }
        out.sort(String::compareTo);
        return out;
    }

    private float pas() {
        return 1F / (Cle.SECHAGE.val() * 1200F * (ventilateur && courant ? Cle.VENTILATEUR.pct() : 1F));
    }

    // ---- clic ----

    void clic(ServerPlayer p, ItemStack main, float[] vise) {
        if (occupe(p)) {
            dire(p, "Quelqu'un s'en sert déjà.");
            return;
        }
        if (casse) {
            reparer(p);
            return;
        }
        if (machine() == Machine.SECHOIR) {
            sechoir(p, main, vise);
            return;
        }
        if (main.isEmpty() && p.isSecondaryUseActive()) {
            if (nombre() == 0) return;
            for (ItemStack s : vider()) donner(p, s);
            bruit(SoundEvents.ITEM_PICKUP, 0.4F, 1F);
            tours = 0;
            change();
            return;
        }
        if (!machine().active()) {
            dire(p, "Cette machine est désactivée.");
            return;
        }
        switch (machine()) {
            case BROYEUR -> {
                int il = Cle.BROYEUR_CHAPEAUX.val(), a = verse(p, main, Objet.BROYEUR_ENTREE, il);
                if (a < il) manque(p, Objet.BROYEUR_ENTREE, a, il);
                else if (repos > level.getGameTime()) dire(p, "Trop chaud : encore " + ((repos - level.getGameTime()) / 20 + 1) + " s.");
                else jouer(p);
            }
            case CUVE -> cuve(p, main);
            case PRESSE -> {
                if (Objet.PRESSE_ENTREE.est(main)) {
                    if (Lot.de(main).effets().size() > Cle.PRESSE_EFFETS.val()) {
                        dire(p, "Trop liquide pour la presse : ce mélange se distille à l'alambic.");
                        return;
                    }
                    if (!memeMelange(p, main)) return;
                }
                int il = Cle.PRESSE_DOSES.val(), a = verse(p, main, Objet.PRESSE_ENTREE, il);
                if (a < il) manque(p, Objet.PRESSE_ENTREE, a, il);
                else jouer(p);
            }
            case ALAMBIC -> {
                if (Objet.ALAMBIC_ENTREE.est(main)) {
                    if (!memeMelange(p, main)) return;
                }
                int il = Cle.ALAMBIC_DOSES.val(), a = verse(p, main, Objet.ALAMBIC_ENTREE, il);
                if (a < il) manque(p, Objet.ALAMBIC_ENTREE, a, il);
                else if (aDuCourant(p)) jouer(p);
            }
            default -> { }
        }
    }

    /** Verse cet item s'il est en main, sans dépasser {@code il} ; renvoie combien il y en a dans la machine. */
    private int verse(ServerPlayer p, ItemStack main, Objet objet, int il) {
        if (objet.est(main)) verser(p, main, 0, il);
        return compte(0, DOSES);
    }

    /** « Il manque : Chapeau séché (1/3). » */
    private static void manque(ServerPlayer p, Objet objet, int a, int il) {
        dire(p, Component.literal("Il manque : ").append(objet.noms(" ou ")).append(" (" + a + "/" + il + ")."));
    }

    private boolean memeMelange(ServerPlayer p, ItemStack main) {
        if (nombre() == 0 || Lot.de(contenu.get(0)).effets().equals(Lot.de(main).effets())) return true;
        dire(p, "Il y a déjà un autre mélange dedans.");
        return false;
    }

    private void cuve(ServerPlayer p, ItemStack main) {
        if (Objet.CUVE_ENTREE.est(main)) {
            if (verser(p, main, 0, DOSES) > 0) {
                dire(p, "Versé. Ajoute " + (Cle.CUVE_INGREDIENTS.val() > 1 ? "un ou deux ingrédients" : "un ingrédient") + ", ou clique main vide pour lancer la cuve.");
                return;
            }
        }
        Effet e = Effet.de(main);
        if (e != null) {
            if (compte(0, DOSES) == 0) {
                dire(p, Component.literal("Verse d'abord : ").append(Objet.CUVE_ENTREE.noms(" ou ")).append("."));
                return;
            }
            if (verser(p, main, DOSES, Cle.CUVE_INGREDIENTS.val(), 1) == 0) {
                deborde(p, main);
                return;
            }
            bruit(SoundEvents.GENERIC_SPLASH, 0.5F, 1.3F);
            dire(p, "Dans la cuve : " + Effet.noms(effets()) + ". Clique main vide pour la lancer.");
            return;
        }
        if (compte(0, DOSES) == 0) dire(p, Component.literal("La cuve est vide. Verse : ").append(Objet.CUVE_ENTREE.noms(" ou ")).append("."));
        else if (aDuCourant(p)) jouer(p);
    }

    /** Un ingrédient de trop : tout est perdu, et le sol glisse. */
    private void deborde(ServerPlayer p, ItemStack main) {
        if (!p.getAbilities().instabuild) main.shrink(1);
        vider();
        change();
        bruit(SoundEvents.GENERIC_SPLASH, 1F, 0.6F);
        bruit(SoundEvents.SLIME_BLOCK_BREAK, 1F, 0.7F);
        Nappes.poser((ServerLevel) level, worldPosition, Nappes.FLAQUE, Cle.FLAQUE.val());
        dire(p, "Trop d'ingrédients : la cuve déborde, tout est perdu !");
    }

    private boolean aDuCourant(ServerPlayer p) {
        if (!machine().courant()) return true;
        String non = Bases.noPower((ServerLevel) level, worldPosition);
        if (non == null) return true;
        dire(p, non);
        return false;
    }

    private void reparer(ServerPlayer p) {
        if (!p.getAbilities().instabuild) {
            List<ItemStack> pris = new ArrayList<>();
            for (String id : Objet.ALAMBIC_REPARER.ids()) {
                ItemStack s = Labo.chercher(p, x -> BuiltInRegistries.ITEM.getKey(x.getItem()).toString().equals(id));
                if (s.isEmpty()) {
                    dire(p, Component.literal("L'alambic a éclaté. Pour le réparer : ").append(Objet.ALAMBIC_REPARER.noms(" + ")).append("."));
                    return;
                }
                pris.add(s);
            }
            pris.forEach(s -> s.shrink(1));
        }
        casse = false;
        change();
        bruit(SoundEvents.ANVIL_USE, 0.5F, 1.4F);
        dire(p, "Alambic réparé.");
    }

    // ---- séchoir ----

    private void sechoir(ServerPlayer p, ItemStack main, float[] vise) {
        if (Objet.SECHOIR_AIDE.est(main) && !ventilateur) {
            aide = main.copyWithCount(1);
            if (!p.getAbilities().instabuild) main.shrink(1);
            ventilateur = true;
            change();
            bruit(SoundEvents.IRON_TRAPDOOR_CLOSE, 0.6F, 1.4F);
            dire(p, "Ventilateur installé : le séchage va plus vite avec du courant.");
            return;
        }
        if (avance >= 1 && nombre() > 0) {
            reprendre(p);
            return;
        }
        if (fenetre > 0) {
            int i = proche(vise, true);
            if (i < 0) {
                dire(p, "Tous les chapeaux sont retournés.");
                return;
            }
            retournes |= 1 << i;
            change();
            bruit(SoundEvents.AZALEA_LEAVES_HIT, 0.8F, 1.3F);
            int reste = nombre() - Integer.bitCount(retournes);
            dire(p, reste == 0 ? "Parfait, tout est retourné !" : "Encore " + reste + " à retourner.");
            return;
        }
        boolean humide = Objet.SECHOIR_HUMIDE.est(main);
        if (humide || Objet.SECHOIR_ENTREE.est(main)) {
            if (!machine().active()) {
                dire(p, "Ce séchoir est désactivé.");
                return;
            }
            if (nombre() > 0 && avance > 0.2F) {
                dire(p, "Cette fournée est déjà en train de sécher.");
                return;
            }
            if (humide && Lot.de(main).reprises() > Cle.REPRISES.val()) {
                dire(p, "Ce chapeau a déjà trop traîné : il ne séchera plus.");
                return;
            }
            int i = proche(vise, false);
            if (i < 0) {
                dire(p, "La claie est pleine.");
                return;
            }
            if (nombre() == 0) raz();
            contenu.set(i, main.copyWithCount(1));
            if (!p.getAbilities().instabuild) main.shrink(1);
            change();
            bruit(SoundEvents.WOOL_PLACE, 0.7F, 1.3F);
            return;
        }
        if (p.isSecondaryUseActive() && main.isEmpty()) {
            if (nombre() > 0) tropTot(p);
            else if (ventilateur) {
                ventilateur = false;
                change();
                donner(p, aide());
            }
            return;
        }
        if (nombre() == 0) dire(p, Component.literal("À poser sur la claie : ").append(Objet.SECHOIR_ENTREE.noms(" ou ")).append("."));
        else dire(p, "Séchage : " + (int) (avance * 100) + " %" + (ventilateur && !courant ? " (pas de courant pour le ventilateur)" : "") + ". Accroupi, tu les reprends trop tôt.");
    }

    /** Tout est sec : la note dépend des chapeaux retournés à mi-temps. */
    private void reprendre(ServerPlayer p) {
        int n = nombre(), t = Integer.bitCount(retournes);
        int note = oublie ? 1 : t >= n ? 3 : t > 0 ? 2 : 1;
        for (ItemStack s : vider()) {
            ItemStack sec = Objet.SECHOIR_SORTIE.pile();
            sec.set(Lot.TYPE.get(), Lot.de(s).plus(note));
            donner(p, sec);
        }
        raz();
        change();
        bruit(SoundEvents.ITEM_PICKUP, 0.4F, 1.1F);
        dire(p, Component.literal(n + " x ").append(Objet.SECHOIR_SORTIE.noms(" ")).append(note == 3 ? ", parfaits." : note == 2 ? "." : oublie ? ", trop secs." : ", mal séchés."));
    }

    private void tropTot(ServerPlayer p) {
        long fin = level.getGameTime() + Cle.MOISI.val() * 1200L;
        for (ItemStack s : vider()) {
            if (avance < 0.05F) {
                donner(p, s);
                continue;
            }
            Lot l = Lot.de(s);
            ItemStack h = Objet.SECHOIR_HUMIDE.pile();
            h.set(Lot.TYPE.get(), l.jusqua(fin, l.reprises() + 1, false));
            donner(p, h);
        }
        if (avance >= 0.05F) dire(p, "Encore humides : ils vont moisir dans " + Cle.MOISI.val() + " min si tu ne les remets pas à sécher.");
        raz();
        change();
        bruit(SoundEvents.ITEM_PICKUP, 0.4F, 0.9F);
    }

    private ItemStack aide() {
        ItemStack s = aide.isEmpty() ? new ItemStack(Labo.item(Labo.VENTILATEUR)) : aide;
        aide = ItemStack.EMPTY;
        return s;
    }

    private void raz() {
        avance = 0;
        fenetre = 0;
        attente = 0;
        retournes = 0;
        oublie = false;
        sonne = false;
    }

    /** Centre d'une place de la claie, en pixels. */
    public static float[] place(int i) {
        return new float[] {3.9F + i % 3 * 4.1F, 3.9F + i / 3 * 4.1F};
    }

    /** La place la plus proche du point visé : à retourner, ou libre. */
    private int proche(float[] vise, boolean retourner) {
        int best = -1;
        float dist = Float.MAX_VALUE;
        for (int i = 0; i < CLAIES; i++) {
            if (retourner ? contenu.get(i).isEmpty() || retourne(i) : !contenu.get(i).isEmpty()) continue;
            float[] c = place(i);
            float dx = c[0] - vise[0], dz = c[1] - vise[1], d = dx * dx + dz * dz;
            if (d < dist) {
                dist = d;
                best = i;
            }
        }
        return best;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, LaboBlockEntity be) {
        long now = level.getGameTime();
        if (be.joueur != null && now - be.vu > SILENCE) be.liberer();
        if (be.machine() != Machine.SECHOIR || be.nombre() == 0) return;
        if (now % 20 == 0) {
            boolean avant = be.courant;
            be.courant = be.ventilateur && (!Cle.VENTILATEUR_COURANT.oui() || Bases.powered((ServerLevel) level, pos));
            if (be.souffle() && Cle.VENTILATEUR_COURANT.oui()) Courant.marque((ServerLevel) level, pos, Machine.SECHOIR, now);
            if (avant != be.courant) be.change();
        }
        if (be.avance < 1) {
            be.avance = Math.min(1F, be.avance + be.pas());
            if (!be.sonne && be.avance >= 0.5F) {
                be.sonne = true;
                be.fenetre = Math.max(20, (int) (Cle.RETOURNER.val() * 20 * (be.souffle() ? Cle.VENTILATEUR.pct() : 1F)));
                be.bruit(SoundEvents.NOTE_BLOCK_BELL.value(), 1.4F, 1.5F);
                be.change();
            } else if (be.avance >= 1) {
                be.fenetre = 0;
                be.bruit(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.4F, 1.2F);
                be.change();
            }
            if (be.fenetre > 0) {
                if (be.fenetre % 200 == 100) be.bruit(SoundEvents.NOTE_BLOCK_BELL.value(), 0.7F, 1.5F);
                if (--be.fenetre == 0) be.change();
            }
        } else if (!be.oublie && ++be.attente >= Cle.OUBLI.val() * 1200) {
            // Trop sec : un chapeau sur deux tombe en poussière.
            be.oublie = true;
            boolean un = false;
            for (int i = 0; i < CLAIES; i++) {
                if (be.contenu.get(i).isEmpty()) continue;
                if (un && be.nombre() > 1) be.contenu.set(i, ItemStack.EMPTY);
                un = !un;
            }
            be.bruit(SoundEvents.SAND_BREAK, 0.8F, 1.4F);
            be.change();
        }
        if (now % 100 == 0) be.setChanged();
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, LaboBlockEntity be) {
        if (be.machine() == Machine.SECHOIR && be.nombre() > 0 && be.avance < 1) {
            be.avance = Math.min(be.avance < 0.5F ? 0.499F : 0.999F, be.avance + be.pas());
            if (be.fenetre > 0) be.fenetre--;
        }
        Labo.ambiance.accept(be);
    }

    // ---- le geste ----

    private boolean occupe(ServerPlayer p) {
        return joueur != null && !joueur.equals(p.getUUID()) && level.getPlayerByUUID(joueur) != null
                && level.getPlayerByUUID(joueur).distanceToSqr(Vec3.atCenterOf(worldPosition)) < PORTEE * PORTEE;
    }

    private void jouer(ServerPlayer p) {
        joueur = p.getUUID();
        depuis = vu = level.getGameTime();
        lance = false;
        change();
        Labo.ouvrir(p, worldPosition, machine(), machine() == Machine.CUVE && p.getData(Labo.MELANGES).contains(Labo.cle(effets())) ? Effet.place(effets()) : -1);
    }

    boolean tient(ServerPlayer p) {
        return p.getUUID().equals(joueur) && !isRemoved() && p.distanceToSqr(Vec3.atCenterOf(worldPosition)) < PORTEE * PORTEE;
    }

    private void liberer() {
        joueur = null;
        lance = false;
        if (level instanceof ServerLevel l) Labo.montrer(l, null, new Labo.Vue(-1, worldPosition, Labo.FINI, 0, tours, 0));
    }

    /** Nouvelles du joueur pendant le geste (plusieurs fois par seconde). Faux : la machine s'est arrêtée. */
    boolean nouvelles(ServerPlayer p, Labo.Pas g) {
        vu = level.getGameTime();
        if (g.etape() == Labo.QUITTE) {
            if (machine() == Machine.BROYEUR) {
                tours = Math.clamp(g.avance(), 0F, 0.95F);
                setChanged();
            }
            liberer();
            return true;
        }
        if (g.etape() == Labo.MARCHE && !lance) {
            lance = true;
            depuis = vu;
        }
        if (machine().courant() && lance) {
            if (!Bases.powered((ServerLevel) level, worldPosition)) return false;
            Courant.marque((ServerLevel) level, worldPosition, machine(), vu);
            if (machine() == Machine.ALAMBIC && vu % 60 < 5) odeur();
        }
        return true;
    }

    /** L'alambic sent fort : les monstres libres s'approchent. */
    private void odeur() {
        int r = Cle.ODEUR.val();
        if (r <= 0) return;
        Vec3 c = Vec3.atCenterOf(worldPosition);
        for (net.minecraft.world.entity.Mob m : level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, new net.minecraft.world.phys.AABB(worldPosition).inflate(r, 8, r),
                x -> x instanceof net.minecraft.world.entity.monster.Enemy && x.getTarget() == null)) {
            m.getNavigation().moveTo(c.x, c.y, c.z, 1.0);
        }
    }

    /** Coupure de courant : la cuve repart de zéro ; l'alambic refroidit. */
    void coupure(ServerPlayer p) {
        dire(p, "Le courant est coupé !");
        if (machine() == Machine.ALAMBIC) alambic(p, 1);
        else liberer();
    }

    /** Fin du geste. {@code note} : 3 parfait, 2 réussi, 1 de justesse, 0 perdu ; {@code detail} : dépend de la machine. */
    void fin(ServerPlayer p, int note, int detail, String motif) {
        long duree = level.getGameTime() - depuis;
        note = Math.clamp(note, 0, 3);
        int mini = switch (machine()) {
            case BROYEUR -> (int) (Cle.TOURS.val() * (1 - tours) * 4);
            case PRESSE -> 40;
            case ALAMBIC -> note >= 2 ? Cle.ALAMBIC_DUREE.val() * 18 : 0;
            default -> 0;
        };
        if (duree < mini || nombre() == 0) {   // trop rapide pour être vrai
            liberer();
            return;
        }
        switch (machine()) {
            case BROYEUR -> broyeur(p, note, detail);
            case CUVE -> melange(p, detail / 1000F);
            case PRESSE -> presse(p, note, detail, motif);
            case ALAMBIC -> alambic(p, note);
            default -> liberer();
        }
    }

    private void broyeur(ServerPlayer p, int note, int perdus) {
        Lot l = Lot.fusion(contenu);
        vider();
        tours = 0;
        int doses = Math.max(1, Math.max(1, note) - Math.clamp(perdus, 0, 2));
        doses = Math.max(1, Math.round(doses * Cle.POUDRE.val() / 3F));
        ItemStack s = Objet.BROYEUR_SORTIE.pile(doses);
        s.set(Lot.TYPE.get(), l.plus(Math.max(1, note)));
        donner(p, s);
        if (note <= 1) repos = level.getGameTime() + Cle.REPOS.val() * 20L;
        fini(p, doses + (doses > 1 ? " doses de poudre" : " dose de poudre") + bilan(note));
    }

    /** La cuve s'arrête à {@code t} (0 à 1) dans le passage des couleurs. */
    private void melange(ServerPlayer p, float t) {
        List<String> effets = effets();
        float ecart = t - Effet.place(effets), marge = 0.035F * Cle.CUVE_ZONE.pct();
        int doses = compte(0, DOSES);
        List<ItemStack> poudre = new ArrayList<>();
        for (int i = 0; i < DOSES; i++) poudre.add(contenu.get(i));
        Lot l = Lot.fusion(poudre);
        String dit;
        if (Math.abs(ecart) <= marge) {
            l = l.plus(3).avecEffets(effets, 1);
            boolean nouveau = Labo.apprendre(p, effets);
            dit = "Mélange réussi : " + Effet.noms(effets) + (nouveau ? ". Sa couleur est notée." : ".");
        } else if (ecart < 0) {
            l = l.plus(2).avecEffets(effets, 0.5F);
            dit = "Arrêté trop tôt : l'effet durera deux fois moins longtemps.";
        } else {
            List<Effet> tous = java.util.Arrays.stream(Effet.values()).filter(Effet::actif).toList();
            Effet hasard = Effet.MAUVAIS.actif() && p.getRandom().nextInt(100) < Cle.CUVE_MAUVAIS.val() || tous.isEmpty() ? Effet.MAUVAIS : tous.get(p.getRandom().nextInt(tous.size()));
            l = l.plus(1).avecEffets(List.of(hasard.id()), 1);
            dit = "Trop tard : le mélange a tourné. Son effet sera une surprise…";
        }
        vider();
        ItemStack s = Objet.CUVE_SORTIE.pile(doses);
        s.set(Lot.TYPE.get(), l);
        donner(p, s);
        fini(p, dit);
    }

    private void presse(ServerPlayer p, int note, int nombre, String motif) {
        Lot l = Lot.fusion(contenu);
        vider();
        int max = switch (note) {
            case 3 -> Cle.PASTILLES.val();
            case 2 -> Math.max(1, Cle.PASTILLES.val() * 3 / 4);
            default -> Math.clamp(nombre, 1, Math.max(1, Cle.PASTILLES.val() * 3 / 4));
        };
        ItemStack s = Objet.PRESSE_SORTIE.pile(max);
        s.set(Lot.TYPE.get(), l.plus(Math.max(1, note)).avecMotif(Labo.motif(p, motif)));
        donner(p, s);
        fini(p, max + (max > 1 ? " pastilles" : " pastille") + bilan(note));
    }

    private void alambic(ServerPlayer p, int note) {
        Lot l = Lot.fusion(contenu);
        vider();
        if (note == 0 && !Cle.ALAMBIC_ECLATE.oui()) {
            bruit(SoundEvents.FIRE_EXTINGUISH, 0.8F, 0.8F);
            fini(p, "La distillation est ratée : tout s'est évaporé.");
            return;
        }
        if (note == 0) {
            casse = true;
            ServerLevel sl = (ServerLevel) level;
            Vec3 c = Vec3.atCenterOf(worldPosition);
            sl.sendParticles(ParticleTypes.EXPLOSION, c.x, c.y + 0.3, c.z, 3, 0.3, 0.2, 0.3, 0);
            sl.sendParticles(ParticleTypes.LARGE_SMOKE, c.x, c.y + 0.5, c.z, 40, 0.4, 0.4, 0.4, 0.05);
            bruit(SoundEvents.GENERIC_EXPLODE.value(), 0.7F, 1.4F);
            bruit(SoundEvents.GLASS_BREAK, 1F, 0.8F);
            Nappes.poser(sl, worldPosition, Nappes.FUMEE, Cle.FUMEE.val());
            fini(p, "L'alambic a éclaté ! Sors de la fumée.");
            return;
        }
        int n = note == 3 ? Cle.FIOLES.val() : Math.max(1, Cle.FIOLES.val() / 2);
        ItemStack s = Objet.ALAMBIC_SORTIE.pile(n);
        s.set(Lot.TYPE.get(), l.plus(note));
        donner(p, s);
        fini(p, n + (n > 1 ? " fioles" : note == 1 ? " fiole trouble" : " fiole") + bilan(note));
    }

    private static String bilan(int note) {
        return switch (note) {
            case 3 -> ", geste parfait !";
            case 2 -> ", pas mal.";
            default -> ", de justesse.";
        };
    }

    private void fini(ServerPlayer p, String dit) {
        liberer();
        change();
        dire(p, dit);
    }

    // ---- contenu ----

    private int compte(int de, int n) {
        int c = 0;
        for (int i = de; i < de + n; i++) if (!contenu.get(i).isEmpty()) c++;
        return c;
    }

    private int verser(ServerPlayer p, ItemStack main, int de, int n) {
        return verser(p, main, de, n, n);
    }

    /** Verse jusqu'à {@code max} items de la main dans les places libres ; renvoie combien. */
    private int verser(ServerPlayer p, ItemStack main, int de, int n, int max) {
        int mis = 0;
        for (int i = de; i < de + n && mis < max && !main.isEmpty(); i++) {
            if (!contenu.get(i).isEmpty()) continue;
            contenu.set(i, main.copyWithCount(1));
            if (!p.getAbilities().instabuild) main.shrink(1);
            mis++;
        }
        if (mis > 0) {
            bruit(SoundEvents.SAND_PLACE, 0.6F, 1.4F);
            change();
        }
        return mis;
    }

    private List<ItemStack> vider() {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < CLAIES; i++) {
            if (!contenu.get(i).isEmpty()) out.add(contenu.get(i));
            contenu.set(i, ItemStack.EMPTY);
        }
        return out;
    }

    /** Ce qui tombe quand on casse la machine. */
    List<ItemStack> contenuTombe() {
        List<ItemStack> out = vider();
        if (ventilateur) out.add(aide());
        return out;
    }

    private static void donner(ServerPlayer p, ItemStack s) {
        if (!p.getInventory().add(s) && !s.isEmpty()) p.drop(s, false);
    }

    private void bruit(SoundEvent s, float volume, float pitch) {
        level.playSound(null, worldPosition, s, SoundSource.BLOCKS, volume, pitch);
    }

    private static void dire(ServerPlayer p, String texte) {
        dire(p, Component.literal(texte));
    }

    private static void dire(ServerPlayer p, Component texte) {
        p.displayClientMessage(texte, true);
    }

    private void change() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    // ---- sauvegarde ----

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, contenu, registries);
        tag.putInt("Retournes", retournes);
        tag.putFloat("Avance", avance);
        tag.putInt("Fenetre", fenetre);
        tag.putInt("Attente", attente);
        tag.putBoolean("Ventilateur", ventilateur);
        if (!aide.isEmpty()) tag.put("Aide", aide.save(registries));
        tag.putBoolean("Courant", courant);
        tag.putBoolean("Oublie", oublie);
        tag.putBoolean("Sonne", sonne);
        tag.putLong("Repos", repos);
        tag.putBoolean("Casse", casse);
        tag.putFloat("Tours", tours);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        contenu.clear();
        ContainerHelper.loadAllItems(tag, contenu, registries);
        int avant = retournes;
        retournes = tag.getInt("Retournes");
        if (level != null && level.isClientSide) {
            for (int i = 0; i < CLAIES; i++) if ((retournes & ~avant & 1 << i) != 0) sauts[i] = net.minecraft.Util.getMillis();
        }
        avance = tag.getFloat("Avance");
        fenetre = tag.getInt("Fenetre");
        attente = tag.getInt("Attente");
        ventilateur = tag.getBoolean("Ventilateur");
        aide = ItemStack.parseOptional(registries, tag.getCompound("Aide"));
        courant = tag.getBoolean("Courant");
        oublie = tag.getBoolean("Oublie");
        sonne = tag.getBoolean("Sonne");
        repos = tag.getLong("Repos");
        casse = tag.getBoolean("Casse");
        tours = tag.getFloat("Tours");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
