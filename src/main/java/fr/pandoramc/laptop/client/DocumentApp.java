package fr.pandoramc.laptop.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import fr.pandoramc.document.Documents;
import fr.pandoramc.document.client.DocumentClient;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * L'appli « Document » des terminaux : à gauche la liste des documents, à droite l'éditeur (brouillon) ou l'aperçu
 * (finalisé) avec l'impression ; en bas l'imprimante reliée en Bluetooth. Onglet « Base » ({@code faction = true}) :
 * documents finalisés sur les terminaux de la même base (générateur), sans création.
 */
final class DocumentApp {
    private static final int INK = LaptopScreen.INK, MUTED = LaptopScreen.MUTED_INK, WHITE = 0xFFFFFFFF, LINE = 0xFFE3E8EE,
            RED = 0xFFB3261E, GREEN = 0xFF1E8F5A, QUEST = 0xFFB7791F, NOTICE = 0xFF3D8BD9;

    private final LaptopScreen s;
    private final BlockPos pos;
    private boolean faction;
    private int sel;
    private int scroll;
    private int copies = 1;
    private int loaded = -1;
    private String confirmKey = "";
    private long confirmAt, polledAt, editedAt;
    private final LaptopScreen.Field title = new LaptopScreen.Field(Documents.MAX_TITLE, false, false, "Titre");
    private final LaptopScreen.Field body = new LaptopScreen.Field(Documents.MAX_BODY, false, true, "Écris le texte ici…");
    private final LaptopScreen.Field reward = new LaptopScreen.Field(Documents.MAX_EXTRA, false, false, "");
    private final LaptopScreen.Field place = new LaptopScreen.Field(Documents.MAX_EXTRA, false, false, "Lieu");
    private String sent = "";

    DocumentApp(LaptopScreen screen, BlockPos pos, boolean faction) {
        this.s = screen;
        this.pos = pos;
        this.faction = faction;
        DocumentClient.state = null;
        DocumentClient.select = 0;
        send("etat", null);
        polledAt = Util.getMillis();
    }

    private void send(String op, JsonObject extra) {
        JsonObject o = extra == null ? new JsonObject() : extra;
        o.addProperty("op", op);
        PacketDistributor.sendToServer(new Documents.ActionPayload(pos, o.toString()));
    }

    private void send(String op, int id) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        send(op, o);
    }

    void scrolled(double dy) {
        scroll = Math.max(0, scroll - (int) Math.signum(dy));
    }

    /** Fenêtre fermée : on garde le brouillon en cours. */
    void closed() {
        save(true);
    }

    // --- Données -----------------------------------------------------------------------------------

    private List<JsonObject> docs() {
        List<JsonObject> out = new ArrayList<>();
        JsonObject st = DocumentClient.state;
        String key = faction ? "faction" : "mine";
        if (st != null && st.has(key)) for (JsonElement e : st.getAsJsonArray(key)) out.add(e.getAsJsonObject());
        return out;
    }

    private JsonObject selected(List<JsonObject> list) {
        for (JsonObject d : list) if (d.get("id").getAsInt() == sel) return d;
        return null;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) ? o.get(k).getAsString() : "";
    }

    private String draft() {
        return title.value + "\u0000" + body.value + "\u0000" + reward.value + "\u0000" + place.value;
    }

    /** Envoie le brouillon s'il a changé. */
    private void save(boolean quiet) {
        if (faction || loaded <= 0) return;
        String now = draft();
        if (now.equals(sent)) {
            if (!quiet) DocumentClient.msg = "Rien à enregistrer.";
            if (!quiet) DocumentClient.msgAt = System.currentTimeMillis();
            return;
        }
        JsonObject o = new JsonObject();
        o.addProperty("id", loaded);
        o.addProperty("titre", title.value);
        o.addProperty("texte", body.value);
        o.addProperty("recompense", reward.value);
        o.addProperty("lieu", place.value);
        if (quiet) o.addProperty("silencieux", "1");
        send("maj", o);
        sent = now;
    }

    private void select(int id) {
        if (id == sel) return;
        save(true);
        sel = id;
        loaded = -1;
        copies = 1;
        s.focus = null;
    }

    private boolean confirm(String key) {
        long now = Util.getMillis();
        if (key.equals(confirmKey) && now - confirmAt < 3000) {
            confirmKey = "";
            return true;
        }
        confirmKey = key;
        confirmAt = now;
        return false;
    }

    private boolean confirming(String key) {
        return key.equals(confirmKey) && Util.getMillis() - confirmAt < 3000;
    }

    // --- Dessin ------------------------------------------------------------------------------------

    void render(GuiGraphics g, int x, int y, int w, int h, long now) {
        // État de l'imprimante tenu à jour (papier, encre, impression en cours).
        if (Util.getMillis() - polledAt > 2500) {
            polledAt = Util.getMillis();
            send("etat", null);
        }
        // Enregistrement automatique du brouillon après une pause dans la frappe.
        if (!faction && loaded > 0 && !draft().equals(sent)) {
            if (editedAt == 0) editedAt = Util.getMillis();
            else if (Util.getMillis() - editedAt > 4000) {
                save(true);
                editedAt = 0;
            }
        } else editedAt = 0;

        JsonObject st = DocumentClient.state;
        if (st == null) {
            LaptopScreen.spinner(g, x + w / 2, y + h / 2 - 6, 5, 0x5B6B7E);
            s.textC(g, "Chargement…", x + w / 2, y + h / 2 + 6, MUTED, 0, false);
            return;
        }
        tabs(g, x + 6, y + 6, 128);
        if (faction && str(st, "factionName").isEmpty()) {
            s.textC(g, "Aucun générateur à portée : pas de documents de faction.", x + 70 + w / 2, y + h / 2 - 4, MUTED, 0, false);
            return;
        }
        if (DocumentClient.select != 0) {
            select(DocumentClient.select);
            DocumentClient.select = 0;
        }
        List<JsonObject> list = docs();
        JsonObject doc = selected(list);
        if (doc == null && !list.isEmpty() && sel == 0) {
            sel = list.get(0).get("id").getAsInt();
            doc = list.get(0);
        }
        int footH = 26, lw = 128;
        renderList(g, list, x + 6, y + 6, lw, h - footH - 10);
        int rx = x + lw + 14, rw = w - lw - 20, rh = h - footH - 10;
        if (doc == null) {
            s.textC(g, list.isEmpty() ? (faction ? "La faction n'a encore rien publié." : "Crée une quête ou une annonce.")
                    : "Choisis un document.", rx + rw / 2, y + rh / 2, MUTED, 0, false);
        } else if (!doc.get("fin").getAsBoolean() && !faction) {
            renderEditor(g, doc, rx, y + 6, rw, rh);
        } else {
            renderPreview(g, doc, rx, y + 6, rw, rh);
        }
        renderPrinter(g, st, x, y + h - footH, w, footH);

        long age = System.currentTimeMillis() - DocumentClient.msgAt;
        if (!DocumentClient.msg.isEmpty() && age < 3500 && DocumentClient.msgAt > 0) {
            String m = s.fit(DocumentClient.msg, w - 40, 1);
            int mw = s.width(m, 1) + 20, mx = x + (w - mw) / 2, my = y + h - footH - 22;
            g.pose().pushPose();
            g.pose().translate(0, 0, 60);
            round(g, mx, my, mw, 16, 6, 0xEE2B3440);
            s.text(g, m, mx + 10, my + 4, WHITE, 1, false);
            g.pose().popPose();
        }
    }

    /** « Mes documents » / « Faction ». */
    private void tabs(GuiGraphics g, int x, int y, int w) {
        String[] names = {"Mes documents", "Faction"};
        int half = (w - 4) / 2;
        for (int k = 0; k < 2; k++) {
            int tx = x + k * (half + 4);
            boolean on = (k == 1) == faction, hov = s.over(tx, y, half, 16);
            round(g, tx, y, half, 16, 6, on ? INK : hov ? LINE : 0xFFEEF1F5);
            s.textC(g, names[k], tx + half / 2, y + 4, on ? WHITE : INK, 0, false);
            boolean want = k == 1;
            s.hit(tx, y, half, 16, LaptopScreen.HitKind.CLICK, () -> {
                if (faction == want) return;
                save(true);
                faction = want;
                sel = 0;
                loaded = -1;
                scroll = 0;
                s.focus = null;
            });
        }
    }

    private void renderList(GuiGraphics g, List<JsonObject> list, int x, int y, int w, int h) {
        int ly = y + 20;
        if (!faction) {
            int bw = (w - 4) / 2;
            s.button(g, x, ly, bw, 18, "+ Quête", QUEST, WHITE, () -> create("quete"));
            s.button(g, x + bw + 4, ly, bw, 18, "+ Annonce", NOTICE, WHITE, () -> create("annonce"));
            ly += 24;
        } else {
            s.text(g, "Documents publiés", x, ly + 2, MUTED, 1, false);
            ly += 14;
        }
        int rowH = 26, visible = Math.max(1, (y + h - ly) / (rowH + 3));
        scroll = Mth.clamp(scroll, 0, Math.max(0, list.size() - visible));
        s.clipBegin(g, x, ly, x + w, y + h);
        for (int k = scroll; k < list.size() && k < scroll + visible; k++) {
            JsonObject d = list.get(k);
            int id = d.get("id").getAsInt();
            boolean on = id == sel, hov = s.over(x, ly, w, rowH);
            round(g, x, ly, w, rowH, 5, on ? 0xFFDCE7F5 : hov ? 0xFFF0F3F7 : WHITE);
            boolean quest = str(d, "type").equals("quete");
            round(g, x + 4, ly + 4, 3, rowH - 8, 1, quest ? QUEST : NOTICE);
            String t = str(d, "titre");
            s.text(g, s.fit(t.isEmpty() ? "Sans titre" : t, w - 16, 1), x + 11, ly + 4, t.isEmpty() ? MUTED : INK, 1, false);
            String sub = (quest ? "Quête" : "Annonce") + " · " + (faction ? str(d, "auteur") : d.get("fin").getAsBoolean() ? "finalisé" : "brouillon");
            s.text(g, s.fit(sub, w - 16, 0), x + 11, ly + 15, MUTED, 0, false);
            s.hit(x, ly, w, rowH, LaptopScreen.HitKind.CLICK, () -> select(id));
            ly += rowH + 3;
        }
        s.clipEnd(g);
    }

    private void create(String type) {
        save(true);
        JsonObject o = new JsonObject();
        o.addProperty("type", type);
        send("creer", o);
    }

    private void renderEditor(GuiGraphics g, JsonObject d, int x, int y, int w, int h) {
        int id = d.get("id").getAsInt();
        boolean quest = str(d, "type").equals("quete");
        if (loaded != id) {
            loaded = id;
            title.value = str(d, "titre");
            body.value = str(d, "texte");
            reward.value = str(d, "recompense");
            place.value = str(d, "lieu");
            sent = draft();
        }
        reward.placeholder = quest ? "Récompense" : "Contact";
        s.text(g, s.fit(quest ? "Nouvelle quête (brouillon)" : "Nouvelle annonce (brouillon)", w - 140, 1), x, y + 1, quest ? QUEST : NOTICE, 1, false);
        sealPicker(g, d, x + w, y);
        s.field(g, title, x, y + 12, w, 18, false, false);
        int bh = h - 12 - 18 - 4 - 18 - 4 - 22;
        s.field(g, body, x, y + 34, w, bh, false, false);
        int fy = y + 34 + bh + 4, half = (w - 4) / 2;
        s.field(g, reward, x, fy, half, 18, false, false);
        s.field(g, place, x + half + 4, fy, w - half - 4, 18, false, false);
        int by = fy + 22;
        s.smallButton(g, x, by, 70, 18, "Enregistrer", () -> save(false));
        String del = "suppr" + id;
        s.smallButton(g, x + 74, by, 62, 18, confirming(del) ? "Sûr ?" : "Supprimer", () -> {
            if (confirm(del)) {
                send("supprimer", id);
                loaded = -1;
                sel = 0;
            }
        });
        String fin = "fin" + id;
        s.button(g, x + w - 86, by, 86, 18, confirming(fin) ? "Confirmer ?" : "Finaliser", GREEN, WHITE, () -> {
            if (!confirm(fin)) {
                DocumentClient.msg = "Une fois finalisé, le document ne pourra plus être modifié.";
                DocumentClient.msgAt = System.currentTimeMillis();
                return;
            }
            save(true);
            send("finaliser", id);
        });
    }

    /** Choix de la couleur du sceau de cire, aligné à droite (se termine en {@code right}). */
    private void sealPicker(GuiGraphics g, JsonObject d, int right, int y) {
        int id = d.get("id").getAsInt();
        int cur = pendingSeal != 0 && pendingSealId == id ? pendingSeal : d.has("sceau") ? d.get("sceau").getAsInt() : Documents.SEALS[0];
        int n = Documents.SEALS.length, size = 9, gap = 3;
        int sx = right - n * (size + gap) + gap;
        s.text(g, "Sceau", sx - 4 - s.width("Sceau", 0), y + 1, MUTED, 0, false);
        for (int k = 0; k < n; k++) {
            int c = Documents.SEALS[k], cx = sx + k * (size + gap);
            boolean on = c == cur, hov = s.over(cx - 1, y - 1, size + 2, size + 2);
            if (on || hov) round(g, cx - 2, y - 2, size + 4, size + 4, 6, on ? INK : 0xFF9AA6B4);
            s.realColors(() -> round(g, cx, y, size, size, 4, 0xFF000000 | c));
            s.hit(cx - 1, y - 1, size + 2, size + 2, LaptopScreen.HitKind.CLICK, () -> {
                pendingSeal = c;
                pendingSealId = id;
                JsonObject o = new JsonObject();
                o.addProperty("id", id);
                o.addProperty("couleur", c);
                send("sceau", o);
            });
        }
    }

    private int pendingSeal, pendingSealId;

    private void renderPreview(GuiGraphics g, JsonObject d, int x, int y, int w, int h) {
        int id = d.get("id").getAsInt();
        boolean quest = str(d, "type").equals("quete");
        // Feuille d'aperçu.
        int ph = h - 26;
        round(g, x, y, w, ph, 4, 0xFFF1EDE2);
        int px = x + 8, pw = w - 16, py = y + 6;
        s.textC(g, quest ? "AVIS DE QUÊTE" : "ANNONCE", x + w / 2, py, quest ? QUEST : NOTICE, 1, false);
        py += 11;
        s.textC(g, s.fit(str(d, "titre"), pw, 2), x + w / 2, py, INK, 2, false);
        py += 13;
        g.fill(px, py, px + pw, py + 1, 0x33000000);
        py += 4;
        int bottom = y + ph - 22;
        for (FormattedCharSequence line : wrapAll(str(d, "texte"), pw)) {
            if (py > bottom - 9) break;
            g.drawString(s.font(), line, px, py, INK, false);
            py += 9;
        }
        String extra = str(d, "recompense"), lieu = str(d, "lieu");
        int ey = y + ph - 20;
        if (!extra.isEmpty()) s.text(g, s.fit((quest ? "Récompense : " : "Contact : ") + extra, pw, 0), px, ey, MUTED, 0, false);
        if (!lieu.isEmpty()) s.text(g, s.fit("Lieu : " + lieu, pw, 0), px, ey + 9, MUTED, 0, false);
        if (d.has("sceau")) {
            // Sceau de cire en haut à gauche de l'aperçu.
            int seal = d.get("sceau").getAsInt();
            s.realColors(() -> {
                round(g, x + 5, y + 4, 10, 10, 5, 0xFF000000 | seal);
                round(g, x + 7, y + 6, 6, 6, 3, 0x33000000);
            });
        }
        if (faction) {
            String by = "par " + str(d, "auteur");
            s.text(g, by, x + w - 6 - s.width(by, 0), y + 4, MUTED, 0, false);
        }
        // Impression : copies, Imprimer, Supprimer.
        int by = y + ph + 6;
        s.text(g, "Copies", x, by + 5, MUTED, 0, false);
        int cx = x + 38;
        s.smallButton(g, cx, by, 16, 18, "-", () -> copies = Math.max(1, copies - 1));
        s.textC(g, String.valueOf(copies), cx + 28, by + 5, INK, 1, false);
        s.smallButton(g, cx + 40, by, 16, 18, "+", () -> copies = Math.min(Documents.MAX_COPIES, copies + 1));
        JsonObject printer = DocumentClient.state.getAsJsonObject("printer");
        boolean linked = printer != null && printer.get("linked").getAsBoolean();
        s.button(g, x + w - 80, by, 80, 18, "Imprimer", linked ? LaptopScreen.BLUE : 0xFF9AA6B4, WHITE, () -> {
            JsonObject o = new JsonObject();
            o.addProperty("id", id);
            o.addProperty("copies", copies);
            send("imprimer", o);
        });
        if (d.get("gerer").getAsBoolean()) {
            String del = "suppr" + id;
            s.smallButton(g, x + w - 148, by, 62, 18, confirming(del) ? "Sûr ?" : "Supprimer", () -> {
                if (confirm(del)) {
                    send("supprimer", id);
                    sel = 0;
                }
            });
        }
    }

    private List<FormattedCharSequence> wrapAll(String text, int w) {
        List<FormattedCharSequence> out = new ArrayList<>();
        for (String para : text.split("\n", -1)) out.addAll(para.isEmpty() ? List.of(FormattedCharSequence.EMPTY) : s.wrap(para, w, 0));
        return out;
    }

    private void renderPrinter(GuiGraphics g, JsonObject st, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + 1, LINE);
        JsonObject p = st.has("printer") ? st.getAsJsonObject("printer") : new JsonObject();
        boolean linked = p.has("linked") && p.get("linked").getAsBoolean();
        int ty = y + (h - 7) / 2 + 1;
        int dot = linked ? (p.get("reachable").getAsBoolean() ? GREEN : 0xFFE0A030) : 0xFF9AA6B4;
        round(g, x + 10, ty, 6, 6, 3, dot);
        if (!linked) {
            s.text(g, s.fit("Aucune imprimante. Ouvre l'imprimante et relie-la à ce terminal (Bluetooth).", w - 30, 0),
                    x + 22, ty - 1, MUTED, 0, false);
            return;
        }
        String info = "ORBIX 24 · papier " + p.get("paper").getAsInt() + " · encre " + p.get("ink").getAsInt() + " pages";
        if (p.get("busy").getAsBoolean()) info += " · impression…";
        else if (!p.get("reachable").getAsBoolean()) info = "ORBIX 24 · hors de portée";
        s.text(g, s.fit(info, w - 130, 0), x + 22, ty - 1, INK, 0, false);
        String key = "deco";
        s.smallButton(g, x + w - 92, y + 4, 84, h - 8, confirming(key) ? "Sûr ?" : "Déconnecter", () -> {
            if (confirm(key)) send("deconnecter", null);
        });
    }

    private static void round(GuiGraphics g, int x, int y, int w, int h, int r, int argb) {
        if ((argb >>> 24) == 0) return;
        fr.pandoramc.station.client.Ui.smoothRound(g, x, y, w, h, r, argb);
    }
}
