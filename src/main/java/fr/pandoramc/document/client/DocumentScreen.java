package fr.pandoramc.document.client;

import fr.pandoramc.document.Documents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/** Lecture d'un document imprimé : une feuille de papier tapée à la vieille imprimante. */
public class DocumentScreen extends Screen {
    /** Taille de la feuille (unités avant zoom). */
    private static final int PW = DocumentDessin.PW, PH = DocumentDessin.PH;

    private final Documents.Doc doc;
    private float zoom = 1;

    private DocumentScreen(Documents.Doc doc) {
        super(Component.literal(doc.title()));
        this.doc = doc;
    }

    /** Écran de lecture du document, ou null si l'item n'en porte pas. */
    public static Screen viewer(ItemStack stack) {
        Documents.Doc d = stack.get(Documents.DOC.get());
        return d == null ? null : new DocumentScreen(d);
    }

    /** Place de la feuille à l'écran : x, y, largeur, hauteur. */
    public int[] paperRect() {
        return new int[] {(int) ((width - PW * zoom) / 2F), (int) ((height - PH * zoom) / 2F), (int) (PW * zoom), (int) (PH * zoom)};
    }

    public static void open(ItemStack stack) {
        Documents.Doc d = stack.get(Documents.DOC.get());
        if (d != null) Minecraft.getInstance().setScreen(new DocumentScreen(d));
    }

    @Override
    protected void init() {
        zoom = Math.max(0.6F, Math.min(2.2F, Math.min((width - 20) / (float) PW, (height - 20) / (float) PH)));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.pose().pushPose();
        g.pose().translate((width - PW * zoom) / 2F, (height - PH * zoom) / 2F, 0);
        g.pose().scale(zoom, zoom, 1);
        g.fill(3, 4, PW + 3, PH + 4, 0x55000000);
        DocumentDessin.layout(doc, font, new DocumentDessin.Painter() {
            @Override
            public void fill(int x0, int y0, int x1, int y1, int argb) {
                g.fill(x0, y0, x1, y1, argb);
            }

            @Override
            public void text(FormattedCharSequence s, float x, float y, int color, float scale) {
                g.pose().pushPose();
                g.pose().translate(x, y, 0);
                g.pose().scale(scale, scale, 1);
                g.drawString(font, s, 0, 0, color, false);
                g.pose().popPose();
            }
        });
        g.pose().popPose();
    }
}
