package fr.pandoramc.peche;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.agriculture.Gestes;
import fr.pandoramc.coma.Coma;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/**
 * Une nasse au fond de l'eau et sa bouée en surface (c'est la bouée qu'on touche). Elle pêche seule, même loin des joueurs :
 * le temps passé est rattrapé au retour. Clic droit : on la hisse à la corde ; accroupi : on la reprend.
 */
public class Nasse extends Entity {
    public enum Sorte {
        NASSE("nasse_en_osier", 6), CASIER("casier_a_ecrevisses", 10);

        public final String id;
        public final int places;

        Sorte(String id, int places) {
            this.id = id;
            this.places = places;
        }

        /** Ce qui entre dedans, et combien par rapport aux autres. */
        int attire(Espece e) {
            return switch (e) {
                case ECREVISSE -> this == CASIER ? 100 : 12;
                case GARDON, PERCHE, CRAPET -> this == NASSE ? 45 : 4;
                case ANGUILLE, POISSON_CHAT, POISSON_AVEUGLE -> this == NASSE ? 30 : 4;
                default -> 0;
            };
        }
    }

    /** Ticks pour hisser, puis pour vider ; et pour redescendre. */
    public static final int HISSE = 36, VIDE = 48, COULE = 30;
    public static final int APPATS = 5;

    private static final EntityDataAccessor<Integer> SORTE = SynchedEntityData.defineId(Nasse.class, EntityDataSerializers.INT), DEDANS = SynchedEntityData.defineId(Nasse.class, EntityDataSerializers.INT),
            LEVEUR = SynchedEntityData.defineId(Nasse.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> FOND = SynchedEntityData.defineId(Nasse.class, EntityDataSerializers.FLOAT);

    /** Côté client : qui hisse quoi. */
    private static final Map<Player, Nasse> LEVEURS = new WeakHashMap<>();

    private final List<ItemStack> prises = new ArrayList<>();
    private int appats;
    /** Heure du monde de la prochaine prise. */
    private long prochaine;
    private boolean reprend;
    /** Ticks depuis qu'on hisse, ou depuis qu'elle redescend. */
    public int depuis = COULE;

    public Nasse(EntityType<?> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    void poser(ServerLevel monde, Sorte s, double x, double y, double z, float lacet) {
        entityData.set(SORTE, s.ordinal());
        setPos(x, y, z);
        setYRot(lacet);
        yRotO = lacet;
        entityData.set(FOND, Eau.regarder(monde, blockPosition().below((int) Math.round(1 - (y - Math.floor(y))))).fond() - 1 + (float) (y - Math.floor(y - 1e-3)));
        depuis = 0;
        prochaine = monde.getGameTime() + duree();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(SORTE, 0).define(DEDANS, 0).define(LEVEUR, -1).define(FOND, 2F);
    }

    public Sorte sorte() {
        return Sorte.values()[Mth.clamp(entityData.get(SORTE), 0, 1)];
    }

    /** Combien de prises dedans : la bouée s'enfonce. */
    public int dedans() {
        return entityData.get(DEDANS);
    }

    public float fond() {
        return entityData.get(FOND);
    }

    public @Nullable Player leveur() {
        int i = entityData.get(LEVEUR);
        return i >= 0 && level().getEntity(i) instanceof Player p ? p : null;
    }

    /** La nasse que ce joueur hisse, vue par les clients. */
    public static @Nullable Nasse hisse(Entity e) {
        if (!(e instanceof Player)) return null;
        Nasse n = LEVEURS.get(e);
        return n != null && !n.isRemoved() && n.leveur() == e ? n : null;
    }

    /** De 0 au fond à 1 hors de l'eau. */
    public float haut(float part) {
        float t = depuis + part, k = entityData.get(LEVEUR) >= 0 ? t / HISSE : 1 - t / COULE;
        k = Mth.clamp(k, 0, 1);
        return k * k * (3 - 2 * k);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> cle) {
        super.onSyncedDataUpdated(cle);
        if (LEVEUR.equals(cle) && level().isClientSide) {
            depuis = 0;
            if (leveur() instanceof Player p) LEVEURS.put(p, this);
        }
    }

    @Override
    public void tick() {
        super.tick();
        depuis++;
        if (!(level() instanceof ServerLevel monde)) return;
        if (entityData.get(LEVEUR) >= 0) {
            hisser(monde);
            return;
        }
        if (tickCount % 20 != 0) return;
        if (!level().getFluidState(BlockPos.containing(getX(), getY() - 0.3, getZ())).is(FluidTags.WATER)) {   // plus d'eau
            lacher();
            return;
        }
        attraper(monde);
    }

    // ---------------------------------------------------------------- pêche

    private int duree() {
        float s = Peche.v("nasse", "minutes") * 1200F * (0.5F + random.nextFloat());
        return Math.max(20, (int) (appats > 0 ? s : s * 4));
    }

    /** Rattrape aussi le temps passé loin des joueurs. */
    private void attraper(ServerLevel monde) {
        long t = monde.getGameTime();
        while (t >= prochaine && prises.size() < sorte().places) {
            ItemStack s = prise(monde);
            if (!s.isEmpty()) prises.add(s);
            if (appats > 0) appats--;
            prochaine += (long) (duree() * Registre.fatigue(monde, blockPosition()));
        }
        if (t >= prochaine) prochaine = t + duree();
        entityData.set(DEDANS, prises.size());
    }

    private ItemStack prise(ServerLevel monde) {
        Eau.Lieu lieu = Eau.regarder(monde, BlockPos.containing(getX(), getY() - 0.3, getZ()));
        if (lieu.taille() < 6) return ItemStack.EMPTY;
        float total = 0;
        float[] poids = new float[Espece.values().length];
        for (Espece e : Espece.values()) {
            if (!e.eaux.contains(lieu.eau()) && !(e == Espece.ECREVISSE && lieu.eau() == Espece.Eau.GROTTE)) continue;
            if (e.nombre > 0 && Peche.v(e.id(), "actif") == 0) continue;
            total += poids[e.ordinal()] = sorte().attire(e) * (e.nombre > 0 ? Peche.v(e.id(), "nombre") / 100F : 1);
        }
        float r = random.nextFloat() * total;
        for (Espece e : Espece.values()) if ((r -= poids[e.ordinal()]) < 0) {
            int g = Math.min(1600, e.poids(random, 0.6F));
            return Peche.poisson(e, g, e.longueur(g, random), null);
        }
        return ItemStack.EMPTY;
    }

    // ---------------------------------------------------------------- mains

    private static boolean appat(ItemStack s) {
        if (s.isEmpty()) return false;
        Appat a = Appat.de(s);
        if (a != Appat.NU) return !a.leurre();
        return s.is(Peche.item("viande_de_rat")) || s.is(Peche.item("viande_mutante")) || s.is(Peche.item("filet_de_poisson"));
    }

    @Override
    public InteractionResult interact(Player p, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!(level() instanceof ServerLevel monde)) return InteractionResult.SUCCESS;
        if (entityData.get(LEVEUR) >= 0 || depuis < COULE || Coma.actif(p)) return InteractionResult.CONSUME;
        ItemStack s = p.getMainHandItem();
        if (!p.isSecondaryUseActive() && appat(s)) {
            if (appats >= APPATS) {
                p.displayClientMessage(Component.literal("Elle a déjà assez d'appât"), true);
                return InteractionResult.CONSUME;
            }
            if (appats == 0) prochaine = Math.min(prochaine, monde.getGameTime() + (long) (duree() / 4F));
            appats++;
            s.consume(1, p);
            Peche.son(p, Peche.SON_TOUCHE.get(), 0.5F, 0.8F);
            p.displayClientMessage(Component.literal("Appât : " + appats + " sur " + APPATS), true);
            return InteractionResult.CONSUME;
        }
        reprend = p.isSecondaryUseActive();
        entityData.set(LEVEUR, p.getId());
        depuis = 0;
        return InteractionResult.CONSUME;
    }

    private void hisser(ServerLevel monde) {
        if (!(leveur() instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator() || Coma.actif(p) || p.distanceToSqr(this) > 64) {
            entityData.set(LEVEUR, -1);
            depuis = 0;
            return;
        }
        if (depuis < HISSE && depuis % 9 == 4) Peche.son(p, SoundEvents.LEASH_KNOT_PLACE, 0.6F, 0.7F + 0.2F * random.nextFloat());
        if (depuis == HISSE - 8) {
            monde.sendParticles(ParticleTypes.SPLASH, getX(), getY() + 0.1, getZ(), 40, 0.35, 0.05, 0.35, 0.1);
            monde.playSound(null, getX(), getY(), getZ(), SoundEvents.FISHING_BOBBER_RETRIEVE, net.minecraft.sounds.SoundSource.PLAYERS, 0.8F, 0.6F);
        }
        if (depuis > HISSE - 8 && depuis % 3 == 0) monde.sendParticles(ParticleTypes.FALLING_WATER, getX(), getY() + 0.35, getZ(), 5, 0.3, 0.1, 0.3, 0);
        if (depuis < VIDE) return;
        int n = prises.size();
        for (ItemStack s : prises) {
            Peche.Prise q = s.get(Peche.PRISE.get());
            Espece e = Espece.de(s);
            if (q != null && e != null) {
                s.set(Peche.PRISE.get(), new Peche.Prise(q.grammes(), q.mm(), p.getGameProfile().getName()));
                Registre.pris(p, e, q.grammes(), q.mm(), blockPosition());
            }
            Gestes.donner(p, s);
        }
        prises.clear();
        entityData.set(DEDANS, 0);
        if (n > 0) Peche.son(p, SoundEvents.ITEM_PICKUP, 0.5F, 0.8F);
        p.displayClientMessage(Component.literal((n == 0 ? "Rien dedans" : n == 1 ? "Une prise" : n + " prises") + (reprend ? "" : appats == 0 ? ", remets un appât" : "")), true);
        if (reprend) {
            Gestes.donner(p, new ItemStack(Peche.item(sorte().id)));
            discard();
            return;
        }
        prochaine = monde.getGameTime() + duree();
        entityData.set(LEVEUR, -1);
        depuis = 0;
    }

    private void lacher() {
        for (ItemStack s : prises) spawnAtLocation(s);
        prises.clear();
        spawnAtLocation(new ItemStack(Peche.item(sorte().id)));
        discard();
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || isRemoved() || !(source.getEntity() instanceof Player p) || !p.isCreative()) return false;
        lacher();
        return true;
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public float getPickRadius() {
        return 0.15F;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public @Nullable ItemStack getPickResult() {
        return new ItemStack(Peche.item(sorte().id));
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(0.6, 0, 0.6).expandTowards(0, -fond(), 0).expandTowards(0, 1, 0);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag t) {
        entityData.set(SORTE, t.getInt("sorte"));
        entityData.set(FOND, t.getFloat("fond"));
        appats = t.getInt("appats");
        prochaine = t.getLong("prochaine");
        prises.clear();
        for (Tag x : t.getList("prises", Tag.TAG_COMPOUND)) ItemStack.parse(registryAccess(), x).ifPresent(prises::add);
        entityData.set(DEDANS, prises.size());
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag t) {
        t.putInt("sorte", entityData.get(SORTE));
        t.putFloat("fond", fond());
        t.putInt("appats", appats);
        t.putLong("prochaine", prochaine);
        ListTag l = new ListTag();
        for (ItemStack s : prises) l.add(s.save(registryAccess()));
        t.put("prises", l);
    }
}
