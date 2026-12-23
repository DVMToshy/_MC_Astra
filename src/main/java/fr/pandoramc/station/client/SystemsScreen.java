package fr.pandoramc.station.client;

import java.util.List;

import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;

/**
 * Menu Systèmes (F6 › Systèmes) : une tuile par système du serveur. Items ouvre l'éditeur
 * des items ; les systèmes pas encore faits affichent un petit message d'erreur.
 * Pour ajouter un système : une ligne dans {@link #SYSTEMS}.
 */
public class SystemsScreen extends Screen {
    private static final int W = 310;
    private static final int PAD = 11;
    private static final int GAP = 6;
    private static final int TILE_W = (W - 2 * PAD - 2 * GAP) / 3;
    private static final int TILE_H = 70;
    private static final int HEAD = 34;
    private static final int VIEW_H = 2 * TILE_H + GAP;
    private static final int H = HEAD + 10 + VIEW_H + 10;
    private static final int TOAST_MS = 2600;

    private record Sys(String name, String desc, String icon, int color, boolean soon) {}

    private static final List<Sys> SYSTEMS = List.of(
            new Sys("Items", "Objets, armes, outils", "items", 0xFF8A65, false),
            new Sys("Nourriture", "Plats, nutrition, péremption", "nourriture", 0xFFB340, false),
            new Sys("Loot", "Catégories et fouille", "loot", 0xFFD60A, false),
            new Sys("Mob", "Monstres, vie, dégâts", "mob", 0xFF6B6B, false),
            new Sys("Médical", "Soins, blessures, saignement", "medical", 0x4CD9C0, false),
            new Sys("Blessure", "Marques et saignement", "blessure", 0xFF6E8C, false),
            new Sys("Craft Arme", "Fabrication des armes", "craft_arm", 0xA0B4CD, false),
            new Sys("Craft Composant", "Pièces des armes", "craft_comp", 0xA0B4CD, false),
            new Sys("PNJ", "Marchands et tenues", "pnj", 0x5AC8FA, false),
            new Sys("Faction", "Générateurs, noms, réglages", "faction", 0xFF6B6B, false),
            new Sys("Craft", "Recettes et machines", "craft", 0x5FD38A, false),
            new Sys("Flore", "Pousse et cueillette", "flore", 0xA6D85A, false),
            new Sys("Drogue", "Effets et machines", "labo", 0x8E6BFF, false),
            new Sys("Agriculture", "Bacs, plantes, arrosage", "agriculture", 0x7BD88F, false),
            new Sys("Immobilier", "Biens, agents et photos", "immobilier", 0x8FB4E8, false),
            new Sys("Ambiance", "Météo, sons, lumière", "ambiance", 0xC7B3FF, false));

    private final Screen parent;
    private final long openedAt = Util.getMillis();
    private int scroll = 0;
    private long toastAt = -TOAST_MS;
    private String toastTitle = "";
    private String toastSub = "";

    public SystemsScreen(Screen parent) {
        super(Component.literal("Systèmes"));
        this.parent = parent;
    }

    static ResourceLocation icon(String name) {
        return ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/systemes/" + name + ".png");
    }

    private int x0() {
        return (width - W) / 2;
    }

    private int y0() {
        return Math.max(4, (height - H) / 2 - 10);
    }

    private int viewTop() {
        return y0() + HEAD + 10;
    }

    private int tiles() {
        return SYSTEMS.size() + 1; // + la tuile « + »
    }

    private int maxScroll() {
        int rows = (tiles() + 2) / 3;
        return Math.max(0, rows * (TILE_H + GAP) - GAP - VIEW_H);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Font font = this.font;
        int x0 = x0(), y0 = y0();
        float appear = Math.min(1F, (Util.getMillis() - openedAt) / 180F);
        g.pose().pushPose();
        g.pose().translate(0, (1F - appear) * 6F, 0);

        Ui.smoothRound(g, x0, y0, W, H, 9, 0xD8141619);
        g.drawString(font, Ui.modernTitle("Systèmes"), x0 + PAD + 2, y0 + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern("Choisis ce que tu veux régler"), x0 + PAD + 2, y0 + 21, 0xFFA2A6AD, false);
        // Croix de fermeture : icône centrée au pixel près dans un bouton de 20 px.
        boolean closeHover = in(mouseX, mouseY, x0 + W - PAD - 20, y0 + 7, 20, 20);
        Ui.smoothRound(g, x0 + W - PAD - 20, y0 + 7, 20, 20, 5, closeHover ? 0x33FFFFFF : 0x18FFFFFF);
        Ui.icon(g, icon("fermer"), x0 + W - PAD - 15, y0 + 12, 10);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);

        int top = viewTop();
        g.enableScissor(x0 + PAD - 2, top - 2, x0 + W - PAD + 2, top + VIEW_H + 2);
        for (int i = 0; i < tiles(); i++) {
            int tx = x0 + PAD + (i % 3) * (TILE_W + GAP);
            int ty = top + (i / 3) * (TILE_H + GAP) - scroll;
            boolean hover = in(mouseX, mouseY, tx, ty, TILE_W, TILE_H) && in(mouseX, mouseY, x0, top, W, VIEW_H);
            if (i == SYSTEMS.size()) {
                Ui.smoothRound(g, tx, ty, TILE_W, TILE_H, 7, hover ? 0x14FFFFFF : 0x08FFFFFF);
                Ui.dashed(g, tx + 2, ty + 2, TILE_W - 4, TILE_H - 4, hover ? 0x70FFFFFF : 0x40FFFFFF);
                Ui.icon(g, icon("plus"), tx + TILE_W / 2 - 9, ty + TILE_H / 2 - 9, 18);
                continue;
            }
            Sys s = SYSTEMS.get(i);
            Ui.smoothRound(g, tx, ty, TILE_W, TILE_H, 7, hover ? 0x26FFFFFF : 0x14FFFFFF);
            Ui.smoothRound(g, tx + 8, ty + 8, 22, 22, 6, Ui.alpha(s.color(), 0.2F));
            Ui.icon(g, icon(s.icon()), tx + 11, ty + 11, 16);
            if (s.soon()) {
                Component soon = Ui.modernBold("À venir");
                int pw = font.width(soon) + 8;
                Ui.smoothRound(g, tx + TILE_W - pw - 6, ty + 8, pw, 11, 5, 0x22FFFFFF);
                g.drawString(font, soon, tx + TILE_W - pw - 2, ty + 10, 0xFFD5D7DB, false);
            }
            g.drawString(font, Ui.modernBig(s.name()), tx + 8, ty + TILE_H - 24, Ui.TEXT, false);
            g.drawString(font, Ui.modern(fit(font, s.desc(), TILE_W - 24)), tx + 8, ty + TILE_H - 12, 0xFFA8ACB3, false);
            g.drawString(font, Ui.modernBold("›"), tx + TILE_W - 10 + (hover ? 1 : 0), ty + TILE_H - 16, hover ? Ui.TEXT : 0xFF6E727A, false);
        }
        g.disableScissor();
        if (maxScroll() > 0) {
            int barH = Math.max(12, VIEW_H * VIEW_H / (VIEW_H + maxScroll()));
            int barY = top + (VIEW_H - barH) * scroll / maxScroll();
            g.fill(x0 + W - 5, barY, x0 + W - 3, barY + barH, 0x50FFFFFF);
        }
        g.pose().popPose();
        renderToast(g, x0 + W / 2, y0 + H + 6);
    }

    private void renderToast(GuiGraphics g, int cx, int y) {
        long age = Util.getMillis() - toastAt;
        if (age >= TOAST_MS) return;
        float a = age < 150 ? age / 150F : age > TOAST_MS - 300 ? (TOAST_MS - age) / 300F : 1F;
        if (a < 0.05F) return;
        Component title = Ui.modernBold(toastTitle);
        Component sub = Ui.modern(toastSub);
        int w = Math.max(font.width(title), font.width(sub)) + 34;
        int x = cx - w / 2;
        float lift = (1F - Math.min(1F, age / 150F)) * 4F;
        g.pose().pushPose();
        g.pose().translate(0, lift, 0);
        Ui.smoothRound(g, x, y, w, 26, 7, Ui.alpha(0x1E1517, 0.94F * a));
        Ui.smoothRound(g, x + 7, y + 6, 14, 14, 7, Ui.alpha(0xFF453A, 0.28F * a));
        Ui.icon(g, icon("alerte"), x + 8, y + 7, 12);
        g.drawString(font, title, x + 26, y + 5, Ui.alpha(0xFFFFFF, Math.max(0.1F, a)), false);
        g.drawString(font, sub, x + 26, y + 15, Ui.alpha(0xB0B3B9, Math.max(0.1F, a)), false);
        g.pose().popPose();
    }

    private void toast(String title, String sub) {
        toastTitle = title;
        toastSub = sub;
        toastAt = Util.getMillis();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x0 = x0(), y0 = y0(), top = viewTop();
        if (button == 0 && in(mouseX, mouseY, x0 + W - PAD - 20, y0 + 7, 20, 20)) {
            click();
            onClose();
            return true;
        }
        if (button == 0 && in(mouseX, mouseY, x0, top, W, VIEW_H)) {
            for (int i = 0; i < tiles(); i++) {
                int tx = x0 + PAD + (i % 3) * (TILE_W + GAP);
                int ty = top + (i / 3) * (TILE_H + GAP) - scroll;
                if (!in(mouseX, mouseY, tx, ty, TILE_W, TILE_H)) continue;
                click();
                if (i == SYSTEMS.size()) {
                    toast("Aucun autre système pour l’instant", "D’autres arrivent bientôt.");
                } else if (SYSTEMS.get(i).name().equals("Items")) {
                    minecraft.setScreen(new ItemsScreen(this));
                } else if (SYSTEMS.get(i).name().equals("Nourriture")) {
                    minecraft.setScreen(new NourritureScreen(this));
                } else if (SYSTEMS.get(i).name().equals("Loot")) {
                    minecraft.setScreen(new LootScreen(this));
                } else if (SYSTEMS.get(i).name().equals("Mob")) {
                    minecraft.setScreen(new MobScreen(this));
                } else if (SYSTEMS.get(i).name().equals("Médical")) {
                    minecraft.setScreen(new MedicalScreen(this, MedicalScreen.BLESSURES));
                } else if (SYSTEMS.get(i).name().equals("Blessure")) {
                    minecraft.setScreen(new MedicalScreen(this, MedicalScreen.SAIGNEMENT));
                } else if (SYSTEMS.get(i).name().equals("PNJ")) {
                    minecraft.setScreen(new MerchantSystemScreen(this));
                } else if (SYSTEMS.get(i).name().equals("Craft Arme")) {
                    minecraft.setScreen(new fr.pandoramc.armes.client.ArmurerieAdminScreen(this));
                } else if (SYSTEMS.get(i).name().equals("Craft Composant")) {
                    minecraft.setScreen(new ComposantsAdminScreen(this));
                } else if (SYSTEMS.get(i).name().equals("Flore")) {
                    minecraft.setScreen(new FloreScreen(this));
                } else if (SYSTEMS.get(i).name().equals("Drogue")) {
                    minecraft.setScreen(new DrogueScreen(this));
                } else if (SYSTEMS.get(i).name().equals("Agriculture")) {
                    minecraft.setScreen(new AgricultureScreen(this));
                } else if (SYSTEMS.get(i).name().equals("Immobilier")) {
                    minecraft.setScreen(new ImmobilierAdminScreen(this, true));
                } else if (SYSTEMS.get(i).name().equals("Faction")) {
                    minecraft.setScreen(new FactionAdminScreen(this));
                } else {
                    toast("Système « " + SYSTEMS.get(i).name() + " » pas encore disponible", "Il arrive dans une prochaine mise à jour.");
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Math.clamp(scroll - (int) Math.round(scrollY * 20), 0, maxScroll());
        return true;
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** Coupe le texte avec « … » pour qu'il tienne dans {@code max} pixels (police moderne). */
    static String fit(Font font, String text, int max) {
        if (font.width(Ui.modern(text)) <= max) return text;
        String s = text;
        while (!s.isEmpty() && font.width(Ui.modern(s + "…")) > max) s = s.substring(0, s.length() - 1);
        return s + "…";
    }
}
