package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import fr.pandoramc.armes.Tacz;
import fr.pandoramc.armes.client.TaczGunList;
import fr.pandoramc.mob.Bandit;
import fr.pandoramc.mob.BanditAdmin;
import fr.pandoramc.mob.Bandits;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu d'un bandit posé (Maj + clic droit par un administrateur) : apparence, équipement, zone de
 * déplacement autour de sa place, réapparition et factions qu'il épargne. Ses réglages de combat
 * (vie, précision, dégâts…) restent ceux de Systèmes › Mob › Bandit.
 */
public class BanditScreen extends Screen {
    private static final int HEAD = 34, LEFT = 128;

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private interface Step {
        void apply(int delta);
    }

    private final int entityId;
    private CompoundTag state;
    private ItemStack weapon;
    private final List<Hit> hits = new ArrayList<>();
    private int scroll = 0, contentH = 0;
    private float yaw = 25F;
    private boolean turning = false;
    private boolean pickingGun = false;
    private List<TaczGunList.Gun> guns = null;
    private long deleteAskedAt = -10_000;
    /** Dernier menu ouvert : mis à jour même pendant le créateur de personnage. */
    private static BanditScreen current;

    private BanditScreen(BanditAdmin.StatePayload p) {
        super(Component.literal("Bandit"));
        entityId = p.entityId();
        state = p.state();
        weapon = p.weapon();
        current = this;
    }

    /** Réponse du serveur : ouvre le menu, ou le met à jour s'il est déjà ouvert. */
    public static void receive(BanditAdmin.StatePayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (current != null && current.entityId == p.entityId()
                && (mc.screen == current || mc.screen instanceof CharacterCreatorScreen)) {
            current.state = p.state();
            current.weapon = p.weapon();
        } else if (mc.screen == null || mc.screen instanceof BanditScreen) {
            mc.setScreen(new BanditScreen(p));
        }
    }

    private void send(String action, int value, String arg) {
        PacketDistributor.sendToServer(BanditAdmin.EditPayload.of(entityId, action, value, arg));
    }

    private Bandit bandit() {
        return minecraft != null && minecraft.level != null && minecraft.level.getEntity(entityId) instanceof Bandit b ? b : null;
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

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        Bandit b = bandit();
        if (b == null || !b.isAlive()) onClose();
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        hits.clear();
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE0141619);
        // En-tête.
        boolean back = SystemsScreen.in(mx, my, x0 + 8, y0 + 8, 18, 18);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, back ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hits.add(new Hit(x0 + 8, y0 + 8, 18, 18, this::onClose));
        g.drawString(font, Ui.modern("PNJ hostile"), x0 + 33, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Bandit"), x0 + 33, y0 + 17, Ui.TEXT, false);
        boolean asking = Util.getMillis() - deleteAskedAt < 3000;
        Component del = Ui.modernBold(asking ? "Confirmer" : "Supprimer le bandit");
        int dw = font.width(del) + 20, dx = x0 + W - dw - 10;
        pill(g, del, dx, y0 + 9, dw, 16, asking ? 0xFFB83A3F : SystemsScreen.in(mx, my, dx, y0 + 9, dw, 16) ? 0xFFB83A3F : 0x66B83A3F, 0xFFFFFFFF);
        hits.add(new Hit(dx, y0 + 9, dw, 16, () -> {
            if (Util.getMillis() - deleteAskedAt >= 3000) {
                deleteAskedAt = Util.getMillis();
                return;
            }
            send("supprimer", 0, "");
            onClose();
        }));
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LEFT - 1, y0 + HEAD + 1, x0 + LEFT, y0 + H - 4, 0x14FFFFFF);
        renderPreview(g);
        if (pickingGun) renderGunPicker(g, mx, my);
        else renderEditor(g, mx, my);
    }

    private void renderPreview(GuiGraphics g) {
        int x = x0() + 8, y = y0() + HEAD + 8, w = LEFT - 16, h = H() - HEAD - 50;
        Ui.smoothRound(g, x, y, w, h, 8, 0x12FFFFFF);
        Bandit b = bandit();
        if (b != null) {
            g.enableScissor(x, y, x + w, y + h);
            float bodyRot = b.yBodyRot, bodyRotO = b.yBodyRotO, yRot = b.getYRot(), xRot = b.getXRot(), head = b.yHeadRot, headO = b.yHeadRotO;
            float angle = 180F + yaw;
            b.yBodyRot = angle;
            b.yBodyRotO = angle;
            b.setYRot(angle);
            b.setXRot(0F);
            b.yHeadRot = angle;
            b.yHeadRotO = angle;
            Quaternionf tilt = new Quaternionf().rotateX(-0.12F);
            Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI).mul(tilt);
            float scale = Math.min(w, h) * 0.38F;
            InventoryScreen.renderEntityInInventory(g, x + w / 2F, y + h / 2F + 6, scale,
                    new Vector3f(0F, b.getBbHeight() / 2F, 0F), pose, tilt, b);
            b.yBodyRot = bodyRot;
            b.yBodyRotO = bodyRotO;
            b.setYRot(yRot);
            b.setXRot(xRot);
            b.yHeadRot = head;
            b.yHeadRotO = headO;
            g.disableScissor();
        }
        int ty = y + h + 6;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Combat (vie, précision…) :", w)), x, ty, 0xFF8A8E95, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Systèmes › Mob › Bandit", w)), x, ty + 11, 0xFFB4B8BE, false);
    }

    private void renderEditor(GuiGraphics g, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        int top = y0() + HEAD + 1, bottom = y0() + H() - 4;
        boolean inView = my >= top && my < bottom;
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        g.enableScissor(x0() + LEFT, top, x0() + W(), bottom);
        int y = top + 7 - scroll;

        // Apparence.
        y = title(g, "Apparence", ex, y);
        List<Bandits.Look> looks = Bandits.looks();
        String skin = state.getString("Skin");
        int px = ex;
        for (int i = 0; i <= looks.size(); i++) {
            boolean random = i == looks.size();
            Component text = Ui.modern(random ? "Au hasard" : "Apparence " + (i + 1));
            int pw = font.width(text) + 12;
            if (px + pw > ex + ew) {
                px = ex;
                y += 17;
            }
            boolean on = !random && looks.get(i).skin().equals(skin), hover = SystemsScreen.in(hx, hy, px, y, pw, 14);
            pill(g, text, px, y, pw, 14, on ? 0xFFE6E6E6 : hover ? 0x30FFFFFF : 0x1CFFFFFF, on ? 0xFF111111 : Ui.TEXT);
            int idx = random ? -1 : i;
            vis(top, bottom, new Hit(px, y, pw, 14, () -> send("apparence", idx, "")));
            px += pw + 3;
        }
        Component create = Ui.modernBold("+ Créer un skin");
        int cw = font.width(create) + 14;
        if (px + cw > ex + ew) {
            px = ex;
            y += 17;
        }
        int cx = px;
        pill(g, create, cx, y, cw, 14, SystemsScreen.in(hx, hy, cx, y, cw, 14) ? 0xFF3DBA6F : 0xFF30A55E, 0xFFFFFFFF);
        vis(top, bottom, new Hit(cx, y, cw, 14, this::openCreator));
        y += 19;
        y = hint(g, looks.isEmpty() ? "Les apparences viennent de Systèmes › Mob › Bandit (créateur de personnage)."
                : "Une apparence de la liste (skin + tenue), ou un skin créé pour lui seul.", ex, y, ew);

        // Équipement.
        y = title(g, "Équipement", ex, y + 4);
        Bandit b = bandit();
        String[] names = {"Tête", "Torse", "Jambes", "Pieds", "Arme"};
        int cell = Math.min(46, (ew - 16) / 5);
        for (int i = 0; i < 5; i++) {
            ItemStack stack = i < 4 ? (b == null ? ItemStack.EMPTY : b.getItemBySlot(BanditAdmin.slot(i))) : weapon;
            int sx = ex + i * (cell + 4);
            Ui.smoothRound(g, sx, y, cell, 34, 6, 0x14FFFFFF);
            if (!stack.isEmpty()) g.renderItem(stack, sx + (cell - 16) / 2, y + 3);
            else g.drawString(font, Ui.modern("—"), sx + cell / 2 - 3, y + 7, 0xFF5E6268, false);
            Component n = Ui.modern(names[i]);
            g.drawString(font, n, sx + (cell - font.width(n)) / 2, y + 23, 0xFF9DA1A8, false);
        }
        y += 40;
        if (!weapon.isEmpty()) {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Arme : " + weapon.getHoverName().getString(), ew)), ex, y, Ui.TEXT, false);
            y += 12;
        }
        px = ex;
        List<String[]> buttons = new ArrayList<>();
        buttons.add(new String[] {"Mettre ma tenue", "tenue_moi"});
        buttons.add(new String[] {"Retirer la tenue", "tenue_retirer"});
        buttons.add(new String[] {"Arme en main", "arme_main"});
        if (Tacz.loaded()) buttons.add(new String[] {"Arme à feu TaCZ…", "#tacz"});
        buttons.add(new String[] {"À mains nues", "arme_retirer"});
        for (String[] bt : buttons) {
            Component text = Ui.modernBold(bt[0]);
            int pw = font.width(text) + 14;
            if (px + pw > ex + ew) {
                px = ex;
                y += 17;
            }
            int bx = px;
            pill(g, text, bx, y, pw, 14, SystemsScreen.in(hx, hy, bx, y, pw, 14) ? 0x38FFFFFF : 0x22FFFFFF, Ui.TEXT);
            vis(top, bottom, new Hit(bx, y, pw, 14, () -> {
                if (bt[1].equals("#tacz")) {
                    pickingGun = true;
                    scroll = 0;
                    if (guns == null) guns = TaczGunList.all();
                } else {
                    send(bt[1], 0, "");
                }
            }));
            px += pw + 3;
        }
        y += 19;
        List<ItemStack> listed = Bandits.weapons();
        if (!listed.isEmpty()) {
            g.drawString(font, Ui.modern("Armes de la liste des bandits :"), ex, y, 0xFFB4B8BE, false);
            y += 11;
            px = ex;
            for (int i = 0; i < listed.size(); i++) {
                ItemStack w = listed.get(i);
                String name = SystemsScreen.fit(font, w.getHoverName().getString(), 90);
                int pw = font.width(Ui.modern(name)) + 26;
                if (px + pw > ex + ew) {
                    px = ex;
                    y += 19;
                }
                int bx = px;
                boolean hover = SystemsScreen.in(hx, hy, bx, y, pw, 17);
                Ui.smoothRound(g, bx, y, pw, 17, 5, hover ? 0x30FFFFFF : 0x16FFFFFF);
                g.pose().pushPose();
                g.pose().translate(bx + 2, y + 1, 0);
                g.pose().scale(0.9F, 0.9F, 1F);
                g.renderItem(w, 0, 0);
                g.pose().popPose();
                g.drawString(font, Ui.modern(name), bx + 20, ty(y, 17), Ui.TEXT, false);
                int idx = i;
                vis(top, bottom, new Hit(bx, y, pw, 17, () -> send("arme_liste", idx, "")));
                px += pw + 3;
            }
            y += 22;
        }

        // Zone de déplacement.
        y = title(g, "Zone de déplacement", ex, y + 4);
        int half = (ew - 4) / 2;
        int radius = state.getInt("Rayon");
        stepper(g, "Rayon autour de sa place", radius == 0 ? "Reste à sa place" : radius + " blocs", ex, y, half, hx, hy,
                d -> send("rayon", Math.max(0, Math.min(128, radius + d)), ""));
        String centre = state.getInt("X") + ", " + state.getInt("Y") + ", " + state.getInt("Z");
        label(g, "Sa place (centre)", ex + half + 4, y);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, centre, half)), ex + half + 4, ty(y + 10, 16), Ui.TEXT, false);
        y += 32;
        px = ex;
        for (String[] bt : new String[][] {{"Sa place = ma position", "centre_ici"}, {"Sa place = où il est", "centre_bandit"}}) {
            Component text = Ui.modernBold(bt[0]);
            int pw = font.width(text) + 14;
            int bx = px;
            pill(g, text, bx, y, pw, 14, SystemsScreen.in(hx, hy, bx, y, pw, 14) ? 0x38FFFFFF : 0x22FFFFFF, Ui.TEXT);
            vis(top, bottom, new Hit(bx, y, pw, 14, () -> send(bt[1], 0, "")));
            px += pw + 3;
        }
        y += 18;
        y = hint(g, "Il se promène dans ce rayon, revient à sa place après un combat, et y réapparaît.", ex, y, ew);

        // Réapparition.
        y = title(g, "Réapparition", ex, y + 4);
        boolean respawn = state.getBoolean("Reapparait");
        y = toggle(g, hx, hy, ex, y, half, "Réapparaît après sa mort", respawn, () -> send("reapparait", respawn ? 0 : 1, ""));
        if (respawn) {
            int delay = state.getInt("Delai");
            stepper(g, "Délai", delay >= 60 ? delay / 60 + " min " + (delay % 60 > 0 ? delay % 60 + " s" : "") : delay + " s", ex, y, half, hx, hy,
                    d -> send("delai", Math.max(1, delay + (Math.abs(d) >= 10 ? Integer.signum(d) * 60 : d * 5)), ""));
            y += 32;
            y = hint(g, "Même équipement et même place. Maj + clic : par minute.", ex, y, ew);
        }

        // Factions épargnées.
        y = title(g, "Factions qu'il épargne", ex, y + 4);
        ListTag factions = state.getList("Factions", Tag.TAG_COMPOUND);
        List<String> spared = new ArrayList<>();
        ListTag sp = state.getList("Epargne", Tag.TAG_STRING);
        for (int i = 0; i < sp.size(); i++) spared.add(sp.getString(i));
        if (factions.isEmpty()) {
            y = hint(g, "Aucune faction pour l'instant (une faction = un générateur posé).", ex, y, ew);
        }
        for (int i = 0; i < factions.size(); i++) {
            CompoundTag f = factions.getCompound(i);
            String key = f.getString("Cle");
            boolean on = spared.contains(key);
            int fx = ex + (i % 2) * (half + 4), fy = y + (i / 2) * 18;
            boolean hover = SystemsScreen.in(hx, hy, fx, fy, half, 16);
            Ui.smoothRound(g, fx, fy, half, 16, 5, hover ? 0x26FFFFFF : 0x14FFFFFF);
            Ui.smoothRound(g, fx + 5, fy + 5, 6, 6, 3, 0xFF000000 | f.getInt("Couleur"));
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, f.getString("Nom"), half - 70)), fx + 15, ty(fy, 16), Ui.TEXT, false);
            Component st = Ui.modernBold(on ? "Épargnée" : "Attaquée");
            int pw = 52, ppx = fx + half - pw - 3;
            pill(g, st, ppx, fy + 2, pw, 12, on ? 0xFF30A55E : 0xFFD0464B, 0xFFFFFFFF);
            vis(top, bottom, new Hit(fx, fy, half, 16, () -> send("epargne", on ? 0 : 1, key)));
        }
        y += ((factions.size() + 1) / 2) * 18 + 2;
        y = hint(g, "Épargnée : il n'attaque ni ses membres ni ses PNJ marchands.", ex, y, ew);
        y += 6;
        contentH = y + scroll - top;
        g.disableScissor();
    }

    /** Choix d'une arme à feu parmi celles des packs TaCZ installés. */
    private void renderGunPicker(GuiGraphics g, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        int top = y0() + HEAD + 1, bottom = y0() + H() - 4;
        boolean inView = my >= top && my < bottom;
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        g.enableScissor(x0() + LEFT, top, x0() + W(), bottom);
        int y = top + 7 - scroll;
        g.drawString(font, Ui.modernBig("Armes à feu TaCZ"), ex, y + 2, Ui.TEXT, false);
        Component close = Ui.modernBold("Fermer");
        int cw = font.width(close) + 18, cx = ex + ew - cw;
        pill(g, close, cx, y, cw, 15, SystemsScreen.in(hx, hy, cx, y, cw, 15) ? 0x38FFFFFF : 0x22FFFFFF, Ui.TEXT);
        vis(top, bottom, new Hit(cx, y, cw, 15, () -> {
            pickingGun = false;
            scroll = 0;
        }));
        y += 22;
        List<TaczGunList.Gun> list = guns == null ? List.of() : guns;
        if (list.isEmpty()) {
            g.drawString(font, Ui.modern("Aucune arme trouvée (pack d'armes TaCZ absent ?)."), ex, y, 0xFF8A8E95, false);
            y += 14;
        }
        int half = (ew - 4) / 2;
        String lastType = null;
        int col = 0;
        for (TaczGunList.Gun gun : list) {
            if (!gun.type().equals(lastType)) {
                if (col != 0) y += 18;
                col = 0;
                lastType = gun.type();
                g.drawString(font, Ui.modernBold(gun.type().isEmpty() ? "AUTRES" : gun.type().toUpperCase(java.util.Locale.ROOT)),
                        ex + 2, y + 2, 0xFF8A8E95, false);
                y += 13;
            }
            int gx = ex + col * (half + 4);
            boolean hover = SystemsScreen.in(hx, hy, gx, y, half, 16);
            Ui.smoothRound(g, gx, y, half, 16, 5, hover ? 0x30FFFFFF : 0x16FFFFFF);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, gun.name(), half - 12)), gx + 6, ty(y, 16), Ui.TEXT, false);
            vis(top, bottom, new Hit(gx, y, half, 16, () -> {
                send("arme_tacz", 0, gun.id());
                pickingGun = false;
                scroll = 0;
            }));
            if (++col == 2) {
                col = 0;
                y += 18;
            }
        }
        if (col != 0) y += 18;
        contentH = y + 8 + scroll - top;
        g.disableScissor();
    }

    private void openCreator() {
        if (minecraft == null) return;
        int id = entityId;
        minecraft.setScreen(new CharacterCreatorScreen(this, new CharacterCreatorScreen.Target() {
            @Override
            public String label() {
                return "Pour ce bandit";
            }

            @Override
            public boolean available() {
                return true;
            }

            @Override
            public void apply(byte[] png, com.mojang.blaze3d.platform.NativeImage copy, boolean slim) {
                SkinCache.put(fr.pandoramc.station.SkinLibrary.idOf(png), copy);
                PacketDistributor.sendToServer(new BanditAdmin.EditPayload(id, "skin", 0, "", png, slim));
            }
        }));
    }

    // ---- petits éléments ----

    private int title(GuiGraphics g, String text, int x, int y) {
        g.drawString(font, Ui.modernBold(text), x, y, Ui.TEXT, false);
        return y + 13;
    }

    private int hint(GuiGraphics g, String text, int x, int y, int w) {
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, text, w)), x, y, 0xFF8A8E95, false);
        return y + 13;
    }

    private void label(GuiGraphics g, String text, int x, int y) {
        g.drawString(font, Ui.modern(text), x, y, 0xFFB4B8BE, false);
    }

    private int toggle(GuiGraphics g, int mx, int my, int x, int y, int w, String text, boolean on, Runnable flip) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 16);
        Ui.smoothRound(g, x, y, w, 16, 5, h ? 0x26FFFFFF : 0x14FFFFFF);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, text, w - 30)), x + 6, ty(y, 16), Ui.TEXT, false);
        int tx = x + w - 20;
        Ui.smoothRound(g, tx, y + 4, 14, 8, 4, on ? 0xFF30A55E : 0x30FFFFFF);
        Ui.smoothRound(g, on ? tx + 7 : tx + 1, y + 5, 6, 6, 3, 0xFFFFFFFF);
        vis(y0() + HEAD + 1, y0() + H() - 4, new Hit(x, y, w, 16, flip));
        return y + 20;
    }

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
        int top = y0() + HEAD + 1, bottom = y0() + H() - 4;
        vis(top, bottom, new Hit(x, y, 16, h, () -> step.apply(hasShiftDown() ? -10 : -1)));
        vis(top, bottom, new Hit(x + w - 16, y, 16, h, () -> step.apply(hasShiftDown() ? 10 : 1)));
    }

    private void vis(int top, int bottom, Hit hit) {
        if (hit.y() + hit.h() > top && hit.y() < bottom) hits.add(hit);
    }

    private static int ty(int y, int h) {
        return y + (h - 8) / 2 - 1;
    }

    private void pill(GuiGraphics g, Component text, int x, int y, int w, int h, int bg, int color) {
        Ui.smoothRound(g, x, y, w, h, Math.min(6, h / 2), bg);
        g.drawString(font, text, x + (w - font.width(text)) / 2, ty(y, h), color, false);
    }

    // ---- souris ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h())) {
                h.action().run();
                if (minecraft != null) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                return true;
            }
        }
        if (SystemsScreen.in(mx, my, x0() + 8, y0() + HEAD + 8, LEFT - 16, H() - HEAD - 50)) {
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
        turning = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        int view = H() - HEAD - 5;
        scroll = Math.max(0, Math.min(Math.max(0, contentH - view), scroll - (int) Math.round(scrollY * 18)));
        return true;
    }
}
