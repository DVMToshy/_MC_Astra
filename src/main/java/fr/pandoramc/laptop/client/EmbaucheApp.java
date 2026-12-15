package fr.pandoramc.laptop.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import fr.pandoramc.laptop.EmbaucheOffres;
import fr.pandoramc.laptop.EmbaucheOffres.Offre;
import fr.pandoramc.laptop.client.LaptopScreen.Field;
import fr.pandoramc.laptop.client.LaptopScreen.Hit;
import fr.pandoramc.laptop.client.LaptopScreen.HitKind;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

/**
 * L'appli « Embauche » dans une fenêtre du PC (maquette Claude Design « Écrans du PC portable », planches Emploi*) :
 * compte (créer / se connecter), offres d'emploi avec recherche, liste infinie et détail, Mes emplois (4 onglets,
 * menu ⋮, statuts), notifications, profil et CV. Les données viennent du serveur ({@link EmbaucheClient}).
 */
final class EmbaucheApp {
    private static final int ACC = 0xFF3B5BDB, ACC_D = 0xFF2A3F9E, INK = 0xFF2B3440, MUTED = 0xFF5B6B7E, LIGHT = 0xFF8C99A8,
            TXT2 = 0xFF3D4856, BG = 0xFFF4F6F9, LINE = 0xFFE3E8EE, CARD_LINE = 0xFFE1E6EE, RED = 0xFFB3261E, WHITE = 0xFFFFFFFF,
            BAND = 0xFFF1F3F6, ICON_BG = 0xFFEEF1F5, ACTIVE = 0xFFEEF1FC;
    private static final int PAGE = 6;

    /** Statuts : libellé, fond, encre. */
    private static final String[][] ST = {
            {"envoyee", "Candidature envoyée"}, {"consultee", "Candidature consultée"}, {"message", "Message de l’employeur"},
            {"refus", "Non retenu par l’employeur"}, {"entretien", "Entretien en cours"}, {"offre", "Offre reçue"},
            {"recrute", "Recruté"}, {"nonrecrute", "Non recruté par l’employeur"}, {"plus", "Le poste ne m’intéresse plus"}};
    private static final int[][] ST_COL = {
            {0xFFE8EDFC, 0xFF2A3F9E}, {0xFFE7F3FB, 0xFF145E8C}, {0xFFFFF4DC, 0xFF8A5A00}, {0xFFFDECEC, 0xFFB3261E},
            {0xFFEFE9FD, 0xFF5B3CC4}, {0xFFE6F6EC, 0xFF1E7A45}, {0xFFD9F2E3, 0xFF146C3A}, {0xFFFDECEC, 0xFFB3261E},
            {0xFFEEF1F5, 0xFF5B6B7E}};
    private static final String[] MINE = {"entretien", "offre", "recrute", "nonrecrute", "plus"};
    private static final String[][] TABS = {{"enregistres", "Enregistrés"}, {"envoyees", "Candidatures envoyées"},
            {"entretiens", "Entretiens"}, {"archives", "Archivés"}};
    private static final String[][] DISPOS = {{"tout", "Tout de suite"}, {"semaine", "Dans la semaine"}, {"plus", "Plus tard"}};
    private static final String[][] PERMIS = {{"voiture", "Voiture"}, {"moto", "Moto"}, {"poids", "Poids lourd"}};

    /** Zone qui défile (au pixel, en douceur), à la molette ou en glissant. */
    private static final class Scroll {
        double px, shown;
        int max, x, y, w, h;
        /** Hauteur du contenu mesurée à l'image précédente. */
        int content;
        long last;

        void frame(long now, int content, int area) {
            max = Math.max(0, content - area);
            px = Mth.clamp(px, 0, max);
            float dt = last == 0 ? 0F : Math.min(0.1F, (now - last) / 1000F);
            last = now;
            shown += (px - shown) * Math.min(1F, dt * 16F);
            if (Math.abs(px - shown) < 0.3) shown = px;
            shown = Mth.clamp(shown, 0, max);
        }

        void reset() {
            px = shown = 0;
        }

        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final LaptopScreen s;
    private final List<Offre> offres = EmbaucheOffres.all();
    private final long openedAt = Util.getMillis();

    private String page = "";
    private String back = "profil";
    private long pageAt = openedAt;

    // compte
    private final Field prenom = new Field(20, false, false, "Camille");
    private final Field nom = new Field(20, false, false, "Martin");
    private final Field mail = new Field(60, false, false, "camille.martin@exemple.fr");
    private final Field mdp = new Field(32, true, false, "4 caractères minimum");
    private final Field mdp2 = new Field(32, true, false, "Encore une fois");
    private String err = "";
    private long shakeAt = -1;
    private String busyOp;
    private long busyAt;
    private int busyMin;
    private String busyJob = "";

    // offres
    private final Field q = new Field(40, false, false, "Intitulé de poste, entreprise ou mot-clé");
    private String qa = "";
    private int shown = PAGE;
    private long moreAt = -1;
    private String sel;
    private boolean compact;
    private long compactAt;
    private final Scroll list = new Scroll(), detail = new Scroll(), rows = new Scroll(), profil = new Scroll(), cvScroll = new Scroll();

    // mes emplois
    private String tab = "enregistres";
    private String menu, stMenu, gerer, pop;
    private int menuX, menuY;

    // message en haut
    private String flash;
    private boolean flashErr;
    private long flashAt;

    // CV en cours de modification
    private final Field poste = new Field(40, false, false, "Ex. Mécanicien, Serveuse, Livreur…");
    private final Field tel = new Field(20, false, false, "06 12 34 56 78");
    private final Field apropos = new Field(300, false, true, "Quelques lignes pour te présenter.");
    private final Field compIn = new Field(24, false, false, "Ex. Conduite, Cuisine, Négociation");
    private final List<Field[]> exp = new ArrayList<>();
    private final List<String> comp = new ArrayList<>();
    private final boolean[] permis = new boolean[3];
    private String dispo = "tout";

    // glisser pour défiler
    private Scroll dragScroll;
    private Hit dragHit;
    private double dragY, dragStart;
    private boolean dragMoved;

    EmbaucheApp(LaptopScreen s) {
        this.s = s;
        EmbaucheClient.replies.clear();
        EmbaucheClient.send("etat");
        busyOp = "etat";
        busyAt = openedAt;
        busyMin = 450;
        mdp.onEnter = () -> {
            if (page.equals("inscription")) signup();
            else login();
        };
        mdp2.onEnter = this::signup;
        q.onEnter = this::search;
        compIn.onEnter = this::addComp;
    }

    // --- Données ------------------------------------------------------------------------------

    private static CompoundTag me() {
        return EmbaucheClient.compte;
    }

    private static List<String> strings(CompoundTag c, String key) {
        List<String> out = new ArrayList<>();
        ListTag l = c.getList(key, Tag.TAG_STRING);
        for (int i = 0; i < l.size(); i++) out.add(l.getString(i));
        return out;
    }

    private static List<CompoundTag> apps(CompoundTag c) {
        List<CompoundTag> out = new ArrayList<>();
        ListTag l = c.getList("Apps", Tag.TAG_COMPOUND);
        for (int i = 0; i < l.size(); i++) out.add(l.getCompound(i));
        return out;
    }

    private static CompoundTag app(CompoundTag c, String job) {
        for (CompoundTag a : apps(c)) if (a.getString("Job").equals(job)) return a;
        return null;
    }

    private static int st(String k) {
        for (int i = 0; i < ST.length; i++) if (ST[i][0].equals(k)) return i;
        return 0;
    }

    private Offre job(String id) {
        return id == null ? null : EmbaucheOffres.get(id);
    }

    private List<Offre> results() {
        String text = qa.strip().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) return offres;
        String[] words = text.split("\\s+");
        List<Offre> out = new ArrayList<>();
        for (Offre o : offres) {
            String hay = (o.titre() + " " + o.entreprise() + " " + o.lieu() + " " + o.contrat() + " " + o.description()).toLowerCase(Locale.ROOT);
            boolean all = true;
            for (String w : words) if (!hay.contains(w)) all = false;
            if (all) out.add(o);
        }
        return out;
    }

    private static String when(long t) {
        long m = (System.currentTimeMillis() - t) / 60000L;
        if (m < 1) return "À l’instant";
        if (m < 60) return "Il y a " + m + " min";
        long h = m / 60;
        if (h < 24) return "Il y a " + h + " h";
        long d = h / 24;
        return d == 1 ? "Hier" : "Il y a " + d + " jours";
    }

    private static String tabOf(CompoundTag a) {
        return a.getBoolean("Archive") ? "archives" : a.getString("Statut").equals("entretien") ? "entretiens" : "envoyees";
    }

    private String notifText(CompoundTag a) {
        Offre o = job(a.getString("Job"));
        if (o == null) return null;
        return switch (a.getString("Statut")) {
            case "consultee" -> o.entreprise() + " a consulté ta candidature « " + o.titre() + " ».";
            case "message" -> o.entreprise() + " t’a envoyé un message à propos de « " + o.titre() + " ».";
            case "refus" -> o.entreprise() + " n’a pas retenu ta candidature « " + o.titre() + " ».";
            default -> null;
        };
    }

    // --- Actions --------------------------------------------------------------------------------

    private void go(String p) {
        if (!p.equals(page)) pageAt = Util.getMillis();
        page = p;
        pop = null;
        menu = null;
        stMenu = null;
        s.focus = null;
    }

    private void showFlash(String text, boolean bad) {
        flash = text;
        flashErr = bad;
        flashAt = Util.getMillis();
    }

    private void busy(String op, int min, String job) {
        busyOp = op;
        busyAt = Util.getMillis();
        busyMin = min;
        busyJob = job;
    }

    private boolean isBusy(String op) {
        return op.equals(busyOp);
    }

    private void fail(String text) {
        err = text;
        shakeAt = Util.getMillis();
    }

    private void toAuth(String p) {
        go(p);
        err = "";
        shakeAt = -1;
        for (Field f : new Field[] {prenom, nom, mail, mdp, mdp2}) f.value = "";
        s.focus = p.equals("inscription") ? prenom : p.equals("connexion") ? mail : null;
    }

    private void signup() {
        if (busyOp != null) return;
        err = "";
        CompoundTag t = new CompoundTag();
        t.putString("Op", "inscription");
        t.putString("Prenom", prenom.value);
        t.putString("Nom", nom.value);
        t.putString("Mail", mail.value);
        t.putString("Mdp", mdp.value);
        t.putString("Mdp2", mdp2.value);
        EmbaucheClient.send(t);
        busy("inscription", 900, "");
    }

    private void login() {
        if (busyOp != null) return;
        err = "";
        CompoundTag t = new CompoundTag();
        t.putString("Op", "connexion");
        t.putString("Mail", mail.value);
        t.putString("Mdp", mdp.value);
        EmbaucheClient.send(t);
        busy("connexion", 700, "");
    }

    private void logout() {
        EmbaucheClient.send("deconnexion");
        EmbaucheClient.compte = null;
        q.value = "";
        qa = "";
        sel = null;
        toAuth("accueil");
    }

    private void toOffres() {
        go("offres");
    }

    private void select(String id) {
        sel = id;
        detail.reset();
        compact = false;
    }

    private void firstOffer() {
        CompoundTag me = me();
        List<String> hidden = me == null ? List.of() : strings(me, "Hidden");
        sel = null;
        for (Offre o : results()) {
            if (!hidden.contains(o.id())) {
                sel = o.id();
                break;
            }
        }
        detail.reset();
        compact = false;
    }

    private void search() {
        qa = q.value;
        shown = PAGE;
        list.reset();
        firstOffer();
        s.focus = null;
    }

    private void toggleSave(String id) {
        EmbaucheClient.send("enregistrer", id);
    }

    private void hide(String id, boolean on) {
        CompoundTag t = new CompoundTag();
        t.putString("Op", "masquer");
        t.putString("Job", id);
        t.putBoolean("On", on);
        EmbaucheClient.send(t);
        if (on && id.equals(sel)) {
            List<String> hidden = strings(me(), "Hidden");
            String next = null;
            for (Offre o : results()) {
                if (!o.id().equals(id) && !hidden.contains(o.id())) {
                    next = o.id();
                    break;
                }
            }
            select(next);
        }
    }

    private void apply(String id) {
        CompoundTag me = me();
        if (me == null || busyOp != null || app(me, id) != null) return;
        if (!me.contains("Cv")) {
            showFlash("Crée d’abord ton CV : il est envoyé avec ta candidature.", true);
            editCv();
            return;
        }
        EmbaucheClient.send("postuler", id);
        busy("postuler", 900, id);
    }

    private void editCv() {
        CompoundTag me = me();
        if (me == null) return;
        CompoundTag cv = me.getCompound("Cv");
        poste.value = cv.getString("Poste");
        tel.value = cv.getString("Tel");
        apropos.value = cv.getString("Apropos");
        compIn.value = "";
        exp.clear();
        ListTag ex = cv.getList("Exp", Tag.TAG_COMPOUND);
        for (int i = 0; i < ex.size(); i++) {
            Field[] row = newExp();
            row[0].value = ex.getCompound(i).getString("Poste");
            row[1].value = ex.getCompound(i).getString("Employeur");
            row[2].value = ex.getCompound(i).getString("Duree");
            exp.add(row);
        }
        if (exp.isEmpty()) exp.add(newExp());
        comp.clear();
        comp.addAll(strings(cv, "Comp"));
        for (int k = 0; k < 3; k++) permis[k] = cv.getCompound("Permis").getBoolean(PERMIS[k][0]);
        dispo = cv.contains("Dispo") ? cv.getString("Dispo") : "tout";
        if (!page.equals("cv")) back = page.equals("offres") || page.equals("emplois") ? page : "profil";
        err = "";
        shakeAt = -1;
        cvScroll.reset();
        go("cv");
        s.focus = poste;
    }

    private static Field[] newExp() {
        return new Field[] {new Field(40, false, false, "Poste"), new Field(40, false, false, "Employeur"),
                new Field(20, false, false, "Durée (ex. 6 mois)")};
    }

    private void addComp() {
        String t = compIn.value.strip();
        if (!t.isEmpty() && !comp.contains(t) && comp.size() < 12) comp.add(t);
        compIn.value = "";
    }

    private void saveCv() {
        if (busyOp != null) return;
        CompoundTag cv = new CompoundTag();
        cv.putString("Poste", poste.value);
        cv.putString("Tel", tel.value);
        cv.putString("Apropos", apropos.value);
        ListTag ex = new ListTag();
        for (Field[] row : exp) {
            CompoundTag x = new CompoundTag();
            x.putString("Poste", row[0].value);
            x.putString("Employeur", row[1].value);
            x.putString("Duree", row[2].value);
            ex.add(x);
        }
        cv.put("Exp", ex);
        ListTag c = new ListTag();
        for (String k : comp) c.add(StringTag.valueOf(k));
        cv.put("Comp", c);
        CompoundTag p = new CompoundTag();
        for (int k = 0; k < 3; k++) p.putBoolean(PERMIS[k][0], permis[k]);
        cv.put("Permis", p);
        cv.putString("Dispo", dispo);
        CompoundTag t = new CompoundTag();
        t.putString("Op", "cv");
        t.put("Cv", cv);
        EmbaucheClient.send(t);
        busy("cv", 450, "");
    }

    private void setStatus(String job, String status) {
        CompoundTag t = new CompoundTag();
        t.putString("Op", "statut");
        t.putString("Job", job);
        t.putString("Statut", status);
        EmbaucheClient.send(t);
        stMenu = null;
    }

    /** Réponse du serveur (appliquée après un court chargement, comme dans la maquette). */
    private void poll(long now) {
        CompoundTag r = EmbaucheClient.replies.peek();
        if (r == null) return;
        String op = r.getString("Op");
        if (op.equals(busyOp) && now - busyAt < busyMin) return;
        EmbaucheClient.replies.poll();
        if (op.equals(busyOp)) busyOp = null;
        boolean ok = r.getBoolean("Ok");
        String msg = r.getString("Msg");
        CompoundTag me = me();
        if (op.equals("etat") && page.isEmpty()) {
            if (me != null) {
                go("offres");
                firstOffer();
            } else go("accueil");
            return;
        }
        if (!ok) {
            switch (op) {
                case "inscription", "connexion", "cv" -> fail(msg);
                case "postuler" -> {
                    showFlash(msg, true);
                    if (me != null && !me.contains("Cv")) editCv();
                }
                default -> showFlash(msg, true);
            }
            if (me == null && !page.equals("inscription") && !page.equals("connexion")) toAuth("accueil");
            return;
        }
        switch (op) {
            case "inscription", "connexion" -> {
                for (Field f : new Field[] {prenom, nom, mail, mdp, mdp2}) f.value = "";
                err = "";
                q.value = "";
                qa = "";
                shown = PAGE;
                list.reset();
                go("offres");
                firstOffer();
            }
            case "cv" -> {
                err = "";
                go("profil");
            }
            default -> {
            }
        }
        if (!msg.isEmpty() && !op.equals("connexion")) showFlash(msg, false);
        if (me == null && !page.isEmpty() && !page.equals("accueil") && !page.equals("inscription") && !page.equals("connexion"))
            toAuth("accueil");
    }

    // --- Souris (appelé par l'écran du PC) ------------------------------------------------------

    /** Clic : dans une liste qui défile, on attend de savoir si c'est un clic ou un glisser. */
    boolean press(double mx, double my, Hit h) {
        if (h != null && h.kind() != HitKind.CLICK && h.kind() != HitKind.BLOCK) return false;
        Scroll sc = scrollAt(mx, my);
        if (sc == null || sc.max <= 0) return false;
        dragScroll = sc;
        dragHit = h;
        dragY = my;
        dragStart = sc.px;
        dragMoved = false;
        return true;
    }

    boolean drag(double mx, double my) {
        if (dragScroll == null) return false;
        if (!dragMoved && Math.abs(my - dragY) > 3) dragMoved = true;
        if (dragMoved) {
            dragScroll.px = Mth.clamp(dragStart - (my - dragY), 0, dragScroll.max);
            dragScroll.shown = dragScroll.px;
        }
        return true;
    }

    boolean release() {
        if (dragScroll == null) return false;
        Scroll sc = dragScroll;
        dragScroll = null;
        if (!dragMoved && dragHit != null && dragHit.kind() == HitKind.CLICK && sc != null) {
            s.click();
            dragHit.action().run();
        }
        dragHit = null;
        return true;
    }

    void scrolled(double mx, double my, double amount) {
        Scroll sc = scrollAt(mx, my);
        if (sc != null) sc.px = Mth.clamp(sc.px - amount * 30, 0, sc.max);
    }

    private Scroll scrollAt(double mx, double my) {
        if (pop != null || menu != null || stMenu != null || gerer != null) return null;
        Scroll[] all = switch (page) {
            case "offres" -> new Scroll[] {list, detail};
            case "emplois" -> new Scroll[] {rows};
            case "profil" -> new Scroll[] {profil};
            case "cv" -> new Scroll[] {cvScroll};
            default -> new Scroll[0];
        };
        for (Scroll sc : all) if (sc.contains(mx, my)) return sc;
        return null;
    }

    // --- Outils de dessin -------------------------------------------------------------------

    private void t(GuiGraphics g, String str, int x, int y, int color, int style) {
        s.text(g, str, x, y, color, style, false);
    }

    private int w(String str, int style) {
        return s.width(str, style);
    }

    /** Texte sur plusieurs lignes ; renvoie la hauteur. */
    private int para(GuiGraphics g, String str, int x, int y, int width, int color, int style, boolean draw) {
        List<FormattedCharSequence> lines = s.wrap(str, width, style);
        if (draw) for (int k = 0; k < lines.size(); k++) g.drawString(s.font(), lines.get(k), x, y + k * 9, color, false);
        return lines.size() * 9;
    }

    private int paraC(GuiGraphics g, String str, int cx, int y, int width, int color, int style) {
        List<FormattedCharSequence> lines = s.wrap(str, width, style);
        for (int k = 0; k < lines.size(); k++) {
            int lw = s.font().width(lines.get(k));
            g.drawString(s.font(), lines.get(k), cx - lw / 2, y + k * 9, color, false);
        }
        return lines.size() * 9;
    }

    private void click(int x, int y, int width, int height, Runnable action) {
        s.hits.add(new Hit(x, y, width, height, HitKind.CLICK, action, 0, null));
    }

    private int chip(GuiGraphics g, String label, int x, int y, int bg, int fg) {
        int cw = w(label, 1) + 8;
        Ui.smoothRound(g, x, y, cw, 10, 3, bg);
        t(g, label, x + 4, y + 2, fg, 1);
        return cw;
    }

    private int pill(GuiGraphics g, String label, int x, int y, int bg, int fg) {
        int cw = w(label, 1) + 10;
        Ui.smoothRound(g, x, y, cw, 11, 5, bg);
        t(g, label, x + 5, y + 2, fg, 1);
        return cw;
    }

    private void primary(GuiGraphics g, int x, int y, int width, int height, int radius, String label, boolean spin, Runnable action) {
        boolean hov = s.over(x, y, width, height);
        Ui.smoothRound(g, x, y, width, height, radius, hov && !spin ? 0xFF4F6DE6 : ACC);
        int lw = w(label, 1) + (spin ? 10 : 0);
        int lx = x + (width - lw) / 2;
        if (spin) LaptopScreen.spinner(g, lx + 3, y + height / 2, 3, 0xFFFFFF);
        t(g, label, lx + (spin ? 10 : 0), y + (height - 7) / 2, WHITE, 1);
        if (!spin) click(x, y, width, height, action);
    }

    private void outlineBtn(GuiGraphics g, int x, int y, int width, int height, String label, int border, int fg, Runnable action) {
        boolean hov = s.over(x, y, width, height);
        Ui.smoothRound(g, x, y, width, height, Math.min(height / 2, 9), border);
        Ui.smoothRound(g, x + 1, y + 1, width - 2, height - 2, Math.min(height / 2, 9) - 1, hov ? 0xFFF2F5FE : WHITE);
        s.textC(g, label, x + width / 2, y + (height - 7) / 2, fg, 1, false);
        click(x, y, width, height, action);
    }

    private void iconBtn(GuiGraphics g, String icon, int x, int y, int size, int bg, int tint, Runnable action) {
        boolean hov = s.over(x, y, size, size);
        if (bg != 0 || hov) Ui.smoothRound(g, x, y, size, size, 5, hov ? (bg == 0 ? ACTIVE : Ui.alpha(0xDFE5FB, 1F)) : bg);
        int is = Math.max(8, size / 2 + 1);
        LaptopScreen.tinted(g, "emb_" + icon, x + (size - is) / 2, y + (size - is) / 2, is, tint);
        click(x, y, size, size, action);
    }

    private void link(GuiGraphics g, String label, int x, int y, int color, Runnable action) {
        int lw = w(label, 1);
        t(g, label, x, y, color, 1);
        if (s.over(x - 1, y - 2, lw + 2, 11)) g.fill(x, y + 8, x + lw, y + 9, color);
        click(x - 1, y - 2, lw + 2, 11, action);
    }

    /** Champ sans cadre (le cadre est dessiné autour). */
    private void bareField(GuiGraphics g, Field f, int x, int y, int width, int height) {
        boolean focused = s.focus == f;
        boolean caret = focused && (Util.getMillis() / 500) % 2 == 0;
        int ty = y + (height - 7) / 2;
        if (f.value.isEmpty()) {
            t(g, s.fit(f.placeholder, width - 4, 0), x, ty, LIGHT, 0);
            if (caret) g.fill(x, ty - 1, x + 1, ty + 8, INK);
        } else {
            String shownText = f.value;
            while (shownText.length() > 1 && w(shownText, 0) > width - 4) shownText = shownText.substring(1);
            t(g, shownText, x, ty, INK, 0);
            if (caret) {
                int cx = x + w(shownText, 0) + 1;
                g.fill(cx, ty - 1, cx + 1, ty + 8, INK);
            }
        }
        s.hits.add(new Hit(x - 4, y, width + 4, height, HitKind.FIELD, null, 0, f));
    }

    private int labelled(GuiGraphics g, String label, Field f, int x, int y, int width) {
        t(g, label, x, y, MUTED, 1);
        s.field(g, f, x, y + 9, width, 17, false, false);
        return 27;
    }

    private int errorBox(GuiGraphics g, int x, int y, int width, boolean draw) {
        if (err.isEmpty()) return 0;
        int h = para(g, err, 0, 0, width - 12, RED, 1, false) + 8;
        if (draw) {
            Ui.smoothRound(g, x, y, width, h, 5, 0xFFFDECEC);
            para(g, err, x + 6, y + 4, width - 12, RED, 1, true);
        }
        return h + 5;
    }

    private float shake(long now) {
        if (shakeAt < 0) return 0F;
        float k = (now - shakeAt) / 380F;
        if (k >= 1F) return 0F;
        return (float) Math.sin(k * Math.PI * 6) * 4F * (1F - k);
    }

    /** Coupe les zones cliquables ajoutées depuis {@code first} au rectangle visible. */
    private void clipHits(int first, int x0, int y0, int x1, int y1) {
        for (int k = s.hits.size() - 1; k >= first; k--) {
            Hit h = s.hits.get(k);
            int ax = Math.max(h.x(), x0), ay = Math.max(h.y(), y0), bx = Math.min(h.x() + h.w(), x1), by = Math.min(h.y() + h.h(), y1);
            if (bx <= ax || by <= ay) s.hits.remove(k);
            else s.hits.set(k, new Hit(ax, ay, bx - ax, by - ay, h.kind(), h.action(), h.id(), h.field()));
        }
    }

    private void bar(GuiGraphics g, Scroll sc, int x, int y, int h, int content) {
        if (sc.max <= 0) return;
        int th = Math.max(14, h * h / Math.max(1, content));
        int ty = y + (int) ((h - th) * (sc.shown / sc.max));
        Ui.smoothRound(g, x, y, 3, h, 1, 0x1A2B3440);
        Ui.smoothRound(g, x, ty, 3, th, 1, dragScroll == sc ? 0x992B3440 : 0x662B3440);
    }

    // --- Dessin ---------------------------------------------------------------------------------

    void render(GuiGraphics g, int x, int y, int width, int height, long now) {
        poll(now);
        if (page.isEmpty()) {
            LaptopScreen.spinner(g, x + width / 2, y + height / 2 - 4, 6, 0x3B5BDB);
            s.textC(g, "Chargement…", x + width / 2, y + height / 2 + 8, MUTED, 0, false);
            return;
        }
        CompoundTag me = me();
        if (me == null && !page.equals("accueil") && !page.equals("inscription") && !page.equals("connexion")) toAuth("accueil");
        switch (page) {
            case "accueil", "inscription", "connexion" -> renderAuth(g, x, y, width, height, now);
            case "cv" -> renderCvEdit(g, me, x, y, width, height, now);
            default -> renderLogged(g, me, x, y, width, height, now);
        }
        renderFlash(g, x, y, width, now);
    }

    private void renderFlash(GuiGraphics g, int x, int y, int width, long now) {
        if (flash == null) return;
        long t = now - flashAt;
        if (t > 2600) {
            flash = null;
            return;
        }
        float p = LaptopScreen.pop(t / 220F);
        float out = t > 2400 ? 1F - (t - 2400) / 200F : 1F;
        int tw = Math.min(width - 40, w(flash, 1) + 16);
        List<FormattedCharSequence> lines = s.wrap(flash, tw - 16, 1);
        int th = lines.size() * 9 + 8;
        int fx = x + (width - tw) / 2, fy = y + 31;
        g.pose().pushPose();
        g.pose().translate(0, 0, 70);
        s.scaled(g, fx + tw / 2F, fy + th / 2F, 0.9F + 0.1F * p);
        int bg = flashErr ? 0xC0392B : 0x1F2A3A;
        Ui.smoothRound(g, fx, fy + 2, tw, th, 6, Ui.alpha(0x000000, 0.18F * out));
        Ui.smoothRound(g, fx, fy, tw, th, 6, Ui.alpha(bg, out));
        for (int k = 0; k < lines.size(); k++) g.drawString(s.font(), lines.get(k), fx + 8, fy + 4 + k * 9, Ui.alpha(0xFFFFFF, Math.max(0.05F, out)), false);
        g.pose().popPose();
    }

    // ---- compte

    private void renderAuth(GuiGraphics g, int x, int y, int width, int height, long now) {
        int hw = Math.min(125, width / 3);
        g.fillGradient(x, y, x + hw, y + height - 7, ACC, ACC_D);
        Ui.smoothRound(g, x, y + height - 14, hw, 14, 7, ACC_D);
        g.fill(x + 7, y + height - 7, x + hw, y + height, ACC_D);
        Ui.smoothRound(g, x + 11, y + 13, 28, 28, 8, 0x29FFFFFF);
        LaptopScreen.tinted(g, "emb_glyphe", x + 15, y + 17, 20, WHITE);
        t(g, "Embauche", x + 11, y + 49, WHITE, 3);
        para(g, "La plateforme pour trouver un emploi et voir les annonces de recrutement.", x + 11, y + 64, hw - 22, 0xE6FFFFFF, 0, true);
        int by = y + height - 46;
        LaptopScreen.tinted(g, "emb_ecran", x + 11, by, 9, WHITE);
        para(g, "Un seul compte, sur n’importe quel ordinateur.", x + 24, by + 1, hw - 34, 0xE6FFFFFF, 0, true);
        LaptopScreen.tinted(g, "emb_file", x + 11, by + 22, 9, WHITE);
        para(g, "Ton CV en quelques minutes.", x + 24, by + 23, hw - 34, 0xE6FFFFFF, 0, true);

        float slide = LaptopScreen.ease((now - pageAt) / 260F);
        int px = x + hw + 17 + Math.round((1F - slide) * 10F + shake(now)), pw = width - hw - 34;
        g.pose().pushPose();
        switch (page) {
            case "accueil" -> {
                String text = "Ton compte ne dépend pas de ce PC : tu le retrouves sur n’importe quel ordinateur où tu te connectes.";
                int ph = para(g, text, 0, 0, pw, MUTED, 0, false);
                int total = 12 + 6 + ph + 10 + 20 + 7 + 20;
                int ty = y + (height - total) / 2;
                t(g, "Bienvenue", px, ty, INK, 3);
                para(g, text, px, ty + 18, pw, MUTED, 0, true);
                int bty = ty + 18 + ph + 10;
                primary(g, px, bty, pw, 20, 10, "Créer un compte", false, () -> toAuth("inscription"));
                outlineBtn(g, px, bty + 27, pw, 20, "J’ai déjà un compte", ACC, ACC, () -> toAuth("connexion"));
            }
            case "inscription" -> {
                int ty = y + 10;
                t(g, "Créer un compte", px, ty, INK, 3);
                ty += 17;
                int half = (pw - 5) / 2;
                labelled(g, "Prénom", prenom, px, ty, half);
                labelled(g, "Nom", nom, px + half + 5, ty, pw - half - 5);
                ty += 27;
                ty += labelled(g, "Adresse e-mail", mail, px, ty, pw);
                labelled(g, "Mot de passe", mdp, px, ty, half);
                labelled(g, "Confirmer", mdp2, px + half + 5, ty, pw - half - 5);
                ty += 29;
                ty += errorBox(g, px, ty, pw, true);
                boolean busy = isBusy("inscription");
                primary(g, px, ty, pw, 20, 10, busy ? "Création du compte…" : "Créer mon compte", busy, this::signup);
                ty += 26;
                String a = "Déjà un compte ? ", b = "Se connecter";
                int lx = px + (pw - w(a, 0) - w(b, 1)) / 2;
                t(g, a, lx, ty, MUTED, 0);
                link(g, b, lx + w(a, 0), ty, ACC, () -> toAuth("connexion"));
            }
            default -> {
                int eh = errorBox(g, 0, 0, pw, false);
                int total = 12 + 5 + 27 + 27 + eh + 2 + 20 + 8 + 9;
                int ty = y + Math.max(8, (height - total) / 2);
                t(g, "Se connecter", px, ty, INK, 3);
                ty += 17;
                ty += labelled(g, "Adresse e-mail", mail, px, ty, pw);
                mdp.placeholder = "Ton mot de passe";
                ty += labelled(g, "Mot de passe", mdp, px, ty, pw);
                ty += 2;
                ty += errorBox(g, px, ty, pw, true);
                boolean busy = isBusy("connexion");
                primary(g, px, ty, pw, 20, 10, busy ? "Connexion…" : "Se connecter", busy, this::login);
                ty += 28;
                String a = "Pas encore de compte ? ", b = "Créer un compte";
                int lx = px + (pw - w(a, 0) - w(b, 1)) / 2;
                t(g, a, lx, ty, MUTED, 0);
                link(g, b, lx + w(a, 0), ty, ACC, () -> toAuth("inscription"));
            }
        }
        if (page.equals("inscription")) mdp.placeholder = "4 caractères minimum";
        g.pose().popPose();
    }

    // ---- connecté : barre du haut + pages

    private void renderLogged(GuiGraphics g, CompoundTag me, int x, int y, int width, int height, long now) {
        if (me == null) return;
        int y2 = y + 25, h2 = height - 25;
        switch (page) {
            case "emplois" -> renderEmplois(g, me, x, y2, width, h2, now);
            case "profil" -> renderProfil(g, me, x, y2, width, h2, now);
            default -> renderOffres(g, me, x, y2, width, h2, now);
        }
        renderTopbar(g, me, x, y, width, height, now);
        if (gerer != null) renderGerer(g, me, x, y, width, height, now);
    }

    private void renderTopbar(GuiGraphics g, CompoundTag me, int x, int y, int width, int height, long now) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 30);
        g.fill(x, y, x + width, y + 25, WHITE);
        g.fill(x, y + 24, x + width, y + 25, LINE);
        Ui.smoothRound(g, x + 7, y + 5, 15, 15, 4, ACC);
        LaptopScreen.tinted(g, "emb_glyphe", x + 9, y + 7, 11, WHITE);
        t(g, "Embauche", x + 26, y + 9, ACC_D, 2);
        int lw = w("Embauche", 2);
        click(x + 5, y + 3, lw + 25, 19, this::toOffres);
        int tx = x + 26 + lw + 12;
        String tabLabel = "Offres d’emploi";
        int tw = w(tabLabel, 1);
        boolean onOffres = page.equals("offres");
        t(g, tabLabel, tx, y + 9, s.over(tx - 3, y, tw + 6, 25) || onOffres ? (onOffres ? INK : ACC_D) : INK, 1);
        if (onOffres) g.fill(tx - 3, y + 23, tx + tw + 3, y + 25, ACC);
        click(tx - 3, y, tw + 6, 25, this::toOffres);

        String pub = "Entreprises / Publier une offre";
        int pw = w(pub, 0);
        int rx = x + width - 7 - pw;
        t(g, pub, rx, y + 9, INK, 0);
        if (s.over(rx - 2, y + 4, pw + 4, 17)) g.fill(rx, y + 17, rx + pw, y + 18, INK);
        click(rx - 2, y + 4, pw + 4, 17, () -> {
            pop = null;
            showFlash("Publier une offre n’est pas encore possible.", true);
        });
        g.fill(rx - 6, y + 7, rx - 5, y + 19, 0xFFDFE4EA);
        int bx = rx - 12 - 20;
        // De droite à gauche : compte, notifications, mes emplois, messages.
        int unread = 0;
        List<String> lus = strings(me, "Lus");
        List<CompoundTag> notifs = new ArrayList<>();
        for (CompoundTag a : apps(me)) {
            if (notifText(a) == null) continue;
            notifs.add(a);
            if (!lus.contains(a.getString("Job") + a.getString("Statut"))) unread++;
        }
        int userX = bx, bellX = bx - 21, jobsX = bx - 42, msgX = bx - 63;
        iconBtn(g, "user", userX, y + 2, 20, "compte".equals(pop) ? ACTIVE : 0, ACC_D, () -> pop = "compte".equals(pop) ? null : "compte");
        iconBtn(g, "bell", bellX, y + 2, 20, "notif".equals(pop) ? ACTIVE : 0, ACC_D, () -> {
            boolean open = !"notif".equals(pop);
            pop = open ? "notif" : null;
            if (open) EmbaucheClient.send("lus");
        });
        if (unread > 0) {
            String n = String.valueOf(unread);
            int nw = Math.max(9, w(n, 1) + 4);
            Ui.smoothRound(g, bellX + 20 - nw - 1, y + 2, nw + 2, 10, 5, WHITE);
            Ui.smoothRound(g, bellX + 20 - nw, y + 3, nw, 8, 4, 0xFFD93A3A);
            s.textC(g, n, bellX + 20 - nw / 2, y + 3, WHITE, 1, false);
        }
        iconBtn(g, "jobs", jobsX, y + 2, 20, page.equals("emplois") ? ACTIVE : 0, ACC_D, () -> go("emplois"));
        iconBtn(g, "msg", msgX, y + 2, 20, 0, ACC_D, () -> {
            pop = null;
            showFlash("La messagerie n’est pas encore disponible.", true);
        });
        g.pose().popPose();

        if (pop == null) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 50);
        // Un clic ailleurs ferme la fenêtre ouverte.
        click(x, y, width, height, () -> pop = null);
        if (pop.equals("notif")) {
            int pw2 = 150, px = Math.min(bellX + 10 - pw2 / 2 + 30, x + width - pw2 - 4), py = y + 23;
            int ih = 0;
            List<Integer> hs = new ArrayList<>();
            for (CompoundTag a : notifs) {
                int hh = para(g, notifText(a), 0, 0, pw2 - 22, INK, 0, false) + 13;
                hs.add(hh);
                ih += hh + 1;
            }
            int ph = 18 + (notifs.isEmpty() ? 26 : ih) + 4;
            ph = Math.min(ph, 150);
            popBox(g, px, py, pw2, ph, now);
            click(px, py, pw2, ph, () -> {});
            t(g, "Notifications", px + 8, py + 7, INK, 2);
            int cy = py + 19;
            if (notifs.isEmpty()) s.textC(g, "Aucune notification pour le moment.", px + pw2 / 2, cy + 8, MUTED, 0, false);
            for (int k = 0; k < notifs.size() && cy + hs.get(k) <= py + ph; k++) {
                CompoundTag a = notifs.get(k);
                boolean un = !lus.contains(a.getString("Job") + a.getString("Statut"));
                int hh = hs.get(k);
                if (un) Ui.smoothRound(g, px + 4, cy, pw2 - 8, hh, 5, 0xFFF2F5FE);
                Ui.smoothRound(g, px + 9, cy + 5, 4, 4, 2, un ? ACC : 0xFFD5DBE3);
                para(g, notifText(a), px + 17, cy + 3, pw2 - 22, INK, 0, true);
                t(g, when(a.getLong("Quand")), px + 17, cy + hh - 10, LIGHT, 0);
                click(px + 4, cy, pw2 - 8, hh, () -> {
                    go("emplois");
                    tab = "envoyees";
                });
                cy += hh + 1;
            }
        } else {
            int pw2 = 118, px = Math.min(userX + 10 - pw2 / 2 + 20, x + width - pw2 - 4), py = y + 23;
            int ph = 26 + 3 * 19 + 4;
            popBox(g, px, py, pw2, ph, now);
            click(px, py, pw2, ph, () -> {});
            String full = me.getString("Prenom") + " " + me.getString("Nom");
            t(g, s.fit(full, pw2 - 14, 2), px + 7, py + 6, INK, 2);
            t(g, s.fit(me.getString("Mail"), pw2 - 14, 0), px + 7, py + 16, MUTED, 0);
            g.fill(px + 4, py + 26, px + pw2 - 4, py + 27, 0xFFEEF1F5);
            menuItem(g, "Mon profil et mon CV", px + 3, py + 29, pw2 - 6, INK, () -> go("profil"));
            menuItem(g, "Mes emplois", px + 3, py + 48, pw2 - 6, INK, () -> go("emplois"));
            menuItem(g, "Se déconnecter", px + 3, py + 67, pw2 - 6, RED, this::logout);
        }
        g.pose().popPose();
    }

    private void popBox(GuiGraphics g, int x, int y, int width, int height, long now) {
        Ui.smoothRound(g, x - 1, y + 2, width + 2, height + 2, 8, 0x30142035);
        Ui.smoothRound(g, x, y, width, height, 7, WHITE);
    }

    private void menuItem(GuiGraphics g, String label, int x, int y, int width, int color, Runnable action) {
        if (s.over(x, y, width, 18)) Ui.smoothRound(g, x, y, width, 18, 4, ICON_BG);
        t(g, label, x + 6, y + 6, color, color == RED ? 1 : 0);
        click(x, y, width, 18, action);
    }

    // ---- offres

    private void renderOffres(GuiGraphics g, CompoundTag me, int x, int y, int width, int height, long now) {
        g.fillGradient(x, y, x + width, y + height - 7, 0xFFEEF2FD, BG);
        List<String> saved = strings(me, "Saved"), hidden = strings(me, "Hidden");

        // recherche
        int sw = Math.min(280, width - 16), sx = x + (width - sw) / 2, sy = y + 6;
        Ui.smoothRound(g, sx, sy + 1, sw, 22, 6, 0x10142035);
        Ui.smoothRound(g, sx, sy, sw, 22, 6, s.focus == q ? ACC : 0xFFC5CDDB);
        Ui.smoothRound(g, sx + 1, sy + 1, sw - 2, 20, 5, WHITE);
        LaptopScreen.tinted(g, "emb_search", sx + 6, sy + 6, 10, MUTED);
        int btnW = w("Rechercher", 1) + 14;
        int clearW = q.value.isEmpty() ? 0 : 16;
        bareField(g, q, sx + 21, sy + 1, sw - 21 - btnW - 4 - clearW, 20);
        if (clearW > 0) iconBtn(g, "x", sx + sw - btnW - 3 - 16, sy + 3, 15, 0, MUTED, () -> {
            q.value = "";
            qa = "";
            shown = PAGE;
            list.reset();
        });
        primary(g, sx + sw - btnW - 2, sy + 2, btnW, 18, 5, "Rechercher", false, this::search);

        int top = y + 34, bottom = y + height - 6;
        int lx = x + 7, lw = Math.min(165, (width - 20) / 2);
        int dx = lx + lw + 6, dw = x + width - 7 - dx;

        // liste
        List<Offre> res = results();
        int cw = lw - 6;
        List<Offre> visible = res.subList(0, Math.min(shown, res.size()));
        int[] heights = new int[visible.size()];
        int content = 24;
        for (int k = 0; k < visible.size(); k++) {
            Offre o = visible.get(k);
            heights[k] = hidden.contains(o.id()) ? 20 : cardHeight(o, app(me, o.id()) != null, cw);
            content += heights[k] + 4;
        }
        boolean loading = moreAt >= 0;
        boolean end = !loading && shown >= res.size() && !res.isEmpty();
        content += res.isEmpty() ? 40 : loading ? 20 : end ? 22 : 0;
        int areaH = bottom - top;
        list.x = lx;
        list.y = top;
        list.w = lw;
        list.h = areaH;
        list.frame(now, content, areaH);
        if (moreAt < 0 && shown < res.size() && list.shown + areaH > content - 30) moreAt = now;
        if (moreAt >= 0 && now - moreAt > 650) {
            shown += PAGE;
            moreAt = -1;
        }
        int first = s.hits.size();
        s.clipBegin(g, lx - 2, top, lx + lw + 2, bottom);
        int cy = top - (int) Math.round(list.shown);
        t(g, s.fit("Bienvenue, " + me.getString("Prenom"), cw - 4, 2), lx + 1, cy + 2, INK, 2);
        String sub = qa.strip().isEmpty() ? "Offres d’emploi recommandées"
                : res.size() + " offre" + (res.size() > 1 ? "s" : "") + " pour « " + qa.strip() + " »";
        t(g, s.fit(sub, cw - 4, 0), lx + 1, cy + 13, MUTED, 0);
        cy += 24;
        for (int k = 0; k < visible.size(); k++) {
            Offre o = visible.get(k);
            int ch = heights[k];
            if (cy + ch > top && cy < bottom) {
                if (hidden.contains(o.id())) {
                    Ui.smoothRound(g, lx, cy, cw, ch, 6, ICON_BG);
                    t(g, s.fit("Offre masquée : tu ne la verras plus.", cw - 44, 0), lx + 7, cy + 7, MUTED, 0);
                    link(g, "Annuler", lx + cw - 7 - w("Annuler", 1), cy + 7, ACC, () -> hide(o.id(), false));
                } else card(g, o, lx, cy, cw, ch, saved.contains(o.id()), app(me, o.id()) != null);
            }
            cy += ch + 4;
        }
        if (loading) {
            String l = "Chargement d’autres offres…";
            int tw2 = w(l, 0) + 10;
            LaptopScreen.spinner(g, lx + (cw - tw2) / 2 + 3, cy + 8, 3, 0x3B5BDB);
            t(g, l, lx + (cw - tw2) / 2 + 10, cy + 5, MUTED, 0);
        } else if (end) {
            s.textC(g, "Tu as vu toutes les offres disponibles.", lx + cw / 2, cy + 5, LIGHT, 0, false);
        } else if (res.isEmpty()) {
            paraC(g, "Aucune offre ne correspond à « " + qa.strip() + " ».", lx + cw / 2, cy + 10, cw - 10, MUTED, 0);
        }
        s.clipEnd(g);
        clipHits(first, lx, top, lx + lw, bottom);
        bar(g, list, lx + lw - 3, top, areaH, content);

        // détail
        Ui.smoothRound(g, dx, top + 1, dw, bottom - top, 7, 0x14142035);
        Ui.smoothRound(g, dx, top, dw, bottom - top, 7, WHITE);
        Offre o = job(sel);
        if (o == null || hidden.contains(o.id())) {
            paraC(g, "Choisis une offre à gauche pour voir tous ses détails.", dx + dw / 2, top + (bottom - top) / 2 - 8, dw - 30, MUTED, 0);
            detail.x = detail.w = 0;
            return;
        }
        renderDetail(g, me, o, saved.contains(o.id()), app(me, o.id()) != null, dx, top, dw, bottom - top, now);
    }

    private int cardHeight(Offre o, boolean applied, int cw) {
        int h = 6;
        if (o.simple() || o.nouveau() || applied) h += 13;
        h += s.wrap(o.titre(), cw - 29, 1).size() * 9;
        h += 9 + 10;
        int c1 = w(o.salaire(), 1) + 8, c2 = w(o.contrat(), 1) + 8;
        h += c1 + 3 + c2 <= cw - 12 ? 13 : 26;
        return h + 4;
    }

    private void card(GuiGraphics g, Offre o, int x, int y, int cw, int ch, boolean saved, boolean applied) {
        boolean on = o.id().equals(sel);
        boolean hov = s.over(x, y, cw, ch);
        Ui.smoothRound(g, x, y, cw, ch, 6, on ? ACC : hov ? 0xFF9FB0E8 : CARD_LINE);
        Ui.smoothRound(g, x + 1, y + 1, cw - 2, ch - 2, 5, WHITE);
        click(x, y, cw, ch, () -> select(o.id()));
        int cy = y + 6, cx = x + 7;
        if (o.simple() || o.nouveau() || applied) {
            int bx = cx;
            if (o.simple()) bx += chip(g, "Candidature simplifiée", bx, cy, 0xFFE8EDFC, ACC_D) + 3;
            if (o.nouveau() && bx + w("Nouveau", 1) + 8 < x + cw - 22) bx += chip(g, "Nouveau", bx, cy, 0xFFFDE8EE, 0xFFB4234D) + 3;
            if (applied && bx + w("Envoyée", 1) + 8 < x + cw - 22) chip(g, "Envoyée", bx, cy, 0xFFE6F6EC, 0xFF1E7A45);
            cy += 13;
        }
        cy += para(g, o.titre(), cx, cy, cw - 29, INK, 1, true);
        t(g, s.fit(o.entreprise(), cw - 14, 0), cx, cy, TXT2, 0);
        cy += 9;
        LaptopScreen.tinted(g, "emb_pin", cx - 1, cy, 8, MUTED);
        t(g, s.fit(o.lieu(), cw - 24, 0), cx + 8, cy + 1, MUTED, 0);
        cy += 11;
        int c1 = w(o.salaire(), 1) + 8, c2 = w(o.contrat(), 1) + 8;
        Ui.smoothRound(g, cx, cy, Math.min(c1, cw - 14), 10, 3, 0xFFE9F6EE);
        t(g, s.fit(o.salaire(), cw - 22, 1), cx + 4, cy + 2, 0xFF1E6B40, 1);
        if (c1 + 3 + c2 <= cw - 12) chip(g, o.contrat(), cx + c1 + 3, cy, ICON_BG, TXT2);
        else chip(g, o.contrat(), cx, cy + 13, ICON_BG, TXT2);
        iconBtn(g, saved ? "book_on" : "book", x + cw - 20, y + 4, 16, 0, saved ? ACC : INK, () -> toggleSave(o.id()));
        iconBtn(g, "hide", x + cw - 20, y + 21, 16, 0, INK, () -> hide(o.id(), true));
    }

    private int headerHeight(Offre o, int dw) {
        return 8 + s.wrap(o.titre(), dw - 18, 2).size() * 10 + 3 + 9 + 9 + 9 + 4 + 20 + 8;
    }

    private void renderDetail(GuiGraphics g, CompoundTag me, Offre o, boolean saved, boolean applied, int dx, int top, int dw, int dh, long now) {
        int iw = dw - 18;
        int hh = headerHeight(o, dw);
        int content = detail.content;
        detail.x = dx;
        detail.y = top;
        detail.w = dw;
        detail.h = dh;
        detail.frame(now, content, dh - 2);
        boolean was = compact;
        compact = was ? detail.shown > 2 : detail.shown > 25;
        if (compact != was) compactAt = now;

        int first = s.hits.size();
        s.clipBegin(g, dx, top + 1, dx + dw, top + dh - 1);
        int y = top - (int) Math.round(detail.shown);
        int cx = dx + 9;
        // en-tête complet (défile avec le contenu)
        int cy = y + 8;
        cy += para(g, o.titre(), cx, cy, iw, INK, 2, true) + 3;
        t(g, s.fit(o.entreprise(), iw, 1), cx, cy, ACC_D, 1);
        t(g, s.fit(o.adresse(), iw, 0), cx, cy + 9, TXT2, 0);
        t(g, s.fit(o.salaire() + " · " + o.contrat(), iw, 0), cx, cy + 18, TXT2, 0);
        cy += 31;
        actions(g, o, saved, applied, cx, cy, 20, false);
        cy = y + hh;
        g.fill(dx, cy, dx + dw, cy + 3, BAND);
        cy += 3 + 7;
        // détails du poste
        t(g, "Détails du poste", cx, cy, INK, 2);
        cy += 14;
        cy += infoRow(g, "money", "Rémunération", o.salaire(), cx, cy, iw);
        cy += infoRow(g, "clock", o.contrat(), o.horaires(), cx, cy, iw);
        cy += infoRow(g, "pin", "Lieu de travail", o.adresse(), cx, cy, iw);
        cy += 4 - 5;
        g.fill(dx, cy, dx + dw, cy + 3, BAND);
        cy += 3 + 7;
        // description
        t(g, "Description du poste", cx, cy, INK, 2);
        cy += 14;
        cy += para(g, o.description(), cx, cy, iw, TXT2, 0, true) + 6;
        t(g, "Profil recherché", cx, cy, INK, 1);
        cy += 11;
        for (String p : o.profil()) {
            t(g, "•", cx + 2, cy, TXT2, 0);
            cy += para(g, p, cx + 9, cy, iw - 8, TXT2, 0, true);
        }
        cy += 7;
        g.fill(dx, cy, dx + dw, cy + 3, BAND);
        cy += 3 + 7;
        t(g, "Avantages", cx, cy, INK, 2);
        cy += 14;
        int ax = cx, ay = cy;
        for (String a : o.avantages()) {
            int aw = w(a, 0) + 10;
            if (ax > cx && ax + aw > cx + iw) {
                ax = cx;
                ay += 15;
            }
            Ui.smoothRound(g, ax, ay, aw, 12, 6, ICON_BG);
            t(g, a, ax + 5, ay + 3, TXT2, 0);
            ax += aw + 4;
        }
        detail.content = ay + 12 + 10 - y;
        s.clipEnd(g);
        int clipTop = compact ? top + 22 : top;
        clipHits(first, dx, clipTop, dx + dw, top + dh);
        bar(g, detail, dx + dw - 4, top + (compact ? 24 : 3), dh - (compact ? 27 : 6), content);

        if (compact) {
            float p = LaptopScreen.ease((now - compactAt) / 220F);
            g.pose().pushPose();
            g.pose().translate(0, Math.round((1F - p) * 7F), 20);
            int bh = 22;
            Ui.smoothRound(g, dx, top, dw, bh, 7, Ui.alpha(0xFFFFFF, p));
            g.fill(dx, top + 7, dx + dw, top + bh, Ui.alpha(0xFFFFFF, p));
            g.fill(dx, top + bh, dx + dw, top + bh + 1, Ui.alpha(0xE3E8EE, p));
            g.fill(dx, top + bh + 1, dx + dw, top + bh + 3, Ui.alpha(0x142035, 0.07F * p));
            int btnsW = (applied ? w("Envoyée", 1) + 24 : w("Postuler", 1) + 16) + 3 * 19 + 2;
            int tw = dw - 16 - btnsW;
            t(g, s.fit(o.titre(), tw, 1), dx + 8, top + 3, Ui.alpha(0x2B3440, Math.max(0.1F, p)), 1);
            t(g, s.fit(o.entreprise() + " · " + o.salaire(), tw, 0), dx + 8, top + 12, Ui.alpha(0x2A3F9E, Math.max(0.1F, p)), 0);
            s.hits.add(new Hit(dx, top, dw, bh, HitKind.BLOCK, null, 0, null));
            actions(g, o, saved, applied, dx + dw - 6 - btnsW, top + 3, 16, true);
            g.pose().popPose();
        }
    }

    private int chipsHeight(List<String> items, int iw) {
        int ax = 0, rows2 = 1;
        for (String a : items) {
            int aw = w(a, 0) + 10;
            if (ax > 0 && ax + aw > iw) {
                ax = 0;
                rows2++;
            }
            ax += aw + 4;
        }
        return rows2 * 15 - 3;
    }

    private int infoRow(GuiGraphics g, String icon, String label, String value, int x, int y, int iw) {
        LaptopScreen.tinted(g, "emb_" + icon, x, y, 10, INK);
        t(g, label, x + 14, y + 1, INK, 1);
        int h = para(g, value, x + 14, y + 10, iw - 14, TXT2, 0, true);
        return 10 + h + 5;
    }

    /** Postuler (ou « Candidature envoyée »), enregistrer, masquer, partager. */
    private void actions(GuiGraphics g, Offre o, boolean saved, boolean applied, int x, int y, int h, boolean small) {
        int bx = x;
        if (applied) {
            String l = small ? "Envoyée" : "Candidature envoyée";
            int bw = w(l, 1) + 22;
            Ui.smoothRound(g, bx, y, bw, h, 5, 0xFFE6F6EC);
            LaptopScreen.tinted(g, "emb_check", bx + 6, y + (h - 9) / 2, 9, 0xFF1E7A45);
            t(g, l, bx + 17, y + (h - 7) / 2, 0xFF1E7A45, 1);
            bx += bw + 4;
        } else {
            boolean spin = isBusy("postuler") && o.id().equals(busyJob);
            String l = spin ? "Envoi…" : "Postuler";
            int bw = w("Postuler", 1) + (small ? 16 : 24) + (spin ? 10 : 0);
            primary(g, bx, y, bw, h, 5, l, spin, () -> apply(o.id()));
            bx += bw + 4;
        }
        int ib = small ? 16 : 20;
        iconBtn(g, saved ? "book_on" : "book", bx, y + (h - ib) / 2, ib, ICON_BG, saved ? ACC : INK, () -> toggleSave(o.id()));
        iconBtn(g, "hide", bx + ib + 3, y + (h - ib) / 2, ib, ICON_BG, INK, () -> hide(o.id(), true));
        iconBtn(g, "share", bx + 2 * (ib + 3), y + (h - ib) / 2, ib, ICON_BG, INK, () -> {
            Minecraft.getInstance().keyboardHandler.setClipboard("Embauche – " + o.titre() + " – " + o.entreprise());
            showFlash("Lien de l’offre copié.", false);
        });
    }

    // ---- mes emplois

    private void renderEmplois(GuiGraphics g, CompoundTag me, int x, int y, int width, int height, long now) {
        List<String> saved = strings(me, "Saved");
        List<CompoundTag> apps = apps(me);
        int[] counts = new int[4];
        counts[0] = saved.size();
        for (CompoundTag a : apps) {
            String t = tabOf(a);
            for (int k = 1; k < 4; k++) if (TABS[k][0].equals(t)) counts[k]++;
        }
        g.fill(x, y, x + width, y + 44, WHITE);
        g.fill(x, y + 44, x + width, y + 45, LINE);
        t(g, "Mes emplois", x + 10, y + 7, INK, 3);
        int tx = x + 10;
        for (int k = 0; k < 4; k++) {
            String key = TABS[k][0];
            boolean on = tab.equals(key);
            String n = String.valueOf(counts[k]);
            int lw = w(TABS[k][1], 1), nw = Math.max(10, w(n, 1) + 6);
            int full = lw + 3 + nw;
            boolean hov = s.over(tx - 1, y + 23, full + 2, 22);
            t(g, TABS[k][1], tx, y + 30, on || hov ? ACC_D : MUTED, 1);
            Ui.smoothRound(g, tx + lw + 3, y + 29, nw, 10, 5, on ? ACC : LINE);
            s.textC(g, n, tx + lw + 3 + nw / 2, y + 30, on ? WHITE : TXT2, 1, false);
            if (on) g.fill(tx - 1, y + 42, tx + full + 1, y + 44, ACC);
            click(tx - 1, y + 23, full + 2, 21, () -> {
                tab = key;
                menu = null;
                stMenu = null;
                rows.reset();
            });
            tx += full + 9;
        }

        int top = y + 45, bottom = y + height - 6, lx = x + 10, lw = width - 20;
        List<Object[]> items = new ArrayList<>();
        if (tab.equals("enregistres")) {
            for (String id : saved) if (job(id) != null) items.add(new Object[] {job(id), null});
        } else {
            for (CompoundTag a : apps) if (tabOf(a).equals(tab) && job(a.getString("Job")) != null) items.add(new Object[] {job(a.getString("Job")), a});
        }
        int rh = 42, content = 7 + items.size() * (rh + 4) + 4;
        int areaH = bottom - top;
        rows.x = lx;
        rows.y = top;
        rows.w = lw;
        rows.h = areaH;
        rows.frame(now, content, areaH);
        if (items.isEmpty()) {
            String[] e = switch (tab) {
                case "enregistres" -> new String[] {"Aucun emploi enregistré", "Touche le signet d’une offre pour la retrouver ici."};
                case "envoyees" -> new String[] {"Aucune candidature envoyée", "Les offres auxquelles tu postules apparaissent ici, avec leur statut."};
                case "entretiens" -> new String[] {"Aucun entretien de prévu pour le moment", "Passe une candidature en « Entretien en cours » pour la retrouver ici."};
                default -> new String[] {"Aucune candidature archivée pour le moment", "Range ici les candidatures que tu ne veux plus voir, avec le menu ⋮."};
            };
            int cy = top + (bottom - top) / 2 - 26;
            LaptopScreen.tinted(g, "emb_jobs", x + width / 2 - 10, cy, 20, 0xFFAAB4C0);
            s.textC(g, e[0], x + width / 2, cy + 26, TXT2, 2, false);
            paraC(g, e[1], x + width / 2, cy + 39, 190, MUTED, 0);
            return;
        }
        int first = s.hits.size();
        s.clipBegin(g, x, top, x + width, bottom);
        int cy = top + 7 - (int) Math.round(rows.shown);
        int anchorX = -1, anchorY = -1;
        CompoundTag anchorApp = null;
        for (Object[] it : items) {
            Offre o = (Offre) it[0];
            CompoundTag a = (CompoundTag) it[1];
            if (cy + rh > top && cy < bottom) {
                Ui.smoothRound(g, lx, cy + 1, lw, rh, 6, 0x14142035);
                Ui.smoothRound(g, lx, cy, lw, rh, 6, WHITE);
                Ui.smoothRound(g, lx + 7, cy + 6, 19, 19, 5, o.tuile());
                s.textC(g, o.entreprise().substring(0, 1), lx + 17, cy + 12, WHITE, 2, false);
                int tx2 = lx + 33, right = a == null ? 82 : 26;
                String title = s.fit(o.titre(), lw - 33 - right, 1);
                int tw = w(title, 1);
                boolean th = s.over(tx2, cy + 5, tw, 10);
                t(g, title, tx2, cy + 6, th ? ACC_D : INK, 1);
                if (th) g.fill(tx2, cy + 14, tx2 + tw, cy + 15, ACC_D);
                click(tx2, cy + 5, tw, 10, () -> {
                    go("offres");
                    select(o.id());
                });
                t(g, s.fit(o.entreprise() + " · " + o.lieu(), lw - 33 - right, 0), tx2, cy + 16, TXT2, 0);
                if (a == null) {
                    t(g, s.fit(o.salaire() + " · " + o.contrat(), lw - 33 - right, 0), tx2, cy + 27, LIGHT, 0);
                    int bx = lx + lw - 7 - 17;
                    iconBtn(g, "book_on", bx, cy + 12, 17, ICON_BG, ACC, () -> toggleSave(o.id()));
                    if (app(me, o.id()) == null) primary(g, bx - 4 - 46, cy + 12, 46, 17, 5, "Postuler", false, () -> {
                        go("offres");
                        select(o.id());
                        apply(o.id());
                    });
                } else {
                    int si = st(a.getString("Statut"));
                    int pw = pill(g, ST[si][1], tx2, cy + 26, ST_COL[si][0], ST_COL[si][1]);
                    t(g, when(a.getLong("Quand")), tx2 + pw + 5, cy + 28, LIGHT, 0);
                    String job = o.id();
                    boolean open = job.equals(menu) || job.equals(stMenu);
                    int bx = lx + lw - 7 - 17;
                    iconBtn(g, "dots", bx, cy + 12, 17, open ? 0xFFDFE5FB : ICON_BG, INK, () -> {
                        menu = job.equals(menu) ? null : job;
                        stMenu = null;
                        pop = null;
                    });
                    if (open) {
                        anchorX = lx + lw - 6;
                        anchorY = cy + 31;
                        anchorApp = a;
                    }
                }
            }
            cy += rh + 4;
        }
        s.clipEnd(g);
        clipHits(first, x, top, x + width, bottom);
        bar(g, rows, x + width - 6, top + 3, areaH - 6, content);

        if (anchorApp == null) {
            if (menu != null || stMenu != null) {
                menu = null;
                stMenu = null;
            }
            return;
        }
        CompoundTag a = anchorApp;
        String job = a.getString("Job");
        g.pose().pushPose();
        g.pose().translate(0, 0, 40);
        click(x, y - 25, width, height + 25, () -> {
            menu = null;
            stMenu = null;
        });
        if (job.equals(menu)) {
            int mw = 128, mh = 5 * 18 + 6;
            int mx = anchorX - mw, my = anchorY + mh > bottom ? anchorY - mh - 22 : anchorY;
            popBox(g, mx, my, mw, mh, now);
            click(mx, my, mw, mh, () -> {});
            boolean arch = a.getBoolean("Archive");
            menuItem(g, "Mettre à jour le statut", mx + 3, my + 3, mw - 6, INK, () -> {
                menu = null;
                stMenu = job;
            });
            menuItem(g, "Consulter et gérer", mx + 3, my + 21, mw - 6, INK, () -> {
                menu = null;
                gerer = job;
            });
            menuItem(g, arch ? "Désarchiver" : "Archiver", mx + 3, my + 39, mw - 6, INK, () -> {
                menu = null;
                EmbaucheClient.send("archiver", job);
            });
            menuItem(g, "Retirer la candidature", mx + 3, my + 57, mw - 6, RED, () -> {
                menu = null;
                EmbaucheClient.send("retirer", job);
            });
            menuItem(g, "Signaler l’offre", mx + 3, my + 75, mw - 6, RED, () -> {
                menu = null;
                EmbaucheClient.send("signaler", job);
            });
        } else {
            int mw = 138, mh = 16 + MINE.length * 18 + 4;
            int mx = anchorX - mw, my = anchorY + mh > bottom ? anchorY - mh - 22 : anchorY;
            popBox(g, mx, my, mw, mh, now);
            click(mx, my, mw, mh, () -> {});
            t(g, "Mettre à jour le statut", mx + 8, my + 6, MUTED, 1);
            String cur = a.getString("Statut");
            for (int k = 0; k < MINE.length; k++) {
                String key = MINE[k];
                int si = st(key);
                int iy = my + 16 + k * 18;
                boolean on = cur.equals(key);
                if (on) Ui.smoothRound(g, mx + 3, iy, mw - 6, 18, 4, ACTIVE);
                else if (s.over(mx + 3, iy, mw - 6, 18)) Ui.smoothRound(g, mx + 3, iy, mw - 6, 18, 4, ICON_BG);
                Ui.smoothRound(g, mx + 9, iy + 7, 4, 4, 2, ST_COL[si][1]);
                t(g, ST[si][1], mx + 17, iy + 6, INK, 0);
                click(mx + 3, iy, mw - 6, 18, () -> setStatus(job, key));
            }
        }
        g.pose().popPose();
    }

    private void renderGerer(GuiGraphics g, CompoundTag me, int x, int y, int width, int height, long now) {
        CompoundTag a = app(me, gerer);
        Offre o = job(gerer);
        if (a == null || o == null) {
            gerer = null;
            return;
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 60);
        g.fill(x, y, x + width, y + height - 7, 0x590F1623);
        Ui.smoothRound(g, x, y + height - 14, width, 14, 7, 0x590F1623);
        click(x, y, width, height, () -> gerer = null);
        int cw = Math.min(220, width - 20);
        int iw = cw - 18;
        String info = "Le statut change quand l’employeur consulte ta candidature, t’envoie un message ou ne la retient pas. Tu peux aussi le mettre à jour toi-même avec le menu ⋮.";
        int ih = para(g, info, 0, 0, iw - 12, TXT2, 0, false) + 10;
        int titleH = para(g, o.titre(), 0, 0, iw - 22, INK, 2, false);
        int ch = 8 + 9 + titleH + 2 + 9 + 6 + 1 + 7 + 4 * 13 + ih + 8 + 18 + 8;
        int cx = x + (width - cw) / 2, cy = y + Math.max(4, (height - ch) / 2);
        Ui.smoothRound(g, cx - 1, cy + 3, cw + 2, ch + 2, 9, 0x40000000);
        Ui.smoothRound(g, cx, cy, cw, ch, 8, WHITE);
        click(cx, cy, cw, ch, () -> {});
        int ty = cy + 8, tx = cx + 9;
        t(g, "MA CANDIDATURE", tx, ty, ACC, 1);
        ty += 9;
        ty += para(g, o.titre(), tx, ty, iw - 22, INK, 2, true) + 2;
        t(g, s.fit(o.entreprise() + " · " + o.lieu(), iw, 0), tx, ty, TXT2, 0);
        iconBtn(g, "x", cx + cw - 22, cy + 6, 16, 0, INK, () -> gerer = null);
        ty += 9 + 6;
        g.fill(cx, ty, cx + cw, ty + 1, 0xFFEEF1F5);
        ty += 7;
        CompoundTag cv = me.getCompound("Cv");
        int si = st(a.getString("Statut"));
        String[][] kv = {{"Envoyée", when(a.getLong("Quand"))}, {"Statut", null},
                {"CV envoyé", cv.getString("Poste").isEmpty() ? "Aucun" : cv.getString("Poste")}, {"Rémunération", o.salaire()}};
        for (String[] r : kv) {
            t(g, r[0], tx, ty + 2, MUTED, 0);
            if (r[1] == null) {
                int pw = w(ST[si][1], 1) + 10;
                pill(g, ST[si][1], tx + iw - pw, ty, ST_COL[si][0], ST_COL[si][1]);
            } else {
                String v = s.fit(r[1], iw - 70, 1);
                t(g, v, tx + iw - w(v, 1), ty + 2, INK, 1);
            }
            ty += 13;
        }
        Ui.smoothRound(g, tx, ty, iw, ih, 5, BG);
        para(g, info, tx + 6, ty + 5, iw - 12, TXT2, 0, true);
        ty += ih + 8;
        String job = gerer;
        boolean arch = a.getBoolean("Archive");
        int b1 = w("Voir l’offre", 1) + 14, b2 = w(arch ? "Désarchiver" : "Archiver", 1) + 14, b3 = iw - b1 - b2 - 8;
        outlineBtn(g, tx, ty, b1, 18, "Voir l’offre", ACC, ACC, () -> {
            gerer = null;
            go("offres");
            select(job);
        });
        outlineBtn(g, tx + b1 + 4, ty, b2, 18, arch ? "Désarchiver" : "Archiver", 0xFFCFD6DE, INK, () -> {
            gerer = null;
            EmbaucheClient.send("archiver", job);
        });
        outlineBtn(g, tx + b1 + b2 + 8, ty, b3, 18, s.fit("Retirer la candidature", b3 - 8, 1), 0xFFF1C4C0, RED, () -> {
            gerer = null;
            EmbaucheClient.send("retirer", job);
        });
        g.pose().popPose();
    }

    // ---- profil et CV

    private void renderProfil(GuiGraphics g, CompoundTag me, int x, int y, int width, int height, long now) {
        t(g, "Mon profil et mon CV", x + 10, y + 8, INK, 3);
        int top = y + 24, bottom = y + height - 7, lx = x + 10, lw = width - 20;
        if (!me.contains("Cv")) {
            dashed(g, lx, top, lw, bottom - top);
            int cy = top + (bottom - top) / 2 - 42;
            LaptopScreen.tinted(g, "emb_file", x + width / 2 - 12, cy, 24, ACC);
            s.textC(g, "Tu n’as pas encore de CV", x + width / 2, cy + 30, INK, 2, false);
            int ph = paraC(g, "Il est envoyé avec chaque candidature. Ton CV reste sur ton compte, quel que soit l’ordinateur.", x + width / 2, cy + 43, 180, MUTED, 0);
            int bw = w("Créer mon CV", 1) + 24;
            primary(g, x + (width - bw) / 2, cy + 49 + ph, bw, 20, 10, "Créer mon CV", false, this::editCv);
            profil.x = profil.w = 0;
            return;
        }
        CompoundTag cv = me.getCompound("Cv");
        int iw = lw - 20;
        String about = cv.getString("Apropos");
        List<String> comps = strings(cv, "Comp");
        ListTag ex = cv.getList("Exp", Tag.TAG_COMPOUND);
        int half = (iw - 11) / 2;
        int content = profil.content;
        profil.x = lx;
        profil.y = top;
        profil.w = lw;
        profil.h = bottom - top;
        profil.frame(now, content + 4, bottom - top);
        int startY = top - (int) Math.round(profil.shown);
        int first = s.hits.size();
        s.clipBegin(g, x, top, x + width, bottom);
        int cy = top - (int) Math.round(profil.shown);
        Ui.smoothRound(g, lx, cy + 1, lw, content, 7, 0x14142035);
        Ui.smoothRound(g, lx, cy, lw, content, 7, WHITE);
        int cx = lx + 10;
        cy += 9;
        Ui.smoothRound(g, cx, cy, 26, 26, 13, ACC);
        String ini = (me.getString("Prenom").isEmpty() ? "" : me.getString("Prenom").substring(0, 1))
                + (me.getString("Nom").isEmpty() ? "" : me.getString("Nom").substring(0, 1));
        s.textC(g, ini.toUpperCase(Locale.ROOT), cx + 13, cy + 9, WHITE, 2, false);
        int bw = w("Modifier", 1) + 20;
        t(g, s.fit(me.getString("Prenom") + " " + me.getString("Nom"), iw - 40 - bw, 2), cx + 33, cy, INK, 2);
        t(g, s.fit(cv.getString("Poste"), iw - 40 - bw, 1), cx + 33, cy + 10, ACC, 1);
        String contact = me.getString("Mail") + (cv.getString("Tel").isEmpty() ? "" : " · " + cv.getString("Tel"));
        t(g, s.fit(contact, iw - 40 - bw, 0), cx + 33, cy + 19, MUTED, 0);
        outlineBtn(g, lx + lw - 10 - bw, cy + 4, bw, 18, "Modifier", ACC, ACC, this::editCv);
        cy += 26 + 7;
        if (!about.isEmpty()) {
            section(g, "À PROPOS", cx, cy);
            cy += 10;
            cy += para(g, about, cx, cy, iw, TXT2, 0, true) + 7;
        }
        if (!ex.isEmpty()) {
            section(g, "EXPÉRIENCES", cx, cy);
            cy += 10;
            for (int k = 0; k < ex.size(); k++) {
                CompoundTag e = ex.getCompound(k);
                Ui.smoothRound(g, cx, cy + 3, 4, 4, 2, ACC);
                String d = e.getString("Duree");
                int dw = w(d, 0);
                String left = e.getString("Poste");
                String emp = e.getString("Employeur");
                String l2 = s.fit(left, iw - 14 - dw - 10, 1);
                t(g, l2, cx + 8, cy + 1, INK, 1);
                if (!emp.isEmpty()) t(g, s.fit(" · " + emp, Math.max(0, iw - 14 - dw - 10 - w(l2, 1)), 0), cx + 8 + w(l2, 1), cy + 1, MUTED, 0);
                t(g, d, cx + iw - dw, cy + 1, MUTED, 0);
                g.fill(cx, cy + 11, cx + iw, cy + 12, 0xFFEEF1F5);
                cy += 13;
            }
            cy += 7;
        }
        if (!comps.isEmpty()) {
            section(g, "COMPÉTENCES", cx, cy);
            cy += 10;
            int ax = cx, ay = cy;
            for (String c : comps) {
                int aw = w(c, 0) + 10;
                if (ax > cx && ax + aw > cx + iw) {
                    ax = cx;
                    ay += 15;
                }
                Ui.smoothRound(g, ax, ay, aw, 12, 6, ACTIVE);
                t(g, c, ax + 5, ay + 3, ACC_D, 0);
                ax += aw + 4;
            }
            cy += chipsHeight(comps, iw) + 7;
        }
        List<String> pl = new ArrayList<>();
        for (int k = 0; k < 3; k++) if (cv.getCompound("Permis").getBoolean(PERMIS[k][0])) pl.add(PERMIS[k][1]);
        section(g, "PERMIS", cx, cy);
        t(g, s.fit(pl.isEmpty() ? "Aucun" : String.join(", ", pl), half, 0), cx, cy + 10, TXT2, 0);
        section(g, "DISPONIBILITÉ", cx + half + 11, cy);
        String dl = "Tout de suite";
        for (String[] d : DISPOS) if (d[0].equals(cv.getString("Dispo"))) dl = d[1];
        t(g, dl, cx + half + 11, cy + 10, TXT2, 0);
        profil.content = cy + 19 + 9 - startY;
        s.clipEnd(g);
        clipHits(first, x, top, x + width, bottom);
        bar(g, profil, x + width - 6, top + 3, bottom - top - 6, content + 4);
    }

    private void section(GuiGraphics g, String title, int x, int y) {
        t(g, title, x, y, ACC, 1);
    }

    private static void dashed(GuiGraphics g, int x, int y, int w, int h) {
        Ui.smoothRound(g, x, y, w, h, 7, WHITE);
        int c = 0xFFCDD5EA;
        for (int k = x + 6; k < x + w - 6; k += 6) {
            g.fill(k, y, k + 3, y + 1, c);
            g.fill(k, y + h - 1, k + 3, y + h, c);
        }
        for (int k = y + 6; k < y + h - 6; k += 6) {
            g.fill(x, k, x + 1, k + 3, c);
            g.fill(x + w - 1, k, x + w, k + 3, c);
        }
    }

    private void renderCvEdit(GuiGraphics g, CompoundTag me, int x, int y, int width, int height, long now) {
        if (me == null) return;
        boolean first = !me.contains("Cv");
        float slide = LaptopScreen.ease((now - pageAt) / 260F);
        int ox = Math.round((1F - slide) * 10F);
        // barre du haut
        g.pose().pushPose();
        g.pose().translate(0, 0, 30);
        g.fill(x, y, x + width, y + 25, WHITE);
        g.fill(x, y + 24, x + width, y + 25, LINE);
        iconBtn(g, "back", x + 5, y + 3, 19, 0, INK, () -> {
            err = "";
            go(back);
        });
        t(g, first ? "Créer mon CV" : "Modifier mon CV", x + 29, y + 9, INK, 2);
        boolean busy = isBusy("cv");
        int bw = w("Enregistrer", 1) + 22;
        primary(g, x + width - 7 - bw, y + 4, bw, 17, 8, "Enregistrer", busy, this::saveCv);
        g.pose().popPose();

        int top = y + 25, bottom = y + height - 7, lx = x + 10 + ox, lw = width - 22;
        int sh = Math.round(shake(now));
        int content = cvScroll.content;
        cvScroll.x = x;
        cvScroll.y = top;
        cvScroll.w = width;
        cvScroll.h = bottom - top;
        cvScroll.frame(now, content, bottom - top);
        int firstHit = s.hits.size();
        s.clipBegin(g, x, top, x + width, bottom);
        int cy = top + 8 - (int) Math.round(cvScroll.shown);
        int startY = cy - 8;
        lx += sh;
        cy += errorBox(g, lx, cy, lw, true);
        int half = (lw - 5) / 2;
        labelled(g, "Poste recherché", poste, lx, cy, half);
        labelled(g, "Téléphone (facultatif)", tel, lx + half + 5, cy, lw - half - 5);
        cy += 27 + 5;
        t(g, "À propos de toi", lx, cy, MUTED, 1);
        s.field(g, apropos, lx, cy + 9, lw, 33, false, false);
        cy += 9 + 34 + 7;
        t(g, "Expériences", lx, cy, MUTED, 1);
        cy += 9;
        int fw = lw - 22;
        int w1 = fw * 12 / 34, w2 = fw * 12 / 34, w3 = fw - w1 - w2 - 6;
        for (int k = 0; k < exp.size(); k++) {
            Field[] row = exp.get(k);
            s.field(g, row[0], lx, cy, w1, 18, false, false);
            s.field(g, row[1], lx + w1 + 3, cy, w2, 18, false, false);
            s.field(g, row[2], lx + w1 + w2 + 6, cy, w3, 18, false, false);
            int idx = k;
            iconBtn(g, "x", lx + lw - 18, cy, 18, LINE, INK, () -> {
                if (idx < exp.size()) exp.remove(idx);
            });
            cy += 21;
        }
        if (exp.size() < 6) link(g, "+ Ajouter une expérience", lx, cy + 2, ACC, () -> {
            if (exp.size() < 6) exp.add(newExp());
        });
        cy += 14;
        t(g, "Compétences", lx, cy, MUTED, 1);
        cy += 9;
        int aw = w("Ajouter", 1) + 16;
        s.field(g, compIn, lx, cy, lw - aw - 4, 17, false, false);
        boolean hov = s.over(lx + lw - aw, cy, aw, 17);
        Ui.smoothRound(g, lx + lw - aw, cy, aw, 17, 5, hov ? 0xFFD3DAE2 : LINE);
        s.textC(g, "Ajouter", lx + lw - aw / 2, cy + 5, INK, 1, false);
        click(lx + lw - aw, cy, aw, 17, this::addComp);
        cy += 19;
        if (!comp.isEmpty()) {
            int ax = lx, ay = cy;
            for (String c : new ArrayList<>(comp)) {
                int cw = w(c, 0) + 20;
                if (ax > lx && ax + cw > lx + lw) {
                    ax = lx;
                    ay += 15;
                }
                boolean h = s.over(ax, ay, cw, 12);
                Ui.smoothRound(g, ax, ay, cw, 12, 6, h ? 0xFFDFE5FB : ACTIVE);
                t(g, c, ax + 5, ay + 3, ACC_D, 0);
                LaptopScreen.tinted(g, "emb_x", ax + cw - 11, ay + 3, 6, ACC_D);
                click(ax, ay, cw, 12, () -> comp.remove(c));
                ax += cw + 4;
            }
            cy += chipsHeight(comp, lw) + 5;
        }
        cy += 7;
        t(g, "Permis", lx, cy, MUTED, 1);
        int dxp = lx;
        for (int k = 0; k < 3; k++) dxp += w(PERMIS[k][1], 1) + 16 + 3;
        int dispoX = Math.max(dxp + 8, lx + lw / 2);
        t(g, "Disponibilité", dispoX, cy, MUTED, 1);
        cy += 9;
        int px = lx;
        for (int k = 0; k < 3; k++) {
            int pw = w(PERMIS[k][1], 1) + 16;
            boolean on = permis[k];
            Ui.smoothRound(g, px, cy, pw, 17, 8, on ? ACC : s.over(px, cy, pw, 17) ? 0xFF9FB0E8 : 0xFFCFD6DE);
            Ui.smoothRound(g, px + 1, cy + 1, pw - 2, 15, 7, on ? ACC : WHITE);
            s.textC(g, PERMIS[k][1], px + pw / 2, cy + 5, on ? WHITE : INK, 1, false);
            int idx = k;
            click(px, cy, pw, 17, () -> permis[idx] = !permis[idx]);
            px += pw + 3;
        }
        int segW = 4;
        for (String[] d : DISPOS) segW += w(d[1], 0) + 12 + 2;
        int sx = dispoX;
        Ui.smoothRound(g, sx, cy, segW, 17, 5, LINE);
        int ox2 = sx + 2;
        for (String[] d : DISPOS) {
            int ow = w(d[1], 0) + 12;
            boolean on = dispo.equals(d[0]);
            if (on) Ui.smoothRound(g, ox2, cy + 2, ow, 13, 4, WHITE);
            t(g, d[1], ox2 + 6, cy + 5, INK, 0);
            click(ox2, cy + 2, ow, 13, () -> dispo = d[0]);
            ox2 += ow + 2;
        }
        cvScroll.content = cy + 17 + 10 - startY;
        s.clipEnd(g);
        clipHits(firstHit, x, top, x + width, bottom);
        bar(g, cvScroll, x + width - 6, top + 3, bottom - top - 6, content);
    }
}
