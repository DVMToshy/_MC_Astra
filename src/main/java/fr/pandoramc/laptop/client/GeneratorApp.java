package fr.pandoramc.laptop.client;

import com.google.gson.JsonObject;

import fr.pandoramc.generateur.Ressources;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * L'appli « Générateur » des terminaux : l'état du générateur le plus proche, auquel le terminal est relié
 * (allumé, éteint, en panne), sa position, et la faction qu'il alimente (nommée par l'admin).
 * Les données arrivent avec celles de l'appli Gestion (voir {@link Ressources}).
 */
public final class GeneratorApp {
    private static final int INK = LaptopScreen.INK, MUTED = LaptopScreen.MUTED_INK, WHITE = 0xFFFFFFFF, LINE = 0xFFE3E8EE,
            GREEN = 0xFF1E8F5A, RED = 0xFFB3261E, AMBER = 0xFFB7791F;

    private final LaptopScreen s;
    private final BlockPos pos;
    private long polledAt;

    GeneratorApp(LaptopScreen screen, BlockPos pos) {
        this.s = screen;
        this.pos = pos;
        GestionApp.state = null;
        send("etat", null);
        polledAt = Util.getMillis();
    }

    private void send(String op, JsonObject extra) {
        JsonObject o = extra == null ? new JsonObject() : extra;
        o.addProperty("op", op);
        PacketDistributor.sendToServer(new Ressources.ActionPayload(pos, o.toString()));
    }

    void render(GuiGraphics g, int x, int y, int w, int h, long now) {
        if (Util.getMillis() - polledAt > 2000) {
            polledAt = Util.getMillis();
            send("etat", null);
        }
        JsonObject st = GestionApp.state;
        if (st == null || !st.has("generateur")) {
            LaptopScreen.spinner(g, x + w / 2, y + h / 2 - 6, 5, 0x5B6B7E);
            s.textC(g, "Chargement…", x + w / 2, y + h / 2 + 6, MUTED, 0, false);
            return;
        }
        JsonObject gen = st.getAsJsonObject("generateur");
        int px = x + 12, pw = w - 24, cy = y + 10;
        if (!gen.get("present").getAsBoolean()) {
            s.textC(g, "Aucun générateur à portée.", x + w / 2, y + h / 2 - 8, INK, 1, false);
            s.textC(g, "Ce terminal n'est relié à rien.", x + w / 2, y + h / 2 + 4, MUTED, 0, false);
            return;
        }
        String etat = gen.get("etat").getAsString();
        String label;
        int color;
        String hint;
        switch (etat) {
            case "allume" -> {
                label = "En marche";
                color = GREEN;
                hint = "Le générateur alimente ce terminal.";
            }
            case "panne" -> {
                label = "En panne";
                color = RED;
                hint = "Plus de courant : il faut le réparer (tournevis).";
            }
            default -> {
                label = "Éteint";
                color = AMBER;
                hint = "Plus de courant : il faut le rallumer.";
            }
        }
        // Carte d'état (compacte).
        round(g, px, cy, pw, 40, 8, WHITE);
        boolean blink = !etat.equals("allume") && (now / 500) % 2 == 0;
        round(g, px + 10, cy + 8, 24, 24, 12, (color & 0x00FFFFFF) | 0x22000000);
        round(g, px + 16, cy + 14, 12, 12, 6, blink ? 0xFFD9DEE4 : color);
        s.text(g, label, px + 42, cy + 8, color, 2, false);
        s.text(g, s.fit(hint, pw - 52, 0), px + 42, cy + 25, MUTED, 0, false);
        cy += 46;

        // Carburant et maintenance, côte à côte.
        int half = (pw - 6) / 2;
        if (gen.has("carburant")) {
            double fuel = gen.get("carburant").getAsDouble();
            int cap = Math.max(1, gen.get("reservoir").getAsInt()), base = Math.max(1, gen.get("conso").getAsInt());
            double conso = gen.has("consoTotale") ? Math.max(0.1, gen.get("consoTotale").getAsDouble()) : base;
            double pct = Math.min(1, fuel / cap);
            int fc = pct < 0.15 ? RED : pct < 0.35 ? AMBER : GREEN;
            round(g, px, cy, half, 76, 8, WHITE);
            s.text(g, "Carburant", px + 10, cy + 7, MUTED, 0, false);
            String p = Math.round(pct * 100) + " %";
            s.text(g, p, px + half - 10 - s.width(p, 2), cy + 5, fc, 2, false);
            round(g, px + 10, cy + 22, half - 20, 8, 4, 0xFFE3E8EE);
            if (pct > 0) round(g, px + 10, cy + 22, Math.max(6, (int) ((half - 20) * pct)), 8, 4, fc);
            s.text(g, String.format(java.util.Locale.FRANCE, "%.1f / %d L", fuel, cap), px + 10, cy + 36, INK, 1, false);
            s.text(g, "Temps restant " + duration(fuel / conso), px + 10, cy + 49, INK, 0, false);
            s.text(g, String.format(java.util.Locale.FRANCE, "Consommation %s L/h", conso == Math.floor(conso) ? String.valueOf((int) conso) : String.format(java.util.Locale.FRANCE, "%.1f", conso)), px + 10, cy + 61, MUTED, 0, false);

            int usure = gen.get("usure").getAsInt();
            int mx = px + half + 6;
            boolean urgent = usure >= 75, conseil = usure >= 50, possible = usure >= 25;
            int uc = urgent ? RED : conseil ? AMBER : GREEN;
            boolean alert = conseil && (now / 600) % 2 == 0;
            round(g, mx, cy, half, 76, 8, conseil ? ((uc & 0x00FFFFFF) | (alert ? 0x30000000 : 0x18000000)) : WHITE);
            if (conseil) round(g, mx + 2, cy + 2, half - 4, 72, 7, WHITE);
            s.text(g, "Maintenance", mx + 10, cy + 7, MUTED, 0, false);
            String u = usure + " %";
            s.text(g, u, mx + half - 10 - s.width(u, 2), cy + 5, uc, 2, false);
            round(g, mx + 10, cy + 22, half - 20, 8, 4, 0xFFE3E8EE);
            if (usure > 0) round(g, mx + 10, cy + 22, Math.max(6, (half - 20) * usure / 100), 8, 4, uc);
            String state = urgent ? "À faire tout de suite !" : conseil ? "À faire bientôt" : possible ? "Possible" : "Pas besoin";
            s.text(g, s.fit(state, half - 20, 1), mx + 10, cy + 36, uc, 1, false);
            s.text(g, s.fit(urgent ? "Risque de panne" : "Usure du moteur", half - 20, 0), mx + 10, cy + 49, INK, 0, false);
            s.text(g, s.fit("Tournevis + bouton Maintenance", half - 20, 0), mx + 10, cy + 61, MUTED, 0, false);
            cy += 82;
        }

        // Position / distance et faction alimentée.
        round(g, px, cy, half, 34, 8, WHITE);
        s.text(g, "Position · " + gen.get("distance").getAsInt() + " blocs", px + 10, cy + 6, MUTED, 0, false);
        s.text(g, s.fit(gen.get("pos").getAsString(), half - 20, 1), px + 10, cy + 18, INK, 1, false);
        String faction = st.get("faction").getAsString();
        int fcolor = st.has("color") ? 0xFF000000 | st.get("color").getAsInt() : INK;
        int fx = px + half + 6;
        round(g, fx, cy, half, 34, 8, WHITE);
        round(g, fx + 10, cy + 8, 6, 6, 3, fcolor);
        String mem = st.has("membres") ? " · " + st.get("membres").getAsInt() + (st.get("membres").getAsInt() > 1 ? " membres" : " membre") : "";
        s.text(g, s.fit("Faction" + mem, half - 30, 0), fx + 20, cy + 6, MUTED, 0, false);
        s.text(g, s.fit(faction, half - 20, 1), fx + 10, cy + 18, INK, 1, false);

        long age = System.currentTimeMillis() - GestionApp.msgAt;
        if (!GestionApp.msg.isEmpty() && age < 3500 && GestionApp.msgAt > 0) {
            String m = s.fit(GestionApp.msg, w - 40, 1);
            int mw = s.width(m, 1) + 20, mx = x + (w - mw) / 2, my = y + h - 22;
            g.pose().pushPose();
            g.pose().translate(0, 0, 60);
            round(g, mx, my, mw, 16, 6, 0xEE2B3440);
            s.text(g, m, mx + 10, my + 4, WHITE, 1, false);
            g.pose().popPose();
        }
    }

    /** « 7 h 05 » ou « 42 min ». */
    private static String duration(double hours) {
        long min = Math.max(0, Math.round(hours * 60));
        if (min < 60) return min + " min";
        return (min / 60) + " h " + String.format("%02d", min % 60);
    }

    private static void round(GuiGraphics g, int x, int y, int w, int h, int r, int argb) {
        if ((argb >>> 24) == 0 || w <= 0 || h <= 0) return;
        fr.pandoramc.station.client.Ui.smoothRound(g, x, y, w, h, r, argb);
    }
}
