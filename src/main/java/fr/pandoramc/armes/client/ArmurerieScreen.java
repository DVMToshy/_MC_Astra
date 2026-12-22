package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.armes.Armurerie;
import fr.pandoramc.armes.Armurerie.Craft;
import fr.pandoramc.armes.Armurerie.Part;
import fr.pandoramc.armes.ArmurierBlock;
import fr.pandoramc.armes.Montage;
import fr.pandoramc.armes.Tacz;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Établi d'armurier, vu de dessus. 1) À gauche, le livre des plans appris (sommaire, puis la recette choisie et ses
 * ingrédients) ; à droite, sur le tapis, l'arme (transparente tant qu'il manque des ingrédients). 2) Montage pièce par pièce : les pièces
 * (découpées dans le modèle 3D de l'arme) sont éparpillées sur l'établi ; on les glisse une à une sur la silhouette,
 * dans l'ordre, et certaines demandent un serrage au bon moment.
 */
public class ArmurerieScreen extends Screen {
    private final BlockPos pos;
    private List<Craft> crafts = List.of();
    private int page;
    private Craft craft;
    private boolean montage;
    private int partScroll;
    private long turnedAt;
    private int turnDir;

    // aperçu
    private float yaw = 0, pitch = 0;
    private boolean rotating, touched;
    private double lastX, lastY;

    // montage
    private Object model;
    private final List<Set<String>> bones = new ArrayList<>();
    private final List<Set<String>> others = new ArrayList<>();
    private float[] gunBox;
    private float[][] boxes;
    private float[][] homes; // x, y, angle, échelle
    private boolean[] thin = new boolean[0];
    private int[] slots = new int[0];
    private boolean[] placed = new boolean[0];
    private int[] serrages = new int[0];
    /** Pièces mal posées pendant ce montage (mauvais endroit ou mauvais ordre) : chacune baisse les chances. */
    private int erreurs;
    private int drag = -1;
    private float dragX, dragY;
    private int shake = -1;
    private long shakeAt, placedAt;
    private int lastPlaced = -1;
    private int lock = -1;
    private long lockStart;
    private float lockC, lockW, lockSpeed;
    private boolean waiting, sentFinish;
    private String msg = "";
    private boolean msgBad;
    private long msgAt;
    private Armurerie.ResultPayload result;
    private float scale;
    private float gcx, gcy;

    /** Début de la scène finale (0 = pas en cours), et la vue à remettre après. */
    private long sceneAt;
    private CameraType camera;
    private float sceneYaw, scenePitch;

    private int x0, y0, w, h;

    public ArmurerieScreen(BlockPos pos) {
        super(Component.literal("Établi d'armurier"));
        this.pos = pos;
    }

    @Override
    protected void init() {
        // l'établi vu de dessus (texture 320×180) : on garde ses proportions
        w = Math.min(width - 16, 520);
        h = Math.round(w * 180F / 320F);
        if (h > height - 16) {
            h = height - 16;
            w = Math.round(h * 320F / 180F);
        }
        x0 = (width - w) / 2;
        y0 = (height - h) / 2;
        fonds();
        refresh();
        if (montage) layout();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Les crafts ou les plans appris ont changé (envoi du serveur). */
    public void refresh() {
        List<Craft> list = new ArrayList<>();
        if (minecraft != null && minecraft.player != null)
            for (Craft c : Armurerie.state().crafts()) if (Armurerie.knows(minecraft.player, c)) list.add(c);
        // d'abord ce qui se monte sur cette table
        list.sort(Comparator.comparing(c -> !ici(c)));
        crafts = list;
        if (craft != null) {
            Craft now = Armurerie.craft(craft.id());
            if (now == null || !list.contains(now)) {
                craft = null;
                quitter();
            } else if (!now.equals(craft)) {
                craft = now;
                if (montage && result == null) quitter();
            }
        }
        if (craft != null) page = Math.max(0, list.indexOf(craft));
        page = Math.max(0, Math.min(page, list.size() - 1));
        if (!montage) craft = list.isEmpty() ? null : list.get(page);
    }

    /** Cette arme se monte-t-elle sur la table ouverte ? */
    private boolean ici(Craft c) {
        return minecraft.level == null || c.surTable(ArmurierBlock.id(minecraft.level.getBlockState(pos).getBlock()));
    }

    /** Réponse du serveur. */
    public void result(Armurerie.ResultPayload p) {
        waiting = false;
        if (p.kind() == 1) return;
        if (p.kind() == 0) {
            say(p.text(), true);
            sentFinish = false;
            quitter();
            return;
        }
        result = p;
    }

    // ---- ce que voient les autres (et nous à la fin) ----

    private void geste(int geste, int piece) {
        PacketDistributor.sendToServer(new Montage.GestePayload(geste, piece));
    }

    /** Montage abandonné ou fini : l'arme n'est plus sur l'établi. */
    private void quitter() {
        finScene();
        waiting = false;
        if (!montage) return;
        montage = false;
        geste(Montage.FIN, -1);
    }

    /** Toutes les pièces sont posées : on se voit de l'extérieur vérifier l'arme, puis le résultat tombe. */
    private void scene() {
        sceneAt = Util.getMillis();
        camera = minecraft.options.getCameraType();
        sceneYaw = minecraft.player.getYRot();
        scenePitch = minecraft.player.getXRot();
        minecraft.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        tourner(sceneYaw + 48, 24);
        geste(Montage.FINAL, -1);
    }

    private void tourner(float yaw, float pitch) {
        minecraft.player.setYRot(yaw);
        minecraft.player.setXRot(pitch);
        minecraft.player.yRotO = yaw;
        minecraft.player.xRotO = pitch;
    }

    private void finScene() {
        if (sceneAt == 0) return;
        sceneAt = 0;
        minecraft.options.setCameraType(camera);
        if (minecraft.player != null) tourner(sceneYaw, scenePitch);
    }

    @Override
    public void tick() {
        super.tick();
        if (sceneAt == 0 || Util.getMillis() - sceneAt < MontageClient.FINAL_MS) return;
        finScene();
        sentFinish = true;
        PacketDistributor.sendToServer(new Armurerie.AssemblePayload(craft.id(), pos, 1, slotList(), serrageList(), erreurs));
    }

    @Override
    public void removed() {
        super.removed();
        quitter();
    }

    private void say(String text, boolean bad) {
        msg = text;
        msgBad = bad;
        msgAt = Util.getMillis();
    }

    // ---- inventaire ----

    private Inventory inv() {
        return minecraft.player.getInventory();
    }

    /** Pour chaque pièce, la case d'inventaire au meilleur état encore libre (-1 si aucune). */
    private int[] pick(Craft c) {
        int[] out = new int[c.parts().size()];
        Map<Integer, Integer> used = new HashMap<>();
        for (int i = 0; i < out.length; i++) {
            int best = -1;
            for (int s = 0; s < 36; s++) {
                ItemStack st = inv().getItem(s);
                if (st.isEmpty() || !Armurerie.itemId(st).equals(c.parts().get(i).item())) continue;
                if (used.getOrDefault(s, 0) >= st.getCount()) continue;
                if (best < 0 || Armurerie.mod(Armurerie.etat(st)) > Armurerie.mod(Armurerie.etat(inv().getItem(best)))) best = s;
            }
            out[i] = best;
            if (best >= 0) used.merge(best, 1, Integer::sum);
        }
        return out;
    }

    private int[] etats(int[] picked) {
        int[] e = new int[picked.length];
        for (int i = 0; i < e.length; i++) e[i] = picked[i] < 0 ? 1 : Armurerie.etat(inv().getItem(picked[i]));
        return e;
    }

    private int estimate(Craft c) {
        return Armurerie.taux(c, etats(pick(c)));
    }

    private int liveTaux() {
        int[] e = etats(slots);
        int t = craft.base() + erreurs * Armurerie.mod(Armurerie.MOD_ERREUR);
        for (int i = 0; i < e.length; i++) {
            if (!placed[i]) continue;
            t += Armurerie.mod(e[i]);
            if (craft.parts().get(i).serrage() && serrages[i] == 2) t += Armurerie.mod(Armurerie.MOD_PARFAIT);
            if (craft.parts().get(i).serrage() && serrages[i] == 3) t += Armurerie.mod(Armurerie.MOD_RATE);
        }
        return Math.max(0, Math.min(100, t));
    }

    // ---- géométrie ----

    /** Fond de l'interface : le dessus de l'établi ouvert (livre, puis montage). */
    private ResourceLocation fond, fondMontage;

    /** Texture assortie au bloc : etabli_d_armes_bois → etabli_bois.png ; un établi sans fond à lui prend celui d'origine. */
    private void fonds() {
        String nom = minecraft.level == null ? "etabli"
                : BuiltInRegistries.BLOCK.getKey(minecraft.level.getBlockState(pos).getBlock()).getPath().replace("etabli_d_armes", "etabli");
        fond = texture(nom);
        fondMontage = texture(nom + "_montage");
        if (minecraft.getResourceManager().getResource(fond).isEmpty()) fond = texture("etabli");
        if (minecraft.getResourceManager().getResource(fondMontage).isEmpty()) fondMontage = texture("etabli_montage");
    }

    private static ResourceLocation texture(String nom) {
        return ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/armes/" + nom + ".png");
    }

    /** Point (x, y) de la texture de l'établi (320×180) à l'écran. */
    private int tx(float u) {
        return x0 + Math.round(u * w / 320F);
    }

    private int ty(float v) {
        return y0 + Math.round(v * h / 180F);
    }

    /** Le livre ouvert, posé à gauche de l'établi : x, y, largeur, hauteur (deux pages). */
    private int[] book() {
        return new int[]{tx(8), ty(10), tx(168) - tx(8), ty(150) - ty(10)};
    }

    /** Le tapis bleu à droite (partie quadrillée) : c'est là que l'arme est posée. */
    private int[] matArea() {
        return new int[]{tx(193), ty(19), tx(303) - tx(193), ty(143) - ty(19)};
    }

    /** « Voir le plan », en haut du tapis. */
    private int[] planButton() {
        int[] m = matArea();
        int bw = Math.min(90, m[2] - 16);
        return new int[]{m[0] + (m[2] - bw) / 2, m[1] + 3, bw, 15};
    }

    private int[] openButton() {
        int[] m = matArea();
        return new int[]{m[0] + 8, m[1] + m[3] - 26, m[2] - 16, 18};
    }

    /** Flèches du sommaire (page de gauche). */
    private int[] arrow(int dir) {
        int[] b = book();
        return dir < 0 ? new int[]{b[0] + 8, b[1] + b[3] - 22, 16, 14} : new int[]{b[0] + b[2] / 2 - 24, b[1] + b[3] - 22, 16, 14};
    }

    private int sommaireRows() {
        return Math.max(1, (book()[3] - 30 - 28) / 15);
    }

    private int[] sommaireRow(int k) {
        int[] b = book();
        return new int[]{b[0] + 6, b[1] + 27 + k * 15, b[2] / 2 - 14, 14};
    }

    private int ingredientRows() {
        return Math.max(1, (book()[3] - 54 - 8) / 15);
    }

    /** Montage : la bâche étalée sur l'établi (texture etabli_montage). */
    private int[] mat() {
        return new int[]{tx(8), ty(23), tx(239) - tx(8), ty(156) - ty(23)};
    }

    private int[] backButton() {
        return new int[]{x0 + w - 8 - 64, y0 + Math.max(2, (ty(21) - y0 - 18) / 2), 64, 18};
    }

    /** Note scotchée à droite de la bâche : chances et ordre de montage. */
    private int[] sideNote() {
        return new int[]{tx(248), ty(26), tx(314) - tx(248), ty(152) - ty(26)};
    }

    // ---- livre ----

    private void turn(int dir) {
        select(page + dir);
    }

    private void select(int np) {
        np = Math.max(0, Math.min(crafts.size() - 1, np));
        if (np == page) return;
        int dir = np > page ? 1 : -1;
        page = np;
        craft = crafts.get(page);
        partScroll = 0;
        touched = false;
        turnedAt = Util.getMillis();
        turnDir = dir;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F, 1.0F));
    }

    /** Ingrédients d'un craft regroupés par item (dans l'ordre des pièces) → noms des pièces qui les demandent. */
    private static Map<String, List<String>> groups(Craft c) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (Part p : c.parts()) out.computeIfAbsent(p.item(), k -> new ArrayList<>()).add(p.nom());
        return out;
    }

    private void renderBook(GuiGraphics g, int mx, int my, float pt) {
        // l'établi vu de dessus
        g.blit(fond, x0, y0, w, h, 0, 0, 320, 180, 320, 180);
        int[] b = book();
        int half = b[2] / 2;
        // le livre posé dessus (ombre, couverture, deux pages)
        g.fill(b[0] - 2, b[1] + 3, b[0] + b[2] + 6, b[1] + b[3] + 7, 0x40000000);
        // carnet de terrain : couverture en carton usé, dos rafistolé au ruban adhésif
        g.fill(b[0] - 4, b[1] - 3, b[0] + b[2] + 4, b[1] + b[3] + 3, 0xFF4A3826);
        g.fill(b[0] - 4, b[1] - 3, b[0] + b[2] + 4, b[1] - 2, 0xFF6A5238);
        g.fill(b[0] - 3, b[1] + b[3] + 1, b[0] + 6, b[1] + b[3] + 3, 0xFF33261A);
        Pages.paper(g, b[0], b[1], half, b[3], 1);
        Pages.paper(g, b[0] + half, b[1], half, b[3], -1);
        g.fill(b[0] + half - 1, b[1] + 2, b[0] + half + 1, b[1] + b[3] - 2, 0x40000000);
        Pages.tape(g, b[0] + half - 5, b[1] - 6, 10, 14);
        Pages.tape(g, b[0] + half - 5, b[1] + b[3] - 8, 10, 14);
        // page de gauche : le sommaire des plans appris
        int lx = b[0] + 10, lw = half - 18;
        g.drawString(font, Pages.handBig(crafts.size() > 1 ? "Plans appris" : "Plan appris"), lx, b[1] + 5, Pages.INK, false);
        int per = sommaireRows(), first = page / per * per;
        for (int k = 0; k < per && first + k < crafts.size(); k++) {
            int[] r = sommaireRow(k);
            boolean sel = first + k == page, hov = ArmurerieClient.in(mx, my, r[0], r[1], r[2], r[3]);
            if (hov && !sel) g.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], 0x0F33281D);
            String n = Pages.fitHand(font, crafts.get(first + k).nom(), lw - 8);
            g.drawString(font, Pages.hand(n), lx, r[1] + 3, !ici(crafts.get(first + k)) ? 0xFF9A8B70 : sel ? Pages.INK : Pages.MUTED, false);
            // le plan choisi est entouré au crayon
            if (sel) {
                int nw = font.width(Pages.hand(n));
                g.fill(lx - 3, r[1] + r[3] - 1, lx + nw + 4, r[1] + r[3], 0xB0A33A24);
                g.fill(lx - 3, r[1] + 1, lx - 2, r[1] + r[3], 0xB0A33A24);
            }
        }
        int pages = (crafts.size() + per - 1) / per, cur = page / per;
        int[] pa = arrow(-1), na = arrow(1);
        boolean hasPrev = cur > 0, hasNext = cur < pages - 1;
        g.drawString(font, Ui.modernBold("‹"), pa[0] + 5, pa[1] + 3, hasPrev ? (ArmurerieClient.in(mx, my, pa[0], pa[1], pa[2], pa[3]) ? Pages.INK : Pages.MUTED) : 0x40000000, false);
        g.drawString(font, Ui.modernBold("›"), na[0] + 6, na[1] + 3, hasNext ? (ArmurerieClient.in(mx, my, na[0], na[1], na[2], na[3]) ? Pages.INK : Pages.MUTED) : 0x40000000, false);
        Component pg = Pages.hand((cur + 1) + " / " + pages);
        g.drawString(font, pg, b[0] + half / 2 - font.width(pg) / 2, pa[1] + 3, Pages.MUTED, false);
        // page de droite : la recette choisie
        Craft c = craft;
        int rx = b[0] + half + 10, rw = half - 18;
        g.drawString(font, Pages.handBig(Pages.fitHand(font, c.nom(), rw)), rx, b[1] + 5, Pages.INK, false);
        g.drawString(font, Pages.hand(Pages.fitHand(font, ArmurerieClient.gunName(c.gun()) + " · " + Pages.source(c), rw)), rx, b[1] + 24, Pages.MUTED, false);
        g.drawString(font, Pages.hand("Ingrédients :"), rx, b[1] + 40, Pages.INK, false);
        List<Map.Entry<String, List<String>>> gr = new ArrayList<>(groups(c).entrySet());
        int rows = ingredientRows();
        partScroll = Math.max(0, Math.min(partScroll, gr.size() - rows));
        List<String> hover = null;
        for (int k = 0; k < rows && k + partScroll < gr.size(); k++) {
            Map.Entry<String, List<String>> e = gr.get(k + partScroll);
            int need = e.getValue().size(), have = Pages.count(minecraft.player, e.getKey()), yy = b[1] + 54 + k * 15;
            boolean ok = have >= need;
            ItemStack ic = Pages.icon(e.getKey());
            ArmurerieClient.item(g, ic, rx, yy, 12);
            String cnt = Math.min(have, need) + "/" + need;
            int cw = font.width(Pages.hand(cnt));
            String line = (need > 1 ? need + " × " : "") + ic.getHoverName().getString();
            g.drawString(font, Pages.hand(Pages.fitHand(font, line, rw - 18 - cw)), rx + 15, yy + 2, ok ? Pages.INK : Pages.BAD, false);
            g.drawString(font, Pages.hand(cnt), rx + rw - cw, yy + 2, ok ? Pages.OK : Pages.BAD, false);
            if (ArmurerieClient.in(mx, my, rx, yy - 1, rw, 14)) hover = e.getValue();
        }
        if (gr.size() > rows) g.drawString(font, Pages.hand((partScroll + rows) + " / " + gr.size()), rx + rw - 24, b[1] + 40, Pages.MUTED, false);
        // petite animation de page tournée (page de droite)
        long since = Util.getMillis() - turnedAt;
        if (since < 220) {
            float k = since / 220F;
            int fw = Math.round(half * (1 - k));
            int fx = turnDir > 0 ? b[0] + half : b[0] + b[2] - fw;
            g.fill(fx, b[1] + 2, fx + fw, b[1] + b[3] - 2, Ui.alpha(0xD8CAA4, 0.85F * (1 - k)));
        }
        // à droite, sur le tapis : l'arme, transparente tant qu'elle ne peut pas être faite
        int miss = Pages.missing(minecraft.player, c);
        int[] m = matArea();
        if (!touched && !rotating) yaw = (float) Math.sin(Util.getMillis() / 1800.0) * 25;
        int gy = m[1] + Math.round(m[3] * 0.42F);
        g.fill(m[0] + m[2] / 6, gy + m[3] / 6, m[0] + m[2] * 5 / 6, gy + m[3] / 6 + 4, 0x30000000);
        g.enableScissor(m[0], m[1], m[0] + m[2], m[1] + m[3]);
        Pages.gun(g, c, m[0] + m[2] / 2F, gy, m[2] * 0.86F, m[3] * 0.5F, yaw, pitch, miss > 0 || !ici(c) ? 0.45F : 1);
        g.disableScissor();
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        int t = estimate(c);
        String state = miss > 0 ? (miss == 1 ? "Il manque 1 ingrédient" : "Il manque " + miss + " ingrédients") : "Chances : " + t + " %";
        Component st = Ui.modernBold(state);
        int[] ob = openButton();
        boolean ici = ici(c), pret = ici && miss == 0;
        // pas la bonne table : la recette et l'arme passent sous un voile gris
        if (!ici) {
            g.fill(b[0] + half + 1, b[1], b[0] + b[2], b[1] + b[3], 0x9A8F8C84);
            g.fill(m[0] - 6, m[1] - 6, m[0] + m[2] + 6, m[1] + m[3] + 6, 0x8C7E7E7C);
        }
        if (ici) g.drawString(font, st, m[0] + (m[2] - font.width(st)) / 2, ob[1] - 13, miss > 0 ? Pages.CHALK_BAD : Pages.CHALK_OK, true);
        else {
            // un petit mot scotché : les tables qui conviennent, une par ligne
            List<String> lignes = new ArrayList<>(List.of("Se monte sur :"));
            for (String t2 : c.tables()) lignes.add(ArmurierBlock.nom(t2));
            if (lignes.size() > 4) {
                int reste = lignes.size() - 3;
                lignes = new ArrayList<>(lignes.subList(0, 3));
                lignes.add("et " + reste + " autres");
            }
            int nh = 28 + lignes.size() * 10, ny = ob[1] - 6 - nh;
            Pages.note(g, m[0] + 6, ny, m[2] - 12, nh);
            Component non = Pages.handBig("Pas sur cette table");
            g.drawString(font, non, m[0] + (m[2] - font.width(non)) / 2, ny + 3, Pages.BAD, false);
            for (int k = 0; k < lignes.size(); k++) {
                Component l = Pages.hand(Pages.fitHand(font, lignes.get(k), m[2] - 24));
                g.drawString(font, l, m[0] + (m[2] - font.width(l)) / 2, ny + 22 + k * 10, k == 0 ? Pages.MUTED : Pages.INK, false);
            }
        }
        int[] vp = planButton();
        Pages.plate(g, font, "Voir le plan", vp[0], vp[1], vp[2], vp[3], ArmurerieClient.in(mx, my, vp[0], vp[1], vp[2], vp[3]), false, true);
        Pages.plate(g, font, "Monter l'arme", ob[0], ob[1], ob[2], ob[3], pret && ArmurerieClient.in(mx, my, ob[0], ob[1], ob[2], ob[3]), true, pret);
        if (hover != null) {
            Component tip = Pages.hand(Pages.fitHand(font, "Pour : " + String.join(", ", hover), w - 40));
            int tw = font.width(tip) + 10, tx = Math.min(mx + 8, x0 + w - tw - 4);
            Pages.paper(g, tx, my - 19, tw, 15, 0);
            g.drawString(font, tip, tx + 5, my - 15, Pages.INK, false);
        }
        g.pose().popPose();
        renderMsg(g);
    }

    private void renderMsg(GuiGraphics g) {
        if (msg.isEmpty() || Util.getMillis() - msgAt > 4500) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 450);
        Component c = Ui.modern(ArmurerieClient.fit(font, msg, w - 24));
        int tw = font.width(c) + 12;
        Pages.paper(g, x0 + (w - tw) / 2, y0 + h - 5, tw, 15, 0);
        g.drawString(font, c, x0 + (w - tw) / 2 + 6, y0 + h - 1, msgBad ? Pages.BAD : Pages.INK, false);
        g.pose().popPose();
    }

    // ---- montage : mise en place ----

    private void startMontage() {
        montage = true;
        slots = pick(craft);
        int n = craft.parts().size();
        placed = new boolean[n];
        serrages = new int[n];
        erreurs = 0;
        drag = -1;
        lock = -1;
        lastPlaced = -1;
        result = null;
        sentFinish = false;
        model = Tacz.loaded() ? TaczParts.modelFor(craft.gun()) : null;
        bones.clear();
        others.clear();
        for (Part p : craft.parts()) bones.add(new HashSet<>(p.os()));
        for (int i = 0; i < n; i++) others.add(model == null ? Set.of() : TaczParts.others(bones, i));
        layout();
        say(firstHint(), false);
        waiting = true;
        PacketDistributor.sendToServer(new Armurerie.AssemblePayload(craft.id(), pos, 0, slotList(), serrageList(), erreurs));
    }

    private String firstHint() {
        for (int i = 0; i < placed.length; i++) if (craft.parts().get(i).apres().isEmpty()) return "Commence par : " + craft.parts().get(i).nom().toLowerCase() + ".";
        return craft.difficile() ? "Remets chaque pièce à sa place, de mémoire." : "Glisse chaque pièce à sa place sur la silhouette.";
    }

    private boolean has3d(int i) {
        return model != null && boxes != null && boxes[i] != null;
    }

    /** Mesure les pièces, place l'arme au centre de l'établi et éparpille les pièces autour. */
    private void layout() {
        if (craft == null) return;
        int n = craft.parts().size();
        int[] m = mat();
        boxes = new float[n][];
        gunBox = null;
        if (model != null) {
            Set<String> all = new HashSet<>();
            for (Set<String> b : bones) all.addAll(b);
            float[] gb = TaczParts.boxOf(model, all, Set.of());
            if (gb[3] - gb[0] > 0) {
                gunBox = gb;
                for (int i = 0; i < n; i++) {
                    if (bones.get(i).isEmpty()) continue;
                    float[] b = TaczParts.boxOf(model, bones.get(i), others.get(i));
                    if (b[3] - b[0] > 0) boxes[i] = b;
                }
            }
        }
        gcx = m[0] + m[2] / 2F;
        gcy = m[1] + m[3] * 0.47F;
        if (gunBox != null) {
            float gw = gunBox[3] - gunBox[0], gh = gunBox[4] - gunBox[1];
            scale = Math.min(m[2] * 0.62F / gw, m[3] * 0.56F / gh);
        } else scale = 1;
        // éparpillées sur une ellipse autour de l'arme, un peu de travers
        homes = new float[n][];
        thin = new boolean[n];
        Random r = new Random(craft.id().hashCode());
        float start = r.nextFloat() * 6.28F;
        for (int i = 0; i < n; i++) {
            double a = start + i * Math.PI * 2 / n;
            float hx = gcx + (float) Math.cos(a) * m[2] * 0.42F, hy = gcy + (float) Math.sin(a) * m[3] * 0.4F;
            float k = 1;
            if (boxes[i] != null) {
                float pw = (boxes[i][3] - boxes[i][0]) * scale, ph = (boxes[i][4] - boxes[i][1]) * scale;
                float fit = Math.min(70 / Math.max(1, pw), 46 / Math.max(1, ph));
                k = Math.min(0.6F, fit);
                // pièce très fine (organes de visée…) : plus grande et bien droite, sinon on ne la voit pas
                if (Math.min(pw, ph) * k < 6) {
                    k = Math.min(fit, 1F);
                    thin[i] = true;
                }
            }
            homes[i] = new float[]{Math.max(m[0] + 20, Math.min(m[0] + m[2] - 20, hx)), Math.max(m[1] + 16, Math.min(m[1] + m[3] - 16, hy)),
                    thin[i] ? 0 : (r.nextFloat() - 0.5F) * 40, k};
        }
    }

    /** Centre de la pièce une fois en place. */
    private float[] target(int i) {
        if (boxes[i] != null && gunBox != null) {
            float cx = (boxes[i][0] + boxes[i][3]) / 2 - (gunBox[0] + gunBox[3]) / 2;
            float cy = (boxes[i][1] + boxes[i][4]) / 2 - (gunBox[1] + gunBox[4]) / 2;
            return new float[]{gcx + cx * scale, gcy + cy * scale};
        }
        // pièce sans morceau du modèle : petite case sous l'arme
        int k = 0, total = 0;
        for (int j = 0; j < placed.length; j++) if (boxes[j] == null) {
            if (j < i) k++;
            total++;
        }
        int[] m = mat();
        return new float[]{gcx + (k - (total - 1) / 2F) * 24, m[1] + m[3] - 16};
    }

    private float[] size(int i, float k) {
        if (boxes[i] == null) return new float[]{18 * k, 18 * k};
        return new float[]{(boxes[i][3] - boxes[i][0]) * scale * k, (boxes[i][4] - boxes[i][1]) * scale * k};
    }

    private List<Integer> missing(int i) {
        List<Integer> out = new ArrayList<>();
        for (int a : craft.parts().get(i).apres()) if (a < placed.length && !placed[a]) out.add(a);
        return out;
    }

    private boolean allPlaced() {
        for (boolean b : placed) if (!b) return false;
        return true;
    }

    private List<Integer> slotList() {
        List<Integer> l = new ArrayList<>();
        for (int s : slots) l.add(s);
        return l;
    }

    private List<Integer> serrageList() {
        List<Integer> l = new ArrayList<>();
        for (int s : serrages) l.add(s);
        return l;
    }

    // ---- dessin ----

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        if (sceneAt == 0) g.fill(0, 0, width, height, 0x88000000);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        if (minecraft.player == null || sceneAt != 0) return;
        if (crafts.isEmpty() || craft == null) g.blit(fond, x0, y0, w, h, 0, 0, 320, 180, 320, 180);
        if (crafts.isEmpty() || craft == null) {
            title(g, "Établi d'armurier", "");
            Component c = Ui.modern("Tu n'as encore appris aucun plan d'arme.");
            g.drawString(font, c, x0 + (w - font.width(c)) / 2, y0 + h / 2 - 4, Pages.CHALK, true);
            return;
        }
        if (montage) renderMontage(g, mx, my);
        else renderBook(g, mx, my, pt);
        if (result != null) renderResult(g, mx, my);
    }

    private void title(GuiGraphics g, String title, String sub) {
        int ty0 = y0 + Math.max(2, (ty(21) - y0 - 10) / 2);
        g.drawString(font, Ui.modernTitle(title), x0 + 12, ty0, Pages.CHALK, true);
        if (!sub.isEmpty()) g.drawString(font, Ui.modern(sub), x0 + 12 + font.width(Ui.modernTitle(title)) + 8, ty0 + 2, 0xFFB8AC90, true);
    }

    private void drawPiece(GuiGraphics g, int i, float cx, float cy, float k, float rot, float z, float alpha) {
        if (!has3d(i)) {
            int s = Math.round(18 * k);
            ItemStack st = slots[i] >= 0 ? inv().getItem(slots[i]) : ItemStack.EMPTY;
            g.pose().pushPose();
            g.pose().translate(0, 0, z);
            ArmurerieClient.item(g, st.isEmpty() ? Pages.icon(craft.parts().get(i).item()) : st, Math.round(cx - s / 2F), Math.round(cy - s / 2F), s);
            g.pose().popPose();
            return;
        }
        float[] b = boxes[i];
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(cx, cy, z);
        ps.mulPose(Axis.ZP.rotationDegrees(rot));
        float s = scale * k;
        ps.scale(s, s, s);
        ps.translate(-(b[0] + b[3]) / 2, -(b[1] + b[4]) / 2, -(b[2] + b[5]) / 2);
        g.flush();
        Lighting.setupFor3DItems();
        RenderSystem.enableDepthTest();
        TaczParts.draw(ps, g.bufferSource(), model, bones.get(i), others.get(i), 1, 1, 1, alpha);
        g.flush();
        ps.popPose();
    }

    private void renderMontage(GuiGraphics g, int mx, int my) {
        g.blit(fondMontage, x0, y0, w, h, 0, 0, 320, 180, 320, 180);
        int done = 0;
        for (boolean b : placed) if (b) done++;
        title(g, craft.nom(), done + " / " + placed.length + " pièces");
        int[] bb = backButton();
        boolean busy = waiting || lock >= 0 || result != null;
        Pages.plate(g, font, "Retour", bb[0], bb[1], bb[2], bb[3], !busy && ArmurerieClient.in(mx, my, bb[0], bb[1], bb[2], bb[3]), false, !busy);
        int[] m = mat();
        g.enableScissor(m[0], m[1], m[0] + m[2], m[1] + m[3]);
        // silhouette : l'arme montée, pâle et transparente (pas en montage difficile)
        boolean guide = !craft.difficile();
        if (gunBox != null && guide) {
            PoseStack ps = g.pose();
            ps.pushPose();
            ps.translate(gcx, gcy, 40);
            ps.scale(scale, scale, scale * 0.05F);
            ps.translate(-(gunBox[0] + gunBox[3]) / 2, -(gunBox[1] + gunBox[4]) / 2, -(gunBox[2] + gunBox[5]) / 2);
            Set<String> all = new HashSet<>();
            for (Set<String> b : bones) all.addAll(b);
            g.flush();
            Lighting.setupForFlatItems();
            TaczParts.draw(ps, g.bufferSource(), model, all, Set.of(), 0.75F, 0.85F, 1F, 0.22F);
            g.flush();
            ps.popPose();
        }
        for (int i = 0; i < placed.length; i++) {
            if (!guide || has3d(i) || placed[i]) continue;
            float[] t = target(i);
            Ui.smoothRound(g, Math.round(t[0]) - 11, Math.round(t[1]) - 11, 22, 22, 4, 0x26E6F0FF);
        }
        // pièces en place
        for (int i = 0; i < placed.length; i++) {
            if (!placed[i]) continue;
            float[] t = target(i);
            float pop = i == lastPlaced ? Math.max(0, 1 - (Util.getMillis() - placedAt) / 250F) * 0.06F : 0;
            drawPiece(g, i, t[0], t[1], 1 + pop, 0, 100, 1);
        }
        // pièces sur l'établi
        List<Integer> next = new ArrayList<>();
        for (int i = 0; i < placed.length; i++) if (!placed[i] && missing(i).isEmpty()) next.add(i);
        int hoverHome = drag < 0 && lock < 0 ? pieceAt(mx, my) : -1;
        for (int i = 0; i < placed.length; i++) {
            if (placed[i] || i == drag) continue;
            float[] hm = homes[i];
            float dx = 0;
            if (i == shake && Util.getMillis() - shakeAt < 400) {
                float tt = (Util.getMillis() - shakeAt) / 400F;
                dx = (float) Math.sin(tt * 30) * 4 * (1 - tt);
            }
            // posée à même la bâche, sans cadre ; un peu plus grosse au survol
            drawPiece(g, i, hm[0] + dx, hm[1], hm[3] * (i == hoverHome ? 1.08F : 1), hm[2], 160, 1);
        }
        // pièce tenue
        if (drag >= 0) {
            float[] t = target(drag);
            boolean near = Math.hypot(dragX - t[0], dragY - t[1]) < snapDist();
            if (guide && near && missing(drag).isEmpty()) {
                float[] sz = size(drag, 1);
                Ui.smoothRound(g, Math.round(t[0] - sz[0] / 2) - 3, Math.round(t[1] - sz[1] / 2) - 3, Math.round(sz[0]) + 6, Math.round(sz[1]) + 6, 5, 0x307FD18B);
            }
            drawPiece(g, drag, dragX, dragY, 1, 0, 260, 1);
        }
        g.disableScissor();
        // nom de la pièce survolée
        int hover = drag >= 0 ? drag : hoverHome;
        if (hover >= 0) {
            Part p = craft.parts().get(hover);
            ItemStack st = slots[hover] >= 0 ? inv().getItem(slots[hover]) : ItemStack.EMPTY;
            String txt = p.nom() + " · " + Armurerie.ETAT_NOMS[st.isEmpty() ? 1 : Armurerie.etat(st)] + (p.serrage() ? " · serrage" : "");
            g.pose().pushPose();
            g.pose().translate(0, 0, 400);
            Component c = Pages.hand(txt);
            int tw = font.width(c) + 10, tx = Math.min(mx + 8, x0 + w - tw - 4);
            Pages.paper(g, tx, my - 19, tw, 15, 0);
            g.drawString(font, c, tx + 5, my - 15, Pages.INK, false);
            g.pose().popPose();
        }
        // à droite : chances et ordre
        int[] sn = sideNote();
        Pages.note(g, sn[0], sn[1], sn[2], sn[3]);
        int rx = sn[0] + 7, rw = sn[2] - 12;
        int t = liveTaux();
        g.drawString(font, Pages.hand("Chances :"), rx, sn[1] + 6, Pages.MUTED, false);
        g.drawString(font, Pages.handBig(t + " %"), rx, sn[1] + 14, t >= 60 ? Pages.OK : t >= 35 ? 0xFF8A6A1E : Pages.BAD, false);
        int sy = sn[1] + 36;
        g.drawString(font, Pages.hand("Ordre :"), rx, sy, Pages.INK, false);
        int maxRows = (sn[1] + sn[3] - 4 - (sy + 11)) / 11;
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < placed.length; i++) if (placed[i]) order.add(i);
        order.addAll(next);
        for (int i = 0; i < placed.length; i++) if (!order.contains(i)) order.add(i);
        for (int k = 0; k < Math.min(maxRows, order.size()); k++) {
            int i = order.get(k);
            int col = placed[i] ? Pages.OK : next.contains(i) ? Pages.INK : 0xFF9A8B70;
            String mark = placed[i] ? (craft.parts().get(i).serrage() ? serrageMark(serrages[i]) : "✓ ") : "- ";
            g.drawString(font, Pages.hand(Pages.fitHand(font, mark + craft.parts().get(i).nom(), rw)), rx, sy + 11 + k * 11, col, false);
        }
        String text = !msg.isEmpty() && Util.getMillis() - msgAt < 5000 ? msg : "";
        g.drawString(font, Ui.modern(ArmurerieClient.fit(font, text, w - 24)), x0 + 12, ty(167), msgBad ? Pages.CHALK_BAD : Pages.CHALK, true);
        if (lock >= 0) renderLock(g, mx, my);
    }

    private static String serrageMark(int s) {
        return s == 2 ? "★ " : s == 3 ? "✗ " : "✓ ";
    }

    private float snapDist() {
        return Math.max(10, mat()[2] * 0.05F);
    }

    private int pieceAt(double mx, double my) {
        if (homes == null) return -1;
        for (int i = placed.length - 1; i >= 0; i--) {
            if (placed[i]) continue;
            float[] hm = homes[i], sz = size(i, hm[3]);
            float pw = Math.max(12, sz[0]), ph = Math.max(12, sz[1]);
            if (Math.abs(mx - hm[0]) <= pw / 2 && Math.abs(my - hm[1]) <= ph / 2) return i;
        }
        return -1;
    }

    // ---- serrage ----

    private float lockNeedle() {
        float t = (Util.getMillis() - lockStart) / 1000F;
        return (float) (Math.sin(t * lockSpeed * Math.PI - Math.PI / 2) + 1) / 2;
    }

    private void openLock(int i) {
        Random r = new Random();
        lock = i;
        geste(Montage.SERRAGE, i);
        lockStart = Util.getMillis();
        lockW = 0.16F + r.nextFloat() * 0.06F;
        lockC = 0.25F + r.nextFloat() * 0.5F;
        int n = 0;
        for (boolean b : placed) if (b) n++;
        lockSpeed = 0.9F + n * 0.04F;
    }

    private int[] lockCard() {
        int cw = 200, ch = 92;
        int[] m = mat();
        return new int[]{m[0] + (m[2] - cw) / 2, m[1] + (m[3] - ch) / 2, cw, ch};
    }

    private void renderLock(GuiGraphics g, int mx, int my) {
        int[] c = lockCard();
        g.pose().pushPose();
        g.pose().translate(0, 0, 500);
        Pages.note(g, c[0], c[1], c[2], c[3]);
        Component t = Pages.hand("Serrage : " + craft.parts().get(lock).nom().toLowerCase());
        g.drawString(font, t, c[0] + (c[2] - font.width(t)) / 2, c[1] + 8, Pages.INK, false);
        // jauge peinte à la main sur une plaque de métal
        int bx = c[0] + 14, bw = c[2] - 28, by = c[1] + 26;
        g.fill(bx - 1, by - 1, bx + bw + 1, by + 13, 0xFF1E1B18);
        g.fill(bx, by, bx + bw, by + 12, 0xFF4A4640);
        int zx = bx + Math.round((lockC - lockW / 2) * bw), zw = Math.round(lockW * bw);
        g.fill(zx, by, zx + zw, by + 12, 0xFF5E7A34);
        int px = bx + Math.round((lockC - lockW * 0.175F) * bw), pwid = Math.max(2, Math.round(lockW * 0.35F * bw));
        g.fill(px, by, px + pwid, by + 12, 0xFF9DBF5A);
        int nx = bx + Math.round(lockNeedle() * bw);
        g.fill(nx - 1, by - 4, nx + 1, by + 16, 0xFFD9C08A);
        Component s = Pages.hand("Serre quand l'aiguille est dans le vert.");
        g.drawString(font, s, c[0] + (c[2] - font.width(s)) / 2, c[1] + 44, Pages.MUTED, false);
        Pages.plate(g, font, "Serrer", c[0] + 14, c[1] + c[3] - 28, c[2] - 28, 18,
                ArmurerieClient.in(mx, my, c[0] + 14, c[1] + c[3] - 28, c[2] - 28, 18), true, true);
        g.pose().popPose();
    }

    private void hitLock() {
        if (lock < 0) return;
        float d = Math.abs(lockNeedle() - lockC);
        int v = d <= lockW * 0.175F ? 2 : d <= lockW / 2 ? 1 : 3;
        serrages[lock] = v;
        String nom = craft.parts().get(lock).nom().toLowerCase();
        lock = -1;
        geste(Montage.TRAVAIL, -1);
        if (v == 2) {
            say("Serrage parfait : " + nom + " bien en place.", false);
            minecraft.player.playSound(SoundEvents.ANVIL_PLACE, 0.25F, 1.8F);
        } else if (v == 1) {
            say("Serrage correct.", false);
            minecraft.player.playSound(SoundEvents.ARMOR_EQUIP_IRON.value(), 0.6F, 1.2F);
        } else {
            say("Serrage raté : " + nom + " a pris du jeu.", true);
            minecraft.player.playSound(SoundEvents.CHAIN_BREAK, 0.6F, 0.8F);
        }
        afterPlace();
    }

    private void afterPlace() {
        if (!allPlaced()) return;
        waiting = true;
        scene();
    }

    // ---- résultat ----

    private int[] resultCard() {
        int cw = Math.min(260, w - 40), ch = 110;
        return new int[]{x0 + (w - cw) / 2, y0 + (h - ch) / 2, cw, ch};
    }

    /** « Réessayer » seulement après un échec, et si on a encore toutes les pièces. */
    private int[] retryResult() {
        if (result == null || result.kind() == 2 || Pages.missing(minecraft.player, craft) > 0) return null;
        int[] c = resultCard();
        int bw = (c[2] - 30) / 2;
        return new int[]{c[0] + 12, c[1] + c[3] - 30, bw, 20};
    }

    private int[] backResult() {
        int[] c = resultCard();
        if (retryResult() == null) return new int[]{c[0] + 12, c[1] + c[3] - 30, c[2] - 24, 20};
        int bw = (c[2] - 30) / 2;
        return new int[]{c[0] + 18 + bw, c[1] + c[3] - 30, bw, 20};
    }

    private void renderResult(GuiGraphics g, int mx, int my) {
        int[] c = resultCard();
        g.pose().pushPose();
        g.pose().translate(0, 0, 600);
        g.fill(x0, y0, x0 + w, y0 + h, 0x60000000);
        Pages.note(g, c[0], c[1], c[2], c[3]);
        boolean ok = result.kind() == 2;
        g.drawString(font, Pages.handBig(ok ? "Arme assemblée" : "Montage raté"), c[0] + 12, c[1] + 6, ok ? Pages.OK : Pages.BAD, false);
        List<FormattedCharSequence> lines = font.split(Pages.hand(result.text()), c[2] - 24);
        for (int i = 0; i < Math.min(4, lines.size()); i++) g.drawString(font, lines.get(i), c[0] + 12, c[1] + 32 + i * 10, Pages.INK, false);
        int[] back = backResult(), retry = retryResult();
        if (retry != null) Pages.plate(g, font, "Réessayer", retry[0], retry[1], retry[2], retry[3], ArmurerieClient.in(mx, my, retry[0], retry[1], retry[2], retry[3]), false, true);
        Pages.plate(g, font, "Retour au livre", back[0], back[1], back[2], back[3], ArmurerieClient.in(mx, my, back[0], back[1], back[2], back[3]), true, true);
        g.pose().popPose();
    }

    // ---- souris ----

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 0.6F));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (crafts.isEmpty() || craft == null) return super.mouseClicked(mx, my, button);
        if (result != null) {
            int[] retry = retryResult(), back = backResult();
            if (retry != null && ArmurerieClient.in(mx, my, retry[0], retry[1], retry[2], retry[3])) {
                result = null;
                click();
                startMontage();
            } else if (ArmurerieClient.in(mx, my, back[0], back[1], back[2], back[3])) {
                result = null;
                montage = false;
                click();
            }
            return true;
        }
        if (!montage) return clickBook(mx, my, button);
        if (lock >= 0) {
            int[] c = lockCard();
            if (ArmurerieClient.in(mx, my, c[0], c[1], c[2], c[3])) hitLock();
            return true;
        }
        if (waiting) return true;
        int[] bb = backButton();
        if (ArmurerieClient.in(mx, my, bb[0], bb[1], bb[2], bb[3])) {
            quitter();
            click();
            return true;
        }
        int i = pieceAt(mx, my);
        if (i >= 0) {
            drag = i;
            dragX = (float) mx;
            dragY = (float) my;
            minecraft.player.playSound(SoundEvents.ARMOR_EQUIP_CHAIN.value(), 0.4F, 1.4F);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    private boolean clickBook(double mx, double my, int button) {
        int per = sommaireRows(), first = page / per * per;
        int[] pa = arrow(-1), na = arrow(1);
        if (ArmurerieClient.in(mx, my, pa[0], pa[1], pa[2], pa[3]) && first > 0) {
            select(first - per);
            return true;
        }
        if (ArmurerieClient.in(mx, my, na[0], na[1], na[2], na[3]) && first + per < crafts.size()) {
            select(first + per);
            return true;
        }
        for (int k = 0; k < per && first + k < crafts.size(); k++) {
            int[] r = sommaireRow(k);
            if (ArmurerieClient.in(mx, my, r[0], r[1], r[2], r[3])) {
                select(first + k);
                return true;
            }
        }
        int[] vp = planButton();
        if (ArmurerieClient.in(mx, my, vp[0], vp[1], vp[2], vp[3])) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F, 1.0F));
            minecraft.setScreen(new PlanScreen(craft.id(), this));
            return true;
        }
        int[] ob = openButton();
        if (ArmurerieClient.in(mx, my, ob[0], ob[1], ob[2], ob[3])) {
            if (!ici(craft)) {
                click();
                say(Armurerie.MAUVAISE_TABLE, true);
            } else if (Pages.missing(minecraft.player, craft) == 0) {
                click();
                startMontage();
            }
            return true;
        }
        int[] m = matArea();
        if (ArmurerieClient.in(mx, my, m[0], m[1], m[2], ob[1] - 16 - m[1])) {
            rotating = true;
            touched = true;
            lastX = mx;
            lastY = my;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (rotating) {
            yaw += (float) (mx - lastX) * 1.2F;
            pitch = Math.max(-80, Math.min(80, pitch + (float) (my - lastY) * 1.2F));
            lastX = mx;
            lastY = my;
            return true;
        }
        if (drag >= 0) {
            dragX = (float) mx;
            dragY = (float) my;
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        rotating = false;
        if (drag >= 0) {
            int i = drag;
            drag = -1;
            float[] t = target(i);
            double d = Math.hypot(mx - t[0], my - t[1]);
            if (d > snapDist()) {
                if (d < snapDist() * 4) erreurs = Math.min(Armurerie.MAX_ERREURS, erreurs + 1);
                if (d < snapDist() * 4) say(craft.difficile() ? "Ce n'est pas tout à fait là." : "Presque… ajuste mieux la pièce sur la silhouette.", false);
                return true;
            }
            List<Integer> miss = missing(i);
            if (!miss.isEmpty()) {
                List<String> names = new ArrayList<>();
                for (int a : miss) names.add(craft.parts().get(a).nom().toLowerCase());
                erreurs = Math.min(Armurerie.MAX_ERREURS, erreurs + 1);
                say("Pas encore : il faut d'abord " + String.join(", ", names) + ".", true);
                shake = i;
                shakeAt = Util.getMillis();
                minecraft.player.playSound(SoundEvents.CHAIN_HIT, 0.6F, 0.7F);
                return true;
            }
            placed[i] = true;
            lastPlaced = i;
            geste(Montage.POSE, i);
            placedAt = Util.getMillis();
            minecraft.player.playSound(SoundEvents.ARMOR_EQUIP_IRON.value(), 0.7F, 1.3F);
            if (craft.parts().get(i).serrage()) openLock(i);
            else {
                say(craft.parts().get(i).nom() + " en place.", false);
                afterPlace();
            }
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (lock >= 0 && (key == 32 || key == 257)) {
            hitLock();
            return true;
        }
        if (!montage && (key == 262 || key == 263 || key == 264 || key == 265)) {
            turn(key == 262 || key == 264 ? 1 : -1);
            return true;
        }
        if (key == 256 && (lock >= 0 || waiting)) return true;
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (!montage) {
            int[] b = book();
            if (mx >= b[0] + b[2] / 2 && mx < b[0] + b[2]) partScroll -= (int) Math.signum(sy);
            else if (mx < b[0] + b[2] / 2) turn(sy > 0 ? -1 : 1);
        }
        return true;
    }
}
