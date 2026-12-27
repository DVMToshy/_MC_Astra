package fr.pandoramc.agriculture;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.eau.Eau;
import fr.pandoramc.eau.EauBlockEntity;
import fr.pandoramc.generateur.Bases;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Une lampe ou un arrosage : une fois par seconde, il vérifie le courant et l'eau, puis sert les bacs à sa portée. */
public class MaterielBlockEntity extends BlockEntity implements Reservoir {
    private boolean marche = true, grille, courant;
    /** Blocs de bac servis en ce moment. */
    private int servis;
    /** Réserve, en % de bac : 100 remplit un bac vide. */
    private float eau;
    /** Part d'eau non filtrée, 0 à 1. */
    private float sale;
    /** Rampe ou asperseur sans cuve en marche à portée. */
    private boolean sansCuve;

    /** La cuve d'où vient l'eau. */
    @Nullable
    private BlockPos source;
    private int porteur = -1;
    /** Ce qui est au bout des tuyaux, et quand on l'a cherché. */
    private TuyauBlock.Reseau reseau = new TuyauBlock.Reseau(List.of(), List.of(), List.of());
    /** Cuve : tuyaux qui fuient, et secondes de pompage avant la prochaine fuite (-1 : à tirer). */
    private int fuites, prochaine = -1;
    /** Cuve : récupérateurs et traitements collés à elle ou au bout de ses tuyaux. */
    private List<BlockPos> voisins = List.of();
    private int vuVersion = -1;
    private long vuHeure;

    public MaterielBlockEntity(BlockPos pos, BlockState state) {
        super(Agriculture.MATERIEL.get(), pos, state);
    }

    public Materiel materiel() {
        return ((MaterielBlock) getBlockState().getBlock()).materiel();
    }

    public boolean marche() {
        return marche;
    }

    public boolean grille() {
        return grille;
    }

    public boolean courant() {
        return courant;
    }

    @Nullable
    public BlockPos source() {
        return source;
    }

    /** Robinet : le numéro du joueur qui tient son tuyau, ou -1. */
    public int porteur() {
        return porteur;
    }

    void porteur(int joueur) {
        porteur = joueur;
        change();
    }

    /** Note ce qui est branché, même à l'arrêt. */
    private void brancher(ServerLevel level, Materiel m) {
        Reservoir c = m.reserve > 0 ? null : cuve(level);
        source = c == null ? null : c.getBlockPos();
    }

    /**
     * Ce qui alimente cette machine par les tuyaux : la cuve à pompe la plus proche en marche, sinon un traitement ou une cuve
     * de pluie qui a de l'eau (l'eau potable d'abord), sinon le premier trouvé ; null si rien n'est branché.
     */
    @Nullable
    private Reservoir cuve(ServerLevel level) {
        chercher(level);
        Reservoir premiere = null, eau = null;
        for (BlockPos p : reseau.cuves()) {
            if (!level.isLoaded(p) || !(level.getBlockEntity(p) instanceof MaterielBlockEntity c) || c.materiel() != Materiel.CUVE_A_POMPE) continue;
            if (c.pompe()) return c;
            if (premiere == null) premiere = c;
        }
        for (EauBlockEntity e : EauBlockEntity.machines(level, reseau.eaux())) {
            if (premiere == null) premiere = e;
            if (e.pompe() && (eau == null || eau.sale() && !e.sale())) eau = e;
        }
        return eau != null ? eau : premiere;
    }

    private void chercher(ServerLevel level) {
        long h = level.getGameTime();
        if (vuVersion != TuyauBlock.version() || Math.abs(h - vuHeure) >= 200) {
            reseau = TuyauBlock.reseau(level, worldPosition, Materiel.CUVE_A_POMPE.v("longueur"));
            fuites = (int) reseau.tuyaux().stream().filter(p -> TuyauBlock.fuit(level.getBlockState(p))).count();
            voisins = EauBlockEntity.autour(level, worldPosition, reseau.eaux());
            vuVersion = TuyauBlock.version();
            vuHeure = h;
        }
    }

    /** Cuve, une fois par seconde : l'eau s'échappe des tuyaux qui fuient, et un autre se desserre de temps en temps sous la pression. */
    private void fuir(ServerLevel level) {
        chercher(level);
        if (!pompe() || !AgriReglages.oui("actif")) return;
        eau = Math.max(0, eau - fuites * AgriReglages.v("arrosage", TuyauBlock.FICHE, "perte") / 60F);
        int toutes = AgriReglages.v("arrosage", TuyauBlock.FICHE, "fuite") * 60;
        if (toutes == 0 || reseau.tuyaux().isEmpty()) return;
        // Un peu avant ou un peu après le temps réglé ; un réglage raccourci compte tout de suite.
        if (prochaine < 0 || prochaine > toutes * 5 / 4) prochaine = Math.round(toutes * (0.75F + level.random.nextFloat() * 0.5F));
        if (prochaine > 0) prochaine--;
        if (prochaine > 0 || fuites >= AgriReglages.v("arrosage", TuyauBlock.FICHE, "max")) return;
        List<BlockPos> sains = reseau.tuyaux().stream().filter(p -> level.isLoaded(p) && !TuyauBlock.fuit(level.getBlockState(p))).toList();
        if (sains.isEmpty()) return;
        prochaine = -1;
        TuyauBlock.fuite(level, sains.get(level.random.nextInt(sains.size())), true);
    }

    public int fuites() {
        return fuites;
    }

    public int servis() {
        return servis;
    }

    /** Réserve en % de bac ; 0 : pas de réserve. */
    int capacite() {
        return materiel().reserve > 0 ? materiel().v("reserve") * 100 : 0;
    }

    /** Remplissage de la réserve, 0 à 1 ; -1 sans réserve. */
    public float niveau() {
        return capacite() == 0 ? -1 : Math.min(1, eau / capacite());
    }

    @Override
    public float eau() {
        return eau;
    }

    @Override
    public float salete() {
        return sale;
    }

    @Override
    public void retirer(float quantite) {
        eau = Math.max(0, eau - quantite);
        setChanged();
    }

    public boolean sansCuve() {
        return sansCuve;
    }

    /** Cuve qui peut envoyer de l'eau. */
    @Override
    public boolean pompe() {
        return marche && courant && eau > 0 && materiel().v("actif") > 0;
    }

    /** Robinet : remplit l'arrosoir avec l'eau de la cuve. */
    void robinet(ServerPlayer p, ItemStack arrosoir) {
        Reservoir c = cuve(p.serverLevel());
        String refus = refus(c);
        float a = ArrosoirItem.eau(arrosoir), bacs = AgriReglages.g("arrosoir");
        if (refus == null && a >= 99.5F) refus = "L’arrosoir est déjà plein";
        if (refus != null) {
            p.displayClientMessage(Component.literal(refus), true);
            return;
        }
        float pris = Math.min(c.eau(), (100 - a) * bacs);
        ArrosoirItem.remplir(arrosoir, a + pris / bacs, c.sale() || ArrosoirItem.sale(arrosoir) && a > 0);
        c.retirer(pris);
        Gestes.geste(p, Gestes.Type.REMPLIR);
        level.playSound(null, worldPosition, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 0.8F, 1.1F);
        p.displayClientMessage(Component.literal(c.sale() ? "Arrosoir rempli, eau non filtrée" : "Arrosoir rempli, eau propre"), true);
    }

    /** Robinet : remplit une bouteille vide avec l'eau de la cuve. */
    void bouteille(ServerPlayer p, ItemStack vide) {
        Reservoir c = cuve(p.serverLevel());
        String refus = refus(c);
        if (refus == null && c.eau() < LITRE) refus = "La cuve est vide";
        if (refus != null) {
            p.displayClientMessage(Component.literal(refus), true);
            return;
        }
        Eau.remplir(p, vide, c.sale());
        c.retirer(LITRE);
        Gestes.geste(p, Gestes.Type.REMPLIR);
        level.playSound(null, worldPosition, SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 0.8F, 1.1F);
        p.displayClientMessage(Component.literal(c.sale() ? "Bouteille remplie, eau non potable" : "Bouteille d’eau potable"), true);
    }

    /** Pourquoi rien ne coule au robinet, ou null. */
    @Nullable
    String refus(@Nullable Reservoir c) {
        if (!AgriReglages.oui("actif") || materiel().v("actif") == 0) return "Ce robinet ne marche pas pour l’instant";
        return c == null ? "Relie le robinet à une cuve avec des tuyaux" : c.eau() <= 0 ? "La cuve est vide" : !c.pompe() ? "La pompe de la cuve est à l’arrêt" : null;
    }

    @Nullable
    Reservoir cuve() {
        return cuve((ServerLevel) level);
    }

    private void verser(float quantite, float salete) {
        float q = Math.min(quantite, capacite() - eau);
        if (q <= 0) return;
        sale = Math.clamp((sale * eau + salete * q) / (eau + q), 0F, 1F);
        eau += q;
    }

    /** Seau d'eau ou arrosoir plein : remplit la réserve. Arrosoir presque vide : se remplit à la réserve. */
    void remplir(Player player, InteractionHand hand, ItemStack stack) {
        String dit;
        if (stack.getItem() instanceof ArrosoirItem) {
            float a = ArrosoirItem.eau(stack), bacs = AgriReglages.g("arrosoir");   // un arrosoir plein remplit autant de bacs
            if (a < 50 && eau > 0) {
                float pris = Math.min(eau, (100 - a) * bacs);
                ArrosoirItem.remplir(stack, a + pris / bacs, sale() || ArrosoirItem.sale(stack));
                eau -= pris;
                dit = "Arrosoir rempli";
            } else if (a <= 0) {
                dit = "La réserve est vide";
            } else {
                float verse = Math.min(a * bacs, capacite() - eau);
                verser(verse, ArrosoirItem.sale(stack) ? 1 : 0);
                if (!player.hasInfiniteMaterials()) ArrosoirItem.remplir(stack, a - verse / bacs, ArrosoirItem.sale(stack));
                dit = "Réserve : " + Math.round(niveau() * 100) + " %";
            }
        } else {
            if (eau >= capacite()) {
                player.displayClientMessage(Component.literal("La réserve est pleine"), true);
                return;
            }
            verser(400, 1);
            player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(Items.BUCKET)));
            dit = "Réserve : " + Math.round(niveau() * 100) + " %";
        }
        if (player instanceof ServerPlayer p) Gestes.geste(p, Gestes.Type.REMPLIR);
        level.playSound(null, worldPosition, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.7F, 1.1F);
        player.displayClientMessage(Component.literal(dit), true);
        change();
    }

    private void change() {
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        TuyauBlock.change();
    }

    @Override
    public void setRemoved() {
        TuyauBlock.change();
        super.setRemoved();
    }

    /** Allume ou éteint ; renvoie ce qui empêche de marcher, s'il y a lieu. */
    @Nullable
    String basculer() {
        marche = !marche;
        vivre((ServerLevel) level);
        return !marche ? null : grille ? "L’ampoule a grillé : il faut une ampoule neuve" : !courant ? Bases.noPower((ServerLevel) level, worldPosition) : null;
    }

    void reparer() {
        grille = false;
        marche = true;
        vivre((ServerLevel) level);
    }

    static void serverTick(Level level, BlockPos pos, BlockState state, MaterielBlockEntity be) {
        if ((level.getGameTime() + pos.asLong()) % 20 == 0) be.vivre((ServerLevel) level);
    }

    private void vivre(ServerLevel level) {
        Materiel m = materiel();
        int conso = m.v("conso");
        boolean solaire = m == Materiel.REFLECTEUR_SOLAIRE;
        courant = solaire ? level.isDay() && !level.isRaining() && level.canSeeSky(worldPosition.above()) : conso == 0 || Bases.powered(level, worldPosition);
        boolean on = AgriReglages.oui("actif") && m.v("actif") > 0 && marche && !grille && courant;
        if (on && level.random.nextFloat() < m.v("grille") / 100F / 3600) {
            grille = true;
            on = false;
            level.playSound(null, worldPosition, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.6F, 1.6F);
        }
        int avant = etat();
        servis = 0;
        sansCuve = false;
        if (m == Materiel.CUVE_A_POMPE) {
            recueillir(level);
            fuir(level);
        }
        if (m.genre == Materiel.Genre.ARROSAGE) brancher(level, m);
        if (on && m.genre == Materiel.Genre.ARROSAGE) on = arroser(level, m);
        else if (on) {
            if (conso > 0) Courant.marque(level, worldPosition, m.nom, conso);
            servis = eclairer(level, m);
        }
        setChanged();
        BlockState s = getBlockState();
        boolean allume = on && !solaire;
        if (s.getValue(MaterielBlock.LIT) != allume) level.setBlock(worldPosition, s.setValue(MaterielBlock.LIT, allume), Block.UPDATE_ALL);
        else if (avant != etat()) level.sendBlockUpdated(worldPosition, s, s, Block.UPDATE_CLIENTS);
    }

    /** Ce qui se voit sur la fiche. */
    private int etat() {
        return fuites * 7919 + Objects.hashCode(source) * 7 + ((servis * 101 + Math.round(niveau() * 50)) * 2 + (courant ? 1 : 0)) * 4 + (sansCuve ? 2 : 0) + (sale() ? 1 : 0);
    }

    /**
     * Cuve : la pluie la remplit à ciel ouvert. Les traitements voisins lui donnent leur eau potable et nettoient la sienne ;
     * sans traitement, elle prend l'eau des récupérateurs telle quelle.
     */
    private void recueillir(ServerLevel level) {
        chercher(level);
        if (level.isRaining() && level.canSeeSky(worldPosition.above(2))) verser(5, 1);
        List<EauBlockEntity> l = EauBlockEntity.machines(level, voisins);
        boolean traite = l.stream().anyMatch(e -> e.machine().traite());
        for (EauBlockEntity e : l) {
            if (e.machine().traite() != traite) continue;
            verser(e.prendre(traite, Math.min(2, (capacite() - eau) / LITRE)) * LITRE, traite ? 0 : 1);
            if (traite && sale > 0 && eau > 0) sale = Math.max(0, sale - e.nettoyer(sale * eau / LITRE) * LITRE / eau);
        }
    }

    /** Verse dans les bacs à portée jusqu'au niveau réglé ; faux s'il n'y a pas d'eau. */
    private boolean arroser(ServerLevel level, Materiel m) {
        int conso = m.v("conso");
        Reservoir source = m.reserve > 0 ? this : cuve(level);
        sansCuve = source == null || source != this && !source.pompe();
        if (sansCuve || source.eau() <= 0) return false;
        if (conso > 0) Courant.marque(level, worldPosition, m.nom, conso);
        if (m == Materiel.CUVE_A_POMPE || m == Materiel.ROBINET_D_ARROSAGE) return true;
        int max = m.v("bacs"), reste = max;
        float but = AgriReglages.g("auto_niveau"), perte = 1 + m.v("perte") / 100F;
        boolean coule = false;
        for (BacBlockEntity b : zone(level, m)) {
            if (reste <= 0) break;
            reste -= Math.min(reste, b.bloc().bac().blocs);
            float q = Math.min(Math.min(but - b.eau(), 4), source.eau() / perte);
            b.automatique(m == Materiel.BRUMISATEUR);
            if (q <= 0.5F) continue;
            b.verser(q, source.salete());
            source.retirer(q * perte);
            coule = true;
        }
        servis = max - reste;
        if (m == Materiel.BRUMISATEUR) level.sendParticles(ParticleTypes.CLOUD, worldPosition.getX() + 0.5, worldPosition.getY() + 0.95, worldPosition.getZ() + 0.5, 2, 0.05, 0.05, 0.05, 0.015);
        if (m == Materiel.ASPERSEUR && coule) {
            level.sendParticles(ParticleTypes.FALLING_WATER, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, 40, 1.1, 0.05, 1.1, 0);
            level.playSound(null, worldPosition, SoundEvents.WEATHER_RAIN, SoundSource.BLOCKS, 0.12F, 1.5F);
        }
        return true;
    }

    /** Bacs arrosés, du plus proche au plus loin. */
    private List<BacBlockEntity> zone(ServerLevel level, Materiel m) {
        List<BacBlockEntity> l = switch (m) {
            case ASPERSEUR -> Agriculture.autour(level, worldPosition, 2, 5, 0);
            case BRUMISATEUR -> Agriculture.autour(level, worldPosition, 3, 2, 2);
            case RAMPE_GOUTTEURS -> {
                // Le long de la barre : 4 blocs de chaque côté, 1 devant et 1 derrière.
                boolean x = getBlockState().getValue(MaterielBlock.FACING).getAxis() == Direction.Axis.Z;
                List<BacBlockEntity> r = Agriculture.autour(level, worldPosition, 4, 1, 1);
                r.removeIf(b -> b.ecart(worldPosition, x ? Direction.Axis.Z : Direction.Axis.X) > 1.5);
                yield r;
            }
            default -> Agriculture.autour(level, worldPosition, 1, 1, 1);
        };
        l.sort(Comparator.comparingDouble(b -> b.distance(worldPosition)));
        return l;
    }

    /** Partage la lumière entre les bacs, du plus proche au plus loin. Sous un plafond : jusqu'à 5 blocs plus bas. */
    private int eclairer(ServerLevel level, Materiel m) {
        int max = m.v("bacs"), portee = max <= 1 ? 1 : 2;
        List<BacBlockEntity> bacs = Agriculture.autour(level, worldPosition, portee, m.plafond() ? 5 : 1, m.plafond() ? 0 : 1);
        bacs.sort(Comparator.comparingDouble(b -> b.distance(worldPosition)));
        int reste = max;
        for (BacBlockEntity b : bacs) {
            if (reste <= 0) break;
            // Un bac un peu loin, déjà bien éclairé par une autre lampe, est laissé : deux lampes voisines ne le brûlent pas.
            if (b.distance(worldPosition) > 1 && b.eclaireSans(worldPosition) >= 2) continue;
            int part = Math.min(reste, b.bloc().bac().blocs);
            b.eclairer(worldPosition, m.v("lumiere") * part, m.v("vitesse"), m.v("seche"));
            reste -= part;
        }
        return max - reste;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("Marche", marche);
        tag.putBoolean("Grille", grille);
        tag.putBoolean("Courant", courant);
        tag.putInt("Servis", servis);
        tag.putFloat("Eau", eau);
        tag.putFloat("Sale", sale);
        tag.putBoolean("SansCuve", sansCuve);
        tag.putInt("Fuites", fuites);
        tag.putInt("Prochaine", prochaine);
        if (source != null) tag.putLong("Source", source.asLong());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        marche = !tag.contains("Marche") || tag.getBoolean("Marche");
        grille = tag.getBoolean("Grille");
        courant = tag.getBoolean("Courant");
        servis = tag.getInt("Servis");
        eau = tag.getFloat("Eau");
        sale = tag.getFloat("Sale");
        sansCuve = tag.getBoolean("SansCuve");
        fuites = tag.getInt("Fuites");
        prochaine = tag.contains("Prochaine") ? tag.getInt("Prochaine") : -1;
        source = tag.contains("Source") ? BlockPos.of(tag.getLong("Source")) : null;
        porteur = tag.contains("Porteur") ? tag.getInt("Porteur") : -1;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveWithoutMetadata(registries);
        tag.putInt("Porteur", porteur);   // jamais gardé dans le monde : personne ne le tient après un redémarrage
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
