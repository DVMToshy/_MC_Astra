package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import fr.pandoramc.mob.MobNetwork;
import fr.pandoramc.mob.Mobs;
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

    public MobScreen(Screen parent) {
        super(Component.literal("Mob"));
        this.parent = parent;
        reload();
        Mobs.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) reload();
        };
    }

    private void reload() {
        edit.clear();
        for (Mobs.Def d : Mobs.DEFS) {
            Map<String, Integer> m = new LinkedHashMap<>();
            for (Mobs.Stat s : d.stats()) m.put(s.key(), Mobs.get(d.id(), s.key()));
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
            boolean on = i == sel, hover = SystemsScreen.in(mx, my, x, y, w, 16);
            if (on || hover) Ui.smoothRound(g, x, y, w, 16, 5, on ? 0x2AFFFFFF : 0x12FFFFFF);
            Ui.smoothRound(g, x + 6, y + 6, 4, 4, 2, 0xFF000000 | d.color());
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, d.name(), w - 20)), x + 14, ty(y, 16), Ui.TEXT, false);
            int idx = i;
            hits.add(new Hit(x, y, w, 16, () -> {
                sel = idx;
                scroll = 0;
                look = 0;
                anim = "idle";
                animAt = Util.getMillis();
            }));
            y += 17;
        }
    }

    private void renderEditor(GuiGraphics g, int mx, int my) {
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
        label(g, "Couleurs qui apparaissent", ix, y + 74);
        int mask = value(d, Mobs.VARIANTS);
        int half = (iw - 3) / 2;
        for (int i = 0; i < d.variants().size(); i++) {
            Mobs.Variant v = d.variants().get(i);
            int vx = ix + (i % 2) * (half + 3), vy = y + 84 + (i / 2) * 17;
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
        y += PREVIEW_H + 10;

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
        y += 16;

        // Retour aux valeurs de base.
        Component reset = Ui.modernBold("Valeurs de base");
        int rw = font.width(reset) + 20;
        boolean rh = SystemsScreen.in(hx, hy, ex, y, rw, 16);
        pill(g, reset, ex, y, rw, 16, rh ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
        hits.add(new Hit(ex, y, rw, 16, () -> {
            for (Mobs.Stat s : d.stats()) set(d, s.key(), s.def());
            set(d, Mobs.VARIANTS, d.base(Mobs.VARIANTS));
        }));
        y += 24;
        contentH = y + scroll - top;
        g.disableScissor();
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
        float scale = 36F;
        Vector3f translate = new Vector3f(0F, figure.getBbHeight() / 2F + 0.1F, 0F);
        InventoryScreen.renderEntityInInventory(g, x + PREVIEW_W / 2F, y + PREVIEW_H / 2F, scale, translate, pose, tilt, figure);
        g.disableScissor();
    }

    private static String show(Mobs.Stat s, int value) {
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

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
