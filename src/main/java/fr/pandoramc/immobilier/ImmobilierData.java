package fr.pandoramc.immobilier;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import fr.pandoramc.catalogue.Catalogues;
import fr.pandoramc.generateur.Bases;
import fr.pandoramc.generateur.Comptes;
import fr.pandoramc.immobilier.Immobilier.Bien;
import fr.pandoramc.immobilier.Immobilier.Categorie;
import fr.pandoramc.immobilier.Immobilier.Etat;
import fr.pandoramc.immobilier.Immobilier.Reglages;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Les agences immobilières du monde, gardées avec la sauvegarde. Une par faction (clé = celle de la faction), plus celle du serveur
 * (clé vide, tenue par le staff) et celles des factions dissoutes (« fermee:n »), que le staff peut confier à une autre faction.
 */
final class ImmobilierData extends SavedData {
    static final String FERMEE = "fermee:";
    final Map<String, Etat> agences = new LinkedHashMap<>();
    /** Agence reprise par une autre : ancienne clé → nouvelle (les livres déjà posés suivent). */
    private final Map<String, String> suites = new LinkedHashMap<>();
    /** Messages gardés pour des joueurs absents, lus à leur prochaine connexion. */
    private final Map<UUID, List<String>> courrier = new LinkedHashMap<>();
    private int prochain = 1;
    /** Biens mesurés et habités, donc protégés ; null = à refaire, quelque chose a changé. */
    private List<Bien> habites;

    List<Bien> habites() {
        if (habites == null) {
            // Un terrain d'avant le mètre couvre toute la hauteur : il n'est protégé qu'une fois mesuré à nouveau.
            habites = agences.values().stream().flatMap(e -> e.biens.stream())
                    .filter(b -> b.habitant != null && b.supprime == 0 && b.terrain != null && b.terrain.haut() > 0).toList();
        }
        return habites;
    }

    @Override
    public void setDirty(boolean dirty) {
        habites = null;
        super.setDirty(dirty);
    }

    void courrier(UUID qui, String message) {
        List<String> l = courrier.computeIfAbsent(qui, k -> new ArrayList<>());
        l.add(message);
        if (l.size() > 10) l.remove(0);
        setDirty();
    }

    List<String> releverCourrier(UUID qui) {
        List<String> l = courrier.remove(qui);
        if (l == null) return List.of();
        setDirty();
        return l;
    }

    static ImmobilierData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(ImmobilierData::new, ImmobilierData::load, null), "pandoramc_immobilier");
    }

    /** Numéro unique d'un bien, d'une catégorie ou d'une photo, toutes agences confondues. */
    int numero() {
        setDirty();
        return prochain++;
    }

    /** L'agence que désigne cette clé aujourd'hui. */
    String suivre(MinecraftServer server, String cle) {
        for (int i = 0; i < 16; i++) {
            if (!cle.isEmpty() && Comptes.created(server, cle)) return cle;
            String suite = suites.get(cle);
            if (suite == null) return cle;
            cle = suite;
        }
        return cle;
    }

    /** L'agence de cette clé, créée à la première visite ; null si la clé ne désigne plus rien. */
    Etat agence(MinecraftServer server, String cle) {
        Etat e = agences.get(cle);
        if (e != null) return e;
        boolean faction = !cle.isEmpty() && Comptes.created(server, cle);
        if (!cle.isEmpty() && !faction) return null;
        e = new Etat();
        int tout = 0b11111111, box = 0b00011001;
        e.categories.addAll(List.of(
                new Categorie(numero(), "Appartements", 0xB24A2C, true, false, 7, 5, tout & ~(1 << 6)),
                new Categorie(numero(), "Stockages", 0xD9A441, true, true, 7, 4, box),
                new Categorie(numero(), "Maisons", 0x4F7A45, true, true, 7, 5, tout & ~(1 << 2)),
                new Categorie(numero(), "Abris", 0x5B6070, true, false, 7, 5, 0b01111011)));
        if (faction) e.reglages = nommer(e.reglages, Bases.name(server, cle));
        agences.put(cle, e);
        return e;
    }

    private static Reglages nommer(Reglages r, String nom) {
        return new Reglages(Catalogues.clean(nom, Immobilier.AGENCE), r.appareil(), r.taille(), r.surTerrain(), r.marge(), r.cacher(), r.main(), r.garde(), r.sale());
    }

    /** Clé de l'agence qui a ce bien, ou null. */
    String cleDuBien(int id) {
        for (Map.Entry<String, Etat> e : agences.entrySet()) if (e.getValue().bien(id) != null) return e.getKey();
        return null;
    }

    /** La faction n'existe plus : son agence est mise de côté avec ses biens. */
    void fermer(String cle, String nom) {
        Etat e = agences.remove(cle);
        if (e == null) return;
        setDirty();
        if (e.biens.isEmpty()) return;
        e.ancienne = nom;
        e.agents.clear();
        for (Bien b : e.biens) {
            b.agent = null;
            b.agentNom = "";
        }
        String n = FERMEE + numero();
        agences.put(n, e);
        suites.put(cle, n);
    }

    /** Verse les biens de {@code de} dans l'agence {@code vers} ; faux s'il n'y a pas la place. */
    boolean confier(MinecraftServer server, String de, String vers) {
        Etat a = agences.get(de), b = agence(server, vers);
        if (a == null || b == null || a == b || a.biens.size() + b.biens.size() > Immobilier.MAX_BIENS) return false;
        Map<Integer, Integer> rayons = new LinkedHashMap<>();
        for (Categorie c : a.categories) {
            if (a.biens.stream().noneMatch(x -> x.categorie == c.id())) continue;
            Categorie meme = b.categories.stream().filter(x -> x.nom().equalsIgnoreCase(c.nom())).findFirst().orElse(null);
            // Plus de place pour un rayon de plus : ses biens vont dans le premier.
            if (meme == null && b.categories.size() < Immobilier.MAX_CATEGORIES) b.categories.add(meme = c);
            rayons.put(c.id(), (meme == null ? b.categories.get(0) : meme).id());
        }
        for (Bien x : a.biens) {
            x.categorie = rayons.getOrDefault(x.categorie, b.categories.get(0).id());
            x.agent = null;
            x.agentNom = "";
            b.biens.add(x);
        }
        agences.remove(de);
        suites.put(de, vers);
        suites.remove(vers);
        setDirty();
        return true;
    }

    private static ImmobilierData load(CompoundTag tag, HolderLookup.Provider registries) {
        ImmobilierData d = new ImmobilierData();
        // Avant les agences de faction : un seul catalogue pour tout le serveur, qui reste celui du staff.
        if (tag.contains("Etat", Tag.TAG_COMPOUND)) d.agences.put("", Etat.load(tag.getCompound("Etat"), registries));
        CompoundTag a = tag.getCompound("Agences"), s = tag.getCompound("Suites");
        for (String k : a.getAllKeys()) d.agences.put(k, Etat.load(a.getCompound(k), registries));
        for (String k : s.getAllKeys()) d.suites.put(k, s.getString(k));
        for (Tag x : tag.getList("Courrier", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) x;
            List<String> l = new ArrayList<>();
            for (Tag m : t.getList("Messages", Tag.TAG_STRING)) l.add(m.getAsString());
            if (t.hasUUID("Joueur")) d.courrier.put(t.getUUID("Joueur"), l);
        }
        d.prochain = Math.max(1, tag.getInt("Prochain"));
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag a = new CompoundTag(), s = new CompoundTag();
        agences.forEach((k, e) -> a.put(k, e.save(registries)));
        suites.forEach(s::putString);
        ListTag lettres = new ListTag();
        courrier.forEach((qui, l) -> {
            CompoundTag t = new CompoundTag();
            ListTag m = new ListTag();
            for (String x : l) m.add(StringTag.valueOf(x));
            t.putUUID("Joueur", qui);
            t.put("Messages", m);
            lettres.add(t);
        });
        tag.put("Courrier", lettres);
        tag.put("Agences", a);
        tag.put("Suites", s);
        tag.putInt("Prochain", prochain);
        return tag;
    }
}
