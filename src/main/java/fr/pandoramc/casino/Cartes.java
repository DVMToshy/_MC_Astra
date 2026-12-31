package fr.pandoramc.casino;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Cartes 0 à 51 : rang (0 = as, 12 = roi) + 13 × couleur (pique, cœur, carreau, trèfle). -1 = face cachée. */
public final class Cartes {
    private static final String[] MAINS = {"une carte haute", "une paire", "deux paires", "un brelan", "une suite", "une couleur", "un full", "un carré", "une quinte flush"};

    private Cartes() {}

    public static int rang(int c) {
        return c % 13;
    }

    static List<Integer> paquets(int n) {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < n * 52; i++) l.add(i % 52);
        Collections.shuffle(l, new Random(new java.security.SecureRandom().nextLong()));
        return l;
    }

    // ---- blackjack ----

    /** Total de la main, l'as comptant 11 tant que cela ne dépasse pas 21. */
    public static int total(List<Integer> main) {
        int t = 0;
        boolean as = false;
        for (int c : main) {
            if (c < 0) continue;
            t += Math.min(10, rang(c) + 1);
            as |= rang(c) == 0;
        }
        return as && t <= 11 ? t + 10 : t;
    }

    public static boolean souple(List<Integer> main) {
        int t = 0;
        for (int c : main) if (c >= 0) t += Math.min(10, rang(c) + 1);
        return total(main) != t;
    }

    // ---- baccara ----

    static int points(int... main) {
        int t = 0;
        for (int c : main) if (c >= 0) t += rang(c) >= 9 ? 0 : rang(c) + 1;
        return t % 10;
    }

    // ---- poker ----

    /** Valeur de la meilleure main de cinq cartes : plus grand = plus fort. */
    public static int valeur(List<Integer> cartes) {
        int n = cartes.size(), mieux = 0;
        if (n < 5) return petite(cartes);
        for (int m = 0; m < 1 << n; m++) {
            if (Integer.bitCount(m) != 5) continue;
            int[] c = new int[5];
            for (int i = 0, k = 0; i < n; i++) if ((m >> i & 1) != 0) c[k++] = cartes.get(i);
            mieux = Math.max(mieux, cinq(c));
        }
        return mieux;
    }

    public static String nomMain(int valeur) {
        return MAINS[valeur >> 20];
    }

    /** Avant le flop : seulement la paire ou la carte haute. */
    private static int petite(List<Integer> c) {
        boolean paire = c.size() == 2 && rang(c.get(0)) == rang(c.get(1));
        return paire ? 1 << 20 : 0;
    }

    private static int cinq(int[] c) {
        int[] n = new int[13];
        boolean couleur = true;
        for (int k : c) {
            n[(rang(k) + 12) % 13]++;   // 0 = deux … 12 = as
            couleur &= k / 13 == c[0] / 13;
        }
        // rangs, les plus nombreux puis les plus hauts d'abord
        int force = 0, sortes = 0, max = 0;
        for (int fois = 4; fois > 0; fois--) for (int r = 12; r >= 0; r--) {
            if (n[r] != fois) continue;
            for (int i = 0; i < fois; i++) force = force << 4 | r;
            sortes++;
            max = Math.max(max, fois);
        }
        int suite = -1;
        if (sortes == 5) {
            int haut = force >> 16, bas = force & 15;
            if (haut - bas == 4) suite = haut;
            else if (haut == 12 && (force >> 12 & 15) == 3) suite = 3;   // as, 2, 3, 4, 5
        }
        int genre = suite >= 0 && couleur ? 8 : max == 4 ? 7 : max == 3 && sortes == 2 ? 6 : couleur ? 5 : suite >= 0 ? 4 : max == 3 ? 3 : 5 - sortes;
        return genre << 20 | (suite >= 0 ? suite : force);
    }
}
