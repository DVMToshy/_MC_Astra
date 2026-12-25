package fr.pandoramc.plateau;

import java.util.Arrays;
import java.util.UUID;

import fr.pandoramc.carnet.Carnet;
import fr.pandoramc.plateau.Regles.Coup;
import fr.pandoramc.plateau.Regles.Etat;
import fr.pandoramc.plateau.Regles.Jeu;
import fr.pandoramc.plateau.Regles.Position;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * La partie en cours sur un plateau. Elle est gardée avec le bloc : on peut partir et revenir, seules les deux places se libèrent.
 * Le serveur décide de tout ; les clients reçoivent la position et le dernier coup, qu'ils animent.
 */
public class PlateauBlockEntity extends BlockEntity {
    /** Distance au carré à laquelle on quitte la partie. */
    static final double LOIN = 5 * 5;

    /** Durée d'un coup joué : la main arrive, puis la pièce fait chaque pas de son chemin. */
    public static final int MAIN_MS = 220, PAS_MS = 420;

    public static int duree(Coup c) {
        return MAIN_MS + PAS_MS * (c.chemin().length - 1);
    }

    private final Jeu jeu;
    private Position position;
    /** Empreintes des positions depuis la dernière prise ou le dernier pion avancé, pour la triple répétition. */
    private long[] vues;
    private Etat etat = Etat.EN_COURS;
    private int numero;
    private @Nullable Coup dernier;
    /** Les pièces avant le dernier coup, pour l'animer. */
    private byte[] avant;
    /** Joueurs installés, blancs puis noirs (jamais enregistrés avec le monde). */
    private final UUID[] places = new UUID[2];
    private final String[] noms = {"", ""};
    /** Celui qui demande à recommencer, -1 si personne. */
    private int demande = -1;
    /** Ticks avant que la pièce jouée touche le plateau. */
    private int pose;

    /** Côté client : début de l'animation du dernier coup. */
    private long coupAt;
    private boolean recu;

    public PlateauBlockEntity(BlockPos pos, BlockState state) {
        super(Plateaux.TYPE.get(), pos, state);
        jeu = state.getBlock() instanceof PlateauBlock b ? b.jeu : Jeu.ECHECS;
        remettre();
    }

    private void remettre() {
        position = Regles.depart(jeu);
        vues = new long[] {position.empreinte()};
        etat = Etat.EN_COURS;
        numero = 0;
        dernier = null;
        avant = position.cases();
        demande = -1;
    }

    public Jeu jeu() {
        return jeu;
    }

    public Position position() {
        return position;
    }

    public Etat etat() {
        return etat;
    }

    /** Nombre de coups déjà joués. */
    public int numero() {
        return numero;
    }

    public @Nullable Coup dernier() {
        return dernier;
    }

    public byte[] avant() {
        return avant;
    }

    public long coupAt() {
        return coupAt;
    }

    public int demande() {
        return demande;
    }

    /** Nom RP du joueur installé de ce côté, vide si la place est libre. */
    public String nom(int cote) {
        return noms[cote];
    }

    public boolean occupee(int cote) {
        return places[cote] != null;
    }

    public @Nullable UUID joueur(int cote) {
        return places[cote];
    }

    /** 0 = blancs, 1 = noirs, -1 = il regarde. */
    public int cote(Player p) {
        return p.getUUID().equals(places[0]) ? 0 : p.getUUID().equals(places[1]) ? 1 : -1;
    }

    // ---- serveur ----

    private void change() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    private void son(SoundEvent son, float volume, float ton) {
        level.playSound(null, worldPosition, son, SoundSource.BLOCKS, volume, ton);
    }

    /** Prend la place de ce côté si elle est libre ; sinon le joueur regarde. */
    void installer(ServerPlayer p, int cote) {
        verifier();
        if (places[cote] != null) return;
        int ancienne = cote(p);
        if (ancienne >= 0) liberer(ancienne);
        places[cote] = p.getUUID();
        noms[cote] = Carnet.rpName(p);
        son(SoundEvents.WOOD_HIT, 0.4F, 1.3F);
        change();
    }

    private void liberer(int cote) {
        places[cote] = null;
        noms[cote] = "";
        demande = -1;
    }

    void quitter(ServerPlayer p) {
        int c = cote(p);
        if (c < 0) return;
        liberer(c);
        change();
    }

    void tick() {
        if (pose > 0 && --pose == 0) son(SoundEvents.WOOD_PLACE, 0.5F, dernier != null && dernier.pris().length > 0 ? 1.4F : 1.7F);
        if (level.getGameTime() % 10 == 0 && verifier()) change();
    }

    /** Libère la place de ceux qui sont partis, morts ou déconnectés. */
    private boolean verifier() {
        boolean parti = false;
        for (int c = 0; c < 2; c++) {
            if (places[c] == null) continue;
            Player p = level.getPlayerByUUID(places[c]);
            if (p != null && p.isAlive() && !p.isSpectator() && p.distanceToSqr(worldPosition.getCenter()) <= LOIN) continue;
            liberer(c);
            parti = true;
        }
        return parti;
    }

    void jouer(ServerPlayer p, int[] chemin, int promo) {
        int c = cote(p);
        if (c < 0 || !occupee(1 - c) || etat.fini() || position.noirs() != (c == 1)) return;
        Coup coup = Regles.coups(jeu, position).stream().filter(k -> k.meme(chemin, promo)).findFirst().orElse(null);
        if (coup == null) return;
        avant = position.cases();
        position = Regles.jouer(jeu, position, coup);
        vues = position.calme() == 0 ? new long[1] : Arrays.copyOf(vues, vues.length + 1);
        vues[vues.length - 1] = position.empreinte();
        etat = Regles.etat(jeu, position, vues);
        dernier = coup;
        numero++;
        pose = duree(coup) / 50;
        demande = -1;
        change();
    }

    /** Tout de suite si la partie est finie ou si le joueur est seul ; sinon il faut l'accord de l'autre. */
    void recommencer(ServerPlayer p) {
        int c = cote(p);
        if (c < 0 || numero == 0) return;
        if (!etat.fini() && occupee(1 - c) && demande != 1 - c) {
            if (demande == c) return;
            demande = c;
        } else {
            remettre();
            son(SoundEvents.WOOD_PLACE, 0.6F, 1.2F);
        }
        change();
    }

    void refuser(ServerPlayer p) {
        if (cote(p) < 0 || demande < 0) return;
        demande = -1;
        change();
    }

    // ---- enregistrement et envoi ----

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ecrire(tag);
        tag.putLongArray("Vues", vues);
    }

    private void ecrire(CompoundTag tag) {
        tag.putByteArray("Cases", position.cases().clone());
        tag.putBoolean("Noirs", position.noirs());
        tag.putInt("Droits", position.droits());
        tag.putInt("Passant", position.passant());
        tag.putInt("Calme", position.calme());
        tag.putInt("Numero", numero);
        tag.putInt("Etat", etat.ordinal());
        if (dernier == null) return;
        tag.putByteArray("Avant", avant.clone());
        tag.putIntArray("Chemin", dernier.chemin());
        tag.putIntArray("Pris", dernier.pris());
        tag.putInt("Promo", dernier.promo());
        tag.putIntArray("Tour", dernier.tour());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        int vieux = numero;
        remettre();
        byte[] cases = tag.getByteArray("Cases");
        if (cases.length == jeu.taille * jeu.taille) {
            position = new Position(cases, tag.getBoolean("Noirs"), tag.getInt("Droits"), tag.getInt("Passant"), tag.getInt("Calme"));
            numero = tag.getInt("Numero");
            etat = Etat.values()[Math.clamp(tag.getInt("Etat"), 0, Etat.values().length - 1)];
            long[] v = tag.getLongArray("Vues");
            vues = v.length > 0 ? v : new long[] {position.empreinte()};
            byte[] a = tag.getByteArray("Avant");
            int[] chemin = tag.getIntArray("Chemin");
            if (a.length == cases.length && chemin.length > 1) {
                avant = a;
                dernier = new Coup(chemin, tag.getIntArray("Pris"), tag.getInt("Promo"), tag.getIntArray("Tour"));
            }
        }
        if (!tag.contains("Places")) return;
        for (int c = 0; c < 2; c++) {
            String k = "Joueur" + c;
            places[c] = tag.hasUUID(k) ? tag.getUUID(k) : null;
            noms[c] = tag.getString("Nom" + c);
        }
        demande = tag.getInt("Demande");
        // un coup vient d'être joué sous nos yeux
        if (recu && numero == vieux + 1) {
            coupAt = Util.getMillis();
            Plateaux.surCoup.accept(this);
        }
        recu = true;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        ecrire(tag);
        tag.putBoolean("Places", true);
        for (int c = 0; c < 2; c++) {
            if (places[c] != null) tag.putUUID("Joueur" + c, places[c]);
            tag.putString("Nom" + c, noms[c]);
        }
        tag.putInt("Demande", demande);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
