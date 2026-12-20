package fr.pandoramc.laptop.client;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.generateur.Ressources;
import fr.pandoramc.money.Money;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * L'appli « Gestion » des terminaux : les ressources de la base (générateur le plus proche), c'est-à-dire ses PNJ marchands et leurs ventes.
 * Onglets Aperçu (caisse, recette du jour et de la semaine, graphique sur 7 jours, meilleurs articles), PNJ
 * (articles de chaque PNJ : prix, stock, vendus, recette) et Ventes (journal des achats). Ouverte à qui connaît le code
 * du terminal. Tout vient du serveur (voir {@link Ressources}).
 */
public final class GestionApp {
    private static final int INK = LaptopScreen.INK, MUTED = LaptopScreen.MUTED_INK, WHITE = 0xFFFFFFFF, LINE = 0xFFE3E8EE,
            GREEN = 0xFF1E8F5A, RED = 0xFFB3261E, AMBER = 0xFFB7791F;
    private static final String[] DAYS = {"", "L", "M", "M", "J", "V", "S", "D"};

    static JsonObject state;
    static String msg = "";
    static long msgAt;

    public static void install() {
        Ressources.onState = p -> {
            try {
                state = JsonParser.parseString(p.json()).getAsJsonObject();
            } catch (Exception e) {
                return;
            }
            if (!p.msg().isEmpty()) {
                msg = p.msg();
                msgAt = System.currentTimeMillis();
            }
        };
    }

    private final LaptopScreen s;
    private final BlockPos pos;
    private int tab, scroll;
    private long polledAt;
    private final LaptopScreen.Field amount = new LaptopScreen.Field(12, false, false, "Montant ($)");

    GestionApp(LaptopScreen screen, BlockPos pos) {
        this.s = screen;
        this.pos = pos;
        state = null;
        send("etat", null);
        polledAt = Util.getMillis();
    }

    private void send(String op, JsonObject extra) {
        JsonObject o = extra == null ? new JsonObject() : extra;
        o.addProperty("op", op);
        PacketDistributor.sendToServer(new Ressources.ActionPayload(pos, o.toString()));
    }

    void scrolled(double dy) {
        scroll = Math.max(0, scroll - (int) Math.signum(dy));
    }

    private static List<JsonObject> list(JsonObject o, String key) {
        List<JsonObject> out = new ArrayList<>();
        if (o != null && o.has(key)) for (JsonElement e : o.getAsJsonArray(key)) out.add(e.getAsJsonObject());
        return out;
    }

    void render(GuiGraphics g, int x, int y, int w, int h, long now) {
        if (Util.getMillis() - polledAt > 3000) {
            polledAt = Util.getMillis();
            send("etat", null);
        }
        JsonObject st = state;
        if (st == null) {
            LaptopScreen.spinner(g, x + w / 2, y + h / 2 - 6, 5, 0x5B6B7E);
            s.textC(g, "Chargement…", x + w / 2, y + h / 2 + 6, MUTED, 0, false);
            return;
        }
        if (st.get("faction").getAsString().isEmpty()) {
            s.textC(g, "Aucun générateur à portée : pas de faction à gérer.", x + w / 2, y + h / 2 - 4, MUTED, 0, false);
            return;
        }
        if (!st.get("voir").getAsBoolean()) {
            s.textC(g, "Accès refusé pour ton grade dans " + st.get("faction").getAsString() + ".", x + w / 2, y + h / 2 - 8, INK, 1, false);
            s.textC(g, "Il faut le droit « Voir la gestion ».", x + w / 2, y + h / 2 + 4, MUTED, 0, false);
            return;
        }
        String[] tabs = {"Aperçu", "PNJ", "Ventes", "Trocs"};
        int tx = x + 8;
        for (int k = 0; k < tabs.length; k++) {
            int tw = s.width(tabs[k], 1) + 16;
            boolean on = tab == k, hov = s.over(tx, y + 6, tw, 18);
            round(g, tx, y + 6, tw, 18, 6, on ? INK : hov ? LINE : 0x00000000);
            s.textC(g, tabs[k], tx + tw / 2, y + 11, on ? WHITE : INK, 1, false);
            final int t = k;
            s.hit(tx, y + 6, tw, 18, LaptopScreen.HitKind.CLICK, () -> {
                tab = t;
                scroll = 0;
            });
            tx += tw + 4;
        }
        String fname = s.fit(st.get("emblem").getAsString() + " " + st.get("faction").getAsString(), 150, 1);
        s.text(g, fname, x + w - 10 - s.width(fname, 1), y + 11, 0xFF000000 | st.get("color").getAsInt(), 1, false);
        int cy = y + 30, ch = h - 34;
        s.clipBegin(g, x, cy, x + w, y + h);
        switch (tab) {
            case 1 -> renderNpcs(g, st, x + 10, cy, w - 20, ch);
            case 2 -> renderSales(g, st, x + 10, cy, w - 20, ch);
            case 3 -> renderTrocs(g, st, x + 10, cy, w - 20, ch);
            default -> renderOverview(g, st, x + 10, cy, w - 20, ch);
        }
        s.clipEnd(g);

        long age = System.currentTimeMillis() - msgAt;
        if (!msg.isEmpty() && age < 3500 && msgAt > 0) {
            String m = s.fit(msg, w - 40, 1);
            int mw = s.width(m, 1) + 20, mx = x + (w - mw) / 2, my = y + h - 22;
            g.pose().pushPose();
            g.pose().translate(0, 0, 60);
            round(g, mx, my, mw, 16, 6, 0xEE2B3440);
            s.text(g, m, mx + 10, my + 4, WHITE, 1, false);
            g.pose().popPose();
        }
    }

    // --- Aperçu ------------------------------------------------------------------------------------

    private void renderOverview(GuiGraphics g, JsonObject st, int x, int y, int w, int h) {
        List<JsonObject> week = list(st, "semaine");
        long today = week.isEmpty() ? 0 : week.get(week.size() - 1).get("montant").getAsLong();
        long total = 0, max = 1;
        for (JsonObject d : week) {
            total += d.get("montant").getAsLong();
            max = Math.max(max, d.get("montant").getAsLong());
        }
        List<JsonObject> npcs = list(st, "pnj");
        // Chiffres clés.
        long caisse = st.has("caisse") ? st.get("caisse").getAsLong() : 0;
        long trocs = 0;
        for (JsonObject d : week) if (d.has("trocs")) trocs += d.get("trocs").getAsLong();
        String[][] cards = {{"Caisse", Money.format(caisse)}, {"Aujourd'hui", Money.format(today)},
                {"7 derniers jours", Money.format(total)}, {"Trocs (7 jours)", String.valueOf(trocs)}};
        int cw = (w - 12) / 4;
        for (int k = 0; k < cards.length; k++) {
            int cx = x + k * (cw + 4);
            round(g, cx, y, cw, 34, 6, WHITE);
            s.text(g, cards[k][0], cx + 8, y + 6, MUTED, 0, false);
            s.text(g, s.fit(cards[k][1], cw - 14, 2), cx + 8, y + 18, INK, 2, false);
        }
        int top = y + 40;
        // Retrait de la caisse vers son compte en banque (droit « Retirer l'argent de la caisse »).
        if (st.get("retirer").getAsBoolean()) {
            s.field(g, amount, x, top, 110, 18, false, false);
            s.button(g, x + 114, top, 130, 18, "Retirer vers ma banque", LaptopScreen.BLUE, WHITE, () -> withdraw(false));
            s.smallButton(g, x + 248, top, 40, 18, "Tout", () -> withdraw(true));
            top += 24;
        }
        // Graphique des 7 jours.
        int gy = top, gh = Math.max(50, h - (top - y) - 64), gw = w;
        round(g, x, gy, gw, gh, 6, WHITE);
        s.text(g, "Recette par jour", x + 8, gy + 6, MUTED, 0, false);
        int bars = Math.max(1, week.size()), area = gh - 34, bw = Math.max(8, (gw - 24) / bars - 8);
        for (int k = 0; k < week.size(); k++) {
            JsonObject d = week.get(k);
            long v = d.get("montant").getAsLong();
            int bh = (int) Math.round(area * (double) v / max);
            int bx = x + 12 + k * ((gw - 24) / bars) + ((gw - 24) / bars - bw) / 2, by = gy + 18 + area - bh;
            boolean last = k == week.size() - 1;
            if (bh > 0) round(g, bx, by, bw, bh, Math.min(3, bw / 2), last ? 0xFF3D8BD9 : 0xFF9DBEE6);
            else g.fill(bx, gy + 18 + area - 1, bx + bw, gy + 18 + area, LINE);
            s.textC(g, DAYS[Mth.clamp(d.get("jour").getAsInt(), 0, 7)], bx + bw / 2, gy + gh - 12, last ? INK : MUTED, 0, false);
            if (s.over(bx - 2, gy + 14, bw + 4, area + 6)) {
                String lbl = Money.format(v);
                int lw = s.width(lbl, 0) + 8;
                round(g, bx + bw / 2 - lw / 2, Math.max(gy + 2, by - 14), lw, 12, 4, 0xEE2B3440);
                s.textC(g, lbl, bx + bw / 2, Math.max(gy + 2, by - 14) + 2, WHITE, 0, false);
            }
        }
        // Meilleurs articles (toutes ventes).
        int ty = gy + gh + 8;
        s.text(g, "Meilleurs articles", x, ty, MUTED, 1, false);
        ty += 12;
        List<JsonObject> arts = new ArrayList<>();
        for (JsonObject n : npcs) for (JsonObject a : list(n, "articles")) if (a.get("vendus").getAsLong() > 0) arts.add(a);
        arts.sort((a, b) -> Long.compare(b.get("recette").getAsLong(), a.get("recette").getAsLong()));
        if (arts.isEmpty()) s.text(g, "Aucune vente pour l'instant.", x, ty + 2, MUTED, 0, false);
        for (int k = 0; k < Math.min(4, arts.size()) && ty < y + h - 10; k++) {
            JsonObject a = arts.get(k);
            s.text(g, s.fit(a.get("nom").getAsString(), w - 170, 0), x, ty, INK, 0, false);
            // Les trocs (payés en items, 0 $) sont comptés à part : la recette ne vient que des ventes en argent.
            long tr = a.has("trocs") ? a.get("trocs").getAsLong() : 0, sold = a.get("vendus").getAsLong() - tr;
            String q = sold + (sold > 1 ? " vendus" : " vendu") + (tr > 0 ? " · " + tr + " troc" + (tr > 1 ? "s" : "") : "");
            s.text(g, q, x + w - 150, ty, MUTED, 0, false);
            String r = Money.format(a.get("recette").getAsLong());
            s.text(g, r, x + w - s.width(r, 1), ty, GREEN, 1, false);
            ty += 11;
        }
    }

    private void withdraw(boolean all) {
        long cents = all ? Long.MAX_VALUE : Money.parse(amount.value);
        if (cents <= 0) {
            msg = "Montant invalide.";
            msgAt = System.currentTimeMillis();
            return;
        }
        JsonObject o = new JsonObject();
        o.addProperty("montant", cents);
        send("retirer", o);
        amount.value = "";
        s.focus = null;
    }

    // --- PNJ ---------------------------------------------------------------------------------------

    private void renderNpcs(GuiGraphics g, JsonObject st, int x, int y, int w, int h) {
        List<JsonObject> npcs = list(st, "pnj");
        if (npcs.isEmpty()) {
            s.textC(g, "Aucun PNJ marchand n'est relié à la faction.", x + w / 2, y + h / 2 - 8, INK, 0, false);
            s.textC(g, "Un administrateur le relie depuis le menu du PNJ.", x + w / 2, y + h / 2 + 4, MUTED, 0, false);
            return;
        }
        boolean stock = st.has("stock") && st.get("stock").getAsBoolean();
        // Lignes à plat (en-tête de PNJ puis ses articles), pour défiler ligne par ligne.
        List<Object[]> rows = new ArrayList<>();
        for (JsonObject n : npcs) {
            rows.add(new Object[] {n});
            for (JsonObject a : list(n, "articles")) rows.add(new Object[] {null, a});
        }
        int rowH = 14, visible = Math.max(1, (h - 14) / rowH);
        scroll = Mth.clamp(scroll, 0, Math.max(0, rows.size() - visible));
        int cPrice = x + w - (stock ? 250 : 200), cStock = x + w - 190, cSold = x + w - 140, cTroc = x + w - 95, cRev = x + w;
        s.text(g, "Article", x + 8, y, MUTED, 0, false);
        s.text(g, "Prix", cPrice, y, MUTED, 0, false);
        if (stock) s.text(g, "Stock", cStock, y, MUTED, 0, false);
        s.text(g, "Vendus", cSold, y, MUTED, 0, false);
        s.text(g, "Trocs", cTroc, y, MUTED, 0, false);
        s.text(g, "Recette", cRev - s.width("Recette", 0), y, MUTED, 0, false);
        int ry = y + 12;
        for (int k = scroll; k < rows.size() && k < scroll + visible; k++) {
            Object[] r = rows.get(k);
            if (r[0] != null) {
                JsonObject n = (JsonObject) r[0];
                round(g, x, ry, w, rowH - 1, 4, 0xFFE7EDF5);
                String head = n.get("nom").getAsString() + (n.get("groupe").getAsString().isEmpty() ? "" : " · " + n.get("groupe").getAsString());
                s.text(g, s.fit(head, w - 90, 1), x + 6, ry + 3, INK, 1, false);
                String p = n.get("pos").getAsString();
                s.text(g, p, x + w - 6 - s.width(p, 0), ry + 3, MUTED, 0, false);
            } else {
                JsonObject a = (JsonObject) r[1];
                // Troc : les items demandés s'affichent après le nom de l'article.
                String demande = a.has("demande") ? a.get("demande").getAsString() : "";
                long prix = a.get("prix").getAsLong();
                String nom = a.get("nom").getAsString();
                int nameW = cPrice - x - 14;
                s.text(g, s.fit(nom, demande.isEmpty() ? nameW : nameW / 2, 0), x + 8, ry + 3, INK, 0, false);
                if (!demande.isEmpty()) {
                    int dx = x + 8 + Math.min(s.width(nom, 0), nameW / 2) + 6;
                    s.text(g, s.fit("contre " + demande, x + 8 + nameW - dx, 0), dx, ry + 3, AMBER, 0, false);
                }
                String prixTxt = demande.isEmpty() ? Money.format(prix) : prix > 0 ? Money.format(prix) + " / troc" : "Troc";
                s.text(g, prixTxt, cPrice, ry + 3, demande.isEmpty() ? MUTED : AMBER, 0, false);
                if (stock) {
                    int left = a.get("stock").getAsInt();
                    s.text(g, left <= 0 ? "Épuisé" : String.valueOf(left), cStock, ry + 3, left <= 0 ? RED : left < 5 ? AMBER : INK, 0, false);
                }
                // « Vendus » = ventes en argent ; les trocs ont leur colonne.
                long tr = a.has("trocs") ? a.get("trocs").getAsLong() : 0;
                s.text(g, String.valueOf(a.get("vendus").getAsLong() - tr), cSold, ry + 3, INK, 0, false);
                s.text(g, String.valueOf(tr), cTroc, ry + 3, tr > 0 ? AMBER : MUTED, 0, false);
                String rev = Money.format(a.get("recette").getAsLong());
                s.text(g, rev, cRev - s.width(rev, 0), ry + 3, GREEN, 0, false);
                g.fill(x + 6, ry + rowH - 1, x + w - 2, ry + rowH, 0x0F000000);
            }
            ry += rowH;
        }
    }

    // --- Ventes ------------------------------------------------------------------------------------

    private void renderSales(GuiGraphics g, JsonObject st, int x, int y, int w, int h) {
        List<JsonObject> sales = list(st, "ventes");
        if (sales.isEmpty()) {
            s.textC(g, "Aucune vente pour l'instant.", x + w / 2, y + h / 2 - 4, MUTED, 0, false);
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm");
        int rowH = 15, visible = Math.max(1, (h - 12) / rowH);
        scroll = Mth.clamp(scroll, 0, Math.max(0, sales.size() - visible));
        s.text(g, "Date", x + 4, y, MUTED, 0, false);
        s.text(g, "PNJ", x + 70, y, MUTED, 0, false);
        s.text(g, "Acheteur", x + 150, y, MUTED, 0, false);
        s.text(g, "Article", x + 228, y, MUTED, 0, false);
        s.text(g, "Montant", x + w - 4 - s.width("Montant", 0), y, MUTED, 0, false);
        int ry = y + 12;
        for (int k = scroll; k < sales.size() && k < scroll + visible; k++) {
            JsonObject v = sales.get(k);
            if (k % 2 == 0) round(g, x, ry, w, rowH - 1, 3, WHITE);
            s.text(g, fmt.format(new Date(v.get("t").getAsLong())), x + 4, ry + 3, MUTED, 0, false);
            s.text(g, s.fit(v.get("pnj").getAsString(), 74, 0), x + 70, ry + 3, INK, 0, false);
            s.text(g, s.fit(v.get("acheteur").getAsString(), 74, 0), x + 150, ry + 3, INK, 0, false);
            String art = v.get("article").getAsString() + (v.get("qte").getAsInt() > 1 ? "  ×" + v.get("qte").getAsInt() : "");
            boolean troc = v.has("troc") && v.get("troc").getAsBoolean();
            String m = troc ? "Troc" : Money.format(v.get("montant").getAsLong());
            s.text(g, s.fit(art, w - 228 - s.width(m, 0) - 14, 0), x + 228, ry + 3, INK, 0, false);
            s.text(g, m, x + w - 4 - s.width(m, 0), ry + 3, troc ? AMBER : GREEN, 0, false);
            if (troc && s.over(x, ry, w, rowH - 1)) {
                String tip = s.fit("Reçu : " + v.get("recu").getAsString(), w - 20, 0);
                int tw = s.width(tip, 0) + 10;
                g.pose().pushPose();
                g.pose().translate(0, 0, 50);
                round(g, x + w - tw, ry - 13, tw, 12, 4, 0xEE2B3440);
                s.text(g, tip, x + w - tw + 5, ry - 11, WHITE, 0, false);
                g.pose().popPose();
            }
            ry += rowH;
        }
    }

    // --- Trocs --------------------------------------------------------------------------------------

    /** Trocs : graphique du nombre de trocs sur 7 jours, items reçus, derniers trocs. */
    private void renderTrocs(GuiGraphics g, JsonObject st, int x, int y, int w, int h) {
        List<JsonObject> week = list(st, "semaine");
        long max = 1, total = 0;
        for (JsonObject d : week) {
            long v = d.has("trocs") ? d.get("trocs").getAsLong() : 0;
            max = Math.max(max, v);
            total += v;
        }
        // Graphique.
        int gw = 150, gh = 70;
        round(g, x, y, gw, gh, 6, WHITE);
        s.text(g, "Trocs par jour · " + total, x + 8, y + 5, MUTED, 0, false);
        int bars = Math.max(1, week.size()), area = gh - 30, step = (gw - 16) / bars, bw = Math.max(6, step - 6);
        for (int k = 0; k < week.size(); k++) {
            JsonObject d = week.get(k);
            long v = d.has("trocs") ? d.get("trocs").getAsLong() : 0;
            int bh = (int) Math.round(area * (double) v / max);
            int bx = x + 8 + k * step + (step - bw) / 2, by = y + 16 + area - bh;
            boolean last = k == week.size() - 1;
            if (bh > 0) round(g, bx, by, bw, bh, 2, last ? 0xFFD08A1E : 0xFFEBC27E);
            else g.fill(bx, y + 16 + area - 1, bx + bw, y + 16 + area, LINE);
            s.textC(g, DAYS[Mth.clamp(d.get("jour").getAsInt(), 0, 7)], bx + bw / 2, y + gh - 11, last ? INK : MUTED, 0, false);
        }
        // Items reçus.
        int ly = y + gh + 8;
        s.text(g, "Items reçus en troc", x, ly, MUTED, 1, false);
        ly += 12;
        List<JsonObject> got = list(st, "recus");
        if (got.isEmpty()) s.text(g, "Aucun troc pour l'instant.", x, ly, MUTED, 0, false);
        for (int k = 0; k < got.size() && ly < y + h - 10; k++) {
            JsonObject v = got.get(k);
            s.text(g, s.fit(v.get("nom").getAsString(), gw - 40, 0), x, ly, INK, 0, false);
            String q = "×" + v.get("qte").getAsLong();
            s.text(g, q, x + gw - s.width(q, 1), ly, AMBER, 1, false);
            ly += 11;
        }
        // Derniers trocs.
        int rx = x + gw + 12, rw = w - gw - 12;
        s.text(g, "Derniers trocs", rx, y, MUTED, 1, false);
        int ry = y + 13;
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm");
        int shown = 0;
        for (JsonObject v : list(st, "ventes")) {
            if (!v.has("troc") || !v.get("troc").getAsBoolean()) continue;
            if (ry > y + h - 24) break;
            round(g, rx, ry, rw, 22, 4, WHITE);
            String art = v.get("article").getAsString() + (v.get("qte").getAsInt() > 1 ? "  ×" + v.get("qte").getAsInt() : "");
            String when = fmt.format(new Date(v.get("t").getAsLong()));
            int whenX = rx + rw - 4 - s.width(when, 0);
            s.text(g, when, whenX, ry + 2, MUTED, 0, false);
            // À quel PNJ le troc a été fait (les items sont dans SON coffre de vente).
            String pnj = s.fit("chez " + v.get("pnj").getAsString(), Math.max(30, (whenX - rx) / 2), 0);
            int pw = s.width(pnj, 0) + 8, px = whenX - 6 - pw;
            round(g, px, ry + 1, pw, 10, 3, 0x2AF0B050);
            s.text(g, pnj, px + 4, ry + 2, AMBER, 0, false);
            s.text(g, s.fit(art, px - rx - 10, 0), rx + 5, ry + 2, INK, 0, false);
            s.text(g, s.fit(v.get("acheteur").getAsString() + " a donné " + v.get("recu").getAsString(), rw - 10, 0), rx + 5, ry + 12, AMBER, 0, false);
            ry += 25;
            shown++;
        }
        if (shown == 0) s.text(g, "Rien pour l'instant.", rx, ry, MUTED, 0, false);
    }

    private static void round(GuiGraphics g, int x, int y, int w, int h, int r, int argb) {
        if ((argb >>> 24) == 0 || w <= 0 || h <= 0) return;
        fr.pandoramc.station.client.Ui.smoothRound(g, x, y, w, h, r, argb);
    }
}
