package fr.pandoramc.document.client;

import java.util.List;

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
    private static final int PW = 190, PH = 250;
    private static final int PAPER = 0xFFF1EDE2, PAPER_EDGE = 0xFFD9D3C3, INK = 0xFF26231F, MUTED = 0xFF6B655B, FAINT = 0x22000000;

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
        // Feuille, ombre, bords un peu jaunis.
        g.fill(3, 4, PW + 3, PH + 4, 0x55000000);
        g.fill(0, 0, PW, PH, PAPER_EDGE);
        g.fill(1, 1, PW - 1, PH - 1, PAPER);
        // Traces de l'imprimante : fines bandes plus pâles, quelques points d'encre.
        long seed = doc.title().hashCode() * 31L + doc.body().hashCode();
        for (int y = 6; y < PH - 4; y += 7 + (int) Math.floorMod(seed >> (y % 13), 9)) g.fill(2, y, PW - 2, y + 1, 0x09000000);
        for (int k = 0; k < 26; k++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            int px = 4 + (int) Math.floorMod(seed >> 17, PW - 8), py = 4 + (int) Math.floorMod(seed >> 37, PH - 8);
            g.fill(px, py, px + 1, py + 1, FAINT);
        }

        int x = 14, w = PW - 28, y = 12;
        // En-tête : faction.
        if (!doc.faction().isEmpty()) {
            String head = doc.emblem() + "  " + doc.faction().toUpperCase();
            text(g, head, x, y, 0xFF000000 | doc.color(), 0.75F);
            y += 9;
        }
        g.fill(x, y, x + w, y + 1, INK);
        y += 6;
        String kind = doc.quest() ? "AVIS DE QUÊTE" : "ANNONCE";
        text(g, kind, x + (w - (int) (font.width(kind) * 1.1F)) / 2, y, INK, 1.1F);
        y += 14;
        // Titre (deux lignes au plus).
        List<FormattedCharSequence> title = font.split(Component.literal(doc.title()), (int) (w / 1.15F));
        for (int k = 0; k < Math.min(2, title.size()); k++) {
            int tw = (int) (font.width(title.get(k)) * 1.15F);
            g.pose().pushPose();
            g.pose().translate(x + (w - tw) / 2F, y, 0);
            g.pose().scale(1.15F, 1.15F, 1);
            g.drawString(font, title.get(k), 0, 0, INK, false);
            g.pose().popPose();
            y += 12;
        }
        y += 2;
        dashed(g, x, y, w);
        y += 7;
        // Texte.
        int bottom = PH - 44;
        for (FormattedCharSequence line : font.split(Component.literal(doc.body()), (int) (w / 0.8F))) {
            if (y > bottom - 8) break;
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().scale(0.8F, 0.8F, 1);
            g.drawString(font, line, 0, 0, INK, false);
            g.pose().popPose();
            y += 8;
        }
        // Récompense / contact, lieu.
        int fy = PH - 40;
        dashed(g, x, fy - 4, w);
        if (!doc.reward().isEmpty()) {
            text(g, (doc.quest() ? "Récompense : " : "Contact : ") + doc.reward(), x, fy, INK, 0.75F);
            fy += 9;
        }
        if (!doc.place().isEmpty()) {
            text(g, "Lieu : " + doc.place(), x, fy, INK, 0.75F);
        }
        if (!doc.author().isEmpty()) {
            String by = "Rédigé par " + doc.author();
            text(g, by, x + w - (int) (font.width(by) * 0.65F), PH - 12, MUTED, 0.65F);
        }
        g.pose().popPose();
    }

    private void text(GuiGraphics g, String s, int x, int y, int color, float scale) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, s, 0, 0, color, false);
        g.pose().popPose();
    }

    private static void dashed(GuiGraphics g, int x, int y, int w) {
        for (int k = 0; k < w; k += 4) g.fill(x + k, y, x + Math.min(w, k + 2), y + 1, 0x88000000);
    }
}
