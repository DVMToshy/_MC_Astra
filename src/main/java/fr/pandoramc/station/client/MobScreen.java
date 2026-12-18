package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import fr.pandoramc.mob.Comportement;
import fr.pandoramc.mob.MobNetwork;
import fr.pandoramc.mob.Mobs;
import fr.pandoramc.mob.Zones;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Mob : la liste des monstres du mod et, pour chacun, un aperçu animé (animations et
 * couleurs) et ses réglages : vie, armure, dégâts, vitesses, détection… « Actualiser » les applique à tout
 * le serveur, y compris aux monstres déjà présents. « Faire apparaître » en pose un devant soi.
 */
public class MobScreen extends Screen {
    private static final int HEAD = 34;
    private static final int LEFT = 104;
    private static final int TOAST_MS = 2600;
    private static final int PREVIEW_W = 138, PREVIEW_H = 116;

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private interface Step {
        void apply(int delta);
    }

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    /** Réglages en cours de modification : monstre → réglage → valeur. */
    private final Map<String, Map<String, Integer>> edit = new LinkedHashMap<>();
    private int sel = 0;
    private boolean dirty = false;
    private int scroll = 0, contentH = 0;
    /** Aperçu : animation jouée, depuis quand, couleur montrée et angle. */
    private String anim = "idle";
    private long animAt = Util.getMillis();
    private int look = 0;
    private float yaw = 35F;
    private boolean turning = false;
    private int pvX, pvY, pvW, pvH;
    private LivingEntity figure = null;
    private String figureOf = "";
    private long toastAt = -TOAST_MS;
    private String toastText = "";

    /** Zones anti-spawn : catégorie ouverte (index dans {@link #cats}, -1 = un monstre est ouvert). */
    private static final class Cat {
        int id;
        String name;
        int color;
        boolean hostiles, passives;
        Set<String> blocked;
        int rate;

        Cat(Zones.Category c) {
            id = c.id();
            name = c.name();
            color = c.color();
            hostiles = c.hostiles();
            passives = c.passives();
            blocked = new LinkedHashSet<>(c.blocked());
            rate = c.rate();
        }

        Zones.Category freeze() {
            return new Zones.Category(id, name, color, hostiles, passives, Set.copyOf(blocked), rate);
        }
    }

    private final List<Cat> cats = new ArrayList<>();
    private int cat = -1;
    private final ModernField nameField = new ModernField(32, "Nom de la catégorie", c -> true);
    private boolean namePending = false;
    private long deleteAskedAt = -10_000;

    public MobScreen(Screen parent) {
        super(Component.literal("Mob"));
        this.parent = parent;
        reload();
        Mobs.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) reload();
        };
        reloadCats();
        Zones.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !namePending) reloadCats();
        };
        nameField.onChange = v -> {
            if (cat >= 0 && cat < cats.size()) {
                cats.get(cat).name = v.isBlank() ? "Zone" : v.trim();
                namePending = true;
            }
        };
        nameField.onEnter = () -> {
            nameField.focused = false;
            pushCats();
        };
    }

    private void reloadCats() {
        cats.clear();
        for (Zones.Category c : Zones.categories()) cats.add(new Cat(c));
        if (cat >= cats.size()) cat = cats.size() - 1;
        if (cat >= 0 && !nameField.focused) nameField.setValue(cats.get(cat).name);
    }

    /** Envoie les catégories au serveur (qui les garde et les renvoie à tout le monde). */
    private void pushCats() {
        List<Zones.Category> list = new ArrayList<>();
        for (Cat c : cats) list.add(c.freeze());
        PacketDistributor.sendToServer(new MobNetwork.ZoneActionPayload("categories", Zones.categoriesJson(list)));
        namePending = false;
    }

    private void openCat(int i) {
        if (namePending) pushCats();
        cat = i;
        scroll = 0;
        nameField.focused = false;
        nameField.setValue(cats.get(i).name);
    }

    private void reload() {
        edit.clear();
        for (Mobs.Def d : Mobs.DEFS) {
            Map<String, Integer> m = new LinkedHashMap<>();
            for (Mobs.Stat s : d.all()) m.put(s.key(), Mobs.get(d.id(), s.key()));
            m.put(Mobs.VARIANTS, Mobs.get(d.id(), Mobs.VARIANTS));
            edit.put(d.id(), m);
        }
    }

    private Mobs.Def def() {
        return Mobs.DEFS.get(Math.max(0, Math.min(Mobs.DEFS.size() - 1, sel)));
    }

    private int value(Mobs.Def d, String key) {
        Integer v = edit.get(d.id()).get(key);
        return v == null ? d.base(key) : v;
    }

    private void set(Mobs.Def d, String key, int value) {
        edit.get(d.id()).put(key, d.clamp(key, value));
        dirty = true;
    }

    private void actualiser() {
        PacketDistributor.sendToServer(new MobNetwork.SavePayload(Mobs.toJson(edit)));
        dirty = false;
        toast("Monstres actualisés pour tout le serveur");
    }

    private void spawn() {
        PacketDistributor.sendToServer(new MobNetwork.SpawnPayload(def().id(), look));
        toast(def().name() + " apparu devant toi");
    }

    // ---- géométrie ----

    private int W() {
        return Math.min(width - 16, 440);
    }

    private int H() {
        return Math.min(height - 16, 280);
    }

    private int x0() {
        return (width - W()) / 2;
    }

    private int y0() {
        return (height - H()) / 2;
    }

    private int bodyTop() {
        return y0() + HEAD + 1;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (namePending) pushCats();
        Zones.listener = () -> {};
        Mobs.listener = () -> {};
        minecraft.setScreen(parent);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        hits.clear();
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE0141619);
        renderHeader(g, mx, my);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LEFT - 1, bodyTop(), x0 + LEFT, y0 + H - 4, 0x14FFFFFF);
        renderList(g, mx, my);
        renderEditor(g, mx, my);
        renderToast(g);
    }

    private void renderHeader(GuiGraphics g, int mx, int my) {
        int x0 = x0(), y0 = y0(), W = W();
        boolean back = SystemsScreen.in(mx, my, x0 + 8, y0 + 8, 18, 18);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, back ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hits.add(new Hit(x0 + 8, y0 + 8, 18, 18, this::onClose));
        g.drawString(font, Ui.modern("Systèmes"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Mob"), x0 + 33, y0 + 17, Ui.TEXT, false);

        int by = y0 + 9;
        Component act = Ui.modernBold(dirty ? "Actualiser •" : "Actualiser");
        int bw = font.width(act) + 20, bx = x0 + W - bw - 10;
        pill(g, act, bx, by, bw, 16, SystemsScreen.in(mx, my, bx, by, bw, 16) ? 0xFF3DBA6F : 0xFF30A55E, 0xFFFFFFFF);
        hits.add(new Hit(bx, by, bw, 16, this::actualiser));

        if (cat >= 0 || cat == -2) return;
        Component add = Ui.modernBold("Faire apparaître");
        int aw = font.width(add) + 20, ax = bx - aw - 6;
        pill(g, add, ax, by, aw, 16, SystemsScreen.in(mx, my, ax, by, aw, 16) ? 0x38FFFFFF : 0x22FFFFFF, Ui.TEXT);
        hits.add(new Hit(ax, by, aw, 16, this::spawn));
    }

    private void renderList(GuiGraphics g, int mx, int my) {
        int x = x0() + 6, y = bodyTop() + 8, w = LEFT - 12;
        g.drawString(font, Ui.modernBold("MONSTRES"), x + 4, y, 0xFF8A8E95, false);
        y += 12;
        for (int i = 0; i < Mobs.DEFS.size(); i++) {
            Mobs.Def d = Mobs.DEFS.get(i);
            boolean on = cat < 0 && i == sel, hover = SystemsScreen.in(mx, my, x, y, w, 16);
            if (on || hover) Ui.smoothRound(g, x, y, w, 16, 5, on ? 0x2AFFFFFF : 0x12FFFFFF);
            Ui.smoothRound(g, x + 6, y + 6, 4, 4, 2, 0xFF000000 | d.color());
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, d.name(), w - 20)), x + 14, ty(y, 16), Ui.TEXT, false);
            int idx = i;
            hits.add(new Hit(x, y, w, 16, () -> {
                if (namePending) pushCats();
                cat = -1;
                nameField.focused = false;
                sel = idx;
                scroll = 0;
                look = 0;
                anim = "idle";
                animAt = Util.getMillis();
            }));
            y += 17;
        }

        // Zones anti-spawn : une ligne par catégorie.
        y += 8;
        g.drawString(font, Ui.modernBold("ZONES"), x + 4, y, 0xFF8A8E95, false);
        y += 12;
        {
            boolean on = cat == -2, hover = SystemsScreen.in(mx, my, x, y, w, 16);
            if (on || hover) Ui.smoothRound(g, x, y, w, 16, 5, on ? 0x2AFFFFFF : 0x12FFFFFF);
            boolean any = Zones.vanillaMonsters() || Zones.vanillaOthers();
            Ui.smoothRound(g, x + 5, y + 5, 6, 6, 3, any ? 0xFFD0464B : 0x40FFFFFF);
            g.drawString(font, Ui.modern("Partout"), x + 14, ty(y, 16), Ui.TEXT, false);
            hits.add(new Hit(x, y, w, 16, () -> {
                if (namePending) pushCats();
                cat = -2;
                scroll = 0;
                nameField.focused = false;
            }));
            y += 17;
        }
        for (int i = 0; i < cats.size(); i++) {
            Cat c = cats.get(i);
            boolean on = i == cat, hover = SystemsScreen.in(mx, my, x, y, w, 16);
            if (on || hover) Ui.smoothRound(g, x, y, w, 16, 5, on ? 0x2AFFFFFF : 0x12FFFFFF);
            Ui.smoothRound(g, x + 5, y + 5, 6, 6, 2, 0xFF000000 | c.color);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, c.name, w - 20)), x + 14, ty(y, 16), Ui.TEXT, false);
            int idx = i;
            hits.add(new Hit(x, y, w, 16, () -> openCat(idx)));
            y += 17;
        }
        boolean hover = SystemsScreen.in(mx, my, x, y, w, 16);
        if (hover) Ui.smoothRound(g, x, y, w, 16, 5, 0x12FFFFFF);
        g.drawString(font, Ui.modern("+ Nouvelle catégorie"), x + 4, ty(y, 16), 0xFF9FE3BF, false);
        hits.add(new Hit(x, y, w, 16, this::newCat));
    }

    private void newCat() {
        if (cats.size() >= 24) {
            toast("24 catégories au maximum");
            return;
        }
        Cat c = new Cat(new Zones.Category(0, "Zone " + (cats.size() + 1), Zones.COLORS[cats.size() % Zones.COLORS.length], false, true, Zones.defaultBlocked(), 100));
        cats.add(c);
        openCat(cats.size() - 1);
        nameField.focused = true;
        pushCats();
        toast("Catégorie créée : monstres bloqués, animaux autorisés");
    }

    private void renderEditor(GuiGraphics g, int mx, int my) {
        if (cat >= 0 && cat < cats.size()) {
            renderCategory(g, mx, my, cats.get(cat));
            return;
        }
        if (cat == -2) {
            renderEverywhere(g, mx, my);
            return;
        }
        Mobs.Def d = def();
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        int top = bodyTop() + 1, bottom = y0() + H() - 4;
        boolean inView = my >= top && my < bottom;
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        g.enableScissor(x0() + LEFT, top, x0() + W(), bottom);
        int y = top + 6 - scroll;

        // Aperçu animé (on le tourne en le faisant glisser).
        Ui.smoothRound(g, ex, y, PREVIEW_W, PREVIEW_H, 8, 0x12FFFFFF);
        pvX = ex;
        pvY = Math.max(y, top);
        pvW = PREVIEW_W;
        pvH = Math.max(0, Math.min(y + PREVIEW_H, bottom) - pvY);
        drawFigure(g, d, ex, y);

        // Nom, animations, couleurs.
        int ix = ex + PREVIEW_W + 8, iw = ew - PREVIEW_W - 8;
        g.drawString(font, Ui.modernBig(d.name()), ix, y + 1, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, d.desc(), iw)), ix, y + 13, 0xFF9DA1A8, false);
        label(g, "Animation de l'aperçu", ix, y + 28);
        int cx = ix, cy = y + 38;
        for (Mobs.Anim a : d.anims()) {
            Component text = Ui.modern(a.label());
            int cw = font.width(text) + 12;
            if (cx + cw > ix + iw) {
                cx = ix;
                cy += 17;
            }
            boolean on = a.id().equals(anim), hover = SystemsScreen.in(hx, hy, cx, cy, cw, 14);
            pill(g, text, cx, cy, cw, 14, on ? 0xFFE6E6E6 : hover ? 0x30FFFFFF : 0x1CFFFFFF, on ? 0xFF111111 : Ui.TEXT);
            hits.add(new Hit(cx, cy, cw, 14, () -> {
                anim = a.id();
                animAt = Util.getMillis();
            }));
            cx += cw + 3;
        }
        // Les animations tiennent sur 2 lignes ; s'il en faut plus, les couleurs descendent d'autant.
        int colY = Math.max(y + 74, cy + 19);
        label(g, "Couleurs qui apparaissent", ix, colY);
        int mask = value(d, Mobs.VARIANTS);
        int half = (iw - 3) / 2;
        for (int i = 0; i < d.variants().size(); i++) {
            Mobs.Variant v = d.variants().get(i);
            int vx = ix + (i % 2) * (half + 3), vy = colY + 10 + (i / 2) * 17;
            boolean enabled = (mask & (1 << i)) != 0;
            boolean hover = SystemsScreen.in(hx, hy, vx, vy, half, 14);
            Ui.smoothRound(g, vx, vy, half, 14, 6, i == look ? 0x38FFFFFF : hover ? 0x26FFFFFF : 0x16FFFFFF);
            Ui.smoothRound(g, vx + 5, vy + 4, 6, 6, 3, 0xFF000000 | v.color());
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, v.name(), half - 36)), vx + 15, ty(vy, 14),
                    enabled ? Ui.TEXT : 0xFF8E9298, false);
            // Petit interrupteur : cette couleur peut apparaître ou non.
            int sx = vx + half - 19;
            Ui.smoothRound(g, sx, vy + 3, 14, 8, 4, enabled ? 0xFF30A55E : 0x30FFFFFF);
            Ui.smoothRound(g, enabled ? sx + 7 : sx + 1, vy + 4, 6, 6, 3, 0xFFFFFFFF);
            int idx = i;
            hits.add(new Hit(vx, vy, half - 22, 14, () -> look = idx));
            hits.add(new Hit(sx - 3, vy, 22, 14, () -> {
                int next = mask ^ (1 << idx);
                if (next == 0) {
                    toast("Il faut garder au moins une couleur");
                } else {
                    set(d, Mobs.VARIANTS, next);
                    look = idx;
                }
            }));
        }
        y = Math.max(y + PREVIEW_H, colY + 10 + ((d.variants().size() + 1) / 2) * 17) + 10;

        // Réglages.
        g.drawString(font, Ui.modernBold("Réglages"), ex, y, Ui.TEXT, false);
        Component hint = Ui.modern("Maj + clic : par 10");
        g.drawString(font, hint, ex + ew - font.width(hint), y, 0xFF8A8E95, false);
        y += 14;
        int q = (ew - 8) / 3;
        for (int i = 0; i < d.stats().size(); i++) {
            Mobs.Stat s = d.stats().get(i);
            int sx = ex + (i % 3) * (q + 4), sy = y + (i / 3) * 32;
            stepper(g, s.label(), show(s, value(d, s.key())), sx, sy, q, hx, hy, delta -> set(d, s.key(), value(d, s.key()) + delta));
        }
        y += ((d.stats().size() + 2) / 3) * 32 + 2;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "2 PV = 1 cœur. Un joueur qui sprinte court à 5,6 blocs/s.", ew)),
                ex, y, 0xFF8A8E95, false);
        y += 18;

        y = renderBehaviour(g, d, ex, y, ew, hx, hy);

        // Retour aux valeurs de base.
        Component reset = Ui.modernBold("Valeurs de base");
        int rw = font.width(reset) + 20;
        boolean rh = SystemsScreen.in(hx, hy, ex, y, rw, 16);
        pill(g, reset, ex, y, rw, 16, rh ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
        hits.add(new Hit(ex, y, rw, 16, () -> {
            for (Mobs.Stat s : d.all()) set(d, s.key(), s.def());
            set(d, Mobs.VARIANTS, d.base(Mobs.VARIANTS));
        }));
        y += 24;
        contentH = y + scroll - top;
        g.disableScissor();
    }

    /** Comportement tout prêt (fuyant, curieux…), sens (sourd, aveugle) et ses réglages. */
    private int renderBehaviour(GuiGraphics g, Mobs.Def d, int ex, int y, int ew, int hx, int hy) {
        if (d.ai().isEmpty()) return y;
        int top = bodyTop() + 1, bottom = y0() + H() - 4;
        g.drawString(font, Ui.modernBold("Comportement"), ex, y, Ui.TEXT, false);
        y += 13;
        Comportement current = Comportement.of(value(d, Comportement.KEY));
        int cx = ex;
        for (Comportement c : Comportement.values()) {
            Component text = Ui.modern(c.label);
            int cw = font.width(text) + 14;
            if (cx + cw > ex + ew) {
                cx = ex;
                y += 18;
            }
            boolean on = c == current, hover = SystemsScreen.in(hx, hy, cx, y, cw, 15);
            int accent = c.fights() ? (c == Comportement.NEUTRE ? 0xFFE6E6E6 : 0xFFE0787C) : 0xFF9FE3BF;
            pill(g, text, cx, y, cw, 15, on ? accent : hover ? 0x30FFFFFF : 0x1CFFFFFF, on ? 0xFF111111 : Ui.TEXT);
            vis(top, bottom, new Hit(cx, y, cw, 15, () -> set(d, Comportement.KEY, c.ordinal())));
            cx += cw + 3;
        }
        y += 19;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, current.desc + ".", ew)), ex, y, 0xFF9DA1A8, false);
        y += 13;

        // Les sens : deux interrupteurs.
        int half = (ew - 4) / 2;
        String[][] senses = {{Comportement.DEAF, "Sourd", "N'entend pas les pas"}, {Comportement.BLIND, "Aveugle", "Ne voit rien"}};
        for (int i = 0; i < 2; i++) {
            String key = senses[i][0];
            boolean on = value(d, key) != 0;
            int sx = ex + i * (half + 4);
            boolean hover = SystemsScreen.in(hx, hy, sx, y, half, 16);
            Ui.smoothRound(g, sx, y, half, 16, 6, hover ? 0x26FFFFFF : 0x16FFFFFF);
            g.drawString(font, Ui.modernBold(senses[i][1]), sx + 6, ty(y, 16), on ? Ui.TEXT : 0xFFB4B8BE, false);
            int lw = font.width(Ui.modernBold(senses[i][1])) + 12;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, senses[i][2], half - lw - 28)), sx + lw, ty(y, 16), 0xFF8A8E95, false);
            int tx = sx + half - 20;
            Ui.smoothRound(g, tx, y + 4, 14, 8, 4, on ? 0xFFD08A3A : 0x30FFFFFF);
            Ui.smoothRound(g, on ? tx + 7 : tx + 1, y + 5, 6, 6, 3, 0xFFFFFFFF);
            vis(top, bottom, new Hit(sx, y, half, 16, () -> set(d, key, on ? 0 : 1)));
        }
        y += 20;
        boolean deaf = value(d, Comportement.DEAF) != 0, blind = value(d, Comportement.BLIND) != 0;
        String senseHint = deaf && blind ? "Sourd et aveugle : il ne sent un joueur que s'il le touche presque ou le frappe."
                : blind ? "Aveugle : il se repère au bruit. Un joueur accroupi passe presque inaperçu."
                : deaf ? "Sourd : il ne réagit qu'à ce qu'il voit (et au toucher)."
                : "Il voit et entend. Accroupi, on fait moins de bruit ; en sprint, beaucoup plus.";
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, senseHint, ew)), ex, y, 0xFF8A8E95, false);
        y += 14;

        // Réglages utiles pour ce comportement.
        List<Mobs.Stat> shown = new ArrayList<>();
        for (Comportement.Setting a : d.ai()) {
            if (!a.shownFor(current)) continue;
            if (a.stat().key().equals("vue") && blind) continue;
            if (a.stat().key().equals("ouie") && deaf) continue;
            shown.add(a.stat());
        }
        int q = (ew - 8) / 3;
        for (int i = 0; i < shown.size(); i++) {
            Mobs.Stat s = shown.get(i);
            int sx = ex + (i % 3) * (q + 4), sy = y + (i / 3) * 32;
            stepper(g, s.label(), show(s, value(d, s.key())), sx, sy, q, hx, hy, delta -> set(d, s.key(), value(d, s.key()) + delta));
        }
        y += ((shown.size() + 2) / 3) * 32 + 2;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, hint(current), ew)), ex, y, 0xFF8A8E95, false);
        return y + 18;
    }

    private static String hint(Comportement c) {
        return switch (c) {
            case FUYANT -> "Il fuit dès qu'un joueur le regarde ou s'approche à la distance de fuite.";
            case CURIEUX -> "Il suit les joueurs de loin et détale s'ils s'approchent à la distance de fuite.";
            case NEUTRE -> "Il ignore les joueurs, mais riposte si on le frappe.";
            case AGRESSIF -> "Il attaque ce qu'il voit ou entend, puis cherche encore un moment.";
            case TRES_AGRESSIF -> "Une fois lancé, il ne lâche qu'à la distance d'abandon.";
        };
    }

    /** Une catégorie de zones : nom, couleur, monstres bloqués, zones posées. */
    private void renderCategory(GuiGraphics g, int mx, int my, Cat c) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        int top = bodyTop() + 1, bottom = y0() + H() - 4;
        boolean inView = my >= top && my < bottom;
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        g.enableScissor(x0() + LEFT, top, x0() + W(), bottom);
        int y = top + 6 - scroll;

        // Nom + couleur (clic sur la pastille : couleur suivante).
        label(g, "Nom de la catégorie", ex, y);
        int nw = Math.min(170, ew - 30);
        Ui.smoothRound(g, ex, y + 10, nw, 16, 5, nameField.focused ? 0x2EFFFFFF : 0x16FFFFFF);
        nameField.render(g, font, ex + 6, ty(y + 10, 16), nw - 12, Ui.TEXT, false);
        vis(top, bottom, new Hit(ex, y + 10, nw, 16, () -> nameField.focused = true));
        int dx = ex + nw + 6;
        boolean dh = SystemsScreen.in(hx, hy, dx, y + 10, 16, 16);
        Ui.smoothRound(g, dx, y + 10, 16, 16, 5, dh ? 0x30FFFFFF : 0x16FFFFFF);
        Ui.smoothRound(g, dx + 4, y + 14, 8, 8, 4, 0xFF000000 | c.color);
        vis(top, bottom, new Hit(dx, y + 10, 16, 16, () -> {
            int i = 0;
            while (i < Zones.COLORS.length && Zones.COLORS[i] != c.color) i++;
            c.color = Zones.COLORS[(i + 1) % Zones.COLORS.length];
            pushCats();
        }));

        // Délimiteur + suppression.
        int by = y + 32;
        Component take = Ui.modernBold("Prendre le délimiteur");
        int tw = font.width(take) + 20;
        pill(g, take, ex, by, tw, 16, SystemsScreen.in(hx, hy, ex, by, tw, 16) ? 0xFF3DBA6F : 0xFF30A55E, 0xFFFFFFFF);
        vis(top, bottom, new Hit(ex, by, tw, 16, () -> {
            if (namePending) pushCats();
            if (c.id <= 0) {
                toast("Un instant, la catégorie s'enregistre…");
                return;
            }
            PacketDistributor.sendToServer(new MobNetwork.ZoneActionPayload("delimiteur", String.valueOf(c.id)));
            toast("Délimiteur « " + c.name + " » dans ta main");
        }));
        boolean asking = Util.getMillis() - deleteAskedAt < 3000;
        Component del = Ui.modernBold(asking ? "Confirmer la suppression" : "Supprimer la catégorie");
        int dw = font.width(del) + 20, delX = ex + tw + 6;
        pill(g, del, delX, by, dw, 16, asking ? 0xFFB83A3F : SystemsScreen.in(hx, hy, delX, by, dw, 16) ? 0x30FFFFFF : 0x1CFFFFFF,
                asking ? 0xFFFFFFFF : Ui.TEXT);
        vis(top, bottom, new Hit(delX, by, dw, 16, () -> {
            if (Util.getMillis() - deleteAskedAt >= 3000) {
                deleteAskedAt = Util.getMillis();
                return;
            }
            deleteAskedAt = -10_000;
            cats.remove(c);
            cat = -1;
            nameField.focused = false;
            pushCats();
            toast("Catégorie et ses zones supprimées");
        }));
        g.drawString(font, Ui.modern(SystemsScreen.fit(font,
                "Clic droit sur 2 blocs = 2 coins (toute la hauteur). Maj + clic droit : autre catégorie.", ew)),
                ex, by + 20, 0xFF8A8E95, false);
        y = by + 38;

        // Qui peut apparaître : mobs de Minecraft (hostiles / passifs), puis chaque mob du mod.
        g.drawString(font, Ui.modernBold("Qui peut apparaître dans ces zones"), ex, y, Ui.TEXT, false);
        y += 13;
        int half = (ew - 4) / 2;
        y = yesNo(g, hx, hy, ex, y, half, "Mobs hostiles vanilla", c.hostiles, () -> {
            c.hostiles = !c.hostiles;
            pushCats();
        });
        y -= 18;
        yesNo(g, hx, hy, ex + half + 4, y, half, "Mobs passifs vanilla", c.passives, () -> {
            c.passives = !c.passives;
            pushCats();
        });
        y += 22;
        g.drawString(font, Ui.modernBold("Mobs du mod"), ex, y, 0xFFB4B8BE, false);
        y += 12;
        for (int i = 0; i < Mobs.DEFS.size(); i++) {
            Mobs.Def d = Mobs.DEFS.get(i);
            String key = fr.pandoramc.PandoraMC.MODID + ":" + d.id();
            int sx = ex + (i % 2) * (half + 4), sy = y + (i / 2) * 18;
            boolean allowed = !c.blocked.contains(key);
            yesNo(g, hx, hy, sx, sy, half, d.name(), allowed, () -> {
                if (!c.blocked.remove(key)) c.blocked.add(key);
                pushCats();
            });
        }
        y += ((Mobs.DEFS.size() + 1) / 2) * 18 + 6;

        // Taux d'apparition.
        g.drawString(font, Ui.modernBold("Taux d'apparition"), ex, y, Ui.TEXT, false);
        Component hint = Ui.modern("Maj + clic : par 50 %");
        g.drawString(font, hint, ex + ew - font.width(hint), y, 0xFF8A8E95, false);
        y += 12;
        int rw = Math.min(150, ew);
        int before = hits.size();
        stepper(g, "Pour les mobs autorisés", c.rate + " %", ex, y, rw, hx, hy, delta -> {
            int step = Math.abs(delta) >= 10 ? 50 : 10;
            c.rate = Math.max(0, Math.min(Zones.RATE_MAX, c.rate + Integer.signum(delta) * step));
            pushCats();
        });
        // Les boutons du stepper ne doivent compter que s'ils sont visibles.
        List<Hit> added = new ArrayList<>(hits.subList(before, hits.size()));
        hits.subList(before, hits.size()).clear();
        for (Hit h : added) vis(top, bottom, h);
        String rateText = c.rate == 0 ? "Aucune apparition naturelle dans ces zones."
                : c.rate < 100 ? "Moins de mobs que d'habitude (" + c.rate + " % des apparitions)."
                : c.rate == 100 ? "Comme d'habitude."
                : "Plus de mobs que d'habitude (environ " + String.valueOf(c.rate / 100.0).replace('.', ',') + " fois plus).";
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, rateText, ew - rw - 8)), ex + rw + 8, y + 14, 0xFF9DA1A8, false);
        y += 32;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font,
                "Œufs, commandes et « Faire apparaître » marchent toujours.", ew)), ex, y, 0xFF8A8E95, false);
        y += 16;

        // Zones posées.
        List<Zones.Zone> mine = new ArrayList<>();
        for (Zones.Zone z : Zones.zones()) if (z.category() == c.id) mine.add(z);
        g.drawString(font, Ui.modernBold("Zones posées (" + mine.size() + ")"), ex, y, Ui.TEXT, false);
        y += 13;
        if (mine.isEmpty()) {
            g.drawString(font, Ui.modern("Aucune : prends le délimiteur et clique 2 coins."), ex, y, 0xFF8A8E95, false);
            y += 14;
        }
        for (Zones.Zone z : mine) {
            Ui.smoothRound(g, ex, y, ew, 15, 5, 0x12FFFFFF);
            String dim = z.dim().endsWith("the_nether") ? " · Nether" : z.dim().endsWith("the_end") ? " · End"
                    : z.dim().equals("minecraft:overworld") ? "" : " · " + z.dim();
            String text = "x " + z.x1() + " → " + z.x2() + ", z " + z.z1() + " → " + z.z2() + "  ("
                    + (z.x2() - z.x1() + 1) + " × " + (z.z2() - z.z1() + 1) + ")" + dim;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, text, ew - 30)), ex + 6, ty(y, 15), Ui.TEXT, false);
            int xb = ex + ew - 18;
            boolean h = SystemsScreen.in(hx, hy, xb, y + 1, 14, 13);
            Ui.smoothRound(g, xb, y + 1, 14, 13, 4, h ? 0xFFB83A3F : 0x22FFFFFF);
            g.drawString(font, Ui.modern("×"), xb + 4, ty(y + 1, 13), 0xFFFFFFFF, false);
            vis(top, bottom, new Hit(xb, y + 1, 14, 13, () -> {
                PacketDistributor.sendToServer(new MobNetwork.ZoneActionPayload("supprimer", String.valueOf(z.id())));
                toast("Zone supprimée");
            }));
            y += 17;
        }
        y += 8;
        contentH = y + scroll - top;
        g.disableScissor();
    }

    /** « Partout » : bloquer les mobs de Minecraft dans tout le monde. */
    private void renderEverywhere(GuiGraphics g, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        int y = bodyTop() + 7;
        g.drawString(font, Ui.modernBig("Partout dans le monde"), ex, y, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Bloque les mobs de Minecraft partout, même hors des zones.", ew)),
                ex, y + 13, 0xFF9DA1A8, false);
        y += 32;
        boolean m = Zones.vanillaMonsters(), o = Zones.vanillaOthers();
        y = toggleRow(g, mx, my, ex, y, ew, "Monstres de Minecraft", "Zombies, squelettes, creepers, araignées…", m,
                () -> PacketDistributor.sendToServer(new MobNetwork.ZoneActionPayload("vanilla", (m ? "0" : "1") + "," + (o ? "1" : "0"))));
        y = toggleRow(g, mx, my, ex, y, ew, "Autres créatures de Minecraft", "Animaux, villageois, poissons, chauves-souris…", o,
                () -> PacketDistributor.sendToServer(new MobNetwork.ZoneActionPayload("vanilla", (m ? "1" : "0") + "," + (o ? "0" : "1"))));
        y += 4;
        for (String line : List.of("Rouge = n'apparaît plus nulle part. Les mobs déjà présents restent.",
                "Œufs, commandes et « Faire apparaître » marchent toujours.",
                "Les monstres du mod (Fossoyeur…) ne sont pas touchés.")) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, line, ew)), ex, y, 0xFF8A8E95, false);
            y += 11;
        }
    }

    private int toggleRow(GuiGraphics g, int mx, int my, int x, int y, int w, String title, String sub, boolean blocked, Runnable flip) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 28);
        Ui.smoothRound(g, x, y, w, 28, 6, h ? 0x26FFFFFF : 0x14FFFFFF);
        g.drawString(font, Ui.modernBold(title), x + 8, y + 5, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, sub, w - 110)), x + 8, y + 16, 0xFF8A8E95, false);
        Component state = Ui.modern(blocked ? "Bloqués" : "Autorisés");
        int sx = x + w - 26;
        g.drawString(font, state, sx - 6 - font.width(state), y + 10, blocked ? 0xFFE0787C : 0xFF9FE3BF, false);
        Ui.smoothRound(g, sx, y + 9, 18, 10, 5, blocked ? 0xFFD0464B : 0xFF30A55E);
        Ui.smoothRound(g, blocked ? sx + 1 : sx + 9, y + 10, 8, 8, 4, 0xFFFFFFFF);
        hits.add(new Hit(x, y, w, 28, () -> {
            flip.run();
            toast(blocked ? title + " : autorisés" : title + " : bloqués partout");
        }));
        return y + 32;
    }

    /** Case « nom … Oui / Non » ; renvoie le y suivant. */
    private int yesNo(GuiGraphics g, int mx, int my, int x, int y, int w, String label, boolean yes, Runnable flip) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 16);
        Ui.smoothRound(g, x, y, w, 16, 5, h ? 0x26FFFFFF : 0x14FFFFFF);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, label, w - 44)), x + 6, ty(y, 16), Ui.TEXT, false);
        Component state = Ui.modernBold(yes ? "Oui" : "Non");
        int pw = 30, px = x + w - pw - 3;
        pill(g, state, px, y + 2, pw, 12, yes ? 0xFF30A55E : 0xFFD0464B, 0xFFFFFFFF);
        if (y + 16 > bodyTop() + 1 && y < y0() + H() - 4) hits.add(new Hit(x, y, w, 16, flip));
        return y + 18;
    }

    /** Ajoute une zone cliquable seulement si elle est visible (pas cachée par le défilement). */
    private void vis(int top, int bottom, Hit hit) {
        if (hit.y() + hit.h() > top && hit.y() < bottom) hits.add(hit);
    }

    /** Le monstre, dans l'animation et la couleur choisies. */
    private void drawFigure(GuiGraphics g, Mobs.Def d, int x, int y) {
        if (minecraft == null || minecraft.level == null || pvH <= 0) return;
        if (figure == null || !figureOf.equals(d.id())) {
            figure = d.type().get().create(minecraft.level);
            figureOf = d.id();
        }
        if (figure == null) return;
        if (figure instanceof Mobs.Custom custom) custom.preview(anim, (Util.getMillis() - animAt) / 50F, look);
        float angle = 180F + yaw;
        figure.yBodyRot = angle;
        figure.yBodyRotO = angle;
        figure.setYRot(angle);
        figure.setXRot(0F);
        figure.yHeadRot = angle;
        figure.yHeadRotO = angle;
        g.enableScissor(pvX, pvY, pvX + pvW, pvY + pvH);
        // Vu un peu de dessus.
        Quaternionf tilt = new Quaternionf().rotateX(-0.22F);
        Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI).mul(tilt);
        // Les petits animaux (rat) sont agrandis pour remplir l'aperçu.
        float scale = Math.min(300F, 36F * 1.5F / Math.max(0.1F, Math.max(figure.getBbHeight(), figure.getBbWidth())));
        Vector3f translate = new Vector3f(0F, figure.getBbHeight() / 2F + 0.1F * 36F / scale, 0F);
        InventoryScreen.renderEntityInInventory(g, x + PREVIEW_W / 2F, y + PREVIEW_H / 2F, scale, translate, pose, tilt, figure);
        g.disableScissor();
    }

    private static String show(Mobs.Stat s, int value) {
        // Réglage « oui / non ».
        if (s.min() == 0 && s.max() == 1 && s.unit().isEmpty()) return value != 0 ? "Oui" : "Non";
        String n = s.div() == 10 ? value / 10 + "," + value % 10 : String.valueOf(value);
        return s.unit().isEmpty() ? n : n + " " + s.unit();
    }

    private void label(GuiGraphics g, String text, int x, int y) {
        g.drawString(font, Ui.modern(text), x, y, 0xFFB4B8BE, false);
    }

    /** Étiquette + « − valeur + ». Maj = par 10. */
    private void stepper(GuiGraphics g, String label, String value, int x, int y, int w, int mx, int my, Step step) {
        label(g, SystemsScreen.fit(font, label, w), x, y);
        int h = 16;
        y += 10;
        Ui.smoothRound(g, x, y, w, h, 5, 0x16FFFFFF);
        boolean lh = SystemsScreen.in(mx, my, x, y, 16, h), rh = SystemsScreen.in(mx, my, x + w - 16, y, 16, h);
        Ui.smoothRound(g, x + 2, y + 2, 12, 12, 6, lh ? 0x40FFFFFF : 0x20FFFFFF);
        Ui.smoothRound(g, x + w - 14, y + 2, 12, 12, 6, rh ? 0x40FFFFFF : 0x20FFFFFF);
        g.fill(x + 5, y + 7, x + 11, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 11, y + 7, x + w - 5, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 9, y + 5, x + w - 7, y + 11, 0xFFE6E8EB);
        Component v = Ui.modern(SystemsScreen.fit(font, value, w - 34));
        g.drawString(font, v, x + (w - font.width(v)) / 2, ty(y, h), Ui.TEXT, false);
        hits.add(new Hit(x, y, 16, h, () -> step.apply(hasShiftDown() ? -10 : -1)));
        hits.add(new Hit(x + w - 16, y, 16, h, () -> step.apply(hasShiftDown() ? 10 : 1)));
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
        if (age >= TOAST_MS) return;
        float a = age < 150 ? age / 150F : age > TOAST_MS - 300 ? (TOAST_MS - age) / 300F : 1F;
        if (a < 0.05F) return;
        Component c = Ui.modernBold(toastText);
        int w = font.width(c) + 20, x = (width - w) / 2;
        int y = y0() + H() + 4;
        if (y + 16 > height) y = y0() + H() - 22;
        Ui.smoothRound(g, x, y, w, 16, 6, Ui.alpha(0x14301E, 0.95F * a));
        g.drawString(font, c, x + 10, y + 4, Ui.alpha(0x9FE3BF, Math.max(0.1F, a)), false);
    }

    // ---- souris ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        if (nameField.focused) {
            nameField.focused = false;
            if (namePending) pushCats();
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h())) {
                h.action().run();
                click();
                return true;
            }
        }
        if (pvH > 0 && SystemsScreen.in(mx, my, pvX, pvY, pvW, pvH)) {
            turning = true;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (turning) {
            yaw = (float) ((yaw + dx * 1.5) % 360.0);
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (turning) {
            turning = false;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (mx >= x0() + LEFT) {
            int view = H() - HEAD - 5;
            scroll = Math.max(0, Math.min(Math.max(0, contentH - view), scroll - (int) Math.round(scrollY * 18)));
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (nameField.focused) {
            boolean was = nameField.focused;
            nameField.keyPressed(key);
            if (was && !nameField.focused && namePending) pushCats();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return nameField.charTyped(c) || super.charTyped(c, modifiers);
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
