package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.armes.Armurerie;
import fr.pandoramc.armes.Armurerie.Craft;
import fr.pandoramc.armes.Armurerie.Part;
import fr.pandoramc.armes.PlanItem;
import fr.pandoramc.armes.Tacz;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Plan d'arme ouvert devant soi : une feuille bleue de dessin technique. L'arme est dessinée au trait, de profil, chaque
 * pièce porte un numéro, et la liste numérotée en bas de la feuille dit avec quoi la fabriquer. Tout tient sur la feuille.
 * Le bouton, sous la feuille, apprend le plan (il disparaît). Ouvert depuis un établi, il ramène à l'établi.
 */
public class PlanScreen extends Screen {
    private static final ResourceLocation FEUILLE = ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/armes/plan_bleu.png");
    /** Taches, plis, suie et ruban adhésif, posés par-dessus l'encre. */
    private static final ResourceLocation SALETE = ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/armes/plan_sale.png");
    private static final ResourceLocation DESSIN = ResourceLocation.fromNamespaceAndPath("pandoramc", "plan_arme_dessin");
    private static final int BLEU = 0xFF26425E, TRAIT = 0xFFDEE6E8, PALE = 0xFF9CB2C0;

    private final InteractionHand hand;
    /** Plan déjà appris consulté depuis un établi : son craft et l'écran où revenir (null = plan tenu en main). */
    private final String consulte;
    private final Screen parent;
    private final long openedAt = Util.getMillis();
    private int x0, y0, w, h;

    /** Le dessin en cours : le craft, sa zone à l'écran, et la place des numéros (null = pas de dessin au trait). */
    private Craft drawn;
    private int[] area;
    private float[][] anchors;
    private int[][] balloons;
    private boolean ready;

    public PlanScreen(InteractionHand hand) {
        super(Component.literal("Plan d'arme"));
        this.hand = hand;
        this.consulte = null;
        this.parent = null;
    }

    public PlanScreen(String craft, Screen parent) {
        super(Component.literal("Plan d'arme"));
        this.hand = InteractionHand.MAIN_HAND;
        this.consulte = craft;
        this.parent = parent;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    protected void init() {
        w = Math.min(width - 20, 440);
        h = Math.min(height - 44, 216);
        x0 = (width - w) / 2;
        y0 = (height - h - 26) / 2;
        drawn = null;
    }

    @Override
    public void removed() {
        minecraft.getTextureManager().release(DESSIN);
        drawn = null;
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private Craft craft() {
        if (minecraft == null || minecraft.player == null) return null;
        if (consulte != null) return Armurerie.craft(consulte);
        ItemStack s = minecraft.player.getItemInHand(hand);
        if (!(s.getItem() instanceof PlanItem)) return null;
        return Armurerie.craft(s.get(Armurerie.PLAN.get()));
    }

    private int[] learnButton() {
        int bw = Math.min(150, w);
        return new int[]{x0 + (w - bw) / 2, y0 + h + 6, bw, 20};
    }

    private static int rows(Craft c) {
        return (c.parts().size() + 1) / 2;
    }

    private static int rowH(Craft c) {
        return rows(c) > 6 ? 11 : 13;
    }

    private int listTop(Craft c) {
        return y0 + h - 12 - rows(c) * rowH(c);
    }

    // ---- dessin technique ----

    /** Trace l'arme à la taille exacte de sa zone (une seule fois, refait si le craft ou la fenêtre change). */
    private void prepare(Craft c) {
        drawn = c;
        ready = false;
        anchors = new float[c.parts().size()][];
        int top = y0 + 42;
        area = new int[]{x0 + 16, top, w - 32, Math.max(20, listTop(c) - 20 - top)};
        balloons = new int[c.parts().size()][];
        Object model = Tacz.loaded() ? TaczParts.modelFor(c.gun()) : null;
        if (model == null) return;
        List<Set<String>> bones = new ArrayList<>();
        for (Part p : c.parts()) bones.add(new HashSet<>(p.os()));
        int scale = Math.max(1, (int) minecraft.getWindow().getGuiScale());
        Dessin.Image img = Dessin.trace(TaczParts.faces(model, bones), c.parts().size(), area[2] * scale, area[3] * scale, Math.max(1, scale / 2));
        if (img == null) return;
        NativeImage ni = new NativeImage(img.w(), img.h(), false);
        // blanc partout : l'ordre des couleurs ne compte pas, seule la transparence change
        for (int y = 0; y < img.h(); y++) for (int x = 0; x < img.w(); x++) ni.setPixelRGBA(x, y, img.argb()[y * img.w() + x]);
        minecraft.getTextureManager().register(DESSIN, new DynamicTexture(ni));
        for (int i = 0; i < anchors.length; i++) {
            float[] a = img.anchors()[i];
            if (a != null) anchors[i] = new float[]{area[0] + a[0] / scale, area[1] + a[1] / scale};
        }
        placeBalloons();
        ready = true;
    }

    /** Numéros au-dessus ou au-dessous de l'arme, rangés de gauche à droite pour que les traits ne se croisent pas. */
    private void placeBalloons() {
        List<Integer> seen = new ArrayList<>();
        for (int i = 0; i < anchors.length; i++) if (anchors[i] != null) seen.add(i);
        List<Integer> byY = new ArrayList<>(seen);
        byY.sort((a, b) -> Float.compare(anchors[a][1], anchors[b][1]));
        int half = (byY.size() + 1) / 2;
        for (int side = 0; side < 2; side++) {
            List<Integer> row = new ArrayList<>(side == 0 ? byY.subList(0, half) : byY.subList(half, byY.size()));
            row.sort((a, b) -> Float.compare(anchors[a][0], anchors[b][0]));
            int by = side == 0 ? area[1] - 9 : area[1] + area[3] + 9, gap = 20, last = Integer.MIN_VALUE / 2;
            for (int i : row) {
                last = Math.max(Math.round(anchors[i][0]), last + gap);
                balloons[i] = new int[]{last, by};
            }
            // la rangée est recentrée au-dessus de ses pièces
            float shift = 0;
            for (int i : row) shift += (anchors[i][0] - balloons[i][0]) / row.size();
            int least = area[0] + 6;
            for (int i : row) {
                balloons[i][0] = Math.max(balloons[i][0] + Math.round(shift), least);
                least = balloons[i][0] + gap;
            }
            int limit = area[0] + area[2] - 6;
            for (int k = row.size() - 1; k >= 0; k--) {
                int[] b = balloons[row.get(k)];
                b[0] = Math.min(b[0], limit);
                limit = b[0] - gap;
            }
        }
    }

    private static void line(GuiGraphics g, float ax, float ay, float bx, float by, int color) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(ax, ay, 0);
        ps.mulPose(Axis.ZP.rotationDegrees((float) Math.toDegrees(Math.atan2(by - ay, bx - ax))));
        ps.scale((float) Math.hypot(bx - ax, by - ay), 0.5F, 1);
        g.fill(0, 0, 1, 1, color);
        ps.popPose();
    }

    private void number(GuiGraphics g, int n, int cx, int cy) {
        Ui.smoothRound(g, cx - 6, cy - 6, 12, 12, 6, TRAIT);
        Ui.smoothRound(g, cx - 5, cy - 5, 10, 10, 5, BLEU);
        Component t = Pages.hand(String.valueOf(n));
        g.drawString(font, t, cx - font.width(t) / 2, cy - 5, TRAIT, false);
    }

    // ---- écran ----

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, 0x88000000);
    }

    @Override
    public void tick() {
        // le plan a été appris (ou lâché) : on referme
        if (craft() == null && Util.getMillis() - openedAt > 200) onClose();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        Craft c = craft();
        if (c == null) return;
        // la feuille se déroule à l'ouverture
        float k = Math.min(1, (Util.getMillis() - openedAt) / 180F);
        int hh = Math.max(20, Math.round(h * (0.3F + 0.7F * k)));
        RenderSystem.enableBlend();
        g.blit(FEUILLE, x0, y0 + (h - hh) / 2, w, hh, 0, 0, 440, 216, 440, 216);
        if (k < 1) return;
        if (!c.equals(drawn)) prepare(c);
        renderSheet(g, c);
        int[] b = learnButton();
        if (consulte != null) {
            Pages.plate(g, font, "Retour à l'établi", b[0], b[1], b[2], b[3], ArmurerieClient.in(mx, my, b[0], b[1], b[2], b[3]), true, true);
            return;
        }
        boolean known = Armurerie.knows(minecraft.player, c);
        Pages.plate(g, font, known ? "Tu connais déjà ce plan" : "Apprendre ce plan", b[0], b[1], b[2], b[3],
                ArmurerieClient.in(mx, my, b[0], b[1], b[2], b[3]), true, !known);
    }

    private void renderSheet(GuiGraphics g, Craft c) {
        // titre à gauche, modèle et rareté à droite
        String info = ArmurerieClient.gunName(c.gun()) + " · base " + c.base() + " %" + (c.difficile() ? " · difficile" : "");
        int infoW = font.width(Pages.hand(info)), right = x0 + w - 14;
        g.drawString(font, Pages.handBig(Pages.fitHand(font, c.nom(), (w - 40 - infoW) * 2 / 3)), x0 + 14, y0 + 10, TRAIT, false);
        g.drawString(font, Pages.hand(info), right - infoW, y0 + 11, PALE, false);
        if (!c.tables().isEmpty()) {
            g.drawString(font, Pages.hand(Pages.fitHand(font, "Se monte sur : " + c.nomsTables(), w * 2 / 5)), x0 + 14, y0 + 26, PALE, false);
        }
        if (c.source().equals("loot")) {
            Component r = Pages.hand(Armurerie.rarete(c).nom());
            g.drawString(font, r, right - font.width(r), y0 + 21, Armurerie.rareteCouleur(c), false);
        }

        // l'arme au trait et ses numéros
        if (ready) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            g.blit(DESSIN, area[0], area[1], area[2], area[3], 0, 0, area[2], area[3], area[2], area[3]);
            for (int i = 0; i < anchors.length; i++) {
                if (anchors[i] == null) continue;
                int[] b = balloons[i];
                line(g, anchors[i][0], anchors[i][1], b[0], b[1], 0xC0EAF2FA);
                int ax = Math.round(anchors[i][0]), ay = Math.round(anchors[i][1]);
                g.fill(ax - 1, ay - 1, ax + 1, ay + 1, TRAIT);
            }
            for (int i = 0; i < anchors.length; i++) if (anchors[i] != null) number(g, i + 1, balloons[i][0], balloons[i][1]);
        } else {
            ArmurerieClient.renderGun(g, ArmurerieClient.gun(c.gun()), area[0] + area[2] / 2F, area[1] + area[3] / 2F, area[3] * 1.4F, 90, 0);
        }

        // liste des pièces, sur deux colonnes
        int top = listTop(c), rows = rows(c), rh = rowH(c), cw = (w - 28) / 2;
        g.fill(x0 + 7, top - 4, x0 + w - 7, top - 3, 0x70EAF2FA);
        for (int i = 0; i < c.parts().size(); i++) {
            Part p = c.parts().get(i);
            int lx = x0 + 14 + (i / rows) * cw, ly = top + (i % rows) * rh;
            g.drawString(font, Pages.hand((i + 1) + "."), lx, ly + 2, TRAIT, false);
            ItemStack ic = Pages.icon(p.item());
            ArmurerieClient.item(g, ic, lx + 14, ly, 11);
            String nom = Pages.fitHand(font, p.nom(), cw - 34);
            g.drawString(font, Pages.hand(nom), lx + 28, ly + 2, TRAIT, false);
            int used = font.width(Pages.hand(nom)) + 32;
            if (cw - used > 24)
                g.drawString(font, Pages.hand(Pages.fitHand(font, ic.getHoverName().getString(), cw - used - 6)), lx + used, ly + 2, PALE, false);
        }

        // la saleté passe par-dessus tout, icônes comprises
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(SALETE, x0, y0, w, h, 0, 0, 440, 216, 440, 216);
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        Craft c = craft();
        if (c == null) return super.mouseClicked(mx, my, button);
        int[] b = learnButton();
        if (ArmurerieClient.in(mx, my, b[0], b[1], b[2], b[3])) {
            if (consulte != null) {
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F, 1.0F));
                onClose();
            } else if (!Armurerie.knows(minecraft.player, c)) {
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F, 1.0F));
                PacketDistributor.sendToServer(new Armurerie.ActionPayload("apprendre", hand == InteractionHand.OFF_HAND ? "autre" : "main"));
            }
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }
}
