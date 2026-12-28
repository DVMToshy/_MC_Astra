package fr.pandoramc.mob;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Un animal qu'on peut apprivoiser, bâti sur le {@link Rat} (même rendu, mêmes comportements à l'état sauvage).
 * Sauvage : il suit les réglages de Systèmes › Mob, et chaque espèce a sa méthode d'apprivoisement ({@link Espece#etapes()}).
 * Apprivoisé : un maître, des ordres, de la faim, de la confiance, de l'énergie, trois qualités héritées de ses
 * parents, et des petits. Un animal d'élevage ({@link Espece#elevage()}) n'a jamais de maître : on l'emmène à la laisse,
 * et n'importe qui le nourrit et le fait se reproduire. Tout se passe côté serveur et se garde dans la sauvegarde ; la fiche est envoyée à la demande.
 *
 * <p>Pour une nouvelle espèce : étendre cette classe, donner {@link #espece()}, {@link #id()}, {@link #colors()},
 * {@link #gestes()} et une ligne dans {@link Mobs#DEFS} avec {@link Adoption#reglages}. Le modèle peut avoir les
 * animations « assis », « dort », « mange » et « morsure ».
 */
public abstract class Adoptable extends Rat implements OwnableEntity {
    /** Distance à laquelle un joueur qui patiente compte, en blocs. */
    public static final double PROCHE = 7;
    /** Distance d'où il vient voir un joueur qui patiente. */
    private static final double REPERE = 16;
    /** Bien nourri et en confiance, un animal adopté est plus solide qu'un sauvage. */
    private static final double SOIGNE = 1.5;
    /** Un petit sauvage sur tant à l'apparition. */
    private static final int CHANCE_PETIT = 8;
    /** Pas de nouvelle naissance au-delà, tout autour : l'élevage ne doit pas étouffer le serveur. */
    private static final int FOULE = 16;
    /** Temps pour présenter les deux parents, en ticks. */
    private static final int ENVIE_TICKS = 60 * 20;

    /** Ce que son maître lui demande ; l'ordre compte, il est envoyé aux clients par sa position. */
    public enum Ordre {
        LIBRE("Libre", "Il vit sa vie autour d'ici"),
        SUIVRE("Suivre", "Il te suit partout"),
        ASSIS("Assis", "Il reste assis et t'attend"),
        GARDE("Garde", "Il attaque les monstres qui approchent d'ici");

        public final String label, desc;

        Ordre(String label, String desc) {
            this.label = label;
            this.desc = desc;
        }
    }

    private static final int MALE = 1, APPRIVOISE = 2, COUVE = 4, DORT = 8;

    private static final EntityDataAccessor<Integer> ETAT = SynchedEntityData.defineId(Adoptable.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ORDRE = SynchedEntityData.defineId(Adoptable.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> ENFANCE = SynchedEntityData.defineId(Adoptable.class, EntityDataSerializers.FLOAT);

    // Pas de valeur de départ sur ce que lit applyStats : le constructeur du Rat l'appelle avant qu'elle soit posée.
    private @Nullable UUID maitre;
    /** Qualités de 1 à 5, tirées à la naissance ; 0 = pas encore tirées. */
    private int force, vitesse, robustesse;

    private String nomMaitre = "";
    private float faim = 70, confiance = 0, energie = 100;
    /** Temps vécu depuis la naissance, en ticks (un animal apparu adulte part de plus loin). */
    private int age = 0;

    // Apprivoisement en cours : un seul joueur à la fois.
    private @Nullable UUID candidat;
    private int etape = 0, fait = 0;
    private long derniereFois = 0;

    /** Le joueur dont il va manger ce qui est au sol, tant qu'il y va. */
    private @Nullable UUID hote;

    private @Nullable BlockPos lieu;
    private long derniereCaresse = -10_000;

    // Reproduction.
    private int envie = 0, repos = 0, gestation = 0;
    private @Nullable CompoundTag pere;
    /** Animal d'élevage : le joueur qui l'a fait se reproduire, à prévenir des naissances. */
    private @Nullable UUID eleveur;

    protected Adoptable(EntityType<? extends Adoptable> type, Level level) {
        super(type, level);
    }

    /** Ce qui rend cette espèce adoptable. */
    public abstract Espece espece();

    /** Appelée une fois par seconde côté serveur, adulte ou petit, sauvage ou non : laine, lait, œufs… */
    protected void production() {}

    /** Une naissance (gestation) ou une éclosion (couvée) : {@code petit} est prêt, juste avant d'arriver dans le monde. */
    protected void naissance(Adoptable petit) {}

    /** Ce que cet animal chasse de lui-même quand il est libre (le chat : rats et mulots). */
    protected boolean proie(LivingEntity cible) {
        return false;
    }

    /** Numéro du geste joué quand il mange, ou -1. */
    protected int gesteManger() {
        return geste("mange");
    }

    /** Numéro du geste joué quand on le caresse, ou -1. */
    protected int gesteCaresse() {
        return geste("content");
    }

    @Override
    protected int gesteAttaque() {
        return geste("morsure");
    }

    /** Numéro du geste de cette animation, ou -1 s'il ne la connaît pas. */
    protected final int geste(String anim) {
        Geste[] list = gestes();
        for (int i = 0; i < list.length; i++) if (list[i].anim().equals(anim)) return i;
        return -1;
    }

    protected final void jouer(int geste) {
        if (geste >= 0) showGeste(geste);
    }

    // ---- données ----

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(ETAT, 0);
        builder.define(ORDRE, 0);
        builder.define(ENFANCE, 0F);
    }

    private boolean etat(int bit) {
        return (entityData.get(ETAT) & bit) != 0;
    }

    private void etat(int bit, boolean on) {
        int v = entityData.get(ETAT);
        entityData.set(ETAT, on ? v | bit : v & ~bit);
    }

    public boolean estMale() {
        return etat(MALE);
    }

    public boolean estApprivoise() {
        return etat(APPRIVOISE);
    }

    /** Animal d'élevage : pas de maître, on l'attrape à la laisse. */
    public final boolean elevage() {
        return espece().elevage();
    }

    /** On peut s'en occuper : le nourrir, le faire se reproduire. */
    private boolean soignable() {
        return elevage() || estApprivoise();
    }

    /** On lui a donné envie de se reproduire. */
    protected final boolean enChaleur() {
        return envie > 0;
    }

    public boolean estPetit() {
        return enfance() > 0F;
    }

    public Ordre ordre() {
        return Ordre.values()[Mth.clamp(entityData.get(ORDRE), 0, Ordre.values().length - 1)];
    }

    @Override
    public float enfance() {
        return entityData.get(ENFANCE);
    }

    public float faim() {
        return faim;
    }

    public float confiance() {
        return confiance;
    }

    public float energie() {
        return energie;
    }

    @Override
    public @Nullable UUID getOwnerUUID() {
        return maitre;
    }

    /** Son maître s'il est connecté et dans le même monde, sinon null. */
    public @Nullable ServerPlayer maitrePresent() {
        return maitre != null && level().getPlayerByUUID(maitre) instanceof ServerPlayer p && p.isAlive() && !p.isSpectator() ? p : null;
    }

    private int reglage(String cle) {
        return Mobs.get(id(), Adoption.CLE + cle);
    }

    /** Réglage en minutes, rendu en ticks. */
    private int minutes(String cle) {
        return reglage(cle) * 60 * 20;
    }

    // ---- qualités, taille ----

    @Override
    protected double facteur(String reglage) {
        if (force == 0) return 1;
        return switch (reglage) {
            case "morsure" -> 0.7 + 0.1 * force;
            case "course" -> 0.85 + 0.05 * vitesse;
            case "vie" -> (0.7 + 0.1 * robustesse) * (estPetit() ? 0.5 : 1) * (estApprivoise() ? SOIGNE : 1);
            default -> 1;
        };
    }

    @Override
    protected double tailleAge() {
        return (1 - 0.55 * enfance()) * (estMale() ? 1.04 : 0.97);
    }

    private void tirerQualites(@Nullable CompoundTag mere, @Nullable CompoundTag pere) {
        force = qualite(mere, pere, "Force");
        vitesse = qualite(mere, pere, "Vitesse");
        robustesse = qualite(mere, pere, "Robustesse");
    }

    /** Entre celles de ses parents, avec un petit écart ; un animal sauvage est moyen (deux dés). */
    private int qualite(@Nullable CompoundTag mere, @Nullable CompoundTag pere, String cle) {
        if (mere == null || pere == null) return (random.nextInt(5) + random.nextInt(5)) / 2 + 1;
        int a = mere.getInt(cle), b = pere.getInt(cle), v = random.nextBoolean() ? a : b;
        int hasard = random.nextInt(10);
        return Mth.clamp(v + (hasard < 2 ? 1 : hasard < 4 ? -1 : 0), 1, 5);
    }

    @Override
    public @Nullable SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                                  MobSpawnType spawnType, @Nullable SpawnGroupData spawnGroupData) {
        SpawnGroupData data = super.finalizeSpawn(level, difficulty, spawnType, spawnGroupData);
        etat(MALE, random.nextBoolean());
        tirerQualites(null, null);
        boolean petit = Zones.blockable(spawnType) && random.nextInt(CHANCE_PETIT) == 0;
        age = petit ? 0 : minutes("croissance") * (1 + random.nextInt(4));
        majAge();
        applyStats();
        setHealth(getMaxHealth());
        return data;
    }

    /** Met à jour l'enfance (et la taille) d'après l'âge. */
    private void majAge() {
        float avant = enfance();
        // Par pas de 1/40 : la taille n'est renvoyée aux joueurs que de temps en temps.
        float now = (float) Math.ceil(40 * Mth.clamp(1F - age / (float) Math.max(1, minutes("croissance")), 0F, 1F)) / 40F;
        if (now == avant) return;
        entityData.set(ENFANCE, now);
        if (avant > 0F && now == 0F) applyStats();
        else applySize();
    }

    @Override
    public void applyStats() {
        super.applyStats();
        // Appelé aussi par le constructeur du Rat, avant que l'espèce ait ses réglages en place.
        if (!level().isClientSide && force != 0) majAge();
    }

    // ---- sauvegarde ----

    private CompoundTag qualites() {
        CompoundTag t = new CompoundTag();
        t.putInt("Force", force);
        t.putInt("Vitesse", vitesse);
        t.putInt("Robustesse", robustesse);
        t.putString("Couleur", colors()[getVariant()]);
        return t;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        CompoundTag t = qualites();
        t.putBoolean("Male", estMale());
        t.putInt("Age", age);
        t.putFloat("Faim", faim);
        t.putFloat("Confiance", confiance);
        t.putFloat("Energie", energie);
        t.putString("Ordre", ordre().name());
        if (maitre != null) {
            t.putUUID("Maitre", maitre);
            t.putString("NomMaitre", nomMaitre);
        }
        if (candidat != null) {
            t.putUUID("Candidat", candidat);
            t.putInt("Etape", etape);
            t.putInt("Fait", fait);
        }
        if (lieu != null) t.putLong("Lieu", lieu.asLong());
        t.putInt("Repos", repos);
        t.putInt("Gestation", gestation);
        if (pere != null) t.put("Pere", pere);
        if (eleveur != null) t.putUUID("Eleveur", eleveur);
        tag.put("Adoption", t);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        CompoundTag t = tag.getCompound("Adoption");
        if (t.isEmpty()) return;
        force = Mth.clamp(t.getInt("Force"), 1, 5);
        vitesse = Mth.clamp(t.getInt("Vitesse"), 1, 5);
        robustesse = Mth.clamp(t.getInt("Robustesse"), 1, 5);
        etat(MALE, t.getBoolean("Male"));
        age = t.getInt("Age");
        faim = t.getFloat("Faim");
        confiance = t.getFloat("Confiance");
        energie = t.getFloat("Energie");
        for (Ordre o : Ordre.values()) if (o.name().equals(t.getString("Ordre"))) entityData.set(ORDRE, o.ordinal());
        maitre = t.hasUUID("Maitre") ? t.getUUID("Maitre") : null;
        nomMaitre = t.getString("NomMaitre");
        etat(APPRIVOISE, maitre != null);
        candidat = t.hasUUID("Candidat") ? t.getUUID("Candidat") : null;
        etape = t.getInt("Etape");
        fait = t.getInt("Fait");
        lieu = t.contains("Lieu") ? BlockPos.of(t.getLong("Lieu")) : null;
        eleveur = t.hasUUID("Eleveur") ? t.getUUID("Eleveur") : null;
        if (elevage() && maitre != null) {
            // Apprivoisé avant la version 0.1.520 : il n'a plus de maître ni d'ordres, mais il reste là.
            eleveur = maitre;
            relacher();
            setPersistenceRequired();
        }
        repos = t.getInt("Repos");
        gestation = t.getInt("Gestation");
        pere = t.contains("Pere") ? t.getCompound("Pere") : null;
        etat(COUVE, gestation > 0 && espece().accouplement().couvee());
        float vie = getHealth();
        applyStats();
        // La vie enregistrée compte telle quelle : applyStats la recalcule à partir d'un maximum pas encore à jour.
        setHealth(Math.min(vie, getMaxHealth()));
    }

    // ---- vie de tous les jours ----

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide || !isAlive()) return;
        age++;
        if (repos > 0) repos--;
        if (envie > 0) envie--;
        // Décalé d'un animal à l'autre pour que tout un élevage ne travaille pas au même tick.
        if ((tickCount + getId()) % 20 == 0) seconde();
    }

    private void seconde() {
        if (estPetit()) majAge();
        production();
        if (elevage()) paitre();
        else if (estApprivoise()) vivre();
        else patienter();
        if (gestation > 0) {
            gestation -= 20;
            if (gestation <= 0) mettreBas();
        }
    }

    /** Animal d'élevage : sur l'herbe il se nourrit seul, ailleurs il compte sur nous. Affamé, il ne donne plus rien mais n'en meurt pas. */
    private void paitre() {
        float pas = 100F / Math.max(1, reglage("faim") * 60);
        boolean pre = level().getBlockState(getOnPos()).is(Blocks.GRASS_BLOCK);
        faim = Mth.clamp(faim + (pre ? 2 * pas : -pas), 0, 100);
        if (faim > 50 && tickCount % 200 < 20) heal(1F);
    }

    private void vivre() {
        ServerPlayer present = maitrePresent();
        boolean couche = ordre() == Ordre.ASSIS || etat(DORT) || etat(COUVE);
        energie = Mth.clamp(energie + (couche ? 0.5F : getNavigation().isDone() ? 0.1F : -0.08F), 0, 100);
        // Épuisé, il se couche là où il est ; reposé, il se relève.
        if (etat(DORT) ? energie >= 60 || getTarget() != null : energie <= 5 && getTarget() == null) etat(DORT, !etat(DORT));
        if (present == null && (maitre == null || level().getServer().getPlayerList().getPlayer(maitre) == null)) return;
        // Il n'a faim que quand son maître est connecté : on ne retrouve pas son animal parti après une absence.
        faim = Math.max(0, faim - 100F / Math.max(1, reglage("faim") * 60));
        if (faim > 50 && tickCount % 200 < 20) heal(1F);
        if (faim <= 0) {
            confiance -= 0.05F;
            if (confiance <= 0) {
                dire(nom() + " avait trop faim : il est parti.", ChatFormatting.RED);
                relacher();
            }
        } else if (present != null && faim > 60 && distanceToSqr(present) < 100) {
            confiance = Math.min(100, confiance + 0.01F);
        }
    }

    /** Un petit cœur au-dessus de lui, visible par tous. */
    protected void coeur(int nombre) {
        if (level() instanceof ServerLevel l) {
            l.sendParticles(ParticleTypes.HEART, getX(), getY() + getBbHeight() + 0.2, getZ(), nombre, getBbWidth() * 0.4, 0.1, getBbWidth() * 0.4, 0);
        }
    }

    private void dire(String texte, ChatFormatting couleur) {
        UUID qui = maitre != null ? maitre : eleveur;
        if (qui != null && level().getServer() != null) {
            ServerPlayer p = level().getServer().getPlayerList().getPlayer(qui);
            if (p != null) p.sendSystemMessage(Component.literal(texte).withStyle(couleur));
        }
    }

    /** Son nom, ou celui de son espèce. */
    public String nom() {
        return hasCustomName() ? getCustomName().getString() : nomEspece();
    }

    public String nomEspece() {
        return estPetit() ? espece().petit() : estMale() ? espece().male() : espece().femelle();
    }

    @Override
    public boolean collier() {
        return estApprivoise();
    }

    @Override
    public @Nullable String poseTenue() {
        if (etat(DORT)) return "dort";
        return etat(COUVE) || estApprivoise() && ordre() == Ordre.ASSIS ? "assis" : null;
    }

    // ---- clics ----

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        ItemStack stack = player.getItemInHand(hand);
        if (!stack.isEmpty() && !connu(stack)) return super.mobInteract(player, hand);
        // Le bras bouge chez tout le monde.
        if (!(player instanceof ServerPlayer p)) return InteractionResult.SUCCESS;
        if (stack.isEmpty() && p.isShiftKeyDown() && !(!estApprivoise() && attend(Espece.Action.CARESSER) && confianceDe(p))) Adoption.envoyer(p, this, true);
        else if (soignable()) soigner(p, stack);
        else approcher(p, stack);
        return InteractionResult.SUCCESS;
    }

    /** Cet item sert à quelque chose avec lui : nourriture, reproduction ou étape d'apprivoisement. */
    private boolean connu(ItemStack stack) {
        if (stack.is(espece().nourriture()) || stack.is(espece().accouplement().nourriture())) return true;
        for (Espece.Etape e : espece().etapes()) if (e.objet() != null && stack.is(e.objet())) return true;
        return false;
    }

    private static void info(ServerPlayer p, String texte) {
        p.displayClientMessage(Component.literal(texte), true);
    }

    /** Apprivoisé, ou animal d'élevage : nourrir, caresser, accoupler. */
    private void soigner(ServerPlayer p, ItemStack stack) {
        boolean sien = p.getUUID().equals(maitre);
        if (stack.isEmpty()) {
            jouer(gesteCaresse());
            if (elevage() && !isLeashed()) info(p, "Une laisse en main, clic droit pour l'attraper.");
            long now = level().getGameTime();
            if (now - derniereCaresse > 20 * 20) {
                derniereCaresse = now;
                if (sien) confiance = Math.min(100, confiance + 2);
                coeur(2);
            }
            return;
        }
        Espece.Accouplement a = espece().accouplement();
        // Le repas passe avant la reproduction quand le même item sert aux deux.
        boolean mange = stack.is(espece().nourriture()) && (faim < 90 || getHealth() < getMaxHealth());
        if (!mange && stack.is(a.nourriture())) {
            String refus = refusAccouplement(p, sien);
            if (refus != null) {
                info(p, refus);
                return;
            }
            stack.consume(1, p);
            manger();
            envie = ENVIE_TICKS;
            if (elevage()) eleveur = p.getUUID();
            coeur(5);
            info(p, nom() + " cherche un partenaire.");
            return;
        }
        if (!mange) {
            info(p, nom() + " n'a plus faim.");
            return;
        }
        stack.consume(1, p);
        nourrir(25, sien);
    }

    /** Il mange quelque chose : {@code apport} points de faim, un peu de vie. */
    protected void nourrir(int apport, boolean parMaitre) {
        manger();
        faim = Math.min(100, faim + apport);
        heal(3F);
        if (parMaitre) confiance = Math.min(100, confiance + 2);
    }

    /** Le geste et le bruit de manger. */
    protected void manger() {
        getNavigation().stop();
        jouer(gesteManger());
        playSound(SoundEvents.GENERIC_EAT, 0.6F, getVoicePitch());
    }

    // ---- apprivoisement ----

    /** Son apprivoisement est possible (réglage « Adoptable »). */
    public boolean adoptable() {
        return !elevage() && reglage("actif") != 0;
    }

    /** L'étape où il en est, ou null (déjà apprivoisé, ou pas adoptable). */
    public Espece.@Nullable Etape etape() {
        List<Espece.Etape> list = espece().etapes();
        return estApprivoise() || !adoptable() || etape >= list.size() ? null : list.get(etape);
    }

    private boolean attend(Espece.Action action) {
        Espece.Etape e = etape();
        return e != null && e.action() == action;
    }

    private boolean confianceDe(Player p) {
        return p.getUUID().equals(candidat);
    }

    /** Combien de fois il faut faire cette étape, avec le réglage « Effort ». */
    private int fois(Espece.Etape e) {
        return Math.max(1, Math.round(e.fois() * reglage("effort") / 100F));
    }

    /** Ce joueur peut continuer : c'est lui qui a commencé, ou l'autre a laissé tomber depuis deux minutes. */
    private boolean peutTenter(Player p) {
        if (candidat == null || confianceDe(p)) return true;
        return level().getGameTime() - derniereFois > 2 * 60 * 20;
    }

    /** Clic droit sur un animal sauvage. */
    private void approcher(ServerPlayer p, ItemStack stack) {
        Espece.Etape e = etape();
        if (e == null) {
            info(p, "Cet animal ne se laisse pas apprivoiser.");
            return;
        }
        if (!peutTenter(p)) {
            info(p, "Il commence à faire confiance à quelqu'un d'autre.");
            return;
        }
        boolean bon = switch (e.action()) {
            case DONNER -> !stack.isEmpty() && stack.is(e.objet());
            case CARESSER -> stack.isEmpty();
            default -> false;
        };
        if (!bon) {
            info(p, e.texte());
            return;
        }
        if (!e.condition().ok(this, p)) {
            info(p, e.refus());
            return;
        }
        if (confianceDe(p) && fait > 0 && level().getGameTime() - derniereFois < e.delai() * 20L) {
            info(p, "Laisse-lui un peu de temps.");
            return;
        }
        if (e.action() == Espece.Action.DONNER) {
            stack.consume(1, p);
            manger();
        } else {
            jouer(gesteCaresse());
        }
        avancer(p, 1);
    }

    /** Étape « patienter » : le joueur le plus proche qui remplit la condition gagne une seconde. */
    private void patienter() {
        Espece.Etape e = etape();
        if (e == null || e.action() != Espece.Action.PATIENTER) return;
        ServerPlayer p = patient(e, PROCHE);
        if (p != null) avancer(p, 1);
    }

    private @Nullable ServerPlayer patient(Espece.Etape e, double rayon) {
        for (Player q : level().players()) {
            if (q instanceof ServerPlayer p && p.isAlive() && !p.isSpectator() && distanceToSqr(p) < rayon * rayon
                    && peutTenter(p) && e.condition().ok(this, p) && hasLineOfSight(p)) return p;
        }
        return null;
    }

    /** L'étape en cours avance de {@code n} grâce à ce joueur ; à la dernière, il est adopté. */
    public void avancer(ServerPlayer p, int n) {
        Espece.Etape e = etape();
        if (e == null || !peutTenter(p)) return;
        if (!confianceDe(p)) {
            candidat = p.getUUID();
            // Un autre joueur reprend au début, avec ce qu'il vient de faire si c'est la bonne étape.
            if (etape > 0) {
                etape = 0;
                fait = 0;
                derniereFois = level().getGameTime();
                info(p, espece().etapes().get(0).texte());
                return;
            }
            fait = 0;
        }
        derniereFois = level().getGameTime();
        fait += n;
        int total = fois(e);
        if (fait < total) {
            info(p, (e.action() == Espece.Action.PATIENTER ? "Il t'observe… " : "Il prend confiance… ") + fait + " / " + total);
            return;
        }
        fait = 0;
        etape++;
        coeur(2);
        if (etape < espece().etapes().size()) {
            info(p, espece().etapes().get(etape).texte());
            return;
        }
        adopter(p);
        confiance = 40;
        coeur(7);
        p.sendSystemMessage(Component.literal(nomEspece() + " adopté" + (estMale() || estPetit() ? "" : "e")
                + " ! Maj + clic droit, main vide, pour ouvrir sa fiche.").withStyle(ChatFormatting.GREEN));
    }

    /** Il recommence à se méfier (coup reçu…). */
    protected void perdreConfiance() {
        candidat = null;
        etape = 0;
        fait = 0;
    }

    /** Il a maintenant ce maître. */
    public void adopter(ServerPlayer p) {
        maitre = p.getUUID();
        nomMaitre = p.getGameProfile().getName();
        perdreConfiance();
        etat(APPRIVOISE, true);
        entityData.set(ORDRE, Ordre.SUIVRE.ordinal());
        lieu = blockPosition();
        setTarget(null);
        getNavigation().stop();
        setPersistenceRequired();
        applyStats();
    }

    /** Il redevient sauvage. */
    public void relacher() {
        maitre = null;
        nomMaitre = "";
        confiance = 0;
        faim = Math.max(faim, 50);
        etat(APPRIVOISE, false);
        etat(DORT, false);
        entityData.set(ORDRE, 0);
        lieu = null;
        setTarget(null);
        applyStats();
    }

    void ordonner(String nom) {
        for (Ordre o : Ordre.values()) {
            if (!o.name().equals(nom) || o == Ordre.GARDE && !espece().garde()) continue;
            entityData.set(ORDRE, o.ordinal());
            lieu = blockPosition();
            etat(DORT, false);
            getNavigation().stop();
            setTarget(null);
        }
    }

    void nommer(String nom) {
        String propre = nom.replaceAll("[\\p{Cntrl}§]", "").trim();
        if (propre.length() > 24) propre = propre.substring(0, 24);
        setCustomName(propre.isEmpty() ? null : Component.literal(propre));
    }

    /** Le joueur à qui on peut le confier : le plus proche de lui, à part son maître. */
    private @Nullable ServerPlayer autreJoueur() {
        return (ServerPlayer) level().players().stream()
                .filter(q -> q instanceof ServerPlayer && q.isAlive() && !q.isSpectator() && !q.getUUID().equals(maitre) && distanceToSqr(q) < 64)
                .min(Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
    }

    void confier() {
        ServerPlayer p = autreJoueur();
        if (p == null) return;
        String ancien = nomMaitre;
        dire(nom() + " est maintenant avec " + p.getGameProfile().getName() + ".", ChatFormatting.GRAY);
        adopter(p);
        // Il connaît moins son nouveau maître.
        confiance = Math.min(confiance, 40);
        p.sendSystemMessage(Component.literal(ancien + " t'a confié " + nom() + ".").withStyle(ChatFormatting.GREEN));
    }

    // ---- coups reçus, coups donnés ----

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean touche = super.hurt(source, amount);
        if (touche && !level().isClientSide) {
            etat(DORT, false);
            if (source.getEntity() instanceof Player p) {
                if (p.getUUID().equals(maitre)) confiance = Math.max(1, confiance - 10);
                else if (!estApprivoise() && confianceDe(p)) perdreConfiance();
            }
            // Une couvée dérangée est perdue.
            if (etat(COUVE)) {
                gestation = 0;
                pere = null;
                etat(COUVE, false);
                dire(nom() + " a été dérangée : sa couvée est perdue.", ChatFormatting.RED);
            }
        }
        return touche;
    }

    @Override
    public void die(DamageSource source) {
        if (!level().isClientSide && !isRemoved() && !dead && maitre != null) dire(nom() + " est mort.", ChatFormatting.RED);
        super.die(source);
    }

    /** Ceux qu'il n'attaque jamais. */
    protected boolean epargne(LivingEntity e) {
        if (e.getUUID().equals(maitre)) return true;
        if (maitre != null && e instanceof OwnableEntity o && maitre.equals(o.getOwnerUUID())) return true;
        if (estApprivoise()) return e instanceof Player p && !(maitrePresent() instanceof ServerPlayer m && m.canHarmPlayer(p));
        return e instanceof Player p && rassure(p);
    }

    /** Ce joueur ne lui fait pas peur : son maître, ou celui qui s'y prend bien pour l'apprivoiser. */
    protected boolean rassure(Player p) {
        if (estApprivoise()) return true;
        Espece.Etape e = etape();
        if (e == null || p.isSprinting() || !peutTenter(p)) return false;
        // Attiré par ce que ce joueur lui a jeté : tant qu'on ne lui fonce pas dessus, la faim l'emporte sur la peur.
        if (p.getUUID().equals(hote) && distanceToSqr(p) > 1.5 * 1.5) return true;
        return confianceDe(p) && level().getGameTime() - derniereFois < 2 * 60 * 20 || p instanceof ServerPlayer sp && p.isShiftKeyDown() && e.condition().ok(this, sp);
    }

    // ---- reproduction ----

    /** Pourquoi il ne peut pas se reproduire maintenant, ou null. */
    private @Nullable String refusAccouplement(ServerPlayer p, boolean sien) {
        if (!sien && !elevage()) return "Seul son maître peut le faire se reproduire.";
        if (estPetit()) return nom() + " est encore trop jeune.";
        if (gestation > 0) return espece().accouplement().couvee() ? nom() + " couve déjà." : nom() + " attend déjà des petits.";
        if (repos > 0) return nom() + " doit se reposer encore " + duree(repos) + ".";
        if (confiance < 60 && !elevage()) return "Il ne te fait pas encore assez confiance.";
        if (faim < 50) return nom() + " a trop faim.";
        if (!espece().accouplement().condition().ok(this, p)) return espece().accouplement().refus();
        return null;
    }

    private static String duree(int ticks) {
        int min = Math.max(1, (ticks + 1199) / 1200);
        return min < 60 ? min + " min" : min / 60 + " h " + String.format("%02d", min % 60);
    }

    private boolean compatible(Adoptable o) {
        return o != this && o.getType() == getType() && o.isAlive() && o.envie > 0 && o.estMale() != estMale() && o.gestation <= 0;
    }

    private void saillir(Adoptable partenaire) {
        Adoptable mere = estMale() ? partenaire : this, pere = estMale() ? this : partenaire;
        for (Adoptable a : List.of(mere, pere)) {
            a.envie = 0;
            a.repos = a.minutes("repos");
            a.coeur(5);
        }
        mere.pere = pere.qualites();
        mere.gestation = mere.minutes("gestation");
        mere.repos += mere.gestation;
        mere.setPersistenceRequired();
        boolean couvee = espece().accouplement().couvee();
        mere.etat(COUVE, couvee);
        mere.dire(couvee ? mere.nom() + " s'est mise à couver." : mere.nom() + " attend des petits.", ChatFormatting.GREEN);
    }

    private void mettreBas() {
        gestation = 0;
        etat(COUVE, false);
        CompoundTag autre = pere;
        pere = null;
        if (!(level() instanceof ServerLevel l)) return;
        int max = Math.max(espece().accouplement().porteeMin(), reglage("petits"));
        int min = Math.min(espece().accouplement().porteeMin(), reglage("petits"));
        int nombre = Math.min(min + random.nextInt(max - min + 1),
                FOULE - l.getEntities(this, getBoundingBox().inflate(16), e -> e.getType() == getType()).size());
        int nes = 0;
        for (int i = 0; i < nombre; i++) {
            if (!(getType().create(l) instanceof Adoptable petit)) continue;
            petit.moveTo(getX() + random.nextDouble() - 0.5, getY(), getZ() + random.nextDouble() - 0.5, random.nextFloat() * 360F, 0F);
            if (!l.noCollision(petit)) petit.moveTo(getX(), getY(), getZ(), random.nextFloat() * 360F, 0F);
            petit.finalizeSpawn(l, l.getCurrentDifficultyAt(blockPosition()), MobSpawnType.BREEDING, null);
            petit.tirerQualites(qualites(), autre == null ? qualites() : autre);
            String couleur = autre == null || random.nextBoolean() ? colors()[getVariant()] : autre.getString("Couleur");
            for (int c = 0; c < colors().length; c++) if (colors()[c].equals(couleur)) petit.setVariant(c);
            petit.age = 0;
            petit.maitre = maitre;
            petit.nomMaitre = nomMaitre;
            petit.confiance = maitre == null ? 0 : 60;
            petit.etat(APPRIVOISE, maitre != null);
            petit.lieu = blockPosition();
            petit.setPersistenceRequired();
            petit.applyStats();
            petit.setHealth(petit.getMaxHealth());
            naissance(petit);
            l.addFreshEntity(petit);
            nes++;
        }
        coeur(5);
        dire(nes == 0 ? "Il y a trop d'animaux ici : la portée de " + nom() + " n'a pas survécu."
                : nom() + (nes == 1 ? " a eu un petit !" : " a eu " + nes + " petits !"), nes == 0 ? ChatFormatting.RED : ChatFormatting.GREEN);
    }

    // ---- fiche ----

    /** Tout ce que la fiche montre à ce joueur. */
    CompoundTag fiche(ServerPlayer p) {
        CompoundTag t = qualites();
        boolean sien = p.getUUID().equals(maitre);
        t.putString("Nom", hasCustomName() ? getCustomName().getString() : "");
        t.putString("Espece", nomEspece());
        t.putBoolean("Male", estMale());
        t.putBoolean("Petit", estPetit());
        t.putString("Age", duree(age));
        t.putFloat("Vie", getHealth());
        t.putFloat("VieMax", getMaxHealth());
        t.putBoolean("Apprivoise", estApprivoise());
        t.putBoolean("Elevage", elevage());
        t.putBoolean("Sien", elevage() || sien || maitre != null && fr.pandoramc.content.ItemEditsNetwork.canEdit(p));
        t.putString("Maitre", nomMaitre);
        if (elevage()) t.putString("Laisse", getLeashHolder() instanceof Player q ? q.getGameProfile().getName() : isLeashed() ? "Attaché" + (estMale() ? "" : "e") : "Non");
        if (soignable()) {
            t.putFloat("Faim", faim);
            t.putFloat("Confiance", confiance);
            t.putFloat("Energie", energie);
            t.putInt("Ordre", ordre().ordinal());
            t.putBoolean("Garde", espece().garde());
            t.putString("Mange", espece().nomNourriture());
            t.putString("Methode", espece().accouplement().texte());
            String statut = gestation > 0 ? (espece().accouplement().couvee() ? "Couve encore " : "Attend des petits, encore ") + duree(gestation)
                    : envie > 0 ? "Cherche un partenaire" : estPetit() ? "Adulte dans " + duree(minutes("croissance") - age)
                    : repos > 0 ? "Se repose encore " + duree(repos) : "Prêt" + (estMale() ? "" : "e") + " à se reproduire";
            t.putString("Portee", statut);
            ServerPlayer autre = autreJoueur();
            t.putString("Autre", autre == null ? "" : autre.getGameProfile().getName());
        } else {
            t.putBoolean("Adoptable", adoptable());
            // On ne montre que les étapes déjà faites et celle en cours.
            boolean mien = confianceDe(p);
            int n = mien ? etape : 0;
            t.putInt("Etapes", espece().etapes().size());
            for (int i = 0; i <= n && i < espece().etapes().size(); i++) t.putString("Etape" + i, espece().etapes().get(i).texte());
            t.putInt("Etape", n);
            t.putInt("Fait", mien ? fait : 0);
            if (n < espece().etapes().size()) t.putInt("Fois", fois(espece().etapes().get(n)));
            t.putBoolean("Pris", !peutTenter(p));
        }
        return t;
    }

    // ---- comportements ----

    @Override
    protected void registerGoals() {
        brain().spare = this::epargne;
        brain().calme = this::rassure;
        if (!estApprivoise()) {
            super.registerGoals();
            goalSelector.addGoal(3, new MangerAuSolGoal());
            if (elevage()) {
                goalSelector.addGoal(1, new ResterGoal());
                goalSelector.addGoal(3, new PartenaireGoal());
            } else {
                goalSelector.addGoal(3, new VenirVoirGoal());
            }
            return;
        }
        brain().reload();
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new ResterGoal());
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.0, true) {
            @Override
            public boolean canUse() {
                return brain().validTarget(getTarget()) && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return brain().validTarget(getTarget()) && super.canContinueToUse();
            }
        });
        goalSelector.addGoal(3, new PartenaireGoal());
        goalSelector.addGoal(3, new MangerAuSolGoal());
        goalSelector.addGoal(4, new SuivreGoal());
        goalSelector.addGoal(5, gesteGoal());
        goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, allureMarche()) {
            @Override
            protected @Nullable Vec3 getPosition() {
                Vec3 v = super.getPosition();
                // Libre ou de garde, il ne s'éloigne pas de l'endroit où on l'a laissé.
                return v == null || lieu == null || ordre() == Ordre.SUIVRE || v.distanceToSqr(lieu.getCenter()) < 12 * 12 ? v : lieu.getBottomCenter();
            }
        });
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 8F));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new CibleGoal());
    }

    private boolean immobile() {
        return ordre() == Ordre.ASSIS || etat(DORT) || etat(COUVE);
    }

    /** Assis, endormi ou en train de couver : il ne bouge pas. */
    private class ResterGoal extends Goal {
        ResterGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return immobile();
        }

        @Override
        public void start() {
            getNavigation().stop();
        }
    }

    /** Il suit son maître ; trop loin derrière, il le rejoint d'un coup. */
    private class SuivreGoal extends Goal {
        private int recalcul = 0;

        SuivreGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            ServerPlayer m = maitrePresent();
            return ordre() == Ordre.SUIVRE && m != null && distanceToSqr(m) > 5 * 5;
        }

        @Override
        public boolean canContinueToUse() {
            ServerPlayer m = maitrePresent();
            return ordre() == Ordre.SUIVRE && m != null && distanceToSqr(m) > 2.5 * 2.5;
        }

        @Override
        public void start() {
            recalcul = 0;
        }

        @Override
        public void stop() {
            getNavigation().stop();
        }

        @Override
        public void tick() {
            ServerPlayer m = maitrePresent();
            if (m == null) return;
            getLookControl().setLookAt(m, 10F, getMaxHeadXRot());
            if (--recalcul > 0) return;
            recalcul = adjustedTickDelay(10);
            double d = distanceToSqr(m);
            if (d > 20 * 20) rejoindre(m);
            else getNavigation().moveTo(m, d > 8 * 8 ? 1.0 : Math.min(1.0, allureMarche() * 1.4));
        }
    }

    private void rejoindre(ServerPlayer m) {
        if (isLeashed() || isPassenger()) return;
        for (int i = 0; i < 12; i++) {
            BlockPos p = m.blockPosition().offset(random.nextInt(7) - 3, random.nextInt(3) - 1, random.nextInt(7) - 3);
            if (p.closerToCenterThan(m.position(), 1.8) || !level().getBlockState(p.below()).isFaceSturdy(level(), p.below(), net.minecraft.core.Direction.UP)) continue;
            Vec3 v = p.getBottomCenter();
            if (!level().getFluidState(p).isEmpty() || !level().noCollision(this, getBoundingBox().move(v.subtract(position())))) continue;
            moveTo(v.x, v.y, v.z, getYRot(), getXRot());
            getNavigation().stop();
            return;
        }
    }

    /** Il cherche un partenaire disponible et reste un moment avec lui. */
    private class PartenaireGoal extends Goal {
        private @Nullable Adoptable autre;
        private int ensemble;

        PartenaireGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (envie <= 0 || getRandom().nextInt(reducedTickDelay(10)) != 0) return false;
            autre = level().getEntitiesOfClass(Adoptable.class, getBoundingBox().inflate(12), Adoptable.this::compatible).stream()
                    .min(Comparator.comparingDouble(Adoptable.this::distanceToSqr)).orElse(null);
            return autre != null;
        }

        @Override
        public boolean canContinueToUse() {
            return envie > 0 && autre != null && compatible(autre) && distanceToSqr(autre) < 20 * 20;
        }

        @Override
        public void start() {
            ensemble = 0;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            getLookControl().setLookAt(autre, 10F, getMaxHeadXRot());
            double pres = 1.0 + getBbWidth() + autre.getBbWidth();
            if (distanceToSqr(autre) > pres * pres) {
                if (tickCount % 10 == 0) getNavigation().moveTo(autre, allureMarche());
                return;
            }
            getNavigation().stop();
            if (++ensemble % 20 == 0) coeur(1);
            // Un seul des deux conclut : la femelle.
            if (ensemble >= 60 && !estMale()) saillir(autre);
        }
    }

    /** Il va manger ce qu'on lui a jeté au sol (étape « jeter », ou repas d'un animal dont on s'occupe et qui a faim). */
    private class MangerAuSolGoal extends Goal {
        private @Nullable ItemEntity plat;
        private int reste;

        MangerAuSolGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        private boolean bon(ItemEntity item) {
            if (!item.isAlive() || item.getItem().isEmpty() || !item.onGround()) return false;
            if (soignable()) return faim < 70 && item.getItem().is(espece().nourriture());
            Espece.Etape e = etape();
            return e != null && e.action() == Espece.Action.JETER && item.getItem().is(e.objet())
                    && item.getOwner() instanceof ServerPlayer p && peutTenter(p) && e.condition().ok(Adoptable.this, p);
        }

        @Override
        public boolean canUse() {
            if (immobile() || getRandom().nextInt(reducedTickDelay(10)) != 0) return false;
            if (soignable() ? faim >= 70 : !attend(Espece.Action.JETER)) return false;
            plat = level().getEntitiesOfClass(ItemEntity.class, getBoundingBox().inflate(12, 4, 12), this::bon).stream()
                    .min(Comparator.comparingDouble(Adoptable.this::distanceToSqr)).orElse(null);
            return plat != null;
        }

        @Override
        public boolean canContinueToUse() {
            return reste > 0 && plat != null && bon(plat);
        }

        @Override
        public void start() {
            reste = 300;
            hote = plat.getOwner() instanceof Player p ? p.getUUID() : null;
        }

        @Override
        public void stop() {
            hote = null;
            getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            reste--;
            getLookControl().setLookAt(plat, 30F, getMaxHeadXRot());
            double pres = 1.2 + getBbWidth() * 0.6;
            if (distanceToSqr(plat) > pres * pres) {
                if (reste % 10 == 0) getNavigation().moveTo(plat, allureMarche());
                return;
            }
            ItemStack stack = plat.getItem().copy();
            stack.shrink(1);
            if (stack.isEmpty()) plat.discard();
            else plat.setItem(stack);
            if (soignable()) {
                nourrir(25, false);
            } else {
                manger();
                if (plat.getOwner() instanceof ServerPlayer p) avancer(p, 1);
            }
            // Il finit sa bouchée avant de passer à la suivante.
            reste = 0;
        }
    }

    /** Étape « patienter » : il s'approche doucement du joueur qui l'attend sans le brusquer. */
    private class VenirVoirGoal extends Goal {
        private @Nullable ServerPlayer p;

        VenirVoirGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            Espece.Etape e = etape();
            if (e == null || e.action() != Espece.Action.PATIENTER || getRandom().nextInt(reducedTickDelay(10)) != 0) return false;
            p = patient(e, REPERE);
            return p != null;
        }

        @Override
        public boolean canContinueToUse() {
            Espece.Etape e = etape();
            return e != null && e.action() == Espece.Action.PATIENTER && p != null && p == patient(e, REPERE);
        }

        @Override
        public void stop() {
            getNavigation().stop();
        }

        @Override
        public void tick() {
            getLookControl().setLookAt(p, 20F, getMaxHeadXRot());
            if (distanceToSqr(p) > 2.5 * 2.5) {
                if (getNavigation().isDone()) getNavigation().moveTo(p, allureMarche() * 0.8);
            } else {
                getNavigation().stop();
            }
        }
    }

    /** Qui attaquer : celui qui s'en prend à son maître, celui que son maître attaque, un monstre près du lieu gardé, ou sa proie. */
    private class CibleGoal extends Goal {
        private @Nullable LivingEntity cible;
        private int vuAttaque = -1, vuDefense = -1;

        CibleGoal() {
            setFlags(EnumSet.of(Flag.TARGET));
        }

        private boolean valable(@Nullable LivingEntity e) {
            return e != null && e != Adoptable.this && e.level() == level() && !epargne(e) && brain().validTarget(e) && distanceToSqr(e) < 24 * 24;
        }

        @Override
        public boolean canUse() {
            if (estPetit() || immobile()) return false;
            cible = null;
            if (espece().garde() && reglage("defense") != 0) {
                ServerPlayer m = maitrePresent();
                if (m != null && ordre() == Ordre.SUIVRE && distanceToSqr(m) < 24 * 24) {
                    if (m.getLastHurtByMobTimestamp() != vuDefense && valable(m.getLastHurtByMob())) {
                        vuDefense = m.getLastHurtByMobTimestamp();
                        cible = m.getLastHurtByMob();
                    } else if (m.getLastHurtMobTimestamp() != vuAttaque && valable(m.getLastHurtMob())) {
                        vuAttaque = m.getLastHurtMobTimestamp();
                        cible = m.getLastHurtMob();
                    }
                }
            }
            if (cible == null && valable(getLastHurtByMob()) && tickCount - getLastHurtByMobTimestamp() < 100) cible = getLastHurtByMob();
            if (cible == null && getRandom().nextInt(reducedTickDelay(20)) == 0) {
                if (ordre() == Ordre.GARDE && lieu != null) cible = proche(e -> e instanceof Enemy && e.distanceToSqr(lieu.getCenter()) < 16 * 16, 16);
                else if (ordre() != Ordre.SUIVRE) cible = proche(Adoptable.this::proie, 10);
            }
            return cible != null;
        }

        private @Nullable LivingEntity proche(java.util.function.Predicate<LivingEntity> test, double rayon) {
            return level().getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(rayon, 5, rayon),
                            e -> test.test(e) && valable(e) && hasLineOfSight(e)).stream()
                    .min(Comparator.comparingDouble(Adoptable.this::distanceToSqr)).orElse(null);
        }

        @Override
        public void start() {
            setTarget(cible);
        }

        @Override
        public boolean canContinueToUse() {
            if (!valable(getTarget()) || immobile()) return false;
            // Il n'abandonne pas son poste pour courir après sa cible.
            return ordre() == Ordre.SUIVRE || lieu == null || distanceToSqr(lieu.getCenter()) < 28 * 28;
        }

        @Override
        public void stop() {
            setTarget(null);
        }
    }

    /** Une proie attrapée le nourrit. */
    @Override
    public boolean killedEntity(ServerLevel level, LivingEntity cible) {
        if (estApprivoise() && proie(cible)) faim = Math.min(100, faim + 20);
        return super.killedEntity(level, cible);
    }
}
