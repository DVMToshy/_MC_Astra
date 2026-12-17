package fr.pandoramc.carnet.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.carnet.RecipeBookItem;
import fr.pandoramc.carnet.Carnet;
import fr.pandoramc.carnet.Recipes;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;

/**
 * Le carnet de recettes ouvert (style « abîmé » choisi sur la maquette) : couverture en cuir, deux pages
 * déchirées et tachées (taches différentes à chaque double page), sommaire à gauche et recette à droite.
 * Les recettes trouvées sur une page sont « collées » dans le carnet.
 * Sert aussi à lire une page de recette seule (clic droit sur la page) : on voit la page telle qu'elle sera collée.
 */
public class CarnetScreen extends Screen {
    private static final int INK = 0xFF3A2D1B, MUTED = 0xFF64563C, ACC = 0xFF5A2E18, PENCIL = 0xFF4D4842, RED = 0xFF8E2414,
            GREEN = 0xFF3F5A2A, LINE = 0x40463720;
    /** Taille du carnet ouvert (unités de l'écran, avant zoom). */
    private static final int BW = 360, BH = 227;
    /** Pages : gauche, droite (même hauteur). */
    private static final int LX = 5, RX = 180, PY = 5, PW = 175, PH = 217;
    private static final int ROWS = 10, ROW_H = 15;

    private static final ResourceLocation COVER = tex("couverture"), PAGE_G = tex("page_g"), PAGE_D = tex("page_d"),
            COLLE = tex("colle"), COLLE_SALE = tex("colle_sale");
    private static final ResourceLocation F_TEXT = font("carnet"), F_TITLE = font("carnet_titre"), F_BIG = font("carnet_grand"),
            F_PENCIL = font("crayon"), F_PENCIL_BIG = font("crayon_grand");

    private record Hit(float x, float y, float w, float h, Runnable action) {}

    private final ItemStack book;
    /** Page de recette lue seule (clic droit sur la page) ; null = le carnet. */
    private final Recipes.Recipe pageOnly;
    /** Taille de la page collée. */
    private static final int GW = 165, GH = 190;
    private final List<Recipes.Recipe> known = new ArrayList<>();
    /** Recettes du sommaire : seulement celles connues (le joueur ne doit pas savoir combien il en reste à trouver). */
    private final List<Recipes.Recipe> entries = new ArrayList<>();
    private final List<String> learned = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    /** -1 = première double page (titre + sommaire) ; sinon l'entrée du sommaire montrée à droite. */
    private int sel = -1;
    private float zoom = 1, ox, oy;

    public CarnetScreen(ItemStack book) {
        super(Component.literal("Carnet de recettes"));
        this.book = book;
        this.pageOnly = null;
        reload();
    }

    private CarnetScreen(Recipes.Recipe page) {
        super(Component.literal("Page de recette"));
        this.book = ItemStack.EMPTY;
        this.pageOnly = page;
    }

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/carnet/" + name + ".png");
    }

    private static ResourceLocation font(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, name);
    }

    public static void open(ItemStack book) {
        Minecraft.getInstance().setScreen(new CarnetScreen(book));
    }

    /** Lit une page de recette seule (la même image que celle collée dans le carnet). */
    public static void openPage(Recipes.Recipe recipe) {
        Minecraft.getInstance().setScreen(new CarnetScreen(recipe));
    }

    /** Le carnet tenu en main, à jour (le serveur y écrit le propriétaire juste après l'ouverture). */
    private ItemStack liveBook() {
        if (minecraft != null && minecraft.player != null) {
            for (InteractionHand hand : InteractionHand.values()) {
                ItemStack s = minecraft.player.getItemInHand(hand);
                if (s.getItem() instanceof RecipeBookItem) return s;
            }
        }
        return book;
    }

    private void reload() {
        if (pageOnly != null) return;
        known.clear();
        known.addAll(RecipeBookItem.known(book));
        learned.clear();
        learned.addAll(RecipeBookItem.learned(book));
        entries.clear();
        entries.addAll(known);
        if (sel >= entries.size()) sel = entries.size() - 1;
    }

    @Override
    protected void init() {
        int bw = pageOnly != null ? GW + 24 : BW, bh = pageOnly != null ? GH + 16 : BH;
        zoom = Math.max(0.5F, Math.min(pageOnly != null ? 2.2F : 1.6F, Math.min((width - 16) / (float) bw, (height - 16) / (float) bh)));
        ox = (width - bw * zoom) / 2;
        oy = (height - bh * zoom) / 2;
        for (ResourceLocation t : List.of(COVER, PAGE_G, PAGE_D, COLLE, COLLE_SALE)) smooth(t);
        for (int i = 1; i <= 12; i++) smooth(tex("sale_" + i));
        Recipes.listener = () -> {
            if (minecraft != null && minecraft.screen == this) reload();
        };
    }

    private void smooth(ResourceLocation texture) {
        Minecraft.getInstance().getTextureManager().getTexture(texture).setFilter(true, false);
    }

    @Override
    public void removed() {
        Recipes.listener = () -> {};
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        hits.clear();
        float mx = (mouseX - ox) / zoom, my = (mouseY - oy) / zoom;
        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale(zoom, zoom, 1);
        if (pageOnly != null) {
            // Page seule, un peu de travers, comme posée sur la table
            for (int i = 1; i <= 5; i++) g.fill(12 - i, 8 - i + 4, 12 + GW + i, 8 + GH + i + 4, (0x10 << 24));
            gluedPage(g, pageOnly, 12, 8, "Page de recette");
            g.pose().pushPose();
            g.pose().translate(0, 0, 400);
            button(g, 'x', GW + 2, 2, mx, my, this::onClose);
            g.pose().popPose();
            g.pose().popPose();
            return;
        }
        // Ombre, couverture, pages
        for (int i = 1; i <= 6; i++) g.fill(-i + 4, -i + 10, BW + i - 4, BH + i + 4, (0x0E << 24));
        blit(g, COVER, 0, 0, BW, BH, 1080, 680);
        blit(g, PAGE_G, LX, PY, PW, PH, 702, 870);
        blit(g, PAGE_D, RX, PY, PW, PH, 702, 870);

        int spread = sel + 1;
        Recipes.Recipe shown = sel >= 0 ? entries.get(sel) : null;
        // Page collée seulement pour une recette trouvée sur une page ; une recette cachée est écrite à la main.
        boolean glued = shown != null && learned.contains(shown.id()) && shown.learn().equals("page");
        if (sel < 0) {
            titlePage(g);
            sommaire(g, RX + 12, 0, mx, my);
        } else {
            sommaire(g, LX + 13, sel / ROWS, mx, my);
            if (shown == null) blankPage(g);
            else if (glued) gluedPage(g, shown, RX + 5, PY + 6, "Recette n° " + (sel + 1));
            else detail(g, shown, RX + 12, PY + 10, 150, PY + PH - 18, true, "Recette n° " + (sel + 1));
        }

        // Taches (au-dessus du texte), ombre de la reliure, numéros de page
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        int pair = spread % 6;
        blit(g, tex("sale_" + (pair * 2 + 1)), LX, PY, PW, PH, 702, 870);
        blit(g, tex("sale_" + (pair * 2 + 2)), RX, PY, PW, PH, 702, 870);
        for (int i = 0; i < 26; i++) {
            float t = 1 - Math.abs(i - 13) / 13F;
            int a = (int) (t * t * 150);
            g.fill(167 + i, PY, 168 + i, PY + PH, (a << 24) | 0x1A1206);
        }
        String ln = sel < 0 ? "i" : String.valueOf(sel / ROWS + 1), rn = String.valueOf(sel + 2);
        centered(g, "— " + ln + " —", F_TEXT, LX + PW / 2F, PY + PH - 14, MUTED);
        centered(g, "— " + rn + " —", F_TEXT, RX + PW / 2F, PY + PH - 14, MUTED);
        if (glued) {
            // Ruban adhésif par-dessus la page collée
            tape(g, RX + 50, PY + 2, 38, -5);
            tape(g, RX + 118, PY + 192, 34, 8);
        }
        g.pose().popPose();

        // Boutons
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        button(g, 'x', BW - 24, 5, mx, my, this::onClose);
        if (sel >= 0) button(g, 'l', 5, BH - 16, mx, my, () -> go(sel - 1));
        if (sel + 1 < entries.size()) button(g, 'r', BW - 20, BH - 16, mx, my, () -> go(sel + 1));
        g.pose().popPose();

        g.pose().popPose();
    }

    private void go(int to) {
        int next = Math.max(-1, Math.min(entries.size() - 1, to));
        if (next == sel) return;
        sel = next;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F));
    }

    // ---- pages ----

    private void titlePage(GuiGraphics g) {
        float cx = LX + PW / 2F;
        int y = PY + 18;
        centered(g, "C A R N E T   D E", F_TEXT, cx, y, MUTED);
        centered(g, "Recettes", F_BIG, cx, y + 11, INK);
        g.fill((int) cx - 34, y + 36, (int) cx + 34, y + 37, 0x80463720);
        centered(g, "Ce carnet appartient à :", F_TEXT, cx, y + 44, INK);
        // Nom du personnage à qui est le carnet (écrit la première fois qu'on l'ouvre).
        Carnet.Owner owner = liveBook().get(Carnet.BOOK_OWNER.get());
        String who = owner == null ? "" : owner.name();
        ResourceLocation wf = width(who, F_PENCIL_BIG) <= PW - 30 ? F_PENCIL_BIG : F_PENCIL;
        int half = Math.max(26, width(who, wf) / 2 + 6);
        g.pose().pushPose();
        g.pose().translate(cx, y + 58, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(-2));
        centered(g, who, wf, 0, wf == F_PENCIL_BIG ? 0 : 4, PENCIL);
        g.fill(-half, 15, half, 16, 0x66463720);
        g.pose().popPose();
        int py = y + 82;
        py = paragraph(g, "Tu peux cuisiner n'importe quel plat. Ce carnet t'aide à t'en souvenir… et garde quelques astuces.", LX + 16, py, PW - 32, INK, true);
        paragraph(g, "Trouve des pages de recette en fouillant, puis colle-les dans ce carnet.", LX + 16, py + 5, PW - 32, INK, true);
        // Une page de recette dessinée en bas, avec une note au crayon
        g.pose().pushPose();
        g.pose().translate(LX + 40, PY + 172, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(-8));
        item(g, Recipes.stack("pandoramc:page_de_recette"), 0, 0, 30);
        g.pose().popPose();
        pencil(g, "une page\ncomme ça !", LX + 80, PY + 178, -6, PENCIL, F_PENCIL);
    }

    /** Sommaire : 10 lignes par page, celle de la recette montrée est surlignée. */
    private void sommaire(GuiGraphics g, int x, int chunk, float mx, float my) {
        int w = 150, y = PY + 10;
        int count = known.size(), total = entries.size();
        text(g, "Sommaire", F_TITLE, x, y, INK);
        // Juste les chiffres, à côté du titre ; on ne compte que les recettes du carnet (rien sur celles à trouver).
        String c = count + " / " + count;
        text(g, c, F_TEXT, x + width("Sommaire", F_TITLE) + 7, y + 3, MUTED);
        g.fill(x, y + 15, x + w, y + 16, 0x66463720);
        y += 20;
        if (entries.isEmpty()) {
            paragraph(g, "Aucune recette pour l'instant.", x + 4, y + 6, w - 8, PENCIL, false);
            for (int i = 0; i < ROWS; i++) g.fill(x, y + (i + 1) * ROW_H - 1, x + w, y + (i + 1) * ROW_H, LINE);
            return;
        }
        for (int i = 0; i < ROWS; i++) {
            int idx = chunk * ROWS + i, ry = y + i * ROW_H;
            g.fill(x, ry + ROW_H - 1, x + w, ry + ROW_H, LINE);
            if (idx >= total) continue;
            Recipes.Recipe r = entries.get(idx);
            boolean on = idx == sel, hover = in(mx, my, x, ry, w, ROW_H);
            if (on || hover) g.fill(x, ry, x + w, ry + ROW_H - 1, on ? 0x29503719 : 0x14503719);
            if (r == null) {
                for (int dx = 16; dx < w - 46; dx += 4) g.fill(x + dx, ry + 10, x + dx + 2, ry + 11, 0x4D463720);
                text(g, "page vierge", F_TEXT, x + w - 4 - width("page vierge", F_TEXT), ry + 4, MUTED);
            } else {
                item(g, Recipes.stack(r.result()), x + 2, ry + 1, 12);
                String m = Recipes.methodName(r.method());
                int mw = width(m, F_TEXT);
                boolean secret = r.learn().equals("cache");
                String nm = fit(Recipes.displayName(r), F_TEXT, w - mw - 26 - (secret ? 10 : 0));
                text(g, nm, F_TEXT, x + 18, ry + 4, INK);
                // Recette cachée trouvée soi-même : une petite étoile au crayon.
                if (secret) text(g, "✦", F_TEXT, x + 18 + width(nm, F_TEXT) + 3, ry + 4, PENCIL);
                text(g, m, F_TEXT, x + w - 4 - mw, ry + 4, MUTED);
            }
            int target = idx;
            hits.add(new Hit(x, ry, w, ROW_H, () -> go(target)));
        }
    }

    /** Une page encore vierge (recette pas encore trouvée). */
    private void blankPage(GuiGraphics g) {
        int x = RX + 12, w = 150;
        text(g, "Recette n° " + (sel + 1), F_TEXT, x, PY + 10, MUTED);
        float cx = x + w / 2F;
        int by = PY + 28;
        for (int i = 0; i < 40; i += 4) {
            g.fill((int) cx - 20 + i, by, (int) cx - 18 + i, by + 1, 0x59463720);
            g.fill((int) cx - 20 + i, by + 39, (int) cx - 18 + i, by + 40, 0x59463720);
            g.fill((int) cx - 20, by + i, (int) cx - 19, by + i + 2, 0x59463720);
            g.fill((int) cx + 19, by + i, (int) cx + 20, by + i + 2, 0x59463720);
        }
        centered(g, "?", F_BIG, cx, by + 10, 0x66463720);
        centered(g, "Page vierge", F_TITLE, cx, by + 48, INK);
        centered(g, "Tu n'as pas encore trouvé", F_TEXT, cx, by + 64, INK);
        centered(g, "cette recette.", F_TEXT, cx, by + 73, INK);
        for (int i = 0; i < 5; i++) g.fill(x + 14, by + 92 + i * 9, x + w - 14, by + 93 + i * 9, 0x38463720);
        pencil(g, "Fouille les cuisines, les frigos,\nles sacs… et trouve la page.", x + 4, PY + 160, -3, PENCIL, F_PENCIL);
    }

    /** Recette trouvée sur une page : la page est collée dans le carnet, un peu de travers. */
    private void gluedPage(GuiGraphics g, Recipes.Recipe r, int px, int py, String header) {
        int pw = GW, ph = GH;
        g.pose().pushPose();
        g.pose().translate(px + pw / 2F, py + ph / 2F, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(-1.2F));
        g.pose().translate(-pw / 2F, -ph / 2F, 0);
        g.fill(2, 3, pw + 2, ph + 3, 0x33000000);
        blit(g, COLLE, 0, 0, pw, ph, 627, 643);
        detail(g, r, 11, 8, pw - 20, ph - 6, false, header);
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        blit(g, COLLE_SALE, 0, 0, pw, ph, 627, 643);
        g.pose().popPose();
        g.pose().popPose();
    }

    /** Fiche d'une recette : nom, méthode, ingrédients dans l'ordre (✓ si on les a sur soi), ustensile, préparation, astuces. */
    private void detail(GuiGraphics g, Recipes.Recipe r, int x, int y, int w, int bottom, boolean note, String header) {
        text(g, header, F_TEXT, x, y, MUTED);
        if (r.learn().equals("cache")) {
            // Recette cachée : on l'a trouvée soi-même (mot au crayon du propriétaire).
            text(g, "✦", F_TEXT, x + width(header, F_TEXT) + 6, y, PENCIL);
            pencil(g, "trouvée moi-même !", x + width(header, F_TEXT) + 16, y - 1, -2, PENCIL, F_PENCIL);
        }
        y += 11;
        // Plat + nom + méthode / temps / quantité
        g.fill(x, y, x + 30, y + 30, 0x2EFFF5D7);
        item(g, Recipes.stack(r.result()), x + 3, y + 3, 24);
        List<FormattedCharSequence> name = font.split(styled(Recipes.displayName(r), F_TITLE), w - 36);
        int ny = y + (name.size() > 1 ? -1 : 2);
        for (int i = 0; i < Math.min(2, name.size()); i++) g.drawString(font, name.get(i), x + 36, ny + i * 12, INK, false);
        int cy = ny + Math.min(2, name.size()) * 12 + 1, cx = x + 36;
        List<String> chips = new ArrayList<>();
        chips.add(Recipes.methodName(r.method()));
        if (!r.method().equals("main") && !r.method().equals("planche") && r.seconds() > 0) chips.add(r.seconds() + " s");
        chips.add(r.method().equals("marmite") ? r.count() + (r.count() > 1 ? " bols" : " bol") : "Donne ×" + r.count());
        for (String c : chips) {
            int cw = width(c, F_TEXT) + 6;
            if (cx + cw > x + w) break;
            outline(g, cx, cy, cw, 11, 0x59463720);
            text(g, c, F_TEXT, cx + 3, cy + 2, INK);
            cx += cw + 3;
        }
        y = Math.max(y + 34, cy + 14);

        // Ingrédients, dans l'ordre
        text(g, "Ingrédients", F_TITLE, x, y, ACC);
        text(g, "dans l'ordre", F_TEXT, x + width("Ingrédients", F_TITLE) + 4, y + 3, MUTED);
        y += 14;
        List<Recipes.Ing> ings = r.ingredients();
        if (ings.isEmpty()) {
            text(g, "Aucun ingrédient noté.", F_TEXT, x + 2, y + 2, MUTED);
            y += 13;
        }
        boolean two = ings.size() > 3;
        int colW = two ? (w - 6) / 2 : w;
        Inventory inv = minecraft.player == null ? null : minecraft.player.getInventory();
        for (int i = 0; i < ings.size(); i++) {
            Recipes.Ing ing = ings.get(i);
            int col = two ? i % 2 : 0, row = two ? i / 2 : i;
            int ix = x + col * (colW + 6), iy = y + row * 14;
            g.fill(ix, iy + 13, ix + colW, iy + 14, 0x33463720);
            text(g, (i + 1) + ".", F_TEXT, ix, iy + 3, MUTED);
            ItemStack st = Recipes.stack(ing.item());
            item(g, st, ix + 9, iy + 1, 11);
            boolean have = inv != null && count(inv, st.getItem()) >= ing.count();
            String q = "×" + ing.count();
            int qw = width(q, F_TEXT);
            text(g, fit(st.isEmpty() ? "?" : st.getHoverName().getString(), F_TEXT, colW - 22 - qw - 9), F_TEXT, ix + 22, iy + 3, INK);
            text(g, q, F_TEXT, ix + colW - qw - 9, iy + 3, ACC);
            text(g, have ? "✓" : "✗", F_PENCIL, ix + colW - 7, iy + 1, have ? GREEN : RED);
        }
        y += (two ? (ings.size() + 1) / 2 : ings.size()) * 14 + 3;

        // Ustensile (pas consommé)
        if (!r.tool().isEmpty()) {
            ItemStack t = Recipes.stack(r.tool());
            item(g, t, x, y, 10);
            text(g, fit("Ustensile (gardé) : " + t.getHoverName().getString(), F_TEXT, w - 14), F_TEXT, x + 13, y + 1, MUTED);
            y += 12;
        }

        // Préparation, puis astuces (on saute la préparation s'il n'y a pas la place)
        String prep = preparation(r);
        List<FormattedCharSequence> prepLines = font.split(styled(prep, F_TEXT), w);
        List<List<FormattedCharSequence>> tipLines = new ArrayList<>();
        int tipsH = 0;
        for (Recipes.Tip tip : r.tips()) {
            ItemStack ts = Recipes.stack(tip.item());
            String txt = "1 " + (ts.isEmpty() ? "?" : ts.getHoverName().getString().toLowerCase()) + " " + moment(r, tip) + " = " + Recipes.bonusRp(tip.bonus());
            List<FormattedCharSequence> l = font.split(styled(txt, F_PENCIL), w - 56);
            tipLines.add(l);
            tipsH += Math.max(14, l.size() * 9 + 5) + 3;
        }
        int prepH = 13 + prepLines.size() * 9 + 3;
        if (y + prepH + tipsH <= bottom) {
            text(g, "Préparation", F_TITLE, x, y, ACC);
            y += 13;
            for (FormattedCharSequence l : prepLines) {
                g.drawString(font, l, x, y, INK, false);
                y += 9;
            }
            y += 3;
        }
        for (int i = 0; i < r.tips().size(); i++) {
            List<FormattedCharSequence> l = tipLines.get(i);
            int h = Math.max(14, l.size() * 9 + 5);
            if (y + h > bottom + 4) break;
            dashed(g, x, y, w, h, 0x735A2E18);
            text(g, "✦ Astuce", F_TEXT, x + 3, y + (h - 8) / 2, ACC);
            item(g, Recipes.stack(r.tips().get(i).item()), x + 40, y + (h - 10) / 2, 10);
            for (int k = 0; k < l.size(); k++) g.drawString(font, l.get(k), x + 53, y + 3 + k * 9, PENCIL, false);
            y += h + 3;
        }
        if (note && y + 12 <= bottom && !ings.isEmpty()) pencil(g, "Les ✓ = ce que tu as sur toi", x + 40, bottom - 8, -2, PENCIL, F_PENCIL);
    }

    /** Quand mettre l'ingrédient en plus : « en plus », « en premier », « après le n°2 (laitue) », « à la fin ». */
    private static String moment(Recipes.Recipe r, Recipes.Tip tip) {
        int n = r.ingredients().size(), w = tip.when(n);
        if (w == Recipes.Tip.ANY) return "en plus";
        if (w == 0) return "en premier";
        if (w == Recipes.Tip.END) return "à la fin";
        ItemStack s = Recipes.stack(r.ingredients().get(w - 1).item());
        return "après le n°" + w + (s.isEmpty() ? "" : " (" + s.getHoverName().getString().toLowerCase() + ")");
    }

    /** Texte RP uniquement (Ethan : pas de « clic droit » ni de mots de jeu). */
    private static String preparation(Recipes.Recipe r) {
        String t = r.seconds() + (r.seconds() > 1 ? " secondes" : " seconde");
        return switch (r.method()) {
            case "poele" -> "Poêle sur un petit feu de camp : mets les ingrédients dans l'ordre, puis laisse cuire " + t + ".";
            case "grill" -> "Pose les ingrédients sur le grill et laisse cuire " + t + ".";
            case "main" -> "Rien à cuire : assemble les ingrédients.";
            case "planche" -> "Sur une planche à découper : pose les ingrédients dans l'ordre, puis découpe-les"
                    + (r.tool().isEmpty() ? "." : " avec " + toolName(r.tool()) + ".");
            default -> "Marmite sur un feu de camp : mets les ingrédients dans l'ordre, puis laisse cuire " + t + ".";
        };
    }

    private static String toolName(String id) {
        ItemStack s = Recipes.stack(id);
        return s.isEmpty() ? "le bon ustensile" : "ton " + s.getHoverName().getString().toLowerCase();
    }

    private static int count(Inventory inv, Item item) {
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    // ---- petits éléments ----

    private static void blit(GuiGraphics g, ResourceLocation tex, int x, int y, int w, int h, int tw, int th) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(tex, x, y, w, h, 0F, 0F, tw, th, tw, th);
        RenderSystem.disableBlend();
    }

    private static Component styled(String s, ResourceLocation f) {
        return Component.literal(s).withStyle(st -> st.withFont(f));
    }

    private int width(String s, ResourceLocation f) {
        return font.width(styled(s, f));
    }

    private String fit(String s, ResourceLocation f, int max) {
        if (width(s, f) <= max) return s;
        String t = s;
        while (!t.isEmpty() && width(t + "…", f) > max) t = t.substring(0, t.length() - 1);
        return t + "…";
    }

    private void text(GuiGraphics g, String s, ResourceLocation f, float x, float y, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.drawString(font, styled(s, f), 0, 0, color, false);
        g.pose().popPose();
    }

    private void centered(GuiGraphics g, String s, ResourceLocation f, float cx, float y, int color) {
        text(g, s, f, cx - width(s, f) / 2F, y, color);
    }

    /** Texte sur plusieurs lignes ; renvoie le bas. */
    private int paragraph(GuiGraphics g, String s, int x, int y, int w, int color, boolean center) {
        for (FormattedCharSequence l : font.split(FormattedText.of(s, net.minecraft.network.chat.Style.EMPTY.withFont(F_TEXT)), w)) {
            int lx = center ? x + (w - font.width(l)) / 2 : x;
            g.drawString(font, l, lx, y, color, false);
            y += 10;
        }
        return y;
    }

    /** Note au crayon, un peu de travers (\n = nouvelle ligne). */
    private void pencil(GuiGraphics g, String s, float x, float y, float deg, int color, ResourceLocation f) {
        g.pose().pushPose();
        g.pose().translate(x, y, 320);
        g.pose().mulPose(Axis.ZP.rotationDegrees(deg));
        String[] lines = s.split("\n");
        for (int i = 0; i < lines.length; i++) g.drawString(font, styled(lines[i], f), 0, i * 10, (0xE0 << 24) | (color & 0xFFFFFF), false);
        g.pose().popPose();
    }

    /** Item un peu passé (comme imprimé sur du vieux papier), à la taille voulue. */
    private static void item(GuiGraphics g, ItemStack st, float x, float y, float size) {
        if (st.isEmpty()) return;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size / 16F, size / 16F, 1);
        RenderSystem.setShaderColor(0.93F, 0.84F, 0.68F, 1F);
        g.renderItem(st, 0, 0);
        g.flush();
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        g.pose().popPose();
    }

    private static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    private static void dashed(GuiGraphics g, int x, int y, int w, int h, int color) {
        for (int i = 0; i < w; i += 4) {
            g.fill(x + i, y, x + Math.min(i + 2, w), y + 1, color);
            g.fill(x + i, y + h - 1, x + Math.min(i + 2, w), y + h, color);
        }
        for (int i = 0; i < h; i += 4) {
            g.fill(x, y + i, x + 1, y + Math.min(i + 2, h), color);
            g.fill(x + w - 1, y + i, x + w, y + Math.min(i + 2, h), color);
        }
    }

    private static void tape(GuiGraphics g, float x, float y, int w, float deg) {
        g.pose().pushPose();
        g.pose().translate(x, y, 10);
        g.pose().mulPose(Axis.ZP.rotationDegrees(deg));
        g.fill(0, 1, w, 9, 0x33000000);
        g.fill(0, 0, w, 8, 0xB8D6C482);
        g.pose().popPose();
    }

    /** Bouton rond en cuir sombre : x = fermer, l = page précédente, r = page suivante (dessinés, bien centrés). */
    private void button(GuiGraphics g, char kind, int x, int y, float mx, float my, Runnable action) {
        boolean hover = in(mx, my, x, y, 15, 15);
        Ui.smoothRound(g, x - 1, y - 1, 17, 17, 8, hover ? 0x80E2D6B4 : 0x59E2D6B4);
        Ui.smoothRound(g, x, y, 15, 15, 7, hover ? 0xF2302416 : 0xE618120A);
        float cx = x + 7.5F, cy = y + 7.5F;
        int c = 0xFFE2D6B4;
        if (kind == 'x') {
            bar(g, cx, cy, 45, 7.4F, c);
            bar(g, cx, cy, -45, 7.4F, c);
        } else {
            // Chevron : pointe à droite (r) ou à gauche (l), centré dans le rond
            float s = kind == 'r' ? 1 : -1;
            bar(g, cx, cy - 1.6F, 45 * s, 5.2F, c);
            bar(g, cx, cy + 1.6F, -45 * s, 5.2F, c);
        }
        hits.add(new Hit(x, y, 15, 15, action));
    }

    /** Petit trait épais de 1,3, centré en (cx, cy), tourné de {@code deg} degrés. */
    private static void bar(GuiGraphics g, float cx, float cy, float deg, float len, int color) {
        g.pose().pushPose();
        g.pose().translate(cx, cy, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(deg));
        g.pose().scale(0.1F, 0.1F, 1);
        int h = Math.round(len * 5), t = 7;
        g.fill(-h, -t, h, t, color);
        g.pose().popPose();
    }

    private static boolean in(float mx, float my, float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    // ---- souris et clavier ----

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            float mx = (float) ((mouseX - ox) / zoom), my = (float) ((mouseY - oy) / zoom);
            for (int i = hits.size() - 1; i >= 0; i--) {
                Hit h = hits.get(i);
                if (in(mx, my, h.x(), h.y(), h.w(), h.h())) {
                    h.action().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollY != 0) go(sel + (scrollY < 0 ? 1 : -1));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == 263) { // flèche gauche
            go(sel - 1);
            return true;
        }
        if (key == 262) { // flèche droite
            go(sel + 1);
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }
}
