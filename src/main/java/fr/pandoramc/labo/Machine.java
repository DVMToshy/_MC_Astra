package fr.pandoramc.labo;

import org.jetbrains.annotations.Nullable;

/** Les machines du labo ({@code "labo"} dans content/blocks/&lt;id&gt;.json). TABLE : l'ensachage, sur la table de semis ({@code "ensachage": true}). */
public enum Machine {
    SECHOIR("Séchoir"), BROYEUR("Broyeur"), CUVE("Cuve de mélange"), PRESSE("Presse à pastilles"), ALAMBIC("Alambic"), TABLE("Ensachage");

    public final String nom;

    Machine(String nom) {
        this.nom = nom;
    }

    @Nullable
    public static Machine parId(String id) {
        for (Machine m : values()) if (m.name().equalsIgnoreCase(id)) return m;
        return null;
    }

    /** Machine qui a besoin du générateur. */
    public boolean courant() {
        return this == CUVE || this == ALAMBIC;
    }
}
