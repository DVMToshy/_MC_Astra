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
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * L'appli « Gestion » des terminaux : les ressources de la base (générateur le plus proche), c'est-à-dire ses PNJ marchands et leurs ventes.
 * Monde post-apo : plus d'argent, tout se fait en troc. Onglets Aperçu (trocs du jour et de la semaine, meilleurs
 * articles), PNJ (articles de chaque PNJ : ce qu'il demande, stock, trocs), Journal (tous les échanges), Trocs et Incidents
 * (attaques subies par les PNJ : qui, quand, où, avec quoi). Ouverte à qui connaît le code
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
    /** Filtres de l'onglet Incidents : période (index de PERIODS) et PNJ (identifiant, vide = tous). */
    private int period;
    private String npcFilter = "";
    private static final String[] PERIODS = {"Tout", "Aujourd'hui", "3 jours", "7 jours", "30 jours"};
    private static final int[] PERIOD_DAYS = {0, 1, 3, 7, 30};
    private long polledAt;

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
        String[] tabs = {"Aperçu", "PNJ", "Journal", "Trocs", "Incidents"};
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
        String fname = s.fit(st.get("emblem").getAsString() + " " + st.get("faction").getAsString(), Math.min(150, x + w - 16 - tx), 1);
        s.text(g, fname, x + w - 10 - s.width(fname, 1), y + 11, 0xFF000000 | st.get("color").getAsInt(), 1, false);
        int cy = y + 30, ch = h - 34;
        s.clipBegin(g, x, cy, x + w, y + h);
        switch (tab) {
            case 1 -> renderNpcs(g, st, x + 10, cy, w - 20, ch);
            case 2 -> renderSales(g, st, x + 10, cy, w - 20, ch);
            case 3 -> renderTrocs(g, st, x + 10, cy, w - 20, ch);
            case 4 -> renderIncidents(g, st, x + 10, cy, w - 20, ch);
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
        long today = 0, total = 0;
        for (int k = 0; k < week.size(); k++) {
            long t = week.get(k).has("trocs") ? week.get(k).get("trocs").getAsLong() : 0;
            total += t;
            if (k == week.size() - 1) today = t;
        }
        List<JsonObject> npcs = list(st, "pnj");
        boolean stock = st.has("stock") && st.get("stock").getAsBoolean();
        int offered = 0, out = 0;
        for (JsonObject n : npcs) for (JsonObject a : list(n, "articles")) {
            if (a.has("demande") && !a.get("demande").getAsString().isEmpty()) offered++;
            if (stock && a.get("stock").getAsInt() <= 0) out++;
        }
        // Chiffres clés (plus d'argent : tout se compte en trocs).
        String[][] cards = {{"Trocs aujourd'hui", String.valueOf(today)}, {"Trocs (7 jours)", String.valueOf(total)},
                {"Articles en troc", String.valueOf(offered)}, stock ? new String[] {"Épuisés", String.valueOf(out)}
                : new String[] {"PNJ reliés", String.valueOf(npcs.size())}};
        int cw = (w - 12) / 4;
        for (int k = 0; k < cards.length; k++) {
            int cx = x + k * (cw + 4);
            round(g, cx, y, cw, 34, 6, WHITE);
            s.text(g, cards[k][0], cx + 8, y + 6, MUTED, 0, false);
            s.text(g, s.fit(cards[k][1], cw - 14, 2), cx + 8, y + 18, k == 3 && stock && out > 0 ? RED : INK, 2, false);
        }
        // Meilleurs articles : les plus troqués.
        int ty = y + 46;
        s.text(g, "Articles les plus troqués", x, ty, MUTED, 1, false);
        ty += 13;
        List<JsonObject> arts = new ArrayList<>();
        for (JsonObject n : npcs) for (JsonObject a : list(n, "articles")) if (a.has("trocs") && a.get("trocs").getAsLong() > 0) arts.add(a);
        arts.sort((a, b) -> Long.compare(b.get("trocs").getAsLong(), a.get("trocs").getAsLong()));
        if (arts.isEmpty()) s.text(g, "Aucun troc pour l'instant.", x, ty + 2, MUTED, 0, false);
        for (int k = 0; k < arts.size() && ty < y + h - 10; k++) {
            JsonObject a = arts.get(k);
            if (k % 2 == 0) round(g, x, ty - 2, w, 13, 3, WHITE);
            String demande = a.has("demande") ? a.get("demande").getAsString() : "";
            String nom = a.get("nom").getAsString();
            int nameW = w - 80;
            s.text(g, s.fit(nom, demande.isEmpty() ? nameW : nameW / 2, 0), x + 4, ty, INK, 0, false);
            if (!demande.isEmpty()) {
                int dx = x + 4 + Math.min(s.width(nom, 0), nameW / 2) + 6;
                s.text(g, s.fit("contre " + demande, x + 4 + nameW - dx, 0), dx, ty, AMBER, 0, false);
            }
            long tr = a.get("trocs").getAsLong();
            String q = tr + (tr > 1 ? " trocs" : " troc");
            s.text(g, q, x + w - 4 - s.width(q, 1), ty, INK, 1, false);
            ty += 13;
        }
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
        int cStock = x + w - 90, cTroc = x + w;
        s.text(g, "Article", x + 8, y, MUTED, 0, false);
        s.text(g, "Demande en échange", x + w / 3, y, MUTED, 0, false);
        if (stock) s.text(g, "Stock", cStock, y, MUTED, 0, false);
        s.text(g, "Trocs", cTroc - s.width("Trocs", 0), y, MUTED, 0, false);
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
                // Ce que le PNJ demande en échange (plus d'argent : sans troc, l'article n'est pas proposé).
                String demande = a.has("demande") ? a.get("demande").getAsString() : "";
                int dx = x + w / 3, dEnd = (stock ? cStock : cTroc - 40) - 6;
                s.text(g, s.fit(a.get("nom").getAsString(), dx - x - 14, 0), x + 8, ry + 3, INK, 0, false);
                s.text(g, s.fit(demande.isEmpty() ? "Pas de troc : non proposé" : demande, dEnd - dx, 0), dx, ry + 3,
                        demande.isEmpty() ? MUTED : AMBER, 0, false);
                if (stock) {
                    int left = a.get("stock").getAsInt();
                    s.text(g, left <= 0 ? "Épuisé" : String.valueOf(left), cStock, ry + 3, left <= 0 ? RED : left < 5 ? AMBER : INK, 0, false);
                }
                long tr = a.has("trocs") ? a.get("trocs").getAsLong() : 0;
                String trs = String.valueOf(tr);
                s.text(g, trs, cTroc - s.width(trs, 0), ry + 3, tr > 0 ? AMBER : MUTED, 0, false);
                g.fill(x + 6, ry + rowH - 1, x + w - 2, ry + rowH, 0x0F000000);
            }
            ry += rowH;
        }
    }

    // --- Ventes ------------------------------------------------------------------------------------

    private void renderSales(GuiGraphics g, JsonObject st, int x, int y, int w, int h) {
        List<JsonObject> sales = list(st, "ventes");
        if (sales.isEmpty()) {
            s.textC(g, "Aucun échange pour l'instant.", x + w / 2, y + h / 2 - 4, MUTED, 0, false);
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm");
        int rowH = 15, visible = Math.max(1, (h - 12) / rowH);
        scroll = Mth.clamp(scroll, 0, Math.max(0, sales.size() - visible));
        s.text(g, "Date", x + 4, y, MUTED, 0, false);
        s.text(g, "PNJ", x + 70, y, MUTED, 0, false);
        s.text(g, "Joueur", x + 150, y, MUTED, 0, false);
        s.text(g, "A pris", x + 228, y, MUTED, 0, false);
        int recX = x + 228 + (w - 228) / 2;
        s.text(g, "A donné", recX, y, MUTED, 0, false);
        int ry = y + 12;
        for (int k = scroll; k < sales.size() && k < scroll + visible; k++) {
            JsonObject v = sales.get(k);
            if (k % 2 == 0) round(g, x, ry, w, rowH - 1, 3, WHITE);
            s.text(g, fmt.format(new Date(v.get("t").getAsLong())), x + 4, ry + 3, MUTED, 0, false);
            s.text(g, s.fit(v.get("pnj").getAsString(), 74, 0), x + 70, ry + 3, INK, 0, false);
            s.text(g, s.fit(v.get("acheteur").getAsString(), 74, 0), x + 150, ry + 3, INK, 0, false);
            String art = v.get("article").getAsString() + (v.get("qte").getAsInt() > 1 ? "  ×" + v.get("qte").getAsInt() : "");
            // Plus d'argent : on montre ce que le joueur a donné (« — » pour une ancienne vente en argent).
            boolean troc = v.has("troc") && v.get("troc").getAsBoolean();
            String recu = troc && v.has("recu") ? v.get("recu").getAsString() : "—";
            s.text(g, s.fit(art, recX - x - 232, 0), x + 228, ry + 3, INK, 0, false);
            s.text(g, s.fit(recu, x + w - recX - 4, 0), recX, ry + 3, troc ? AMBER : MUTED, 0, false);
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

    // --- Incidents -----------------------------------------------------------------------------------

    /**
     * Attaques contre les PNJ marchands : résumé (aujourd'hui, 7 jours, agresseur le plus fréquent), filtres (période et
     * PNJ) puis la liste.
     */
    private void renderIncidents(GuiGraphics g, JsonObject st, int x, int y, int w, int h) {
        List<JsonObject> raw = list(st, "incidents");
        // PNJ présents dans les incidents (même nom → on ajoute la position pour les distinguer).
        java.util.LinkedHashMap<String, String> npcs = new java.util.LinkedHashMap<>();
        java.util.Map<String, Integer> sameName = new java.util.HashMap<>();
        for (JsonObject v : raw) {
            String id = npcId(v);
            if (npcs.putIfAbsent(id, v.get("pnj").getAsString()) == null) sameName.merge(v.get("pnj").getAsString(), 1, Integer::sum);
        }
        for (JsonObject v : raw) {
            String id = npcId(v), name = v.get("pnj").getAsString();
            if (sameName.getOrDefault(name, 0) > 1 && npcs.get(id).equals(name)) npcs.put(id, name + " (" + v.get("pos").getAsString() + ")");
        }
        if (!npcFilter.isEmpty() && !npcs.containsKey(npcFilter)) npcFilter = "";
        // Le filtre PNJ s'applique aux chiffres du haut ; la période seulement à la liste.
        List<JsonObject> mine = new ArrayList<>();
        for (JsonObject v : raw) if (npcFilter.isEmpty() || npcFilter.equals(npcId(v))) mine.add(v);
        long now = System.currentTimeMillis(), dayMs = 86_400_000L;
        java.time.LocalDate today = java.time.LocalDate.now();
        int nToday = 0, nWeek = 0, kills = 0;
        java.util.Map<String, Integer> byWho = new java.util.HashMap<>();
        List<JsonObject> all = new ArrayList<>();
        for (JsonObject v : mine) {
            long t = v.get("t").getAsLong();
            java.time.LocalDate d = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).toLocalDate();
            if (d.equals(today)) nToday++;
            if (now - t < 7 * dayMs) {
                nWeek++;
                byWho.merge(v.get("qui").getAsString(), 1, Integer::sum);
                if (v.get("tue").getAsBoolean()) kills++;
            }
            // Période : « Aujourd'hui » = depuis minuit, « N jours » = aujourd'hui et les N-1 jours d'avant.
            int days = PERIOD_DAYS[period];
            if (days == 0 || !d.isBefore(today.minusDays(days - 1))) all.add(v);
        }
        String top = "—";
        int topN = 0;
        for (java.util.Map.Entry<String, Integer> e : byWho.entrySet()) if (e.getValue() > topN) {
            topN = e.getValue();
            top = e.getKey();
        }
        String[][] cards = {{"Attaques aujourd'hui", String.valueOf(nToday)}, {"Attaques (7 jours)", String.valueOf(nWeek)},
                {"PNJ tués (7 jours)", String.valueOf(kills)}, {"Agresseur le plus fréquent", top}};
        int cw = (w - 12) / 4;
        for (int k = 0; k < cards.length; k++) {
            int cx = x + k * (cw + 4);
            round(g, cx, y, cw, 30, 6, WHITE);
            s.text(g, s.fit(cards[k][0], cw - 12, 0), cx + 8, y + 5, MUTED, 0, false);
            boolean red = (k < 3 && !cards[k][1].equals("0")) || (k == 3 && topN > 0);
            s.text(g, s.fit(cards[k][1], cw - 14, k == 3 ? 1 : 2), cx + 8, y + (k == 3 ? 17 : 15), red ? RED : INK, k == 3 ? 1 : 2, false);
        }
        // Filtres : période (pastilles) à gauche, PNJ (< nom >) à droite.
        int fy = y + 35, fx = x;
        for (int k = 0; k < PERIODS.length; k++) {
            int pw = s.width(PERIODS[k], 0) + 10;
            boolean on = period == k, hov = s.over(fx, fy, pw, 13);
            round(g, fx, fy, pw, 13, 4, on ? INK : hov ? LINE : 0x14000000);
            s.text(g, PERIODS[k], fx + 5, fy + 3, on ? WHITE : INK, 0, false);
            final int p = k;
            s.hit(fx, fy, pw, 13, LaptopScreen.HitKind.CLICK, () -> {
                period = p;
                scroll = 0;
            });
            fx += pw + 3;
        }
        List<String> ids = new ArrayList<>(npcs.keySet());
        ids.add(0, "");
        int cur = Math.max(0, ids.indexOf(npcFilter));
        String label = s.fit(npcFilter.isEmpty() ? "Tous les PNJ" : npcs.get(npcFilter), Math.max(40, x + w - fx - 44), 0);
        int lw = s.width(label, 0) + 12, rx = x + w - 13, lx = rx - 3 - lw, lxBtn = lx - 16;
        String[] arrows = {"<", ">"};
        int[] ax = {lxBtn, rx};
        for (int k = 0; k < 2; k++) {
            boolean hov = s.over(ax[k], fy, 13, 13);
            round(g, ax[k], fy, 13, 13, 4, hov ? LINE : 0x14000000);
            s.textC(g, arrows[k], ax[k] + 7, fy + 3, INK, 0, false);
            final int step = k == 0 ? -1 : 1;
            s.hit(ax[k], fy, 13, 13, LaptopScreen.HitKind.CLICK, () -> {
                npcFilter = ids.get(Math.floorMod(cur + step, ids.size()));
                scroll = 0;
            });
        }
        round(g, lx, fy, lw, 13, 4, npcFilter.isEmpty() ? 0x14000000 : 0x33B7791F);
        s.text(g, label, lx + 6, fy + 3, npcFilter.isEmpty() ? INK : AMBER, 0, false);
        s.hit(lx, fy, lw, 13, LaptopScreen.HitKind.CLICK, () -> {
            npcFilter = ids.get((cur + 1) % ids.size());
            scroll = 0;
        });

        int ly = y + 54, lh = h - 54;
        if (all.isEmpty()) {
            s.textC(g, raw.isEmpty() ? "Aucune attaque contre les PNJ de la faction." : "Aucune attaque pour ces filtres.",
                    x + w / 2, ly + lh / 2 - 4, MUTED, 0, false);
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm");
        int rowH = 24, visible = Math.max(1, (lh - 12) / rowH);
        scroll = Mth.clamp(scroll, 0, Math.max(0, all.size() - visible));
        int cPnj = x + 66, cWho = x + 66 + (w - 66) * 28 / 100, cRes = x + w - 4;
        s.text(g, "Quand", x + 4, ly, MUTED, 0, false);
        s.text(g, "PNJ attaqué", cPnj, ly, MUTED, 0, false);
        s.text(g, "Par qui", cWho, ly, MUTED, 0, false);
        s.text(g, "Bilan", cRes - s.width("Bilan", 0), ly, MUTED, 0, false);
        int ry = ly + 12;
        for (int k = scroll; k < all.size() && k < scroll + visible; k++) {
            JsonObject v = all.get(k);
            boolean tue = v.get("tue").getAsBoolean();
            round(g, x, ry, w, rowH - 2, 4, tue ? 0xFFFBE9E7 : WHITE);
            // Quand : date réelle + jour en jeu.
            s.text(g, fmt.format(new Date(v.get("t").getAsLong())), x + 4, ry + 2, INK, 0, false);
            s.text(g, "Jour " + v.get("jour").getAsInt() + " en jeu", x + 4, ry + 12, MUTED, 0, false);
            // PNJ et sa position.
            s.text(g, s.fit(v.get("pnj").getAsString(), cWho - cPnj - 6, 0), cPnj, ry + 2, INK, 0, false);
            s.text(g, s.fit(v.get("pos").getAsString(), cWho - cPnj - 6, 0), cPnj, ry + 12, MUTED, 0, false);
            // Bilan (à droite) : tué / blessé / indemne + coups et PV perdus.
            String genre = v.get("genre").getAsString();
            double pv = v.get("degats").getAsDouble();
            int coups = v.get("coups").getAsInt();
            String res = tue ? "Tué" : pv > 0 ? "Blessé" : "Indemne";
            int resW = s.width(res, 0) + 8, resX = cRes - resW;
            round(g, resX, ry + 1, resW, 10, 3, tue ? 0x33B3261E : pv > 0 ? 0x33B7791F : 0x221E8F5A);
            s.text(g, res, resX + 4, ry + 2, tue ? RED : pv > 0 ? AMBER : GREEN, 0, false);
            String detail = coups + (coups > 1 ? " coups" : " coup") + (pv > 0 ? " · " + fmtPv(pv) + " PV" : "");
            s.text(g, detail, cRes - s.width(detail, 0), ry + 12, MUTED, 0, false);
            // Agresseur : nom + genre (joueur, monstre, créature) et arme.
            int whoEnd = Math.min(resX, cRes - s.width(detail, 0)) - 8;
            String tag = genre.equals("joueur") ? "Joueur" : genre.equals("monstre") ? "Monstre" : "Créature";
            int tagW = s.width(tag, 0) + 8, tagColor = genre.equals("joueur") ? 0xFF2F5D9E : genre.equals("monstre") ? RED : AMBER;
            round(g, cWho, ry + 1, tagW, 10, 3, (tagColor & 0x00FFFFFF) | 0x2A000000);
            s.text(g, tag, cWho + 4, ry + 2, tagColor, 0, false);
            s.text(g, s.fit(v.get("qui").getAsString(), whoEnd - cWho - tagW - 4, 0), cWho + tagW + 4, ry + 2, INK, 0, false);
            String arme = v.get("arme").getAsString();
            long dur = (v.get("fin").getAsLong() - v.get("t").getAsLong()) / 1000;
            String sub = (arme.isEmpty() ? genre.equals("joueur") ? "À mains nues" : "" : "Avec " + arme) + (dur >= 5 ? (arme.isEmpty() && !genre.equals("joueur") ? "Pendant " : " · pendant ") + (dur >= 60 ? dur / 60 + " min" : dur + " s") : "");
            s.text(g, s.fit(sub, whoEnd - cWho, 0), cWho, ry + 12, MUTED, 0, false);
            ry += rowH;
        }
    }

    /** Identifiant du PNJ d'un incident (les anciens n'en ont pas : leur nom sert d'identifiant). */
    private static String npcId(JsonObject v) {
        String id = v.has("pnjId") ? v.get("pnjId").getAsString() : "";
        return id.isEmpty() ? "nom:" + v.get("pnj").getAsString() : id;
    }

    private static String fmtPv(double pv) {
        return pv == Math.floor(pv) ? String.valueOf((long) pv) : String.format(java.util.Locale.FRANCE, "%.1f", pv);
    }

    private static void round(GuiGraphics g, int x, int y, int w, int h, int r, int argb) {
        if ((argb >>> 24) == 0 || w <= 0 || h <= 0) return;
        fr.pandoramc.station.client.Ui.smoothRound(g, x, y, w, h, r, argb);
    }
}
