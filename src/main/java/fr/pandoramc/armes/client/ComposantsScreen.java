package fr.pandoramc.armes.client;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.armes.Armurerie;
import fr.pandoramc.armes.Composants;
import fr.pandoramc.armes.Composants.Ingredient;
import fr.pandoramc.armes.Composants.Recette;
import fr.pandoramc.armes.Usinage;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Fabrication des composants, dans le style de l'établi d'armes : à gauche le carnet (liste des pièces, puis la recette
 * choisie), à droite la pièce en 3D sur le tapis. « Fabriquer » : l'écran s'efface, on se voit travailler à la machine
 * jusqu'à la fin, puis le résultat tombe. Échap pendant le travail l'arrête sans rien perdre.
 */
public class ComposantsScreen extends Screen {
    private static final ResourceLocation FOND = ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/armes/machine_composants.png");
    /** Dernière pièce regardée, gardée d'une ouverture à l'autre. */
    private static String derniere = "";

    private final BlockPos pos;
    private List<Recette> recettes = List.of();
    private Recette recette;
    private int page;
    private int turnDir;
    private long turnedAt;

    private float yaw, pitch = 12;
    private boolean rotating, touched;
    private double lastX, lastY;

    private String msg = "";
    private long msgAt;

    /** Début du travail (0 = pas en cours), fin de la scène où l'on regarde la pièce, et la vue à remettre après. */
    private long travailAt, finalAt;
    private CameraType camera;
    private float sceneYaw, scenePitch;
    private String obtenu, resultat;

    private int x0, y0, w, h;

    public ComposantsScreen(BlockPos pos) {
        super(Component.literal("Fabrication des composants"));
        this.pos = pos;
    }

    @Override
    protected void init() {
        // mêmes proportions que l'établi (texture 320×180)
        w = Math.min(width - 16, 520);
        h = Math.round(w * 180F / 320F);
        if (h > height - 16) {
            h = height - 16;
            w = Math.round(h * 320F / 180F);
        }
        x0 = (width - w) / 2;
        y0 = (height - h) / 2;
        refresh();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Les recettes ont changé (envoi du serveur). */
    public void refresh() {
        List<Recette> list = new ArrayList<>();
        for (Recette r : Composants.recettes()) if (!Composants.stack(r.item(), 1).isEmpty()) list.add(r);
        recettes = list;
        page = 0;
        for (int i = 0; i < list.size(); i++) if (list.get(i).item().equals(derniere)) page = i;
        recette = list.isEmpty() ? null : list.get(page);
    }

    // ---- travail ----

    private void fabriquer() {
        travailAt = Util.getMillis();
        finalAt = 0;
        obtenu = resultat = null;
        msg = "";
        PacketDistributor.sendToServer(new Usinage.ActionPayload(pos, recette.item()));
        camera = minecraft.options.getCameraType();
        sceneYaw = minecraft.player.getYRot();
        scenePitch = minecraft.player.getXRot();
        minecraft.options.setCameraType(CameraType.THIRD_PERSON_BACK);
    }

    /** Réponse du serveur : pièce obtenue, ou travail refusé / interrompu. */
    public void result(Usinage.ResultPayload p) {
        if (p.ok()) {
            obtenu = p.text();
            finalAt = Util.getMillis();
            return;
        }
        finScene();
        msg = p.text();
        msgAt = Util.getMillis();
    }

    /** Caméra de côté, par la droite (à gauche, la tête de la machine cacherait la pièce qui tourne). */
    private void cadrer() {
        float regard = minecraft.level.getBlockState(pos).getBlock() instanceof fr.pandoramc.armes.ComposantsBlock
                ? fr.pandoramc.armes.ArmurierBlock.regard(minecraft.level.getBlockState(pos)) : sceneYaw;
        tourner(regard - 58, 26);
    }

    private void tourner(float yaw, float pitch) {
        minecraft.player.setYRot(yaw);
        minecraft.player.setXRot(pitch);
        minecraft.player.yRotO = yaw;
        minecraft.player.xRotO = pitch;
    }

    private void finScene() {
        if (travailAt == 0) return;
        travailAt = finalAt = 0;
        minecraft.options.setCameraType(camera);
        if (minecraft.player != null) tourner(sceneYaw, scenePitch);
    }

    @Override
    public void tick() {
        super.tick();
        if (travailAt == 0 || minecraft.player == null) return;
        // le serveur vient peut-être de placer le joueur : on garde la vue de côté
        cadrer();
        if (finalAt != 0 && Util.getMillis() - finalAt > Usinage.FINAL_TICKS * 50L) {
            resultat = obtenu;
            finScene();
        }
    }

    @Override
    public void removed() {
        super.removed();
        if (travailAt != 0 && minecraft.getConnection() != null) PacketDistributor.sendToServer(new Usinage.ActionPayload(pos, ""));
        finScene();
    }

    // ---- géométrie (la même que l'établi) ----

    private int tx(float u) {
        return x0 + Math.round(u * w / 320F);
    }

    private int ty(float v) {
        return y0 + Math.round(v * h / 180F);
    }

    private int[] book() {
        return new int[]{tx(8), ty(10), tx(168) - tx(8), ty(150) - ty(10)};
    }

    private int[] matArea() {
        return new int[]{tx(193), ty(19), tx(303) - tx(193), ty(143) - ty(19)};
    }

    private int[] fabButton() {
        int[] m = matArea();
        return new int[]{m[0] + 8, m[1] + m[3] - 26, m[2] - 16, 18};
    }

    private int[] arrow(int dir) {
        int[] b = book();
        return dir < 0 ? new int[]{b[0] + 8, b[1] + b[3] - 22, 16, 14} : new int[]{b[0] + b[2] / 2 - 24, b[1] + b[3] - 22, 16, 14};
    }

    private int rows() {
        return Math.max(1, (book()[3] - 30 - 28) / 15);
    }

    private int[] row(int k) {
        int[] b = book();
        return new int[]{b[0] + 6, b[1] + 27 + k * 15, b[2] / 2 - 14, 14};
    }

    private int[] resultCard() {
        int cw = Math.min(240, w - 40), ch = 86;
        return new int[]{x0 + (w - cw) / 2, y0 + (h - ch) / 2, cw, ch};
    }

    /** Boutons du résultat : « Encore une » (s'il reste de quoi) et « Retour au carnet ». */
    private int[] resultButton(boolean encore) {
        int[] c = resultCard();
        if (!pret()) return encore ? null : new int[]{c[0] + 12, c[1] + c[3] - 28, c[2] - 24, 18};
        int bw = (c[2] - 30) / 2;
        return new int[]{encore ? c[0] + 12 : c[0] + 18 + bw, c[1] + c[3] - 28, bw, 18};
    }

    private boolean pret() {
        return recette != null && Composants.manque(minecraft.player, recette) == 0;
    }

    private static boolean in(double mx, double my, int[] r) {
        return r != null && ArmurerieClient.in(mx, my, r[0], r[1], r[2], r[3]);
    }

    // ---- dessin ----

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        if (travailAt == 0) g.fill(0, 0, width, height, 0x88000000);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        if (minecraft.player == null) return;
        if (travailAt != 0) {
            renderTravail(g);
            return;
        }
        g.blit(FOND, x0, y0, w, h, 0, 0, 320, 180, 320, 180);
        // peint sur le bord de la machine
        g.drawString(font, Ui.modernTitle("Fabrication des composants"), x0 + 12, ty(164) + (y0 + h - ty(164) - 9) / 2, Pages.CHALK, true);
        if (recette == null) {
            Component c = Ui.modern("Aucune pièce à fabriquer pour l'instant.");
            g.drawString(font, c, x0 + (w - font.width(c)) / 2, y0 + h / 2 - 4, Pages.CHALK, true);
            return;
        }
        boolean carte = resultat != null;
        renderBook(g, carte ? -1 : mx, carte ? -1 : my);
        renderPiece(g, carte ? -1 : mx, carte ? -1 : my);
        if (carte) renderResult(g, mx, my);
        else if (!msg.isEmpty() && Util.getMillis() - msgAt < 4500) {
            Component c = Pages.hand(msg);
            int tw = font.width(c) + 14;
            g.pose().pushPose();
            g.pose().translate(0, 0, 450);
            Pages.paper(g, x0 + w - tw - 8, y0 + h - 17, tw, 15, 0);
            g.drawString(font, c, x0 + w - tw - 1, y0 + h - 13, Pages.BAD, false);
            g.pose().popPose();
        }
    }

    private void renderBook(GuiGraphics g, int mx, int my) {
        int[] b = book();
        int half = b[2] / 2;
        // carnet de terrain : couverture en carton usé, dos rafistolé au ruban adhésif
        g.fill(b[0] - 2, b[1] + 3, b[0] + b[2] + 6, b[1] + b[3] + 7, 0x40000000);
        g.fill(b[0] - 4, b[1] - 3, b[0] + b[2] + 4, b[1] + b[3] + 3, 0xFF4A3826);
        g.fill(b[0] - 4, b[1] - 3, b[0] + b[2] + 4, b[1] - 2, 0xFF6A5238);
        Pages.paper(g, b[0], b[1], half, b[3], 1);
        Pages.paper(g, b[0] + half, b[1], half, b[3], -1);
        g.fill(b[0] + half - 1, b[1] + 2, b[0] + half + 1, b[1] + b[3] - 2, 0x40000000);
        Pages.tape(g, b[0] + half - 5, b[1] - 6, 10, 14);
        Pages.tape(g, b[0] + half - 5, b[1] + b[3] - 8, 10, 14);
        // page de gauche : les pièces ; un trait vert devant celles qu'on peut faire tout de suite
        int lx = b[0] + 10, lw = half - 18;
        g.drawString(font, Pages.handBig("Composants"), lx, b[1] + 5, Pages.INK, false);
        int per = rows(), first = page / per * per;
        for (int k = 0; k < per && first + k < recettes.size(); k++) {
            int[] r = row(k);
            Recette q = recettes.get(first + k);
            boolean sel = first + k == page;
            if (in(mx, my, r) && !sel) g.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], 0x0F33281D);
            boolean ok = Composants.manque(minecraft.player, q) == 0;
            ArmurerieClient.item(g, Pages.icon(q.item()), lx - 1, r[1] + 1, 12);
            Component n = Pages.hand(Pages.fitHand(font, Pages.icon(q.item()).getHoverName().getString(), lw - 20));
            g.drawString(font, n, lx + 15, r[1] + 3, ok ? Pages.OK : sel ? Pages.INK : Pages.MUTED, false);
            // la pièce choisie est soulignée au crayon rouge
            if (sel) g.fill(lx + 13, r[1] + r[3] - 1, lx + 18 + font.width(n), r[1] + r[3], 0xB0A33A24);
        }
        int pages = (recettes.size() + per - 1) / per, cur = page / per;
        for (int dir = -1; dir <= 1; dir += 2) {
            int[] a = arrow(dir);
            boolean on = dir < 0 ? cur > 0 : cur < pages - 1;
            g.drawString(font, Ui.modernBold(dir < 0 ? "‹" : "›"), a[0] + 5, a[1] + 3, !on ? 0x40000000 : in(mx, my, a) ? Pages.INK : Pages.MUTED, false);
        }
        Component pg = Pages.hand((cur + 1) + " / " + pages);
        g.drawString(font, pg, b[0] + half / 2 - font.width(pg) / 2, arrow(-1)[1] + 3, Pages.MUTED, false);

        // page de droite : la recette choisie
        int rx = b[0] + half + 10, rw = half - 18, y = b[1] + 24;
        String nom = (recette.nombre() > 1 ? recette.nombre() + " × " : "") + Pages.icon(recette.item()).getHoverName().getString();
        // un nom trop long pour le gros crayon passe au petit, coupé seulement s'il le faut vraiment
        boolean gros = font.width(Pages.handBig(nom)) <= rw;
        g.drawString(font, gros ? Pages.handBig(nom) : Pages.hand(Pages.fitHand(font, nom, rw)), rx, b[1] + (gros ? 5 : 11), Pages.INK, false);
        g.drawString(font, Pages.hand("Travail : " + duree(recette.temps())), rx, y, Pages.MUTED, false);
        g.drawString(font, Pages.hand("Ingrédients :"), rx, y + 16, Pages.INK, false);
        y += 30;
        for (Ingredient i : recette.ingredients()) {
            if (y + 12 > b[1] + b[3] - 6) break;
            int a = Composants.compte(minecraft.player, i.item());
            boolean ok = a >= i.nombre();
            ItemStack ic = Pages.icon(i.item());
            ArmurerieClient.item(g, ic, rx, y, 12);
            Component cnt = Pages.hand(Math.min(a, i.nombre()) + "/" + i.nombre());
            int cw = font.width(cnt);
            String line = (i.nombre() > 1 ? i.nombre() + " × " : "") + ic.getHoverName().getString();
            g.drawString(font, Pages.hand(Pages.fitHand(font, line, rw - 18 - cw)), rx + 15, y + 2, ok ? Pages.INK : Pages.BAD, false);
            g.drawString(font, cnt, rx + rw - cw, y + 2, ok ? Pages.OK : Pages.BAD, false);
            y += 15;
        }
        // en bas de page : les armes connues du joueur qui demandent cette pièce
        String armes = String.join(", ", armes());
        if (!armes.isEmpty()) {
            List<FormattedCharSequence> l = font.split(Pages.hand("Sert à : " + armes), rw);
            int n = Math.min(2, l.size()), yy = b[1] + b[3] - 9 - n * 10;
            if (yy > y + 2) for (int k = 0; k < n; k++) g.drawString(font, l.get(k), rx, yy + k * 10, Pages.MUTED, false);
        }
        // petite animation de page tournée
        long since = Util.getMillis() - turnedAt;
        if (since < 220) {
            float k = since / 220F;
            int fw = Math.round(half * (1 - k)), fx = turnDir > 0 ? b[0] + half : b[0] + b[2] - fw;
            g.fill(fx, b[1] + 2, fx + fw, b[1] + b[3] - 2, Ui.alpha(0xD8CAA4, 0.85F * (1 - k)));
        }
    }

    private Set<String> armes() {
        Set<String> out = new LinkedHashSet<>();
        for (Armurerie.Craft c : Armurerie.state().crafts())
            if (Armurerie.knows(minecraft.player, c) && c.parts().stream().anyMatch(p -> p.item().equals(recette.item()))) out.add(c.nom());
        return out;
    }

    private static String duree(int s) {
        return s < 60 ? s + " s" : s / 60 + " min" + (s % 60 == 0 ? "" : " " + s % 60 + " s");
    }

    /** À droite : la pièce en 3D (transparente tant qu'il manque quelque chose) et le bouton. */
    private void renderPiece(GuiGraphics g, int mx, int my) {
        int[] m = matArea(), fb = fabButton();
        int manque = Composants.manque(minecraft.player, recette);
        if (!touched && !rotating) yaw = Util.getMillis() % 9000 / 25F;
        float cy = m[1] + (fb[1] - 14 - m[1]) / 2F, size = Math.min(m[2] * 0.72F, (fb[1] - 14 - m[1]) * 0.8F);
        g.enableScissor(m[0], m[1], m[0] + m[2], m[1] + m[3]);
        piece3d(g, Pages.icon(recette.item()), m[0] + m[2] / 2F, cy, size, manque > 0 ? 0.45F : 1);
        g.disableScissor();
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        Component st = Ui.modernBold(manque == 0 ? "Tu as tout ce qu'il faut" : manque == 1 ? "Il manque 1 ingrédient" : "Il manque " + manque + " ingrédients");
        g.drawString(font, st, m[0] + (m[2] - font.width(st)) / 2, fb[1] - 13, manque > 0 ? Pages.CHALK_BAD : Pages.CHALK_OK, true);
        Pages.plate(g, font, "Fabriquer", fb[0], fb[1], fb[2], fb[3], manque == 0 && in(mx, my, fb), true, manque == 0);
        g.pose().popPose();
    }

    private void piece3d(GuiGraphics g, ItemStack stack, float cx, float cy, float size, float alpha) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(cx, cy, 150);
        ps.scale(size, -size, size);
        ps.mulPose(Axis.XP.rotationDegrees(pitch));
        ps.mulPose(Axis.YP.rotationDegrees(yaw));
        g.flush();
        Lighting.setupFor3DItems();
        RenderSystem.enableDepthTest();
        var items = minecraft.getItemRenderer();
        if (alpha < 1) {
            // d'abord la profondeur seule : sinon les faces cachées se voient à travers
            RenderSystem.colorMask(false, false, false, false);
            items.renderStatic(stack, ItemDisplayContext.FIXED, 0xF000F0, OverlayTexture.NO_OVERLAY, ps, g.bufferSource(), minecraft.level, 0);
            g.flush();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(0.85F, 0.88F, 0.92F, alpha);
            items.renderStatic(stack, ItemDisplayContext.FIXED, 0xF000F0, OverlayTexture.NO_OVERLAY, ps,
                    t -> g.bufferSource().getBuffer(Sheets.translucentItemSheet()), minecraft.level, 0);
            g.flush();
            RenderSystem.setShaderColor(1, 1, 1, 1);
        } else {
            items.renderStatic(stack, ItemDisplayContext.FIXED, 0xF000F0, OverlayTexture.NO_OVERLAY, ps, g.bufferSource(), minecraft.level, 0);
            g.flush();
        }
        ps.popPose();
    }

    /** Pendant le travail : juste une petite note en bas, avec l'avancée. */
    private void renderTravail(GuiGraphics g) {
        if (finalAt != 0) return;
        float k = Math.max(0, UsinageClient.avance(minecraft.player));
        int nw = 190, nh = 40, nx = (width - nw) / 2, ny = height - nh - 14;
        Pages.note(g, nx, ny, nw, nh);
        Component t = Pages.hand(Pages.fitHand(font, "Fabrication : " + Pages.icon(recette.item()).getHoverName().getString(), nw - 20));
        g.drawString(font, t, nx + (nw - font.width(t)) / 2, ny + 6, Pages.INK, false);
        g.fill(nx + 11, ny + 17, nx + nw - 11, ny + 26, 0xFF1E1B18);
        g.fill(nx + 12, ny + 18, nx + nw - 12, ny + 25, 0xFF4A4640);
        g.fill(nx + 12, ny + 18, nx + 12 + Math.round((nw - 24) * k), ny + 25, 0xFF9DBF5A);
        Component e = Pages.hand("Échap pour arrêter");
        g.drawString(font, e, nx + (nw - font.width(e)) / 2, ny + 29, Pages.MUTED, false);
    }

    private void renderResult(GuiGraphics g, int mx, int my) {
        int[] c = resultCard(), encore = resultButton(true), retour = resultButton(false);
        g.pose().pushPose();
        g.pose().translate(0, 0, 600);
        g.fill(x0, y0, x0 + w, y0 + h, 0x60000000);
        Pages.note(g, c[0], c[1], c[2], c[3]);
        g.drawString(font, Pages.handBig("Pièce fabriquée"), c[0] + 12, c[1] + 6, Pages.OK, false);
        ArmurerieClient.item(g, Pages.icon(recette.item()), c[0] + 12, c[1] + 29, 20);
        g.drawString(font, Pages.hand(Pages.fitHand(font, resultat, c[2] - 52)), c[0] + 38, c[1] + 30, Pages.INK, false);
        g.drawString(font, Pages.hand("Tu l'as avec toi."), c[0] + 38, c[1] + 40, Pages.MUTED, false);
        if (encore != null) Pages.plate(g, font, "Encore une", encore[0], encore[1], encore[2], encore[3], in(mx, my, encore), false, true);
        Pages.plate(g, font, "Retour au carnet", retour[0], retour[1], retour[2], retour[3], in(mx, my, retour), true, true);
        g.pose().popPose();
    }

    // ---- souris et clavier ----

    private void select(int np) {
        np = Math.max(0, Math.min(recettes.size() - 1, np));
        if (np == page || recettes.isEmpty()) return;
        turnDir = np > page ? 1 : -1;
        page = np;
        recette = recettes.get(page);
        derniere = recette.item();
        touched = false;
        pitch = 12;
        turnedAt = Util.getMillis();
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F, 1.0F));
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 0.6F));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (travailAt != 0 || recette == null) return true;
        if (resultat != null) {
            if (in(mx, my, resultButton(true))) {
                click();
                fabriquer();
            } else if (in(mx, my, resultButton(false))) {
                click();
                resultat = null;
            }
            return true;
        }
        int per = rows(), first = page / per * per;
        if (in(mx, my, arrow(-1)) && first > 0) select(first - per);
        else if (in(mx, my, arrow(1)) && first + per < recettes.size()) select(first + per);
        for (int k = 0; k < per && first + k < recettes.size(); k++) if (in(mx, my, row(k))) {
            select(first + k);
            return true;
        }
        int[] m = matArea();
        if (in(mx, my, fabButton())) {
            if (pret()) {
                click();
                fabriquer();
            }
        } else if (in(mx, my, m)) {
            rotating = touched = true;
            lastX = mx;
            lastY = my;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!rotating) return super.mouseDragged(mx, my, button, dx, dy);
        yaw += (float) (mx - lastX) * 1.2F;
        pitch = Math.max(-80, Math.min(80, pitch + (float) (my - lastY) * 1.2F));
        lastX = mx;
        lastY = my;
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        rotating = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (travailAt == 0 && resultat == null) select(page - (int) Math.signum(sy));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == 256 && travailAt != 0) {
            // la pièce est déjà faite : on attend la fin de la scène
            if (finalAt == 0) {
                PacketDistributor.sendToServer(new Usinage.ActionPayload(pos, ""));
                finScene();
            }
            return true;
        }
        if (travailAt == 0 && resultat == null && key >= 262 && key <= 265) {
            select(page + (key == 262 || key == 264 ? 1 : -1));
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
}
