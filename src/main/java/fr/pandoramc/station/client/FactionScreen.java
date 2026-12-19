package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import fr.pandoramc.faction.FactionModel;
import fr.pandoramc.faction.FactionModel.Faction;
import fr.pandoramc.faction.FactionModel.Member;
import fr.pandoramc.faction.FactionModel.State;
import fr.pandoramc.faction.FactionModel.Territory;
import fr.pandoramc.faction.FactionModel.Title;
import fr.pandoramc.faction.FactionNetwork;
import fr.pandoramc.faction.client.FactionClient;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Faction (administrateurs et gestionnaires autorisés) : factions, sous-factions, membres, titres
 * et hiérarchie, droits individuels, règles de construction et d'interaction, territoires, réglages généraux.
 * Chaque modification part tout de suite au serveur, qui la vérifie, l'enregistre et renvoie les données à jour.
 */
public class FactionScreen extends Screen {
    private static final int HEAD = 34;
    private static final int LEFT = 124;
    private static final int TOAST_MS = 2600;
    private static final int GREEN = 0xFF30A55E, RED = 0xFFD0464B, GREY = 0xFF5A5F66, SUB = 0xFF8A8E95, LABEL = 0xFFB4B8BE;

    private enum Rub {
        OVERVIEW("Vue d'ensemble"), FACTIONS("Factions"), SUBS("Sous-factions"), MEMBERS("Membres"), TITLES("Titres et hiérarchie"),
        PERMS("Permissions"), BUILD("Construction et interactions"), SETTINGS("Paramètres généraux");

        final String label;

        Rub(String label) {
            this.label = label;
        }
    }

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private final long openedAt = Util.getMillis();
    private Rub rub = Rub.OVERVIEW;
    /** Faction choisie (id), titre choisi (id) et joueur choisi pour les droits individuels (UUID). */
    private int sel = 0, selTitle = 0;
    private String selPlayer = "";
    private boolean dropdown = false;
    /** Zone de la liste déroulante des factions (x, y, largeur, hauteur). */
    private int[] ddArea = {0, 0, 0, 0};
    private int scroll = 0, contentH = 0;
    private int bodyTop, bodyBottom;
    private String confirmKey = "";
    private long confirmAt = -10_000;
    /** Après « Nouvelle faction » / « Nouveau titre » : choisir ce qui vient d'être créé quand le serveur répond. */
    private Set<Integer> knownIds = null;
    private String toastText = "";
    private long toastAt = -TOAST_MS;
    private long lastMsgAt;

    private final ModernField nameField = new ModernField(32, "Nom de la faction", c -> true);
    private final ModernField descField = new ModernField(240, "Description (visible sur les terminaux)", c -> true);
    private final ModernField memberField = new ModernField(16, "Pseudo : rechercher ou ajouter", c -> c != ' ');
    private final ModernField titleField = new ModernField(32, "Nom du titre", c -> true);
    private final ModernField playerField = new ModernField(16, "Pseudo du joueur", c -> c != ' ');
    private final ModernField managerField = new ModernField(16, "Pseudo du joueur", c -> c != ' ');
    private final ModernField[] fields = {nameField, descField, memberField, titleField, playerField, managerField};
    private int fieldsFor = -1, titleFor = -1;

    public FactionScreen(Screen parent) {
        super(Component.literal("Faction"));
        this.parent = parent;
        lastMsgAt = FactionClient.adminMsgAt;
        FactionClient.adminListener = this::onState;
        send(op("etat"));
        nameField.onEnter = () -> {
            nameField.focused = false;
            commit();
        };
        descField.onEnter = () -> {
            descField.focused = false;
            commit();
        };
        titleField.onEnter = () -> {
            titleField.focused = false;
            commit();
        };
        memberField.onEnter = this::addMember;
        playerField.onEnter = this::addPlayer;
        managerField.onEnter = this::addManager;
    }

    // ---- données ----

    private State state() {
        return FactionClient.admin;
    }

    private Faction faction() {
        State s = state();
        if (s == null) return null;
        Faction f = s.faction(sel);
        if (f == null) {
            List<Faction> tree = s.tree();
            f = tree.isEmpty() ? null : tree.get(0);
            sel = f == null ? 0 : f.id;
        }
        return f;
    }

    private Faction mainOf(Faction f) {
        if (f == null || f.parent == 0) return f;
        State s = state();
        return s == null ? null : s.faction(f.parent);
    }

    private void onState() {
        if (minecraft == null || minecraft.screen != this) return;
        State s = state();
        if (s != null && knownIds != null) {
            // Ce qui vient d'être créé (faction ou titre) devient la sélection.
            for (Faction f : s.factions) {
                if (!knownIds.contains(f.id)) {
                    sel = f.id;
                    fieldsFor = -1;
                    continue;
                }
                for (Title t : f.titles) {
                    if (!knownIds.contains(t.id) && f.id == sel) {
                        selTitle = t.id;
                        titleFor = -1;
                    }
                }
            }
            knownIds = null;
        }
        if (FactionClient.adminMsgAt != lastMsgAt) {
            lastMsgAt = FactionClient.adminMsgAt;
            toast(FactionClient.adminMsg);
        }
    }

    private void rememberIds() {
        State s = state();
        if (s == null) return;
        knownIds = new HashSet<>();
        for (Faction f : s.factions) {
            knownIds.add(f.id);
            for (Title t : f.titles) knownIds.add(t.id);
        }
    }

    private static JsonObject op(String op) {
        JsonObject o = new JsonObject();
        o.addProperty("op", op);
        return o;
    }

    private JsonObject opF(String op) {
        JsonObject o = op(op);
        o.addProperty("faction", sel);
        return o;
    }

    private static void send(JsonObject o) {
        PacketDistributor.sendToServer(new FactionNetwork.AdminActionPayload(o.toString()));
    }

    /** Envoie les champs de texte modifiés (nom, description, nom du titre). */
    private void commit() {
        Faction f = faction();
        if (f != null && fieldsFor == f.id) {
            String n = nameField.value().strip(), d = descField.value().strip();
            if (!n.isEmpty() && !n.equals(f.name)) {
                JsonObject o = opF("faction.maj");
                o.addProperty("nom", n);
                send(o);
                f.name = n;
            }
            if (!d.equals(f.description)) {
                JsonObject o = opF("faction.maj");
                o.addProperty("description", d);
                send(o);
                f.description = d;
            }
            Title t = f.title(selTitle);
            String tn = titleField.value().strip();
            if (t != null && titleFor == t.id && !tn.isEmpty() && !tn.equals(t.name)) {
                JsonObject o = opF("titre.maj");
                o.addProperty("titre", t.id);
                o.addProperty("nom", tn);
                send(o);
                t.name = tn;
            }
        }
    }

    /** Remplit les champs avec la faction (et le titre) choisis, sauf s'ils sont en cours d'écriture. */
    private void syncFields(Faction f) {
        if (f == null) return;
        if (fieldsFor != f.id) {
            fieldsFor = f.id;
            nameField.setValue(f.name);
            descField.setValue(f.description);
            titleFor = -1;
        } else {
            if (!nameField.focused && !nameField.value().equals(f.name)) nameField.setValue(f.name);
            if (!descField.focused && !descField.value().equals(f.description)) descField.setValue(f.description);
        }
        Title t = f.title(selTitle);
        if (t == null && !f.titles.isEmpty()) {
            t = f.titles.get(0);
            selTitle = t.id;
        }
        if (t != null && (titleFor != t.id || !titleField.focused && !titleField.value().equals(t.name))) {
            titleFor = t.id;
            titleField.setValue(t.name);
        }
    }

    private void select(int id, Rub to) {
        commit();
        sel = id;
        if (to != null) rub = to;
        scroll = 0;
        dropdown = false;
        unfocus();
    }

    private void unfocus() {
        for (ModernField f : fields) f.focused = false;
    }

    private boolean confirm(String key) {
        long now = Util.getMillis();
        if (key.equals(confirmKey) && now - confirmAt < 3000) {
            confirmKey = "";
            return true;
        }
        confirmKey = key;
        confirmAt = now;
        toast("Clique encore pour confirmer");
        return false;
    }

    private boolean confirming(String key) {
        return key.equals(confirmKey) && Util.getMillis() - confirmAt < 3000;
    }

    // ---- géométrie ----

    private int W() {
        return Math.min(width - 16, 500);
    }

    private int H() {
        return Math.min(height - 16, 300);
    }

    private int x0() {
        return (width - W()) / 2;
    }

    private int y0() {
        return (height - H()) / 2;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        commit();
        FactionClient.adminListener = () -> {};
        minecraft.setScreen(parent);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        hits.clear();
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE0141619);
        bodyTop = y0 + HEAD + 1;
        bodyBottom = y0 + H - 4;
        renderHeader(g, mx, my);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        State s = state();
        if (s == null) {
            String text = FactionClient.denied ? "Accès réservé aux administrateurs et aux gestionnaires autorisés." : "Chargement…";
            Component c = Ui.modern(text);
            g.drawString(font, c, x0 + (W - font.width(c)) / 2, y0 + H / 2 - 4, SUB, false);
            renderToast(g);
            return;
        }
        Faction f = faction();
        syncFields(f);
        g.fill(x0 + LEFT - 1, bodyTop, x0 + LEFT, bodyBottom, 0x14FFFFFF);
        renderNav(g, mx, my);
        int cx = x0 + LEFT + 10, cw = W - LEFT - 20;
        g.enableScissor(x0 + LEFT, bodyTop, x0 + W, bodyBottom);
        int start = bodyTop + 8 - scroll;
        int end = switch (rub) {
            case OVERVIEW -> renderOverview(g, mx, my, cx, start, cw, s);
            case FACTIONS -> renderFaction(g, mx, my, cx, start, cw, s, f);
            case SUBS -> renderSubs(g, mx, my, cx, start, cw, s, f);
            case MEMBERS -> renderMembers(g, mx, my, cx, start, cw, s, f);
            case TITLES -> renderTitles(g, mx, my, cx, start, cw, f);
            case PERMS -> renderPerms(g, mx, my, cx, start, cw, f);
            case BUILD -> renderBuild(g, mx, my, cx, start, cw, s, f);
            case SETTINGS -> renderSettings(g, mx, my, cx, start, cw, s);
        };
        g.disableScissor();
        contentH = end + scroll - bodyTop + 8;
        int view = bodyBottom - bodyTop;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, contentH - view)));
        if (contentH > view) {
            int th = Math.max(16, view * view / contentH), tyy = bodyTop + (view - th) * scroll / Math.max(1, contentH - view);
            Ui.smoothRound(g, x0 + W - 5, tyy, 3, th, 1, 0x40FFFFFF);
        }
        if (dropdown) renderDropdown(g, mx, my, s);
        renderToast(g);
    }

    private void renderHeader(GuiGraphics g, int mx, int my) {
        int x0 = x0(), y0 = y0(), W = W();
        boolean back = SystemsScreen.in(mx, my, x0 + 8, y0 + 8, 18, 18);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, back ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hits.add(new Hit(x0 + 8, y0 + 8, 18, 18, this::onClose));
        g.drawString(font, Ui.modern("Systèmes"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Faction"), x0 + 33, y0 + 17, Ui.TEXT, false);
        State s = state();
        if (s == null || s.factions.isEmpty() || rub == Rub.OVERVIEW || rub == Rub.SETTINGS) return;
        Faction f = faction();
        if (f == null) return;
        String label = (f.parent != 0 ? "↳ " : "") + f.name;
        Component c = Ui.modernBold(SystemsScreen.fit(font, label, 150));
        int pw = font.width(c) + 40, px = x0 + W - pw - 10, py = y0 + 9;
        boolean h = SystemsScreen.in(mx, my, px, py, pw, 16);
        Ui.smoothRound(g, px, py, pw, 16, 6, h || dropdown ? 0x38FFFFFF : 0x22FFFFFF);
        g.drawString(font, Component.literal(f.emblem), px + 6, py + 4, 0xFF000000 | f.color, false);
        g.drawString(font, c, px + 18, ty(py, 16), Ui.TEXT, false);
        g.drawString(font, Ui.modern("▾"), px + pw - 12, ty(py, 16), SUB, false);
        hits.add(new Hit(px, py, pw, 16, () -> dropdown = !dropdown));
    }

    private void renderDropdown(GuiGraphics g, int mx, int my, State s) {
        List<Faction> tree = s.tree();
        int w = 190, rowH = 16, h = Math.min(tree.size(), 12) * rowH + 6;
        int x = x0() + W() - w - 10, y = y0() + 28;
        ddArea = new int[] {x, y, w, h};
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        Ui.smoothRound(g, x, y, w, h, 7, 0xF2202328);
        hits.add(new Hit(x, y, w, h, () -> {}));
        for (int i = 0; i < Math.min(tree.size(), 12); i++) {
            Faction f = tree.get(i);
            int ry = y + 3 + i * rowH;
            boolean hov = SystemsScreen.in(mx, my, x + 3, ry, w - 6, rowH);
            if (hov || f.id == sel) Ui.smoothRound(g, x + 3, ry, w - 6, rowH, 5, f.id == sel ? 0x2AFFFFFF : 0x14FFFFFF);
            int ind = f.parent != 0 ? 12 : 0;
            g.drawString(font, Component.literal(f.emblem), x + 8 + ind, ry + 4, 0xFF000000 | f.color, false);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, f.name, w - 40 - ind)), x + 20 + ind, ty(ry, rowH),
                    f.active ? Ui.TEXT : SUB, false);
            int id = f.id;
            hits.add(new Hit(x + 3, ry, w - 6, rowH, () -> select(id, null)));
        }
        g.pose().popPose();
    }

    private void renderNav(GuiGraphics g, int mx, int my) {
        int x = x0() + 6, y = bodyTop + 8, w = LEFT - 12;
        g.drawString(font, Ui.modernBold("RUBRIQUES"), x + 4, y, 0xFF8A8E95, false);
        y += 12;
        for (Rub r : Rub.values()) {
            boolean on = r == rub, hover = SystemsScreen.in(mx, my, x, y, w, 16);
            if (on || hover) Ui.smoothRound(g, x, y, w, 16, 5, on ? 0x2AFFFFFF : 0x12FFFFFF);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, r.label, w - 10)), x + 6, ty(y, 16), on ? Ui.TEXT : 0xFFC9CCD1, false);
            hits.add(new Hit(x, y, w, 16, () -> {
                commit();
                rub = r;
                scroll = 0;
                dropdown = false;
                unfocus();
            }));
            y += 17;
        }
    }

    // ---- rubriques ----

    private int renderOverview(GuiGraphics g, int mx, int my, int x, int y, int w, State s) {
        int mains = 0, subs = 0;
        Set<String> people = new HashSet<>();
        for (Faction f : s.factions) {
            if (f.parent == 0) {
                mains++;
                people.addAll(f.members.keySet());
            } else subs++;
        }
        String[][] stats = {{String.valueOf(mains), "Factions"}, {String.valueOf(subs), "Sous-factions"},
                {String.valueOf(people.size()), "Membres"}, {String.valueOf(s.territories.size()), "Territoires"}};
        int cw = (w - 18) / 4;
        for (int i = 0; i < 4; i++) {
            int cx = x + i * (cw + 6);
            Ui.smoothRound(g, cx, y, cw, 36, 7, 0x16FFFFFF);
            g.drawString(font, Ui.modernBig(stats[i][0]), cx + 8, y + 6, Ui.TEXT, false);
            g.drawString(font, Ui.modern(stats[i][1]), cx + 8, y + 22, SUB, false);
        }
        y += 46;
        g.drawString(font, Ui.modernBold("HIÉRARCHIE"), x, y, 0xFF8A8E95, false);
        y += 12;
        if (s.factions.isEmpty()) {
            g.drawString(font, Ui.modern("Aucune faction pour l'instant."), x, y + 2, SUB, false);
            y += 16;
            return button(g, mx, my, "Créer une faction", x, y, GREEN, this::newFaction) + 4;
        }
        for (Faction f : s.tree()) {
            boolean sub = f.parent != 0;
            int ind = sub ? 16 : 0, rh = 20;
            boolean hov = SystemsScreen.in(mx, my, x, y, w, rh) && inBody(my);
            Ui.smoothRound(g, x + ind, y, w - ind, rh, 6, hov ? 0x26FFFFFF : 0x14FFFFFF);
            if (sub) g.drawString(font, Ui.modern("↳"), x + 4, ty(y, rh), SUB, false);
            g.drawString(font, Component.literal(f.emblem), x + ind + 6, y + 6, 0xFF000000 | f.color, false);
            g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, f.name, w - ind - 190)), x + ind + 18, ty(y, rh), Ui.TEXT, false);
            String info = f.members.size() + " membre" + (f.members.size() > 1 ? "s" : "") + " · "
                    + s.territoriesOf(f.id).size() + " territoire" + (s.territoriesOf(f.id).size() > 1 ? "s" : "");
            Component ic = Ui.modern(info);
            g.drawString(font, ic, x + w - 70 - font.width(ic), ty(y, rh), SUB, false);
            pill(g, Ui.modernBold(f.active ? "Active" : "Désactivée"), x + w - 64, y + 3, 60, 14, f.active ? 0xFF24563A : 0xFF4A2A2C,
                    f.active ? 0xFF9FE3BF : 0xFFE0787C);
            int id = f.id;
            vis(new Hit(x, y, w, rh, () -> select(id, Rub.FACTIONS)));
            y += rh + 3;
        }
        return y;
    }

    private void newFaction() {
        commit();
        rememberIds();
        JsonObject o = op("faction.creer");
        send(o);
        rub = Rub.FACTIONS;
    }

    private int renderFaction(GuiGraphics g, int mx, int my, int x, int y, int w, State s, Faction f) {
        int bw = font.width(Ui.modernBold("+ Nouvelle faction")) + 20;
        button(g, mx, my, "+ Nouvelle faction", x + w - bw, y, 0x22FFFFFF, this::newFaction);
        if (f == null) {
            g.drawString(font, Ui.modern("Aucune faction. Crée la première avec le bouton ci-dessus."), x, y + 26, SUB, false);
            return y + 40;
        }
        g.drawString(font, Ui.modernBig(f.parent == 0 ? "Faction" : "Sous-faction"), x, y + 2, Ui.TEXT, false);
        Faction main = mainOf(f);
        String info = f.members.size() + " membres · " + s.children(f.id).size() + " sous-factions · " + s.territoriesOf(f.id).size() + " territoires";
        if (f.parent != 0 && main != null) info = "Rattachée à " + main.name + " · " + f.members.size() + " membres · " + s.territoriesOf(f.id).size() + " territoires";
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, info, w - bw - 10)), x, y + 15, SUB, false);
        y += 30;
        label(g, "Nom", x, y);
        field(g, nameField, x, y + 10, w, 16);
        y += 32;
        label(g, "Description", x, y);
        field(g, descField, x, y + 10, w, 16);
        y += 32;
        label(g, "Couleur", x, y);
        y += 10;
        for (int i = 0; i < FactionModel.COLORS.length; i++) {
            int c = FactionModel.COLORS[i], sx = x + i * 18;
            boolean on = c == f.color;
            if (on) Ui.smoothRound(g, sx - 1, y - 1, 16, 16, 8, 0xFFFFFFFF);
            Ui.smoothRound(g, sx, y, 14, 14, 7, 0xFF000000 | c);
            vis(new Hit(sx, y, 14, 14, () -> {
                JsonObject o = opF("faction.maj");
                o.addProperty("couleur", c);
                send(o);
            }));
        }
        y += 22;
        label(g, "Emblème", x, y);
        y += 10;
        for (int i = 0; i < FactionModel.EMBLEMS.length; i++) {
            String e = FactionModel.EMBLEMS[i];
            int sx = x + i * 20;
            boolean on = e.equals(f.emblem), hov = SystemsScreen.in(mx, my, sx, y, 18, 16);
            Ui.smoothRound(g, sx, y, 18, 16, 5, on ? 0x40FFFFFF : hov ? 0x22FFFFFF : 0x12FFFFFF);
            Component ec = Component.literal(e);
            g.drawString(font, ec, sx + (18 - font.width(ec)) / 2, y + 4, 0xFF000000 | f.color, false);
            vis(new Hit(sx, y, 18, 16, () -> {
                JsonObject o = opF("faction.maj");
                o.addProperty("embleme", e);
                send(o);
            }));
        }
        y += 24;
        boolean active = f.active;
        y = yesNo(g, mx, my, x, y, w, f.active ? "Active : visible et appliquée dans le monde" : "Désactivée : ses territoires ne protègent plus rien",
                active, () -> {
                    JsonObject o = opF("faction.maj");
                    o.addProperty("active", !active);
                    send(o);
                });
        if (f.parent != 0) {
            List<Faction> mains = new ArrayList<>();
            for (Faction m : s.factions) if (m.parent == 0) mains.add(m);
            String cur = main == null ? "?" : main.name;
            y = choice(g, mx, my, x, y, w, "Rattachée à", cur, () -> {
                if (mains.isEmpty()) return;
                int i = 0;
                for (int k = 0; k < mains.size(); k++) if (mains.get(k).id == f.parent) i = k;
                JsonObject o = opF("faction.maj");
                o.addProperty("parent", mains.get((i + 1) % mains.size()).id);
                send(o);
            });
            g.drawString(font, Ui.modern("Changer de faction principale retire les membres qui n'en font pas partie."), x, y, SUB, false);
            y += 14;
        }
        y += 4;
        String key = "faction" + f.id;
        int end = button(g, mx, my, confirming(key) ? "Confirmer la suppression" : "Supprimer la faction", x, y, RED, () -> {
            if (!confirm(key)) return;
            JsonObject o = opF("faction.supprimer");
            send(o);
            sel = 0;
        });
        if (f.parent == 0 && !s.children(f.id).isEmpty()) {
            g.drawString(font, Ui.modern("Ses sous-factions et territoires seront supprimés aussi."), x, end + 2, SUB, false);
            end += 14;
        }
        return end;
    }

    private int renderSubs(GuiGraphics g, int mx, int my, int x, int y, int w, State s, Faction f) {
        Faction main = mainOf(f);
        if (main == null) {
            g.drawString(font, Ui.modern("Crée d'abord une faction dans « Factions »."), x, y + 2, SUB, false);
            return y + 16;
        }
        g.drawString(font, Ui.modernBig("Sous-factions de " + SystemsScreen.fit(font, main.name, w - 160)), x, y + 2, Ui.TEXT, false);
        int bw = font.width(Ui.modernBold("+ Nouvelle sous-faction")) + 20;
        button(g, mx, my, "+ Nouvelle sous-faction", x + w - bw, y, 0x22FFFFFF, () -> {
            commit();
            rememberIds();
            JsonObject o = op("faction.creer");
            o.addProperty("parent", main.id);
            send(o);
            rub = Rub.FACTIONS;
        });
        y += 24;
        List<Faction> subs = s.children(main.id);
        if (subs.isEmpty()) {
            g.drawString(font, Ui.modern("Aucune sous-faction. Une sous-faction a ses propres responsables, membres et règles."),
                    x, y, SUB, false);
            return y + 14;
        }
        for (Faction sub : subs) {
            int rh = 40;
            Ui.smoothRound(g, x, y, w, rh, 7, 0x16FFFFFF);
            g.drawString(font, Component.literal(sub.emblem), x + 8, y + 7, 0xFF000000 | sub.color, false);
            g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, sub.name, w - 210)), x + 20, y + 6, sub.active ? Ui.TEXT : SUB, false);
            List<String> heads = new ArrayList<>();
            if (!sub.titles.isEmpty()) {
                int top = sub.titles.get(0).id;
                for (Member m : sub.members.values()) if (m.title == top) heads.add(m.name);
            }
            String line = sub.members.size() + " membres · " + (heads.isEmpty() ? "aucun responsable"
                    : (sub.titles.get(0).name + " : " + String.join(", ", heads)));
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, line, w - 200)), x + 20, y + 18, SUB, false);
            if (!sub.description.isEmpty()) g.drawString(font, Ui.modern(SystemsScreen.fit(font, sub.description, w - 200)), x + 20, y + 28, 0xFF6E727A, false);
            int id = sub.id;
            boolean act = sub.active;
            int bx = x + w - 6;
            bx -= small(g, mx, my, "Membres", bx, y + 12, () -> select(id, Rub.MEMBERS)) + 4;
            bx -= small(g, mx, my, "Modifier", bx, y + 12, () -> select(id, Rub.FACTIONS)) + 4;
            bx -= small(g, mx, my, act ? "Désactiver" : "Activer", bx, y + 12, () -> {
                JsonObject o = op("faction.maj");
                o.addProperty("faction", id);
                o.addProperty("active", !act);
                send(o);
            }) + 4;
            y += rh + 4;
        }
        return y;
    }

    private int renderMembers(GuiGraphics g, int mx, int my, int x, int y, int w, State s, Faction f) {
        if (f == null) {
            g.drawString(font, Ui.modern("Crée d'abord une faction dans « Factions »."), x, y + 2, SUB, false);
            return y + 16;
        }
        g.drawString(font, Ui.modernBig("Membres de " + SystemsScreen.fit(font, f.name, w - 100)), x, y + 2, Ui.TEXT, false);
        y += 18;
        field(g, memberField, x, y, w - 70, 16);
        button(g, mx, my, "Ajouter", x + w - 64, y, GREEN, this::addMember);
        y += 20;
        // Suggestions : joueurs connectés qui ne sont pas membres.
        String q = memberField.value().toLowerCase(Locale.ROOT);
        int sx = x;
        for (String[] p : FactionClient.online) {
            if (f.members.containsKey(p[0]) || !p[1].toLowerCase(Locale.ROOT).contains(q)) continue;
            Component c = Ui.modern("+ " + p[1]);
            int cw = font.width(c) + 12;
            if (sx + cw > x + w) break;
            boolean hov = SystemsScreen.in(mx, my, sx, y, cw, 14);
            Ui.smoothRound(g, sx, y, cw, 14, 7, hov ? 0x30FFFFFF : 0x18FFFFFF);
            g.drawString(font, c, sx + 6, ty(y, 14), 0xFF9FE3BF, false);
            String name = p[1];
            vis(new Hit(sx, y, cw, 14, () -> {
                memberField.setValue(name);
                addMember();
            }));
            sx += cw + 4;
        }
        if (sx != x) y += 18;
        if (f.parent != 0) {
            Faction main = mainOf(f);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Ajouter quelqu'un ici l'ajoute aussi à " + (main == null ? "la faction" : main.name)
                    + " s'il n'en fait pas partie.", w)), x, y, SUB, false);
            y += 13;
        } else {
            g.drawString(font, Ui.modern("Un joueur n'est que dans une faction : l'ajouter ici le retire de l'ancienne."), x, y, SUB, false);
            y += 13;
        }
        y += 2;
        List<Map.Entry<String, Member>> list = new ArrayList<>(f.members.entrySet());
        list.sort((a, b) -> Integer.compare(f.rank(a.getValue().title), f.rank(b.getValue().title)));
        int shown = 0;
        for (Map.Entry<String, Member> e : list) {
            Member m = e.getValue();
            if (!q.isEmpty() && !m.name.toLowerCase(Locale.ROOT).contains(q)) continue;
            shown++;
            int rh = 18;
            Ui.smoothRound(g, x, y, w, rh, 5, 0x14FFFFFF);
            boolean on = false;
            for (String[] p : FactionClient.online) on |= p[0].equals(e.getKey());
            Ui.smoothRound(g, x + 6, y + 7, 4, 4, 2, on ? 0xFF3DBA6F : 0xFF5A5F66);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, m.name, w - 200)), x + 15, ty(y, rh), Ui.TEXT, false);
            Title t = f.title(m.title);
            Component tc = Ui.modernBold(t == null ? "?" : SystemsScreen.fit(font, t.name, 100));
            int tw = Math.max(70, font.width(tc) + 16), tx = x + w - tw - 60;
            boolean th = SystemsScreen.in(mx, my, tx, y + 2, tw, 14);
            Ui.smoothRound(g, tx, y + 2, tw, 14, 7, (t == null ? 0x30FFFFFF : Ui.alpha(t.color, th ? 0.5F : 0.32F)));
            g.drawString(font, tc, tx + (tw - font.width(tc)) / 2, ty(y + 2, 14), Ui.TEXT, false);
            String uuid = e.getKey();
            int cur = m.title;
            vis(new Hit(tx, y + 2, tw, 14, () -> {
                // Clic : titre suivant (plus bas) ; Maj + clic : titre plus haut.
                int i = f.rank(cur) + (hasShiftDown() ? -1 : 1);
                i = Math.floorMod(i, f.titles.size());
                JsonObject o = opF("membre.titre");
                o.addProperty("uuid", uuid);
                o.addProperty("titre", f.titles.get(i).id);
                send(o);
            }));
            String key = "membre" + f.id + uuid;
            int rx = x + w - 54;
            boolean rhov = SystemsScreen.in(mx, my, rx, y + 2, 50, 14);
            Ui.smoothRound(g, rx, y + 2, 50, 14, 7, confirming(key) ? RED : rhov ? 0x40D0464B : 0x22FFFFFF);
            Component rc = Ui.modernBold(confirming(key) ? "Sûr ?" : "Retirer");
            g.drawString(font, rc, rx + (50 - font.width(rc)) / 2, ty(y + 2, 14), confirming(key) ? 0xFFFFFFFF : 0xFFE0787C, false);
            vis(new Hit(rx, y + 2, 50, 14, () -> {
                if (!confirm(key)) return;
                JsonObject o = opF("membre.retirer");
                o.addProperty("uuid", uuid);
                send(o);
            }));
            y += rh + 2;
        }
        if (shown == 0) {
            g.drawString(font, Ui.modern(f.members.isEmpty() ? "Aucun membre." : "Personne ne correspond à la recherche."), x, y + 2, SUB, false);
            y += 14;
        } else {
            g.drawString(font, Ui.modern("Clic sur un titre : le baisser d'un rang. Maj + clic : le monter."), x, y + 2, 0xFF6E727A, false);
            y += 14;
        }
        return y;
    }

    private void addMember() {
        Faction f = faction();
        String name = memberField.value().strip();
        if (f == null || name.isEmpty()) return;
        JsonObject o = opF("membre.ajouter");
        o.addProperty("nom", name);
        send(o);
        memberField.setValue("");
    }

    private int renderTitles(GuiGraphics g, int mx, int my, int x, int y, int w, Faction f) {
        if (f == null) {
            g.drawString(font, Ui.modern("Crée d'abord une faction dans « Factions »."), x, y + 2, SUB, false);
            return y + 16;
        }
        int lw = 132, rx = x + lw + 10, rw = w - lw - 10;
        g.drawString(font, Ui.modernBold("HIÉRARCHIE"), x, y, 0xFF8A8E95, false);
        int ly = y + 12;
        for (int i = 0; i < f.titles.size(); i++) {
            Title t = f.titles.get(i);
            int count = 0;
            for (Member m : f.members.values()) if (m.title == t.id) count++;
            boolean on = t.id == selTitle, hov = SystemsScreen.in(mx, my, x, ly, lw, 16);
            if (on || hov) Ui.smoothRound(g, x, ly, lw, 16, 5, on ? 0x2AFFFFFF : 0x12FFFFFF);
            g.drawString(font, Ui.modern((i + 1) + "."), x + 4, ty(ly, 16), SUB, false);
            Ui.smoothRound(g, x + 18, ly + 5, 6, 6, 3, 0xFF000000 | t.color);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, t.name, lw - 60)), x + 28, ty(ly, 16), Ui.TEXT, false);
            Component cc = Ui.modern(String.valueOf(count));
            g.drawString(font, cc, x + lw - 4 - font.width(cc), ty(ly, 16), SUB, false);
            int id = t.id;
            vis(new Hit(x, ly, lw, 16, () -> {
                commit();
                selTitle = id;
                titleFor = -1;
                titleField.focused = false;
            }));
            ly += 17;
        }
        ly += 2;
        ly = button(g, mx, my, "+ Nouveau titre", x, ly, 0x22FFFFFF, () -> {
            commit();
            rememberIds();
            send(opF("titre.creer"));
        }) + 4;
        g.drawString(font, Ui.modern("Le 1er titre est le plus haut."), x, ly, 0xFF6E727A, false);
        ly += 12;

        Title t = f.title(selTitle);
        int ry = y;
        if (t == null) return Math.max(ly, ry);
        label(g, "Nom du titre", rx, ry);
        field(g, titleField, rx, ry + 10, rw - 44, 16);
        int idx = f.titles.indexOf(t);
        int tid = t.id;
        arrowBtn(g, mx, my, rx + rw - 40, ry + 10, "▲", idx > 0, () -> move(tid, -1));
        arrowBtn(g, mx, my, rx + rw - 18, ry + 10, "▼", idx < f.titles.size() - 1, () -> move(tid, 1));
        ry += 32;
        for (int i = 0; i < FactionModel.COLORS.length; i++) {
            int c = FactionModel.COLORS[i], sx = rx + i * 16;
            if (sx + 12 > rx + rw) break;
            if (c == t.color) Ui.smoothRound(g, sx - 1, ry - 1, 14, 14, 7, 0xFFFFFFFF);
            Ui.smoothRound(g, sx, ry, 12, 12, 6, 0xFF000000 | c);
            vis(new Hit(sx, ry, 12, 12, () -> {
                JsonObject o = opF("titre.maj");
                o.addProperty("titre", tid);
                o.addProperty("couleur", c);
                send(o);
            }));
        }
        ry += 20;
        g.drawString(font, Ui.modernBold("DROITS DE GESTION"), rx, ry, 0xFF8A8E95, false);
        ry += 12;
        for (String[] p : FactionModel.PERMS) {
            boolean has = t.perms.contains(p[0]);
            ry = yesNo(g, mx, my, rx, ry, rw, p[1], has, () -> {
                JsonObject o = opF("titre.maj");
                o.addProperty("titre", tid);
                o.addProperty("perm", p[0]);
                o.addProperty("valeur", !has);
                send(o);
            });
        }
        ry += 4;
        g.drawString(font, Ui.modernBold("DANS LE TERRITOIRE"), rx, ry, 0xFF8A8E95, false);
        g.drawString(font, Ui.modern("« Comme les membres » = règle de la rubrique Construction."), rx, ry + 11, 0xFF6E727A, false);
        ry += 24;
        for (String[] c : FactionModel.CATS) {
            Boolean v = t.monde.get(c[0]);
            ry = tri(g, mx, my, rx, ry, rw, c[1], v, "Comme les membres", () -> {
                JsonObject o = opF("titre.maj");
                o.addProperty("titre", tid);
                o.addProperty("cle", c[0]);
                next(o, v);
                send(o);
            });
        }
        ry += 4;
        String key = "titre" + tid;
        ry = button(g, mx, my, confirming(key) ? "Confirmer la suppression" : "Supprimer ce titre", rx, ry, RED, () -> {
            if (!confirm(key)) return;
            JsonObject o = opF("titre.supprimer");
            o.addProperty("titre", tid);
            send(o);
            selTitle = 0;
        });
        return Math.max(ly, ry);
    }

    private void move(int title, int dir) {
        JsonObject o = opF("titre.deplacer");
        o.addProperty("titre", title);
        o.addProperty("sens", dir);
        send(o);
    }

    private int renderPerms(GuiGraphics g, int mx, int my, int x, int y, int w, Faction f) {
        if (f == null) {
            g.drawString(font, Ui.modern("Crée d'abord une faction dans « Factions »."), x, y + 2, SUB, false);
            return y + 16;
        }
        g.drawString(font, Ui.modernBig("Droits individuels"), x, y + 2, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Dans les territoires de " + f.name + ", ils passent avant le titre et les règles de groupe.", w)),
                x, y + 15, SUB, false);
        y += 30;
        field(g, playerField, x, y, w - 70, 16);
        button(g, mx, my, "Ajouter", x + w - 64, y, GREEN, this::addPlayer);
        y += 24;
        // Joueurs : ceux qui ont des droits individuels, puis les membres.
        List<String[]> people = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String uuid : f.joueurs.keySet()) {
            if (seen.add(uuid)) people.add(new String[] {uuid, f.noms.getOrDefault(uuid, f.members.containsKey(uuid) ? f.members.get(uuid).name : "?")});
        }
        for (Map.Entry<String, Member> e : f.members.entrySet()) if (seen.add(e.getKey())) people.add(new String[] {e.getKey(), e.getValue().name});
        if (people.isEmpty()) {
            g.drawString(font, Ui.modern("Personne pour l'instant : ajoute un joueur ou des membres."), x, y, SUB, false);
            return y + 14;
        }
        if (seen.contains(selPlayer) == false) selPlayer = people.get(0)[0];
        int lw = 110, rx = x + lw + 10, rw = w - lw - 10;
        int ly = y;
        for (String[] p : people) {
            boolean on = p[0].equals(selPlayer), hov = SystemsScreen.in(mx, my, x, ly, lw, 16);
            if (on || hov) Ui.smoothRound(g, x, ly, lw, 16, 5, on ? 0x2AFFFFFF : 0x12FFFFFF);
            Map<String, Boolean> own = f.joueurs.get(p[0]);
            if (own != null && !own.isEmpty()) Ui.smoothRound(g, x + 4, ly + 6, 4, 4, 2, 0xFFF5A524);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, p[1], lw - 16)), x + 12, ty(ly, 16), Ui.TEXT, false);
            String uuid = p[0];
            vis(new Hit(x, ly, lw, 16, () -> selPlayer = uuid));
            ly += 17;
        }
        String name = "?";
        for (String[] p : people) if (p[0].equals(selPlayer)) name = p[1];
        int ry = y;
        g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, name, rw)), rx, ry, Ui.TEXT, false);
        ry += 12;
        Map<String, Boolean> own = f.joueurs.get(selPlayer);
        String uuid = selPlayer, who = name;
        for (String[] c : FactionModel.CATS) {
            Boolean v = own == null ? null : own.get(c[0]);
            ry = tri(g, mx, my, rx, ry, rw, c[1], v, "Par défaut", () -> {
                JsonObject o = opF("joueur.regle");
                o.addProperty("uuid", uuid);
                o.addProperty("nom", who);
                o.addProperty("cle", c[0]);
                next(o, v);
                send(o);
            });
        }
        if (f.joueurs.containsKey(selPlayer)) {
            ry += 4;
            ry = button(g, mx, my, "Retirer ses droits individuels", rx, ry, 0x22FFFFFF, () -> {
                JsonObject o = opF("joueur.retirer");
                o.addProperty("uuid", uuid);
                send(o);
            });
        }
        return Math.max(ly, ry);
    }

    private void addPlayer() {
        String name = playerField.value().strip();
        if (faction() == null || name.isEmpty()) return;
        JsonObject o = opF("joueur.ajouter");
        o.addProperty("nom", name);
        send(o);
        playerField.setValue("");
    }

    private int renderBuild(GuiGraphics g, int mx, int my, int x, int y, int w, State s, Faction f) {
        if (f == null) {
            g.drawString(font, Ui.modern("Crée d'abord une faction dans « Factions »."), x, y + 2, SUB, false);
            return y + 16;
        }
        g.drawString(font, Ui.modernBig("Dans les territoires de " + SystemsScreen.fit(font, f.name, w - 150)), x, y + 2, Ui.TEXT, false);
        y += 18;
        Faction main = mainOf(f);
        boolean sub = f.parent != 0;
        String[][] groups = sub
                ? new String[][] {{"membres", "Membres"}, {"faction", "Reste de " + (main == null ? "la faction" : main.name)}, {"visiteurs", "Visiteurs"}}
                : new String[][] {{"membres", "Membres"}, {"visiteurs", "Visiteurs"}};
        int colW = sub ? 84 : 90, labelW = w - colW * groups.length;
        for (int k = 0; k < groups.length; k++) {
            Component c = Ui.modernBold(SystemsScreen.fit(font, groups[k][1], colW - 4));
            g.drawString(font, c, x + labelW + k * colW + (colW - font.width(c)) / 2, y, 0xFF8A8E95, false);
        }
        y += 12;
        for (String[] c : FactionModel.CATS) {
            Ui.smoothRound(g, x, y, w, 18, 5, 0x12FFFFFF);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, c[1], labelW - 10)), x + 6, ty(y, 18), Ui.TEXT, false);
            for (int k = 0; k < groups.length; k++) {
                String group = groups[k][0];
                boolean on = f.rules(group).getOrDefault(c[0], group.equals("membres"));
                int sx = x + labelW + k * colW + colW / 2 - 9;
                Ui.smoothRound(g, sx, y + 4, 18, 10, 5, on ? GREEN : RED);
                Ui.smoothRound(g, on ? sx + 9 : sx + 1, y + 5, 8, 8, 4, 0xFFFFFFFF);
                vis(new Hit(sx - 6, y, 30, 18, () -> {
                    JsonObject o = opF("regle");
                    o.addProperty("groupe", group);
                    o.addProperty("cle", c[0]);
                    o.addProperty("valeur", !on);
                    send(o);
                }));
            }
            y += 20;
        }
        g.drawString(font, Ui.modern("Vert = autorisé. Les titres et les droits individuels peuvent changer ces règles."), x, y + 2, 0xFF6E727A, false);
        y += 18;

        g.drawString(font, Ui.modernBold("TERRITOIRES"), x, y, 0xFF8A8E95, false);
        int bw = font.width(Ui.modernBold("Prendre le délimiteur")) + 20;
        button(g, mx, my, "Prendre le délimiteur", x + w - bw, y - 4, 0x22FFFFFF, () -> send(opF("delimiteur")));
        y += 16;
        List<Territory> list = s.territoriesOf(f.id);
        if (list.isEmpty()) {
            g.drawString(font, Ui.modern("Aucun territoire. Prends le délimiteur et fais clic droit sur 2 coins."), x, y, SUB, false);
            return y + 14;
        }
        for (Territory t : list) {
            Ui.smoothRound(g, x, y, w, 26, 6, 0x14FFFFFF);
            g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, t.name, w - 150)), x + 8, y + 4, Ui.TEXT, false);
            String dim = switch (t.dim) {
                case "minecraft:overworld" -> "Monde normal";
                case "minecraft:the_nether" -> "Nether";
                case "minecraft:the_end" -> "End";
                default -> t.dim;
            };
            String info = (t.x2 - t.x1 + 1) + " × " + (t.z2 - t.z1 + 1) + " · de " + t.x1 + ", " + t.z1 + " à " + t.x2 + ", " + t.z2 + " · " + dim;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, info, w - 140)), x + 8, y + 15, SUB, false);
            int tid = t.id;
            String key = "terr" + tid;
            int bx = x + w - 6;
            bx -= small(g, mx, my, confirming(key) ? "Sûr ?" : "Supprimer", bx, y + 6, () -> {
                if (!confirm(key)) return;
                JsonObject o = op("territoire.supprimer");
                o.addProperty("territoire", tid);
                send(o);
            }) + 4;
            small(g, mx, my, "Y aller", bx, y + 6, () -> {
                JsonObject o = op("territoire.aller");
                o.addProperty("territoire", tid);
                send(o);
            });
            y += 29;
        }
        return y;
    }

    private int renderSettings(GuiGraphics g, int mx, int my, int x, int y, int w, State s) {
        g.drawString(font, Ui.modernBig("Hors des territoires"), x, y + 2, Ui.TEXT, false);
        g.drawString(font, Ui.modern("Ce que tout le monde peut faire là où aucune faction n'a de territoire."), x, y + 15, SUB, false);
        y += 30;
        for (String[] c : FactionModel.CATS) {
            boolean on = s.settings.sauvage.getOrDefault(c[0], true);
            y = yesNo(g, mx, my, x, y, w, c[1], on, () -> {
                JsonObject o = op("sauvage");
                o.addProperty("cle", c[0]);
                o.addProperty("valeur", !on);
                send(o);
            });
        }
        y += 8;
        g.drawString(font, Ui.modernBig("Exceptions"), x, y + 2, Ui.TEXT, false);
        y += 18;
        boolean admins = s.settings.adminsLibres, creative = s.settings.creatifLibre;
        y = yesNo(g, mx, my, x, y, w, "Les administrateurs ignorent les protections", admins, () -> {
            JsonObject o = op("option");
            o.addProperty("cle", "adminsLibres");
            o.addProperty("valeur", !admins);
            send(o);
        });
        y = yesNo(g, mx, my, x, y, w, "Le mode créatif ignore les protections", creative, () -> {
            JsonObject o = op("option");
            o.addProperty("cle", "creatifLibre");
            o.addProperty("valeur", !creative);
            send(o);
        });
        y += 8;
        g.drawString(font, Ui.modernBig("Gestionnaires"), x, y + 2, Ui.TEXT, false);
        g.drawString(font, Ui.modern("Joueurs autorisés à ouvrir ce menu. Les administrateurs y ont toujours accès."), x, y + 15, SUB, false);
        y += 30;
        field(g, managerField, x, y, w - 70, 16);
        button(g, mx, my, "Ajouter", x + w - 64, y, GREEN, this::addManager);
        y += 22;
        if (s.settings.gestionnaires.isEmpty()) {
            g.drawString(font, Ui.modern("Aucun gestionnaire."), x, y, SUB, false);
            y += 14;
        }
        for (Map.Entry<String, String> e : s.settings.gestionnaires.entrySet()) {
            Ui.smoothRound(g, x, y, w, 18, 5, 0x14FFFFFF);
            g.drawString(font, Ui.modern(e.getValue()), x + 8, ty(y, 18), Ui.TEXT, false);
            String uuid = e.getKey();
            small(g, mx, my, "Retirer", x + w - 6, y + 2, () -> {
                JsonObject o = op("gestionnaire.retirer");
                o.addProperty("uuid", uuid);
                send(o);
            });
            y += 20;
        }
        return y;
    }

    private void addManager() {
        String name = managerField.value().strip();
        if (name.isEmpty()) return;
        JsonObject o = op("gestionnaire.ajouter");
        o.addProperty("nom", name);
        send(o);
        managerField.setValue("");
    }

    // ---- petites briques ----

    /** Prochaine valeur d'un choix à 3 états : (aucune) → Oui → Non → (aucune). */
    private static void next(JsonObject o, Boolean v) {
        if (v == null) o.addProperty("valeur", true);
        else if (v) o.addProperty("valeur", false);
        else o.add("valeur", JsonNull.INSTANCE);
    }

    private boolean inBody(double my) {
        return my >= bodyTop && my < bodyBottom;
    }

    /** Ajoute une zone cliquable seulement si elle est visible (pas cachée par le défilement). */
    private void vis(Hit hit) {
        int top = Math.max(hit.y(), bodyTop), bottom = Math.min(hit.y() + hit.h(), bodyBottom);
        if (bottom > top) hits.add(new Hit(hit.x(), top, hit.w(), bottom - top, hit.action()));
    }

    private void label(GuiGraphics g, String text, int x, int y) {
        g.drawString(font, Ui.modern(text), x, y, LABEL, false);
    }

    private void field(GuiGraphics g, ModernField f, int x, int y, int w, int h) {
        Ui.smoothRound(g, x, y, w, h, 5, f.focused ? 0x30FFFFFF : 0x16FFFFFF);
        f.render(g, font, x + 6, ty(y, h), w - 12, Ui.TEXT, false);
        vis(new Hit(x, y, w, h, () -> {
            if (!f.focused) commit();
            unfocus();
            f.focused = true;
        }));
    }

    /** Bouton plein ; renvoie le y sous le bouton. */
    private int button(GuiGraphics g, int mx, int my, String text, int x, int y, int bg, Runnable action) {
        Component c = Ui.modernBold(text);
        int w = font.width(c) + 20;
        boolean hov = SystemsScreen.in(mx, my, x, y, w, 16) && inBody(my);
        pill(g, c, x, y, w, 16, hov ? lighter(bg) : bg, 0xFFFFFFFF);
        vis(new Hit(x, y, w, 16, action));
        return y + 20;
    }

    /** Petit bouton aligné à droite sur {@code right} ; renvoie sa largeur. */
    private int small(GuiGraphics g, int mx, int my, String text, int right, int y, Runnable action) {
        Component c = Ui.modernBold(text);
        int w = font.width(c) + 14, x = right - w;
        boolean hov = SystemsScreen.in(mx, my, x, y, w, 14) && inBody(my);
        pill(g, c, x, y, w, 14, hov ? 0x38FFFFFF : 0x22FFFFFF, Ui.TEXT);
        vis(new Hit(x, y, w, 14, action));
        return w;
    }

    private void arrowBtn(GuiGraphics g, int mx, int my, int x, int y, String text, boolean enabled, Runnable action) {
        boolean hov = enabled && SystemsScreen.in(mx, my, x, y, 18, 16);
        Ui.smoothRound(g, x, y, 18, 16, 5, !enabled ? 0x0CFFFFFF : hov ? 0x38FFFFFF : 0x1CFFFFFF);
        Component c = Component.literal(text);
        g.drawString(font, c, x + (18 - font.width(c)) / 2, y + 4, enabled ? Ui.TEXT : GREY, false);
        if (enabled) vis(new Hit(x, y, 18, 16, action));
    }

    /** Ligne « libellé … Oui / Non » ; renvoie le y suivant. */
    private int yesNo(GuiGraphics g, int mx, int my, int x, int y, int w, String label, boolean yes, Runnable flip) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 16) && inBody(my);
        Ui.smoothRound(g, x, y, w, 16, 5, h ? 0x26FFFFFF : 0x14FFFFFF);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, label, w - 44)), x + 6, ty(y, 16), Ui.TEXT, false);
        pill(g, Ui.modernBold(yes ? "Oui" : "Non"), x + w - 33, y + 2, 30, 12, yes ? GREEN : RED, 0xFFFFFFFF);
        vis(new Hit(x, y, w, 16, flip));
        return y + 18;
    }

    /** Ligne à 3 états : (valeur par défaut) / Oui / Non ; renvoie le y suivant. */
    private int tri(GuiGraphics g, int mx, int my, int x, int y, int w, String label, Boolean v, String none, Runnable flip) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 16) && inBody(my);
        Ui.smoothRound(g, x, y, w, 16, 5, h ? 0x26FFFFFF : 0x14FFFFFF);
        Component state = Ui.modernBold(v == null ? none : v ? "Oui" : "Non");
        int pw = Math.max(30, font.width(state) + 12);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, label, w - pw - 14)), x + 6, ty(y, 16), Ui.TEXT, false);
        pill(g, state, x + w - pw - 3, y + 2, pw, 12, v == null ? 0x30FFFFFF : v ? GREEN : RED, 0xFFFFFFFF);
        vis(new Hit(x, y, w, 16, flip));
        return y + 18;
    }

    /** Ligne « libellé … valeur ▸ » (clic : valeur suivante) ; renvoie le y suivant. */
    private int choice(GuiGraphics g, int mx, int my, int x, int y, int w, String label, String value, Runnable next) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 16) && inBody(my);
        Ui.smoothRound(g, x, y, w, 16, 5, h ? 0x26FFFFFF : 0x14FFFFFF);
        g.drawString(font, Ui.modern(label), x + 6, ty(y, 16), Ui.TEXT, false);
        Component c = Ui.modernBold(SystemsScreen.fit(font, value, w / 2) + "  ▸");
        g.drawString(font, c, x + w - 8 - font.width(c), ty(y, 16), 0xFF9FE3BF, false);
        vis(new Hit(x, y, w, 16, next));
        return y + 18;
    }

    /** Couleur un peu plus claire (survol). */
    private static int lighter(int argb) {
        int a = argb >>> 24;
        if (a < 0xF0) return (Math.min(255, a + 0x18) << 24) | (argb & 0xFFFFFF);
        int r = Math.min(255, ((argb >> 16) & 255) + 20), gg = Math.min(255, ((argb >> 8) & 255) + 20), b = Math.min(255, (argb & 255) + 20);
        return (a << 24) | (r << 16) | (gg << 8) | b;
    }

    /** Y du texte pour qu'il soit centré dans une boîte de hauteur {@code h} (police Inter). */
    private static int ty(int y, int h) {
        return y + (h - 8) / 2 - 1;
    }

    /** Bouton plein et arrondi, texte centré. */
    private void pill(GuiGraphics g, Component text, int x, int y, int w, int h, int bg, int color) {
        Ui.smoothRound(g, x, y, w, h, Math.min(6, h / 2), bg);
        g.drawString(font, text, x + (w - font.width(text)) / 2, ty(y, h), color, false);
    }

    // ---- toast ----

    private void toast(String text) {
        toastText = text;
        toastAt = Util.getMillis();
    }

    private void renderToast(GuiGraphics g) {
        long age = Util.getMillis() - toastAt;
        if (age >= TOAST_MS || toastText.isEmpty()) return;
        float a = age < 150 ? age / 150F : age > TOAST_MS - 300 ? (TOAST_MS - age) / 300F : 1F;
        if (a < 0.05F) return;
        Component c = Ui.modernBold(toastText);
        int w = font.width(c) + 20, x = (width - w) / 2;
        int y = y0() + H() + 4;
        if (y + 16 > height) y = y0() + H() - 22;
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        Ui.smoothRound(g, x, y, w, 16, 6, Ui.alpha(0x14301E, 0.95F * a));
        g.drawString(font, c, x + 10, y + 4, Ui.alpha(0x9FE3BF, Math.max(0.1F, a)), false);
        g.pose().popPose();
    }

    // ---- souris et clavier ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h())) {
                boolean wasDropdown = dropdown;
                boolean fieldHit = false;
                for (ModernField f : fields) fieldHit |= f.focused;
                h.action().run();
                // Un clic ailleurs que dans un champ envoie ce qui a été écrit.
                boolean stillFocused = false;
                for (ModernField f : fields) stillFocused |= f.focused;
                if (fieldHit && !stillFocused) commit();
                // Un clic hors de la liste déroulante la referme.
                if (wasDropdown && dropdown && !SystemsScreen.in(mx, my, ddArea[0], ddArea[1], ddArea[2], ddArea[3])) dropdown = false;
                click();
                return true;
            }
        }
        dropdown = false;
        commit();
        unfocus();
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (mx >= x0() + LEFT) {
            int view = bodyBottom - bodyTop;
            scroll = Math.max(0, Math.min(Math.max(0, contentH - view), scroll - (int) Math.round(scrollY * 18)));
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        for (ModernField f : fields) {
            if (f.focused) {
                f.keyPressed(key);
                if (!f.focused) commit();
                return true;
            }
        }
        if (key == 256 && dropdown) {
            dropdown = false;
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        for (ModernField f : fields) if (f.charTyped(c)) return true;
        return super.charTyped(c, modifiers);
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
