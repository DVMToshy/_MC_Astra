package fr.pandoramc.staff;

import java.util.Locale;

/** Grades du staff. Le titre du menu F6 (page Admin) dépend du grade du joueur. */
public enum Grade {
    AUCUN("Aucun"),
    BUILDER("Builder"),
    ANIMATEUR("Animateur"),
    MODERATEUR("Modérateur"),
    ADMINISTRATEUR("Administrateur");

    public final String label;

    Grade(String label) {
        this.label = label;
    }

    /** Nom utilisé dans les commandes et la sauvegarde : « moderateur », « builder »… */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Grade byId(String id) {
        for (Grade grade : values()) if (grade.id().equals(id)) return grade;
        return AUCUN;
    }
}
