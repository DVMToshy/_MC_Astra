package fr.pandoramc.station.client;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Menu admin (touche F6, réservé aux OP). Pour l'instant : le créateur de personnage,
 * qui fabrique un skin et peut l'appliquer au PNJ qu'on visait en appuyant sur F6.
 */
public class AdminScreen extends Screen {
    private static final int W = 240;
    private static final int H = 132;

    private final int targetId;
    private final String targetName;
    private final long openedAt = Util.getMillis();
    private int x0;
    private int y0;

    /** {@code targetId} &lt; 0 : aucun PNJ visé. */
    public AdminScreen(int targetId, String targetName) {
        super(Component.literal("Menu admin"));
        this.targetId = targetId;
        this.targetName = targetName;
    }

    @Override
    protected void init() {
        x0 = (width - W) / 2;
        y0 = (height - H) / 2;
        addRenderableWidget(new Ui.FlatButton(x0 + 12, y0 + 30, W - 24, 18, Component.literal("Créateur de personnage"),
                b -> minecraft.setScreen(new CharacterCreatorScreen(this,
                        CharacterCreatorScreen.Target.entity(targetId, targetName)))));
        addRenderableWidget(new Ui.FlatButton(x0 + W - 72, y0 + H - 24, 60, 14, Component.literal("Fermer"),
                b -> onClose()));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Ui.panel(g, x0, y0, W, H);
        g.drawString(font, title, x0 + 12, y0 + 9, Ui.TEXT, false);
        Ui.accent(g, x0 + 12, y0 + 19, font.width(title), openedAt);
        g.drawString(font, "F6", x0 + W - 12 - font.width("F6"), y0 + 9, Ui.MUTED, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        String target = targetId >= 0 ? "PNJ visé : " + targetName : "Aucun PNJ visé";
        g.drawString(font, font.plainSubstrByWidth(target, W - 24), x0 + 12, y0 + 56, targetId >= 0 ? Ui.TEXT : Ui.MUTED, false);
        if (targetId < 0) {
            g.drawString(font, "Regarde un PNJ avant d'appuyer sur F6", x0 + 12, y0 + 68, Ui.MUTED, false);
            g.drawString(font, "pour lui appliquer le skin créé.", x0 + 12, y0 + 78, Ui.MUTED, false);
        }
        g.drawString(font, "Bientôt : création de personnage", x0 + 12, y0 + H - 34, Ui.MUTED, false);
        g.drawString(font, "à la première connexion.", x0 + 12, y0 + H - 24, Ui.MUTED, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
