package fr.pandoramc.atelier.client;

import java.util.Random;

import fr.pandoramc.armes.Composants.Recette;
import fr.pandoramc.atelier.Atelier.Dossier;
import net.minecraft.client.gui.GuiGraphics;

/** Le mini-jeu d'une table, joué par étapes ({@link Metier}). Coordonnées sur le plan 448×252 de l'écran. */
abstract class Geste {
    static final int VERT = 0xFF8EE070, OMBRE = 0xB4100C08, CRAIE = 0xFFF4EAD0;

    final Fabrication f;
    final float cx, cy;
    final Random hasard = new Random();

    Geste(Fabrication f) {
        this(f, f.cx, f.cy);
    }

    Geste(Fabrication f, float cx, float cy) {
        this.f = f;
        this.cx = cx;
        this.cy = cy;
    }

    static Geste pour(Dossier d, Recette r, Fabrication f) {
        return new Chantier(f, d, r);
    }

    abstract String consigne();

    /** Clic, ou barre d'espace ({@code x} et {@code y} valent alors NaN). */
    abstract void presser(float x, float y);

    void relacher() {
    }

    abstract void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now);

    /** Secondes depuis la dernière image, sans saut après un ralentissement. */
    private long avant;

    final float pas(long now) {
        float dt = avant == 0 ? 0 : Math.min(0.1F, (now - avant) / 1000F);
        avant = now;
        return dt;
    }
}
