package fr.pandoramc.catalogue.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;

/**
 * Base des livres imprimés (catalogue de troc, catalogue immobilier) : textes, boutons, champs écrits à même la page et choix d'un
 * objet. Tout est dessiné en « unités de page », agrandies par {@code k} ; une zone cliquable se déclare en dessinant.
 */
public abstract class LivreScreen extends Screen {
    protected static final int INK = 0xFF2C2621, FAINT = 0xFF6E5A40, PALE = 0xFFF0E6CD, MUSTARD = 0xFFD9A441, PENCIL = 0xFF2F4A8C, LINE = 0x55604E38;
    /** Pochoir pour les titres, écriture à la main pour les textes, petites étiquettes imprimées : les polices du profil (F7). */
    protected static final ResourceLocation TITRE = font("profil_pochoir"), TEXTE = font("profil_main_grand"), PETIT = font("profil_texte"),
            CRAYON = font("crayon");
    private static final ResourceLocation BOUTON = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/profil/bouton.png"),
            BOUTON_GRIS = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/profil/bouton_gris.png");
    /** Crayon, flèches et croix, en points de 0,75 unité. */
    protected static final String[] I_EDIT = {".....##", "....###", "...###.", "..###..", ".###...", "###....", "##....."},
            I_LEFT = {"...#", "..##", ".###", "####", ".###", "..##", "...#"}, I_RIGHT = {"#...", "##..", "###.", "####", "###.", "##..", "#..."},
            I_REMOVE = {"##...##", "###.###", ".#####.", "..###..", ".#####.", "###.###", "##...##"};

    /** Zone cliquable de l'image en cours (unités de page). */
    protected record Zone(float x, float y, float w, float h, Runnable action) {}

    protected final int accent, rouge;
    protected final List<Zone> zones = new ArrayList<>();
    protected ItemStack hovered = ItemStack.EMPTY;
    protected String tip;
    protected float mx, my, k = 1F;
    protected int bx, by;
    protected Champ focus;

    // ---- choix d'un objet ----
    private static final int CELL = 19;
    protected Champ search = new Champ("", 40);
    protected boolean everything;
    private int scroll, cols = 7, rows = 8;
    private List<ItemStack> all;
    private List<String> allNames;
    private List<ItemStack> choices = List.of();
    private String choicesFor;

    protected LivreScreen(Component title, int accent, int rouge) {
        super(title);
        this.accent = accent;
        this.rouge = rouge;
    }

    /** La même couleur, un peu plus claire (souris dessus). */
    protected static int clair(int c) {
        int out = c & 0xFF000000;
        for (int s = 0; s <= 16; s += 8) out |= Math.min(255, (c >> s & 255) + 24) << s;
        return out;
    }

    protected static ResourceLocation font(String name) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, name);
    }

    protected static String name(ItemStack stack) {
        return stack.getHoverName().getString();
    }

    /** Sans majuscules ni accents, pour chercher. */
    protected static String plain(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    protected static Component styled(String s, ResourceLocation f) {
        return Component.literal(s).withStyle(st -> st.withFont(f));
    }

    protected float width(String s, ResourceLocation f, float scale) {
        return s.isEmpty() ? 0 : font.getSplitter().stringWidth(styled(s, f)) * scale;
    }

    /** Texte coupé « … » s'il dépasse. */
    protected String fit(String s, ResourceLocation f, float scale, float room) {
        if (width(s, f, scale) <= room + 0.1F) return s;
        int n = s.length();
        while (n > 0 && width(s.substring(0, n) + "…", f, scale) > room) n--;
        return s.substring(0, n).stripTrailing() + "…";
    }

    /** Texte posé sur la ligne {@code base} (les polices TTF ont leur ligne 7 plus bas que le haut, 8,4 pour le crayon). */
    protected void text(GuiGraphics g, String s, ResourceLocation f, float scale, float x, float base, int color) {
        if (s.isEmpty()) return;
        g.pose().pushPose();
        g.pose().translate(x, base - (f == CRAYON ? 8.4F : 7F) * scale, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, styled(s, f), 0, 0, color, false);
        g.pose().popPose();
    }

    /** Texte centré, réduit (jusqu'à 60 %) puis coupé pour tenir. */
    protected void centered(GuiGraphics g, String s, ResourceLocation f, float scale, float cx, float base, float room, int color) {
        float w = width(s, f, scale);
        if (w > room) scale *= Math.max(0.6F, room / w);
        s = fit(s, f, scale, room + 0.5F);
        text(g, s, f, scale, cx - width(s, f, scale) / 2, base, color);
    }

    protected void item(GuiGraphics g, ItemStack stack, float x, float y, float size) {
        if (stack.isEmpty()) return;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size / 16F, size / 16F, 1);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }

    protected static void blit(GuiGraphics g, ResourceLocation t, int x, int y, int w, int h) {
        g.blit(t, x, y, w, h, 0, 0, 1, 1, 1, 1);
    }

    /** Image aux bords transparents (feuille déchirée, ruban...), tournée de {@code angle} degrés autour de son centre. */
    protected static void image(GuiGraphics g, ResourceLocation t, float x, float y, int w, int h, float angle) {
        RenderSystem.enableBlend();
        g.pose().pushPose();
        g.pose().translate(x + w / 2F, y + h / 2F, 0);
        if (angle != 0) g.pose().mulPose(Axis.ZP.rotationDegrees(angle));
        g.pose().translate(-w / 2F, -h / 2F, 0);
        blit(g, t, 0, 0, w, h);
        g.pose().popPose();
        RenderSystem.disableBlend();
    }

    /** Plaque de tôle peinte (68 x 14) : ses quatre coins gardent leur taille, le milieu est coupé ou étiré. */
    private static void plaque(GuiGraphics g, ResourceLocation t, int w, int h) {
        RenderSystem.enableBlend();
        int l = w / 2, u = h / 2, tl = Math.min(34, l), tr = Math.min(34, w - l), tu = Math.min(7, u), tb = Math.min(7, h - u);
        g.blit(t, 0, 0, l, u, 0, 0, tl, tu, 68, 14);
        g.blit(t, l, 0, w - l, u, 68 - tr, 0, tr, tu, 68, 14);
        g.blit(t, 0, u, l, h - u, 0, 14 - tb, tl, tb, 68, 14);
        g.blit(t, l, u, w - l, h - u, 68 - tr, 14 - tb, tr, tb, 68, 14);
        RenderSystem.disableBlend();
    }

    protected void box(GuiGraphics g, int x, int y, int w, int h, boolean on) {
        g.fill(x, y, x + w, y + h, on ? 0x66FFF8E4 : 0x33FFF8E4);
        g.renderOutline(x, y, w, h, on ? accent : LINE);
    }

    protected void caret(GuiGraphics g, float x, float y, int h) {
        if ((Util.getMillis() / 500) % 2 != 0) return;
        g.pose().pushPose();
        g.pose().translate(x, y, 1);
        g.pose().scale(0.7F, 1, 1);
        g.fill(0, 0, 1, h, INK);
        g.pose().popPose();
    }

    /** Bouton de tôle rouillée ; couleur 0 = tôle grise. */
    protected void button(GuiGraphics g, float x, float y, float w, float h, String s, int color, boolean on, Runnable action) {
        boolean over = on && in(x, y, w, h);
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        int iw = Math.round(w), ih = Math.round(h);
        float light = !on ? 0.6F : over ? 1.3F : 1F;
        g.setColor(light, light, light, 1F);
        plaque(g, color == 0 || !on ? BOUTON_GRIS : BOUTON, iw, ih);
        g.setColor(1F, 1F, 1F, 1F);
        float s1 = Math.min(0.85F, h / 14F);
        centered(g, s, PETIT, s1, w / 2, h / 2 + 3.2F * s1, w - 4, on ? PALE : 0x90F0E6CD);
        g.pose().popPose();
        if (on) zone(x, y, w, h, action);
    }

    protected void icon(GuiGraphics g, String[] icon, float cx, float cy, int color) {
        g.pose().pushPose();
        g.pose().translate(cx, cy, 0);
        g.pose().scale(0.75F, 0.75F, 1);
        g.pose().translate(-icon[0].length() / 2F, -icon.length / 2F, 0);
        for (int r = 0; r < icon.length; r++) {
            for (int c = 0; c < icon[r].length(); c++) if (icon[r].charAt(c) == '#') g.fill(c, r, c + 1, r + 1, color);
        }
        g.pose().popPose();
    }

    protected void label(GuiGraphics g, String s, Champ c, int x, int y, int w) {
        text(g, s, PETIT, 0.62F, x, y, FAINT);
        if (focus != c) return;
        String n = c.value().length() + " / " + c.max;
        text(g, n, PETIT, 0.6F, x + w - width(n, PETIT, 0.6F), y, FAINT);
    }

    protected void field(GuiGraphics g, Champ c, ResourceLocation f, float s, int color, int x, int y, int w, int h, int lineH, String hint) {
        box(g, x, y, w, h, focus == c);
        Champ.Mesure m = t -> width(t, f, s);
        int rows = Math.max(1, (h - 3) / lineH);
        float base = lineH == 7 ? 7.3F : 8.6F;
        if (c.value().isEmpty() && focus != c) {
            List<Champ.Ligne> lines = Champ.lignes(hint, w - 6, m);
            for (int l = 0; l < lines.size(); l++) text(g, Champ.texte(hint, lines.get(l)), f, s, x + 3, y + base + l * lineH, 0x907A6B55);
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
            text(g, Champ.texte(c.value(), lines.get(l)), f, s, x + 3, y + base + (l - top) * lineH, color);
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

    protected void tab(GuiGraphics g, float x, float y, float w, String s, boolean on, Runnable action) {
        if (on) {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.fill(0, 0, Math.round(w), 12, MUSTARD);
            g.pose().popPose();
        }
        centered(g, s, TITRE, 0.9F, x + w / 2, y + 9, w - 4, on ? INK : in(x, y, w, 12) ? 0xFFFFFFFF : PALE);
        zone(x, y, w, 12, action);
    }

    protected boolean in(float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    protected void zone(float x, float y, float w, float h, Runnable action) {
        zones.add(new Zone(x, y, w, h, action));
    }

    protected void pageSound() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1F));
    }

    // ---------------------------------------------------------------- choix d'un objet

    protected void openPicker() {
        search = new Champ("", 40);
        choose(false);
    }

    /** Faux : on ne choisit que parmi les objets que le joueur a sur lui, sans onglets. */
    protected boolean offersEverything() {
        return true;
    }

    /** Onglets « sur moi / tous les objets » (voir {@link #offersEverything}), recherche et grille, en (x0, y0) sur {@code w} de large. */
    protected void picker(GuiGraphics g, int x0, int y0, int w, int rows, Consumer<ItemStack> onPick) {
        this.rows = rows;
        cols = w / CELL;
        if (offersEverything()) {
            tab(g, x0 + 1, y0 + 10, 58, "SUR MOI", !everything, () -> choose(false));
            tab(g, x0 + 62, y0 + 10, 73, "TOUS LES OBJETS", everything, () -> choose(true));
        } else {
            text(g, "SUR MOI", TITRE, 0.95F, x0 + 3, y0 + 17.8F, PALE);
        }
        field(g, search, TEXTE, 1F, INK, x0, y0 + 28, w, 12, 7, "Chercher un objet…");
        refreshChoices();
        int max = maxScroll(), y1 = y0 + 44;
        scroll = Math.clamp(scroll, 0, max);
        for (int c = 0; c < cols * rows; c++) {
            int i = scroll * cols + c;
            int x = x0 + (c % cols) * CELL, y = y1 + (c / cols) * CELL;
            boolean full = i < choices.size();
            g.fill(x, y, x + CELL - 1, y + CELL - 1, full && in(x, y, CELL - 1, CELL - 1) ? 0x80D9A441 : 0x22604E38);
            if (!full) continue;
            ItemStack stack = choices.get(i);
            item(g, stack, x + 1, y + 1, 16);
            if (in(x, y, CELL - 1, CELL - 1)) hovered = stack;
            zone(x, y, CELL - 1, CELL - 1, () -> onPick.accept(stack));
        }
        if (max > 0) {
            int h = rows * CELL, bar = Math.max(10, h * rows / (max + rows)), top = y1 + (h - bar) * scroll / max;
            g.fill(x0 + w, y1, x0 + w + 2, y1 + h, 0x33604E38);
            g.fill(x0 + w, top, x0 + w + 2, top + bar, accent);
        }
        if (choices.isEmpty()) {
            centered(g, everything || !search.value().isEmpty() ? "Rien à ce nom." : "Tu n'as rien sur toi.", TEXTE, 1.1F, x0 + w / 2F, y0 + 100, w, FAINT);
        }
    }

    private void choose(boolean all) {
        everything = all;
        scroll = 0;
        choicesFor = null;
    }

    protected void scrollPicker(int by) {
        scroll = Math.clamp(scroll + by, 0, maxScroll());
    }

    private int maxScroll() {
        return Math.max(0, (choices.size() + cols - 1) / cols - rows);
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
}
