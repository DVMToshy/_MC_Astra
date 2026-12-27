package fr.pandoramc.eau;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.agriculture.ArrosoirItem;
import fr.pandoramc.agriculture.Courant;
import fr.pandoramc.agriculture.Gestes;
import fr.pandoramc.agriculture.Reservoir;
import fr.pandoramc.agriculture.TuyauBlock;
import fr.pandoramc.content.GiantPartBlock;
import fr.pandoramc.generateur.Bases;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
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
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** L'eau d'un récupérateur ou d'un traitement, en litres. Une fois par seconde, elle se recueille, se traite et passe aux voisins. */
public class EauBlockEntity extends BlockEntity implements Reservoir {
    /** Ce que fait la machine, ou ce qui lui manque. */
    public enum Etat {
        MARCHE("en marche"), ARRET("arrêt"), INACTIF("hors service"), COURANT("pas de courant"), PLEIN("plein"), VIDE("pas d’eau"), FILTRE("à recharger"),
        PLUIE("attend la pluie"), NUIT("attend la nuit"), CIEL("pas sous le ciel"), SOLEIL("pas de soleil"),
        FERME("toit fermé"), RIVIERE("pas de rivière à côté");

        public final String texte;

        Etat(String texte) {
            this.texte = texte;
        }
    }

    /** Un arrosoir ou un seau plein, en litres. */
    private static final float SEAU = 10;
    /** Litres qui passent d'une machine à l'autre en une seconde. */
    private static final float PASSAGE = 2;
    /** Temps que met le toit à s'ouvrir, en ticks. */
    private static final float OUVERTURE = 14;

    private float brute, potable;
    /** Litres que le filtre peut encore nettoyer. */
    private float filtre;
    /** Cuve : le toit est ouvert ; et, chez le joueur, quand il a bougé. */
    private boolean ouvert;
    private long bascule = Long.MIN_VALUE / 2;
    private boolean marche = true;
    private Etat etat = Etat.VIDE;
    /** Litres traités pour une cuve à pompe depuis le dernier passage. */
    private float aide;

    /** Ce que les joueurs voient déjà : une voisine peut avoir pris de l'eau depuis. */
    private int envoye;

    private List<BlockPos> voisins = List.of();
    private int vuVersion = -1;
    private long vuHeure;

    public EauBlockEntity(BlockPos pos, BlockState state) {
        super(Eau.MACHINE.get(), pos, state);
    }

    public Machine machine() {
        return ((EauBlock) getBlockState().getBlock()).machine();
    }

    public Etat etat() {
        return etat;
    }

    public float brute() {
        return brute;
    }

    public float potable() {
        return potable;
    }

    public int capacite() {
        return machine().v("reserve");
    }

    /** Ce qui reste du filtre, 0 à 1 ; -1 s'il n'y en a pas, ou s'il ne s'use pas. */
    public float filtre() {
        int u = machine().v("usure");
        return machine().usure == 0 || u == 0 ? -1 : Math.min(1, filtre / u);
    }

    public boolean ouvert() {
        return ouvert;
    }

    /** Chez le joueur : de 0 (toit fermé) à 1 (grand ouvert). */
    public float ouverture(float partialTick) {
        float t = level == null ? 1 : Math.clamp((level.getGameTime() - bascule + partialTick) / OUVERTURE, 0F, 1F);
        t = t * t * (3 - 2 * t);
        return ouvert ? t : 1 - t;
    }

    // ---- ce que voient les robinets, les rampes et les asperseurs au bout des tuyaux ----

    @Override
    public float eau() {
        return (machine().traite() ? potable : brute) * LITRE;
    }

    @Override
    public float salete() {
        return machine().traite() ? 0 : 1;
    }

    @Override
    public boolean pompe() {
        return eau() > 0 && machine().v("actif") > 0;
    }

    @Override
    public void retirer(float quantite) {
        prendre(machine().traite(), quantite / LITRE);
    }

    // ---- chaque seconde ----

    static void serverTick(Level level, BlockPos pos, BlockState state, EauBlockEntity be) {
        if ((level.getGameTime() + pos.asLong()) % 20 == 0) be.vivre((ServerLevel) level);
    }

    private void vivre(ServerLevel level) {
        Machine m = machine();
        if (m.traite()) {
            for (EauBlockEntity v : voisins(level)) {
                if (!v.machine().traite()) brute += v.prendre(false, Math.min(PASSAGE, capacite() - brute));
            }
            etat = bloque(level);
            if (etat == null) {
                float q = Math.min(Math.min(brute, capacite() - potable), debit() - aide);
                etat = potable >= capacite() - 0.01F ? Etat.PLEIN : brute <= 0.001F && aide <= 0 ? Etat.VIDE : Etat.MARCHE;
                if (q > 0) {
                    q = user(q);
                    brute -= q;
                    potable += q;
                }
                if (etat == Etat.MARCHE) travailler(level);
            }
            // La cuve à pompe qu'elle nettoie est comptée à la seconde suivante.
            if (aide > 0 && etat == Etat.PLEIN) etat = Etat.MARCHE;
            aide = 0;
        } else {
            // Une cuve prend aussi l'eau des autres récupérateurs, toit ouvert ou fermé.
            if (m.cuve() && m.v("actif") > 0) for (EauBlockEntity v : voisins(level)) {
                if (!v.machine().traite() && !v.machine().cuve()) brute += v.prendre(false, Math.min(PASSAGE, capacite() - brute));
            }
            etat = brute >= capacite() - 0.01F ? Etat.PLEIN : bloque(level);
            if (etat == null) {
                etat = Etat.MARCHE;
                brute = Math.min(capacite(), brute + debit());
                travailler(level);
            }
        }
        setChanged();
        BlockState s = getBlockState();
        boolean allume = m == Machine.RECUPERATEUR_EAU ? brute >= 0.5F : !m.fixe() && etat == Etat.MARCHE;
        if (s.getValue(EauBlock.LIT) != allume) level.setBlock(worldPosition, s.setValue(EauBlock.LIT, allume), Block.UPDATE_ALL);
        else if (envoye != vu()) level.sendBlockUpdated(worldPosition, s, s, Block.UPDATE_CLIENTS);
        envoye = vu();
    }

    /** Litres par seconde. */
    private float debit() {
        return machine().v("debit") / 600F;
    }

    /** Le courant, consommé seulement quand elle travaille. */
    private void travailler(ServerLevel level) {
        int conso = machine().v("conso");
        if (conso > 0) Courant.marque(level, worldPosition, machine().nom, conso);
    }

    /** Use le filtre ; renvoie ce qu'il a vraiment nettoyé. */
    private float user(float q) {
        if (filtre() < 0) return q;
        q = Math.min(q, filtre);
        filtre -= q;
        return q;
    }

    /** Ce qui l'empêche de travailler, ou null. */
    @Nullable
    private Etat bloque(ServerLevel level) {
        Machine m = machine();
        if (m.v("actif") == 0) return Etat.INACTIF;
        if (m.bouton() && !marche) return Etat.ARRET;
        if (m.v("conso") > 0 && !Bases.powered(level, worldPosition)) return Etat.COURANT;
        if (m.cuve() && !ouvert) return Etat.FERME;
        BlockPos haut = haut(level);
        return switch (m.source) {
            case PLUIE -> pluie(level, haut) ? null : level.canSeeSky(haut) ? Etat.PLUIE : Etat.CIEL;
            case RIVIERE -> riviere(level, m.v("eau")) ? null : Etat.RIVIERE;
            case NUIT -> !level.canSeeSky(haut) ? Etat.CIEL : level.isNight() || pluie(level, haut) ? null : Etat.NUIT;
            case AIR -> null;
            case FILTRE, STATION -> filtre() == 0 ? Etat.FILTRE : null;
            case SOLEIL -> !level.canSeeSky(haut) ? Etat.CIEL : level.isDay() && !level.isRaining() ? null : Etat.SOLEIL;
        };
    }

    /** La case juste au-dessus de la machine. */
    private BlockPos haut(ServerLevel level) {
        int y = worldPosition.getY();
        for (BlockPos c : TuyauBlock.cases(level, worldPosition)) y = Math.max(y, c.getY());
        return worldPosition.atY(y + 1);
    }

    /** Assez d'eau autour, à sa hauteur ou un peu plus bas : une rivière ou un lac, pas une flaque. */
    private boolean riviere(ServerLevel level, int assez) {
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(worldPosition.offset(-3, -2, -3), worldPosition.offset(3, 0, 3))) {
            if (level.isLoaded(p) && level.getFluidState(p).is(FluidTags.WATER) && ++n >= assez) return true;
        }
        return false;
    }

    private static boolean pluie(ServerLevel level, BlockPos p) {
        return level.isRaining() && level.canSeeSky(p) && level.getBiome(p).value().getPrecipitationAt(p) == Biome.Precipitation.RAIN;
    }

    // ---- les voisins ----

    /** Prend de l'eau à cette machine ; renvoie les litres pris. */
    public float prendre(boolean propre, float litres) {
        float q = Math.max(0, Math.min(litres, propre ? potable : brute));
        if (q <= 0) return 0;
        if (propre) potable -= q;
        else brute -= q;
        setChanged();
        return q;
    }

    /** Nettoie l'eau d'une cuve à pompe voisine quand elle n'a rien d'autre à faire ; renvoie les litres nettoyés. */
    public float nettoyer(float litres) {
        if (!machine().traite() || brute > 0.001F || bloque((ServerLevel) level) != null) return 0;
        float q = user(Math.max(0, Math.min(litres, debit() - aide)));
        aide += q;
        return q;
    }

    private List<EauBlockEntity> voisins(ServerLevel level) {
        long h = level.getGameTime();
        if (vuVersion != TuyauBlock.version() || Math.abs(h - vuHeure) >= 200) {
            voisins = autour(level, worldPosition, TuyauBlock.eaux(level, worldPosition));
            vuVersion = TuyauBlock.version();
            vuHeure = h;
        }
        return machines(level, voisins);
    }

    public static List<EauBlockEntity> machines(Level level, List<BlockPos> l) {
        List<EauBlockEntity> r = new ArrayList<>();
        for (BlockPos p : l) if (level.isLoaded(p) && level.getBlockEntity(p) instanceof EauBlockEntity e && !e.isRemoved()) r.add(e);
        return r;
    }

    /** Les machines à eau collées à celle-ci, puis celles au bout de ses tuyaux. */
    public static List<BlockPos> autour(Level level, BlockPos pos, List<BlockPos> tuyaux) {
        Set<BlockPos> l = new LinkedHashSet<>();
        for (BlockPos c : TuyauBlock.cases(level, pos)) for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos q = c.relative(d);
            if (!level.isLoaded(q)) continue;
            q = principal(level, q);
            if (!q.equals(pos) && level.getBlockState(q).getBlock() instanceof EauBlock) l.add(q);
        }
        l.addAll(tuyaux);
        return List.copyOf(l);
    }

    /** Le bloc posé dont cette case est un morceau, ou cette case. */
    public static BlockPos principal(Level level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.getBlock() instanceof GiantPartBlock ? GiantPartBlock.main(s, p) : p;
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

    // ---- le joueur ----

    private static boolean charbon(ItemStack s) {
        return ArrosoirItem.est(s, "sac_de_charbon");
    }

    /** Recharge le filtre : charbon partout, cartouche là où il y a un logement pour elle. */
    private boolean recharge(ItemStack s) {
        Machine m = machine();
        return m.usure > 0 && (ArrosoirItem.est(s, "cartouche_filtrante") ? m != Machine.FILTRE_A_EAU : m != Machine.STATION_DE_TRAITEMENT && charbon(s));
    }

    boolean accepte(ItemStack s) {
        return s.getItem() instanceof ArrosoirItem || s.is(Items.WATER_BUCKET) || s.is(Items.BUCKET) || Eau.vide(s) || ArrosoirItem.est(s, Eau.SALE) && machine().traite()
                || recharge(s);
    }

    void utiliser(ServerPlayer p, InteractionHand hand, ItemStack s) {
        Machine m = machine();
        boolean propre = m.traite();
        float stock = propre ? potable : brute;
        if (m.v("actif") == 0) dire(p, "Hors service pour l’instant");
        else if (recharge(s)) {
            int u = m.v("usure");
            if (u == 0) dire(p, "Ce filtre ne s’use pas");
            else if (filtre > u * 0.9F) dire(p, "Le filtre est encore bon");
            else {
                filtre = u;
                s.consume(1, p);
                geste(p, SoundEvents.ITEM_FRAME_ADD_ITEM, "Filtre rechargé pour " + u + " L");
            }
        } else if (Eau.vide(s)) {
            if (stock < 1) dire(p, manque(propre));
            else {
                prendre(propre, 1);
                Eau.remplir(p, s, !propre);
                geste(p, SoundEvents.BOTTLE_FILL, propre ? "Bouteille d’eau potable" : "Bouteille remplie, eau non potable");
            }
        } else if (ArrosoirItem.est(s, Eau.SALE)) {
            if (capacite() - brute < 1) dire(p, "La cuve d’eau brute est pleine");
            else {
                brute += 1;
                s.consume(1, p);
                if (!p.hasInfiniteMaterials()) Gestes.donner(p, Eau.item(Eau.VIDE));
                geste(p, SoundEvents.BOTTLE_EMPTY, "Eau brute : " + Math.round(brute) + " L");
            }
        } else if (s.is(Items.BUCKET)) {
            // Un seau n'a pas de propreté : il ne sert qu'à l'eau brute.
            if (propre) dire(p, "Prends l’eau potable avec une bouteille ou un arrosoir");
            else if (stock < SEAU) dire(p, "Il faut " + Math.round(SEAU) + " L pour un seau, il y a " + (int) stock + " L");
            else {
                prendre(false, SEAU);
                p.setItemInHand(hand, ItemUtils.createFilledResult(s, p, new ItemStack(Items.WATER_BUCKET)));
                geste(p, SoundEvents.BUCKET_FILL, "Seau rempli");
            }
        } else if (s.is(Items.WATER_BUCKET)) {
            // Rien ne se perd : le seau ne se vide que s'il tient en entier, sauf dans une cuve plus petite que lui.
            if (brute > 0 && capacite() - brute < SEAU) dire(p, "Pas assez de place pour un seau");
            else {
                brute = Math.min(capacite(), brute + SEAU);
                p.setItemInHand(hand, ItemUtils.createFilledResult(s, p, new ItemStack(Items.BUCKET)));
                geste(p, SoundEvents.BUCKET_EMPTY, "Eau brute : " + Math.round(brute) + " L");
            }
        } else {
            arrosoir(p, s, propre, stock);
        }
        maj();
    }

    /** Presque vide, l'arrosoir se remplit ; sinon il se verse dans l'eau brute. */
    private void arrosoir(ServerPlayer p, ItemStack s, boolean propre, float stock) {
        float a = ArrosoirItem.eau(s) * SEAU / 100;
        if (a < SEAU / 2 && stock > 0.05F) {
            float q = prendre(propre, SEAU - a);
            boolean sale = !propre || a > 0.05F && ArrosoirItem.sale(s);
            ArrosoirItem.remplir(s, (a + q) * 100 / SEAU, sale);
            geste(p, SoundEvents.BUCKET_FILL, sale ? "Arrosoir rempli, eau non filtrée" : "Arrosoir rempli, eau propre");
        } else if (a <= 0.05F) dire(p, manque(propre));
        else if (capacite() - brute < 0.05F) dire(p, "La cuve est pleine");
        else {
            float q = Math.min(a, capacite() - brute);
            brute += q;
            if (!p.hasInfiniteMaterials()) ArrosoirItem.remplir(s, (a - q) * 100 / SEAU, ArrosoirItem.sale(s));
            geste(p, SoundEvents.BUCKET_EMPTY, "Eau brute : " + Math.round(brute) + " L");
        }
    }

    private String manque(boolean propre) {
        return !propre ? "Il n’y a pas d’eau" : etat == Etat.MARCHE ? "L’eau potable arrive, attends un peu" : "Pas d’eau potable : " + etat.texte;
    }

    /** Bouton marche / arrêt, ou ce qu'il y a dedans. */
    void mainVide(ServerPlayer p) {
        Machine m = machine();
        if (m.bouton()) {
            marche = !marche;
            level.playSound(null, worldPosition, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, marche ? 1.3F : 1);
            vivre((ServerLevel) level);
            dire(p, !marche ? "Arrêt" : etat == Etat.COURANT ? Bases.noPower((ServerLevel) level, worldPosition) : "Marche");
        } else {
            dire(p, (m.traite() ? "Eau potable : " + (int) potable + " L, eau brute : " : "Eau : ") + (int) brute + " L");
        }
    }

    /** Cuve de pluie : accroupi, le toit s'ouvre ou se ferme ; debout, ce qu'il y a dedans. */
    void cuve(ServerPlayer p) {
        String litres = Math.round(brute) + " L sur " + capacite() + " L";
        if (!p.isSecondaryUseActive()) {
            dire(p, litres + (ouvert ? ", toit ouvert" : ", toit fermé"));
            return;
        }
        ouvert = !ouvert;
        etat = brute >= capacite() - 0.01F ? Etat.PLEIN : bloque((ServerLevel) level);
        if (etat == null) etat = Etat.MARCHE;
        level.playSound(null, worldPosition, ouvert ? SoundEvents.IRON_TRAPDOOR_OPEN : SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7F, 0.8F);
        dire(p, (ouvert ? "Toit ouvert, " : "Toit fermé, ") + litres);
        maj();
    }

    private static void dire(ServerPlayer p, String texte) {
        p.displayClientMessage(Component.literal(texte), true);
    }

    /** Un geste réussi : animation vue de tous, son et message. */
    private void geste(ServerPlayer p, SoundEvent son, String texte) {
        Gestes.geste(p, Gestes.Type.REMPLIR);
        level.playSound(null, worldPosition, son, SoundSource.BLOCKS, 0.7F, 1.1F);
        dire(p, texte);
    }

    // ---- données ----

    /** Ce qui se voit : sur la fiche et dans le modèle. */
    private int vu() {
        return java.util.Objects.hash(etat, Math.round(brute * 4), Math.round(potable * 4), Math.round(filtre), ouvert);
    }

    private void maj() {
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putFloat("Brute", brute);
        tag.putFloat("Potable", potable);
        tag.putFloat("Filtre", filtre);
        tag.putBoolean("Ouvert", ouvert);
        tag.putBoolean("Marche", marche);
        tag.putInt("Etat", etat.ordinal());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        brute = tag.getFloat("Brute");
        potable = tag.getFloat("Potable");
        filtre = tag.getFloat("Filtre");
        boolean avant = ouvert;
        ouvert = tag.getBoolean("Ouvert");
        if (level != null && level.isClientSide && avant != ouvert) bascule = level.getGameTime();
        marche = !tag.contains("Marche") || tag.getBoolean("Marche");
        etat = Etat.values()[Math.clamp(tag.getInt("Etat"), 0, Etat.values().length - 1)];
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
