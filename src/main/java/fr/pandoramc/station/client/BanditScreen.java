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
import java.util.Locale;

import fr.pandoramc.mob.Butin;
import fr.pandoramc.mob.Comportement;
import fr.pandoramc.mob.Mobs;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
    private int tab = 0;
    private final ModernField nameField = new ModernField(32, "Bandit", c -> true);
    private final ModernField search = new ModernField(32, "Rechercher", c -> true);
    private boolean pickingItem = false;
    private int pickScroll = 0, pickMax = 0;
    private String pickQuery = null;
    private List<ResourceLocation> pickList = List.of();
    /** Dernier menu ouvert : mis à jour même pendant le créateur de personnage. */
    private static BanditScreen current;

    private BanditScreen(BanditAdmin.StatePayload p) {
        super(Component.literal("Bandit"));
        entityId = p.entityId();
        state = p.state();
        weapon = p.weapon();
        current = this;
        nameField.setValue(state.getString("Nom"));
        nameField.onEnter = () -> {
            nameField.focused = false;
            send("nom", 0, nameField.value());
        };
    }

    /** Réponse du serveur : ouvre le menu, ou le met à jour s'il est déjà ouvert. */
    public static void receive(BanditAdmin.StatePayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (current != null && current.entityId == p.entityId()
                && (mc.screen == current || mc.screen instanceof CharacterCreatorScreen)) {
            current.state = p.state();
            current.weapon = p.weapon();
            if (!current.nameField.focused) current.nameField.setValue(p.state().getString("Nom"));
        } else if (mc.screen == null || mc.screen instanceof BanditScreen || mc.screen instanceof MerchantSystemScreen) {
            BanditScreen screen = new BanditScreen(p);
            // Ouvert depuis la liste des PNJ (F6) : le bandit peut être trop loin pour que le jeu l'affiche.
            screen.remote = mc.screen instanceof MerchantSystemScreen;
            mc.setScreen(screen);
        }
    }

    private void send(String action, int value, String arg) {
        PacketDistributor.sendToServer(BanditAdmin.EditPayload.of(entityId, action, value, arg));
    }

    /** Ouvert depuis la liste des PNJ du F6 : ne se ferme pas si le bandit est trop loin pour être affiché. */
    private boolean remote;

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
    public void removed() {
        // Nom tapé sans Entrée : on l'enregistre quand même.
        if (nameField.focused && !nameField.value().equals(state.getString("Nom"))) send("nom", 0, nameField.value());
        nameField.focused = false;
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        Bandit b = bandit();
        if (b == null ? !remote : !b.isAlive()) onClose();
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
        // Son nom : on clique dessus pour le changer (Entrée pour valider). Vide = « Bandit ».
        int nw = Math.min(170, W - 230), nx = x0 + 31, ny = y0 + 15;
        boolean nh = SystemsScreen.in(mx, my, nx, ny, nw, 16);
        g.drawString(font, Ui.modern(nameField.focused ? "Nom du bandit · Entrée pour valider" : nh ? "PNJ hostile · clique pour renommer" : "PNJ hostile"),
                x0 + 33, y0 + 5, 0xFF8E9298, false);
        Ui.smoothRound(g, nx, ny, nw, 16, 5, nameField.focused ? 0x2AFFFFFF : nh ? 0x1CFFFFFF : 0x0CFFFFFF);
        nameField.render(g, font, nx + 3, ty(ny, 16), nw - 8, Ui.TEXT, true);
        hits.add(new Hit(nx, ny, nw, 16, () -> nameField.focused = true));
        // Nom au-dessus de sa tête : visible ou caché.
        boolean shown = state.getBoolean("NomVisible");
        Component vt = Ui.modernBold(shown ? "Nom visible" : "Nom caché");
        int vw = font.width(vt) + 14, vx = nx + nw + 5;
        pill(g, vt, vx, ny + 2, vw, 12, shown ? 0xFF30A55E : SystemsScreen.in(mx, my, vx, ny + 2, vw, 12) ? 0x38FFFFFF : 0x22FFFFFF, Ui.TEXT);
        hits.add(new Hit(vx, ny + 2, vw, 12, () -> send("nom_visible", shown ? 0 : 1, "")));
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
        if (pickingItem) renderItemPicker(g, mx, my);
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
        String name = state.getString("Nom");
        g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, name.isEmpty() ? "Bandit" : name, w)), x, ty, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Glisse pour le tourner", w)), x, ty + 11, 0xFF8A8E95, false);
    }

    private static final String[] TABS = {"Apparence", "Combat", "Butin", "Zone", "Cibles"};

    private void renderEditor(GuiGraphics g, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        // Onglets (fixes, au-dessus du contenu qui défile).
        int tx = ex, tyy = y0() + HEAD + 6;
        for (int i = 0; i < TABS.length; i++) {
            Component text = Ui.modernBold(TABS[i]);
            int tw = font.width(text) + 16;
            boolean on = i == tab, hover = SystemsScreen.in(mx, my, tx, tyy, tw, 15);
            pill(g, text, tx, tyy, tw, 15, on ? 0xFFE6E6E6 : hover ? 0x30FFFFFF : 0x16FFFFFF, on ? 0xFF111111 : Ui.TEXT);
            int idx = i;
            hits.add(new Hit(tx, tyy, tw, 15, () -> {
                if (tab != idx) {
                    tab = idx;
                    scroll = 0;
                    nameField.focused = false;
                }
            }));
            tx += tw + 3;
        }
        int top = bodyTop(), bottom = y0() + H() - 4;
        g.fill(x0() + LEFT, top - 1, x0() + W(), top, 0x10FFFFFF);
        boolean inView = my >= top && my < bottom;
        int hx = inView ? mx : -1, hy = inView ? my : -1;
        g.enableScissor(x0() + LEFT, top, x0() + W(), bottom);
        int y = top + 6 - scroll;
        y = switch (tab) {
            case 1 -> tabCombat(g, ex, y, ew, hx, hy);
            case 2 -> tabLoot(g, ex, y, ew, hx, hy);
            case 3 -> tabZone(g, ex, y, ew, hx, hy);
            case 4 -> tabFactions(g, ex, y, ew, hx, hy);
            default -> tabLook(g, ex, y, ew, hx, hy);
        };
        contentH = y + 6 + scroll - top;
        g.disableScissor();
    }

    private int bodyTop() {
        return y0() + HEAD + 26;
    }

    /** Une rangée de boutons {texte, action} ; « # » = action locale. */
    private int buttons(GuiGraphics g, int ex, int y, int ew, int hx, int hy, List<String[]> list, java.util.function.Consumer<String> local) {
        int px = ex;
        for (String[] bt : list) {
            Component text = Ui.modernBold(bt[0]);
            int pw = font.width(text) + 14;
            if (px + pw > ex + ew) {
                px = ex;
                y += 17;
            }
            int bx = px;
            pill(g, text, bx, y, pw, 14, SystemsScreen.in(hx, hy, bx, y, pw, 14) ? 0x38FFFFFF : 0x22FFFFFF, Ui.TEXT);
            vis(new Hit(bx, y, pw, 14, () -> {
                if (bt[1].startsWith("#")) local.accept(bt[1]);
                else send(bt[1], 0, "");
            }));
            px += pw + 3;
        }
        return y + 19;
    }

    // ---- Apparence : nom, skin, tenue ----

    private int tabLook(GuiGraphics g, int ex, int y, int ew, int hx, int hy) {
        y = title(g, "Skin", ex, y);
        List<Bandits.Look> looks = Bandits.looks();
        String skin = state.getString("Skin");
        int listed = -1;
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
            if (on) listed = i;
            pill(g, text, px, y, pw, 14, on ? 0xFFE6E6E6 : hover ? 0x30FFFFFF : 0x1CFFFFFF, on ? 0xFF111111 : Ui.TEXT);
            int idx = random ? -1 : i;
            vis(new Hit(px, y, pw, 14, () -> send("apparence", idx, "")));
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
        vis(new Hit(cx, y, cw, 14, this::openCreator));
        y += 19;
        List<String[]> list = new ArrayList<>();
        int inList = listed;
        if (inList >= 0) list.add(new String[] {"Retirer de la liste", "#retirer"});
        else list.add(new String[] {"Enregistrer dans la liste", "liste_apparence"});
        y = buttons(g, ex, y, ew, hx, hy, list, a -> send("liste_apparence_retirer", inList, ""));
        y = hint(g, "La liste (skin + tenue) sert aux nouveaux bandits posés avec l'œuf : ils en prennent une au hasard.", ex, y, ew);

        y = title(g, "Tenue", ex, y + 4);
        Bandit b = bandit();
        String[] names = {"Tête", "Torse", "Jambes", "Pieds"};
        int cell = Math.min(46, (ew - 12) / 4);
        for (int i = 0; i < 4; i++) {
            ItemStack stack = b == null ? ItemStack.EMPTY : b.getItemBySlot(BanditAdmin.slot(i));
            slotCell(g, ex + i * (cell + 4), y, cell, stack, names[i]);
        }
        y += 40;
        y = buttons(g, ex, y, ew, hx, hy, List.of(new String[] {"Mettre ma tenue", "tenue_moi"},
                new String[] {"Retirer la tenue", "tenue_retirer"}), a -> {});
        return hint(g, "« Mettre ma tenue » copie ce que tu portes sur lui.", ex, y, ew);
    }

    private void slotCell(GuiGraphics g, int sx, int y, int cell, ItemStack stack, String name) {
        Ui.smoothRound(g, sx, y, cell, 34, 6, 0x14FFFFFF);
        if (!stack.isEmpty()) g.renderItem(stack, sx + (cell - 16) / 2, y + 3);
        else g.drawString(font, Ui.modern("—"), sx + cell / 2 - 3, y + 7, 0xFF5E6268, false);
        Component n = Ui.modern(name);
        g.drawString(font, n, sx + (cell - font.width(n)) / 2, y + 23, 0xFF9DA1A8, false);
    }

    // ---- Combat : arme, réglages, comportement ----

    private int stat(String key) {
        return state.getCompound("Reglages").getInt(key);
    }

    private void setStat(Mobs.Def d, String key, int value) {
        int v = d.clamp(key, value);
        state.getCompound("Reglages").putInt(key, v);   // affiché tout de suite, le serveur confirme
        send("reglage", v, key);
    }

    private static String show(Mobs.Stat s, int value) {
        if (s.min() == 0 && s.max() == 1 && s.unit().isEmpty()) return value != 0 ? "Oui" : "Non";
        String n = s.div() == 10 ? value / 10 + "," + value % 10 : String.valueOf(value);
        return s.unit().isEmpty() ? n : n + " " + s.unit();
    }

    private int statGrid(GuiGraphics g, Mobs.Def d, List<Mobs.Stat> stats, int ex, int y, int ew, int hx, int hy) {
        int q = (ew - 8) / 3;
        for (int i = 0; i < stats.size(); i++) {
            Mobs.Stat s = stats.get(i);
            int sx = ex + (i % 3) * (q + 4), sy = y + (i / 3) * 32;
            stepper(g, s.label(), show(s, stat(s.key())), sx, sy, q, hx, hy, delta -> setStat(d, s.key(), stat(s.key()) + delta));
        }
        return y + ((stats.size() + 2) / 3) * 32 + 2;
    }

    private int tabCombat(GuiGraphics g, int ex, int y, int ew, int hx, int hy) {
        Mobs.Def d = Mobs.def(Bandit.ID);
        // Arme.
        y = title(g, "Arme", ex, y);
        slotCell(g, ex, y, 46, weapon, "Arme");
        int ix = ex + 54;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, weapon.isEmpty() ? "À mains nues" : weapon.getHoverName().getString(), ew - 54)),
                ix, y + 4, Ui.TEXT, false);
        List<String[]> list = new ArrayList<>();
        list.add(new String[] {"Arme en main", "arme_main"});
        if (Tacz.loaded()) list.add(new String[] {"Arme à feu TaCZ…", "#tacz"});
        list.add(new String[] {"À mains nues", "arme_retirer"});
        buttons(g, ix, y + 16, ew - 54, hx, hy, list, a -> {
            pickingGun = true;
            scroll = 0;
            if (guns == null) guns = TaczGunList.all();
        });
        y += 40;
        List<ItemStack> listed = Bandits.weapons();
        int inList = -1;
        for (int i = 0; i < listed.size(); i++) if (!weapon.isEmpty() && ItemStack.isSameItemSameComponents(listed.get(i), weapon)) inList = i;
        if (!listed.isEmpty()) {
            g.drawString(font, Ui.modern("Armes enregistrées :"), ex, y, 0xFFB4B8BE, false);
            y += 11;
            int px = ex;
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
                Ui.smoothRound(g, bx, y, pw, 17, 5, i == inList ? 0x40FFFFFF : hover ? 0x30FFFFFF : 0x16FFFFFF);
                g.pose().pushPose();
                g.pose().translate(bx + 2, y + 1, 0);
                g.pose().scale(0.9F, 0.9F, 1F);
                g.renderItem(w, 0, 0);
                g.pose().popPose();
                g.drawString(font, Ui.modern(name), bx + 20, ty(y, 17), Ui.TEXT, false);
                int idx = i;
                vis(new Hit(bx, y, pw, 17, () -> send("arme_liste", idx, "")));
                px += pw + 3;
            }
            y += 21;
        }
        if (inList >= 0) {
            int idx = inList;
            y = buttons(g, ex, y, ew, hx, hy, List.<String[]>of(new String[] {"Retirer de la liste", "#r"}), a -> send("liste_arme_retirer", idx, ""));
        } else if (!weapon.isEmpty()) {
            y = buttons(g, ex, y, ew, hx, hy, List.<String[]>of(new String[] {"Enregistrer dans la liste", "liste_arme"}), a -> {});
        }
        if (d == null) return y;

        // Réglages.
        y = title(g, "Réglages de ce bandit", ex, y + 4);
        Component shift = Ui.modern("Maj + clic : par 10");
        g.drawString(font, shift, ex + ew - font.width(shift), y - 13, 0xFF8A8E95, false);
        y = statGrid(g, d, d.stats(), ex, y, ew, hx, hy);
        y = hint(g, "2 PV = 1 cœur. Un joueur qui sprinte court à 5,6 blocs/s.", ex, y, ew);

        // Comportement.
        y = title(g, "Comportement", ex, y + 4);
        Comportement current = Comportement.of(stat(Comportement.KEY));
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
            vis(new Hit(cx, y, cw, 15, () -> setStat(d, Comportement.KEY, c.ordinal())));
            cx += cw + 3;
        }
        y += 19;
        y = hint(g, current.desc + ".", ex, y, ew);
        int half = (ew - 4) / 2;
        boolean deaf = stat(Comportement.DEAF) != 0, blind = stat(Comportement.BLIND) != 0;
        toggle(g, hx, hy, ex, y, half, "Sourd", deaf, () -> setStat(d, Comportement.DEAF, deaf ? 0 : 1));
        y = toggle(g, hx, hy, ex + half + 4, y, half, "Aveugle", blind, () -> setStat(d, Comportement.BLIND, blind ? 0 : 1));
        List<Mobs.Stat> shown = new ArrayList<>();
        for (Comportement.Setting a : d.ai()) {
            if (!a.shownFor(current)) continue;
            String key = a.stat().key();
            if (key.equals(Comportement.KEY) || key.equals(Comportement.DEAF) || key.equals(Comportement.BLIND)) continue;
            if (key.equals("vue") && blind) continue;
            if (key.equals("ouie") && deaf) continue;
            shown.add(a.stat());
        }
        y = statGrid(g, d, shown, ex, y, ew, hx, hy);
        y += 4;
        return buttons(g, ex, y, ew, hx, hy, List.<String[]>of(new String[] {"Valeurs de base", "reglages_base"}), a -> {});
    }

    // ---- Butin ----

    private Butin.Entry loot() {
        Butin.Entry e = Butin.parseEntry(state.getString("Butin"));
        return e == null ? Butin.DEFAULT : e;
    }

    private void saveLoot(Butin.Entry e) {
        state.putString("Butin", Butin.entryJson(e));
        state.putBoolean("ButinPropre", true);
        send("butin", 0, Butin.entryJson(e));
    }

    private void editDrop(Butin.Entry l, int i, Butin.Drop d) {
        List<Butin.Drop> drops = new ArrayList<>(l.drops());
        if (d == null) drops.remove(i);
        else if (i >= drops.size()) drops.add(d);
        else drops.set(i, d);
        saveLoot(new Butin.Entry(l.corps(), l.coupes(), drops));
    }

    private int tabLoot(GuiGraphics g, int ex, int y, int ew, int hx, int hy) {
        Butin.Entry l = loot();
        y = title(g, "Cadavre", ex, y);
        int q = (ew - 8) / 3;
        stepper(g, "Cadavre au sol", l.corps() == 0 ? "Aussitôt parti" : l.corps() + " s", ex, y, q, hx, hy,
                delta -> saveLoot(new Butin.Entry(l.corps() + delta * 5, l.coupes(), l.drops())));
        stepper(g, "Coupes au dépeçage", String.valueOf(l.coupes()), ex + q + 4, y, q, hx, hy,
                delta -> saveLoot(new Butin.Entry(l.corps(), l.coupes() + Integer.signum(delta), l.drops())));
        y += 32;
        y = hint(g, "Après sa mort, il reste couché ce temps. Clic droit avec un couteau de cuisine : dépeçage.", ex, y, ew);

        y = title(g, "Butin de ce bandit", ex, y + 4);
        if (l.drops().isEmpty()) y = hint(g, "Aucun item : il ne lâche rien et le dépeçage ne donne rien.", ex, y, ew);
        for (int i = 0; i < l.drops().size(); i++) {
            Butin.Drop e = l.drops().get(i);
            int idx = i, rh = 48;
            Ui.smoothRound(g, ex, y, ew, rh - 3, 6, 0x10FFFFFF);
            ItemStack stack = stackOf(e.item());
            g.renderItem(stack, ex + 4, y + 2);
            String name = stack.isEmpty() ? e.item() + " (introuvable)" : stack.getHoverName().getString();
            Component when = Ui.modernBold(e.skin() ? "Au dépeçage" : "À la mort");
            int ww = font.width(when) + 14, wx = ex + ew - 22 - ww;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, name, wx - ex - 28)), ex + 24, ty(y + 2, 16), Ui.TEXT, false);
            boolean wh = SystemsScreen.in(hx, hy, wx, y + 3, ww, 14);
            pill(g, when, wx, y + 3, ww, 14, e.skin() ? (wh ? 0xFFE0956A : 0xFFD08A3A) : (wh ? 0x38FFFFFF : 0x24FFFFFF),
                    e.skin() ? 0xFF111111 : Ui.TEXT);
            vis(new Hit(wx, y + 3, ww, 14, () -> editDrop(l, idx, new Butin.Drop(e.item(), e.min(), e.max(), e.chance(), !e.skin()))));
            int xb = ex + ew - 18;
            boolean xh = SystemsScreen.in(hx, hy, xb, y + 3, 14, 14);
            Ui.smoothRound(g, xb, y + 3, 14, 14, 4, xh ? 0xFFB83A3F : 0x22FFFFFF);
            g.drawString(font, Ui.modern("×"), xb + 4, ty(y + 3, 14), 0xFFFFFFFF, false);
            vis(new Hit(xb, y + 3, 14, 14, () -> editDrop(l, idx, null)));
            int sy = y + 18, sq = (ew - 16) / 3;
            stepper(g, "Minimum", String.valueOf(e.min()), ex + 4, sy, sq, hx, hy, delta -> {
                int min = Math.max(1, Math.min(Butin.COUNT_MAX, e.min() + delta));
                editDrop(l, idx, new Butin.Drop(e.item(), min, Math.max(min, e.max()), e.chance(), e.skin()));
            });
            stepper(g, "Maximum", String.valueOf(e.max()), ex + 8 + sq, sy, sq, hx, hy, delta -> {
                int max = Math.max(1, Math.min(Butin.COUNT_MAX, e.max() + delta));
                editDrop(l, idx, new Butin.Drop(e.item(), Math.min(e.min(), max), max, e.chance(), e.skin()));
            });
            stepper(g, "Chance", e.chance() + " %", ex + 12 + 2 * sq, sy, sq, hx, hy, delta -> {
                int step = Math.abs(delta) >= 10 ? 10 : 5;
                int chance = Math.max(1, Math.min(100, (e.chance() == 1 && delta > 0 ? 0 : e.chance()) + Integer.signum(delta) * step));
                editDrop(l, idx, new Butin.Drop(e.item(), e.min(), e.max(), chance, e.skin()));
            });
            y += rh + 2;
        }
        List<String[]> list = new ArrayList<>();
        if (l.drops().size() < Butin.MAX_DROPS) list.add(new String[] {"+ Ajouter un item", "#ajouter"});
        if (state.getBoolean("ButinPropre")) list.add(new String[] {"Butin de base", "butin_base"});
        y = buttons(g, ex, y, ew, hx, hy, list, a -> {
            pickingItem = true;
            pickScroll = 0;
            pickQuery = null;
            search.setValue("");
            search.focused = true;
            nameField.focused = false;
        });
        return hint(g, "« À la mort » : tombe au sol quand il meurt. « Au dépeçage » : si le mini-jeu est réussi.", ex, y, ew);
    }

    private static ItemStack stackOf(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.get(rl);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    private List<ResourceLocation> pickList() {
        String q = search.value().toLowerCase(Locale.ROOT).strip();
        if (q.equals(pickQuery)) return pickList;
        pickQuery = q;
        List<ResourceLocation> mod = new ArrayList<>(), other = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) continue;
            ResourceLocation rl = BuiltInRegistries.ITEM.getKey(item);
            String name = new ItemStack(item).getHoverName().getString().toLowerCase(Locale.ROOT);
            if (!q.isEmpty() && !name.contains(q) && !rl.getPath().contains(q)) continue;
            (rl.getNamespace().equals(fr.pandoramc.PandoraMC.MODID) ? mod : other).add(rl);
        }
        mod.addAll(other);
        pickList = mod;
        return pickList;
    }

    /** Choix d'un item : il rejoint le butin de ce bandit (au dépeçage par défaut). */
    private void renderItemPicker(GuiGraphics g, int mx, int my) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(x0(), y0(), x0() + W(), y0() + H(), 0x80000000);
        int w = Math.min(W() - 40, 300), h = Math.min(H() - 30, 220), x = (width - w) / 2, y = (height - h) / 2;
        hits.add(new Hit(0, 0, width, height, () -> pickingItem = false));
        Ui.smoothRound(g, x, y, w, h, 8, 0xF61B1D22);
        hits.add(new Hit(x, y, w, h, () -> {}));
        g.drawString(font, Ui.modernBold("Ajouter au butin"), x + 8, ty(y + 5, 16), Ui.TEXT, false);
        int sw = 90, sx = x + w - sw - 60;
        Ui.smoothRound(g, sx, y + 5, sw, 16, 5, 0x1FFFFFFF);
        search.render(g, font, sx + 6, ty(y + 5, 16), sw - 12, Ui.TEXT, false);
        Component ok = Ui.modernBold("Fermer");
        int ow = font.width(ok) + 18, ox = x + w - ow - 6;
        pill(g, ok, ox, y + 5, ow, 16, 0xFFE6E6E6, 0xFF111111);
        hits.add(new Hit(ox, y + 5, ow, 16, () -> pickingItem = false));
        g.fill(x, y + 25, x + w, y + 26, 0x18FFFFFF);
        List<ResourceLocation> list = pickList();
        int cell = 22, cols = (w - 12) / cell, gx = x + 6 + ((w - 12) - cols * cell) / 2, gy = y + 30;
        int viewH = h - 34;
        g.enableScissor(x, gy, x + w, gy + viewH);
        ItemStack hoverStack = ItemStack.EMPTY;
        for (int i = 0; i < list.size(); i++) {
            int cx = gx + (i % cols) * cell, cy = gy + (i / cols) * cell - pickScroll;
            if (cy + cell < gy || cy > gy + viewH) continue;
            ResourceLocation rl = list.get(i);
            ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(rl));
            boolean hv = SystemsScreen.in(mx, my, cx, cy, cell - 2, cell - 2) && my >= gy && my < gy + viewH;
            Ui.smoothRound(g, cx, cy, cell - 2, cell - 2, 4, hv ? 0x22FFFFFF : 0x0EFFFFFF);
            g.renderItem(stack, cx + 2, cy + 2);
            if (hv) hoverStack = stack;
            if (cy >= gy - 2 && cy + cell <= gy + viewH + 2) {
                String key = rl.toString();
                hits.add(new Hit(cx, cy, cell - 2, cell - 2, () -> {
                    Butin.Entry l = loot();
                    if (l.drops().size() < Butin.MAX_DROPS) editDrop(l, l.drops().size(), new Butin.Drop(key, 1, 1, 100, true));
                    pickingItem = false;
                }));
            }
        }
        g.disableScissor();
        int rows = (list.size() + cols - 1) / cols;
        pickMax = Math.max(0, rows * cell - viewH);
        if (list.isEmpty()) g.drawCenteredString(font, Ui.modern("Rien ne correspond"), x + w / 2, gy + 20, 0xFF8E9298);
        if (!hoverStack.isEmpty()) g.renderTooltip(font, hoverStack, mx, my);
        g.pose().popPose();
    }

    // ---- Zone et réapparition ----

    private int tabZone(GuiGraphics g, int ex, int y, int ew, int hx, int hy) {
        y = title(g, "Zone de déplacement", ex, y);
        int half = (ew - 4) / 2;
        int radius = state.getInt("Rayon");
        stepper(g, "Rayon autour de sa place", radius == 0 ? "Reste à sa place" : radius + " blocs", ex, y, half, hx, hy,
                d -> send("rayon", Math.max(0, Math.min(128, radius + d)), ""));
        String centre = state.getInt("X") + ", " + state.getInt("Y") + ", " + state.getInt("Z");
        label(g, "Sa place (centre)", ex + half + 4, y);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, centre, half)), ex + half + 4, ty(y + 10, 16), Ui.TEXT, false);
        y += 32;
        y = buttons(g, ex, y, ew, hx, hy, List.of(new String[] {"Sa place = ma position", "centre_ici"},
                new String[] {"Sa place = où il est", "centre_bandit"}), a -> {});
        y = hint(g, "Il se promène dans ce rayon, revient à sa place après un combat, et y réapparaît.", ex, y, ew);

        y = title(g, "Réapparition", ex, y + 4);
        boolean respawn = state.getBoolean("Reapparait");
        y = toggle(g, hx, hy, ex, y, half, "Réapparaît après sa mort", respawn, () -> send("reapparait", respawn ? 0 : 1, ""));
        if (respawn) {
            int delay = state.getInt("Delai");
            stepper(g, "Délai", delay >= 60 ? delay / 60 + " min " + (delay % 60 > 0 ? delay % 60 + " s" : "") : delay + " s", ex, y, half, hx, hy,
                    d -> send("delai", Math.max(1, delay + (Math.abs(d) >= 10 ? Integer.signum(d) * 60 : d * 5)), ""));
            y += 32;
            y = hint(g, "Même équipement, mêmes réglages, même place. Maj + clic : par minute.", ex, y, ew);
        }
        return y;
    }

    // ---- Factions ----

    private int tabFactions(GuiGraphics g, int ex, int y, int ew, int hx, int hy) {
        int half = (ew - 4) / 2;
        y = title(g, "Monstres", ex, y);
        boolean mobs = state.getBoolean("Mobs");
        y = toggle(g, hx, hy, ex, y, half, "Attaqué par les mobs", mobs, () -> send("mobs", mobs ? 0 : 1, ""));
        y = hint(g, mobs ? "Les monstres hostiles l'attaquent, et il attaque ceux qu'il voit."
                : "Les monstres l'ignorent (il se défend quand même si on le frappe).", ex, y, ew);
        y = title(g, "Factions qu'il épargne", ex, y + 4);
        ListTag factions = state.getList("Factions", Tag.TAG_COMPOUND);
        List<String> spared = new ArrayList<>();
        ListTag sp = state.getList("Epargne", Tag.TAG_STRING);
        for (int i = 0; i < sp.size(); i++) spared.add(sp.getString(i));
        if (factions.isEmpty()) y = hint(g, "Aucune faction pour l'instant (une faction = un générateur posé).", ex, y, ew);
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
            vis(new Hit(fx, fy, half, 16, () -> send("epargne", on ? 0 : 1, key)));
        }
        y += ((factions.size() + 1) / 2) * 18 + 2;
        return hint(g, "Épargnée : il n'attaque ni ses membres ni ses PNJ marchands, et eux ne l'attaquent pas.", ex, y, ew);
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
        vis(new Hit(x, y, w, 16, flip));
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
        vis(new Hit(x, y, 16, h, () -> step.apply(hasShiftDown() ? -10 : -1)));
        vis(new Hit(x + w - 16, y, 16, h, () -> step.apply(hasShiftDown() ? 10 : 1)));
    }

    private void vis(Hit hit) {
        vis(bodyTop(), y0() + H() - 4, hit);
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
        if (nameField.focused) {
            nameField.focused = false;
            if (!nameField.value().equals(state.getString("Nom"))) send("nom", 0, nameField.value());
        }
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
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (pickingItem) {
            if (key == 256) {
                pickingItem = false;
                return true;
            }
            search.focused = true;
            search.keyPressed(key);
            return true;
        }
        if (nameField.focused) {
            if (key == 256) {
                nameField.focused = false;
                nameField.setValue(state.getString("Nom"));
                return true;
            }
            nameField.keyPressed(key);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (pickingItem) {
            if (search.charTyped(c)) {
                pickScroll = 0;
            }
            return true;
        }
        return nameField.charTyped(c) || super.charTyped(c, modifiers);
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
        if (pickingItem) {
            pickScroll = Math.max(0, Math.min(pickMax, pickScroll - (int) Math.round(scrollY * 22)));
            return true;
        }
        int view = pickingGun ? H() - HEAD - 5 : y0() + H() - 4 - bodyTop();
        scroll = Math.max(0, Math.min(Math.max(0, contentH - view), scroll - (int) Math.round(scrollY * 18)));
        return true;
    }
}
