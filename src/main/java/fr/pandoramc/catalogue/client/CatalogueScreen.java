package fr.pandoramc.catalogue.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.lwjgl.glfw.GLFW;

import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.catalogue.CatalogueBlockEntity;
import fr.pandoramc.catalogue.CatalogueItem;
import fr.pandoramc.catalogue.Catalogues;
import fr.pandoramc.catalogue.Catalogues.Article;
import fr.pandoramc.catalogue.Catalogues.Lot;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Le catalogue de troc ouvert : page de titre et sommaire, puis quatre articles par double page (photo, nom, description,
 * ce qui est demandé en échange, annotation au crayon). On le feuillette ; rien ne s'échange ici.
 * Son propriétaire voit en plus « Ajouter un article » et de petits outils sous chaque photo ; un article se remplit sur la page
 * de gauche, pendant que celle de droite propose les objets qu'il a sur lui.
 *
 * Tout est dessiné en « unités de page » (une page = 160 x 224), agrandies par {@code k} selon la taille de la fenêtre.
 */
public class CatalogueScreen extends LivreScreen {
    private static final int PW = 160, PH = 224, M = 12, CW = PW - 2 * M;
    private static final int KAKI = 0xFF4C4C32, RED = 0xFF8A3420;
    private static final ResourceLocation T_LEFT = tex("page_g"), T_RIGHT = tex("page_d"), T_TITLE = tex("titre"), T_PRICE = tex("prix"),
            T_COVER = tex("couverture"), T_HEAD = tex("bandeau"), T_CASE = tex("case"), T_QTY = tex("etiquette");
    /** Trois bouts de récup (carton, feuille, feuille quadrillée), trois photos et trois rubans : les articles se suivent sans se ressembler. */
    private static final ResourceLocation[] T_CARD = three("article_"), T_PHOTO = three("photo_"), T_DIRT = three("crasse_"), T_TAPE = three("ruban_");
    /** Mot d'accueil : sa place sur la première page. */
    private static final int NX = 19, NY = 132, NW = 122, NH = 63, NLINE = 8;
    private static final int PER_SPREAD = 4;
    private static final long TURN_MS = 280;

    private final Catalogues.Lieu lieu;
    private CompoundTag data;
    private boolean editable;
    private final List<Article> articles = new ArrayList<>();
    private int spread;
    private int seenVersion = Integer.MIN_VALUE;
    private long turnAt;
    private int turnDir;
    /** Article à retirer qui attend un deuxième clic. */
    private int removing = -1;
    private Champ titleField;
    /** Le mot du propriétaire sur la première page (où le trouver, comment le joindre...). */
    private Champ accueil = new Champ("", Catalogues.MAX_ACCUEIL, true);

    // ---- fiche en cours ----
    private int editing = -1;
    private final ItemStack[] slots = new ItemStack[1 + Catalogues.MAX_PRIX];
    private final int[] counts = new int[1 + Catalogues.MAX_PRIX];
    private int target;
    private Champ desc, note;

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/catalogue/" + name + ".png");
    }

    private static ResourceLocation[] three(String name) {
        return new ResourceLocation[] {tex(name + 0), tex(name + 1), tex(name + 2)};
    }

    private CatalogueScreen(Catalogues.OuvrirPayload p) {
        super(Component.literal("Catalogue de troc"), KAKI, RED);
        this.lieu = p.lieu();
        load(p);
    }

    /** Reçu du serveur : ouvre le catalogue, ou met à jour celui qui est ouvert. */
    public static void receive(Catalogues.OuvrirPayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (p.ouvrir()) mc.setScreen(new CatalogueScreen(p));
        else if (mc.screen instanceof CatalogueScreen s && s.lieu.equals(p.lieu())) s.load(p);
    }

    private void load(Catalogues.OuvrirPayload p) {
        data = p.data();
        editable = p.modifiable();
        articles.clear();
        ListTag list = Catalogues.articles(data);
        for (int i = 0; i < list.size(); i++) articles.add(Article.load(list.getCompound(i), Minecraft.getInstance().level.registryAccess()));
        // On n'écrase pas ce qu'il est en train d'écrire.
        if (focus != accueil) accueil = new Champ(data.getString("Accueil"), Catalogues.MAX_ACCUEIL, true);
        spread = Math.min(spread, lastSpread());
        removing = -1;
    }

    private void send(int action, int index, CompoundTag tag) {
        PacketDistributor.sendToServer(new Catalogues.ActionPayload(lieu, action, index, tag));
    }

    /** Double page 0 = titre et sommaire. L'éditeur a toujours une place libre au bout. */
    private int lastSpread() {
        int n = Math.min(Catalogues.MAX_ARTICLES, articles.size() + (editable ? 1 : 0));
        return (n + PER_SPREAD - 1) / PER_SPREAD;
    }

    @Override
    protected void init() {
        k = Math.min(2.5F, Math.min((height - 6) / (PH + 20F), (width - 8) / (2F * PW + 20)));
        bx = Math.round(width / 2F - PW * k);
        by = Math.round(height / 2F - PH * k / 2);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (lieu.genre() == Catalogues.POSE) {
            if (!(mc.level.getBlockEntity(lieu.pos()) instanceof CatalogueBlockEntity be) || !mc.player.canInteractWithBlock(lieu.pos(), 3.0)) {
                onClose();
                return;
            }
            // Le propriétaire vient d'y toucher : on relit.
            if (seenVersion != Integer.MIN_VALUE && be.version() != seenVersion) send(Catalogues.LIRE, 0, new CompoundTag());
            seenVersion = be.version();
        } else if (!(mc.player.getItemInHand(lieu.genre() == Catalogues.EN_MAIN ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND)
                .getItem() instanceof CatalogueItem)) onClose();
    }

    @Override
    public void removed() {
        saveTitle();
        super.removed();
    }

    // ---------------------------------------------------------------- dessin

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xA0000000);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        zones.clear();
        hovered = ItemStack.EMPTY;
        tip = null;
        mx = (mouseX - bx) / k;
        my = (mouseY - by) / k;
        g.pose().pushPose();
        g.pose().translate(bx, by, 0);
        g.pose().scale(k, k, 1);
        image(g, T_COVER, -10, -10, 2 * PW + 20, PH + 20, 0);
        boolean home = spread == 0 && editing < 0;
        image(g, home ? T_TITLE : T_LEFT, 0, 0, PW, PH, 0);
        image(g, T_RIGHT, PW, 0, PW, PH, 0);
        if (!home) image(g, T_HEAD, 10, 7, 140, 15, 0);
        image(g, T_HEAD, PW + 10, 7, 140, 15, 0);
        if (editing >= 0) {
            form(g);
            picker(g);
        } else {
            if (spread == 0) {
                titlePage(g);
                summary(g);
            } else {
                for (int p = 0; p < 2; p++) page(g, p);
            }
            turning(g);
            navigation(g);
        }
        g.pose().popPose();
        if (!hovered.isEmpty()) g.renderTooltip(font, hovered, mouseX, mouseY);
        else if (tip != null) g.renderTooltip(font, Component.literal(tip), mouseX, mouseY);
    }

    private void titlePage(GuiGraphics g) {
        String title = data.getString("Titre");
        if (titleField != null) {
            box(g, M, 49, CW, 16, true);
            Champ.Mesure m = s -> width(s, TEXTE, 1.5F);
            float x = PW / 2F - m.largeur(titleField.value()) / 2;
            text(g, titleField.value(), TEXTE, 1.5F, x, 61, INK);
            caret(g, x + m.largeur(titleField.value().substring(0, titleField.caret())), 51, 12);
        } else {
            if (editable && in(M, 49, CW, 16)) g.fill(M, 49, M + CW, 65, 0x30D9A441);
            if (!title.isEmpty()) centered(g, title, TEXTE, 1.8F, PW / 2F, 62, CW - 4, INK);
            else if (editable) centered(g, "Donne un nom à ton catalogue", TEXTE, 1.3F, PW / 2F, 61, CW - 4, FAINT);
            if (editable) zone(M, 49, CW, 16, () -> focus = titleField = new Champ(data.getString("Titre"), Catalogues.MAX_TITRE));
        }
        String who = data.getString("Nom");
        if (!who.isEmpty()) centered(g, "Tenu par " + who, PETIT, 0.75F, PW / 2F, 73, CW, FAINT);
        welcome(g, who);
        int n = articles.size();
        centered(g, n == 0 ? "AUCUN ARTICLE POUR L'INSTANT" : n == 1 ? "1 ARTICLE À ÉCHANGER" : n + " ARTICLES À ÉCHANGER", TITRE, 0.85F, PW / 2F, 209.5F, CW, RED);
        centered(g, "Rien ne s'achète ici, tout se troque.", TEXTE, 1.05F, PW / 2F, 217.5F, CW, INK);
    }

    /** La feuille scotchée sous l'affiche : le propriétaire y écrit ce qu'il veut (où le trouver, comment le joindre...). */
    private void welcome(GuiGraphics g, String who) {
        if (editable) zone(NX, NY, NW, NH, () -> focus = accueil);
        if (editable && (focus == accueil || in(NX, NY, NW, NH))) {
            field(g, accueil, TEXTE, 1F, INK, NX, NY, NW, NH, NLINE, "");
            if (focus == accueil) {
                String n = accueil.value().length() + " / " + accueil.max;
                text(g, n, PETIT, 0.6F, NX + NW - width(n, PETIT, 0.6F) - 2, NY + NH - 2, FAINT);
            }
        }
        if (focus == accueil) return;
        String mot = accueil.value();
        if (mot.isBlank()) {
            if (editable) {
                centered(g, "Écris un mot ici :", TEXTE, 1.25F, PW / 2F, NY + 25, NW, FAINT);
                centered(g, "où te trouver, comment te joindre…", TEXTE, 1.1F, PW / 2F, NY + 36, NW, FAINT);
            } else if (!who.isEmpty()) {
                centered(g, "Pour un échange, va trouver", TEXTE, 1.2F, PW / 2F, NY + 27, NW, INK);
                centered(g, who, TEXTE, 1.6F, PW / 2F, NY + 42, NW, INK);
            }
            return;
        }
        List<Champ.Ligne> lines = Champ.lignes(mot, NW - 6, t -> width(t, TEXTE, 1F));
        for (int l = 0; l < lines.size() && l < Catalogues.LIGNES_ACCUEIL; l++) {
            text(g, Champ.texte(mot, lines.get(l)), TEXTE, 1F, NX + 3, NY + 8.6F + l * NLINE, INK);
        }
    }

    private void summary(GuiGraphics g) {
        text(g, "SOMMAIRE", TITRE, 0.95F, PW + M + 3, 17.8F, PALE);
        int rows = 22, n = articles.size();
        boolean two = n > rows;
        rows = two ? 24 : rows;
        float w = two ? CW / 2F - 4 : CW, step = two ? 7.6F : 8.2F;
        for (int i = 0; i < n; i++) {
            float x = PW + M + (i / rows) * (w + 8), y = 30 + (i % rows) * step;
            int to = 1 + i / PER_SPREAD;
            if (in(x, y, w, step)) g.fill((int) x, Math.round(y), Math.round(x + w), Math.round(y + step), 0x55D9A441);
            String num = String.valueOf(3 + i / 2);
            float nw = width(num, TITRE, 0.7F);
            String name = fit(name(articles.get(i).objet().item()), TEXTE, 1F, w - nw - 6);
            text(g, name, TEXTE, 1F, x + 1, y + step - 2.2F, INK);
            for (float d = x + w - nw - 4; d > x + 3 + width(name, TEXTE, 1F); d -= 3) dot(g, d, y + step - 2.7F);
            text(g, num, TITRE, 0.7F, x + w - nw - 1, y + step - 2.2F, RED);
            zone(x, y, w, step, () -> go(to));
        }
        if (n == 0) {
            centered(g, "Ces pages sont encore vierges.", TEXTE, 1F, PW * 1.5F, 60, CW, FAINT);
            if (editable) button(g, PW + 35, 72, 90, 14, "Ajouter un article", RED, true, () -> edit(0));
        }
        folio(g, 1);
    }

    private void page(GuiGraphics g, int p) {
        int x0 = p * PW;
        String title = data.getString("Titre"), who = data.getString("Nom");
        if (p == 0) text(g, fit(title.isEmpty() ? "CATALOGUE" : title.toUpperCase(Locale.ROOT), TITRE, 0.95F, CW - 6), TITRE, 0.95F, M + 3, 17.8F, PALE);
        else {
            String s = fit(who.isEmpty() ? "Troc uniquement" : "Tenu par " + who, TEXTE, 1.1F, CW - 6);
            text(g, s, TEXTE, 1.1F, x0 + PW - M - 4 - width(s, TEXTE, 1.1F), 17.4F, PALE);
        }
        for (int c = 0; c < 2; c++) {
            int i = (spread - 1) * PER_SPREAD + p * 2 + c, y = 30 + c * 92;
            if (i < articles.size()) {
                card(g, i, x0 + M, y);
            } else if (editable && i == articles.size() && i < Catalogues.MAX_ARTICLES) {
                boolean over = in(x0 + M, y, CW, 84);
                dashed(g, x0 + M, y, CW, 84, over ? RED : FAINT);
                centered(g, "+", TITRE, 2.4F, x0 + PW / 2F, y + 43, CW, over ? RED : FAINT);
                centered(g, "Ajouter un article", TEXTE, 1.1F, x0 + PW / 2F, y + 57, CW, over ? RED : FAINT);
                zone(x0 + M, y, CW, 84, () -> edit(i));
            }
        }
        folio(g, p);
    }

    /** Un article : 136 x 88, sur un bout de carton ou de papier récupéré. */
    private void card(GuiGraphics g, int i, int x, int y) {
        Article a = articles.get(i);
        ItemStack stack = a.objet().item();
        image(g, T_CARD[i % 3], x - 2, y - 3, 140, 88, 0);
        // La photo, un peu de travers, tenue par un bout de ruban ; la crasse passe par-dessus l'objet.
        float tilt = (i * 37 % 7 - 3) * 0.7F;
        image(g, T_PHOTO[i % 3], x, y, 46, 46, tilt);
        g.setColor(0.93F, 0.87F, 0.76F, 1F);
        item(g, stack, x + 6, y + 6, 34);
        g.setColor(1F, 1F, 1F, 1F);
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        image(g, T_DIRT[i % 3], x, y, 46, 46, tilt);
        image(g, T_TAPE[i % 3], x + 11, y - 4, 24, 8, tilt * 2);
        if (a.objet().qte() > 1) {
            String q = "×" + a.objet().qte();
            int w = Math.round(width(q, TEXTE, 1.4F)) + 8;
            image(g, T_QTY, x + 48 - w, y + 35, w, 11, -3);
            text(g, q, TEXTE, 1.4F, x + 52 - w, y + 43.7F, INK);
        }
        g.pose().popPose();
        if (in(x, y, 46, 46)) hovered = stack;
        if (editable) tools(g, i, x, y + 47);
        else text(g, String.format("N° %03d", i + 1), PETIT, 0.6F, x + 3, y + 53F, FAINT);

        int tx = x + 51, tw = CW - 54;
        String name = stack.isEmpty() ? "Article illisible" : name(stack);
        float s = Math.clamp(tw / width(name, TEXTE, 1F), 0.8F, 1.45F);
        text(g, fit(name, TEXTE, s, tw), TEXTE, s, tx, y + 9, INK);
        g.fill(tx, y + 12, tx + tw - 4, y + 13, 0xB08A3420);
        List<Champ.Ligne> lines = Champ.lignes(a.description(), tw, t -> width(t, TEXTE, 0.95F));
        for (int l = 0; l < lines.size() && l < 6; l++) {
            String t = Champ.texte(a.description(), lines.get(l));
            if (l == 5 && lines.size() > 6) t = fit(t + " …", TEXTE, 0.95F, tw);
            text(g, t, TEXTE, 0.95F, tx, y + 19.8F + l * 6.7F, INK);
        }

        // Ce qui est demandé en échange : chaque objet dans sa petite case de tôle.
        int py = y + 57;
        image(g, T_PRICE, x - 1, py - 2, 138, 22, 0);
        centered(g, "CONTRE", TITRE, 0.75F, x + 16, py + 11.8F, 27, RED);
        List<Lot> prix = a.prix();
        if (prix.isEmpty()) text(g, "À discuter", TEXTE, 1.5F, x + 38, py + 12.8F, INK);
        float room = (CW - 34F) / Math.max(1, prix.size());
        for (int j = 0; j < prix.size(); j++) {
            Lot l = prix.get(j);
            float ix = x + 32 + j * room;
            if (j > 0) text(g, "+", TITRE, 0.6F, ix - 5F, py + 11.5F, INK);
            image(g, T_CASE, ix, py, 18, 18, 0);
            item(g, l.item(), ix + 2F, py + 2F, 14);
            String q = String.valueOf(l.qte());
            float qs = Math.min(1.3F, (room - 26) / width(q, TEXTE, 1F));
            text(g, q, TEXTE, qs, ix + 19.5F, py + 12.5F, INK);
            float after = ix + 22 + width(q, TEXTE, qs), left = ix + room - 6 - after;
            if (prix.size() < 3) lotName(g, name(l.item()), after, py, left);
            if (in(ix, py, room - 3, 19)) hovered = l.item();
        }
        // Annotation au crayon gras, un peu de travers.
        if (!a.note().isEmpty()) {
            float room2 = CW - 8, ns = Math.clamp(room2 / width(a.note(), CRAYON, 1F), 0.68F, 1.05F);
            g.pose().pushPose();
            g.pose().translate(x + 4, y + 83F, 0);
            g.pose().mulPose(Axis.ZP.rotationDegrees(i % 2 == 0 ? -0.8F : 0.5F));
            text(g, fit(a.note(), CRAYON, ns, room2), CRAYON, ns, 0, 0, 0xFF7A2216);
            g.pose().popPose();
        }
    }

    /** Nom d'un objet demandé : sur une ligne, sinon plus petit sur deux. */
    private void lotName(GuiGraphics g, String name, float x, int py, float room) {
        if (width(name, TEXTE, 0.95F) <= room) {
            text(g, name, TEXTE, 0.95F, x, py + 12.2F, INK);
            return;
        }
        // Assez petit pour que le mot le plus long tienne sur une ligne.
        float s = 0.8F;
        for (String word : name.split(" ")) s = Math.min(s, room / width(word, TEXTE, 1.02F));
        float scale = Math.max(0.6F, s);
        List<Champ.Ligne> lines = Champ.lignes(name, room, t -> width(t, TEXTE, scale));
        if (lines.size() == 1) {
            text(g, name, TEXTE, scale, x, py + 12, INK);
            return;
        }
        text(g, name.substring(0, lines.get(0).to()).strip(), TEXTE, scale, x, py + 8.7F, INK);
        text(g, fit(name.substring(lines.get(1).from()), TEXTE, scale, room), TEXTE, scale, x, py + 14.9F, INK);
    }

    /** Outils du propriétaire sous la photo (46 de large) : modifier, avancer, reculer, retirer. */
    private void tools(GuiGraphics g, int i, int x, int y) {
        if (removing == i) {
            button(g, x, y, 46, 9, "Retirer ?", RED, true, () -> send(Catalogues.RETIRER, i, new CompoundTag()));
            return;
        }
        tool(g, x, y, I_EDIT, "Modifier", true, () -> edit(i));
        tool(g, x + 12, y, I_LEFT, "Mettre avant", i > 0, () -> send(Catalogues.MONTER, i, new CompoundTag()));
        tool(g, x + 24, y, I_RIGHT, "Mettre après", i < articles.size() - 1, () -> send(Catalogues.DESCENDRE, i, new CompoundTag()));
        tool(g, x + 36, y, I_REMOVE, "Retirer", true, () -> removing = i);
    }

    private void tool(GuiGraphics g, int x, int y, String[] icon, String label, boolean on, Runnable action) {
        boolean over = on && in(x, y, 10, 9);
        g.fill(x, y, x + 10, y + 9, over ? RED : 0x22604E38);
        icon(g, icon, x + 5, y + 4.5F, over ? PALE : on ? INK : 0x40604E38);
        if (!on) return;
        if (over) tip = label;
        zone(x, y, 10, 9, action);
    }

    private void folio(GuiGraphics g, int p) {
        String s = String.valueOf(spread * 2 + p + 1);
        text(g, s, TITRE, 0.75F, p == 0 ? M + 14 : 2 * PW - M - 14 - width(s, TITRE, 0.75F), 217F, FAINT);
    }

    /** Au bas des pages : page d'avant, sommaire, page d'après. */
    private void navigation(GuiGraphics g) {
        if (spread > 0) {
            arrow(g, M, I_LEFT, () -> turn(-1));
            boolean over = in(PW - M - 40, 208, 40, 13);
            text(g, "Sommaire", PETIT, 0.7F, PW - M - width("Sommaire", PETIT, 0.7F), 217F, over ? RED : FAINT);
            zone(PW - M - 40, 208, 40, 13, () -> go(0));
            // Le bord des pages se tourne aussi, comme dans un vrai livre.
            zone(-7, 24, 17, PH - 24, () -> turn(-1));
        }
        if (spread < lastSpread()) {
            arrow(g, 2 * PW - M - 11, I_RIGHT, () -> turn(1));
            zone(2 * PW - 10, 24, 17, PH - 24, () -> turn(1));
        }
    }

    private void arrow(GuiGraphics g, int x, String[] icon, Runnable action) {
        boolean over = in(x, 209, 11, 11);
        button(g, x, 209, 11, 11, "", RED, true, action);
        icon(g, icon, x + 5.5F, 214.5F, over ? 0xFFFFFFFF : PALE);
    }

    /** La feuille qui tourne : elle se replie vers le pli puis se déplie de l'autre côté. */
    private void turning(GuiGraphics g) {
        float t = (Util.getMillis() - turnAt) / (float) TURN_MS;
        if (turnDir == 0 || t >= 1) return;
        boolean right = (turnDir > 0) == (t < 0.5F);
        int w = Math.round(PW * Math.abs(1 - 2 * t)), x = right ? PW : PW - w;
        if (w < 1) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        image(g, right ? T_RIGHT : T_LEFT, x, 0, w, PH, 0);
        g.fill(x, 3, x + w, PH - 3, (int) (0x50 * (1 - Math.abs(1 - 2 * t))) << 24);
        g.pose().popPose();
    }

    // ---------------------------------------------------------------- fiche d'un article

    private void edit(int i) {
        saveTitle();
        editing = i;
        for (int s = 0; s < slots.length; s++) {
            slots[s] = ItemStack.EMPTY;
            counts[s] = 1;
        }
        Article a = i < articles.size() ? articles.get(i) : null;
        if (a != null) {
            slots[0] = a.objet().item();
            counts[0] = a.objet().qte();
            for (int p = 0; p < a.prix().size(); p++) {
                slots[p + 1] = a.prix().get(p).item();
                counts[p + 1] = a.prix().get(p).qte();
            }
        }
        desc = new Champ(a == null ? "" : a.description(), Catalogues.MAX_DESC);
        note = new Champ(a == null ? "" : a.note(), Catalogues.MAX_NOTE);
        target = 0;
        focus = null;
        openPicker();
        pageSound();
    }

    private void saveCard() {
        if (slots[0].isEmpty()) return;
        List<Lot> prix = new ArrayList<>();
        for (int s = 1; s < slots.length; s++) if (!slots[s].isEmpty()) prix.add(new Lot(slots[s], counts[s]));
        Article a = new Article(new Lot(slots[0], counts[0]), desc.value(), note.value(), prix);
        send(Catalogues.ECRIRE, editing, a.save(Minecraft.getInstance().level.registryAccess()));
        // Affiché tout de suite ; la réponse du serveur fait foi.
        if (editing < articles.size()) articles.set(editing, a);
        else articles.add(a);
        closeCard();
    }

    private void closeCard() {
        spread = Math.min(1 + editing / PER_SPREAD, lastSpread());
        editing = -1;
        focus = null;
        pageSound();
    }

    private void form(GuiGraphics g) {
        text(g, editing < articles.size() ? "MODIFIER L'ARTICLE N° " + (editing + 1) : "NOUVEL ARTICLE", TITRE, 0.95F, M + 3, 17.8F, PALE);
        slot(g, 0, M, 30, 46);
        stepper(g, 0, M, 78, 46);

        int tx = M + 52, tw = CW - 52;
        text(g, slots[0].isEmpty() ? "Quel objet ?" : fit(name(slots[0]), TEXTE, 1.2F, tw), TEXTE, 1.2F, tx, 38, slots[0].isEmpty() ? FAINT : INK);
        label(g, "Description", desc, tx, 48, tw);
        field(g, desc, TEXTE, 0.95F, INK, tx, 50, tw, 46, 7, "État, provenance, à quoi ça sert…");

        label(g, "Annotation", note, M, 107, CW);
        field(g, note, CRAYON, 0.95F, RED, M, 109, CW, 13, 9, "Dernière pièce, à voir sur place…");

        text(g, "EN ÉCHANGE DE", TITRE, 0.8F, M, 136, RED);
        String none = "Vide = à discuter";
        text(g, none, TEXTE, 0.95F, M + CW - width(none, TEXTE, 0.95F), 136, FAINT);
        for (int s = 1; s < slots.length; s++) {
            int x = M + (s - 1) * 47;
            slot(g, s, x + 7, 140, 28);
            if (s > 1) text(g, "+", TITRE, 1.1F, x - 3, 158, INK);
            stepper(g, s, x, 170, 42);
        }
        button(g, M, 191, 66, 14, "Enregistrer", RED, !slots[0].isEmpty(), this::saveCard);
        button(g, M + 72, 191, CW - 72, 14, "Annuler", 0, true, this::closeCard);
    }

    /** Case d'un objet : clic = on la choisit (la page de droite la remplit), clic droit = on la vide. */
    private void slot(GuiGraphics g, int s, int x, int y, int size) {
        image(g, s == 0 ? T_PHOTO[0] : T_CASE, x, y, size, size, 0);
        if (slots[s].isEmpty()) centered(g, "?", TITRE, size / 20F, x + size / 2F, y + size * 0.66F, size, 0x90F0E6CD);
        else item(g, slots[s], x + size * 0.1F, y + size * 0.1F, size * 0.8F);
        if (target == s) g.renderOutline(x - 1, y - 1, size + 2, size + 2, RED);
        if (in(x, y, size, size)) hovered = slots[s];
        zone(x, y, size, size, () -> target = s);
        if (s > 0 && !slots[s].isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            boolean over = in(x + size - 7, y, 7, 7);
            g.fill(x + size - 7, y, x + size, y + 7, over ? RED : FAINT);
            icon(g, I_REMOVE, x + size - 3.5F, y + 3.5F, PALE);
            g.pose().popPose();
            zone(x + size - 7, y, 7, 7, () -> empty(s));
        }
    }

    private void empty(int s) {
        slots[s] = ItemStack.EMPTY;
        counts[s] = 1;
        target = s;
    }

    /** « − 3 + » ; Maj = de 10 en 10. */
    private void stepper(GuiGraphics g, int s, int x, int y, int w) {
        if (slots[s].isEmpty()) return;
        centered(g, String.valueOf(counts[s]), TEXTE, 1.4F, x + w / 2F, y + 9, w - 24, INK);
        button(g, x, y, 11, 11, "−", 0, counts[s] > 1, () -> count(s, -1));
        button(g, x + w - 11, y, 11, 11, "+", 0, counts[s] < Catalogues.MAX_QTE, () -> count(s, 1));
    }

    private void count(int s, int by) {
        int step = hasShiftDown() ? 10 : 1;
        // De 1 avec Maj : 10, puis 20...
        counts[s] = Math.clamp(by > 0 && step == 10 && counts[s] == 1 ? 10 : counts[s] + by * step, 1, Catalogues.MAX_QTE);
    }

    @Override
    protected boolean offersEverything() {
        return false;
    }

    private void picker(GuiGraphics g) {
        picker(g, PW + M, 0, CW, 8, this::pick);
        String where = target == 0 ? "Choisis l'objet que tu proposes" : "Choisis ce que tu veux en échange (" + target + " sur " + Catalogues.MAX_PRIX + ")";
        centered(g, where, CRAYON, 1.05F, PW * 1.5F, 207, CW, RED);
    }

    private void pick(ItemStack stack) {
        slots[target] = stack.copyWithCount(1);
        // Un tas pris sur soi : sa quantité est une bonne première valeur pour ce qu'on propose.
        if (target == 0) counts[0] = Math.max(1, stack.getCount());
        // On passe à la prochaine case vide.
        for (int s = target + 1; s < slots.length; s++) {
            if (slots[s].isEmpty()) {
                target = s;
                break;
            }
        }
    }

    // ---------------------------------------------------------------- petits dessins

    private void dot(GuiGraphics g, float x, float y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.6F, 0.6F, 1);
        g.fill(0, 0, 1, 1, 0xAA7A6B55);
        g.pose().popPose();
    }

    private void dashed(GuiGraphics g, int x, int y, int w, int h, int color) {
        for (int i = 0; i < w; i += 6) {
            g.fill(x + i, y, Math.min(x + w, x + i + 3), y + 1, color);
            g.fill(x + i, y + h - 1, Math.min(x + w, x + i + 3), y + h, color);
        }
        for (int i = 0; i < h; i += 6) {
            g.fill(x, y + i, x + 1, Math.min(y + h, y + i + 3), color);
            g.fill(x + w - 1, y + i, x + w, Math.min(y + h, y + i + 3), color);
        }
    }

    // ---------------------------------------------------------------- souris et clavier

    private void go(int to) {
        turn(to - spread);
    }

    private void turn(int by) {
        int next = Math.clamp(spread + by, 0, lastSpread());
        if (next == spread) return;
        saveTitle();
        turnDir = next > spread ? 1 : -1;
        turnAt = Util.getMillis();
        spread = next;
        removing = -1;
        pageSound();
    }

    /** Enregistre le nom et le mot d'accueil s'ils ont changé. */
    private void saveTitle() {
        String mot = accueil.value().strip();
        if (editable && !mot.equals(data.getString("Accueil"))) {
            CompoundTag t = new CompoundTag();
            t.putString("Accueil", mot);
            data.putString("Accueil", mot);
            send(Catalogues.ACCUEIL, 0, t);
        }
        if (titleField == null) return;
        String title = titleField.value().strip();
        if (focus == titleField) focus = null;
        titleField = null;
        if (title.equals(data.getString("Titre"))) return;
        CompoundTag t = new CompoundTag();
        t.putString("Titre", title);
        data.putString("Titre", title);
        send(Catalogues.TITRE, 0, t);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        mx = (float) ((x - bx) / k);
        my = (float) ((y - by) / k);
        int armed = removing;
        // La dernière zone dessinée est au-dessus.
        for (int i = zones.size() - 1; i >= 0; i--) {
            Zone z = zones.get(i);
            if (!in(z.x(), z.y(), z.w(), z.h())) continue;
            saveTitle();
            // Prendre un objet dans la grille garde la recherche active.
            if (editing < 0 || !in(PW, 24, PW, PH)) focus = null;
            z.action().run();
            if (removing == armed) removing = -1;
            return true;
        }
        saveTitle();
        focus = null;
        removing = -1;
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy == 0) return true;
        int way = dy > 0 ? -1 : 1;
        if (editing < 0) turn(way);
        else if ((x - bx) / k >= PW) scrollPicker(way);
        return true;
    }

    @Override
    public boolean charTyped(char c, int mods) {
        return focus != null && focus.typed(c);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (editing >= 0) {
                closeCard();
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }
        if (focus != null) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                if (focus == accueil) {
                    // Entrée va à la ligne, tant que la feuille a de la place.
                    if (accueil.value().lines().count() < Catalogues.LIGNES_ACCUEIL) accueil.insert("\n");
                    return true;
                }
                if (focus == titleField) saveTitle();
                focus = null;
            } else if (key == GLFW.GLFW_KEY_TAB && editing >= 0) focus = focus == desc ? note : focus == note ? search : desc;
            else focus.key(key);
            return true;
        }
        if (editing < 0) {
            if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_A || key == GLFW.GLFW_KEY_Q) {
                turn(-1);
                return true;
            }
            if (key == GLFW.GLFW_KEY_RIGHT || key == GLFW.GLFW_KEY_D) {
                turn(1);
                return true;
            }
            if (Minecraft.getInstance().options.keyInventory.matches(key, scan)) {
                onClose();
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }
}
