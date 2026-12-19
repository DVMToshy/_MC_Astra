package fr.pandoramc.laptop.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import fr.pandoramc.faction.FactionNetwork;
import fr.pandoramc.faction.client.FactionClient;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * L'appli « Faction » des terminaux : le joueur consulte sa faction et ses sous-factions, et, selon son titre,
 * recrute, exclut, change les titres ou la description. Tout vient du serveur (le système de factions central),
 * qui revérifie chaque action ; l'appli n'affiche que ce que le joueur a le droit de voir.
 */
final class FactionApp {
    private static final int INK = LaptopScreen.INK, MUTED = LaptopScreen.MUTED_INK, WHITE = 0xFFFFFFFF, LINE = 0xFFE3E8EE,
            RED = 0xFFB3261E, GREEN = 0xFF1E8F5A;

    private final LaptopScreen s;
    private final BlockPos pos;
    private int tab = 0;
    private int group = 0;
    private int scroll = 0;
    private String confirmKey = "";
    private long confirmAt;
    private long lastMsgAt;
    private final LaptopScreen.Field recruit = new LaptopScreen.Field(16, false, false, "Nom de la personne");
    private final LaptopScreen.Field desc = new LaptopScreen.Field(240, false, false, "Description du groupe");
    private int descFor = -1;

    /** Appli Gestion : onglets Membres (recruter, exclure, titres) et Documents de la faction. */
    private final boolean gestion;
    private DocumentApp docs;

    FactionApp(LaptopScreen screen, BlockPos pos, boolean gestion) {
        this.s = screen;
        this.pos = pos;
        this.gestion = gestion;
        FactionClient.pc = null;
        lastMsgAt = FactionClient.pcMsgAt;
        send("etat", 0, null);
        recruit.onEnter = this::recruit;
        desc.onEnter = this::saveDesc;
    }

    private void send(String op, int faction, JsonObject extra) {
        JsonObject o = extra == null ? new JsonObject() : extra;
        o.addProperty("op", op);
        if (faction != 0) o.addProperty("faction", faction);
        PacketDistributor.sendToServer(new FactionNetwork.PcActionPayload(pos, o.toString()));
    }

    void scrolled(double dy) {
        if (gestion && tab == 1 && docs != null) docs.scrolled(dy);
        else scroll = Math.max(0, scroll - (int) Math.signum(dy));
    }

    // --- Données ---------------------------------------------------------------------------------

    private static JsonObject main() {
        JsonObject pc = FactionClient.pc;
        return pc != null && pc.has("main") && pc.get("main").isJsonObject() ? pc.getAsJsonObject("main") : null;
    }

    private static List<JsonObject> subs() {
        List<JsonObject> out = new ArrayList<>();
        JsonObject pc = FactionClient.pc;
        if (pc != null && pc.has("subs")) for (JsonElement e : pc.getAsJsonArray("subs")) out.add(e.getAsJsonObject());
        return out;
    }

    private static JsonObject byId(int id) {
        JsonObject m = main();
        if (m != null && m.get("id").getAsInt() == id) return m;
        for (JsonObject sub : subs()) if (sub.get("id").getAsInt() == id) return sub;
        return m;
    }

    private static boolean has(JsonObject f, String perm) {
        for (JsonElement e : f.getAsJsonArray("perms")) if (e.getAsString().equals(perm)) return true;
        return false;
    }

    private static int rankOf(JsonObject f, int title) {
        JsonArray titles = f.getAsJsonArray("titles");
        for (int i = 0; i < titles.size(); i++) if (titles.get(i).getAsJsonObject().get("id").getAsInt() == title) return i;
        return titles.size();
    }

    private static JsonObject title(JsonObject f, int id) {
        for (JsonElement e : f.getAsJsonArray("titles")) if (e.getAsJsonObject().get("id").getAsInt() == id) return e.getAsJsonObject();
        return null;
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

    // --- Dessin ----------------------------------------------------------------------------------

    void render(GuiGraphics g, int x, int y, int w, int h, long now) {
        if (FactionClient.pcMsgAt != lastMsgAt) lastMsgAt = FactionClient.pcMsgAt;
        JsonObject pc = FactionClient.pc;
        if (pc == null) {
            LaptopScreen.spinner(g, x + w / 2, y + h / 2 - 6, 5, 0x5B6B7E);
            s.textC(g, "Connexion au registre…", x + w / 2, y + h / 2 + 6, MUTED, 0, false);
            return;
        }
        JsonObject main = main();
        if (main == null) {
            renderPublic(g, pc, x, y, w, h);
        } else {
            String[] tabs = gestion ? new String[] {"Membres", "Documents"} : new String[] {"Ma faction", "Membres", "Sous-factions"};
            int tx = x + 8;
            for (int k = 0; k < tabs.length; k++) {
                int tw = s.width(tabs[k], 1) + 16;
                boolean on = tab == k, hov = s.over(tx, y + 6, tw, 18);
                Ui2.round(g, tx, y + 6, tw, 18, 6, on ? INK : hov ? LINE : 0x00000000);
                s.textC(g, tabs[k], tx + tw / 2, y + 11, on ? WHITE : INK, 1, false);
                final int t = k;
                s.hit(tx, y + 6, tw, 18, LaptopScreen.HitKind.CLICK, () -> {
                    tab = t;
                    scroll = 0;
                    s.focus = null;
                });
                tx += tw + 4;
            }
            int cy = y + 30, ch = h - 34;
            if (gestion && tab == 1) {
                if (docs == null) docs = new DocumentApp(s, pos, true);
                docs.render(g, x, cy - 4, w, h - 26, now);
            } else {
                s.clipBegin(g, x, cy, x + w, y + h);
                if (gestion) renderMembers(g, main, x + 10, cy, w - 20, ch, true);
                else switch (tab) {
                    case 1 -> renderMembers(g, main, x + 10, cy, w - 20, ch, false);
                    case 2 -> renderSubs(g, main, x + 10, cy, w - 20, ch);
                    default -> renderMine(g, main, x + 10, cy, w - 20, ch);
                }
                s.clipEnd(g);
            }
        }
        // Message du registre (réponse du serveur), quelques secondes.
        long age = System.currentTimeMillis() - FactionClient.pcMsgAt;
        if (!FactionClient.pcMsg.isEmpty() && age < 3500 && FactionClient.pcMsgAt > 0) {
            String m = s.fit(FactionClient.pcMsg, w - 40, 1);
            int mw = s.width(m, 1) + 20, mx = x + (w - mw) / 2, my = y + h - 22;
            g.pose().pushPose();
            g.pose().translate(0, 0, 60);
            Ui2.round(g, mx, my, mw, 16, 6, 0xEE2B3440);
            s.text(g, m, mx + 10, my + 4, WHITE, 1, false);
            g.pose().popPose();
        }
    }

    private void renderPublic(GuiGraphics g, JsonObject pc, int x, int y, int w, int h) {
        s.text(g, "Aucune affiliation", x + 10, y + 10, INK, 2, false);
        s.text(g, s.fit("Tu n'appartiens à aucune faction. Groupes enregistrés :", w - 20, 0), x + 10, y + 24, MUTED, 0, false);
        JsonArray list = pc.has("public") ? pc.getAsJsonArray("public") : new JsonArray();
        int ry = y + 38, rowH = 30, visible = Math.max(1, (h - 44) / (rowH + 4));
        scroll = Mth.clamp(scroll, 0, Math.max(0, list.size() - visible));
        if (list.isEmpty()) s.text(g, "Le registre est vide.", x + 10, ry + 4, MUTED, 0, false);
        for (int k = scroll; k < list.size() && k < scroll + visible; k++) {
            JsonObject f = list.get(k).getAsJsonObject();
            Ui2.round(g, x + 8, ry, w - 16, rowH, 6, WHITE);
            emblem(g, f, x + 14, ry + 5, 20);
            s.text(g, s.fit(f.get("name").getAsString(), w - 120, 1), x + 40, ry + 6, INK, 1, false);
            s.text(g, s.fit(f.get("description").getAsString(), w - 70, 0), x + 40, ry + 17, MUTED, 0, false);
            String c = f.get("count").getAsInt() + " membres";
            s.text(g, c, x + w - 14 - s.width(c, 0), ry + 6, MUTED, 0, false);
            ry += rowH + 4;
        }
    }

    private void emblem(GuiGraphics g, JsonObject f, int x, int y, int size) {
        int color = f.get("color").getAsInt();
        Ui2.round(g, x, y, size, size, size / 3, 0x33000000 | (color & 0xFFFFFF));
        Component e = Component.literal(f.get("emblem").getAsString());
        float sc = size / 12F;
        g.pose().pushPose();
        g.pose().translate(x + size / 2F, y + size / 2F, 0);
        g.pose().scale(sc, sc, 1F);
        g.drawString(s.font(), e, -s.font().width(e) / 2, -4, 0xFF000000 | color, false);
        g.pose().popPose();
    }

    private void renderMine(GuiGraphics g, JsonObject f, int x, int y, int w, int h) {
        emblem(g, f, x, y + 2, 40);
        s.text(g, s.fit(f.get("name").getAsString(), w - 60, 2), x + 50, y + 6, INK, 2, false);
        String me = f.get("me").getAsString();
        s.text(g, s.fit(me.isEmpty() ? "Sans titre" : "Ton titre : " + me, w - 60, 0), x + 50, y + 20, MUTED, 0, false);
        String info = f.get("count").getAsInt() + " membres · " + subs().size() + " sous-factions";
        s.text(g, info, x + 50, y + 31, MUTED, 0, false);
        int ty = y + 50;
        int id = f.get("id").getAsInt();
        if (has(f, "infos")) {
            if (descFor != id || s.focus != desc && !desc.value.equals(f.get("description").getAsString())) {
                descFor = id;
                desc.value = f.get("description").getAsString();
            }
            s.text(g, "Description", x, ty, MUTED, 0, false);
            s.field(g, desc, x, ty + 10, w - 86, 20, false, false);
            s.button(g, x + w - 80, ty + 10, 80, 20, "Enregistrer", LaptopScreen.BLUE, WHITE, this::saveDesc);
            ty += 38;
        } else {
            String d = f.get("description").getAsString();
            Ui2.round(g, x, ty, w, 46, 6, WHITE);
            List<FormattedCharSequence> lines = s.wrap(d.isEmpty() ? "Pas de description." : d, w - 16, 0);
            int ly = ty + 6;
            for (int k = 0; k < Math.min(4, lines.size()); k++) {
                g.drawString(s.font(), lines.get(k), x + 8, ly, d.isEmpty() ? MUTED : INK, false);
                ly += 9;
            }
            ty += 54;
        }
        String key = "quitter" + id;
        s.smallButton(g, x, ty, s.width(confirming(key) ? "Confirmer" : "Quitter la faction", 1) + 16, 18,
                confirming(key) ? "Confirmer" : "Quitter la faction", () -> {
                    if (confirm(key)) send("quitter", id, null);
                });
    }

    private void renderMembers(GuiGraphics g, JsonObject main, int x, int y, int w, int h, boolean manage) {
        // Choix du groupe : la faction ou une de ses sous-factions.
        List<JsonObject> groups = new ArrayList<>();
        groups.add(main);
        groups.addAll(subs());
        if (group == 0) group = main.get("id").getAsInt();
        JsonObject f = byId(group);
        if (f == null) return;
        group = f.get("id").getAsInt();
        int gx = x;
        for (JsonObject gr : groups) {
            String name = s.fit(gr.get("name").getAsString(), 90, 0);
            int gw = s.width(name, 0) + 14;
            if (gx + gw > x + w) break;
            boolean on = gr.get("id").getAsInt() == f.get("id").getAsInt();
            Ui2.round(g, gx, y, gw, 15, 7, on ? 0xFF000000 | gr.get("color").getAsInt() : s.over(gx, y, gw, 15) ? LINE : 0xFFEEF1F5);
            s.textC(g, name, gx + gw / 2, y + 4, on ? WHITE : INK, 0, false);
            int gid = gr.get("id").getAsInt();
            s.hit(gx, y, gw, 15, LaptopScreen.HitKind.CLICK, () -> {
                group = gid;
                scroll = 0;
            });
            gx += gw + 4;
        }
        int ty = y + 21;
        int fid = f.get("id").getAsInt();
        if (manage && has(f, "membres.ajouter")) {
            s.field(g, recruit, x, ty, w - 80, 18, false, false);
            s.button(g, x + w - 74, ty, 74, 18, "Recruter", LaptopScreen.BLUE, WHITE, this::recruit);
            ty += 24;
        }
        if (!f.has("members")) {
            s.text(g, "La liste des membres est réservée aux responsables.", x, ty + 4, MUTED, 0, false);
            return;
        }
        JsonArray members = f.getAsJsonArray("members");
        int myRank = f.get("rank").getAsInt();
        boolean canTitle = manage && has(f, "membres.titres"), canKick = manage && has(f, "membres.retirer");
        if (!manage && (has(f, "membres.ajouter") || has(f, "membres.titres") || has(f, "membres.retirer"))) {
            s.text(g, s.fit("Recruter, exclure, changer les titres : appli Gestion.", w, 0), x, ty, MUTED, 0, false);
            ty += 13;
        }
        int rowH = 20, visible = Math.max(1, (y + h - ty) / (rowH + 3));
        scroll = Mth.clamp(scroll, 0, Math.max(0, members.size() - visible));
        if (members.isEmpty()) s.text(g, "Aucun membre.", x, ty + 4, MUTED, 0, false);
        for (int k = scroll; k < members.size() && k < scroll + visible; k++) {
            JsonObject m = members.get(k).getAsJsonObject();
            int title = m.get("title").getAsInt(), rank = rankOf(f, title);
            JsonObject t = title(f, title);
            Ui2.round(g, x, ty, w, rowH, 5, WHITE);
            s.text(g, s.fit(m.get("name").getAsString(), w - 210, 1), x + 7, ty + 6, INK, 1, false);
            String tn = t == null ? "?" : s.fit(t.get("name").getAsString(), 80, 0);
            int tw = s.width(tn, 0) + 12, tcol = t == null ? 0xB7BDC6 : t.get("color").getAsInt();
            int tx = x + w - 140 - tw / 2 + 20;
            Ui2.round(g, tx, ty + 3, tw, 14, 7, 0x40000000 | (tcol & 0xFFFFFF));
            s.textC(g, tn, tx + tw / 2, ty + 6, INK, 0, false);
            boolean below = rank > myRank;
            String uuid = m.get("uuid").getAsString();
            if (canTitle && below) {
                s.smallButton(g, x + w - 104, ty + 2, 46, 16, "Titre ▸", () -> cycleTitle(f, uuid, title, myRank));
            }
            if (canKick && below) {
                String key = "exclure" + fid + uuid;
                s.smallButton(g, x + w - 54, ty + 2, 52, 16, confirming(key) ? "Sûr ?" : "Exclure", () -> {
                    if (!confirm(key)) return;
                    JsonObject o = new JsonObject();
                    o.addProperty("uuid", uuid);
                    send("exclure", fid, o);
                });
            }
            ty += rowH + 3;
        }
    }

    /** Donne au membre le titre suivant parmi ceux sous le sien (en bouclant). */
    private void cycleTitle(JsonObject f, String uuid, int current, int myRank) {
        JsonArray titles = f.getAsJsonArray("titles");
        int from = Math.max(myRank + 1, 0);
        if (from >= titles.size()) return;
        int i = rankOf(f, current) + 1;
        if (i >= titles.size() || i < from) i = from;
        JsonObject o = new JsonObject();
        o.addProperty("uuid", uuid);
        o.addProperty("titre", titles.get(i).getAsJsonObject().get("id").getAsInt());
        send("titre", f.get("id").getAsInt(), o);
    }

    private void renderSubs(GuiGraphics g, JsonObject main, int x, int y, int w, int h) {
        List<JsonObject> list = subs();
        if (list.isEmpty()) {
            s.text(g, s.fit(main.get("name").getAsString() + " n'a pas de sous-faction.", w, 0), x, y + 4, MUTED, 0, false);
            return;
        }
        int rowH = 34, visible = Math.max(1, h / (rowH + 4));
        scroll = Mth.clamp(scroll, 0, Math.max(0, list.size() - visible));
        int ry = y;
        for (int k = scroll; k < list.size() && k < scroll + visible; k++) {
            JsonObject f = list.get(k);
            Ui2.round(g, x, ry, w, rowH, 6, WHITE);
            emblem(g, f, x + 6, ry + 7, 20);
            s.text(g, s.fit(f.get("name").getAsString(), w - 150, 1), x + 32, ry + 6, INK, 1, false);
            String d = f.get("description").getAsString();
            s.text(g, s.fit(d.isEmpty() ? f.get("count").getAsInt() + " membres" : d, w - 110, 0), x + 32, ry + 18, MUTED, 0, false);
            if (f.get("member").getAsBoolean()) {
                String me = s.fit(f.get("me").getAsString(), 70, 0);
                int bw = s.width(me, 0) + 12;
                Ui2.round(g, x + w - 62 - bw, ry + 10, bw, 14, 7, 0x2E1E8F5A);
                s.textC(g, me, x + w - 62 - bw / 2, ry + 13, GREEN, 0, false);
            }
            int id = f.get("id").getAsInt();
            s.smallButton(g, x + w - 56, ry + 9, 50, 16, "Voir", () -> {
                group = id;
                tab = gestion ? 0 : 1;
                scroll = 0;
            });
            ry += rowH + 4;
        }
    }

    private void recruit() {
        String name = recruit.value.strip();
        if (name.isEmpty() || group == 0) return;
        JsonObject o = new JsonObject();
        o.addProperty("nom", name);
        send("recruter", group, o);
        recruit.value = "";
    }

    private void saveDesc() {
        JsonObject f = main();
        if (f == null) return;
        int id = descFor > 0 ? descFor : f.get("id").getAsInt();
        JsonObject o = new JsonObject();
        o.addProperty("description", desc.value.strip());
        send("infos", id, o);
        s.focus = null;
    }

    /** Petit raccourci de dessin (rectangles arrondis). */
    private static final class Ui2 {
        static void round(GuiGraphics g, int x, int y, int w, int h, int r, int argb) {
            if ((argb >>> 24) == 0) return;
            fr.pandoramc.station.client.Ui.smoothRound(g, x, y, w, h, r, argb);
        }
    }
}
