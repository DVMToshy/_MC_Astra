package fr.pandoramc.station.client;

import java.util.List;
import java.util.function.UnaryOperator;

import fr.pandoramc.armes.client.ArmurerieAdminScreen;
import fr.pandoramc.atelier.Atelier;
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
 * La tuile Craft ouvre le même menu avec les tuiles de {@link #CRAFTS}.
 * Pour ajouter un système : une ligne dans {@link #SYSTEMS} ; un craft : une ligne dans {@link #CRAFTS}.
 */
public class SystemsScreen extends Screen {
    private static final int W = 310;
    private static final int PAD = 11;
    private static final int GAP = 6;
    private static final int TILE_W = (W - 2 * PAD - 2 * GAP) / 3;
    private static final int TILE_H = 70;
    private static final int HEAD = 34;
    private static final int TOAST_MS = 2600;

    /** {@code icon} : un dessin du menu, ou « bloc: » et le bloc montré ; {@code open} : écran ouvert par la tuile (il reçoit ce menu comme parent), ou null si pas encore fait. */
    private record Sys(String name, String desc, String icon, int color, UnaryOperator<Screen> open) {}

    /** Tous les crafts, rangés dans la tuile Craft. */
    private static final List<Sys> CRAFTS = List.of(
            new Sys("Craft Arme", "Fabrication des armes", "craft_arm", 0xA0B4CD, ArmurerieAdminScreen::new),
            new Sys("Craft Composant", "Pièces des armes", "craft_comp", 0xA0B4CD, ComposantsAdminScreen::new),
            new Sys("Tables de craft", null, "bloc:etabli_menuisier", 0xC9A06A, TablesAdminScreen::new),
            new Sys("Désassemblage", "Réussite, pièces récupérées", "bloc:table_de_desassemblage", 0x9FB06A, DemontageAdminScreen::new));

    /** Sous-titre d'une tuile ; pour les tables de craft : combien de crafts en tout. */
    private static String desc(Sys s) {
        if (s.desc() != null) return s.desc();
        int n = 0;
        for (Atelier.Dossier d : Atelier.Dossier.CRAFTS) n += Atelier.recettes(d).size();
        return n == 0 ? "Aucun craft" : n == 1 ? "1 craft" : n + " crafts";
    }

    private static final List<Sys> SYSTEMS = List.of(
            new Sys("Items", "Objets, armes, outils", "items", 0xFF8A65, ItemsScreen::new),
            new Sys("Nourriture", "Plats, nutrition, péremption", "nourriture", 0xFFB340, NourritureScreen::new),
            new Sys("Loot", "Catégories et fouille", "loot", 0xFFD60A, LootScreen::new),
            new Sys("Mob", "Monstres, vie, dégâts", "mob", 0xFF6B6B, MobScreen::new),
            new Sys("Médical", "Soins, blessures, saignement", "medical", 0x4CD9C0, p -> new MedicalScreen(p, MedicalScreen.BLESSURES)),
            new Sys("Blessure", "Marques et saignement", "blessure", 0xFF6E8C, p -> new MedicalScreen(p, MedicalScreen.SAIGNEMENT)),
            new Sys("Vêtements", "Armures, armes, dégâts", "vetements", 0xFFD60A, VetementsScreen::new),
            new Sys("Armes", "Impacts, arc à poulies", "craft_arm", 0xA0B4CD, p -> new AgricultureScreen(p, "Armes", fr.pandoramc.armes.Impacts.PAGE)),
            new Sys("PNJ", "Marchands et tenues", "pnj", 0x5AC8FA, MerchantSystemScreen::new),
            new Sys("Faction", "Générateurs, noms, réglages", "faction", 0xFF6B6B, FactionAdminScreen::new),
            new Sys("Craft", "Armes, composants, tables", "craft", 0x5FD38A, p -> new SystemsScreen(p, "Craft", "Choisis le craft à régler", CRAFTS)),
            new Sys("Flore", "Pousse et cueillette", "flore", 0xA6D85A, FloreScreen::new),
            new Sys("Drogue", "Effets et machines", "labo", 0x8E6BFF, DrogueScreen::new),
            new Sys("Agriculture", "Bacs, plantes, arrosage", "agriculture", 0x7BD88F, AgricultureScreen::new),
            new Sys("Eau", "Récupérer, rendre potable", "eau", 0x5AC8FA, p -> new AgricultureScreen(p, "Eau", fr.pandoramc.eau.Machine.PAGE)),
            new Sys("Pêche", "Poissons, cannes, records", "peche", 0x4FB3E8, p -> new AgricultureScreen(p, "Pêche", fr.pandoramc.peche.Peche.PAGE)),
            new Sys("Immobilier", "Biens, agents et photos", "immobilier", 0x8FB4E8, p -> new ImmobilierAdminScreen(p, true)),
            new Sys("Ambiance", "Météo, brume, neige, ciel", "ambiance", 0xC7B3FF, AmbianceScreen::new),
            new Sys("Spawn", "Lieux de départ", "spawn", 0x7BD88F, SpawnScreen::new));

    private final Screen parent;
    private final String subtitle;
    private final List<Sys> systems;
    /** Menu principal : tuile « + » à la fin. Sinon sous-menu, avec une flèche de retour. */
    private final boolean root;
    private final long openedAt = Util.getMillis();
    private int scroll = 0;
    private long toastAt = -TOAST_MS;
    private String toastTitle = "";
    private String toastSub = "";

    public SystemsScreen(Screen parent) {
        this(parent, "Systèmes", "Choisis ce que tu veux régler", SYSTEMS);
    }

    private SystemsScreen(Screen parent, String title, String subtitle, List<Sys> systems) {
        super(Component.literal(title));
        this.parent = parent;
        this.subtitle = subtitle;
        this.systems = systems;
        this.root = systems == SYSTEMS;
    }

    static ResourceLocation icon(String name) {
        return ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/systemes/" + name + ".png");
    }

    private int x0() {
        return (width - W) / 2;
    }

    private int y0() {
        return Math.max(4, (height - h()) / 2 - 10);
    }

    private int viewTop() {
        return y0() + HEAD + 10;
    }

    private int tiles() {
        return systems.size() + (root ? 1 : 0); // + la tuile « + »
    }

    private int rows() {
        return (tiles() + 2) / 3;
    }

    /** Hauteur visible des tuiles : deux rangées au plus. */
    private int viewH() {
        return Math.min(2, rows()) * (TILE_H + GAP) - GAP;
    }

    private int h() {
        return HEAD + 10 + viewH() + 10;
    }

    private int maxScroll() {
        return Math.max(0, rows() * (TILE_H + GAP) - GAP - viewH());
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

        Ui.smoothRound(g, x0, y0, W, h(), 9, 0xD8141619);
        int titleX = x0 + PAD + 2;
        if (!root) {
            boolean backHover = in(mouseX, mouseY, x0 + PAD, y0 + 7, 20, 20);
            Ui.smoothRound(g, x0 + PAD, y0 + 7, 20, 20, 5, backHover ? 0x33FFFFFF : 0x18FFFFFF);
            Ui.icon(g, icon("retour"), x0 + PAD + 5, y0 + 12, 10);
            titleX = x0 + PAD + 27;
        }
        g.drawString(font, Ui.modernTitle(title.getString()), titleX, y0 + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern(subtitle), titleX, y0 + 21, 0xFFA2A6AD, false);
        // Croix de fermeture : icône centrée au pixel près dans un bouton de 20 px.
        boolean closeHover = in(mouseX, mouseY, x0 + W - PAD - 20, y0 + 7, 20, 20);
        Ui.smoothRound(g, x0 + W - PAD - 20, y0 + 7, 20, 20, 5, closeHover ? 0x33FFFFFF : 0x18FFFFFF);
        Ui.icon(g, icon("fermer"), x0 + W - PAD - 15, y0 + 12, 10);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);

        int top = viewTop();
        g.enableScissor(x0 + PAD - 2, top - 2, x0 + W - PAD + 2, top + viewH() + 2);
        for (int i = 0; i < tiles(); i++) {
            int tx = x0 + PAD + (i % 3) * (TILE_W + GAP);
            int ty = top + (i / 3) * (TILE_H + GAP) - scroll;
            boolean hover = in(mouseX, mouseY, tx, ty, TILE_W, TILE_H) && in(mouseX, mouseY, x0, top, W, viewH());
            if (i == systems.size()) {
                Ui.smoothRound(g, tx, ty, TILE_W, TILE_H, 7, hover ? 0x14FFFFFF : 0x08FFFFFF);
                Ui.dashed(g, tx + 2, ty + 2, TILE_W - 4, TILE_H - 4, hover ? 0x70FFFFFF : 0x40FFFFFF);
                Ui.icon(g, icon("plus"), tx + TILE_W / 2 - 9, ty + TILE_H / 2 - 9, 18);
                continue;
            }
            Sys s = systems.get(i);
            Ui.smoothRound(g, tx, ty, TILE_W, TILE_H, 7, hover ? 0x26FFFFFF : 0x14FFFFFF);
            Ui.smoothRound(g, tx + 8, ty + 8, 22, 22, 6, Ui.alpha(s.color(), 0.2F));
            if (s.icon().startsWith("bloc:")) g.renderItem(ItemPicker.stack("pandoramc:" + s.icon().substring(5)), tx + 11, ty + 11);
            else Ui.icon(g, icon(s.icon()), tx + 11, ty + 11, 16);
            g.drawString(font, Ui.modernBig(s.name()), tx + 8, ty + TILE_H - 24, Ui.TEXT, false);
            g.drawString(font, Ui.modern(fit(font, desc(s), TILE_W - 24)), tx + 8, ty + TILE_H - 12, 0xFFA8ACB3, false);
            g.drawString(font, Ui.modernBold("›"), tx + TILE_W - 10 + (hover ? 1 : 0), ty + TILE_H - 16, hover ? Ui.TEXT : 0xFF6E727A, false);
        }
        g.disableScissor();
        if (maxScroll() > 0) {
            int barH = Math.max(12, viewH() * viewH() / (viewH() + maxScroll()));
            int barY = top + (viewH() - barH) * scroll / maxScroll();
            g.fill(x0 + W - 5, barY, x0 + W - 3, barY + barH, 0x50FFFFFF);
        }
        g.pose().popPose();
        renderToast(g, x0 + W / 2, y0 + h() + 6);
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
        if (button == 0 && !root && in(mouseX, mouseY, x0 + PAD, y0 + 7, 20, 20)) {
            click();
            onClose();
            return true;
        }
        if (button == 0 && in(mouseX, mouseY, x0, top, W, viewH())) {
            for (int i = 0; i < tiles(); i++) {
                int tx = x0 + PAD + (i % 3) * (TILE_W + GAP);
                int ty = top + (i / 3) * (TILE_H + GAP) - scroll;
                if (!in(mouseX, mouseY, tx, ty, TILE_W, TILE_H)) continue;
                click();
                if (i == systems.size()) {
                    toast("Aucun autre système pour l’instant", "D’autres arrivent bientôt.");
                } else if (systems.get(i).open() != null) {
                    minecraft.setScreen(systems.get(i).open().apply(this));
                } else {
                    toast("Système « " + systems.get(i).name() + " » pas encore disponible", "Il arrive dans une prochaine mise à jour.");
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
