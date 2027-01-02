package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Migration des mobs de la forêt : ils marchent ensemble d'un coin à champignons à l'autre ({@link Nourriture}), mangent,
 * et repartent quand il n'y a plus rien ou que la halte est finie. Ils reviennent aux coins qu'ils connaissent. Loin des joueurs, une harde n'est qu'un point qui avance sur la carte (elle ne coûte rien) ; quand quelqu'un
 * s'approche, ses animaux sont là, et ils continuent la même route à pied. Un animal tué manque à la harde pour de bon.
 * Réglages et hardes sont gardés dans la sauvegarde du monde ; page « Migration » de Systèmes › Mob.
 */
public final class Migration {
    /** Ce qui voyage ensemble. {@code meneur} va devant, un pour cinq {@code autres}. */
    public enum Groupe {
        HARDE("Cerfs et biches", "cerf", "biche", 6),
        SANGLIERS("Sangliers", "sanglier", "sanglier", 5),
        LOUPS("Loups", Loup.ID, Loup.ID, 0),
        OURS("Ours", Ours.ID, Ours.ID, 0),
        HARDE_MUTANTE("Cerfs et biches mutants", "cerf_mutant", "biche_mutant", 0),
        SANGLIERS_MUTANTS("Sangliers mutants", "sanglier_mutant", "sanglier_mutant", 0),
        LOUPS_MUTANTS("Loups mutants", Loup.MUTANT, Loup.MUTANT, 0),
        OURS_MUTANTS("Ours mutants", Ours.MUTANT, Ours.MUTANT, 0);

        public final String label, meneur, autres;
        final int effectif;

        Groupe(String label, String meneur, String autres, int effectif) {
            this.label = label;
            this.meneur = meneur;
            this.autres = autres;
            this.effectif = effectif;
        }

        /** Réglage : combien d'animaux dans une harde (0 = cette espèce ne migre pas). */
        public String cle() {
            return "effectif_" + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final String ACTIF = "actif", NOMBRE = "nombre", HALTE = "halte", DISTANCE = "distance", VITESSE = "vitesse", RETOUR = "retour",
            MANGE = "mange", COINS = "coins";

    /** Réglages généraux, puis un effectif par groupe. */
    public static final List<Mobs.Stat> GENERAUX = List.of(
            new Mobs.Stat(NOMBRE, "Hardes autour d'un joueur", "", 0, 10, 3, 1),
            new Mobs.Stat(HALTE, "Halte dans une forêt", "min", 1, 240, 10, 1),
            new Mobs.Stat(DISTANCE, "Trajet le plus long", "blocs", 200, 3000, 700, 1),
            new Mobs.Stat(VITESSE, "Allure en route", "blocs/s", 10, 50, 24, 10),
            new Mobs.Stat(RETOUR, "Nouvelle harde après", "min", 1, 240, 20, 1),
            new Mobs.Stat(MANGE, "Mangent les plantes", "", 0, 1, 1, 1),
            new Mobs.Stat(COINS, "Plantes par coin", "", 0, 12, 5, 1));
    public static final List<Mobs.Stat> EFFECTIFS = java.util.Arrays.stream(Groupe.values())
            .map(g -> new Mobs.Stat(g.cle(), g.label, "", 0, 16, g.effectif, 1)).toList();
    private static final Mobs.Stat MARCHE = new Mobs.Stat(ACTIF, "Migration", "", 0, 1, 1, 1);

    private static volatile Map<String, Integer> valeurs = Map.of();

    private Migration() {}

    // ---- réglages ----

    public static List<Mobs.Stat> reglages() {
        List<Mobs.Stat> tous = new ArrayList<>(List.of(MARCHE));
        tous.addAll(GENERAUX);
        tous.addAll(EFFECTIFS);
        return tous;
    }

    public static int get(String cle) {
        Integer v = valeurs.get(cle);
        if (v != null) return v;
        for (Mobs.Stat s : reglages()) if (s.key().equals(cle)) return s.def();
        return 0;
    }

    public static String json(Map<String, Integer> reglages) {
        JsonObject o = new JsonObject();
        reglages.forEach(o::addProperty);
        return o.toString();
    }

    public static Map<String, Integer> tout() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Mobs.Stat s : reglages()) m.put(s.key(), get(s.key()));
        return m;
    }

    public static void charger(String json) {
        Map<String, Integer> m = new HashMap<>();
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            for (Mobs.Stat s : reglages()) if (o.has(s.key())) m.put(s.key(), Mth.clamp(o.get(s.key()).getAsInt(), s.min(), s.max()));
        } catch (RuntimeException e) {
            // Réglages vides ou abîmés : ceux de base.
            m.clear();
        }
        valeurs = Map.copyOf(m);
    }

    /** Ce mob de la forêt peut faire partie d'une harde. */
    static boolean migrateur(String id) {
        for (Groupe g : Groupe.values()) if (g.meneur.equals(id) || g.autres.equals(id)) return true;
        return false;
    }

    // ---- une harde ----

    /** On s'en occupe une fois par seconde. */
    private static final int PERIODE = 20;
    /** Ses animaux apparaissent à cette distance d'un joueur et se retirent à celle-ci. */
    private static final int PROCHE = 112, LOIN = 150;
    /** En vue d'un joueur, ils n'apparaissent pas plus près. */
    private static final int A_VUE = 80;
    /** Hardes comptées autour d'un joueur ; au-delà de OUBLI de tout le monde, une harde est oubliée. */
    private static final int COMPTE = 900, OUBLI = 1800, MAXIMUM = 80;
    /** À la halte, ils ne s'éloignent pas plus du centre. */
    private static final int COIN = 22;
    /** Plus loin du meneur que ça, un animal est en retard. */
    private static final int RETARD = 22;
    /** Coins à champignons retenus en tout, et autour d'une harde avant qu'elle n'en cherche plus de nouveaux. */
    private static final int COINS_MAX = 200, COINS_PROCHES = 10;
    /** Sans avancer pendant ce temps (en secondes), ils passent à l'étape suivante. */
    private static final int PATIENCE = 40;

    public static final class Harde {
        final int numero;
        final Groupe groupe;
        /** Combien ils sont encore : meneurs (cerfs) et autres. */
        int meneurs, autres;
        double x, z;
        /** Secondes de halte restantes ; ensuite, en route par ces étapes. */
        int halte;
        final List<Vec2> etapes = new ArrayList<>();

        /** Ceux qui sont là en ce moment, près d'un joueur. */
        final List<Rat> presents = new ArrayList<>();
        private @Nullable Rat meneur;
        private double plusPres;
        private int surPlace, pause, avantPause;
        /** Secondes passées ici avec ses animaux, et si son coin à champignons est prêt. */
        private int installee;
        private boolean seme;

        Harde(int numero, Groupe groupe, int meneurs, int autres, double x, double z, int halte) {
            this.numero = numero;
            this.groupe = groupe;
            this.meneurs = meneurs;
            this.autres = autres;
            this.x = x;
            this.z = z;
            this.halte = halte;
            etapeSuivie();
        }

        int effectif() {
            return meneurs + autres;
        }

        boolean enRoute() {
            return !etapes.isEmpty();
        }

        private void etapeSuivie() {
            plusPres = Double.MAX_VALUE;
            surPlace = 0;
        }

        /** L'étape est atteinte (ou abandonnée) ; après la dernière, c'est la halte. */
        private void suivante(RandomSource random) {
            etapes.removeFirst();
            etapeSuivie();
            if (!etapes.isEmpty()) return;
            halte = dureeHalte(random);
            installee = 0;
            seme = false;
        }

        private void retirer() {
            for (Rat r : presents) {
                r.harde = null;
                if (r.isAlive()) r.discard();
            }
            presents.clear();
            meneur = null;
        }

        private CompoundTag ecrire() {
            CompoundTag t = new CompoundTag();
            t.putString("Groupe", groupe.name());
            t.putInt("Meneurs", meneurs);
            t.putInt("Autres", autres);
            t.putDouble("X", x);
            t.putDouble("Z", z);
            t.putInt("Halte", halte);
            int[] e = new int[etapes.size() * 2];
            for (int i = 0; i < etapes.size(); i++) {
                e[i * 2] = Math.round(etapes.get(i).x);
                e[i * 2 + 1] = Math.round(etapes.get(i).y);
            }
            t.putIntArray("Etapes", e);
            return t;
        }

        private static @Nullable Harde lire(CompoundTag t, int numero) {
            for (Groupe g : Groupe.values()) {
                if (!g.name().equals(t.getString("Groupe"))) continue;
                Harde h = new Harde(numero, g, t.getInt("Meneurs"), t.getInt("Autres"), t.getDouble("X"), t.getDouble("Z"), t.getInt("Halte"));
                int[] e = t.getIntArray("Etapes");
                for (int i = 0; i + 1 < e.length; i += 2) h.etapes.add(new Vec2(e[i], e[i + 1]));
                return h.effectif() > 0 ? h : null;
            }
            return null;
        }
    }

    private static int dureeHalte(RandomSource random) {
        return (int) (get(HALTE) * 60 * (0.7 + 0.6 * random.nextDouble()));
    }

    // ---- sauvegarde ----

    static final class Donnees extends SavedData {
        final List<Harde> hardes = new ArrayList<>();
        /** Les coins à champignons connus (x, z), où les hardes reviennent. */
        final List<Vec2> coins = new ArrayList<>();
        private String reglages = "";
        private int numero = 1;

        static Donnees de(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new Factory<>(Donnees::new, Donnees::lire, null), "pandoramc_migration");
        }

        private static Donnees lire(CompoundTag tag, HolderLookup.Provider registries) {
            Donnees d = new Donnees();
            d.reglages = tag.getString("Reglages");
            for (Tag t : tag.getList("Hardes", Tag.TAG_COMPOUND)) {
                Harde h = Harde.lire((CompoundTag) t, d.numero);
                if (h == null) continue;
                d.hardes.add(h);
                d.numero++;
            }
            int[] c = tag.getIntArray("Coins");
            for (int i = 0; i + 1 < c.length; i += 2) d.coins.add(new Vec2(c[i], c[i + 1]));
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Reglages", reglages);
            ListTag l = new ListTag();
            for (Harde h : hardes) l.add(h.ecrire());
            tag.put("Hardes", l);
            tag.putIntArray("Coins", coins.stream().flatMap(v -> java.util.stream.Stream.of((int) v.x, (int) v.y)).toList());
            return tag;
        }
    }

    static void regler(MinecraftServer server, String json) {
        charger(json);
        Donnees d = Donnees.de(server);
        d.reglages = json(tout());
        d.setDirty();
    }

    // ---- vie des hardes ----

    private static @Nullable Terrain terrain;
    /** Pour chaque joueur, quand une nouvelle harde peut naître autour de lui. */
    private static final Map<UUID, Long> PROCHAINE = new HashMap<>();

    private static Terrain terrain(ServerLevel level) {
        if (terrain == null) terrain = Terrain.de(level);
        return terrain;
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % PERIODE != 0) return;
        ServerLevel level = server.overworld();
        Donnees d = Donnees.de(server);
        List<ServerPlayer> joueurs = level.players().stream().filter(p -> !p.isSpectator()).toList();
        if (get(ACTIF) == 0) {
            if (d.hardes.isEmpty()) return;
            d.hardes.forEach(Harde::retirer);
            d.hardes.clear();
            d.setDirty();
            return;
        }
        if (joueurs.isEmpty()) {
            // Personne : le temps s'arrête pour elles aussi.
            d.hardes.forEach(Harde::retirer);
            return;
        }
        d.hardes.removeIf(h -> {
            recompter(h);
            boolean finie = h.effectif() <= 0 || get(h.groupe.cle()) == 0 || distance(joueurs, h.x, h.z) > OUBLI;
            if (finie) h.retirer();
            return finie;
        });
        for (Harde h : d.hardes) vivre(level, d, h, joueurs);
        if (level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) for (ServerPlayer p : joueurs) naitre(level, d, p);
        d.setDirty();
    }

    private static double distance(List<ServerPlayer> joueurs, double x, double z) {
        double d = Double.MAX_VALUE;
        for (ServerPlayer p : joueurs) d = Math.min(d, Math.hypot(p.getX() - x, p.getZ() - z));
        return d;
    }

    /** Les morts sont comptés ; un animal à qui quelqu'un tient (nommé, en laisse…) quitte la harde et reste au joueur. */
    private static void recompter(Harde h) {
        h.presents.removeIf(r -> {
            boolean tue = r.isDeadOrDying() || r.getRemovalReason() == Entity.RemovalReason.KILLED;
            boolean adopte = r.hasCustomName() || r.isLeashed() || r.isPassenger() || r.isPersistenceRequired()
                    || r instanceof OwnableEntity o && o.getOwnerUUID() != null;
            if (!tue && !adopte && !r.isRemoved()) return false;
            if (tue || adopte && !r.isRemoved()) {
                if (r.id().equals(h.groupe.meneur) && h.meneurs > 0) h.meneurs--;
                else if (h.autres > 0) h.autres--;
            }
            r.harde = null;
            return true;
        });
    }

    private static void vivre(ServerLevel level, Donnees d, Harde h, List<ServerPlayer> joueurs) {
        RandomSource random = level.getRandom();
        h.meneur = choisirMeneur(h);
        h.presents.forEach(Rat::largeur);
        if (h.meneur != null) {
            h.x = h.meneur.getX();
            h.z = h.meneur.getZ();
            if (distance(joueurs, h.x, h.z) > LOIN || !level.isPositionEntityTicking(h.meneur.blockPosition())) h.retirer();
        }
        if (!h.enRoute()) {
            if (h.meneur != null) {
                rallier(level, h, random);
                nourrir(level, d, h);
            }
            if (--h.halte <= 0) partir(level, h, joueurs);
        } else if (h.meneur != null) marcher(level, h, random);
        else avancer(h, random);
        if (h.presents.size() < h.effectif() && distance(joueurs, h.x, h.z) < PROCHE) montrer(level, h);
    }

    private static @Nullable Rat choisirMeneur(Harde h) {
        if (h.meneur != null && h.presents.contains(h.meneur)) return h.meneur;
        Rat choix = null;
        for (Rat r : h.presents) if (choix == null || rang(h, r) > rang(h, choix)) choix = r;
        return choix;
    }

    private static int rang(Harde h, Rat r) {
        return r instanceof Loup l && l.alpha() ? 2 : r.id().equals(h.groupe.meneur) ? 1 : 0;
    }

    /** Loin des joueurs : le point avance à l'allure de la harde. */
    private static void avancer(Harde h, RandomSource random) {
        double reste = get(VITESSE) / 10.0;
        while (reste > 0 && h.enRoute()) {
            Vec2 e = h.etapes.getFirst();
            double dx = e.x - h.x, dz = e.y - h.z, d = Math.hypot(dx, dz);
            if (d <= reste) {
                h.x = e.x;
                h.z = e.y;
                reste -= d;
                h.suivante(random);
            } else {
                h.x += dx / d * reste;
                h.z += dz / d * reste;
                return;
            }
        }
    }

    /** À la halte : quelques champignons poussent s'il n'y en a pas, et ils repartent quand tout est mangé. */
    private static void nourrir(ServerLevel level, Donnees d, Harde h) {
        int voulu = get(COINS);
        if (voulu == 0 || get(MANGE) == 0 || !Nourriture.herbivore(h.groupe.autres)) return;
        BlockPos ici = h.meneur.blockPosition();
        if (!h.seme) {
            h.seme = true;
            Nourriture.semer(level, ici, voulu);
            if (d.coins.stream().noneMatch(c -> Math.hypot(c.x - h.x, c.y - h.z) < 40)) d.coins.add(new Vec2(ici.getX(), ici.getZ()));
            // Au-delà, le plus ancien est oublié.
            if (d.coins.size() > COINS_MAX) d.coins.removeFirst();
        }
        if (++h.installee >= 60 && h.installee % 10 == 0 && h.halte > 15 && Nourriture.compter(level, ici, 18, true) == 0) h.halte = 15;
    }

    /** Ramène un animal coincé, si personne ne le voit partir ni arriver. */
    private static boolean ramener(ServerLevel level, Rat r, double x, double z) {
        BlockPos pos = Apparitions.sol(level, Mth.floor(x), Mth.floor(z));
        if (pos == null || Apparitions.vu(level, r.blockPosition(), A_VUE) || Apparitions.vu(level, pos, A_VUE)) return false;
        Vec3 la = Vec3.atBottomCenterOf(pos);
        if (!level.noCollision(r, r.getBoundingBox().move(la.subtract(r.position())))) return false;
        r.getNavigation().stop();
        r.teleportTo(la.x, la.y, la.z);
        r.retard = 0;
        return true;
    }

    /** Ceux qui traînent loin du meneur : ils se faufilent, puis le rejoignent d'un coup si personne ne regarde. */
    private static void rallier(ServerLevel level, Harde h, RandomSource random) {
        for (Rat r : h.presents) {
            if (r.retard > 1) r.faufiler();
            r.retard = r != h.meneur && r.distanceToSqr(h.meneur) > RETARD * RETARD ? r.retard + 1 : 0;
            if (r.retard > 5 && r.getTarget() == null) ramener(level, r, h.x + random.nextInt(9) - 4, h.z + random.nextInt(9) - 4);
        }
    }

    /** Près d'un joueur : ils marchent pour de vrai ({@link MarcheGoal}) ; ici on regarde où ils en sont. */
    private static void marcher(ServerLevel level, Harde h, RandomSource random) {
        rallier(level, h, random);
        if (h.pause > 0) {
            h.pause--;
            return;
        }
        // De temps en temps, toute la harde s'arrête brouter quelques secondes.
        if (--h.avantPause <= 0) {
            if (h.avantPause == 0) h.pause = 5 + random.nextInt(6);
            h.avantPause = 45 + random.nextInt(60);
        }
        Vec2 e = h.etapes.getFirst();
        double d = Math.hypot(e.x - h.x, e.y - h.z);
        if (d < (h.etapes.size() == 1 ? 8 : 20)) h.suivante(random);
        else if (d < h.plusPres - 3) {
            h.plusPres = d;
            h.surPlace = 0;
        } else if (++h.surPlace > PATIENCE) h.suivante(random);
        else if (h.surPlace > 3) h.meneur.faufiler();
        if (h.surPlace > 7 && d > 24 && h.meneur.getTarget() == null) {
            // Coincé (ravin, clôture, fourré) : il passe l'obstacle, et les autres le rejoignent.
            double pas = 10 + random.nextDouble() * 12, cote = (random.nextDouble() - 0.5) * 12;
            double ux = (e.x - h.x) / d, uz = (e.y - h.z) / d;
            ramener(level, h.meneur, h.x + ux * pas - uz * cote, h.z + uz * pas + ux * cote);
        }
    }

    /** Fait venir ceux qui manquent, hors de la vue des joueurs. */
    private static void montrer(ServerLevel level, Harde h) {
        RandomSource random = level.getRandom();
        for (int i = 0; i < 5; i++) {
            BlockPos pos = Apparitions.sol(level, Mth.floor(h.x) + random.nextInt(4 * i + 5) - 2 * i - 2, Mth.floor(h.z) + random.nextInt(4 * i + 5) - 2 * i - 2);
            if (pos == null || Apparitions.vu(level, pos, A_VUE)) continue;
            int cerfs = 0;
            for (Rat r : h.presents) if (r.id().equals(h.groupe.meneur)) cerfs++;
            appeler(level, h, h.groupe.meneur, pos, h.meneurs - cerfs);
            if (!h.groupe.meneur.equals(h.groupe.autres)) appeler(level, h, h.groupe.autres, pos, h.autres - (h.presents.size() - cerfs));
            return;
        }
    }

    private static void appeler(ServerLevel level, Harde h, String id, BlockPos pos, int nombre) {
        Mobs.Def def = Mobs.def(id);
        if (nombre <= 0 || def == null || level.getDifficulty() == Difficulty.PEACEFUL && !def.type().get().getCategory().isFriendly()) return;
        Apparitions.groupe(level, def.type().get(), pos, nombre, level.getRandom(), m -> {
            if (!(m instanceof Rat r)) return;
            r.harde = h;
            h.presents.add(r);
        });
        h.presents.removeIf(r -> !r.isAddedToLevel());
    }

    // ---- départs et naissances ----

    /** Choisit où aller manger et se met en route. */
    private static boolean partir(ServerLevel level, Harde h, List<? extends ServerPlayer> joueurs) {
        RandomSource random = level.getRandom();
        Terrain t = terrain(level);
        int portee = get(DISTANCE);
        List<? extends ServerPlayer> voisins = joueurs.stream().filter(p -> Math.hypot(p.getX() - h.x, p.getZ() - h.z) < Math.min(COMPTE, portee)).toList();
        List<Vec2> connus = Donnees.de(level.getServer()).coins.stream().filter(c -> Math.hypot(c.x - h.x, c.y - h.z) < portee).toList();
        for (int i = 0; i < 24; i++) {
            double a = random.nextDouble() * Math.PI * 2, d, x, z;
            if (!connus.isEmpty() && i < 12 && (connus.size() >= COINS_PROCHES || random.nextBoolean())) {
                // Un coin où il y a eu à manger.
                Vec2 c = connus.get(random.nextInt(connus.size()));
                x = c.x;
                z = c.y;
            } else if (!voisins.isEmpty() && random.nextBoolean()) {
                // Une fois sur deux, dans les bois où se trouve un joueur : sinon il ne les croiserait presque jamais.
                ServerPlayer p = voisins.get(random.nextInt(voisins.size()));
                d = 35 + random.nextDouble() * 60;
                x = p.getX() + Math.cos(a) * d;
                z = p.getZ() + Math.sin(a) * d;
            } else {
                d = 150 + random.nextDouble() * (portee - 150);
                x = h.x + Math.cos(a) * d;
                z = h.z + Math.sin(a) * d;
            }
            if (Math.hypot(x - h.x, z - h.z) < 120 || !t.foret(level, x, z) || interdit(level, h.groupe, x, z)) continue;
            List<Vec2> etapes = t.trajet(level, h.x, h.z, x, z);
            if (etapes == null || etapes.size() > 2.5 * portee / 64 + 4) continue;
            h.etapes.clear();
            h.etapes.addAll(etapes);
            h.etapeSuivie();
            h.pause = 0;
            h.avantPause = 45 + random.nextInt(60);
            return true;
        }
        h.halte = 60;
        return false;
    }

    /** Une zone anti-spawn les en empêche. */
    private static boolean interdit(ServerLevel level, Groupe g, double x, double z) {
        Mobs.Def def = Mobs.def(g.autres);
        return def == null || Zones.blocked(def.type().get(), level.dimension().location().toString(), x, z);
    }

    private static void naitre(ServerLevel level, Donnees d, ServerPlayer p) {
        RandomSource random = level.getRandom();
        long now = level.getGameTime();
        Long quand = PROCHAINE.putIfAbsent(p.getUUID(), now + 100);
        if (quand == null || now < quand || d.hardes.size() >= MAXIMUM) return;
        long la = d.hardes.stream().filter(h -> Math.hypot(h.x - p.getX(), h.z - p.getZ()) < COMPTE).count();
        long attente = get(RETOUR) * 1200L;
        if (la >= get(NOMBRE)) {
            PROCHAINE.put(p.getUUID(), now + attente);
            return;
        }
        List<Groupe> possibles = java.util.Arrays.stream(Groupe.values()).filter(g -> get(g.cle()) > 0).toList();
        if (possibles.isEmpty()) return;
        // Toujours l'espèce la moins présente, pour qu'on les voie toutes.
        Map<Groupe, Integer> deja = new HashMap<>();
        for (Harde h : d.hardes) deja.merge(h.groupe, 1, Integer::sum);
        int moins = possibles.stream().mapToInt(g -> deja.getOrDefault(g, 0)).min().orElse(0);
        List<Groupe> rares = possibles.stream().filter(g -> deja.getOrDefault(g, 0) == moins).toList();
        Groupe g = rares.get(random.nextInt(rares.size()));
        for (int i = 0; i < 24; i++) {
            double a = random.nextDouble() * Math.PI * 2, dist = LOIN + 10 + random.nextDouble() * (COMPTE * 0.6 - LOIN);
            double x = p.getX() + Math.cos(a) * dist, z = p.getZ() + Math.sin(a) * dist;
            if (!terrain(level).foret(level, x, z) || interdit(level, g, x, z) || distance(level.players(), x, z) < LOIN) continue;
            creer(d, g, x, z, (int) (dureeHalte(random) * random.nextDouble()));
            // Les premières viennent vite ; une harde décimée n'est remplacée qu'après un moment.
            PROCHAINE.put(p.getUUID(), now + 40);
            return;
        }
        PROCHAINE.put(p.getUUID(), now + 1200);
    }

    private static Harde creer(Donnees d, Groupe g, double x, double z, int halte) {
        int n = Math.max(1, get(g.cle()) > 0 ? get(g.cle()) : 4);
        boolean mixte = !g.meneur.equals(g.autres);
        int meneurs = mixte ? Math.max(1, Math.round(n / 6F)) : n;
        Harde h = new Harde(d.numero++, g, meneurs, n - meneurs, x, z, Math.max(5, halte));
        d.hardes.add(h);
        d.setDirty();
        return h;
    }

    // ---- menu Systèmes › Mob › Migration ----

    /** Une harde vue du menu. {@code reste} : secondes de halte, ou blocs à parcourir si elle est en route. */
    public record Vue(int numero, String nom, int effectif, int x, int z, boolean enRoute, int reste, boolean presente) {}

    static String vues(MinecraftServer server) {
        JsonArray l = new JsonArray();
        for (Harde h : Donnees.de(server).hardes) {
            JsonObject o = new JsonObject();
            o.addProperty("numero", h.numero);
            o.addProperty("nom", h.groupe.label);
            o.addProperty("effectif", h.effectif());
            o.addProperty("x", Mth.floor(h.x));
            o.addProperty("z", Mth.floor(h.z));
            o.addProperty("enRoute", h.enRoute());
            double reste = h.halte, x = h.x, z = h.z;
            if (h.enRoute()) {
                reste = 0;
                for (Vec2 e : h.etapes) {
                    reste += Math.hypot(e.x - x, e.y - z);
                    x = e.x;
                    z = e.y;
                }
            }
            o.addProperty("reste", (int) reste);
            o.addProperty("presente", !h.presents.isEmpty());
            l.add(o);
        }
        return l.toString();
    }

    public static List<Vue> lireVues(String json) {
        List<Vue> l = new ArrayList<>();
        for (JsonElement e : JsonParser.parseString(json).getAsJsonArray()) {
            JsonObject o = e.getAsJsonObject();
            l.add(new Vue(o.get("numero").getAsInt(), o.get("nom").getAsString(), o.get("effectif").getAsInt(), o.get("x").getAsInt(),
                    o.get("z").getAsInt(), o.get("enRoute").getAsBoolean(), o.get("reste").getAsInt(), o.get("presente").getAsBoolean()));
        }
        return l;
    }

    private static @Nullable Harde harde(MinecraftServer server, int numero) {
        for (Harde h : Donnees.de(server).hardes) if (h.numero == numero) return h;
        return null;
    }

    /** Fait partir une harde tout de suite. */
    static boolean partir(ServerPlayer admin, int numero) {
        Harde h = harde(admin.server, numero);
        ServerLevel level = admin.server.overworld();
        return h != null && partir(level, h, level.players());
    }

    /** Emmène un admin à côté d'une harde. */
    static boolean rejoindre(ServerPlayer admin, int numero) {
        Harde h = harde(admin.server, numero);
        if (h == null) return false;
        ServerLevel level = admin.server.overworld();
        // Un peu à l'écart, pour qu'elle ne surgisse pas sur lui ni ne détale aussitôt.
        int x = Mth.floor(h.x) + (h.presents.isEmpty() ? 50 : 30), z = Mth.floor(h.z);
        level.getChunk(x >> 4, z >> 4);
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        admin.teleportTo(level, x + 0.5, y, z + 0.5, 90F, 0F);
        return true;
    }

    /** Crée une harde à une centaine de blocs d'un admin et la fait passer par chez lui, même hors d'une forêt. */
    static boolean appeler(ServerPlayer admin, String groupe) {
        ServerLevel level = admin.server.overworld();
        if (admin.level() != level || get(ACTIF) == 0) return false;
        RandomSource random = level.getRandom();
        for (Groupe g : Groupe.values()) {
            if (!g.name().equals(groupe) || get(g.cle()) == 0) continue;
            Donnees d = Donnees.de(admin.server);
            // Elle arrive par derrière lui, pour ne pas surgir sous ses yeux.
            for (int i = 0; i < 24; i++) {
                double a = Math.toRadians(admin.getYRot() - 90) + (random.nextDouble() - 0.5) * (1 + i * 0.2), dist = 70 + random.nextDouble() * 35;
                double x = admin.getX() + Math.cos(a) * dist, z = admin.getZ() + Math.sin(a) * dist;
                BlockPos sol = Apparitions.sol(level, Mth.floor(x), Mth.floor(z));
                if (sol == null || interdit(level, g, x, z)) continue;
                Vec2 but = new Vec2((float) (admin.getX() * 2 - x), (float) (admin.getZ() * 2 - z));
                Harde h = creer(d, g, x, z, 60);
                h.etapes.add(new Vec2((float) admin.getX(), (float) admin.getZ()));
                h.etapes.add(but);
                h.avantPause = 200;
                return true;
            }
            return false;
        }
        return false;
    }

    // ---- serveur ----

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        charger(Donnees.de(event.getServer()).reglages);
        terrain = null;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        valeurs = Map.of();
        PROCHAINE.clear();
        Nourriture.clear();
        terrain = null;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PROCHAINE.remove(event.getEntity().getUUID());
    }

    // ---- la marche ----

    /** En route : le meneur va d'étape en étape, les autres suivent chacun à leur place. À la halte : ils ne s'éloignent pas. */
    static final class MarcheGoal extends Goal {
        private final Rat mob;
        private int attente, echecs;

        MarcheGoal(Rat mob) {
            this.mob = mob;
            setFlags(EnumSet.of(Flag.MOVE));
        }

        private boolean loin(Harde h) {
            double dx = mob.getX() - h.x, dz = mob.getZ() - h.z;
            return dx * dx + dz * dz > COIN * COIN;
        }

        @Override
        public boolean canUse() {
            Harde h = mob.harde;
            if (h == null || h.meneur == null || mob.getTarget() != null) return false;
            // Une meute suit déjà son alpha à sa façon.
            if (mob != h.meneur && mob instanceof Loup && h.meneur instanceof Loup l && l.alpha()) return false;
            return h.enRoute() ? h.pause == 0 : mob != h.meneur && loin(h);
        }

        @Override
        public void start() {
            attente = 0;
            echecs = 0;
            // Les bois sont pleins de troncs et de branches : il cherche son passage plus longtemps que d'habitude.
            mob.getNavigation().setMaxVisitedNodesMultiplier(5);
        }

        @Override
        public void stop() {
            mob.getNavigation().stop();
            mob.getNavigation().resetMaxVisitedNodesMultiplier();
        }

        /** La vitesse de course de Minecraft compte au carré : voir {@link Rat#applyStats}. */
        private double allure(double blocs) {
            return Math.min(1, Math.sqrt(blocs / Math.max(0.5, Mobs.get(mob.id(), "course") / 10.0)));
        }

        @Override
        public void tick() {
            Harde h = mob.harde;
            // Appelé un tick sur deux.
            if (h == null || h.meneur == null || --attente > 0) return;
            attente = 5;
            double v = get(VITESSE) / 10.0;
            if (mob == h.meneur) {
                mener(h, v);
                return;
            }
            // Sa place derrière le meneur, toujours la même.
            int rang = Math.max(0, h.presents.indexOf(mob));
            double cote = (rang % 2 == 0 ? 1 : -1) * (1.6 + rang % 3 * 1.5), arriere = 3 + rang * 1.5;
            Vec3 f = Vec3.directionFromRotation(0F, h.meneur.yBodyRot);
            double x = h.meneur.getX() - f.x * arriere - f.z * cote, z = h.meneur.getZ() - f.z * arriere + f.x * cote;
            double d = Math.hypot(x - mob.getX(), z - mob.getZ());
            if (d < 2) return;
            double vite = allure(d > 14 ? v * 2.2 : d > 5 ? v * 1.35 : v);
            if (!mob.getNavigation().moveTo(x, h.meneur.getY(), z, vite)) mob.getNavigation().moveTo(h.meneur, vite);
        }

        private void mener(Harde h, double v) {
            if (!h.enRoute()) return;
            // Il attend les retardataires, sauf ceux qui sont vraiment perdus.
            for (Rat r : h.presents) {
                double d = r.distanceToSqr(mob);
                if (d > RETARD * RETARD && r.retard < 7) {
                    mob.getNavigation().stop();
                    return;
                }
            }
            if (!mob.getNavigation().isDone()) return;
            Vec2 e = h.etapes.getFirst();
            Vec3 but = new Vec3(e.x, mob.getY(), e.y);
            double reste = Math.hypot(e.x - mob.getX(), e.y - mob.getZ()), gain = -1e9;
            Path choix = null;
            // Le chemin qui l'avance le plus ; après un échec, n'importe lequel qui le sort de là.
            for (int i = 0; i < 3 && gain < 12; i++) {
                Vec3 pas = LandRandomPos.getPosTowards(mob, 20, 10, but);
                Path p = pas == null ? null : mob.getNavigation().createPath(BlockPos.containing(pas), 1, 32);
                if (p == null || p.getEndNode() == null) continue;
                Vec3 fin = p.getEndNode().asVec3();
                double g = reste - Math.hypot(e.x - fin.x, e.y - fin.z);
                if (echecs > 0) g += Math.hypot(fin.x - mob.getX(), fin.z - mob.getZ()) * Math.min(1.5, echecs * 0.5);
                if (g > gain) {
                    gain = g;
                    choix = p;
                }
            }
            if (choix != null && gain > 2.5 && mob.getNavigation().moveTo(choix, allure(v))) echecs = 0;
            else if (++echecs > 1) mob.faufiler();
        }
    }

    /** Pour {@link Apparitions} : cet animal est compté dans une harde, qui décide de son sort. */
    static boolean membre(Entity e) {
        return e instanceof Rat r && r.harde != null;
    }
}
