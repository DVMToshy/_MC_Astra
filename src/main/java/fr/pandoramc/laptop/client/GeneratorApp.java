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
    /** Page « Détail de la consommation » ouverte, et son défilement (en lignes). */
    private boolean detail;
    private int scroll;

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

    void scrolled(double dy) {
        if (detail) scroll = Math.max(0, scroll - (int) Math.signum(dy));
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
        if (detail && gen.has("consos")) {
            renderDetail(g, gen, x, y, w, h);
            return;
        }
        detail = false;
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
            // Une cuve reliée compte avec le réservoir.
            boolean reliee = gen.has("cuves") && gen.get("cuves").getAsInt() > 0;
            if (reliee) {
                fuel += gen.get("cuveL").getAsDouble();
                cap += gen.get("cuveMax").getAsInt();
            }
            double pct = Math.min(1, fuel / cap);
            int fc = pct < 0.15 ? RED : pct < 0.35 ? AMBER : GREEN;
            round(g, px, cy, half, 76, 8, WHITE);
            s.text(g, reliee ? "Carburant + cuve" : "Carburant", px + 10, cy + 7, MUTED, 0, false);
            String p = Math.round(pct * 100) + " %";
            s.text(g, p, px + half - 10 - s.width(p, 2), cy + 5, fc, 2, false);
            round(g, px + 10, cy + 22, half - 20, 8, 4, 0xFFE3E8EE);
            if (pct > 0) round(g, px + 10, cy + 22, Math.max(6, (int) ((half - 20) * pct)), 8, 4, fc);
            s.text(g, String.format(java.util.Locale.FRANCE, "%.1f / %d L", fuel, cap), px + 10, cy + 36, INK, 1, false);
            s.text(g, "Temps restant " + duration(fuel / conso), px + 10, cy + 49, INK, 0, false);
            s.text(g, String.format(java.util.Locale.FRANCE, "Consommation %s L/h", conso == Math.floor(conso) ? String.valueOf((int) conso) : String.format(java.util.Locale.FRANCE, "%.1f", conso)), px + 10, cy + 61, MUTED, 0, false);

            int usure = gen.get("usure").getAsInt();
            int mx = px + half + 6;
            boolean urgent = usure >= gen.get("urgent").getAsInt(), conseil = usure >= 50, possible = usure >= 25;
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
            s.text(g, s.fit((urgent ? "Risque de panne" : "Usure du moteur") + (gen.get("pieces").getAsInt() > 0 ? " · " + gen.get("pieces").getAsInt() + "/3 pièces" : ""), half - 20, 0), mx + 10, cy + 49, INK, 0, false);
            s.text(g, s.fit("Tournevis + bouton Maintenance", half - 20, 0), mx + 10, cy + 61, MUTED, 0, false);
            cy += 82;
        }

        // Position / distance et faction alimentée.
        round(g, px, cy, half, 34, 8, WHITE);
        s.text(g, "Position · " + gen.get("distance").getAsInt() + " blocs", px + 10, cy + 6, MUTED, 0, false);
        s.text(g, s.fit(gen.get("pos").getAsString(), half - 20, 1), px + 10, cy + 18, INK, 1, false);
        String faction = st.get("faction").getAsString();
        int fx = px + half + 6;
        round(g, fx, cy, half, 34, 8, WHITE);
        if (st.has("color")) s.pastilleVraie(g, fx + 10, cy + 8, 6, 6, 3, st.get("color").getAsInt());
        else round(g, fx + 10, cy + 8, 6, 6, 3, INK);
        String mem = st.has("membres") ? " · " + st.get("membres").getAsInt() + (st.get("membres").getAsInt() > 1 ? " membres" : " membre") : "";
        s.text(g, s.fit("Faction" + mem, half - 30, 0), fx + 20, cy + 6, MUTED, 0, false);
        String nom = s.fit(faction, half - 20, 1);
        if (st.has("color")) s.texteVrai(g, nom, fx + 10, cy + 18, st.get("color").getAsInt(), 1);
        else s.text(g, nom, fx + 10, cy + 18, INK, 1, false);
        cy += 40;

        // Ce qui consomme : le moteur, les frigos, les coffres de vente… (page de détail).
        if (gen.has("consos")) {
            int n = gen.getAsJsonArray("consos").size();
            s.button(g, px, cy, pw, 18, "Détail de la consommation (" + n + (n > 1 ? " postes)" : " poste)"),
                    LaptopScreen.BLUE, WHITE, () -> {
                        detail = true;
                        scroll = 0;
                    });
        }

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

    /** Tout ce qui consomme sur ce générateur : nom, position, distance, litres par heure et part du total. */
    private void renderDetail(GuiGraphics g, JsonObject gen, int x, int y, int w, int h) {
        int px = x + 12, pw = w - 24, cy = y + 10;
        s.button(g, px, cy, 70, 18, "< Retour", LaptopScreen.BLUE, WHITE, () -> detail = false);
        double total = gen.has("consoTotale") ? gen.get("consoTotale").getAsDouble() : 0;
        String head = "Total " + litres(total) + " L/h";
        if (gen.has("carburant") && total > 0) head += " · reste " + duration((gen.get("carburant").getAsDouble() + (gen.has("cuveL") ? gen.get("cuveL").getAsDouble() : 0)) / total);
        s.text(g, s.fit(head, pw - 80, 1), px + 80, cy + 5, INK, 1, false);
        cy += 26;

        java.util.List<JsonObject> rows = new java.util.ArrayList<>();
        for (com.google.gson.JsonElement e : gen.getAsJsonArray("consos")) rows.add(e.getAsJsonObject());
        int rowH = 26, top = cy, room = Math.max(1, (y + h - 8 - top) / rowH);
        scroll = Math.min(scroll, Math.max(0, rows.size() - room));
        for (int i = scroll; i < rows.size() && i < scroll + room; i++) {
            JsonObject r = rows.get(i);
            double lh = r.get("lh").getAsDouble();
            round(g, px, cy, pw, rowH - 4, 6, WHITE);
            int share = total > 0 ? (int) Math.round(lh * 100 / total) : 0;
            String right = litres(lh) + " L/h";
            int rw = s.width(right, 1);
            s.text(g, right, px + pw - 10 - rw, cy + 3, INK, 1, false);
            String pct = share + " %";
            s.text(g, pct, px + pw - 10 - s.width(pct, 0), cy + 13, MUTED, 0, false);
            s.text(g, s.fit(name(r), pw - 30 - rw, 1), px + 10, cy + 3, INK, 1, false);
            String where = r.has("pos") ? r.get("pos").getAsString() + (r.has("distance") ? " · " + r.get("distance").getAsInt() + " blocs" : "")
                    : r.get("type").getAsString().equals("moteur") ? "Le générateur lui-même" : "Position inconnue";
            s.text(g, s.fit(where, pw - 60, 0), px + 10, cy + 13, MUTED, 0, false);
            cy += rowH;
        }
        if (rows.size() > room) {
            String more = (scroll + 1) + "-" + Math.min(rows.size(), scroll + room) + " sur " + rows.size() + " · molette pour défiler";
            s.textC(g, more, x + w / 2, y + h - 10, MUTED, 0, false);
        }
    }

    /** Nom lisible d'un poste de consommation. */
    private static String name(JsonObject r) {
        String type = r.get("type").getAsString();
        switch (type) {
            case "moteur" -> {
                return "Moteur du générateur";
            }
            case "labo", "agriculture" -> {
                return r.has("nom") ? r.get("nom").getAsString() : "Machine";
            }
            case "coffre_vente" -> {
                String n = r.has("nom") ? r.get("nom").getAsString() : "";
                return "Coffre de vente (frigo)" + (n.isEmpty() ? "" : " · " + n);
            }
            default -> {
                String id = r.has("bloc") ? r.get("bloc").getAsString() : "";
                net.minecraft.resources.ResourceLocation rl = id.isEmpty() ? null : net.minecraft.resources.ResourceLocation.tryParse(id);
                String base = type.equals("congelateur") ? "Congélateur" : "Frigo";
                if (rl != null && net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(rl)) {
                    // Le nom de l'item du bloc (celui de l'inventaire) : le bloc seul n'a pas toujours de traduction.
                    net.minecraft.world.level.block.Block block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(rl);
                    String n = new net.minecraft.world.item.ItemStack(block).getHoverName().getString();
                    if (n.startsWith("block.") || n.startsWith("item.")) n = block.getName().getString();
                    if (!n.startsWith("block.") && !n.startsWith("item.")) base = n;
                }
                return type.equals("frigo_double") ? base + " (double)" : base;
            }
        }
    }

    /** « 6 » ou « 1,5 ». */
    private static String litres(double l) {
        double r = Math.round(l * 10) / 10.0;
        return r == Math.floor(r) ? String.valueOf((long) r) : String.format(java.util.Locale.FRANCE, "%.1f", r);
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
