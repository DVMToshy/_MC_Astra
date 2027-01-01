package fr.pandoramc.atelier.client;

import net.minecraft.client.gui.GuiGraphics;

/** Une étape du travail sur un {@link Chantier} : ses règles, et ce qu'elle ajoute à la scène en 3D. Les gestes communs sont dans {@link Gestes}. */
abstract class Tache {
    final Chantier e;
    /** Le bouton de la souris est tenu. */
    boolean tient;

    Tache(Chantier e) {
        this.e = e;
    }

    abstract String consigne();

    /** Le lieu où se fait cette étape : le nom de son décor. */
    String decor() {
        if (e.dossier == fr.pandoramc.atelier.Atelier.Dossier.DEMONTAGE) return e.dossier.id() + "_" + e.niveau;
        return e.dossier == fr.pandoramc.atelier.Atelier.Dossier.FORGE ? "mecanicien" : e.dossier.id();
    }

    /** La souris vise toujours le point {@code e.x}, {@code e.z} à cette hauteur au-dessus de l'établi. */
    float hauteur() {
        return 0;
    }

    /** Ce que regarde la caméra : x, y, z, puis la distance (1 : tout l'établi) ; plus près quand la pièce est petite. */
    float[] vue() {
        return new float[] {0, 0, 0, e.pres()};
    }

    void presser() {
        tient = true;
    }

    void relacher() {
        tient = false;
    }

    /** Les règles, seulement quand le joueur peut agir. */
    void avancer(float dt) {
    }

    /** Ce qui bouge tout seul, même pendant les pauses. */
    void animer(float dt) {
    }

    /** Un geste réussi, il en reste dans cette étape. */
    void suivant() {
    }

    /** L'étape est réussie : la pièce garde ce qui a été fait. */
    void finir() {
    }

    abstract void scene(Scene3D s, float t);

    void reperes(GuiGraphics g, float t) {
    }

    final void rate(String pourquoi) {
        tient = false;
        e.f.rate(pourquoi);
    }
}
