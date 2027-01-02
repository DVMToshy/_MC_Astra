package fr.pandoramc.peche;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.coma.Coma;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

/**
 * Le bout d'une ligne : en vol, flottant, puis accroché à la bouche du poisson. Tout est décidé par le serveur ;
 * les clients ne reçoivent que ce qu'il faut pour dessiner la même scène chez tout le monde.
 */
public final class Ligne extends Entity {
    public enum Etat { VOL, ATTEND, APPROCHE, MORD, COMBAT, SORT, RENTRE, A_SEC }

    private static final EntityDataAccessor<Integer> PECHEUR = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ETAT = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ESPECE = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> APPAT = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.INT);
    /** Longueur de la prise en millimètres. */
    private static final EntityDataAccessor<Integer> TAILLE = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.INT);
    /** Côté où il fuit, vu du pêcheur : -1 gauche, 1 droite, 0 il se repose. */
    private static final EntityDataAccessor<Integer> FUITE = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> TENSION = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.FLOAT);
    /** Force qui lui reste, 0 à 1. */
    private static final EntityDataAccessor<Float> ENERGIE = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.FLOAT);
    /** Le poisson qui s'approche : sa distance à l'appât et l'angle d'où il vient. */
    private static final EntityDataAccessor<Float> LOIN = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> ANGLE = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.FLOAT);
    /** Hauteur de l'eau au-dessus de la ligne, et profondeur de l'appât. */
    private static final EntityDataAccessor<Float> SURFACE = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> FOND = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<ItemStack> OBJET = SynchedEntityData.defineId(Ligne.class, EntityDataSerializers.ITEM_STACK);

    private static final Map<UUID, Ligne> SERVEUR = new ConcurrentHashMap<>();
    private static final Map<Integer, Ligne> CLIENT = new ConcurrentHashMap<>();

    private @Nullable UUID pecheur;
    private Canne canne = Canne.FORTUNE;
    /** Ticks avant que quelque chose s'intéresse à l'appât, et âge de l'état en cours. */
    private int attente, age;
    private int grammes;
    private float charge, endurance;
    private Eau.Lieu lieu;
    private Vec3 elan = Vec3.ZERO, depart = Vec3.ZERO;
    /** Fin de la fuite ou du repos, temps à la limite, temps sans tension, temps coincé, tick du saut, temps sans mouliner. */
    private int phase, rupture, mou, coince, saut = -100, immobile, tirs;
    private boolean fuit, goute;

    // Côté client : on glisse vers la place reçue.
    private Vec3 vers;
    private int pas;
    /** Côté client : depuis quand il est dans cet état. */
    public int depuis;

    public Ligne(EntityType<? extends Ligne> type, Level level) {
        super(type, level);
        setNoGravity(true);
        noCulling = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(PECHEUR, 0).define(ETAT, 0).define(ESPECE, -1).define(APPAT, 0).define(TAILLE, 0).define(FUITE, 0).define(TENSION, 0F).define(ENERGIE, 1F)
                .define(LOIN, 0F).define(ANGLE, 0F).define(SURFACE, 0F).define(FOND, 1F).define(OBJET, ItemStack.EMPTY);
    }

    // ---------------------------------------------------------------- ce que tout le monde sait

    public @Nullable Player pecheur() {
        if (!level().isClientSide) return pecheur == null ? null : level().getPlayerByUUID(pecheur);
        return level().getEntity(entityData.get(PECHEUR)) instanceof Player p ? p : null;
    }

    /** La ligne que ce joueur a dehors. */
    public static @Nullable Ligne de(Player p) {
        Ligne l = p.level().isClientSide ? CLIENT.get(p.getId()) : SERVEUR.get(p.getUUID());
        return l == null || l.isRemoved() || l.level() != p.level() ? null : l;
    }

    public Etat etat() {
        return Etat.values()[entityData.get(ETAT)];
    }

    public @Nullable Espece espece() {
        return Espece.de(entityData.get(ESPECE));
    }

    public Appat appat() {
        return Appat.values()[entityData.get(APPAT)];
    }

    public int taille() {
        return entityData.get(TAILLE);
    }

    public int fuite() {
        return entityData.get(FUITE);
    }

    public float tension() {
        return entityData.get(TENSION);
    }

    public float energie() {
        return entityData.get(ENERGIE);
    }

    public float loin() {
        return entityData.get(LOIN);
    }

    public float angle() {
        return entityData.get(ANGLE);
    }

    public float surface() {
        return entityData.get(SURFACE);
    }

    public float fond() {
        return entityData.get(FOND);
    }

    public ItemStack objet() {
        return entityData.get(OBJET);
    }

    /** Quelque chose est accroché : la ligne suit la prise. */
    public boolean prise() {
        Etat e = etat();
        return e == Etat.COMBAT || e == Etat.SORT;
    }

    public static boolean mouline(Player p) {
        return p.isUsingItem() && p.getUseItem().getItem() instanceof CanneItem;
    }

    private void etat(Etat e) {
        entityData.set(ETAT, e.ordinal());
        age = 0;
    }

    // ---------------------------------------------------------------- gestes du pêcheur

    static void lancer(ServerLevel monde, Player p, ItemStack stack, Canne canne, float elan) {
        Ligne l = new Ligne(Peche.LIGNE.get(), monde);
        l.pecheur = p.getUUID();
        l.canne = canne;
        l.entityData.set(PECHEUR, p.getId());
        l.entityData.set(APPAT, Appat.choisi(p).ordinal());
        Vec3 dir = Vec3.directionFromRotation(Math.max(-35, p.getXRot() * 0.6F - 24), p.getYRot());
        float cote = p.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT ? 1 : -1;
        Vec3 d = Vec3.directionFromRotation(0, p.getYRot());
        l.setPos(p.getX() + d.x * 1.2 - d.z * 0.25 * cote, p.getEyeY() + 0.5, p.getZ() + d.z * 1.2 + d.x * 0.25 * cote);
        // Portée d'un lancer parti à environ 30 degrés.
        double portee = Math.max(3, canne.v("portee") * elan);
        l.elan = dir.scale(Math.sqrt(portee * GRAVITE) * 1.02).add(p.getKnownMovement().multiply(0.5, 0, 0.5));
        l.depart = p.position();
        SERVEUR.put(p.getUUID(), l);
        monde.addFreshEntity(l);
        Peche.son(p, Peche.SON_LANCER.get(), 0.7F, 0.9F + monde.random.nextFloat() * 0.2F);
    }

    private static final double GRAVITE = 0.045;

    /** Clic droit, ligne dehors. Renvoie vrai si on se met à mouliner. Appelé des deux côtés ; seul le serveur change quelque chose. */
    boolean clic(Player p) {
        Etat e = etat();
        boolean serveur = !level().isClientSide;
        if (p.isShiftKeyDown() && (e == Etat.ATTEND || e == Etat.APPROCHE || e == Etat.A_SEC)) {
            if (serveur) rentrer();
            return false;
        }
        switch (e) {
            case MORD -> {
                if (serveur) ferrer(p);
                return true;
            }
            case APPROCHE -> {
                if (serveur && loin() < 1.2F && !appat().leurre()) {
                    fuir(true);
                    p.displayClientMessage(Component.literal("Trop tôt, il s'est méfié"), true);
                }
                return true;
            }
            case ATTEND, COMBAT -> {
                return true;
            }
            case A_SEC -> {
                if (serveur) rentrer();
                return false;
            }
            default -> {
                return false;
            }
        }
    }

    private void ferrer(Player p) {
        etat(Etat.COMBAT);
        fuit = espece() != null;
        phase = 25;
        rupture = mou = coince = 0;
        entityData.set(ENERGIE, 1F);
        entityData.set(TENSION, 0.45F);
        entityData.set(LOIN, 0F);
        entityData.set(FUITE, espece() == null ? 0 : random.nextBoolean() ? 1 : -1);
        Peche.son(p, Peche.SON_FERRER.get(), 0.7F, 0.95F + random.nextFloat() * 0.1F);
        gerbe(10);
    }

    private void rentrer() {
        depart = position();
        etat(Etat.RENTRE);
    }

    /** Il s'en va, avec l'appât ou non. */
    private void fuir(boolean garde) {
        Player p = pecheur();
        if (!garde && p != null && !appat().leurre() && appat() != Appat.NU) {
            appat().perdre(p);
            entityData.set(APPAT, Appat.NU.ordinal());
            p.displayClientMessage(Component.literal("Il a mangé l'appât"), true);
        }
        libre();
        etat(Etat.ATTEND);
        attente = tirer() + 60;
    }

    private void libre() {
        entityData.set(ESPECE, -1);
        entityData.set(OBJET, ItemStack.EMPTY);
        entityData.set(FUITE, 0);
        entityData.set(TENSION, 0F);
        goute = false;
    }

    private void fin() {
        Player p = pecheur();
        if (p != null) {
            Peche.arme(p, false);
            if (mouline(p)) p.stopUsingItem();
        }
        discard();
    }

    private void casser(Player p) {
        ItemStack canneTenue = p.getMainHandItem();
        if (!p.hasInfiniteMaterials()) {
            if (appat().leurre()) appat().perdre(p);
            else Peche.enlever(p, "hamecon");
            if (Peche.v(Peche.GENERAL, "fil") > 0) canneTenue.set(Peche.FIL_CASSE.get(), true);
            canneTenue.hurtAndBreak(3, p, EquipmentSlot.MAINHAND);
        }
        Peche.son(p, Peche.SON_CASSE.get(), 1, 0.95F + random.nextFloat() * 0.1F);
        p.displayClientMessage(Component.literal("Le fil a cassé"), true);
        fin();
    }

    // ---------------------------------------------------------------- chaque tick

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            CLIENT.put(entityData.get(PECHEUR), this);
            depuis++;
            if (pas > 0) {
                setPos(position().add(vers.subtract(position()).scale(1.0 / pas)));
                pas--;
            }
            return;
        }
        Player p = pecheur();
        if (!(level() instanceof ServerLevel monde) || p == null || !p.isAlive() || p.isSpectator() || Coma.actif(p) || SERVEUR.get(p.getUUID()) != this
                || Canne.de(p.getMainHandItem()) != canne || p.distanceToSqr(this) > Mth.square(canne.v("portee") * 2 + 16)) {
            fin();
            return;
        }
        age++;
        boolean mouline = mouline(p);
        switch (etat()) {
            case VOL -> voler(monde, p);
            case ATTEND -> attendre(monde, p, mouline);
            case APPROCHE -> approcher(monde, p, mouline);
            case MORD -> mordre(p);
            case COMBAT -> combattre(monde, p, mouline);
            case SORT -> sortir(p);
            case RENTRE -> {
                Vec3 main = bout(p);
                setPos(depart.lerp(main, age / 9.0).add(0, Mth.sin(age / 9F * Mth.PI) * 0.6, 0));
                if (age >= 9) fin();
            }
            case A_SEC -> {
                if (mouline || age > 200) rentrer();
            }
        }
    }

    private void voler(ServerLevel monde, Player p) {
        elan = elan.add(0, -GRAVITE, 0).scale(0.995);
        setDeltaMovement(elan);
        move(MoverType.SELF, elan);
        if (horizontalCollision) elan = new Vec3(elan.x * 0.1, elan.y, elan.z * 0.1);
        float s = surfaceA(getX(), getY(), getZ());
        if (!Float.isNaN(s)) {
            lieu = Eau.regarder(monde, BlockPos.containing(getX(), s - 0.2, getZ()));
            setPos(getX(), s, getZ());
            entityData.set(SURFACE, s);
            entityData.set(FOND, Mth.clamp(lieu.fond() - 0.35F, 0.35F, appat().leurre() ? 2.2F : 1.5F));
            etat(Etat.ATTEND);
            attente = tirer();
            gerbe(8);
            monde.playSound(null, getX(), getY(), getZ(), Peche.SON_PLOUF.get(), net.minecraft.sounds.SoundSource.PLAYERS, 0.6F, 0.9F + random.nextFloat() * 0.2F);
            if (lieu.fond() < 1 || lieu.taille() < 6) p.displayClientMessage(Component.literal("Trop peu d'eau ici, rien ne viendra"), true);
            return;
        }
        if (onGround() || age > 200) {
            etat(Etat.A_SEC);
            if (age <= 200) p.displayClientMessage(Component.literal("Raté, vise l'eau"), true);
        }
    }

    /** Hauteur de la surface si cet endroit est dans l'eau, sinon NaN. */
    private float surfaceA(double x, double y, double z) {
        BlockPos.MutableBlockPos b = BlockPos.containing(x, y, z).mutable();
        FluidState f = level().getFluidState(b);
        if (!f.is(FluidTags.WATER)) return Float.NaN;
        for (int i = 0; i < 24; i++) {
            FluidState haut = level().getFluidState(b.move(0, 1, 0));
            if (!haut.is(FluidTags.WATER)) break;
            f = haut;
            if (i == 23) return Float.NaN;
        }
        b.move(0, -1, 0);
        return b.getY() + f.getHeight(level(), b);
    }

    private boolean eau(double x, double z) {
        return !Float.isNaN(surfaceA(x, surface() - 0.25, z));
    }

    /** Ticks avant la prochaine touche. */
    private int tirer() {
        if (lieu == null || lieu.fond() < 1 || lieu.taille() < 6) return 1 << 20;
        float s = Peche.v(Peche.GENERAL, "attente") * 20F * (0.45F + random.nextFloat() * 1.1F);
        if (appat() == Appat.NU) s *= 4;
        if (level().isRaining()) s *= 0.75F;
        return (int) (s * Registre.fatigue((ServerLevel) level(), blockPosition()));
    }

    private void attendre(ServerLevel monde, Player p, boolean mouline) {
        boolean leurre = appat().leurre();
        if (leurre) {
            // Il coule doucement, et remonte quand on mouline.
            float prof = Math.clamp(surface() - (float) getY() + (mouline ? -0.05F : 0.035F), 0.3F, fond());
            setPos(getX(), surface() - prof, getZ());
        }
        if (mouline) {
            if (ramener(p, leurre ? 0.7F : 1)) return;
            immobile = 0;
        } else immobile++;
        // Un leurre n'attire que quand il bouge ; un appât, que quand on le laisse tranquille.
        if (leurre ? mouline : !mouline) attente -= leurre ? 6 : 1;
        else if (!leurre) attente = Math.max(attente, 40);
        if (attente > 0) return;
        choisir(monde);
        if (espece() == null && objet().isEmpty()) {
            attente = tirer();
            return;
        }
        // Il arrive du large, là où il y a de l'eau.
        float a = random.nextFloat() * Mth.TWO_PI, d = 6;
        for (int i = 0; i < 12 && !eau(getX() + Mth.cos(a) * d, getZ() + Mth.sin(a) * d); i++) {
            a = random.nextFloat() * Mth.TWO_PI;
            d = Math.max(1.5F, d - 0.4F);
        }
        entityData.set(ANGLE, a);
        entityData.set(LOIN, espece() == null ? 0 : d);
        tirs = espece() == null ? 0 : random.nextInt(4);
        phase = 0;
        goute = false;
        etat(Etat.APPROCHE);
        if (espece() == null) touche(p);
    }

    /** La ligne se rapproche de la berge. Renvoie vrai si elle est sortie de l'eau. */
    private boolean ramener(Player p, float k) {
        Vec3 d = new Vec3(p.getX() - getX(), 0, p.getZ() - getZ());
        double l = d.length(), v = canne.v("vitesse") / 200.0 * k;
        Vec3 q = position().add(d.scale(v / Math.max(l, 0.01)));
        if (l < 2.2 || !eau(q.x, q.z)) {
            rentrer();
            p.stopUsingItem();
            return true;
        }
        setPos(q.x, getY(), q.z);
        return false;
    }

    private void choisir(ServerLevel monde) {
        libre();
        Appat a = appat();
        float total = 0;
        float[] poids = new float[Espece.values().length];
        long heure = monde.getDayTime() % 24000;
        for (Espece e : Espece.values()) {
            if (!e.eaux.contains(lieu.eau()) || lieu.fond() < e.fond || e.nombre == 0 || Peche.v(e.id(), "actif") == 0) continue;
            float g = a == Appat.NU ? 0.3F : e.gout(a);
            if (e.cm > 100 && lieu.taille() < 30) g *= 0.3F;
            total += poids[e.ordinal()] = g * e.nombre * Peche.v(e.id(), "nombre") / 100F * e.faim(heure, monde.isRaining());
        }
        float ordures = a.leurre() ? 2 : 6, tirage = random.nextFloat();
        if (total <= 0 || tirage < Peche.v(Peche.GENERAL, "dechets") / 100F * ordures / 6) {
            if (total > 0 || random.nextInt(3) == 0) entityData.set(OBJET, Peche.dechet(random));
            return;
        }
        float t = random.nextFloat() * total;
        for (Espece e : Espece.values()) if (poids[e.ordinal()] > 0 && (t -= poids[e.ordinal()]) <= 0) {
            entityData.set(ESPECE, e.ordinal());
            grammes = e.poids(random, lieu.taille() < 30 ? 0.6F : 1);
            entityData.set(TAILLE, e.longueur(grammes, random));
            return;
        }
    }

    private void approcher(ServerLevel monde, Player p, boolean mouline) {
        boolean leurre = appat().leurre();
        if (leurre) {
            float prof = Math.clamp(surface() - (float) getY() + (mouline ? -0.05F : 0.035F), 0.3F, fond());
            setPos(getX(), surface() - prof, getZ());
            if (mouline && ramener(p, 0.7F)) return;
            immobile = mouline ? 0 : immobile + 1;
            if (immobile > 35) {   // le leurre ne bouge plus : il s'en désintéresse
                fuir(true);
                return;
            }
        } else if (mouline && loin() > 0.5F && age > 8) {
            fuir(true);
            return;
        }
        float vit = leurre ? 0.1F : loin() > 2 ? 0.07F : 0.035F;
        if (loin() > 0.45F) {
            entityData.set(LOIN, Math.max(0.45F, loin() - vit));
            // Il ne vient pas tout droit.
            entityData.set(ANGLE, angle() + Mth.sin(age * 0.07F) * 0.02F);
            phase = 10 + random.nextInt(15);
            // Un remous le trahit, même de loin.
            if (age % 3 == 0) {
                double x = getX() + Mth.cos(angle()) * loin(), z = getZ() + Mth.sin(angle()) * loin();
                monde.sendParticles(ParticleTypes.FISHING, x, surface() + 0.02, z, 1, 0.05, 0, 0.05, 0.01);
                if (age % 9 == 0) monde.sendParticles(ParticleTypes.BUBBLE, x, surface() - 0.15, z, 1, 0.05, 0, 0.05, 0.01);
            }
            return;
        }
        if (--phase > 0) return;
        if (tirs-- > 0 && !leurre) {   // il goûte : le flotteur tressaute
            goute = true;
            phase = 14 + random.nextInt(24);
            level().broadcastEntityEvent(this, (byte) 60);
            monde.sendParticles(ParticleTypes.FISHING, getX(), surface(), getZ(), 3, 0.1, 0, 0.1, 0.01);
            monde.playSound(null, getX(), getY(), getZ(), Peche.SON_TOUCHE.get(), net.minecraft.sounds.SoundSource.PLAYERS, 0.35F, 1 + random.nextFloat() * 0.3F);
            return;
        }
        touche(p);
    }

    /** Il prend l'appât : c'est le moment de ferrer. */
    private void touche(Player p) {
        etat(Etat.MORD);
        entityData.set(LOIN, 0F);
        gerbe(14);
        level().playSound(null, getX(), getY(), getZ(), Peche.SON_MORD.get(), net.minecraft.sounds.SoundSource.PLAYERS, 0.8F, 0.9F + random.nextFloat() * 0.2F);
        phase = Peche.v(Peche.GENERAL, "ferrer") * 2 + (appat().leurre() ? 8 : 0) + random.nextInt(8);
    }

    private void mordre(Player p) {
        if (age == 1) {
            charge = espece() == null ? 0.3F : canne.charge(grammes, espece().force);
            endurance = 60 + 150 * Mth.sqrt(grammes / 1000F);
        }
        if (age > phase) fuir(random.nextInt(10) < 3);
    }

    private void combattre(ServerLevel monde, Player p, boolean mouline) {
        Espece e = espece();
        float energie = energie(), tension = tension();
        Vec3 d = new Vec3(getX() - p.getX(), 0, getZ() - p.getZ());
        double l = Math.max(0.01, d.length());
        Vec3 loin = d.scale(1 / l), droite = new Vec3(-loin.z, 0, loin.x);   // à droite du pêcheur qui lui fait face
        if (--phase <= 0 && e != null) {
            fuit = !fuit && energie > 0.03F;
            phase = fuit ? 20 + random.nextInt(30) + (int) (25 * energie) : 22 + random.nextInt(30) + (int) (25 * (1 - energie));
            entityData.set(FUITE, fuit ? random.nextBoolean() ? 1 : -1 : 0);
            if (fuit && e.saute && energie > 0.35F && random.nextInt(3) == 0) saut = age + 6 + random.nextInt(10);
        }
        int cote = fuite();
        float force = e == null ? charge : charge * (fuit ? 1 : 0.28F) * (0.35F + 0.65F * energie);
        // Regarder du côté opposé à sa fuite : la canne le freine et il s'épuise plus vite.
        float regard = Mth.wrapDegrees(p.getYRot() - (float) Math.toDegrees(Math.atan2(-loin.x, loin.z))) / 35F, contre = -Mth.clamp(regard, -1, 1) * cote;

        // --- nage et moulinet
        Vec3 v = Vec3.ZERO;
        if (e != null) v = fuit ? loin.scale(0.55).add(droite.scale(0.85 * cote)).scale(e.vitesse * (0.45 + 0.55 * energie) * (1 - 0.35 * Math.max(0, contre)))
                : droite.scale(Mth.sin(age * 0.09F) * 0.03);
        if (mouline) v = v.add(loin.scale(-canne.v("vitesse") / 200.0 * Mth.clamp(1.1F - force, 0, 1) * Mth.clamp((l - (energie < 0.3F ? 1 : 2.6)) / 0.8, 0, 1)));
        double max = canne.v("portee") * 1.5 + 4;
        boolean bout = l > max;
        if (bout && v.dot(loin) > 0) v = v.subtract(loin.scale(v.dot(loin)));
        Vec3 q = position().add(v);
        boolean bloque = !eau(q.x, q.z);
        if (bloque) {
            // La berge ou un obstacle : il longe, ou il repart de l'autre côté.
            Vec3 b = droite.scale(v.dot(droite));
            if (eau(getX() + b.x, getZ() + b.z) && b.lengthSqr() > 1e-4) q = position().add(b);
            else {
                q = position();
                if (fuit) entityData.set(FUITE, -cote);
            }
        }
        coince = bloque && mouline && v.dot(loin) < 0 ? coince + 1 : Math.max(0, coince - 1);

        // --- hauteur : il sonde, fatigue en surface, et certains sautent
        float prof = Math.min(0.25F + 1.1F * energie * (fuit ? 1 : 0.5F), fond() + 1);
        double y = Mth.lerp(0.08, Math.min(getY(), surface() - 0.05), surface() - prof);
        int s = age - saut;
        boolean saute = s >= 0 && s < 18;
        if (saute) {
            y = surface() - 0.3 + 1.5 * Mth.sin(Mth.PI * s / 18F);
            if (s == 0 || s == 17) {
                gerbe(30);
                monde.playSound(null, getX(), getY(), getZ(), s == 0 ? SoundEvents.DOLPHIN_JUMP : SoundEvents.GENERIC_SPLASH, net.minecraft.sounds.SoundSource.PLAYERS, 0.6F, 1.2F);
            }
        } else if (getY() > surface()) y = surface() - 0.2;
        if (!saute && level().getFluidState(BlockPos.containing(q.x, y, q.z)).isEmpty()) y = Math.max(y, surface() - 0.3);
        setPos(q.x, y, q.z);
        if (fuit && age % 4 == 0 && !saute) monde.sendParticles(ParticleTypes.FISHING, getX(), surface() + 0.02, getZ(), 2, 0.15, 0, 0.15, 0.02);

        // --- tension du fil
        float but = mouline ? 0.3F + 0.85F * force : fuit ? 0.12F + 0.35F * force : e == null ? 0.1F : 0.03F;
        if (fuit) but -= 0.2F * contre * (mouline ? 1 : 0.4F);
        if (saute) but += mouline ? 0.3F : 0;
        if (bout) but = Math.max(but, 0.75F + 0.5F * force);
        tension += (but - tension) * (but > tension ? 0.09F : 0.13F);
        entityData.set(TENSION, Math.max(0, tension));
        rupture = tension > 1 ? rupture + 1 : Math.max(0, rupture - 2);
        if (rupture > 14) {
            casser(p);
            return;
        }
        mou = tension < 0.08F && e != null ? mou + 1 : Math.max(0, mou - 3);
        if (mou > 70) {
            p.displayClientMessage(Component.literal("Fil trop mou, il s'est décroché"), true);
            fuir(random.nextBoolean());
            return;
        }
        if (e != null) {
            energie = Math.max(0, energie - 1 / endurance * (0.5F + tension) * (1 + 0.8F * Math.max(0, contre)) * (fuit ? 1.25F : 0.8F));
            entityData.set(ENERGIE, energie);
        }

        // --- au bord
        if (l < 3 || bloque && l < 6 || coince > 40 && l < 14) {
            if (e == null || energie < 0.3F) {
                depart = position();
                entityData.set(FUITE, 0);
                etat(Etat.SORT);
                gerbe(20);
                Peche.son(p, SoundEvents.FISHING_BOBBER_RETRIEVE, 0.6F, 0.8F);
            } else if (!fuit) {   // dernier coup de queue en voyant la berge
                fuit = true;
                phase = 22 + random.nextInt(15);
                entityData.set(FUITE, random.nextBoolean() ? 1 : -1);
                setPos(getX() + loin.x * 0.1, getY(), getZ() + loin.z * 0.1);
            }
        }
    }

    /** Le bout de la canne, à peu près. */
    private static Vec3 bout(Player p) {
        Vec3 d = Vec3.directionFromRotation(0, p.getYRot());
        return p.getEyePosition().add(d.scale(1.5)).add(0, 0.5, 0);
    }

    static final int SORTIE = 34;

    /** La prise pend au bout du fil devant le pêcheur, puis il la prend. */
    private void sortir(Player p) {
        Vec3 d = Vec3.directionFromRotation(0, p.getYRot());
        Vec3 la = p.position().add(d.scale(1.35)).add(0, 1.55, 0);
        float k = Mth.clamp(age / 14F, 0, 1);
        k = k * k * (3 - 2 * k);
        setPos(depart.lerp(la, k).add(0, 0.7 * Mth.sin(Mth.PI * k), 0));
        entityData.set(TENSION, 0.35F);
        if (age < SORTIE) return;
        Espece e = espece();
        ItemStack canneTenue = p.getMainHandItem();
        if (p instanceof ServerPlayer sp) {
            ItemStack s = e == null ? objet().copy() : Peche.poisson(e, grammes, taille(), p);
            if (e != null) {
                Registre.pris(sp, e, grammes, taille(), blockPosition());
                if (!appat().leurre()) appat().perdre(p);
            }
            canneTenue.hurtAndBreak(1, p, EquipmentSlot.MAINHAND);
            Peche.son(p, SoundEvents.ITEM_PICKUP, 0.4F, 0.9F);
            fr.pandoramc.agriculture.Gestes.donner(sp, s);
            p.awardStat(net.minecraft.stats.Stats.FISH_CAUGHT);
        }
        fin();
    }

    private void gerbe(int n) {
        if (level() instanceof ServerLevel m) {
            m.sendParticles(ParticleTypes.SPLASH, getX(), surface() + 0.05, getZ(), n, 0.15, 0.02, 0.15, 0.1);
            m.sendParticles(ParticleTypes.BUBBLE, getX(), surface() - 0.2, getZ(), n / 2, 0.15, 0.05, 0.15, 0.05);
        }
    }

    // ---------------------------------------------------------------- divers

    /** Côté client : la dernière fois que le flotteur a tressauté. */
    public int secousse = -100;

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 60) secousse = tickCount;
        else super.handleEntityEvent(id);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> cle) {
        super.onSyncedDataUpdated(cle);
        if (ETAT.equals(cle)) depuis = 0;
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int n) {
        vers = new Vec3(x, y, z);
        pas = etat() == Etat.VOL && depuis < 2 ? 1 : 2;
    }

    @Override
    public void remove(RemovalReason raison) {
        super.remove(raison);
        if (level().isClientSide) CLIENT.remove(entityData.get(PECHEUR), this);
        else if (pecheur != null) SERVEUR.remove(pecheur, this);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double d) {
        return d < 80 * 80;
    }

    @Override
    public boolean canUsePortal(boolean passager) {
        return false;
    }

    @Override
    public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float degats) {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}
}
