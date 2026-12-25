package fr.pandoramc.agriculture;

import fr.pandoramc.agriculture.AgriReglages.Fiche;
import fr.pandoramc.agriculture.AgriReglages.Page;
import fr.pandoramc.agriculture.AgriReglages.Param;
import fr.pandoramc.mob.Chenille;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Les chenilles et les cultures : qui mange quoi, en combien de temps (F6 › Systèmes › Agriculture › Chenilles), et comment elles y vont. */
public final class Chenilles {
    /** Menu de départ d'une variante ; {@code icone} : l'item montré ; {@code vitesse} : en % de la durée commune. */
    private record Menu(String id, String nom, String icone, int vitesse, Set<Plante> plantes) {}

    private static final List<Menu> MENUS = List.of(
            new Menu("verte", "Chenille verte", "chair_de_chenille", 100, EnumSet.of(Plante.HARICOT, Plante.PETIT_POIS, Plante.LENTILLE, Plante.LAITUE)),
            new Menu("ourson", "Chenille ourson", "poils_urticants", 100, EnumSet.of(Plante.COURGETTE, Plante.POMME_DE_TERRE, Plante.LENTILLE, Plante.LAITUE, Plante.OIGNON)),
            new Menu("rayee", "Chenille rayée", "filaments_de_chenille", 125, EnumSet.of(Plante.COURGETTE, Plante.PETIT_POIS, Plante.HARICOT, Plante.CAROTTE, Plante.CONCOMBRE)),
            new Menu("epineuse", "Chenille épineuse", "epines_de_chenille", 75, EnumSet.of(Plante.CHAMPIGNON_DE_PARIS, Plante.CEPE, Plante.GIROLLES, Plante.COULEMELLE, Plante.MORILLES)),
            new Menu("luisante", "Chenille luisante", "glande_luisante", 75, EnumSet.of(Plante.LAMPIONS_BLEUS, Plante.AMANITE_ROUGE, Plante.VESSE_TOXIQUE, Plante.PLEUROTES, Plante.SHIITAKES)),
            new Menu("cornue", "Chenille cornue", "corne_de_chenille", 150, EnumSet.of(Plante.TOMATE, Plante.POMME_DE_TERRE, Plante.MAIS)));

    private Chenilles() {}

    static Page page() {
        List<Fiche> l = new ArrayList<>();
        l.add(new Fiche("tout", "Toutes les chenilles", "soie_de_chenille", List.of(
                new Param("actif", "Mangent les cultures", 1, 0, 1, 1, ""),
                new Param("tue", "Peuvent tout manger", 1, 0, 1, 1, ""),
                new Param("purin", "Le purin les éloigne", 1, 0, 1, 1, ""),
                new Param("duree", "Une plante est mangée en", 180, 10, 7200, 10, AgriReglages.DUREE),
                new Param("portee", "Sentent les plantes à", 12, 2, 32, 1, " blocs"),
                new Param("repousse", "Les feuilles repoussent en", 30, 0, 1440, 5, " min"))));
        for (Menu m : MENUS) {
            List<Param> p = new ArrayList<>();
            p.add(new Param("actif", "Mange les cultures", 1, 0, 1, 1, ""));
            for (Plante x : Plante.values()) p.add(new Param(x.id(), x.nom, m.plantes.contains(x) ? 1 : 0, 0, 1, 1, ""));
            p.add(new Param("vitesse", "Mange à la vitesse", m.vitesse, 10, 1000, 5, " %"));
            l.add(new Fiche(m.id, m.nom, m.icone, List.copyOf(p)));
        }
        return new Page("chenilles", "Chenilles", "chair_de_chenille", List.copyOf(l));
    }

    static int v(String fiche, String param) {
        return AgriReglages.v("chenilles", fiche, param);
    }

    static boolean oui(String param) {
        return v("tout", param) > 0;
    }

    static boolean mange(String chenille, Plante p) {
        return v(chenille, "actif") > 0 && v(chenille, p.id()) > 0;
    }

    /** Pour le guide : le menu de chaque chenille, tel qu'il est réglé. */
    static List<fr.pandoramc.guide.Guides.Ligne> menus() {
        List<fr.pandoramc.guide.Guides.Ligne> l = new ArrayList<>();
        for (Menu m : MENUS) {
            List<String> noms = new ArrayList<>();
            for (Plante p : Plante.values()) if (mange(m.id, p)) noms.add(p.nom);
            if (!noms.isEmpty()) l.add(new fr.pandoramc.guide.Guides.Ligne(List.of(m.icone), m.nom, 0x3F8F55, String.join(", ", noms) + "."));
        }
        return l;
    }

    /** L'objectif à donner à une chenille : aller au plant qu'elle aime le plus près, y grimper et le manger. */
    public static Goal manger(Chenille c) {
        return new Manger(c);
    }

    /** Occupée à manger, elle ne fuit plus les joueurs : il faut la frapper pour qu'elle lâche. */
    private static final class Manger extends Goal {
        private enum Phase { APPROCHE, GRIMPE, MANGE }

        private final Chenille c;
        private final Map<BlockPos, Integer> boude = new HashMap<>();
        private BacBlockEntity bac;
        private int place;
        private Phase phase;
        private Vec3 cible;
        private int attente, depuis;
        private boolean monte, fini;

        Manger(Chenille c) {
            this.c = c;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        private String variante() {
            return Chenille.COLORS[c.getVariant()];
        }

        @Override
        public boolean canUse() {
            if (--attente > 0) return false;
            attente = 20 + c.getRandom().nextInt(20);
            if (!AgriReglages.oui("actif") || !oui("actif") || v(variante(), "actif") == 0 || c.isInWater() || c.isPassenger() || c.isLeashed()) return false;
            boude.values().removeIf(t -> t < c.tickCount);
            double mieux = Double.MAX_VALUE;
            bac = null;
            for (BacBlockEntity b : Agriculture.autour(c.level(), c.blockPosition(), v("tout", "portee"), 2, 1)) {
                if (b.bloc().bac() == Bac.SAC_SUSPENDU || b.bloc().bac().v("actif") == 0 || boude.containsKey(b.getBlockPos())) continue;
                for (int i = 0; i < b.places(); i++) {
                    if (!b.appetissant(i, variante())) continue;
                    double d = b.monde(i).distanceToSqr(c.position());
                    if (d < mieux && !prise(b, i)) {
                        mieux = d;
                        bac = b;
                        place = i;
                    }
                }
            }
            return bac != null;
        }

        /** Une autre chenille est déjà sur ce plant. */
        private boolean prise(BacBlockEntity b, int i) {
            Vec3 v = b.monde(i);
            return !c.level().getEntitiesOfClass(Chenille.class, new AABB(v, v).inflate(0.2, 0.25, 0.2), o -> o != c && o.isAlive()).isEmpty();
        }

        @Override
        public void start() {
            Vec3 p = bac.monde(place), d = c.position().subtract(p).multiply(1, 0, 1);
            // Elle s'arrête juste devant la tige, du côté d'où elle vient.
            cible = p.add(d.lengthSqr() < 1.0E-4 ? Vec3.ZERO : d.normalize().scale(0.12));
            depuis = c.tickCount;
            fini = monte = false;
            phase = Phase.APPROCHE;
            if (loin() > 1.2) c.getNavigation().moveTo(p.x, p.y, p.z, 1);
        }

        private double loin() {
            return Math.hypot(cible.x - c.getX(), cible.z - c.getZ());
        }

        @Override
        public boolean canContinueToUse() {
            return !fini && c.hurtTime == 0 && !bac.isRemoved() && oui("actif") && bac.appetissant(place, variante());
        }

        @Override
        public void stop() {
            c.grimper(0);
            c.getNavigation().stop();
            // Le ventre un peu dans la terre, elle tomberait à travers le bac.
            for (int i = 1; phase != Phase.APPROCHE && i <= 16; i++) {
                if (c.level().noCollision(c, c.getBoundingBox().move(0, (i - 1) / 16.0, 0).deflate(1.0E-3))) {
                    c.setPos(c.getX(), c.getY() + (i - 1) / 16.0, c.getZ());
                    break;
                }
            }
            // Frappée, elle laisse ce bac tranquille un moment.
            if (c.hurtTime > 0 && bac != null) boude.put(bac.getBlockPos(), c.tickCount + 1200);
            attente = 40;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            switch (phase) {
                case APPROCHE -> {
                    boolean arret = c.getNavigation().isDone() || c.horizontalCollision && loin() < 1.6;
                    if (loin() > 1.2 && !arret && c.tickCount - depuis < 2400) return;
                    c.getNavigation().stop();
                    if (loin() > 2.5 || !visible()) {
                        abandonne();
                        return;
                    }
                    phase = Phase.GRIMPE;
                    depuis = c.tickCount;
                }
                case GRIMPE -> {
                    if (c.tickCount - depuis > 1200) abandonne();
                    else if (grimpe()) {
                        phase = Phase.MANGE;
                        depuis = c.tickCount;
                    }
                }
                case MANGE -> {
                    // Sur une grande tige, elle monte dans les feuilles ; ailleurs elle reste au pied.
                    double haut = Math.min(tige(), c.getY() - cible.y + 0.01);
                    tient(haut > 0.02 ? cible.lerp(bac.monde(place), 0.5).add(0, haut, 0) : cible.add(0, 0.03, 0), haut > 0.02);
                    int t = c.tickCount - depuis;
                    if (t % 80 == 0) c.grignote();
                    if (t % 40 == 20) c.level().playSound(null, c.blockPosition(), SoundEvents.GENERIC_EAT, SoundSource.NEUTRAL, 0.18F, 1.7F + c.getRandom().nextFloat() * 0.3F);
                    if (t % 10 == 9) bac.grignoter(place, 10F / 20 / v("tout", "duree") * v(variante(), "vitesse") / 100F);
                }
            }
        }

        /** Hauteur où elle mange, au-dessus de la terre. */
        private double tige() {
            Plant p = bac.plant(place);
            double h = p == null || p.etape() < 2 ? 0 : switch (p.plante) {
                case TOMATE, HARICOT, CONCOMBRE, MAIS -> 0.4;
                case PETIT_POIS -> 0.25;
                default -> 0;
            };
            return h == 0 ? 0 : h * bac.bloc().echelle(p.plante);
        }

        private void abandonne() {
            boude.put(bac.getBlockPos(), c.tickCount + 600);
            fini = true;
        }

        /** Rien d'autre que le bac entre elle et la plante : elle ne passe pas à travers un mur. */
        private boolean visible() {
            BlockHitResult r = c.level().clip(new ClipContext(c.position().add(0, 0.1, 0), cible.add(0, 0.2, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, c));
            return r.getType() == HitResult.Type.MISS || bac.distance(r.getBlockPos()) < 0.6;
        }

        /** Un pas vers la plante : contre une paroi elle monte, au-dessus elle avance, puis elle descend sur la terre. Vrai une fois arrivée. */
        private boolean grimpe() {
            Vec3 p = c.position();
            double pas = fr.pandoramc.mob.Mobs.get(c.id(), "course") / 200.0, dx = cible.x - p.x, dz = cible.z - p.z, h = Math.hypot(dx, dz), dy = cible.y - p.y;
            if (h < 0.01 && Math.abs(dy) < 0.01) return true;
            Vec3 devant = h < 0.01 ? p : p.add(dx / h * Math.min(pas, h), 0, dz / h * Math.min(pas, h)), haut = p.add(0, pas, 0);
            // Tant que la plante est plus haut, un passage bas (entre les pieds du bac) ne compte pas.
            boolean passe = h >= 0.01 && libre(devant, dy > 0.3 ? 0.35 : 0.12);
            if (h < 0.01) {
                tient(p.add(0, Math.clamp(dy, -pas, pas), 0), false);
            } else if (dy > 0.01 && (monte || !passe) && libre(haut, 0.12)) {
                tient(haut, true);
            } else if (passe) {
                tient(devant, false);
            } else if (libre(haut, 0.12)) {
                tient(haut, true);
            } else {
                // Coincée sous un rebord du bac : elle se faufile.
                tient(p.add(new Vec3(dx, dy, dz).normalize().scale(pas)), false);
            }
            return false;
        }

        private boolean libre(Vec3 v, double hauteur) {
            Level l = c.level();
            return l.noCollision(c, new AABB(v.x - 0.05, v.y + 0.01, v.z - 0.05, v.x + 0.05, v.y + hauteur, v.z + 0.05));
        }

        private void tient(Vec3 v, boolean paroi) {
            monte = paroi;
            c.grimper(paroi ? 2 : 1);
            c.setDeltaMovement(Vec3.ZERO);
            c.setPos(v);
            c.fallDistance = 0;
            Vec3 plant = bac.monde(place);
            float yaw = (float) Math.toDegrees(Math.atan2(v.x - plant.x, plant.z - v.z));
            c.setYRot(yaw);
            c.setYBodyRot(yaw);
            c.setYHeadRot(yaw);
        }
    }
}
