package fr.pandoramc.mob;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Un animal d'élevage : mouton, chèvre, vache, cochon, poule ou dindon, voir {@link Elevage}. Il broute ou picore,
 * suit celui qui tient sa nourriture, et donne laine, lait ou œufs. Mâle, femelle et petit n'ont pas la même silhouette.
 */
public class Betail extends Adoptable {
    private static final EntityDataAccessor<Boolean> TONDU = SynchedEntityData.defineId(Betail.class, EntityDataSerializers.BOOLEAN);

    /** Les premiers sont faits de lui-même à l'arrêt ; ceux d'après le troisième répondent à quelque chose. */
    private static final Geste[] GESTES = {new Geste("mange", 92), new Geste("mange", 92), new Geste("secoue", 27),
            new Geste("cri", 33), new Geste("content", 37), new Geste("morsure", 20)};
    private static final Geste[] VOLAILLE = {new Geste("mange", 83), new Geste("mange", 83), new Geste("secoue", 25),
            new Geste("cri", 33), new Geste("content", 33), new Geste("morsure", 18), new Geste("roue", 108)};
    /** Temps pour répondre au glougloutement du dindon, en ticks. */
    private static final int REPONSE = 40;
    /** Temps après la parade pendant lequel les dindes acceptent un mâle, en ticks. */
    private static final int PARADE = 45 * 20;

    // Pas de valeur de départ : le constructeur du Rat s'en sert avant qu'elle soit posée.
    private Elevage race;

    /** Ticks avant la prochaine laine, le prochain lait ou le prochain œuf. */
    private int attente = 0;
    /** Elle a commencé à pondre. */
    private boolean pond = false;
    /** Fin du geste en cours : un cri ne coupe pas un repas. */
    private int occupe = 0;
    private long derniereRoue = -PARADE;
    /** Dindon : le dernier appel auquel personne n'a encore répondu. */
    private int appel = -REPONSE;
    private final java.util.Set<java.util.UUID> debout = new java.util.HashSet<>();

    public Betail(EntityType<? extends Betail> type, Level level) {
        super(type, level);
    }

    public Elevage race() {
        if (race == null) race = Elevage.de(getType());
        return race;
    }

    @Override
    public Espece espece() {
        return race().espece;
    }

    @Override
    public String id() {
        return race().id;
    }

    @Override
    public String[] colors() {
        return race().pelages;
    }

    @Override
    public Geste[] gestes() {
        return race().volaille() ? VOLAILLE : GESTES;
    }

    @Override
    protected int gestesLibres() {
        return 3;
    }

    @Override
    protected int gesteChance() {
        return 90;
    }

    @Override
    public float grandeur() {
        return 1F;
    }

    @Override
    public float walkCycle() {
        return race().forme.marche();
    }

    @Override
    public float runCycle() {
        return race().forme.course();
    }

    @Override
    protected void showGeste(int geste) {
        occupe = tickCount + gestes()[geste].ticks();
        super.showGeste(geste);
    }

    // ---- silhouette ----

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(TONDU, false);
    }

    public boolean tondu() {
        return entityData.get(TONDU);
    }

    /** Morceaux du modèle : « _m » mâle, « _f » femelle (cornes, crête, mamelles : pas chez les petits), « _l » laine. */
    @Override
    public boolean montre(String os) {
        if (os.endsWith("_l")) return !tondu();
        boolean grand = enfance() < 0.4F;
        if (os.endsWith("_m")) return grand && estMale();
        return !os.endsWith("_f") || grand && !estMale();
    }

    // ---- comportement ----

    @Override
    protected void registerGoals() {
        super.registerGoals();
        // Il suit celui qui tient de quoi le nourrir : on peut le mener à l'enclos (chercher un partenaire passe avant).
        goalSelector.addGoal(4, new TemptGoal(this, allureMarche() * 1.2, s -> s.is(espece().nourriture()), false) {
            @Override
            public boolean canUse() {
                return poseTenue() == null && super.canUse() && !perchee(player);
            }

            @Override
            public boolean canContinueToUse() {
                return poseTenue() == null && super.canContinueToUse() && !perchee(player);
            }
        });
    }

    /** Une chèvre adoptée reste sur son perchoir quand on lui tend à manger d'en bas : c'est là qu'elle s'accouple. */
    private boolean perchee(Player p) {
        return race() == Elevage.CHEVRE && estApprivoise() && getY() >= p.getY() + 0.9;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (!isAlive()) return;
        if (race().volaille() && !onGround() && getDeltaMovement().y < 0) setDeltaMovement(getDeltaMovement().multiply(1, 0.6, 1));
        if (!level().isClientSide && race() == Elevage.DINDON && attendSpecial()) repondre();
    }

    /** Une volaille bat des ailes : elle ne se fait pas mal en tombant. */
    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return !race().volaille() && super.causeFallDamage(distance, multiplier, source);
    }

    // ---- laine, lait, œufs ----

    private int delai() {
        return Mobs.get(id(), Elevage.PRODUCTION) * 60 * 20;
    }

    @Override
    protected void production() {
        if (attente > 0) attente -= 20;
        boolean nourri = !estApprivoise() || faim() > 20;
        switch (race().produit) {
            case LAINE -> {
                if (tondu() && attente <= 0 && nourri) entityData.set(TONDU, false);
            }
            case OEUFS -> {
                boolean couve = "assis".equals(poseTenue()) && ordre() != Ordre.ASSIS;
                if (estMale() || estPetit() || couve || !nourri) break;
                if (attente <= 0) {
                    // Le tout premier œuf vient au bout d'un délai au hasard : tout le poulailler ne pond pas d'un coup.
                    if (pond) {
                        spawnAtLocation(Elevage.item("oeuf", Items.EGG));
                        playSound(SoundEvents.CHICKEN_EGG, 1F, getVoicePitch());
                    }
                    pond = true;
                    attente = delai() / 2 + random.nextInt(delai() + 1);
                }
            }
            default -> {
            }
        }
        if (race() == Elevage.DINDON && estMale() && !estPetit() && tickCount > occupe && level().isDay() && getNavigation().isDone() && random.nextInt(25) == 0
                && !level().getEntitiesOfClass(Betail.class, getBoundingBox().inflate(8), b -> b.race() == race() && !b.estMale() && !b.estPetit()).isEmpty()) {
            derniereRoue = level().getGameTime();
            jouer(geste("roue"));
        }
        if (attendSpecial()) {
            if (race() == Elevage.CHEVRE && tickCount > occupe) coupDeTete();
            if (race() == Elevage.DINDON && tickCount > occupe && random.nextInt(4) == 0 && level().getNearestPlayer(this, PROCHE) != null) appeler();
        }
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        Elevage.Produit p = race().produit;
        if (p == Elevage.Produit.LAINE && stack.is(Items.SHEARS)) {
            if (tondu() || estPetit()) return info(player, estPetit() ? "Il est trop jeune pour être tondu." : "Sa laine n'a pas encore repoussé.");
            if (level().isClientSide) return InteractionResult.CONSUME;
            entityData.set(TONDU, true);
            attente = delai();
            spawnAtLocation(new ItemStack(Elevage.item("laine", Items.WHITE_WOOL), 1 + random.nextInt(3)), getBbHeight() * 0.6F);
            playSound(SoundEvents.SHEEP_SHEAR, 1F, 1F);
            stack.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
            jouer(geste("secoue"));
            return InteractionResult.SUCCESS;
        }
        boolean seau = stack.is(Items.BUCKET);
        if (p == Elevage.Produit.LAIT && (seau || stack.is(Items.GLASS_BOTTLE))) {
            if (estMale() || estPetit()) return info(player, "Pas de lait à traire ici.");
            if (!estApprivoise()) return info(player, "Elle ne se laisse pas traire : apprivoise-la d'abord.");
            if (level().isClientSide) return InteractionResult.CONSUME;
            if (attente > 0) return info(player, "Elle n'a plus de lait pour l'instant.");
            attente = delai();
            playSound(SoundEvents.COW_MILK, 1F, 1F);
            ItemStack plein = new ItemStack(seau ? Items.MILK_BUCKET : Elevage.item("lait", Items.MILK_BUCKET));
            player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, plein));
            return InteractionResult.SUCCESS;
        }
        return super.mobInteract(player, hand);
    }

    private InteractionResult info(Player player, String texte) {
        if (player instanceof ServerPlayer p) p.displayClientMessage(Component.literal(texte), true);
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    // ---- apprivoisement et reproduction propres à chaque espèce ----

    private boolean attendSpecial() {
        Espece.Etape e = etape();
        return e != null && e.action() == Espece.Action.SPECIAL;
    }

    /** Chèvre : elle donne un petit coup de tête à celui qui reste accroupi contre elle. */
    private void coupDeTete() {
        for (Player q : level().players()) {
            if (!(q instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator() || !p.isShiftKeyDown() || distanceToSqr(p) > 2.5 * 2.5) continue;
            getNavigation().stop();
            getLookControl().setLookAt(p, 90F, 90F);
            jouer(geste("morsure"));
            playSound(SoundEvents.GOAT_RAM_IMPACT, 0.7F, 1.2F);
            Vec3 v = p.position().subtract(position()).multiply(1, 0, 1).normalize().scale(0.25);
            p.push(v.x, 0.1, v.z);
            p.hurtMarked = true;
            avancer(p, 1);
            return;
        }
    }

    /** Dindon : il glougloute et attend une réponse. */
    private void appeler() {
        appel = tickCount;
        debout.clear();
        jouer(geste("cri"));
        playSound(race().voix.cri().get(), 1.2F, getVoicePitch());
    }

    /** Le premier joueur debout qui s'accroupit juste après l'appel a répondu. */
    private void repondre() {
        if (tickCount - appel >= REPONSE) return;
        for (Player q : level().players()) {
            if (!(q instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator() || distanceToSqr(p) > PROCHE * PROCHE) continue;
            if (!p.isShiftKeyDown()) debout.add(p.getUUID());
            else if (debout.contains(p.getUUID())) {
                appel = tickCount - REPONSE;
                avancer(p, 1);
                return;
            }
        }
    }

    /** Combien ils sont de cette espèce dans ce rayon, lui compris. */
    static int troupeau(Adoptable a, double rayon) {
        return a.level().getEntitiesOfClass(Betail.class, a.getBoundingBox().inflate(rayon), b -> b.isAlive() && b.getType() == a.getType()).size();
    }

    /** Une botte de foin à moins de 3 blocs. */
    static boolean nid(Adoptable a) {
        BlockPos c = a.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-3, -1, -3), c.offset(3, 1, 3))) if (a.level().getBlockState(p).is(Blocks.HAY_BLOCK)) return true;
        return false;
    }

    /** Un dindon a fait la roue tout près, il y a peu. */
    static boolean parade(Adoptable a) {
        long now = a.level().getGameTime();
        return !a.level().getEntitiesOfClass(Betail.class, a.getBoundingBox().inflate(10), b -> b.getType() == a.getType() && b.estMale() && now - b.derniereRoue < PARADE).isEmpty();
    }

    /** Le joueur est sur le côté de l'animal, ni devant ni derrière. */
    static boolean surLeFlanc(Adoptable a, ServerPlayer j) {
        double angle = Mth.wrapDegrees(Math.toDegrees(Math.atan2(j.getZ() - a.getZ(), j.getX() - a.getX())) - 90 - a.yBodyRot);
        return Math.abs(angle) > 45 && Math.abs(angle) < 135;
    }

    // ---- sauvegarde ----

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Tondu", tondu());
        tag.putInt("Production", attente);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(TONDU, tag.getBoolean("Tondu"));
        attente = tag.getInt("Production");
        pond = attente > 0;
    }

    // ---- divers ----

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(0.8 * getScale(), 0.5 * getScale(), 0.8 * getScale());
    }

    @Override
    public void playAmbientSound() {
        if (attendSpecial() && race() == Elevage.DINDON) return;   // il n'appelle alors que pour qu'on lui réponde
        super.playAmbientSound();
        if (!level().isClientSide && tickCount > occupe && poseTenue() == null) jouer(geste("cri"));
    }

    @Override
    public int getAmbientSoundInterval() {
        return 200;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return race().voix.cri().get();
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return race().voix.blesse().get();
    }

    @Override
    protected SoundEvent getDeathSound() {
        return race().voix.mort().get();
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(race().voix.pas().get(), 0.15F, 1F);
    }

    @Override
    public float getVoicePitch() {
        return race().voix.hauteur() * (1F + 0.5F * enfance()) * (1F + (random.nextFloat() - random.nextFloat()) * 0.1F);
    }
}
