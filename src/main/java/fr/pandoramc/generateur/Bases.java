package fr.pandoramc.generateur;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.Gson;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.blason.Blason;
import fr.pandoramc.blason.Drapeaux;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Les bases : chaque générateur posé est le cœur d'une base (ce qui remplace les factions). Un terminal se relie
 * tout seul au générateur le plus proche ; il ne marche que si ce générateur tourne. Une faction a un nom, des
 * grades et des comptes (voir Comptes) : on se connecte aux terminaux avec un compte, ses droits règlent ce qu'il voit.
 */
public final class Bases {
    /** Portée de la liaison terminal → générateur (blocs, à l'horizontale ; 16 en hauteur, plus pour les gros : voir Modele). */
    public static final int RANGE = 32, RANGE_Y = 16, MIN_RANGE = 8, MAX_RANGE = 128, DEFAULT_COLOR = 0xE8A33D;

    private Bases() {}

    static final class Base {
        String name = "";
        /** Réglages de l'admin : couleur, portée des terminaux, fréquence des pannes (0 jamais … 3 fréquentes), verrou. */
        int color = DEFAULT_COLOR, range = RANGE, pannes = 2;
        /** Carburant : taille du réservoir (L) et consommation en marche (L/h), voir Carburant. */
        int reservoir = Carburant.RESERVOIR, conso = Carburant.CONSO;
        boolean verrou;
        /** Joueurs Minecraft connectés à un compte de la faction : UUID → pseudo du compte. */
        Map<String, String> members = new LinkedHashMap<>();
        /** Faction créée depuis un PC administration : grades (ordre = hiérarchie, 1er = dirigeant) et comptes (voir Comptes). */
        boolean creee;
        int nextGrade = 1;
        List<Comptes.Grade> grades = new ArrayList<>();
        Map<String, Comptes.Compte> comptes = new LinkedHashMap<>();
        /** Membres de la faction (joueurs ajoutés par pseudo) : UUID → membre, avec son grade (voir Comptes). */
        Map<String, Comptes.Membre> membres = new LinkedHashMap<>();
        /** Protection retirée par un admin (/generateur deproteger) : le générateur redevient cassable. */
        boolean deprotege;
        /** Blason (null : pas encore créé) et identifiant donné aux drapeaux posés, tiré au hasard (vide : pas encore). */
        Blason blason;
        String drapeau = "";
    }

    static final class State {
        Set<String> generators = new LinkedHashSet<>();
        Map<String, Base> bases = new LinkedHashMap<>();
        /** Taille du générateur posé, quand ce n'est pas le petit (voir Modele). */
        Map<String, Modele> modeles = new LinkedHashMap<>();
    }

    private static final Gson GSON = new Gson();
    /** Quelque chose a changé depuis le dernier envoi des blasons (voir Drapeaux). */
    private static boolean change;

    static final class Data extends SavedData {
        State state = new State();

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), "pandoramc_bases");
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data d = new Data();
            try {
                State s = GSON.fromJson(tag.getString("Bases"), State.class);
                if (s != null) {
                    if (s.generators == null) s.generators = new LinkedHashSet<>();
                    if (s.bases == null) s.bases = new LinkedHashMap<>();
                    if (s.modeles == null) s.modeles = new LinkedHashMap<>();
                    d.state = s;
                }
            } catch (Exception e) {
                PandoraMC.LOGGER.error("PandoraMC : bases illisibles", e);
            }
            return d;
        }

        @Override
        public void setDirty(boolean dirty) {
            super.setDirty(dirty);
            change |= dirty;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putString("Bases", GSON.toJson(state));
            return tag;
        }
    }

    public static String key(Level level, BlockPos pos) {
        return level.dimension().location() + "|" + pos.asLong();
    }

    /** Position d'une clé de base (sans la dimension). */
    public static BlockPos pos(String key) {
        try {
            return BlockPos.of(Long.parseLong(key.substring(key.indexOf('|') + 1)));
        } catch (Exception e) {
            return BlockPos.ZERO;
        }
    }

    /** Le monde d'une clé de base. */
    static ServerLevel level(MinecraftServer server, String key) {
        int bar = key.indexOf('|');
        if (bar < 0) return null;
        net.minecraft.resources.ResourceLocation dim = net.minecraft.resources.ResourceLocation.tryParse(key.substring(0, bar));
        return dim == null ? null : server.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, dim));
    }

    // --- Générateurs posés --------------------------------------------------------------------------

    static void placed(ServerLevel level, BlockPos pos) {
        Data d = Data.get(level.getServer());
        String key = key(level, pos);
        if (d.state.generators.add(key)) d.setDirty();
        Modele m = Modele.en(level, pos);
        if (m == modele(level.getServer(), key)) return;
        // Une autre taille qu'avant à cet endroit : ses réglages de départ remplacent ceux de l'ancienne.
        if (m == Modele.PETIT) d.state.modeles.remove(key);
        else d.state.modeles.put(key, m);
        Base b = d.state.bases.get(key);
        if (b != null) regler(b, m);
        d.setDirty();
    }

    /** Taille du générateur de cette clé (connue même si l'endroit n'est pas chargé). */
    static Modele modele(MinecraftServer server, String key) {
        Modele m = Data.get(server).state.modeles.get(key);
        return m == null ? Modele.PETIT : m;
    }

    private static Base regler(Base b, Modele m) {
        b.range = m.portee;
        b.reservoir = m.reservoir;
        b.conso = m.conso;
        return b;
    }

    /** Il va devenir plus gros sur place : sa faction reste, et les réglages de l'admin aussi (voir Amelioration). */
    static void agrandir(MinecraftServer server, String key, Modele de, Modele vers) {
        Data d = Data.get(server);
        d.state.modeles.put(key, vers);
        Base b = d.state.bases.get(key);
        if (b != null) {
            b.range = vers.porteeApres(b.range);
            b.reservoir = vers.reservoirApres(b.reservoir);
            b.conso = vers.consoApres(de, b.conso);
        }
        d.setDirty();
    }

    static int portee(MinecraftServer server, String key) {
        Base b = get(server, key);
        return b == null ? modele(server, key).portee : b.range;
    }

    static void removed(ServerLevel level, BlockPos pos) {
        Data d = Data.get(level.getServer());
        String key = key(level, pos);
        if (d.state.generators.remove(key)) d.setDirty();
        // Une faction restée sans générateur garde ses réglages : on garde aussi leur taille.
        if (!d.state.bases.containsKey(key) && d.state.modeles.remove(key) != null) d.setDirty();
    }

    /** Le générateur le plus proche de ce point (même dimension, à portée), ou null. */
    public static BlockPos nearest(ServerLevel level, BlockPos at) {
        Data d = Data.get(level.getServer());
        String dim = level.dimension().location() + "|";
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        List<String> gone = new ArrayList<>();
        for (String k : d.state.generators) {
            if (!k.startsWith(dim)) continue;
            BlockPos p = pos(k);
            Base b = d.state.bases.get(k);
            Modele m = d.state.modeles.getOrDefault(k, Modele.PETIT);
            int r = b == null ? m.portee : b.range;
            if (Math.abs(p.getX() - at.getX()) > r || Math.abs(p.getZ() - at.getZ()) > r || Math.abs(p.getY() - at.getY()) > RANGE_Y * (m.ordinal() + 1)) continue;
            if (level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof GeneratorBlock)) {
                gone.add(k);
                continue;
            }
            double dist = p.distSqr(at);
            if (dist < bestDist) {
                bestDist = dist;
                best = p;
            }
        }
        if (!gone.isEmpty()) {
            d.state.generators.removeAll(gone);
            d.setDirty();
        }
        if (best == null) best = scan(level, at);
        return best;
    }

    /**
     * Générateurs posés avant cette liste, ou livrés avec la carte : on les cherche autour du terminal.
     * C'est demandé chaque seconde par chaque appareil sans générateur : on n'ouvre que les sections de 16 blocs qui en contiennent un.
     */
    private static BlockPos scan(ServerLevel level, BlockPos at) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        BlockPos min = at.offset(-20, -8, -20), max = at.offset(20, 8, 20);
        for (SectionPos c : (Iterable<SectionPos>) SectionPos.betweenClosedStream(SectionPos.of(min).x(), SectionPos.of(min).y(), SectionPos.of(min).z(),
                SectionPos.of(max).x(), SectionPos.of(max).y(), SectionPos.of(max).z())::iterator) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(c.x(), c.z());
            int i = level.getSectionIndexFromSectionY(c.y());
            if (chunk == null || i < 0 || i >= chunk.getSectionsCount() || !chunk.getSection(i).maybeHas(s -> s.getBlock() instanceof GeneratorBlock)) continue;
            for (BlockPos p : BlockPos.betweenClosed(Math.max(min.getX(), c.minBlockX()), Math.max(min.getY(), c.minBlockY()), Math.max(min.getZ(), c.minBlockZ()),
                    Math.min(max.getX(), c.maxBlockX()), Math.min(max.getY(), c.maxBlockY()), Math.min(max.getZ(), c.maxBlockZ()))) {
                if (!(chunk.getBlockState(p).getBlock() instanceof GeneratorBlock)) continue;
                placed(level, p.immutable());
                double dist = p.distSqr(at);
                if (dist < bestDist) {
                    bestDist = dist;
                    best = p.immutable();
                }
            }
        }
        return best;
    }

    /** État d'un générateur, ou null s'il n'est plus là. */
    public static GeneratorBlock.Etat etat(ServerLevel level, BlockPos gen) {
        if (gen == null || !level.isLoaded(gen)) return null;
        BlockState s = level.getBlockState(gen);
        return s.getBlock() instanceof GeneratorBlock g ? g.etat() : null;
    }

    /** Le terminal a-t-il du courant (générateur le plus proche allumé) ? */
    public static boolean powered(ServerLevel level, BlockPos pc) {
        return etat(level, nearest(level, pc)) == GeneratorBlock.Etat.ALLUME;
    }

    /** La base du terminal (clé du générateur le plus proche), ou "" s'il n'y en a pas. */
    public static String baseOf(ServerLevel level, BlockPos pc) {
        BlockPos g = nearest(level, pc);
        return g == null ? "" : key(level, g);
    }

    /** Message expliquant pourquoi le terminal ne marche pas (ou null s'il a du courant). */
    public static String noPower(ServerLevel level, BlockPos pc) {
        BlockPos g = nearest(level, pc);
        GeneratorBlock.Etat e = etat(level, g);
        if (g == null) return "Pas de courant : aucun générateur à portée.";
        if (e == GeneratorBlock.Etat.PANNE) return "Pas de courant : le générateur est en panne.";
        if (e != GeneratorBlock.Etat.ALLUME) return "Pas de courant : le générateur est éteint.";
        return null;
    }

    // --- Membres et nom -----------------------------------------------------------------------------

    private static Base base(MinecraftServer server, String key) {
        Data d = Data.get(server);
        Base b = d.state.bases.computeIfAbsent(key, k -> regler(new Base(), modele(server, k)));
        return b;
    }

    /** Nom de la faction de ce générateur (par défaut « Faction x z »). */
    public static String name(MinecraftServer server, String key) {
        if (key.isEmpty()) return "";
        Base b = Data.get(server).state.bases.get(key);
        if (b != null && !b.name.isBlank()) return b.name;
        BlockPos p = pos(key);
        return "Faction " + p.getX() + " " + p.getZ();
    }

    public static void rename(MinecraftServer server, String key, String name) {
        if (key.isEmpty()) return;
        StringBuilder clean = new StringBuilder();
        for (char c : name.toCharArray()) if (c >= 32 && c != 127 && c != '§' && clean.length() < 32) clean.append(c);
        base(server, key).name = clean.toString().strip();
        Data.get(server).setDirty();
    }

    // --- Réglages de l'admin (voir BaseAdmin) ------------------------------------------------------

    static Base get(MinecraftServer server, String key) {
        return Data.get(server).state.bases.get(key);
    }

    static Base edit(MinecraftServer server, String key) {
        Data.get(server).setDirty();
        return base(server, key);
    }

    static Set<String> generators(MinecraftServer server) {
        return Data.get(server).state.generators;
    }

    public static int color(MinecraftServer server, String key) {
        Base b = get(server, key);
        return b == null ? DEFAULT_COLOR : b.color;
    }

    // --- Blason et drapeaux (voir fr.pandoramc.blason) --------------------------------------------

    static Blason blason(Base b) {
        return b == null || b.blason == null ? Blason.DEFAUT : b.blason;
    }

    /** Identifiant de cette faction pour ses drapeaux posés. */
    public static String identifiant(MinecraftServer server, String key) {
        Base b = base(server, key);
        if (b.drapeau == null || b.drapeau.isEmpty()) {
            b.drapeau = java.util.UUID.randomUUID().toString().substring(0, 13);
            Data.get(server).setDirty();
        }
        return b.drapeau;
    }

    /** Vrai une fois après chaque changement. */
    public static boolean aChange() {
        boolean c = change;
        change = false;
        return c;
    }

    /** Ce que tous les joueurs savent de chaque faction créée, par identifiant. */
    public static Map<String, Drapeaux.Fiche> fiches(MinecraftServer server) {
        Map<String, Drapeaux.Fiche> out = new LinkedHashMap<>();
        for (String key : Comptes.creees(server)) out.put(identifiant(server, key), new Drapeaux.Fiche(name(server, key), color(server, key), blason(get(server, key))));
        return out;
    }

    /** Fréquence des pannes du générateur posé ici (0 jamais, 1 rares, 2 normales, 3 fréquentes). */
    static int pannes(ServerLevel level, BlockPos pos) {
        Base b = get(level.getServer(), key(level, pos));
        return b == null ? 2 : b.pannes;
    }

    /**
     * Qui ne peut pas allumer / éteindre ce générateur. Faction créée (membres ou comptes) : seuls ses membres
     * avec le droit « générateur » (et les admins). Pas encore de faction : tout le monde, sauf si l'admin l'a verrouillé.
     */
    static boolean locked(ServerLevel level, BlockPos pos, ServerPlayer player) {
        String k = key(level, pos);
        Base b = get(level.getServer(), k);
        if (b == null || BaseAdmin.isAdmin(player)) return false;
        if (!b.membres.isEmpty() || !b.comptes.isEmpty()) {
            return !Comptes.hasByPlayer(level.getServer(), k, player.getStringUUID(), "generateur");
        }
        return b.verrou && !Comptes.isMember(b, player.getStringUUID());
    }

    public static int memberCount(MinecraftServer server, String key) {
        Base b = Data.get(server).state.bases.get(key);
        return b == null ? 0 : Math.max(b.membres.size(), b.comptes.size());
    }

    /** Toutes les factions (générateurs posés), triées par nom : pour la liste déroulante du menu admin des PNJ. */
    public static List<String> factions(MinecraftServer server) {
        List<String> keys = new ArrayList<>(Data.get(server).state.generators);
        keys.sort((a, b) -> name(server, a).compareToIgnoreCase(name(server, b)));
        return keys;
    }

    /** État du générateur de cette clé de base, ou null s'il est dans un endroit non chargé (ou retiré). */
    public static GeneratorBlock.Etat etat(MinecraftServer server, String key) {
        ServerLevel level = level(server, key);
        return level == null ? null : etat(level, pos(key));
    }

    // --- Protection et suppression ----------------------------------------------------------------

    /** Incassable (même en créatif ou OP) tant que sa faction existe, sauf protection retirée par un admin. */
    static boolean protege(MinecraftServer server, String key) {
        Base b = Data.get(server).state.bases.get(key);
        return b != null && b.creee && !b.deprotege;
    }

    /** Remet ou retire la protection ; false s'il n'y a pas de faction créée sur ce générateur. */
    static boolean setProtege(MinecraftServer server, String key, boolean on) {
        Data d = Data.get(server);
        Base b = d.state.bases.get(key);
        if (b == null || !b.creee) return false;
        b.deprotege = !on;
        d.setDirty();
        return true;
    }

    /** Générateurs posés, puis factions dont le générateur a disparu (cassé avant la protection) : pour le menu F6. */
    static List<String> listed(MinecraftServer server) {
        State s = Data.get(server).state;
        List<String> all = new ArrayList<>(s.generators);
        for (Map.Entry<String, Base> e : s.bases.entrySet()) {
            if (e.getValue().creee && !s.generators.contains(e.getKey())) all.add(e.getKey());
        }
        return all;
    }

    static boolean orphan(MinecraftServer server, String key) {
        return !Data.get(server).state.generators.contains(key);
    }

    /**
     * Supprime vraiment la faction : membres, comptes, grades et réglages effacés, sessions PC fermées, stats oubliées.
     * Ses membres peuvent ensuite rejoindre ou créer une autre faction. Le générateur est retiré du monde (il tombe au
     * sol en objet, son carburant aussi) : la faction disparaît de la liste du menu F6.
     */
    static boolean delete(MinecraftServer server, String key) {
        Data d = Data.get(server);
        Base b = d.state.bases.get(key);
        if (b == null && !d.state.generators.contains(key)) return false;
        String nom = name(server, key);
        d.state.bases.remove(key);
        d.state.generators.remove(key);
        d.state.modeles.remove(key);
        d.setDirty();
        ServerLevel level = level(server, key);
        BlockPos p = pos(key);
        // Le bloc (chargé au besoin) tombe en objet ; onRemove vide aussi le carburant.
        if (level != null && level.getBlockState(p).getBlock() instanceof GeneratorBlock) level.destroyBlock(p, true);
        Ressources.forget(server, key);
        fr.pandoramc.immobilier.ImmobilierNetwork.fermer(server, key, nom);
        if (b != null) {
            try {
                Comptes.dissolve(server, b, nom);
            } catch (RuntimeException e) {
                PandoraMC.LOGGER.warn("Faction {} supprimée, mais prévenir ses membres a échoué", key, e);
            }
        }
        return true;
    }
}
