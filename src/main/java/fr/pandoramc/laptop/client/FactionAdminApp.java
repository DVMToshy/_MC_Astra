package fr.pandoramc.laptop.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.blason.client.BlasonImages;
import fr.pandoramc.generateur.Comptes;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * L'appli « Administration » du PC administration de faction (officiers et dirigeants) : membres (joueurs ajoutés par
 * leur pseudo, avec un grade), comptes (identifiant, code, membre associé ou grade d'un compte libre), grades (hiérarchie, couleur, permissions sur les PC faction) et nom de la faction. On ne gère que ce qui est
 * sous son propre grade ; tout est revérifié par le serveur (voir {@link Comptes}).
 */
public final class FactionAdminApp {
    private static final int INK = LaptopScreen.INK, MUTED = LaptopScreen.MUTED_INK, WHITE = 0xFFFFFFFF, LINE = 0xFFE3E8EE,
            RED = 0xFFB3261E;
    private static final int[] COLORS = {0xE5484D, 0xF5A524, 0xF2D14B, 0x5FD38A, 0x4CD9C0, 0x5AC8FA, 0x7B8CFF, 0xC7B3FF, 0xFF8FB1, 0xB7BDC6};

    private static final Gson GSON = new Gson();

    static JsonObject state;
    static String msg = "";
    static long msgAt;

    public static void install() {
        Comptes.onState = p -> {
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
    private final BlasonOnglet blason;
    private int tab, scroll, newGrade = -1, selGrade = -1, memberGrade = -1;
    /** Membre pour qui on crée le compte ("" = compte libre) ; membre dont on confirme le renvoi. */
    private String newOwner = "", firing = "";
    /** Céder la direction : membre choisi, et vrai quand on attend le 2e clic de confirmation. */
    private String heir = "";
    private boolean heirArmed;
    private final LaptopScreen.Field heirCode = new LaptopScreen.Field(32, true, false, "Ton code");
    private long polledAt;
    private final LaptopScreen.Field player = new LaptopScreen.Field(16, false, false, "Pseudo Minecraft");
    private final LaptopScreen.Field user = new LaptopScreen.Field(24, false, false, "Identifiant");
    private final LaptopScreen.Field code = new LaptopScreen.Field(32, true, false, "Code");
    private final LaptopScreen.Field gradeName = new LaptopScreen.Field(24, false, false, "Nom du grade");
    private final LaptopScreen.Field factionName = new LaptopScreen.Field(32, false, false, "Nom de la faction");

    FactionAdminApp(LaptopScreen screen, BlockPos pos) {
        this.s = screen;
        this.pos = pos;
        this.blason = new BlasonOnglet(screen, this::send);
        state = null;
        send("etat", null);
        polledAt = Util.getMillis();
    }

    private void send(String op, JsonObject extra) {
        JsonObject o = extra == null ? new JsonObject() : extra;
        o.addProperty("op", op);
        PacketDistributor.sendToServer(new Comptes.ActionPayload(pos, o.toString()));
    }

    static void dire(String texte) {
        msg = texte;
        msgAt = System.currentTimeMillis();
    }

    /** Trait de dessin sur le blason. */
    boolean drag(double mx, double my) {
        return tab == 4 && blason.glisser(mx, my);
    }

    void release() {
        blason.lacher();
    }

    void scrolled(double dy) {
        scroll = Math.max(0, scroll - (int) Math.signum(dy));
    }

    private static List<JsonObject> list(JsonObject o, String key) {
        List<JsonObject> out = new ArrayList<>();
        if (o != null && o.has(key)) for (JsonElement e : o.getAsJsonArray(key)) out.add(e.getAsJsonObject());
        return out;
    }

    private static boolean droit(JsonObject st, String perm) {
        return st.has("droits") && st.getAsJsonObject("droits").has(perm) && st.getAsJsonObject("droits").get(perm).getAsBoolean();
    }

    void render(GuiGraphics g, int x, int y, int w, int h, long now) {
        if (Util.getMillis() - polledAt > 4000) {
            polledAt = Util.getMillis();
            send("etat", null);
        }
        JsonObject st = state;
        if (st == null) {
            LaptopScreen.spinner(g, x + w / 2, y + h / 2 - 6, 5, 0x5B6B7E);
            s.textC(g, "Chargement…", x + w / 2, y + h / 2 + 6, MUTED, 0, false);
            return;
        }
        String[] tabs = {"Membres", "Comptes", "Grades", "Faction", "Blason"};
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
                firing = "";
                heirArmed = false;
                blason.lacher();
            });
            tx += tw + 4;
        }
        String head = s.fit(st.get("faction").getAsString() + " · " + st.get("moi").getAsString(), Math.min(170, x + w - 16 - tx), 1);
        s.text(g, head, x + w - 10 - s.width(head, 1), y + 11, 0xFF000000 | st.get("couleur").getAsInt(), 1, false);
        int cy = y + 30, ch = h - 34;
        s.clipBegin(g, x, cy, x + w, y + h);
        switch (tab) {
            case 1 -> renderAccounts(g, st, x + 10, cy, w - 20, ch);
            case 2 -> renderGrades(g, st, x + 10, cy, w - 20, ch);
            case 3 -> renderFaction(g, st, x + 10, cy, w - 20, ch);
            case 4 -> blason.render(g, st, droit(st, "faction"), x + 10, cy, w - 20, ch);
            default -> renderMembers(g, st, x + 10, cy, w - 20, ch);
        }
        s.clipEnd(g);

        long age = System.currentTimeMillis() - msgAt;
        if (!msg.isEmpty() && age < 3500 && msgAt > 0) {
            String m = s.fit(msg, w - 40, 1);
            int mw = s.width(m, 1) + 20, mx = x + (w - mw) / 2, my = y + h - 22;
            g.pose().pushPose();
            g.pose().translate(0, 0, 60);
            // Vraies couleurs : passé au vert, ce bandeau sombre avait un texte illisible.
            s.realColors(() -> {
                round(g, mx, my, mw, 16, 6, 0xF01B2A1E);
                s.text(g, m, mx + 10, my + 4, 0xFF000000 | LaptopScreen.PHOS_HI, 1, false);
            });
            g.pose().popPose();
        }
    }

    /** Grades qu'on peut attribuer : ceux sous le sien. */
    private static List<JsonObject> lowerGrades(JsonObject st) {
        List<JsonObject> out = new ArrayList<>();
        for (JsonObject gr : list(st, "grades")) if (gr.get("modifiable").getAsBoolean()) out.add(gr);
        return out;
    }

    private static JsonObject gradeById(JsonObject st, int id) {
        for (JsonObject gr : list(st, "grades")) if (gr.get("id").getAsInt() == id) return gr;
        return null;
    }

    // --- Membres -----------------------------------------------------------------------------------

    /** Membres : les joueurs de la faction, ajoutés par leur pseudo. Leur grade donne les droits au joueur et à son compte. */
    private void renderMembers(GuiGraphics g, JsonObject st, int x, int y, int w, int h) {
        boolean manage = droit(st, "membres");
        List<JsonObject> lower = lowerGrades(st);
        int top = y;
        if (manage) {
            if (lower.isEmpty()) memberGrade = -1;
            else if (memberGrade < 0 || lower.stream().noneMatch(gr -> gr.get("id").getAsInt() == memberGrade)) memberGrade = lower.get(lower.size() - 1).get("id").getAsInt();
            s.field(g, player, x, top, 130, 18, false, false);
            JsonObject gr = gradeById(st, memberGrade);
            pill(g, x + 134, top, 100, gr == null ? "Aucun grade" : gr.get("nom").getAsString() + " ›", gr == null ? 0xB7BDC6 : gr.get("couleur").getAsInt(),
                    () -> memberGrade = next(lower, memberGrade));
            s.button(g, x + w - 70, top, 70, 18, "Ajouter", LaptopScreen.BLUE, WHITE, () -> {
                JsonObject o = new JsonObject();
                o.addProperty("nom", player.value);
                o.addProperty("grade", memberGrade);
                send("membre.ajouter", o);
                player.value = "";
                s.focus = null;
            });
            top += 22;
            s.text(g, s.fit("Le joueur doit être déjà venu sur le serveur. Son compte PC se crée à part (onglet Comptes).", w, 0), x, top, MUTED, 0, false);
            top += 14;
        } else {
            s.text(g, "Tu peux voir les membres, pas les modifier.", x, top + 2, MUTED, 0, false);
            top += 14;
        }
        List<JsonObject> members = list(st, "membres");
        if (members.isEmpty()) {
            s.text(g, "Aucun membre pour l'instant.", x, top + 4, MUTED, 0, false);
            return;
        }
        int rowH = 17, visible = Math.max(1, (h - (top - y)) / rowH);
        scroll = Mth.clamp(scroll, 0, Math.max(0, members.size() - visible));
        for (int k = scroll; k < members.size() && k < scroll + visible; k++) {
            JsonObject m = members.get(k);
            int ry = top + (k - scroll) * rowH;
            String uuid = m.get("uuid").getAsString(), nom = m.get("nom").getAsString(), acc = m.get("compte").getAsString();
            round(g, x, ry, w, rowH - 2, 4, WHITE);
            round(g, x + 5, ry + 5, 5, 5, 3, m.get("enLigne").getAsBoolean() ? 0xFF3FB950 : 0xFFB7BDC6);
            s.text(g, s.fit(nom + (m.get("moi").getAsBoolean() ? "  (toi)" : ""), 110, 1), x + 14, ry + 4, INK, 1, false);
            JsonObject gr = gradeById(st, m.get("grade").getAsInt());
            if (gr != null) {
                String gn = gr.get("nom").getAsString();
                int pw = s.width(gn, 0) + 10;
                round(g, x + 130, ry + 3, pw, 10, 4, 0xFF000000 | gr.get("couleur").getAsInt());
                s.text(g, gn, x + 135, ry + 4, 0xFF101418, 0, false);
            }
            s.text(g, s.fit(acc.isEmpty() ? "sans compte" : "compte : " + acc, 90, 0), x + 206, ry + 4, acc.isEmpty() ? MUTED : INK, 0, false);
            if (manage && m.get("modifiable").getAsBoolean()) {
                int bx = x + w - 2;
                boolean armed = firing.equals(uuid);
                bx -= armed ? 58 : 40;
                s.smallButton(g, bx, ry + 1, armed ? 56 : 38, rowH - 4, armed ? "Confirmer" : "Virer", () -> {
                    if (!firing.equals(uuid)) {
                        firing = uuid;
                        msg = "Virer " + nom + " : il perd ses droits et son compte. Clique « Confirmer ».";
                        msgAt = System.currentTimeMillis();
                        return;
                    }
                    firing = "";
                    JsonObject o = new JsonObject();
                    o.addProperty("uuid", uuid);
                    send("membre.virer", o);
                });
                bx -= 46;
                s.smallButton(g, bx, ry + 1, 44, rowH - 4, "Grade ›", () -> {
                    JsonObject o = new JsonObject();
                    o.addProperty("uuid", uuid);
                    o.addProperty("grade", next(lower, m.get("grade").getAsInt()));
                    send("membre.grade", o);
                });
            }
        }
    }

    /** Sélecteur arrondi (pastille de couleur + libellé), on clique pour passer au choix suivant. */
    private void pill(GuiGraphics g, int x, int y, int w, String label, int color, Runnable onClick) {
        boolean hov = s.over(x, y, w, 18);
        round(g, x, y, w, 18, 6, hov ? 0xFFDCE3EB : LINE);
        round(g, x + 6, y + 6, 6, 6, 3, 0xFF000000 | color);
        s.text(g, s.fit(label, w - 22, 0), x + 16, y + 5, INK, 0, false);
        s.hit(x, y, w, 18, LaptopScreen.HitKind.CLICK, onClick);
    }

    // --- Comptes -----------------------------------------------------------------------------------

    private void renderAccounts(GuiGraphics g, JsonObject st, int x, int y, int w, int h) {
        boolean manage = droit(st, "comptes");
        List<JsonObject> lower = lowerGrades(st);
        int top = y;
        if (manage) {
            // Nouveau compte : identifiant, code, grade (cliquer pour changer), Créer.
            if (lower.isEmpty()) newGrade = -1;
            else if (newGrade < 0 || lower.stream().noneMatch(gr -> gr.get("id").getAsInt() == newGrade)) newGrade = lower.get(lower.size() - 1).get("id").getAsInt();
            // Pour qui : un membre sans compte (sous son grade) ou un compte libre.
            List<String[]> owners = new ArrayList<>();
            owners.add(new String[] {"", "Compte libre"});
            for (JsonObject m : list(st, "membres")) {
                if (m.get("modifiable").getAsBoolean() && m.get("compte").getAsString().isEmpty()) owners.add(new String[] {m.get("uuid").getAsString(), m.get("nom").getAsString()});
            }
            if (owners.stream().noneMatch(o -> o[0].equals(newOwner))) newOwner = "";
            s.field(g, user, x, top, 110, 18, false, false);
            s.field(g, code, x + 114, top, 90, 18, false, false);
            s.button(g, x + w - 70, top, 70, 18, "Créer", LaptopScreen.BLUE, WHITE, () -> {
                JsonObject o = new JsonObject();
                o.addProperty("pseudo", user.value);
                o.addProperty("code", code.value);
                o.addProperty("grade", newGrade);
                if (!newOwner.isEmpty()) o.addProperty("uuid", newOwner);
                send("compte.creer", o);
                user.value = "";
                code.value = "";
                newOwner = "";
                s.focus = null;
            });
            top += 22;
            String ownerName = owners.stream().filter(o -> o[0].equals(newOwner)).map(o -> o[1]).findFirst().orElse("Compte libre");
            s.text(g, "Pour", x, top + 5, MUTED, 0, false);
            pill(g, x + 26, top, 120, s.fit(ownerName, 98, 0) + " ›", newOwner.isEmpty() ? 0xB7BDC6 : 0x5FD38A, () -> {
                int i = 0;
                for (int k = 0; k < owners.size(); k++) if (owners.get(k)[0].equals(newOwner)) i = k;
                newOwner = owners.get((i + 1) % owners.size())[0];
            });
            if (newOwner.isEmpty()) {
                JsonObject gr = gradeById(st, newGrade);
                s.text(g, "Grade", x + 154, top + 5, MUTED, 0, false);
                pill(g, x + 186, top, 100, gr == null ? "Aucun grade" : gr.get("nom").getAsString() + " ›", gr == null ? 0xB7BDC6 : gr.get("couleur").getAsInt(),
                        () -> newGrade = next(lower, newGrade));
            } else {
                s.text(g, "Le compte suit le grade du membre.", x + 154, top + 5, MUTED, 0, false);
            }
            top += 24;
        } else {
            s.text(g, "Tu peux voir les comptes, pas les modifier.", x, top + 2, MUTED, 0, false);
            top += 14;
        }
        List<JsonObject> accounts = list(st, "comptes");
        int rowH = 17, visible = Math.max(1, (h - (top - y)) / rowH);
        scroll = Mth.clamp(scroll, 0, Math.max(0, accounts.size() - visible));
        for (int k = scroll; k < accounts.size() && k < scroll + visible; k++) {
            JsonObject a = accounts.get(k);
            int ry = top + (k - scroll) * rowH;
            round(g, x, ry, w, rowH - 2, 4, WHITE);
            String pseudo = a.get("pseudo").getAsString();
            s.text(g, s.fit(pseudo + (a.get("moi").getAsBoolean() ? "  (toi)" : ""), 120, 1), x + 6, ry + 4, INK, 1, false);
            JsonObject gr = gradeById(st, a.get("grade").getAsInt());
            if (gr != null) {
                String gn = gr.get("nom").getAsString();
                int pw = s.width(gn, 0) + 10;
                round(g, x + 130, ry + 3, pw, 10, 4, 0xFF000000 | gr.get("couleur").getAsInt());
                s.text(g, gn, x + 135, ry + 4, 0xFF101418, 0, false);
            }
            String owner = a.has("membre") ? a.get("membre").getAsString() : "";
            String who = owner.isEmpty() ? a.get("joueur").getAsString() : "→ " + owner;
            if (!who.isEmpty()) s.text(g, s.fit(who, 80, 0), x + 216, ry + 4, owner.isEmpty() ? MUTED : 0xFF2E7D4F, 0, false);
            if (manage && a.get("modifiable").getAsBoolean()) {
                int bx = x + w - 2;
                bx -= 40;
                s.smallButton(g, bx, ry + 1, 38, rowH - 4, "Suppr.", () -> {
                    JsonObject o = new JsonObject();
                    o.addProperty("pseudo", pseudo);
                    send("compte.supprimer", o);
                });
                bx -= 42;
                s.smallButton(g, bx, ry + 1, 40, rowH - 4, "Code", () -> {
                    if (code.value.length() < 3) {
                        msg = "Écris le nouveau code dans le champ « Code » en haut.";
                        msgAt = System.currentTimeMillis();
                        return;
                    }
                    JsonObject o = new JsonObject();
                    o.addProperty("pseudo", pseudo);
                    o.addProperty("code", code.value);
                    send("compte.code", o);
                    code.value = "";
                });
                if (owner.isEmpty()) {
                    bx -= 46;
                    s.smallButton(g, bx, ry + 1, 44, rowH - 4, "Grade ›", () -> {
                        JsonObject o = new JsonObject();
                        o.addProperty("pseudo", pseudo);
                        o.addProperty("grade", next(lower, a.get("grade").getAsInt()));
                        send("compte.grade", o);
                    });
                }
            }
        }
    }

    private static int next(List<JsonObject> grades, int current) {
        if (grades.isEmpty()) return -1;
        for (int i = 0; i < grades.size(); i++) {
            if (grades.get(i).get("id").getAsInt() == current) return grades.get((i + 1) % grades.size()).get("id").getAsInt();
        }
        return grades.get(0).get("id").getAsInt();
    }

    // --- Grades ------------------------------------------------------------------------------------

    private void renderGrades(GuiGraphics g, JsonObject st, int x, int y, int w, int h) {
        boolean manage = droit(st, "grades");
        List<JsonObject> grades = list(st, "grades");
        if (selGrade < 0 || gradeById(st, selGrade) == null) selGrade = grades.isEmpty() ? -1 : grades.get(0).get("id").getAsInt();
        // À gauche : la hiérarchie (du plus haut au plus bas).
        int lw = 130, rowH = 18;
        for (int k = 0; k < grades.size(); k++) {
            JsonObject gr = grades.get(k);
            int id = gr.get("id").getAsInt(), ry = y + k * rowH;
            boolean on = id == selGrade, hov = s.over(x, ry, lw, rowH - 2);
            round(g, x, ry, lw, rowH - 2, 5, on ? INK : hov ? 0xFFDCE3EB : WHITE);
            round(g, x + 6, ry + 5, 6, 6, 3, 0xFF000000 | gr.get("couleur").getAsInt());
            s.text(g, s.fit((k + 1) + ". " + gr.get("nom").getAsString(), lw - 44, 0), x + 16, ry + 4, on ? WHITE : INK, 0, false);
            s.text(g, String.valueOf(gr.get("comptes").getAsLong()), x + lw - 28, ry + 4, on ? 0xFFB7C3D0 : MUTED, 0, false);
            s.hit(x, ry, lw - 20, rowH - 2, LaptopScreen.HitKind.CLICK, () -> {
                selGrade = id;
                gradeName.value = "";
            });
            if (manage && gr.get("modifiable").getAsBoolean()) {
                s.hit(x + lw - 18, ry, 9, rowH - 2, LaptopScreen.HitKind.CLICK, () -> move(id, true));
                s.hit(x + lw - 9, ry, 9, rowH - 2, LaptopScreen.HitKind.CLICK, () -> move(id, false));
                s.text(g, "▲", x + lw - 17, ry + 4, on ? WHITE : MUTED, 0, false);
                s.text(g, "▼", x + lw - 9, ry + 4, on ? WHITE : MUTED, 0, false);
            }
        }
        int by = y + grades.size() * rowH + 4;
        if (manage) {
            s.field(g, gradeName, x, by, lw - 44, 16, false, false);
            s.smallButton(g, x + lw - 40, by, 40, 16, "+ Grade", () -> {
                JsonObject o = new JsonObject();
                o.addProperty("nom", gradeName.value);
                send("grade.creer", o);
                gradeName.value = "";
                s.focus = null;
            });
        }
        // À droite : le grade choisi (nom, couleur, permissions).
        JsonObject gr = gradeById(st, selGrade);
        if (gr == null) return;
        int rx = x + lw + 10, rw = w - lw - 10, ry = y;
        boolean edit = manage && gr.get("modifiable").getAsBoolean();
        s.text(g, s.fit(gr.get("nom").getAsString(), rw - 80, 2), rx, ry, 0xFF000000 | gr.get("couleur").getAsInt(), 2, false);
        if (edit) {
            final int id = gr.get("id").getAsInt();
            s.smallButton(g, rx + rw - 64, ry - 2, 64, 14, "Supprimer", () -> {
                JsonObject o = new JsonObject();
                o.addProperty("id", id);
                send("grade.supprimer", o);
            });
            ry += 16;
            for (int k = 0; k < COLORS.length; k++) {
                int sx = rx + k * 13;
                if (COLORS[k] == gr.get("couleur").getAsInt()) round(g, sx - 1, ry - 1, 12, 12, 4, INK);
                round(g, sx, ry, 10, 10, 3, 0xFF000000 | COLORS[k]);
                final int c = COLORS[k];
                s.hit(sx, ry, 10, 10, LaptopScreen.HitKind.CLICK, () -> {
                    JsonObject o = new JsonObject();
                    o.addProperty("id", id);
                    o.addProperty("couleur", c);
                    send("grade.maj", o);
                });
            }
            if (!gradeName.value.isBlank()) {
                s.smallButton(g, rx + rw - 64, ry - 2, 64, 14, "Renommer", () -> {
                    JsonObject o = new JsonObject();
                    o.addProperty("id", id);
                    o.addProperty("nom", gradeName.value);
                    send("grade.maj", o);
                    gradeName.value = "";
                });
            }
        } else ry += 4;
        ry += 16;
        if (gr.get("rang").getAsInt() == 0) {
            s.text(g, "Dirigeant : tous les droits, toujours.", rx, ry, MUTED, 0, false);
            ry += 12;
        } else if (!edit) {
            s.text(g, "Grade égal ou au-dessus du tien : lecture seule.", rx, ry, MUTED, 0, false);
            ry += 12;
        }
        List<String> perms = new ArrayList<>();
        for (JsonElement e : gr.getAsJsonArray("perms")) perms.add(e.getAsString());
        // Serrées s'il le faut, pour que le dernier droit reste dans la fenêtre.
        int step = Mth.clamp((y + h - ry) / Math.max(1, st.getAsJsonArray("listeDroits").size()), 9, 13);
        for (JsonElement e : st.getAsJsonArray("listeDroits")) {
            String perm = e.getAsJsonArray().get(0).getAsString(), label = e.getAsJsonArray().get(1).getAsString();
            boolean on = perms.contains(perm), mine = droit(st, perm);
            int cbx = rx, cby = ry;
            round(g, cbx, cby, 10, 10, 3, on ? LaptopScreen.BLUE : LINE);
            if (on) round(g, cbx + 3, cby + 3, 4, 4, 2, WHITE);
            s.text(g, s.fit(label, rw - 16, 0), cbx + 14, cby + 1, edit && mine ? INK : MUTED, 0, false);
            if (edit && mine) {
                final int id = gr.get("id").getAsInt();
                s.hit(cbx, cby, rw, 11, LaptopScreen.HitKind.CLICK, () -> {
                    JsonObject o = new JsonObject();
                    o.addProperty("id", id);
                    o.addProperty("perm", perm);
                    send("grade.maj", o);
                });
            }
            ry += step;
        }
    }

    private void move(int id, boolean up) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        send(up ? "grade.monter" : "grade.descendre", o);
    }

    // --- Faction -----------------------------------------------------------------------------------

    private void renderFaction(GuiGraphics g, JsonObject st, int x, int y, int w, int h) {
        round(g, x, y, w, 56, 8, WHITE);
        fr.pandoramc.blason.Blason b = GSON.fromJson(st.get("blason"), fr.pandoramc.blason.Blason.class);
        LaptopScreen.image(g, BlasonImages.image("faction", st.get("couleur").getAsInt(), b, BlasonImages.Forme.ECU), x + 8, y + 7, 36, 42, 36, 42, 1F);
        s.text(g, "Faction", x + 52, y + 8, MUTED, 0, false);
        s.text(g, s.fit(st.get("faction").getAsString(), w - 66, 2), x + 52, y + 20, INK, 2, false);
        int members = list(st, "membres").size(), accounts = list(st, "comptes").size(), grades = list(st, "grades").size();
        s.text(g, members + (members > 1 ? " membres" : " membre") + " · " + accounts + (accounts > 1 ? " comptes" : " compte") + " · " + grades + " grades",
                x + 52, y + 40, MUTED, 0, false);
        int ry = y + 64;
        if (droit(st, "faction")) {
            s.text(g, "Renommer la faction", x, ry, MUTED, 1, false);
            ry += 12;
            s.field(g, factionName, x, ry, w - 94, 18, false, false);
            s.button(g, x + w - 90, ry, 90, 18, "Renommer", LaptopScreen.BLUE, WHITE, () -> {
                JsonObject o = new JsonObject();
                o.addProperty("nom", factionName.value);
                send("faction.nom", o);
                factionName.value = "";
                s.focus = null;
            });
            ry += 26;
        }
        if (st.get("rang").getAsInt() == 0) ry = renderHandover(g, st, x, ry, w);
        s.text(g, "Les PC faction communs n'affichent que les applis permises par le grade du compte.", x, ry, MUTED, 0, false);
        s.text(g, "Le PC administration est réservé aux grades qui ont « Accès au PC administration ».", x, ry + 11, MUTED, 0, false);
        if (st.get("rang").getAsInt() > 0) s.text(g, "Tu ne gères que les comptes et grades sous le tien.", x, ry + 22, RED, 0, false);
    }

    /** Dirigeant seulement : céder la direction à un membre (code + 2e clic de confirmation). */
    private int renderHandover(GuiGraphics g, JsonObject st, int x, int ry, int w) {
        List<String[]> heirs = new ArrayList<>();
        for (JsonObject m : list(st, "membres")) if (!m.get("moi").getAsBoolean()) heirs.add(new String[] {m.get("uuid").getAsString(), m.get("nom").getAsString()});
        s.text(g, "Céder la direction", x, ry, MUTED, 1, false);
        ry += 12;
        if (heirs.isEmpty()) {
            s.text(g, "Ajoute d'abord un membre (onglet Membres) pour lui passer la main.", x, ry, MUTED, 0, false);
            return ry + 18;
        }
        if (heirs.stream().noneMatch(h -> h[0].equals(heir))) {
            heir = heirs.get(0)[0];
            heirArmed = false;
        }
        String name = heirs.stream().filter(h -> h[0].equals(heir)).map(h -> h[1]).findFirst().orElse("");
        pill(g, x, ry, 120, s.fit(name, 98, 0) + " ›", 0xE5484D, () -> {
            int i = 0;
            for (int k = 0; k < heirs.size(); k++) if (heirs.get(k)[0].equals(heir)) i = k;
            heir = heirs.get((i + 1) % heirs.size())[0];
            heirArmed = false;
        });
        s.field(g, heirCode, x + 124, ry, 90, 18, false, false);
        String label = heirArmed ? "Confirmer ?" : "Céder";
        s.button(g, x + w - 90, ry, 90, 18, label, heirArmed ? RED : LaptopScreen.BLUE, WHITE, () -> {
            if (heirCode.value.length() < 3) {
                msg = "Écris ton code pour confirmer.";
                msgAt = System.currentTimeMillis();
                return;
            }
            if (!heirArmed) {
                heirArmed = true;
                msg = "Céder la direction à " + name + " ? Tu passeras au grade suivant. Reclique pour confirmer.";
                msgAt = System.currentTimeMillis();
                return;
            }
            heirArmed = false;
            JsonObject o = new JsonObject();
            o.addProperty("uuid", heir);
            o.addProperty("code", heirCode.value);
            send("faction.ceder", o);
            heirCode.value = "";
            s.focus = null;
        });
        ry += 21;
        s.text(g, s.fit("Il devient dirigeant, toi tu passes au grade juste en dessous. Impossible d'annuler seul.", w, 0), x, ry, RED, 0, false);
        return ry + 16;
    }

    private static void round(GuiGraphics g, int x, int y, int w, int h, int r, int argb) {
        if ((argb >>> 24) == 0 || w <= 0 || h <= 0) return;
        fr.pandoramc.station.client.Ui.smoothRound(g, x, y, w, h, r, argb);
    }
}
