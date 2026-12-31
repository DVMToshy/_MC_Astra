package fr.pandoramc.casino;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import fr.pandoramc.carnet.Carnet;
import fr.pandoramc.casino.Casino.Action;
import fr.pandoramc.casino.Partie.Etape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Une table de casino : ses réglages, sa caisse, ceux qui l'entourent, son croupier et la partie en cours. Tout est gardé avec le bloc,
 * sauf les gens autour. Le serveur décide de tout ; les clients reçoivent l'état et les derniers gestes, qu'ils animent.
 */
public class CasinoBlockEntity extends BlockEntity {
    /** Distance au centre de la table à laquelle on la quitte. */
    static final double LOIN = 6;
    /** Croupier parti, croupier qui ne fait plus rien (ticks) : la table finit la partie seule. */
    private static final int PARTI = 200, INACTIF = 900;
    private static final int CADENCE = 14;

    public static final int JETONS = 0, CARTE = 1, DES = 2, MAIN = 3;

    /** Quelque chose qui bouge sur la table : des jetons, une carte, les dés, ou seulement une main. {@code cle} : ce que cela devient à l'arrivée. */
    public record Evenement(int id, int type, String cle, int valeur, float u0, float v0, float u1, float v1, @Nullable UUID acteur, long quand) {}

    public final Jeu jeu;
    public final Reglages regles;
    private @Nullable Reglages prochains;
    public Partie partie;
    public long caisse;
    long mises, payes;
    int parties;
    @Nullable UUID serrure;

    /** Joueurs penchés sur la table et leur nom. */
    public final Map<UUID, String> presents = new LinkedHashMap<>();
    public @Nullable UUID croupier;
    public String nomCroupier = "";
    public @Nullable Etape etape;
    private long acteAt, seulAt;
    private boolean seul;

    private final List<Evenement> evenements = new ArrayList<>();
    private int dernier;
    private boolean recu;

    public CasinoBlockEntity(BlockPos pos, BlockState state) {
        super(Casino.TYPE.get(), pos, state);
        jeu = state.getBlock() instanceof CasinoBlock b ? b.jeu : Jeu.ROULETTE;
        regles = new Reglages(jeu);
        partie = Partie.de(this);
    }

    public String nom() {
        return regles.nom.isEmpty() ? jeu.nom : regles.nom;
    }

    // ---- géométrie : u de gauche à droite et v de l'avant vers l'arrière, vus par les joueurs, en pixels ----

    public Vec3 monde(double u, double v, double y) {
        double x = (jeu.fiche.largeur - 16 - u - 8) / 16, z = (v - 8) / 16;
        Direction f = getBlockState().getValue(CasinoBlock.FACING);
        Vec3 d = switch (f) {
            case EAST -> new Vec3(-z, 0, x);
            case SOUTH -> new Vec3(-x, 0, -z);
            case WEST -> new Vec3(z, 0, -x);
            default -> new Vec3(x, 0, z);
        };
        return d.add(worldPosition.getX() + 0.5, worldPosition.getY() + y / 16, worldPosition.getZ() + 0.5);
    }

    public float[] table(Vec3 p) {
        double a = p.x - worldPosition.getX() - 0.5, b = p.z - worldPosition.getZ() - 0.5, x, z;
        switch (getBlockState().getValue(CasinoBlock.FACING)) {
            case EAST -> {
                x = b;
                z = -a;
            }
            case SOUTH -> {
                x = -a;
                z = -b;
            }
            case WEST -> {
                x = -b;
                z = a;
            }
            default -> {
                x = a;
                z = b;
            }
        }
        return new float[] {(float) (jeu.fiche.largeur - 16 - x * 16 - 8), (float) (z * 16 + 8)};
    }

    public Vec3 centre() {
        return monde(jeu.fiche.largeur / 2.0, jeu.fiche.profondeur / 2.0, jeu.fiche.dessus);
    }

    /** Le bord de la table devant ce joueur : ses jetons en partent et y reviennent. */
    float[] bord(@Nullable Player p) {
        if (p == null || p.position().distanceTo(centre()) > LOIN + 2) return new float[] {jeu.fiche.largeur / 2F, 1};
        float[] q = table(p.position());
        q[0] = Math.clamp(q[0], 2, jeu.fiche.largeur - 2);
        q[1] = Math.clamp(q[1], 2, jeu.fiche.profondeur - 2);
        return q;
    }

    float[] bord(@Nullable UUID j) {
        return bord(j == null ? null : level.getPlayerByUUID(j));
    }

    /** Là où vont les jetons perdus. */
    float[] maison() {
        return new float[] {jeu.fiche.largeur * 0.6F, jeu.fiche.profondeur - 3};
    }

    // ---- outils des parties (serveur) ----

    void change() {
        setChanged();
        etape = partie.etape();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    void son(SoundEvent s, float volume, float ton) {
        Vec3 c = centre();
        level.playSound(null, c.x, c.y, c.z, s, SoundSource.BLOCKS, volume, ton);
    }

    private void evenement(int type, String cle, int valeur, float[] de, float[] vers, @Nullable UUID acteur) {
        long now = level.getGameTime();
        evenements.removeIf(e -> now - e.quand > 40);
        evenements.add(new Evenement(++dernier, type, cle, valeur, de[0], de[1], vers[0], vers[1], acteur, now));
    }

    void jetons(String cle, int montant, float[] de, float[] vers, @Nullable UUID acteur) {
        if (montant <= 0) return;
        evenement(JETONS, cle, montant, de, vers, acteur);
        son(Casino.SON_JETON.get(), 0.6F, 0.9F + level.random.nextFloat() * 0.25F);
    }

    void carte(String cle, int carte, float[] de, float[] vers, @Nullable UUID acteur) {
        evenement(CARTE, cle, carte, de, vers, acteur);
        son(Casino.SON_CARTE.get(), 0.7F, 0.9F + level.random.nextFloat() * 0.2F);
    }

    void main(UUID acteur, float[] vers) {
        evenement(MAIN, "", 0, bord(acteur), vers, acteur);
    }

    void lancerDes(@Nullable UUID acteur) {
        evenement(DES, "", 0, jeu.fiche.point("lanceur"), jeu.fiche.point("des", 0), acteur);
    }

    /** Message pour un joueur ; renvoie toujours faux, pour l'écrire en une ligne. */
    boolean avis(@Nullable ServerPlayer p, String texte) {
        if (p != null) Casino.avis(p, texte);
        return false;
    }

    void payer(@Nullable UUID j, int montant) {
        if (j != null && montant > 0) Jetons.payer(level.getServer(), j, montant);
    }

    void stat(int mise, int paye) {
        mises += mise;
        payes += paye;
    }

    /** Le croupier reçoit sa part de ce que la maison vient de gagner. */
    void part(int profit) {
        int n = profit * regles.get("part_croupier") / 100;
        if (n <= 0 || croupier == null || seul) return;
        caisse -= n;
        jetons("", n, jeu.fiche.point("rack"), bord(croupier), null);
        payer(croupier, n);
        avis(croupierPresent(), "Ta part : " + Jetons.texte(n));
    }

    void privee(@Nullable UUID j, int numero, List<Integer> cartes) {
        if (j != null && level.getPlayerByUUID(j) instanceof ServerPlayer p && cartes.size() == 2) Casino.privee(p, worldPosition, numero, cartes.get(0), cartes.get(1));
    }

    @Nullable ServerPlayer croupierPresent() {
        return croupier != null && level.getPlayerByUUID(croupier) instanceof ServerPlayer p ? p : null;
    }

    // ---- autour de la table ----

    /** Un joueur se penche sur la table ; derrière une table à croupier, il prend le poste s'il est libre. */
    void approcher(ServerPlayer p) {
        presents.put(p.getUUID(), Carnet.rpName(p));
        boolean derriere = table(p.position())[1] > jeu.fiche.profondeur;
        if (jeu.croupier && derriere && !p.getUUID().equals(croupier)) {
            if (croupier != null) avis(p, nomCroupier + " tient déjà la table");
            else if (partie.joue(p.getUUID())) avis(p, "Tu joues à cette table : tu ne peux pas être aussi croupier");
            else if (regles.oui("croupier_cle") && !aLaCle(p)) avis(p, "Il faut la clé de cette table pour être croupier");
            else {
                croupier = p.getUUID();
                nomCroupier = presents.get(croupier);
                acteAt = level.getGameTime();
                seul = false;
            }
        }
        if (partie instanceof Poker k) {
            int i = k.siege(p.getUUID());
            if (i >= 0) privee(p.getUUID(), k.numero, k.sieges[i].cartes);
        }
        change();
    }

    void quitter(UUID j) {
        if (presents.remove(j) == null) return;
        if (j.equals(croupier)) {
            croupier = null;
            nomCroupier = "";
            seulAt = level.getGameTime() + PARTI;
        }
        partie.partir(j);
        change();
    }

    void tick() {
        long now = level.getGameTime();
        if (now % 10 == 0) for (UUID j : List.copyOf(presents.keySet())) {
            Player p = level.getPlayerByUUID(j);
            if (p == null || !p.isAlive() || p.isSpectator() || p.position().distanceTo(centre()) > LOIN) quitter(j);
        }
        partie.tick();
        if (prochains != null && partie.libre()) {
            regles.lire(prochains.ecrire());
            prochains = null;
            change();
        }
        if (!jeu.croupier) return;
        if (partie.libre()) {
            seul = false;
            acteAt = now;
            return;
        }
        Etape e = partie.etape();
        if (e == null || !e.actif()) {
            acteAt = now;
            return;
        }
        if (!seul && (croupier == null ? now >= seulAt : now - acteAt > INACTIF)) seul = true;
        if (seul && now % CADENCE == 0) partie.faire(0, true);
    }

    void geste(ServerPlayer p, Action a, String cible, int montant) {
        UUID j = p.getUUID();
        if (a == Action.QUITTER) {
            quitter(j);
            return;
        }
        if (!presents.containsKey(j)) return;
        switch (a) {
            case CROUPIER -> {
                if (!j.equals(croupier)) return;
                acteAt = level.getGameTime();
                seul = false;
                Etape e = partie.etape();
                if (e != null && e.actif() && e.bouton().isEmpty()) main(j, new float[] {e.u(), e.v()});
                partie.faire(montant, false);
            }
            case POURBOIRE -> {
                ServerPlayer c = croupierPresent();
                if (c == null || c == p || montant <= 0 || montant > 10000) return;
                if (!Jetons.prendre(p, montant)) {
                    avis(p, "Tu n'as pas assez de jetons");
                    return;
                }
                jetons("", montant, bord(p), jeu.fiche.point("rack"), j);
                Jetons.donner(c, montant);
                avis(c, presents.get(j) + " te laisse " + Jetons.texte(montant) + " de pourboire");
                avis(p, "Pourboire donné");
                change();
            }
            default -> partie.geste(p, a, cible, montant);
        }
    }

    // ---- clé et réglages ----

    boolean ouvreAvec(ServerPlayer p, net.minecraft.world.item.ItemStack cle) {
        return serrure == null || Casino.admin(p) || serrure.equals(Casino.idCle(cle));
    }

    private boolean aLaCle(ServerPlayer p) {
        if (Casino.admin(p)) return true;
        for (var s : p.getInventory().items) if (Casino.estCle(s) && ouvreAvec(p, s)) return true;
        return Casino.estCle(p.getOffhandItem()) && ouvreAvec(p, p.getOffhandItem());
    }

    CompoundTag pourReglages(ServerPlayer p) {
        CompoundTag t = new CompoundTag();
        t.put("regles", (prochains != null ? prochains : regles).ecrire());
        t.putLong("caisse", caisse);
        t.putLong("mises", mises);
        t.putLong("payes", payes);
        t.putInt("parties", parties);
        t.putBoolean("admin", Casino.admin(p));
        t.putBoolean("verrou", serrure != null);
        t.putInt("jetons", Jetons.total(p));
        return t;
    }

    void regler(ServerPlayer p, CompoundTag t) {
        Reglages n = new Reglages(jeu).lire(t);
        if (!Casino.admin(p)) n.set("banque", regles.get("banque"));
        // ce qui ne change pas les règles s'applique tout de suite, le reste après la partie en cours
        if (partie.libre()) {
            regles.lire(n.ecrire());
            prochains = null;
        } else {
            for (Reglages.Reglage r : Reglages.liste(jeu)) if (!r.regle()) regles.set(r.id(), n.get(r.id()));
            regles.nom = n.nom;
            prochains = n;
            avis(p, "Enregistré : les règles changeront après la partie en cours");
        }
        if (!regles.oui("ouverte") && partie instanceof PartieMises m && m.phase == PartieMises.MISES) for (UUID j : List.copyOf(m.mises.keySet())) m.partir(j);
        change();
    }

    void caisse(ServerPlayer p, int montant) {
        if (montant > 0 && Jetons.prendre(p, montant)) caisse += montant;
        else if (montant > 0) avis(p, "Tu n'as pas assez de jetons");
        else if (montant < 0) {
            int n = (int) Math.min(Math.min(-(long) montant, 1_000_000), Math.max(0, caisse));
            if (n == 0) avis(p, "La caisse est vide");
            caisse -= n;
            Jetons.donner(p, n);
        }
        change();
    }

    // ---- fin de vie ----

    /** La table est cassée : mises et tapis rendus, caisse par terre. */
    void casser() {
        partie.rembourser();
        int[] n = Jetons.decouper((int) Math.clamp(caisse, 0, 1_000_000));
        Vec3 c = centre();
        for (int i = 0; i < n.length; i++) while (n[i] > 0) {
            int k = Math.min(64, n[i]);
            n[i] -= k;
            net.minecraft.world.level.block.Block.popResource(level, BlockPos.containing(c), new net.minecraft.world.item.ItemStack(Jetons.item(i), k));
        }
        caisse = 0;
    }

    // ---- enregistrement et envoi ----

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ecrire(tag, true);
        if (prochains != null) tag.put("Prochains", prochains.ecrire());
        tag.putLong("Mises", mises);
        tag.putLong("Payes", payes);
        tag.putInt("Parties", parties);
        if (serrure != null) tag.putUUID("Serrure", serrure);
    }

    private void ecrire(CompoundTag tag, boolean tout) {
        tag.put("Regles", regles.ecrire());
        tag.putLong("Caisse", caisse);
        CompoundTag p = new CompoundTag();
        p.putInt("phase", partie.phase);
        p.putLong("fin", partie.fin);
        p.putString("annonce", partie.annonce);
        partie.ecrire(p, tout);
        tag.put("Partie", p);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        regles.lire(tag.getCompound("Regles"));
        prochains = tag.contains("Prochains") ? new Reglages(jeu).lire(tag.getCompound("Prochains")) : null;
        caisse = tag.getLong("Caisse");
        mises = tag.getLong("Mises");
        payes = tag.getLong("Payes");
        parties = tag.getInt("Parties");
        serrure = tag.hasUUID("Serrure") ? tag.getUUID("Serrure") : null;
        if (tag.contains("Partie")) {
            CompoundTag p = tag.getCompound("Partie");
            partie.phase = p.getInt("phase");
            partie.fin = p.getLong("fin");
            partie.annonce = p.getString("annonce");
            partie.lire(p);
        }
        if (tag.contains("Presents")) lirePublic(tag);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        ecrire(tag, false);
        CompoundTag l = new CompoundTag();
        presents.forEach((j, n) -> l.putString(j.toString(), n));
        tag.put("Presents", l);
        if (croupier != null) tag.putUUID("Croupier", croupier);
        tag.putString("NomCroupier", nomCroupier);
        if (etape != null) {
            CompoundTag e = new CompoundTag();
            e.putString("texte", etape.texte());
            e.putString("bouton", etape.bouton());
            e.putFloat("u", etape.u());
            e.putFloat("v", etape.v());
            e.putInt("montant", etape.montant());
            e.putBoolean("actif", etape.actif());
            tag.put("Etape", e);
        }
        long now = level == null ? 0 : level.getGameTime();
        ListTag ev = new ListTag();
        for (Evenement x : evenements) {
            if (now - x.quand > 40) continue;
            CompoundTag e = new CompoundTag();
            e.putInt("id", x.id);
            e.putInt("t", x.type);
            e.putString("c", x.cle);
            e.putInt("n", x.valeur);
            e.putFloat("a", x.u0);
            e.putFloat("b", x.v0);
            e.putFloat("d", x.u1);
            e.putFloat("e", x.v1);
            e.putLong("q", x.quand);
            if (x.acteur != null) e.putUUID("j", x.acteur);
            ev.add(e);
        }
        tag.put("Gestes", ev);
        tag.putInt("Dernier", dernier);
        return tag;
    }

    private void lirePublic(CompoundTag tag) {
        presents.clear();
        CompoundTag l = tag.getCompound("Presents");
        for (String j : l.getAllKeys()) presents.put(UUID.fromString(j), l.getString(j));
        croupier = tag.hasUUID("Croupier") ? tag.getUUID("Croupier") : null;
        nomCroupier = tag.getString("NomCroupier");
        CompoundTag e = tag.getCompound("Etape");
        etape = tag.contains("Etape") ? new Etape(e.getString("texte"), e.getString("bouton"), e.getFloat("u"), e.getFloat("v"), e.getInt("montant"), e.getBoolean("actif")) : null;
        for (Tag k : tag.getList("Gestes", Tag.TAG_COMPOUND)) {
            CompoundTag x = (CompoundTag) k;
            if (!recu || x.getInt("id") <= dernier) continue;
            Casino.surGeste.accept(this, new Evenement(x.getInt("id"), x.getInt("t"), x.getString("c"), x.getInt("n"), x.getFloat("a"), x.getFloat("b"),
                    x.getFloat("d"), x.getFloat("e"), x.hasUUID("j") ? x.getUUID("j") : null, x.getLong("q")));
        }
        dernier = tag.getInt("Dernier");
        recu = true;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
