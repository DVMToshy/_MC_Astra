package fr.pandoramc.laptop.client;

import com.google.gson.JsonObject;

import fr.pandoramc.generateur.Ressources;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * L'appli « Générateur » des terminaux : l'état du générateur le plus proche, auquel le terminal est relié
 * (allumé, éteint, en panne), sa position, et le nom de la base qu'il alimente (modifiable).
 * Les données arrivent avec celles de l'appli Gestion (voir {@link Ressources}).
 */
public final class GeneratorApp {
    private static final int INK = LaptopScreen.INK, MUTED = LaptopScreen.MUTED_INK, WHITE = 0xFFFFFFFF, LINE = 0xFFE3E8EE,
            GREEN = 0xFF1E8F5A, RED = 0xFFB3261E, AMBER = 0xFFB7791F;

    private final LaptopScreen s;
    private final BlockPos pos;
    private long polledAt;
    private boolean named;
    private final LaptopScreen.Field name = new LaptopScreen.Field(32, false, false, "Nom de la base");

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
        // Carte d'état.
        round(g, px, cy, pw, 62, 8, WHITE);
        boolean blink = !etat.equals("allume") && (now / 500) % 2 == 0;
        int dot = blink ? 0xFFD9DEE4 : color;
        round(g, px + 12, cy + 14, 34, 34, 17, (color & 0x00FFFFFF) | 0x22000000);
        round(g, px + 21, cy + 23, 16, 16, 8, dot);
        s.text(g, "Générateur", px + 56, cy + 12, MUTED, 0, false);
        s.text(g, label, px + 56, cy + 24, color, 2, false);
        s.text(g, s.fit(hint, pw - 70, 0), px + 56, cy + 44, MUTED, 0, false);
        cy += 70;

        // Position et distance.
        round(g, px, cy, pw, 40, 8, WHITE);
        int half = pw / 2;
        s.text(g, "Position", px + 10, cy + 7, MUTED, 0, false);
        s.text(g, gen.get("pos").getAsString(), px + 10, cy + 20, INK, 1, false);
        s.text(g, "Distance du terminal", px + half + 10, cy + 7, MUTED, 0, false);
        s.text(g, gen.get("distance").getAsInt() + " blocs", px + half + 10, cy + 20, INK, 1, false);
        g.fill(px + half, cy + 8, px + half + 1, cy + 32, LINE);
        cy += 48;

        // Base alimentée : nom (modifiable) et nombre de membres.
        String base = st.get("faction").getAsString();
        if (!named) {
            name.value = base;
            named = true;
        }
        s.text(g, "Base", px, cy, MUTED, 1, false);
        if (st.has("membres")) {
            int n = st.get("membres").getAsInt();
            String m = n + (n > 1 ? " membres" : " membre");
            s.text(g, m, px + pw - s.width(m, 0), cy + 1, MUTED, 0, false);
        }
        cy += 12;
        s.field(g, name, px, cy, pw - 94, 18, false, false);
        s.button(g, px + pw - 90, cy, 90, 18, "Renommer", LaptopScreen.BLUE, WHITE, () -> {
            JsonObject o = new JsonObject();
            o.addProperty("nom", name.value);
            send("renommer", o);
            named = false;
        });
        cy += 24;
        s.text(g, s.fit("Si le générateur s'arrête, ce terminal s'éteint.", pw, 0), px, cy, MUTED, 0, false);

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

    private static void round(GuiGraphics g, int x, int y, int w, int h, int r, int argb) {
        if ((argb >>> 24) == 0 || w <= 0 || h <= 0) return;
        fr.pandoramc.station.client.Ui.smoothRound(g, x, y, w, h, r, argb);
    }
}
