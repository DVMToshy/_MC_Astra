package fr.pandoramc.atelier.client;

import net.minecraft.client.gui.GuiGraphics;

/** Une étape du travail à une table : ses règles et son dessin. Voir {@link Mecaniques} pour les gestes communs à plusieurs tables. */
abstract class Jeu {
    final Etabli e;
    /** Le bouton de la souris est tenu. */
    boolean tient;

    Jeu(Etabli e) {
        this.e = e;
    }

    abstract String consigne();

    void presser(float x, float y) {
        tient = true;
    }

    void relacher() {
        tient = false;
    }

    /** Les règles, seulement quand le joueur peut agir. */
    void avancer(float dt, float mx, float my) {
    }

    /** Ce qui bouge tout seul, même pendant les pauses. */
    void animer(float dt) {
    }

    /** Un geste réussi, il en reste dans cette étape. */
    void suivant() {
    }

    /** Le décor, la pièce et l'outil. */
    abstract void dessiner(GuiGraphics g, double t);

    void reperes(GuiGraphics g, double t) {
    }

    final void rate(String pourquoi) {
        tient = false;
        e.f.rate(pourquoi);
    }
}
