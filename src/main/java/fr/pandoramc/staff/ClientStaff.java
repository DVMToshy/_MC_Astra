package fr.pandoramc.staff;

/** Côté client : grade reçu du serveur et mode staff (pas encore d'effet en jeu). */
public final class ClientStaff {
    public static Grade grade = Grade.AUCUN;
    public static boolean staffMode = false;

    private ClientStaff() {}
}
