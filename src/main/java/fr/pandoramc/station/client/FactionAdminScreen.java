package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.generateur.BaseAdmin;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Réglages des factions (admins). Une faction = un générateur posé. À gauche toutes les factions, à droite celle
 * choisie : nom, couleur, portée des terminaux, pannes, verrou, infos (état, position, caisse, PNJ) et comptes.
 * Ouvert par Maj + clic droit sur un générateur, à la pose d'un générateur, ou par F6 › Systèmes › Faction.
 */
public class FactionAdminScreen extends Screen {
    private static final int W = 400, H_MAX = 314, PAD = 11, HEAD = 34, LIST_W = 120;
    private static final int[] COLORS = {0xE8A33D, 0xE5484D, 0xF2D14B, 0x5FD38A, 0x4CD9C0, 0x5AC8FA, 0x7B8CFF, 0xC7B3FF, 0xFF8FB1, 0xB7BDC6};
    private static final String[] PANNES = {"Jamais", "Rares", "Normales", "Fréquentes"};

    static JsonObject state;
    static String msg = "";
    static long msgAt;

    /** Branché au démarrage du client : ouvre ou met à jour l'écran à la réception des données. */
    public static void install() {
        BaseAdmin.onState = p -> {
            try {
                state = JsonParser.parseString(p.json()).getAsJsonObject();
            } catch (Exception e) {
                return;
            }
            if (!p.msg().isEmpty()) {
                msg = p.msg();
                msgAt = Util.getMillis();
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen instanceof FactionAdminScreen screen) screen.refresh();
            else if (p.open()) mc.setScreen(new FactionAdminScreen(null));
        };
    }

    private final Screen parent;
    private final long openedAt = Util.getMillis();
    private final ModernField name = new ModernField(32, "Nom de la faction", c -> c != '§');
    private final List<Object[]> hits = new ArrayList<>();
    private String shownKey = "";
    /** Suppression en deux clics (le second dans les 4 s). */
    private String confirmDelete = "";
    private long confirmUntil;
    private int listScroll, paneScroll, paneMax;
    /** Zone visible du panneau de droite pendant son rendu : les boutons cachés hors de la zone ne sont pas cliquables. */
    private int[] clip;

    /** Hauteur de la fenêtre : jamais plus grande que l'écran (grande échelle d'interface). */
    private int H() {
        return Math.min(H_MAX, height - 12);
    }

    public FactionAdminScreen(Screen parent) {
        super(Component.literal("Factions"));
        this.parent = parent;
        name.onEnter = this::saveName;
        if (parent != null) {
            state = null;
            send("liste", "", null);
        }
        refresh();
    }

    /** Nouvelles données : le champ du nom suit la faction affichée (sauf pendant qu'on l'écrit). */
    void refresh() {
        JsonObject f = faction();
        String key = f == null ? "" : f.get("cle").getAsString();
        if (!key.equals(shownKey)) {
            shownKey = key;
            name.focused = false;
            paneScroll = 0;
        }
        if (f != null && !name.focused) name.setValue(f.get("nomPerso").getAsBoolean() ? f.get("nom").getAsString() : "");
    }

    private JsonObject faction() {
        return state != null && state.has("faction") ? state.getAsJsonObject("faction") : null;
    }

    private void send(String op, String key, JsonObject extra) {
        JsonObject o = extra == null ? new JsonObject() : extra;
        o.addProperty("op", op);
        o.addProperty("cle", key);
        PacketDistributor.sendToServer(new BaseAdmin.ActionPayload(o.toString()));
    }

    private void set(String field, int value) {
        JsonObject o = new JsonObject();
        o.addProperty(field, value);
        o.addProperty("silencieux", "1");
        send("maj", shownKey, o);
    }

    private void saveName() {
        if (shownKey.isEmpty()) return;
        JsonObject o = new JsonObject();
        o.addProperty("nom", name.value());
        name.focused = false;
        send("maj", shownKey, o);
    }

    private int x0() {
        return (width - W) / 2;
    }

    private int y0() {
        return Math.max(4, (height - H()) / 2 - 6);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (name.focused) saveName();
        minecraft.setScreen(parent);
    }

    private void hit(int x, int y, int w, int h, Runnable action) {
        if (clip != null && (y + h <= clip[0] || y >= clip[1])) return;
        hits.add(new Object[] {x, y, w, h, action});
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static ResourceLocation icon(String name) {
        return ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/systemes/" + name + ".png");
    }

    private void pill(GuiGraphics g, String label, int x, int y, int w, int h, boolean on, int mx, int my, Runnable action) {
        boolean hov = in(mx, my, x, y, w, h);
        Ui.smoothRound(g, x, y, w, h, 5, on ? 0xFFEDEDED : hov ? 0x33FFFFFF : 0x1CFFFFFF);
        Component c = Ui.modern(label);
        g.drawString(font, c, x + (w - font.width(c)) / 2, y + (h - 8) / 2 - 1 + 1, on ? 0xFF141619 : Ui.TEXT, false);
        hit(x, y, w, h, action);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        hits.clear();
        Font font = this.font;
        int x0 = x0(), y0 = y0();
        float appear = Math.min(1F, (Util.getMillis() - openedAt) / 180F);
        g.pose().pushPose();
        g.pose().translate(0, (1F - appear) * 6F, 0);
        Ui.smoothRound(g, x0, y0, W, H(), 9, 0xD8141619);
        Ui.smoothRound(g, x0 + PAD, y0 + 8, 20, 20, 6, Ui.alpha(0xFF6B6B, 0.2F));
        Ui.icon(g, icon("faction"), x0 + PAD + 3, y0 + 11, 14);
        g.drawString(font, Ui.modernTitle("Factions"), x0 + PAD + 26, y0 + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern("Une faction par générateur posé"), x0 + PAD + 26, y0 + 21, 0xFFA2A6AD, false);
        boolean closeHover = in(mouseX, mouseY, x0 + W - PAD - 20, y0 + 7, 20, 20);
        Ui.smoothRound(g, x0 + W - PAD - 20, y0 + 7, 20, 20, 5, closeHover ? 0x33FFFFFF : 0x18FFFFFF);
        Ui.icon(g, icon("fermer"), x0 + W - PAD - 15, y0 + 12, 10);
        hit(x0 + W - PAD - 20, y0 + 7, 20, 20, this::onClose);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);

        int top = y0 + HEAD + 8, bottom = y0 + H() - 8;
        if (state == null) {
            g.drawCenteredString(font, Ui.modern("Chargement…"), x0 + W / 2, y0 + H() / 2, Ui.MUTED);
            g.pose().popPose();
            return;
        }
        renderList(g, x0 + PAD, top, LIST_W, bottom - top, mouseX, mouseY);
        g.fill(x0 + PAD + LIST_W + 6, top, x0 + PAD + LIST_W + 7, bottom, 0x18FFFFFF);
        JsonObject f = faction();
        int rx = x0 + PAD + LIST_W + 14, rw = W - PAD - (rx - x0);
        if (f == null) {
            g.drawString(font, Ui.modern("Aucun générateur posé pour l'instant."), rx, top + 4, Ui.MUTED, false);
            g.drawString(font, Ui.modern("Pose un générateur : il crée sa faction."), rx, top + 16, Ui.MUTED, false);
        } else {
            // Panneau de droite : il défile en entier à la molette (réglages, infos puis membres).
            g.enableScissor(rx - 2, top, rx + rw + 2, bottom);
            clip = new int[] {top, bottom};
            int end = renderFaction(g, f, rx, top - paneScroll, rw, bottom - top, mouseX, mouseY);
            clip = null;
            g.disableScissor();
            paneMax = Math.max(0, end + paneScroll - top - (bottom - top) + 4);
            if (paneScroll > paneMax) paneScroll = paneMax;
            if (paneMax > 0) {
                int track = bottom - top, bar = Math.max(16, track * track / (track + paneMax));
                int by = top + (track - bar) * paneScroll / paneMax;
                Ui.smoothRound(g, rx + rw + 1, by, 3, bar, 1, 0x40FFFFFF);
            }
        }
        g.pose().popPose();

        long age = Util.getMillis() - msgAt;
        if (!msg.isEmpty() && msgAt > 0 && age < 2600) {
            Component m = Ui.modernBold(msg);
            int mw = font.width(m) + 20, mx = x0 + (W - mw) / 2, my = y0 + H() + 6;
            Ui.smoothRound(g, mx, my, mw, 18, 6, 0xEE1E2126);
            g.drawString(font, m, mx + 10, my + 5, Ui.TEXT, false);
        }
    }

    private void renderList(GuiGraphics g, int x, int y, int w, int h, int mx, int my) {
        List<JsonObject> list = new ArrayList<>();
        for (JsonElement e : state.getAsJsonArray("liste")) list.add(e.getAsJsonObject());
        int rowH = 20, visible = h / rowH;
        listScroll = Math.clamp(listScroll, 0, Math.max(0, list.size() - visible));
        if (list.isEmpty()) g.drawString(font, Ui.modern("Aucune faction"), x + 4, y + 4, Ui.MUTED, false);
        for (int i = listScroll; i < list.size() && i < listScroll + visible; i++) {
            JsonObject v = list.get(i);
            String key = v.get("cle").getAsString();
            int ry = y + (i - listScroll) * rowH;
            boolean on = key.equals(shownKey), hov = in(mx, my, x, ry, w, rowH - 2);
            Ui.smoothRound(g, x, ry, w, rowH - 2, 5, on ? 0x30FFFFFF : hov ? 0x18FFFFFF : 0x00000000);
            Ui.smoothRound(g, x + 6, ry + 5, 8, 8, 4, 0xFF000000 | v.get("couleur").getAsInt());
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, v.get("nom").getAsString(), w - 24)), x + 19, ry + 5, Ui.TEXT, false);
            hit(x, ry, w, rowH - 2, () -> {
                if (name.focused) saveName();
                send("liste", key, null);
            });
        }
    }

    private void label(GuiGraphics g, String text, int x, int y) {
        g.drawString(font, Ui.modern(text), x, y, 0xFFA2A6AD, false);
    }

    /** Dessine le panneau de la faction à partir de y ; rend le bas du contenu. */
    private int renderFaction(GuiGraphics g, JsonObject f, int x, int y, int w, int h, int mx, int my) {
        int lw = 78, cx = x + lw;
        // Nom.
        label(g, "Nom", x, y + 5);
        int fw = w - lw - 74;
        boolean fh = in(mx, my, cx, y, fw, 18);
        Ui.smoothRound(g, cx, y, fw, 18, 5, name.focused ? 0x30FFFFFF : fh ? 0x22FFFFFF : 0x16FFFFFF);
        name.render(g, font, cx + 6, y + 5, fw - 12, Ui.TEXT, false);
        hit(cx, y, fw, 18, () -> name.focused = true);
        pill(g, "Enregistrer", cx + fw + 4, y, 70, 18, false, mx, my, this::saveName);
        y += 24;

        // Couleur.
        label(g, "Couleur", x, y + 4);
        int color = f.get("couleur").getAsInt();
        for (int k = 0; k < COLORS.length; k++) {
            int sx = cx + k * 17;
            boolean on = COLORS[k] == color;
            if (on) Ui.smoothRound(g, sx - 2, y - 2, 18, 18, 6, 0x60FFFFFF);
            Ui.smoothRound(g, sx, y, 14, 14, 5, 0xFF000000 | COLORS[k]);
            final int c = COLORS[k];
            hit(sx, y, 14, 14, () -> set("couleur", c));
        }
        // Blason fait par la faction sur son PC administration : l'admin peut l'effacer (dessin déplacé...).
        y += 22;
        if (f.has("blason") && f.get("blason").getAsBoolean()) {
            label(g, "Blason", x, y + 4);
            pill(g, "Effacer", cx, y, 60, 15, false, mx, my, () -> send("effacer_blason", shownKey, null));
            g.drawString(font, Ui.modern("fait au PC administration"), cx + 66, y + 4, Ui.MUTED, false);
            y += 21;
        }

        // Portée des terminaux.
        label(g, "Portée", x, y + 4);
        int range = f.get("portee").getAsInt();
        pill(g, "-", cx, y, 18, 15, false, mx, my, () -> set("portee", range - 8));
        Component r = Ui.modernBold(range + " blocs");
        g.drawString(font, r, cx + 24, y + 4, Ui.TEXT, false);
        pill(g, "+", cx + 30 + font.width(r), y, 18, 15, false, mx, my, () -> set("portee", range + 8));
        g.drawString(font, Ui.modern("terminaux reliés"), cx + 54 + font.width(r), y + 4, Ui.MUTED, false);
        y += 21;

        // Pannes.
        label(g, "Pannes", x, y + 4);
        int pannes = f.get("pannes").getAsInt(), px = cx;
        for (int k = 0; k < PANNES.length; k++) {
            int pw = font.width(Ui.modern(PANNES[k])) + 12;
            final int v = k;
            pill(g, PANNES[k], px, y, pw, 15, k == pannes, mx, my, () -> set("pannes", v));
            px += pw + 3;
        }
        y += 21;

        // Verrou.
        label(g, "Verrou", x, y + 4);
        boolean lock = f.get("verrou").getAsBoolean();
        Ui.smoothRound(g, cx, y + 1, 24, 13, 6, lock ? 0xFF34C759 : 0x40FFFFFF);
        Ui.smoothRound(g, lock ? cx + 12 : cx + 1, y + 2, 11, 11, 5, 0xFFFFFFFF);
        hit(cx, y, 24, 15, () -> set("verrou", lock ? 0 : 1));
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Seuls les membres allument / éteignent le générateur", w - lw - 32)),
                cx + 30, y + 4, Ui.MUTED, false);
        y += 22;

        // Carburant : consommation, taille du réservoir, niveau (bouton Remplir).
        if (f.has("carburant")) {
            label(g, "Conso", x, y + 4);
            int conso = f.get("conso").getAsInt(), cap = f.get("reservoir").getAsInt();
            pill(g, "-", cx, y, 18, 15, false, mx, my, () -> set("conso", conso - 1));
            Component c = Ui.modernBold(conso + " L/h");
            g.drawString(font, c, cx + 24, y + 4, Ui.TEXT, false);
            int px2 = cx + 30 + font.width(c);
            pill(g, "+", px2, y, 18, 15, false, mx, my, () -> set("conso", conso + 1));
            int rx = px2 + 30;
            g.drawString(font, Ui.modern("Réservoir"), rx, y + 4, 0xFFA2A6AD, false);
            rx += font.width(Ui.modern("Réservoir")) + 6;
            pill(g, "-", rx, y, 18, 15, false, mx, my, () -> set("reservoir", cap - 20));
            Component cc = Ui.modernBold(cap + " L");
            g.drawString(font, cc, rx + 24, y + 4, Ui.TEXT, false);
            pill(g, "+", rx + 30 + font.width(cc), y, 18, 15, false, mx, my, () -> set("reservoir", cap + 20));
            y += 20;
            label(g, "Carburant", x, y + 4);
            double fuel = f.get("carburant").getAsDouble();
            double pct = Math.min(1, fuel / Math.max(1, cap));
            int bw = w - lw - 74;
            Ui.smoothRound(g, cx, y + 3, bw, 9, 4, 0x30FFFFFF);
            int fc = pct < 0.15 ? 0xFFE57373 : pct < 0.35 ? 0xFFF2C14B : 0xFF7BD88F;
            if (pct > 0) Ui.smoothRound(g, cx, y + 3, Math.max(5, (int) (bw * pct)), 9, 4, fc);
            String ft = String.format(java.util.Locale.FRANCE, "%.0f %% · %.1f L · %s", pct * 100, fuel,
                    fr.pandoramc.generateur.client.GeneratorScreen.duration(fuel / Math.max(1, conso)));
            g.drawString(font, Ui.modern(ft), cx + 4, y + 4, 0xFF141619, false);
            pill(g, "Remplir", x + w - 66, y, 66, 15, false, mx, my, () -> send("remplir", shownKey, null));
            y += 20;
            label(g, "Usure", x, y + 4);
            int usure = f.get("usure").getAsInt();
            Ui.smoothRound(g, cx, y + 3, bw, 9, 4, 0x30FFFFFF);
            int uc = usure >= 75 ? 0xFFE57373 : usure >= 50 ? 0xFFF2C14B : 0xFF7BD88F;
            if (usure > 0) Ui.smoothRound(g, cx, y + 3, Math.max(5, bw * usure / 100), 9, 4, uc);
            double hh = f.get("usureH").getAsDouble();
            String ut = usure + " % · " + (hh <= 0 ? "pas d'usure (pannes : Jamais)" : "100 % en " + fr.pandoramc.generateur.client.GeneratorScreen.duration(hh) + " de marche");
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, ut, bw - 8)), cx + 4, y + 4, 0xFF141619, false);
            pill(g, "À neuf", x + w - 66, y, 66, 15, false, mx, my, () -> send("neuf", shownKey, null));
            y += 22;
        }

        // Infos.
        g.fill(x, y - 3, x + w, y - 2, 0x14FFFFFF);
        String etat = switch (f.get("etat").getAsString()) {
            case "allume" -> "En marche";
            case "panne" -> "En panne";
            case "eteint" -> "Éteint";
            default -> "Zone non chargée";
        };
        int etatColor = switch (f.get("etat").getAsString()) {
            case "allume" -> 0xFF7BD88F;
            case "panne" -> 0xFFE57373;
            case "eteint" -> 0xFFF2C14B;
            default -> Ui.MUTED;
        };
        label(g, "Générateur", x, y + 4);
        g.drawString(font, Ui.modernBold(etat), cx, y + 4, etatColor, false);
        String where = f.get("pos").getAsString();
        g.drawString(font, Ui.modern(where), cx + font.width(Ui.modernBold(etat)) + 8, y + 4, Ui.MUTED, false);
        pill(g, "Téléporter", x + w - 66, y, 66, 15, false, mx, my, () -> send("teleporter", shownKey, null));
        y += 18;
        // Plus d'argent (monde post-apo) : on ne montre plus la caisse, seulement les marchands reliés.
        label(g, "Marchands", x, y + 2);
        long npcs = f.get("pnj").getAsLong();
        g.drawString(font, Ui.modernBold(npcs + (npcs > 1 ? " PNJ marchands" : " PNJ marchand")), cx, y + 2, Ui.TEXT, false);
        y += 16;

        // Membres (joueurs) puis comptes libres de la faction (gérés depuis le PC administration).
        List<JsonObject> members = new ArrayList<>();
        for (JsonElement e : f.getAsJsonArray("membres")) members.add(e.getAsJsonObject());
        g.fill(x, y - 3, x + w, y - 2, 0x14FFFFFF);
        label(g, "Membres (" + members.size() + ")", x, y + 2);
        boolean creee = f.has("creee") && f.get("creee").getAsBoolean();
        g.drawString(font, Ui.modern(creee ? "gérés au PC administration" : "faction pas encore créée"), cx, y + 2, Ui.MUTED, false);
        if (creee) pill(g, "Réinitialiser", x + w - 72, y, 72, 13, false, mx, my, () -> send("reinitialiser", shownKey, null));
        y += 14;
        int rowH = 15;
        if (members.isEmpty()) g.drawString(font, Ui.modern("Aucun membre pour l'instant."), x + 4, y + 2, Ui.MUTED, false);
        for (int i = 0; i < members.size(); i++) {
            JsonObject m = members.get(i);
            int ry = y + i * rowH;
            Ui.smoothRound(g, x, ry, w, rowH - 2, 4, 0x10FFFFFF);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, m.get("nom").getAsString(), w - 70)), x + 6, ry + 3, Ui.TEXT, false);
            String uuid = m.get("uuid").getAsString();
            pill(g, "Supprimer", x + w - 56, ry + 1, 54, rowH - 4, false, mx, my, () -> {
                JsonObject o = new JsonObject();
                o.addProperty("uuid", uuid);
                send("retirer_membre", shownKey, o);
            });
        }
        y += Math.max(1, members.size()) * rowH + 6;

        // Protection du générateur et suppression définitive de la faction.
        g.fill(x, y - 3, x + w, y - 2, 0x14FFFFFF);
        boolean orphelin = f.has("orphelin") && f.get("orphelin").getAsBoolean();
        boolean protege = f.has("protege") && f.get("protege").getAsBoolean();
        label(g, "Protection", x, y + 4);
        String pt = orphelin ? "générateur déjà détruit" : !creee ? "aucune (pas de faction)" : protege ? "incassable, même en créatif" : "retirée : il peut être cassé";
        g.drawString(font, Ui.modern(pt), cx, y + 4, protege ? 0xFF7BD88F : Ui.MUTED, false);
        if (creee && !orphelin) {
            pill(g, protege ? "Retirer" : "Remettre", x + w - 66, y, 66, 15, false, mx, my, () -> {
                JsonObject o = new JsonObject();
                o.addProperty("on", protege ? 0 : 1);
                send("protection", shownKey, o);
            });
        }
        y += 20;
        boolean armed = shownKey.equals(confirmDelete) && System.currentTimeMillis() < confirmUntil;
        String del = armed ? "Confirmer : tout effacer ?" : "Supprimer la faction";
        int dw = font.width(Ui.modern(del)) + 20;
        boolean hov = in(mx, my, x, y, dw, 16);
        Ui.smoothRound(g, x, y, dw, 16, 5, armed ? 0xFFD9534F : hov ? 0x66D9534F : 0x33D9534F);
        g.drawString(font, Ui.modern(del), x + 10, y + 3, armed ? 0xFFFFFFFF : 0xFFF0A0A0, false);
        hit(x, y, dw, 16, () -> {
            if (shownKey.equals(confirmDelete) && System.currentTimeMillis() < confirmUntil) {
                confirmDelete = "";
                send("supprimer", shownKey, null);
            } else {
                confirmDelete = shownKey;
                confirmUntil = System.currentTimeMillis() + 4000;
            }
        });
        g.drawString(font, Ui.modern("Membres, comptes et grades effacés, générateur retiré (il tombe au sol)."), x, y + 20, Ui.MUTED, false);
        return y + 32;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Clic hors du champ pendant qu'on écrit le nom : il est enregistré.
        int rw = W - PAD - (PAD + LIST_W + 14);
        boolean onField = in(mouseX, mouseY, x0() + PAD + LIST_W + 14 + 78, y0() + HEAD + 8 - paneScroll, rw - 78 - 74, 18);
        boolean onSave = in(mouseX, mouseY, x0() + PAD + LIST_W + 14 + 78 + rw - 78 - 74 + 4, y0() + HEAD + 8 - paneScroll, 70, 18);
        if (name.focused && !onField && !onSave) saveName();
        for (int i = hits.size() - 1; i >= 0; i--) {
            Object[] h = hits.get(i);
            if (in(mouseX, mouseY, (int) h[0], (int) h[1], (int) h[2], (int) h[3])) {
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                ((Runnable) h[4]).run();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int step = scrollY > 0 ? -1 : 1;
        if (mouseX < x0() + PAD + LIST_W + 6) listScroll = Math.max(0, listScroll + step);
        else paneScroll = Math.clamp(paneScroll + step * 16, 0, paneMax);
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return name.charTyped(c) || super.charTyped(c, modifiers);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (name.focused) return name.keyPressed(key);
        return super.keyPressed(key, scan, modifiers);
    }
}
