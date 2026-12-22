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
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Le catalogue de troc ouvert : page de titre et sommaire, puis quatre articles par double page (photo, nom, description,
 * ce qui est demandé en échange, annotation au crayon). On le feuillette ; rien ne s'échange ici.
 * Son propriétaire voit en plus « Ajouter un article » et de petits outils sous chaque photo ; un article se remplit sur la page
 * de gauche, pendant que celle de droite propose les objets (les siens ou tous ceux du jeu).
 *
 * Tout est dessiné en « unités de page » (une page = 160 x 224), agrandies par {@code k} selon la taille de la fenêtre.
 */
public class CatalogueScreen extends Screen {
    private static final int PW = 160, PH = 224, M = 12, CW = PW - 2 * M;
    private static final int INK = 0xFF2C2621, FAINT = 0xFF7A6B55, PALE = 0xFFF0E6CD, PETROL = 0xFF2F5D5A, RED = 0xFFAC3A2C,
            MUSTARD = 0xFFD9A441, PENCIL = 0xFF2F4A8C, LINE = 0x55604E38;
    private static final ResourceLocation TITRE = font("catalogue_titre"), TEXTE = font("catalogue_texte"), CRAYON = font("crayon");
    private static final ResourceLocation T_LEFT = tex("page_g"), T_RIGHT = tex("page_d"), T_TITLE = tex("titre"), T_PRICE = tex("prix"),
            T_PHOTO = tex("photo"), T_COVER = tex("couverture");
    private static final int PER_SPREAD = 4;
    private static final long TURN_MS = 280;

    /** Zone cliquable de l'image en cours (unités de page). */
    private record Zone(float x, float y, float w, float h, Runnable action) {}

    private final Catalogues.Lieu lieu;
    private CompoundTag data;
    private boolean editable;
    private final List<Article> articles = new ArrayList<>();
    private int spread;
    private int seenVersion = Integer.MIN_VALUE;
    private final List<Zone> zones = new ArrayList<>();
    private ItemStack hovered = ItemStack.EMPTY;
    private String tip;
    private float mx, my, k = 1F;
    private int bx, by;
    private long turnAt;
    private int turnDir;
    /** Article à retirer qui attend un deuxième clic. */
    private int removing = -1;
    private Champ focus, titleField;

    // ---- fiche en cours ----
    private int editing = -1;
    private final ItemStack[] slots = new ItemStack[1 + Catalogues.MAX_PRIX];
    private final int[] counts = new int[1 + Catalogues.MAX_PRIX];
    private int target;
    private Champ desc, note, search;
    private boolean everything;
    private int scroll;
    private List<ItemStack> all;
    private List<String> allNames;
    private List<ItemStack> choices = List.of();
    private String choicesFor;

    private static ResourceLocation font(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, name);
    }

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/catalogue/" + name + ".png");
    }

    private CatalogueScreen(Catalogues.OuvrirPayload p) {
        super(Component.literal("Catalogue de troc"));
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
        k = Math.min(2.5F, Math.min((height - 10) / (PH + 12F), (width - 12) / (2F * PW + 16)));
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
        blit(g, T_COVER, -7, -6, 2 * PW + 14, PH + 12);
        blit(g, spread == 0 && editing < 0 ? T_TITLE : T_LEFT, 0, 0, PW, PH);
        blit(g, T_RIGHT, PW, 0, PW, PH);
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
            box(g, M, 71, CW, 17, true);
            Champ.Mesure m = s -> width(s, TITRE, 1.2F);
            text(g, titleField.value(), TITRE, 1.2F, PW / 2F - m.largeur(titleField.value()) / 2, 84, INK);
            caret(g, PW / 2F - m.largeur(titleField.value()) / 2 + m.largeur(titleField.value().substring(0, titleField.caret())), 74, 11);
        } else {
            boolean over = editable && in(M, 71, CW, 17);
            if (over) g.fill(M, 71, M + CW, 88, 0x30D9A441);
            if (!title.isEmpty()) centered(g, title, TITRE, 1.4F, PW / 2F, 85, CW - 4, INK);
            else if (editable) centered(g, "Donne un nom à ton catalogue", CRAYON, 1.1F, PW / 2F, 83, CW - 4, PENCIL);
            if (editable) zone(M, 71, CW, 17, () -> focus = titleField = new Champ(data.getString("Titre"), Catalogues.MAX_TITRE));
        }
        String who = data.getString("Nom");
        if (!who.isEmpty()) centered(g, "Tenu par " + who, TEXTE, 1.1F, PW / 2F, 99, CW, FAINT);
        int n = articles.size();
        centered(g, n == 0 ? "Aucun article pour l'instant" : n == 1 ? "1 article à échanger" : n + " articles à échanger", TITRE, 1F, PW / 2F, 188, CW, RED);
        centered(g, "Rien ne s'achète dans ces pages.", TEXTE, 1F, PW / 2F, 200, CW, INK);
        if (!who.isEmpty()) centered(g, "Pour un échange, va trouver " + who + ".", TEXTE, 1F, PW / 2F, 209, CW, INK);
    }

    private void summary(GuiGraphics g) {
        text(g, "SOMMAIRE", TITRE, 1F, PW + M + 3, 19.5F, PALE);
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
            if (editable) button(g, PW + 35, 72, 90, 14, "Ajouter un article", PETROL, true, () -> edit(0));
        }
        folio(g, 1);
    }

    private void page(GuiGraphics g, int p) {
        int x0 = p * PW;
        String title = data.getString("Titre"), who = data.getString("Nom");
        if (p == 0) text(g, fit(title.isEmpty() ? "CATALOGUE" : title.toUpperCase(Locale.ROOT), TITRE, 1F, CW), TITRE, 1F, M + 3, 19.5F, PALE);
        else {
            String s = fit(who.isEmpty() ? "TROC UNIQUEMENT" : "Tenu par " + who, TITRE, 0.8F, CW);
            text(g, s, TITRE, 0.8F, x0 + PW - M - 3 - width(s, TITRE, 0.8F), 19, PALE);
        }
        for (int c = 0; c < 2; c++) {
            int i = (spread - 1) * PER_SPREAD + p * 2 + c, y = 30 + c * 92;
            if (i < articles.size()) {
                if (c == 1) g.fill(x0 + M, y - 4, x0 + M + CW, y - 3, LINE);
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

    /** Un article : 136 x 88. */
    private void card(GuiGraphics g, int i, int x, int y) {
        Article a = articles.get(i);
        ItemStack stack = a.objet().item();
        blit(g, T_PHOTO, x, y, 46, 46);
        item(g, stack, x + 5, y + 5, 36);
        if (in(x, y, 46, 46)) hovered = stack;
        if (a.objet().qte() > 1) {
            String q = "×" + a.objet().qte();
            float w = width(q, TITRE, 0.9F) + 5;
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.fill(Math.round(x + 46 - w), y + 36, x + 46, y + 46, PETROL);
            text(g, q, TITRE, 0.9F, x + 46 - w + 2.5F, y + 44, PALE);
            g.pose().popPose();
        }
        if (editable) tools(g, i, x, y + 47);
        else text(g, String.format("N° %03d", i + 1), TITRE, 0.65F, x, y + 53.5F, FAINT);

        int tx = x + 51, tw = CW - 51;
        String name = stack.isEmpty() ? "Article illisible" : name(stack);
        float s = Math.clamp(tw / width(name, TITRE, 1F), 0.7F, 1F);
        text(g, fit(name, TITRE, s, tw), TITRE, s, tx, y + 8, INK);
        g.fill(tx, y + 11, tx + tw, y + 12, RED);
        List<Champ.Ligne> lines = Champ.lignes(a.description(), tw, t -> width(t, TEXTE, 0.95F));
        for (int l = 0; l < lines.size() && l < 6; l++) {
            String t = a.description().substring(lines.get(l).from(), lines.get(l).to()).stripTrailing();
            if (l == 5 && lines.size() > 6) t = fit(t + " …", TEXTE, 0.95F, tw);
            text(g, t, TEXTE, 0.95F, tx, y + 19.5F + l * 7, INK);
        }

        // Ce qui est demandé en échange.
        int py = y + 57;
        blit(g, T_PRICE, x, py, CW, 19);
        centered(g, "CONTRE", TITRE, 0.75F, x + 14, py + 12.2F, 26, PALE);
        List<Lot> prix = a.prix();
        if (prix.isEmpty()) text(g, "À discuter", CRAYON, 1.3F, x + 34, py + 13, INK);
        float room = (CW - 32F) / Math.max(1, prix.size());
        for (int j = 0; j < prix.size(); j++) {
            Lot l = prix.get(j);
            float ix = x + 31 + j * room;
            if (j > 0) text(g, "+", TITRE, 0.8F, ix - 4F, py + 12, INK);
            item(g, l.item(), ix + 1.5F, py + 2.5F, 14);
            text(g, String.valueOf(l.qte()), TITRE, 0.95F, ix + 17.5F, py + 12.7F, INK);
            float after = ix + 20 + width(String.valueOf(l.qte()), TITRE, 0.95F), left = ix + room - 6 - after;
            if (prix.size() < 3) lotName(g, name(l.item()), after, py, left);
            if (in(ix, py, room - 3, 19)) hovered = l.item();
        }
        // Annotation au crayon, un peu de travers.
        if (!a.note().isEmpty()) {
            float ns = Math.clamp(CW / width(a.note(), CRAYON, 1F), 0.68F, 1.05F);
            g.pose().pushPose();
            g.pose().translate(x + 1, y + 84.5F, 0);
            g.pose().mulPose(Axis.ZP.rotationDegrees(i % 2 == 0 ? -0.8F : 0.5F));
            text(g, fit(a.note(), CRAYON, ns, CW + 2), CRAYON, ns, 0, 0, PENCIL);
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

    /** Crayon, flèches et croix, en points de 0,75 unité. */
    private static final String[] I_EDIT = {".....##", "....###", "...###.", "..###..", ".###...", "###....", "##....."},
            I_LEFT = {"...#", "..##", ".###", "####", ".###", "..##", "...#"}, I_RIGHT = {"#...", "##..", "###.", "####", "###.", "##..", "#..."},
            I_REMOVE = {"##...##", "###.###", ".#####.", "..###..", ".#####.", "###.###", "##...##"};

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

    private void icon(GuiGraphics g, String[] icon, float cx, float cy, int color) {
        g.pose().pushPose();
        g.pose().translate(cx, cy, 0);
        g.pose().scale(0.75F, 0.75F, 1);
        g.pose().translate(-icon[0].length() / 2F, -icon.length / 2F, 0);
        for (int r = 0; r < icon.length; r++) {
            for (int c = 0; c < icon[r].length(); c++) if (icon[r].charAt(c) == '#') g.fill(c, r, c + 1, r + 1, color);
        }
        g.pose().popPose();
    }

    private void folio(GuiGraphics g, int p) {
        String s = String.valueOf(spread * 2 + p + 1);
        text(g, s, TITRE, 0.8F, p == 0 ? M + 14 : 2 * PW - M - 14 - width(s, TITRE, 0.8F), 217.5F, FAINT);
    }

    /** Au bas des pages : page d'avant, sommaire, page d'après. */
    private void navigation(GuiGraphics g) {
        if (spread > 0) {
            arrow(g, M, I_LEFT, () -> turn(-1));
            boolean over = in(PW - M - 40, 208, 40, 13);
            text(g, "Sommaire", TITRE, 0.8F, PW - M - width("Sommaire", TITRE, 0.8F), 217.5F, over ? RED : FAINT);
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
        g.fill(x, 209, x + 11, 220, over ? RED : PETROL);
        icon(g, icon, x + 5.5F, 214.5F, PALE);
        zone(x, 209, 11, 11, action);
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
        blit(g, right ? T_RIGHT : T_LEFT, x, -1, w, PH + 2);
        g.fill(x, -1, x + w, PH + 1, (int) (0x50 * (1 - Math.abs(1 - 2 * t))) << 24);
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
        search = new Champ("", 40);
        target = 0;
        everything = false;
        scroll = 0;
        focus = null;
        choicesFor = null;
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
        text(g, editing < articles.size() ? "MODIFIER L'ARTICLE N° " + (editing + 1) : "NOUVEL ARTICLE", TITRE, 1F, M + 3, 19.5F, PALE);
        slot(g, 0, M, 30, 46);
        stepper(g, 0, M, 78, 46);

        int tx = M + 52, tw = CW - 52;
        text(g, slots[0].isEmpty() ? "Quel objet ?" : fit(name(slots[0]), TITRE, 0.95F, tw), TITRE, 0.95F, tx, 38, slots[0].isEmpty() ? FAINT : INK);
        label(g, "Description", desc, tx, 48, tw);
        field(g, desc, TEXTE, 0.95F, INK, tx, 50, tw, 46, 7, "État, provenance, à quoi ça sert…");

        label(g, "Annotation au crayon", note, M, 107, CW);
        field(g, note, CRAYON, 0.95F, PENCIL, M, 109, CW, 13, 9, "Dernière pièce, à voir sur place…");

        text(g, "En échange de", TITRE, 0.85F, M, 136, INK);
        String none = "Vide = à discuter";
        text(g, none, TEXTE, 0.85F, M + CW - width(none, TEXTE, 0.85F), 136, FAINT);
        for (int s = 1; s < slots.length; s++) {
            int x = M + (s - 1) * 47;
            slot(g, s, x + 7, 140, 28);
            if (s > 1) text(g, "+", TITRE, 1.1F, x - 3, 158, INK);
            stepper(g, s, x, 170, 42);
        }
        button(g, M, 191, 66, 14, "Enregistrer", PETROL, !slots[0].isEmpty(), this::saveCard);
        button(g, M + 72, 191, CW - 72, 14, "Annuler", 0, true, this::closeCard);
    }

    /** Case d'un objet : clic = on la choisit (la page de droite la remplit), clic droit = on la vide. */
    private void slot(GuiGraphics g, int s, int x, int y, int size) {
        blit(g, T_PHOTO, x, y, size, size);
        if (slots[s].isEmpty()) centered(g, "?", TITRE, size / 20F, x + size / 2F, y + size * 0.66F, size, 0x807A6B55);
        else item(g, slots[s], x + size * 0.1F, y + size * 0.1F, size * 0.8F);
        if (target == s) g.renderOutline(x - 1, y - 1, size + 2, size + 2, RED);
        if (in(x, y, size, size)) hovered = slots[s];
        zone(x, y, size, size, () -> target = s);
        if (s > 0 && !slots[s].isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            boolean over = in(x + size - 7, y, 7, 7);
            g.fill(x + size - 7, y, x + size, y + 7, over ? RED : FAINT);
            centered(g, "×", TITRE, 0.8F, x + size - 3.5F, y + 6, 7, PALE);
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
        centered(g, String.valueOf(counts[s]), TITRE, 1F, x + w / 2F, y + 9, w - 24, INK);
        button(g, x, y, 11, 11, "−", 0, counts[s] > 1, () -> count(s, -1));
        button(g, x + w - 11, y, 11, 11, "+", 0, counts[s] < Catalogues.MAX_QTE, () -> count(s, 1));
    }

    private void count(int s, int by) {
        int step = hasShiftDown() ? 10 : 1;
        // De 1 avec Maj : 10, puis 20...
        counts[s] = Math.clamp(by > 0 && step == 10 && counts[s] == 1 ? 10 : counts[s] + by * step, 1, Catalogues.MAX_QTE);
    }

    private void label(GuiGraphics g, String s, Champ c, int x, int y, int w) {
        text(g, s, TITRE, 0.75F, x, y, FAINT);
        if (focus != c) return;
        String n = c.value().length() + " / " + c.max;
        text(g, n, TEXTE, 0.75F, x + w - width(n, TEXTE, 0.75F), y, FAINT);
    }

    private void field(GuiGraphics g, Champ c, ResourceLocation f, float s, int color, int x, int y, int w, int h, int lineH, String hint) {
        box(g, x, y, w, h, focus == c);
        Champ.Mesure m = t -> width(t, f, s);
        int rows = Math.max(1, (h - 3) / lineH);
        float base = lineH == 7 ? 7.3F : 8.6F;
        if (c.value().isEmpty() && focus != c) {
            List<Champ.Ligne> lines = Champ.lignes(hint, w - 6, m);
            for (int l = 0; l < lines.size(); l++) text(g, hint.substring(lines.get(l).from(), lines.get(l).to()), f, s, x + 3, y + base + l * lineH, 0x907A6B55);
        }
        // Une seule ligne : le texte défile avec le curseur.
        List<Champ.Ligne> lines;
        if (rows == 1) {
            int from = 0;
            while (from < c.caret() && m.largeur(c.value().substring(from, c.caret())) > w - 8) from++;
            int to = from;
            while (to < c.value().length() && m.largeur(c.value().substring(from, to + 1)) <= w - 6) to++;
            lines = List.of(new Champ.Ligne(from, to));
        } else lines = Champ.lignes(c.value(), w - 6, m);
        int current = lines.size() - 1;
        for (int l = 0; l < lines.size(); l++) if (c.caret() >= lines.get(l).from() && c.caret() < lines.get(l).to()) current = l;
        int top = Math.max(0, current - rows + 1);
        for (int l = top; l < lines.size() && l < top + rows; l++) {
            text(g, c.value().substring(lines.get(l).from(), lines.get(l).to()), f, s, x + 3, y + base + (l - top) * lineH, color);
        }
        if (focus == c) {
            caret(g, x + 3 + m.largeur(c.value().substring(lines.get(current).from(), c.caret())), y + base - 6 + (current - top) * lineH, 7);
        }
        zone(x, y, w, h, () -> {
            focus = c;
            int l = Math.clamp((int) ((my - y - 1) / lineH) + top, 0, lines.size() - 1), i = lines.get(l).from();
            while (i < lines.get(l).to() && x + 3 + m.largeur(c.value().substring(lines.get(l).from(), i + 1)) < mx + 1) i++;
            if (l < lines.size() - 1 && i == lines.get(l).to()) i--;
            c.caret(i);
        });
    }

    // ---- choix de l'objet (page de droite) ----

    private static final int COLS = 7, ROWS = 8, CELL = 19;

    private void picker(GuiGraphics g) {
        int x0 = PW + M;
        tab(g, x0 + 1, 58, "SUR MOI", !everything, () -> choose(false));
        tab(g, x0 + 62, 73, "TOUS LES OBJETS", everything, () -> choose(true));
        field(g, search, TEXTE, 1F, INK, x0, 28, CW, 12, 7, "Chercher un objet…");
        refreshChoices();
        int max = maxScroll();
        scroll = Math.clamp(scroll, 0, max);
        for (int c = 0; c < COLS * ROWS; c++) {
            int i = scroll * COLS + c;
            int x = x0 + (c % COLS) * CELL, y = 44 + (c / COLS) * CELL;
            boolean full = i < choices.size();
            g.fill(x, y, x + CELL - 1, y + CELL - 1, full && in(x, y, CELL - 1, CELL - 1) ? 0x80D9A441 : 0x22604E38);
            if (!full) continue;
            ItemStack stack = choices.get(i);
            item(g, stack, x + 1, y + 1, 16);
            if (in(x, y, CELL - 1, CELL - 1)) hovered = stack;
            zone(x, y, CELL - 1, CELL - 1, () -> pick(stack));
        }
        if (max > 0) {
            int h = ROWS * CELL, bar = Math.max(10, h * ROWS / (max + ROWS)), top = 44 + (h - bar) * scroll / max;
            g.fill(x0 + CW, 44, x0 + CW + 2, 44 + h, 0x33604E38);
            g.fill(x0 + CW, top, x0 + CW + 2, top + bar, PETROL);
        }
        if (choices.isEmpty()) centered(g, everything || !search.value().isEmpty() ? "Rien à ce nom." : "Tu n'as rien sur toi.", TEXTE, 1.1F, PW * 1.5F, 100, CW, FAINT);
        String where = target == 0 ? "Choisis l'objet que tu proposes" : "Choisis ce que tu veux en échange (" + target + " sur " + Catalogues.MAX_PRIX + ")";
        centered(g, where, CRAYON, 1.05F, PW * 1.5F, 207, CW, PENCIL);
    }

    private void choose(boolean all) {
        everything = all;
        scroll = 0;
        choicesFor = null;
    }

    private void pick(ItemStack stack) {
        slots[target] = stack.copyWithCount(1);
        // Un tas pris sur soi : sa quantité est une bonne première valeur pour ce qu'on propose.
        if (target == 0) counts[0] = everything ? 1 : Math.max(1, stack.getCount());
        // On passe à la prochaine case vide.
        for (int s = target + 1; s < slots.length; s++) {
            if (slots[s].isEmpty()) {
                target = s;
                break;
            }
        }
    }

    private int maxScroll() {
        return Math.max(0, (choices.size() + COLS - 1) / COLS - ROWS);
    }

    private void refreshChoices() {
        String q = plain(search.value()).strip(), key = everything + "|" + q;
        if (key.equals(choicesFor)) return;
        choicesFor = key;
        scroll = 0;
        Minecraft mc = Minecraft.getInstance();
        List<ItemStack> out = new ArrayList<>();
        if (everything) {
            if (all == null) {
                // Ce que montrent les onglets du jeu : tous les mods, avec leurs variantes (armes, potions...).
                CreativeModeTabs.tryRebuildTabContents(mc.level.enabledFeatures(), false, mc.level.registryAccess());
                all = new ArrayList<>();
                List<ItemStack> others = new ArrayList<>();
                for (ItemStack s : CreativeModeTabs.searchTab().getDisplayItems()) {
                    (s.getItem().builtInRegistryHolder().key().location().getNamespace().equals("minecraft") ? others : all).add(s);
                }
                all.addAll(others);
                allNames = all.stream().map(s -> plain(name(s))).toList();
            }
            for (int i = 0; i < all.size(); i++) if (allNames.get(i).contains(q)) out.add(all.get(i));
        } else {
            Inventory inv = mc.player.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (s.isEmpty() || !plain(name(s)).contains(q)) continue;
                ItemStack same = out.stream().filter(o -> ItemStack.isSameItemSameComponents(o, s)).findFirst().orElse(null);
                if (same == null) out.add(s.copy());
                else same.grow(s.getCount());
            }
        }
        choices = out;
    }

    // ---------------------------------------------------------------- petits dessins

    private static String name(ItemStack stack) {
        return stack.getHoverName().getString();
    }

    /** Sans majuscules ni accents, pour chercher. */
    private static String plain(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private static Component styled(String s, ResourceLocation f) {
        return Component.literal(s).withStyle(st -> st.withFont(f));
    }

    private float width(String s, ResourceLocation f, float scale) {
        return s.isEmpty() ? 0 : font.getSplitter().stringWidth(styled(s, f)) * scale;
    }

    /** Texte coupé « … » s'il dépasse. */
    private String fit(String s, ResourceLocation f, float scale, float room) {
        if (width(s, f, scale) <= room) return s;
        int n = s.length();
        while (n > 0 && width(s.substring(0, n) + "…", f, scale) > room) n--;
        return s.substring(0, n).stripTrailing() + "…";
    }

    /** Texte posé sur la ligne {@code base} (les polices TTF ont leur ligne 7 plus bas que le haut, 8,4 pour le crayon). */
    private void text(GuiGraphics g, String s, ResourceLocation f, float scale, float x, float base, int color) {
        if (s.isEmpty()) return;
        g.pose().pushPose();
        g.pose().translate(x, base - (f == CRAYON ? 8.4F : 7F) * scale, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, styled(s, f), 0, 0, color, false);
        g.pose().popPose();
    }

    /** Texte centré, réduit (jusqu'à 60 %) puis coupé pour tenir. */
    private void centered(GuiGraphics g, String s, ResourceLocation f, float scale, float cx, float base, float room, int color) {
        float w = width(s, f, scale);
        if (w > room) scale *= Math.max(0.6F, room / w);
        s = fit(s, f, scale, room + 0.5F);
        text(g, s, f, scale, cx - width(s, f, scale) / 2, base, color);
    }

    private void item(GuiGraphics g, ItemStack stack, float x, float y, float size) {
        if (stack.isEmpty()) return;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size / 16F, size / 16F, 1);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }

    private static void blit(GuiGraphics g, ResourceLocation t, int x, int y, int w, int h) {
        g.blit(t, x, y, w, h, 0, 0, 1, 1, 1, 1);
    }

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

    private void box(GuiGraphics g, int x, int y, int w, int h, boolean on) {
        g.fill(x, y, x + w, y + h, on ? 0x66FFF8E4 : 0x33FFF8E4);
        g.renderOutline(x, y, w, h, on ? PETROL : LINE);
    }

    private void caret(GuiGraphics g, float x, float y, int h) {
        if ((Util.getMillis() / 500) % 2 != 0) return;
        g.pose().pushPose();
        g.pose().translate(x, y, 1);
        g.pose().scale(0.7F, 1, 1);
        g.fill(0, 0, 1, h, INK);
        g.pose().popPose();
    }

    /** Bouton imprimé ; couleur 0 = seulement un contour. */
    private void button(GuiGraphics g, float x, float y, float w, float h, String s, int color, boolean on, Runnable action) {
        boolean over = on && in(x, y, w, h);
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        int iw = Math.round(w), ih = Math.round(h);
        int ink = color == 0 ? (!on ? 0x507A6B55 : over ? RED : INK) : PALE;
        if (color == 0) g.renderOutline(0, 0, iw, ih, ink);
        else g.fill(0, 0, iw, ih, !on ? 0x807A6B55 : over ? RED == color ? 0xFFC64A3A : 0xFF3E7672 : color);
        float s1 = Math.min(1F, h / 12F);
        centered(g, s, TITRE, s1, w / 2, h / 2 + 3.2F * s1, w - 2, ink);
        g.pose().popPose();
        if (on) zone(x, y, w, h, action);
    }

    private void tab(GuiGraphics g, float x, float w, String s, boolean on, Runnable action) {
        if (on) {
            g.pose().pushPose();
            g.pose().translate(x, 10, 0);
            g.fill(0, 0, Math.round(w), 12, MUSTARD);
            g.pose().popPose();
        }
        centered(g, s, TITRE, 0.9F, x + w / 2, 19, w - 4, on ? INK : in(x, 10, w, 12) ? 0xFFFFFFFF : PALE);
        zone(x, 10, w, 12, action);
    }

    // ---------------------------------------------------------------- souris et clavier

    private boolean in(float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private void zone(float x, float y, float w, float h, Runnable action) {
        zones.add(new Zone(x, y, w, h, action));
    }

    private void pageSound() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1F));
    }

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

    private void saveTitle() {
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
        else if ((x - bx) / k >= PW) scroll = Math.clamp(scroll + way, 0, maxScroll());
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
