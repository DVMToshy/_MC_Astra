package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.List;

/**
 * Les comportements tout prêts qu'on choisit pour chaque monstre dans Systèmes › Mob.
 * L'ordre compte : il est gardé dans la sauvegarde par sa position, on ajoute donc toujours à la fin.
 * Les sens (sourd, aveugle) se combinent avec n'importe quel comportement.
 */
public enum Comportement {
    FUYANT("Fuyant", "Fuit dès qu'on le regarde et reste caché"),
    CURIEUX("Curieux", "Rôde autour des joueurs, détale si on l'approche"),
    NEUTRE("Neutre", "Vit sa vie, se défend si on le frappe"),
    AGRESSIF("Agressif", "Attaque les joueurs qu'il repère"),
    TRES_AGRESSIF("Très agressif", "Traque sans lâcher, plus vite, appelle les siens"),
    PAISIBLE("Paisible", "Ignore les joueurs, fuit si on le frappe");

    public final String label;
    public final String desc;

    Comportement(String label, String desc) {
        this.label = label;
        this.desc = desc;
    }

    public static Comportement of(int index) {
        Comportement[] all = values();
        return all[Math.max(0, Math.min(all.length - 1, index))];
    }

    /** Il attaque (de lui-même ou quand on le frappe). */
    public boolean fights() {
        return this == NEUTRE || this == AGRESSIF || this == TRES_AGRESSIF;
    }

    // ---- réglages ----

    /** Clés des réglages de comportement (communes à tous les monstres). */
    public static final String KEY = "comportement", DEAF = "sourd", BLIND = "aveugle";
    /** Chasse les autres animaux (voir {@link Chasse}), et combien de secondes il s'arrête après une prise. */
    public static final String CHASSE = "chasse", CHASSE_PAUSE = "chasse_pause";

    /** Un réglage de comportement et les comportements pour lesquels il sert (un bit par comportement). */
    public record Setting(Mobs.Stat stat, int mask) {
        public boolean shownFor(Comportement c) {
            return (mask & (1 << c.ordinal())) != 0;
        }
    }

    private static int mask(Comportement... list) {
        int m = 0;
        for (Comportement c : list) m |= 1 << c.ordinal();
        return m;
    }

    /** Les réglages d'un mob qui peut s'en prendre aux animaux. */
    static List<Setting> chasse(boolean active, int pause) {
        int m = mask(NEUTRE, AGRESSIF, TRES_AGRESSIF);
        return List.of(new Setting(new Mobs.Stat(CHASSE, "Chasse les animaux", "", 0, 1, active ? 1 : 0, 1), m),
                new Setting(new Mobs.Stat(CHASSE_PAUSE, "Pause après une prise", "s", 0, 600, pause, 1), m));
    }

    private static final int ALL = (1 << values().length) - 1;

    /**
     * Réglages de comportement d'un monstre, avec ses valeurs de base.
     * {@code vue}, {@code ouie}… sont en blocs.
     */
    public static List<Setting> settings(Comportement base, int vue, int ouie, int peur, int approche, int cachette, int abandon) {
        List<Setting> list = new ArrayList<>();
        list.add(new Setting(new Mobs.Stat(KEY, "Comportement", "", 0, values().length - 1, base.ordinal(), 1), 0));
        list.add(new Setting(new Mobs.Stat(DEAF, "Sourd", "", 0, 1, 0, 1), 0));
        list.add(new Setting(new Mobs.Stat(BLIND, "Aveugle", "", 0, 1, 0, 1), 0));
        list.add(new Setting(new Mobs.Stat("vue", "Portée de la vue", "blocs", 1, 64, vue, 1), ALL));
        list.add(new Setting(new Mobs.Stat("ouie", "Portée de l'ouïe", "blocs", 1, 64, ouie, 1), ALL));
        list.add(new Setting(new Mobs.Stat("peur", "Distance de fuite", "blocs", 1, 24, peur, 1), mask(FUYANT, CURIEUX)));
        list.add(new Setting(new Mobs.Stat("cachette", "Va se cacher à", "blocs", 4, 32, cachette, 1), mask(FUYANT)));
        list.add(new Setting(new Mobs.Stat("approche", "Garde ses distances à", "blocs", 2, 24, approche, 1), mask(CURIEUX)));
        list.add(new Setting(new Mobs.Stat("abandon", "Abandonne à", "blocs", 8, 128, abandon, 1), mask(NEUTRE, AGRESSIF, TRES_AGRESSIF)));
        list.add(new Setting(new Mobs.Stat("memoire", "Cherche encore pendant", "s", 1, 60, 6, 1), mask(NEUTRE, AGRESSIF)));
        list.add(new Setting(new Mobs.Stat("rage", "Vitesse en chasse", "%", 0, 100, 25, 1), mask(TRES_AGRESSIF)));
        list.add(new Setting(new Mobs.Stat("meute", "Appelle les siens à", "blocs", 0, 32, 16, 1), mask(TRES_AGRESSIF)));
        return List.copyOf(list);
    }
}
