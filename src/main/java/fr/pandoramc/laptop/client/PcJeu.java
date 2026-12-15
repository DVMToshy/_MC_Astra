package fr.pandoramc.laptop.client;

import net.minecraft.client.gui.GuiGraphics;

/** Un mini-jeu dans une fenêtre du PC (Empilo, Plume). */
interface PcJeu {
    void render(GuiGraphics g, int x, int y, int w, int h, long now);

    /** Touche appuyée pendant que la fenêtre du jeu est ouverte ; true si le jeu l'utilise. */
    boolean key(int keyCode);

    /** Clic dans la fenêtre ; true si le jeu l'a pris (sinon le clic suit son cours normal). */
    boolean press(double mx, double my, LaptopScreen.Hit h);

    static PcJeu create(LaptopScreen s, String kind) {
        return switch (kind) {
            case "empilo" -> new EmpiloApp(s);
            case "plume" -> new PlumeApp(s);
            default -> null;
        };
    }
}
