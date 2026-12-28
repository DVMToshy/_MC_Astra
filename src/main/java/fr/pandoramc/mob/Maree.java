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
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * La marée de {@link RatMutant} : assez nombreux près d'un joueur repéré, ils se rassemblent en tas, déferlent sur lui
 * et l'engloutissent. Renversé sur le dos et cloué au sol, il est griffé et mordu sans arrêt jusqu'à ce qu'il se dégage (touches gauche et
 * droite, l'une après l'autre), qu'on l'aide en frappant les rats, ou qu'il n'en reste plus assez.
 * Une seule marée par joueur. Rien n'est enregistré : après un redémarrage, ce sont de simples rats.
 */
public final class Maree {
    /** Ce que fait un rat : rien de spécial, il rejoint le tas, il déferle, il recouvre le joueur. */
    public static final int RIEN = 0, RASSEMBLE = 1, DEFERLE = 2, ENGLOUTIT = 3;
    /** Rats au plus dans une marée : au-delà, les autres chassent autour. */
    static final int MAX = 14;
    /** Le corps couché du joueur, de sa tête (à ses pieds d'avant la chute) vers ses pieds : les rats bordent cette partie. */
    private static final double HAUT = 0.1, BAS = 1.35;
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
    /** Vers où pointent les pieds du joueur couché, en degrés. */
    private float axe;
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

    /** Dans le tas, combien de rats tournent dans le grand cercle ; les autres sont dans le petit. */
    private static int auPied(int places) {
        return (places + 1) / 2;
    }

    /** Direction, vue du milieu du tas, du rat à cette place : les pairs dehors, les impairs entre eux. */
    private static double angle(int place, int places) {
        return (place / 2 + (place % 2 == 0 ? 0 : 0.5)) * Math.PI * 2 / auPied(places);
    }

    /**
     * Une place sur le joueur couché : le point du corps qu'il mord (vers les pieds), sa direction autour de ce point et
     * la distance où il se tient. {@code dessus} : il est monté sur lui.
     */
    public record Place(Vec3 corps, double angle, double rayon, boolean dessus) {
        public Vec3 ou() {
            return corps.add(Math.cos(angle) * rayon, 0, Math.sin(angle) * rayon);
        }
    }

    /**
     * Le premier rat monte sur le joueur, les autres se serrent le long de ses deux côtés, d'autant plus près les uns des
     * autres qu'ils sont nombreux. {@code axe} : vers où pointent ses pieds, en degrés.
     */
    public static Place place(int place, int places, float axe) {
        Vec3 pieds = Vec3.directionFromRotation(0F, axe), cote = new Vec3(-pieds.z, 0, pieds.x);
        if (place == 0) return new Place(pieds.scale(0.7), Math.atan2(pieds.z, pieds.x), 0.35, true);
        int autour = Math.max(1, places - 1), i = place - 1, droite = (autour + 1) / 2, n = i % 2 == 0 ? droite : Math.max(1, autour / 2);
        double r = 0.8 + 0.05 * Math.max(0, droite - 4);
        // Le long d'un côté : d'abord en biais vers les pieds, puis tout droit, puis en biais vers la tête.
        double coin = Math.toRadians(50), tempe = Math.toRadians(60), droit = BAS - HAUT;
        double s = (i / 2 + (i % 2 == 0 ? 0.35 : 0.65)) / n * (coin * r + droit + tempe * r);
        double le, a;
        if (s < coin * r) {
            le = BAS;
            a = Math.PI / 2 - coin + s / r;
        } else if (s < coin * r + droit) {
            le = BAS - (s - coin * r);
            a = Math.PI / 2;
        } else {
            le = HAUT;
            a = Math.PI / 2 + (s - coin * r - droit) / r;
        }
        Vec3 dehors = pieds.scale(Math.cos(a)).add(cote.scale(i % 2 == 0 ? Math.sin(a) : -Math.sin(a)));
        return new Place(pieds.scale(le), Math.atan2(dehors.z, dehors.x), r, false);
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

    /** Un nombre de 0 à 1 propre à ce rat, toujours le même. */
    private static double propre(RatMutant r, double graine) {
        return Mth.frac(r.getId() * graine);
    }

    /**
     * Une ruée en désordre : chacun part à son moment, court à son allure et zigzague sur son propre chemin. Ils
     * s'évitent, et se resserrent en arrivant sur le joueur.
     */
    private boolean deferler() {
        RatMutant tete = rats.get(0);
        for (RatMutant r : rats) if (r.distanceToSqr(cible) < tete.distanceToSqr(cible)) tete = r;
        double allure = Math.sqrt(stat("vitesse") / (double) Math.max(1, Mobs.get(RatMutant.ID, "course")));
        double loin = cible.position().subtract(tete.position()).horizontalDistance(), large = Math.min(4.5, 1.8 + 0.25 * places);
        for (RatMutant r : rats) {
            r.getLookControl().setLookAt(cible, 30F, 30F);
            double a = propre(r, 0.6180339), b = propre(r, 0.7548776), c = propre(r, 0.5698402);
            if (ticks < b * 26) continue;
            Vec3 vers = cible.position().subtract(r.position()).multiply(1, 0, 1);
            double d = vers.length();
            vers = d < 1.0E-3 ? new Vec3(1, 0, 0) : vers.scale(1 / d);
            Vec3 cote = new Vec3(-vers.z, 0, vers.x);
            double devie = (a * 2 - 1) * large * Math.min(1, d / 8) + 0.9 * Math.sin(ticks * (0.12 + 0.08 * c) + b * 6.28) * Math.min(1, d / 4);
            Vec3 sens = cible.position().add(cote.scale(devie)).subtract(r.position()).multiply(1, 0, 1).normalize();
            for (RatMutant autre : rats) {
                Vec3 e = r.position().subtract(autre.position()).multiply(1, 0, 1);
                double pres = e.length();
                if (autre != r && pres > 1.0E-3 && pres < 1.8) sens = sens.add(e.scale(1.3 * (1.8 - pres) / pres));
            }
            sens = sens.lengthSqr() < 1.0E-4 ? vers : sens.normalize();
            boolean droit = r.getSensing().hasLineOfSight(cible) && Math.abs(r.getY() - cible.getY()) < 1.2
                    && r.level().noCollision(r, r.getBoundingBox().move(sens.x * 0.8, 1.05, sens.z * 0.8));
            // Les derniers forcent un peu pour ne pas se faire distancer.
            double rythme = allure * (0.8 + 0.34 * c + 0.14 * Math.sin(ticks * 0.15 + a * 6.28) + (d > loin + 6 ? 0.2 : 0));
            if (!droit) {
                if (ticks % 5 == r.place() % 5 || r.getNavigation().isDone()) r.getNavigation().moveTo(cible, rythme);
                continue;
            }
            r.getNavigation().stop();
            r.getMoveControl().setWantedPosition(r.getX() + sens.x * 1.5, cible.getY(), r.getZ() + sens.z * 1.5, rythme);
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
        axe = tomber();
        repartir();
        cible.setForcedPose(Pose.SWIMMING);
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

    /** Il tombe à la renverse, les pieds vers les rats ; dans un autre sens si un mur ou un trou est là. */
    private float tomber() {
        Vec3 milieu = Vec3.ZERO;
        for (RatMutant r : rats) milieu = milieu.add(r.position().scale(1.0 / rats.size()));
        Vec3 d = milieu.subtract(cible.position());
        float vers = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        for (int ecart : new int[] {0, 35, -35, 70, -70, 110, -110, 150, -150, 180}) if (place(vers + ecart)) return Mth.wrapDegrees(vers + ecart);
        return Mth.wrapDegrees(vers);
    }

    /** A-t-il la place de s'étendre dans cette direction, sur un sol plein ? */
    private boolean place(float vers) {
        Vec3 d = Vec3.directionFromRotation(0F, vers);
        for (double loin = 0.5; loin <= 1.5; loin += 0.5) {
            AABB b = AABB.ofSize(cible.position().add(d.scale(loin)).add(0, 0.4, 0), 0.5, 0.6, 0.5);
            if (!cible.level().noCollision(cible, b) || cible.level().noCollision(cible, b.move(0, -0.6, 0))) return false;
        }
        return true;
    }

    /** Chacun prend la place libre la plus proche, pour ne pas se croiser ; le premier arrivé monte sur le joueur. */
    private void repartir() {
        List<RatMutant> reste = new ArrayList<>(rats);
        rats.clear();
        for (int i = 0; i < places; i++) {
            Vec3 la = i == 0 ? cible.position() : cible.position().add(place(i, places, axe).ou());
            RatMutant r = java.util.Collections.min(reste, java.util.Comparator.comparingDouble(a -> a.distanceToSqr(la)));
            reste.remove(r);
            rats.add(r);
            r.rejoindre(this, i, places);
            r.axe(axe);
        }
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
        for (RatMutant r : rats) r.entourer(cible, places, axe);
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
        // Seulement ceux qui sont déjà sur lui.
        List<RatMutant> la = rats.stream().filter(r -> r.distanceToSqr(cible.position().add(place(r.place(), places, axe).ou())) < 1).toList();
        if (la.isEmpty()) return true;
        la.get(cible.getRandom().nextInt(la.size())).dechirer(cible, degats, ++coups % 2 == 1);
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
        // Le coma le garde couché.
        if (tenait && !Coma.actif(cible)) cible.setForcedPose(null);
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
