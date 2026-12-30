package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;

import fr.pandoramc.personnage.client.PersonnageScreen;
import fr.pandoramc.content.SafeAdmin;
import fr.pandoramc.content.client.ClientSafes;
import fr.pandoramc.content.client.KeypadScreen;
import fr.pandoramc.staff.ClientStaff;
import fr.pandoramc.staff.Grade;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu F6 : petit panneau transparent en haut à gauche (style du modèle envoyé par Ethan).
 * Il s'ouvre sur « Menu &lt;grade&gt; » : mode staff,
 * actions personnelles (créateur de personnage), gestion des joueurs, du serveur, reports,
 * paramètres. Gestion du serveur › Coffres-forts liste tous les coffres-forts : le staff peut
 * changer ou retirer leur code et s'y téléporter.
 */
public class AdminScreen extends Screen {
    private static final int X = 6;
    private static final int Y = 6;
    private static final int W = 138;
    /** Les pages des coffres-forts sont plus larges (position et état du code sur chaque ligne). */
    private static final int W_WIDE = 184;
    private static final int HEAD_H = 16;
    private static final int STRIP = 2;
    private static final int ROW_H = 15;
    private static final int SUB_ROW_H = 22;
    private static final int PAD = 3;

    // Bleu ardoise transparent ; la ligne choisie est teintée de vert.
    private static final int HEADER = 0xC8283248;
    private static final int STRIP_COLOR = 0xC81E283A;
    private static final int BODY = 0xA8343E54;
    private static final int GREEN = 0xFF5FD39A;
    private static final int GREY = 0xFF9AA3B0;

    private static final ResourceLocation ICON_ADMIN = icon("shield");
    private static final ResourceLocation ICON_PERSON = icon("person");
    private static final ResourceLocation ICON_PEOPLE = icon("people");
    private static final ResourceLocation ICON_SERVER = icon("server");
    private static final ResourceLocation ICON_FLAG = icon("flag");
    private static final ResourceLocation ICON_SETTINGS = icon("settings");
    private static final ResourceLocation ICON_BACK = icon("back");
    private static final ResourceLocation ICON_SAFE = icon("safe");
    private static final ResourceLocation ICON_KEY = icon("key");
    private static final ResourceLocation ICON_REMOVE = icon("remove");
    private static final ResourceLocation ICON_PIN = icon("pin");
    private static final ResourceLocation ICON_SYSTEMS = icon("systemes");

    private enum Page { ADMIN, PERSONAL, SERVER, SAFES, SAFE }

    /**
     * {@code toggle} : null pour un bouton normal, sinon l'état de l'interrupteur.
     * {@code badge} : petit texte à droite (avec un point de couleur), ou null. {@code action} null : ligne grisée.
     */
    private record Row(ResourceLocation icon, String label, String sub, Boolean toggle, Runnable action,
                       String badge, int badgeColor) {
        Row(ResourceLocation icon, String label, Runnable action) {
            this(icon, label, null, null, action, null, 0);
        }

        Row(ResourceLocation icon, String label, String sub, Runnable action) {
            this(icon, label, sub, null, action, null, 0);
        }

        boolean enabled() {
            return action != null;
        }
    }

    private final int targetId;
    private final String targetName;
    private long openedAt = Util.getMillis();
    private Page page = Page.ADMIN;
    private int selected = 0;
    /** Première ligne affichée quand la liste dépasse de l'écran. */
    private int scroll = 0;
    /** Coffre ouvert sur la page SAFE, et sa ligne dans la liste (pour y revenir). */
    private GlobalPos safe;
    private int safeRow;

    /** {@code targetId} &lt; 0 : aucun PNJ visé. */
    public AdminScreen(int targetId, String targetName) {
        super(Component.literal("Menu"));
        this.targetId = targetId;
        this.targetName = targetName;
    }

    private static ResourceLocation icon(String name) {
        return ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/menu/" + name + ".png");
    }

    /** Grade affiché : celui reçu du serveur, ou administrateur pour un OP sans grade. */
    private Grade grade() {
        // Le serveur envoie déjà ADMINISTRATEUR pour un vrai OP (en LAN, le niveau OP du client ne veut rien dire).
        return ClientStaff.grade;
    }

    private int panelW() {
        return page == Page.SAFES || page == Page.SAFE ? W_WIDE : W;
    }

    private String title() {
        return switch (page) {
            case ADMIN -> grade() == Grade.AUCUN ? "Menu staff" : "Menu " + grade().label.toLowerCase(java.util.Locale.ROOT);
            case PERSONAL -> "Actions personnelles";
            case SERVER -> "Gestion du serveur";
            case SAFES -> "Coffres et digicodes";
            case SAFE -> {
                SafeAdmin.Entry entry = safeEntry();
                String quoi = entry != null && entry.digicode() ? "Digicode" : "Coffre";
                yield entry == null || !entry.hasOwner() ? quoi + " sans propriétaire" : quoi + " de " + entry.owner();
            }
        };
    }

    private List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        switch (page) {
            case ADMIN -> {
                rows.add(new Row(ICON_ADMIN, "Activer le mode staff", null, ClientStaff.staffMode,
                        () -> ClientStaff.staffMode = !ClientStaff.staffMode, null, 0));
                rows.add(new Row(ICON_SYSTEMS, "Systèmes", "Items, nourriture, PNJ…", () -> minecraft.setScreen(new SystemsScreen(this))));
                rows.add(new Row(ICON_PERSON, "Actions personnelles", () -> open(Page.PERSONAL, 0)));
                rows.add(new Row(ICON_PEOPLE, "Gestion des joueurs", () -> {}));
                rows.add(new Row(ICON_PERSON, "Profils des joueurs", "Tous ceux qui sont déjà venus",
                        () -> minecraft.setScreen(new fr.pandoramc.profil.client.JoueursScreen(this))));
                rows.add(new Row(ICON_SERVER, "Gestion du serveur", () -> open(Page.SERVER, 0)));
                rows.add(new Row(ICON_FLAG, "Suivi des reports", () -> {}));
                rows.add(new Row(ICON_SETTINGS, "Paramètres", () -> {}));
            }
            case PERSONAL -> {
                String sub = targetId >= 0 ? "Pour " + targetName : "Regarde un PNJ ou un bandit avant F6";
                rows.add(new Row(ICON_PERSON, "Créateur de personnage", sub, () -> minecraft.setScreen(
                        new PersonnageScreen(this, SkinTarget.entity(targetId, targetName)))));
                // Admins : toutes les recettes dans le carnet de recettes de son inventaire.
                if (fr.pandoramc.staff.ClientStaff.grade == fr.pandoramc.staff.Grade.ADMINISTRATEUR) {
                    rows.add(new Row(ICON_KEY, "Débloquer les recettes", "Carnet de ton inventaire",
                            () -> PacketDistributor.sendToServer(new fr.pandoramc.carnet.Carnet.UnlockAllPayload())));
                }
            }
            case SERVER -> {
                List<SafeAdmin.Entry> safes = ClientSafes.safes;
                String sub = safes == null ? "Chargement…"
                        : safes.size() + (safes.size() > 1 ? " posés" : " posé");
                rows.add(new Row(ICON_SAFE, "Coffres et digicodes", sub, () -> open(Page.SAFES, 0)));
            }
            case SAFES -> {
                List<SafeAdmin.Entry> safes = ClientSafes.safes;
                if (safes == null) {
                    rows.add(new Row(ICON_SAFE, "Chargement…", null));
                } else if (safes.isEmpty()) {
                    rows.add(new Row(ICON_SAFE, "Aucun coffre ni digicode posé", null));
                } else {
                    for (int i = 0; i < safes.size(); i++) {
                        SafeAdmin.Entry entry = safes.get(i);
                        int row = i;
                        rows.add(new Row(entry.digicode() ? ICON_KEY : ICON_SAFE, entry.owner(), where(entry.pos()), null, () -> openSafe(entry.pos(), row),
                                entry.code() ? "Code défini" : "Sans code", entry.code() ? GREEN : GREY));
                    }
                }
            }
            case SAFE -> {
                SafeAdmin.Entry entry = safeEntry();
                if (entry == null) {
                    rows.add(new Row(ICON_SAFE, "Il n'existe plus", null));
                } else {
                    GlobalPos at = entry.pos();
                    rows.add(new Row(ICON_KEY, "Changer le code", entry.code() ? "Un code est défini" : "Aucun code",
                            () -> KeypadScreen.openAdmin(this, at)));
                    String sub = entry.hasOwner() ? entry.owner() + " en choisira un nouveau" : "Le prochain à l'ouvrir le choisira";
                    Runnable clear = () -> PacketDistributor.sendToServer(new SafeAdmin.ActionPayload(at, SafeAdmin.CLEAR_CODE, ""));
                    rows.add(new Row(ICON_REMOVE, "Retirer le code", sub, entry.code() ? clear : null));
                    rows.add(new Row(ICON_PIN, "Se téléporter", where(at), () -> {
                        PacketDistributor.sendToServer(new SafeAdmin.ActionPayload(at, SafeAdmin.TELEPORT, ""));
                        onClose();
                    }));
                }
            }
        }
        return rows;
    }

    private SafeAdmin.Entry safeEntry() {
        List<SafeAdmin.Entry> safes = ClientSafes.safes;
        if (safes == null || safe == null) return null;
        for (SafeAdmin.Entry entry : safes) if (entry.pos().equals(safe)) return entry;
        return null;
    }

    private void openSafe(GlobalPos pos, int row) {
        safe = pos;
        safeRow = row;
        open(Page.SAFE, 0);
    }

    /** « x, y, z · Monde normal » */
    private static String where(GlobalPos pos) {
        BlockPos p = pos.pos();
        String dimension = switch (pos.dimension().location().toString()) {
            case "minecraft:overworld" -> "Monde normal";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "End";
            default -> pos.dimension().location().getPath();
        };
        return p.getX() + ", " + p.getY() + ", " + p.getZ() + " · " + dimension;
    }

    private void open(Page next, int select) {
        page = next;
        selected = select;
        scroll = 0;
        openedAt = Util.getMillis();
        // La liste des coffres vient du serveur : on la redemande à chaque fois.
        if (next == Page.SERVER || next == Page.SAFES) PacketDistributor.sendToServer(new SafeAdmin.ListRequestPayload());
        ensureVisible(rows());
    }

    /** Une ligne avec un sous-titre est un peu plus haute. */
    private static int rowH(Row row) {
        return row.sub() != null ? SUB_ROW_H : ROW_H;
    }

    /** Place pour les lignes sous l'en-tête, sans sortir de l'écran. */
    private int room() {
        return Math.max(ROW_H, height - Y - 6 - HEAD_H - STRIP - 2 * PAD);
    }

    /** Fin (exclue) des lignes affichées à partir de {@code from}. */
    private int end(List<Row> rows, int from) {
        int h = 0;
        int i = from;
        while (i < rows.size() && h + rowH(rows.get(i)) <= room()) h += rowH(rows.get(i++));
        return Math.max(i, Math.min(from + 1, rows.size()));
    }

    private int maxScroll(List<Row> rows) {
        int s = 0;
        while (s < rows.size() - 1 && end(rows, s) < rows.size()) s++;
        return s;
    }

    private void ensureVisible(List<Row> rows) {
        if (selected < scroll) scroll = selected;
        while (scroll < selected && selected >= end(rows, scroll)) scroll++;
        scroll = Math.clamp(scroll, 0, maxScroll(rows));
    }

    /** Petite entrée en glissant depuis la gauche. */
    private float slide() {
        float t = Math.min(1F, (Util.getMillis() - openedAt) / 160F);
        float ease = 1F - (1F - t) * (1F - t) * (1F - t);
        return (1F - ease) * -12F;
    }

    /** Pas de voile sombre : le jeu reste visible derrière le menu. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (page == Page.SAFE && ClientSafes.safes != null && safeEntry() == null) open(Page.SAFES, 0); // coffre disparu
        List<Row> rows = rows();
        selected = Math.clamp(selected, 0, rows.size() - 1);
        scroll = Math.clamp(scroll, 0, maxScroll(rows));
        int last = end(rows, scroll);
        int w = panelW();
        int h = HEAD_H + STRIP + PAD + PAD;
        for (int i = scroll; i < last; i++) h += rowH(rows.get(i));
        int dx = Math.round(slide());
        int x0 = X + dx;
        int mx = mouseX;

        // Fond transparent : en-tête plus sombre, fine bande, corps (sans superposer les couleurs).
        g.enableScissor(x0, Y, x0 + w, Y + HEAD_H);
        Ui.smoothRound(g, x0, Y, w, h, 5, HEADER);
        g.disableScissor();
        g.fill(x0, Y + HEAD_H, x0 + w, Y + HEAD_H + STRIP, STRIP_COLOR);
        g.enableScissor(x0, Y + HEAD_H + STRIP, x0 + w, Y + h);
        Ui.smoothRound(g, x0, Y, w, h, 5, BODY);
        g.disableScissor();

        // En-tête : retour, titre, position dans la liste.
        int tx = x0 + 7;
        if (page != Page.ADMIN) {
            boolean overBack = over(mx, mouseY, x0 + 3, Y + 3, 11, 11);
            if (overBack) Ui.smoothRound(g, x0 + 3, Y + 3, 11, 11, 3, 0x24FFFFFF);
            Ui.icon(g, ICON_BACK, x0 + 5, Y + 5, 7);
            tx = x0 + 16;
        }
        Component count = Ui.modern((selected + 1) + "/" + rows.size());
        int countX = x0 + w - 7 - font.width(count);
        g.drawString(font, Ui.modernBig(fit(title(), countX - 4 - tx, true)), tx, Y + 4, 0xFFFFFFFF, false);
        g.drawString(font, count, countX, Y + 3, 0x80FFFFFF, false);

        // Lignes séparées par un trait sombre ; la ligne choisie est teintée de vert.
        int rx = x0 + PAD;
        int rw = w - 2 * PAD;
        int ry = Y + HEAD_H + STRIP + PAD;
        for (int i = scroll; i < last; i++) {
            Row row = rows.get(i);
            int rh = rowH(row);
            if (row.enabled() && over(mx, mouseY, rx, ry, rw, rh)) selected = i;
            boolean sel = i == selected && row.enabled();
            if (sel) {
                Ui.smoothRound(g, rx, ry, rw, rh, 3, 0x705AC896);
                Ui.smoothRound(g, rx + 1, ry + 1, rw - 2, rh - 2, 2, 0xC8354F59);
            } else {
                g.fill(rx, ry, rx + rw, ry + rh, 0x0AFFFFFF);
                if (i < last - 1 && i + 1 != selected) g.fill(rx, ry + rh - 1, rx + rw, ry + rh, 0x700A101C);
            }
            int textColor = row.enabled() ? 0xFFFFFFFF : 0x80FFFFFF;
            tint(sel ? GREEN : row.enabled() ? 0xFF8A94A3 : 0x808A94A3);
            Ui.icon(g, row.icon(), rx + 6, ry + (rh - 7) / 2, 7);
            tint(0xFFFFFFFF);

            int right = rx + rw - 11;   // place du chevron ou de l'interrupteur
            if (row.toggle() != null) right = rx + rw - 21;
            int labelRight = right;
            if (row.badge() != null) {
                Component badge = Ui.modern(row.badge());
                int bx = right - font.width(badge);
                g.drawString(font, badge, bx, ry + 1, row.badgeColor(), false);
                Ui.smoothRound(g, bx - 6, ry + 3, 4, 4, 2, row.badgeColor());
                labelRight = bx - 10;
            }
            if (row.sub() == null) {
                g.drawString(font, Ui.modernBold(fit(row.label(), labelRight - rx - 18, false)), rx + 18, ry + rh / 2 - 5, textColor, false);
            } else {
                g.drawString(font, Ui.modernBold(fit(row.label(), labelRight - rx - 18, false)), rx + 18, ry + 1, textColor, false);
                g.drawString(font, Ui.modern(fitPlain(row.sub(), right - rx - 18)), rx + 18, ry + 9, 0xFF9AA3B0, false);
            }
            if (row.toggle() != null) {
                drawToggle(g, rx + rw - 18, ry + (rh - 7) / 2, row.toggle());
            } else if (row.enabled()) {
                int chev = rx + rw - 8 + (sel ? 1 : 0);
                g.drawString(font, Ui.modern("›"), chev, ry + rh / 2 - 5, sel ? 0xCCFFFFFF : 0x59FFFFFF, false);
            }
            ry += rh;
        }

        // Barre de défilement quand toute la liste ne tient pas.
        if (scroll > 0 || last < rows.size()) {
            int top = Y + HEAD_H + STRIP + PAD;
            int track = h - HEAD_H - STRIP - 2 * PAD;
            int bar = Math.max(8, track * (last - scroll) / rows.size());
            int by = top + (track - bar) * scroll / Math.max(1, maxScroll(rows));
            g.fill(x0 + w - 2, by, x0 + w - 1, by + bar, 0x60FFFFFF);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    /** Coupe le texte (avec « … ») pour qu'il tienne dans {@code max} pixels. */
    private String fit(String text, int max, boolean big) {
        if (width(text, big) <= max) return text;
        String cut = text;
        while (cut.length() > 1 && width(cut + "…", big) > max) cut = cut.substring(0, cut.length() - 1);
        return cut + "…";
    }

    private String fitPlain(String text, int max) {
        if (font.width(Ui.modern(text)) <= max) return text;
        String cut = text;
        while (cut.length() > 1 && font.width(Ui.modern(cut + "…")) > max) cut = cut.substring(0, cut.length() - 1);
        return cut + "…";
    }

    private int width(String text, boolean big) {
        return font.width(big ? Ui.modernBig(text) : Ui.modernBold(text));
    }

    /** Interrupteur : gris à gauche (éteint), vert à droite (allumé). */
    private static void drawToggle(GuiGraphics g, int x, int y, boolean on) {
        Ui.smoothRound(g, x, y, 13, 7, 3, on ? 0xFF3FBF7F : 0x50FFFFFF);
        Ui.smoothRound(g, on ? x + 7 : x + 1, y + 1, 5, 5, 2, on ? 0xFFFFFFFF : 0xFFD0D4DA);
    }

    private static void tint(int argb) {
        RenderSystem.setShaderColor(((argb >> 16) & 0xFF) / 255F, ((argb >> 8) & 0xFF) / 255F,
                (argb & 0xFF) / 255F, ((argb >>> 24) & 0xFF) / 255F);
    }

    private static boolean over(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int mx = (int) mouseX;
            int my = (int) mouseY;
            if (page != Page.ADMIN && over(mx, my, X + 3, Y + 3, 11, 11)) {
                back();
                return true;
            }
            List<Row> rows = rows();
            int last = end(rows, scroll);
            int ry = Y + HEAD_H + STRIP + PAD;
            for (int i = scroll; i < last; i++) {
                int rh = rowH(rows.get(i));
                if (over(mx, my, X + PAD, ry, panelW() - 2 * PAD, rh)) {
                    activate(rows.get(i));
                    return true;
                }
                ry += rh;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        List<Row> rows = rows();
        if (scrollY != 0 && maxScroll(rows) > 0) {
            scroll = Math.clamp(scroll + (scrollY < 0 ? 1 : -1), 0, maxScroll(rows));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void activate(Row row) {
        if (!row.enabled()) return;
        click();
        row.action().run();
    }

    /** Revient à la page d'avant. */
    private void back() {
        click();
        switch (page) {
            case SAFE -> open(Page.SAFES, safeRow);
            case SAFES -> open(Page.SERVER, 0);
            case SERVER -> open(Page.ADMIN, 5);
            default -> open(Page.ADMIN, 0);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256 && page != Page.ADMIN) { // Échap : revient d'abord à la page d'avant
            back();
            return true;
        }
        List<Row> rows = rows();
        if (keyCode == 265 || keyCode == 264) { // flèches haut / bas
            selected = Math.floorMod(selected + (keyCode == 264 ? 1 : -1), rows.size());
            ensureVisible(rows);
            return true;
        }
        if (keyCode == 257 || keyCode == 335) { // Entrée
            activate(rows.get(Math.clamp(selected, 0, rows.size() - 1)));
            return true;
        }
        if (AdminKeys.ADMIN.matches(keyCode, scanCode)) { // F6 referme le menu
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
