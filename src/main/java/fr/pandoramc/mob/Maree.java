package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.coma.Coma;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * La marée de {@link RatMutant} : assez nombreux près d'un joueur repéré, ils se rassemblent en tas, déferlent sur lui
 * et l'engloutissent. Cloué sur place, il est griffé et mordu sans arrêt jusqu'à ce qu'il se dégage (touches gauche et
 * droite, l'une après l'autre), qu'on l'aide en frappant les rats, ou qu'il n'en reste plus assez.
 * Une seule marée par joueur. Rien n'est enregistré : après un redémarrage, ce sont de simples rats.
 */
public final class Maree {
    /** Ce que fait un rat : rien de spécial, il rejoint le tas, il déferle, il recouvre le joueur. */
    public static final int RIEN = 0, RASSEMBLE = 1, DEFERLE = 2, ENGLOUTIT = 3;
    /** Rats au plus dans une marée : au-delà, les autres chassent autour. */
    static final int MAX = 14;
    /** Distance entre le joueur englouti et le milieu des rats qui l'entourent. */
    public static final double CERCLE = 0.95;
    /** Temps minimum passé en tas (le joueur les voit venir), puis temps maximum. */
    private static final int TAS_MIN = 40, TAS_MAX = 130;
    /** Ils abandonnent la vague au bout de ce temps sans l'avoir rattrapé. */
    private static final int VAGUE_MAX = 260;
    /** Un coup tous les tant de ticks : griffure, puis morsure. */
    private static final int RYTHME = 10;
    /** Ce que perd l'effort du joueur chaque seconde, en gestes. */
    private static final float RELACHE = 0.8F;
    /** Dégagé, les rats s'écartent pendant ce temps. */
    private static final int ECART = 90;

    /** Début des clés de ses réglages dans le système Mob. */
    public static final String CLE = "maree_";
    static final List<Mobs.Stat> REGLAGES = List.of(
            // 0 = ils ne se regroupent jamais.
            new Mobs.Stat(CLE + "nombre", "Rats pour la former", "", 0, MAX, 6, 1),
            new Mobs.Stat(CLE + "rayon", "Dans un rayon de", "blocs", 4, 48, 16, 1),
            new Mobs.Stat(CLE + "vitesse", "Vitesse de la vague", "blocs/s", 5, 120, 62, 10),
            new Mobs.Stat(CLE + "degats", "Dégâts continus", "PV/s", 0, 40, 3, 1),
            new Mobs.Stat(CLE + "coups", "Gestes pour se dégager", "", 3, 80, 16, 1),
            new Mobs.Stat(CLE + "delai", "Délai entre deux", "s", 0, 600, 25, 1));

    private static final ResourceLocation CLOUE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "maree");
    private static final Map<UUID, Maree> MAREES = new HashMap<>();
    /** Moment où une autre marée peut viser ce joueur. */
    private static final Map<UUID, Long> REPIT = new HashMap<>();

    private final ServerPlayer cible;
    private final List<RatMutant> rats;
    /** Nombre de places autour du joueur : autant que de rats encore là. */
    private int places;
    private int phase = RASSEMBLE, ticks, coups, dernierGeste, sens = -1;
    private Vec3 tas;
    private float effort;
    private @Nullable Vec3 ici;

    private Maree(ServerPlayer cible, List<RatMutant> rats) {
        this.cible = cible;
        this.rats = rats;
        places = rats.size();
        // Le tas se forme là où ils sont le plus près les uns des autres.
        double mieux = Double.MAX_VALUE;
        for (RatMutant r : rats) {
            double somme = 0;
            for (RatMutant a : rats) somme += a.distanceTo(r);
            if (somme < mieux) {
                mieux = somme;
                tas = r.position();
            }
        }
        for (int i = 0; i < places; i++) rats.get(i).rejoindre(this, i, places);
        etape(RASSEMBLE);
        rats.get(0).playSound(SoundEvents.RABBIT_ATTACK, 2F, 0.5F);
    }

    private static int stat(String cle) {
        return Mobs.get(RatMutant.ID, CLE + cle);
    }

    /** Combien de rats se dressent contre le joueur ; les autres grimpent sur lui, dans les intervalles. */
    public static int auPied(int places) {
        return (places + 1) / 2;
    }

    /** Direction, vue du joueur, du rat à cette place : les pairs au pied, les impairs entre eux. */
    public static double angle(int place, int places) {
        return (place / 2 + (place % 2 == 0 ? 0 : 0.5)) * Math.PI * 2 / auPied(places);
    }

    // ---- début ----

    /** Un rat a repéré ce joueur : s'ils sont assez nombreux autour, ils forment une marée. */
    static void tenter(RatMutant rat, ServerPlayer p) {
        int seuil = stat("nombre");
        if (seuil < 2 || MAREES.containsKey(p.getUUID()) || p.level() != rat.level() || p.isInWater()
                || p.level().getGameTime() < REPIT.getOrDefault(p.getUUID(), 0L)) return;
        double rayon = stat("rayon");
        List<RatMutant> rats = new ArrayList<>(p.level().getEntitiesOfClass(RatMutant.class, rat.getBoundingBox().inflate(rayon, 6, rayon),
                r -> r.libre() && r.distanceToSqr(rat) <= rayon * rayon));
        if (rats.size() < seuil) return;
        rats.sort(java.util.Comparator.comparingDouble(r -> r.distanceToSqr(rat)));
        if (rats.size() > MAX) rats = new ArrayList<>(rats.subList(0, MAX));
        MAREES.put(p.getUUID(), new Maree(p, rats));
    }

    /** Ce joueur est-il sous les rats ? Côté serveur. */
    public static boolean engloutit(ServerPlayer p) {
        Maree m = MAREES.get(p.getUUID());
        return m != null && m.phase == ENGLOUTIT;
    }

    private void etape(int phase) {
        this.phase = phase;
        ticks = 0;
        for (RatMutant r : rats) r.etape(phase, phase == ENGLOUTIT ? cible.getId() : -1);
    }

    // ---- déroulement ----

    static void onTick(ServerTickEvent.Post event) {
        // Copie : un coup peut faire tomber le joueur dans le coma et finir sa marée en cours de route.
        for (Maree m : List.copyOf(MAREES.values())) if (!m.tick()) m.finir(false);
    }

    /** Faux quand la marée est finie. */
    private boolean tick() {
        if (cible.isRemoved() || !cible.isAlive() || Coma.actif(cible)) return false;
        for (Iterator<RatMutant> it = rats.iterator(); it.hasNext();) {
            RatMutant r = it.next();
            if (r.maree() == this && r.isAlive() && !r.isRemoved() && r.level() == cible.level()) continue;
            r.quitter(this);
            it.remove();
        }
        // Un rat de moins : les autres se répartissent de nouveau autour du joueur.
        if (rats.size() != places) {
            places = rats.size();
            for (int i = 0; i < places; i++) rats.get(i).rejoindre(this, i, places);
        }
        // Trop peu de survivants pour tenir quelqu'un.
        if (rats.size() < Math.max(2, (stat("nombre") + 1) / 2) || !rats.get(0).brain().validTarget(cible)) return false;
        for (RatMutant r : rats) if (r.getTarget() != cible) r.setTarget(cible);
        ticks++;
        bruit();
        return switch (phase) {
            case RASSEMBLE -> rassembler();
            case DEFERLE -> deferler();
            default -> engloutir();
        };
    }

    private void bruit() {
        RandomSource r = cible.getRandom();
        RatMutant rat = rats.get(r.nextInt(rats.size()));
        if (ticks % 3 == 0) rat.playSound(SoundEvents.SILVERFISH_STEP, 0.5F, 0.6F + r.nextFloat() * 0.4F);
        if (r.nextInt(6) == 0) rat.playSound(r.nextInt(3) == 0 ? SoundEvents.CAT_HISS : SoundEvents.RABBIT_ATTACK, 0.7F, 0.5F + r.nextFloat() * 0.35F);
    }

    /** Ils courent les uns vers les autres et tournent en deux cercles serrés, sans se marcher dessus. */
    private boolean rassembler() {
        int la = 0;
        double petit = Math.max(0.75, 0.25 * auPied(places)), grand = petit + 0.85;
        for (RatMutant r : rats) {
            double rayon = r.place() % 2 == 0 ? grand : petit, a = angle(r.place(), places) + ticks * 0.07 / rayon + 0.5 / rayon;
            Vec3 place = tas.add(Math.cos(a) * rayon, 0, Math.sin(a) * rayon);
            double d = r.position().distanceToSqr(tas);
            if (d < (grand + 1.2) * (grand + 1.2)) la++;
            if (d > (grand + 1.5) * (grand + 1.5)) {
                if (ticks % 8 == r.place() % 8 || r.getNavigation().isDone()) r.getNavigation().moveTo(tas.x, tas.y, tas.z, 1.1);
            } else {
                r.getNavigation().stop();
                r.getMoveControl().setWantedPosition(place.x, place.y, place.z, 0.6);
            }
        }
        boolean assez = la >= Math.min(places, Math.max(2, stat("nombre"))), proche = cible.position().distanceToSqr(tas) < 3.5 * 3.5;
        if (assez && (ticks >= TAS_MIN || proche && ticks >= 12)) {
            etape(DEFERLE);
            rats.get(0).playSound(SoundEvents.RAVAGER_ATTACK, 1.6F, 1.7F);
            return true;
        }
        return ticks < TAS_MAX;
    }

    /** Le plus proche mène, les autres le suivent en rangs serrés. */
    private boolean deferler() {
        RatMutant tete = rats.get(0);
        for (RatMutant r : rats) if (r.distanceToSqr(cible) < tete.distanceToSqr(cible)) tete = r;
        double allure = Math.sqrt(stat("vitesse") / (double) Math.max(1, Mobs.get(RatMutant.ID, "course")));
        Vec3 vers = cible.position().subtract(tete.position()).multiply(1, 0, 1);
        double loin = vers.length();
        vers = loin < 1.0E-3 ? new Vec3(1, 0, 0) : vers.scale(1 / loin);
        Vec3 cote = new Vec3(-vers.z, 0, vers.x);
        int rang = 0;
        for (RatMutant r : rats) {
            r.getLookControl().setLookAt(cible, 30F, 30F);
            if (r != tete) rang++;
            boolean vue = r.getSensing().hasLineOfSight(cible) && Math.abs(r.getY() - cible.getY()) < 1.2;
            if (r == tete || !vue || r.distanceToSqr(tete) > 6 * 6) {
                if (ticks % 5 == r.place() % 5 || r.getNavigation().isDone()) r.getNavigation().moveTo(cible, r == tete ? allure : allure * 1.12);
                continue;
            }
            r.getNavigation().stop();
            // Rangs de trois : à gauche, à droite, puis au milieu, assez espacés pour courir sans se toucher.
            int colonne = rang % 3 == 0 ? 0 : rang % 3 == 1 ? -1 : 1;
            double derriere = 1.5 * ((rang - 1) / 3) + (colonne == 0 ? 1.5 : 0.65);
            Vec3 place = tete.position().add(vers.scale(1.4 - derriere)).add(cote.scale(0.95 * colonne));
            double retard = place.subtract(r.position()).dot(vers);
            r.getMoveControl().setWantedPosition(place.x, cible.getY(), place.z, allure * Mth.clamp(0.75 + 0.25 * retard, 0.6, 1.25));
        }
        if (loin < 1.55 && Math.abs(tete.getY() - cible.getY()) < 1.4 && tete.getSensing().hasLineOfSight(cible)) {
            if (cible.isInWater()) return false;
            saisir();
            return true;
        }
        return ticks < VAGUE_MAX;
    }

    private void saisir() {
        cible.stopRiding();
        cible.stopUsingItem();
        cible.setSprinting(false);
        if (cible.containerMenu != cible.inventoryMenu) cible.closeContainer();
        clouer(Attributes.MOVEMENT_SPEED, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        clouer(Attributes.JUMP_STRENGTH, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        clouer(Attributes.KNOCKBACK_RESISTANCE, 1, AttributeModifier.Operation.ADD_VALUE);
        effort = 0;
        coups = 0;
        sens = -1;
        ici = null;
        etape(ENGLOUTIT);
        cible.level().playSound(null, cible.blockPosition(), SoundEvents.RAVAGER_ATTACK, SoundSource.HOSTILE, 1.3F, 1.5F);
    }

    private void clouer(Holder<Attribute> attribut, double valeur, AttributeModifier.Operation op) {
        AttributeInstance a = cible.getAttribute(attribut);
        if (a != null) a.addOrUpdateTransientModifier(new AttributeModifier(CLOUE, valeur, op));
    }

    private static void liberer(ServerPlayer p) {
        for (Holder<Attribute> attribut : List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH, Attributes.KNOCKBACK_RESISTANCE)) {
            AttributeInstance a = p.getAttribute(attribut);
            if (a != null) a.removeModifier(CLOUE);
        }
    }

    private boolean engloutir() {
        // Téléporté ailleurs : il leur échappe. Une chute ou un courant ne suffit pas.
        if (ici != null && cible.position().distanceToSqr(ici) > 4 * 4) return false;
        ici = cible.position();
        for (RatMutant r : rats) r.entourer(cible, places);
        effort = Math.max(0F, effort - RELACHE * 5F / stat("coups"));
        rats.get(0).effort(effort);
        if (ticks < 8) return true;
        if (ticks % RYTHME == 0 && !frapper()) return false;
        if (ticks % 7 == 0) gratter();
        return true;
    }

    /** Une griffure, puis une morsure, d'un rat au hasard ; faux si le joueur n'est plus tenu. */
    private boolean frapper() {
        float degats = stat("degats") * RYTHME / 20F;
        if (degats <= 0) return true;
        rats.get(cible.getRandom().nextInt(rats.size())).dechirer(cible, degats, ++coups % 2 == 1);
        return MAREES.get(cible.getUUID()) == this && cible.isAlive() && !Coma.actif(cible);
    }

    private void gratter() {
        BlockState sol = cible.level().getBlockState(cible.getBlockPosBelowThatAffectsMyMovement());
        if (sol.isAir() || !(cible.level() instanceof ServerLevel level)) return;
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, sol), cible.getX(), cible.getY() + 0.05, cible.getZ(), 6, 0.9, 0.02, 0.9, 0.02);
    }

    // ---- se dégager ----

    /** Le joueur se débat : il faut changer de côté à chaque fois. */
    static void geste(ServerPlayer p, boolean droite) {
        Maree m = MAREES.get(p.getUUID());
        int s = droite ? 1 : 0;
        if (m == null || m.phase != ENGLOUTIT || m.sens == s || p.tickCount - m.dernierGeste < 2) return;
        m.dernierGeste = p.tickCount;
        m.sens = s;
        p.level().playSound(null, p.blockPosition(), SoundEvents.PLAYER_ATTACK_WEAK, SoundSource.PLAYERS, 0.6F, 0.8F + p.getRandom().nextFloat() * 0.3F);
        m.forcer(100F / stat("coups"));
    }

    /** Quelqu'un frappe un rat de la marée : il aide celui qui est dessous. */
    void aider(float degats) {
        if (phase == ENGLOUTIT) forcer(degats * 3F);
    }

    private void forcer(float plus) {
        effort = Math.min(100F, effort + plus);
        if (effort >= 100F) finir(true);
    }

    /** {@code degage} : le joueur s'est dégagé lui-même et les envoie rouler autour de lui. */
    private void finir(boolean degage) {
        if (!MAREES.remove(cible.getUUID(), this)) return;
        liberer(cible);
        boolean tenait = phase == ENGLOUTIT;
        REPIT.put(cible.getUUID(), cible.level().getGameTime() + (tenait ? stat("delai") * 20L : 160L));
        for (RatMutant r : rats) {
            r.quitter(this);
            if (tenait && r.isAlive()) r.ecarter(cible.position(), ECART, degage);
        }
        if (!degage) return;
        cible.level().playSound(null, cible.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1F, 0.7F);
        for (int i = 0; i < 3 && i < rats.size(); i++) rats.get(i).playSound(SoundEvents.RABBIT_HURT, 1F, 0.55F + 0.1F * i);
    }

    // ---- divers ----

    /** Se déconnecter ne garde ni la marée, ni l'immobilité. */
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Maree m = MAREES.get(p.getUUID());
        if (m == null) return;
        // Comme avec le Fossoyeur : partir en plein combat coûte les coups qu'il aurait reçus.
        if (m.phase == ENGLOUTIT && !m.rats.isEmpty()) m.rats.get(0).dechirer(p, stat("degats") * 2F, false);
        m.finir(false);
    }

    static void onStop(ServerStoppedEvent event) {
        MAREES.clear();
        REPIT.clear();
    }
}
