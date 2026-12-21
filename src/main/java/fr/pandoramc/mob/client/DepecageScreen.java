package fr.pandoramc.mob.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import fr.pandoramc.carnet.Recipes;
import fr.pandoramc.mob.Corps;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Mini-jeu de dépeçage : le cadavre est dessiné au centre, une ligne de coupe en pointillés à la fois.
 * La lame monte et descend le long de la ligne ; il faut cliquer (ou Espace) quand elle passe dans la
 * zone verte. Chaque coupe réussie laisse une entaille et la lame va un peu plus vite. 3 ratés ou le
 * temps écoulé : le corps est abîmé. Échap : on abandonne (le corps reste, on peut réessayer).
 */
public class DepecageScreen extends Screen {
    private static final int W = 300, H = 200;
    private static final int MAX_MISSES = 3;
    private static final long LIMIT_MS = 40_000;
    private static final float BASE_PERIOD = 1.5F;

    private final int entityId;
    private final int cuts;
    private final long startAt = Util.getMillis();
    /** Position des lignes (0..1 en travers du corps) et de leur zone verte (centre 0..1, demi-hauteur). */
    private final float[] lineX, zone;
    private final float zoneHalf = 0.12F;
    private final List<float[]> gashes = new ArrayList<>();
    private final ItemStack knife;
    private int done = 0, misses = 0;
    private long cutAt = Util.getMillis();
    /** Fin : 1 réussi, 0 raté ; affichée un instant avant de fermer. */
    private int result = -1;
    private long endAt = 0;
    private boolean sent = false;
    private long flashAt = -10_000;
    private boolean flashOk = false;

    public static void open(Corps.Open open) {
        Minecraft.getInstance().setScreen(new DepecageScreen(open.entity(), open.cuts()));
    }

    private DepecageScreen(int entityId, int cuts) {
        super(Component.literal("Dépeçage"));
        this.entityId = entityId;
        this.cuts = Math.max(1, cuts);
        this.lineX = new float[this.cuts];
        this.zone = new float[this.cuts];
        var random = new java.util.Random(entityId * 31L + startAt);
        for (int i = 0; i < this.cuts; i++) {
            lineX[i] = (i + 1) / (float) (this.cuts + 1);
            zone[i] = 0.25F + random.nextFloat() * 0.5F;
        }
        ItemStack k = ItemStack.EMPTY;
        ResourceLocation rl = ResourceLocation.tryParse(Recipes.KNIFE);
        if (rl != null) k = new ItemStack(BuiltInRegistries.ITEM.get(rl));
        this.knife = k;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int x0() {
        return (width - W) / 2;
    }

    private int y0() {
        return (height - H) / 2;
    }

    /** Zone où le corps est dessiné et où passent les lignes de coupe. */
    private int bx() {
        return x0() + 20;
    }

    private int by() {
        return y0() + 40;
    }

    private int bw() {
        return W - 40;
    }

    private int bh() {
        return H - 80;
    }

    private LivingEntity body() {
        if (minecraft == null || minecraft.level == null) return null;
        Entity e = minecraft.level.getEntity(entityId);
        return e instanceof LivingEntity l && !l.isRemoved() ? l : null;
    }

    /** Position de la lame le long de la ligne (0 = haut, 1 = bas), va-et-vient régulier. */
    private float blade(long now) {
        float period = BASE_PERIOD * (float) Math.pow(0.88, done);
        float t = ((now - cutAt) / 1000F) / period;
        float f = t - (float) Math.floor(t);
        return 1F - Math.abs(2F * f - 1F);
    }

    @Override
    public void tick() {
        if (result >= 0) {
            if (Util.getMillis() - endAt > 900) finish();
            return;
        }
        if (body() == null) {
            // Le corps a disparu (temps écoulé, quelqu'un d'autre…) : on ferme sans rien envoyer de plus.
            sent = true;
            onClose();
            return;
        }
        if (Util.getMillis() - startAt > LIMIT_MS) end(false);
    }

    private void cut() {
        if (result >= 0) return;
        long now = Util.getMillis();
        float b = blade(now);
        boolean ok = Math.abs(b - zone[done]) <= zoneHalf;
        flashAt = now;
        flashOk = ok;
        if (ok) {
            gashes.add(new float[]{lineX[done], zone[done]});
            done++;
            cutAt = now;
            play(SoundEvents.SHEEP_SHEAR, 1.2F);
            if (done >= cuts) end(true);
        } else {
            misses++;
            play(SoundEvents.SLIME_SQUISH_SMALL, 0.7F);
            if (misses >= MAX_MISSES) end(false);
        }
    }

    private void end(boolean ok) {
        result = ok ? 1 : 0;
        endAt = Util.getMillis();
        send(ok ? Corps.OK : Corps.FAIL);
    }

    private void send(int what) {
        if (sent) return;
        sent = true;
        PacketDistributor.sendToServer(new Corps.Done(entityId, what));
    }

    private void finish() {
        if (minecraft != null) minecraft.setScreen(null);
    }

    @Override
    public void onClose() {
        send(Corps.ABANDON);
        super.onClose();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) cut();
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == 32) {
            cut();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    private void play(net.minecraft.sounds.SoundEvent sound, float pitch) {
        if (minecraft != null) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch));
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        int x0 = x0(), y0 = y0();
        long now = Util.getMillis();
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE6141619);
        g.drawString(font, Ui.modernTitle("Dépeçage"), x0 + 12, y0 + 9, Ui.TEXT, false);
        Component help = Ui.modern("Clique quand la lame est dans le vert");
        g.drawString(font, help, x0 + W - 12 - font.width(help), y0 + 12, 0xFF9DA1A8, false);

        int bx = bx(), by = by(), bw = bw(), bh = bh();
        Ui.smoothRound(g, bx, by, bw, bh, 8, 0x10FFFFFF);
        LivingEntity body = body();
        if (body != null) drawBody(g, body, bx, by, bw, bh);

        // Entailles déjà faites.
        g.pose().pushPose();
        g.pose().translate(0, 0, 250);
        for (float[] gash : gashes) {
            int gx = bx + Math.round(gash[0] * bw), gy = by + Math.round(gash[1] * bh);
            g.fill(gx - 1, gy - 14, gx + 2, gy + 14, 0xE07A1010);
            g.fill(gx, gy - 12, gx + 1, gy + 12, 0xFFC03030);
        }
        // Ligne en cours : pointillés, zone verte, lame.
        if (result < 0 && done < cuts) {
            int lx = bx + Math.round(lineX[done] * bw);
            for (int y = by + 4; y < by + bh - 4; y += 6) g.fill(lx, y, lx + 1, Math.min(y + 3, by + bh - 4), 0xC0FFFFFF);
            int zy0 = by + Math.round((zone[done] - zoneHalf) * bh), zy1 = by + Math.round((zone[done] + zoneHalf) * bh);
            g.fill(lx - 4, zy0, lx + 5, zy1, 0x6030A55E);
            g.fill(lx - 4, zy0, lx + 5, zy0 + 1, 0xFF3DBA6F);
            g.fill(lx - 4, zy1 - 1, lx + 5, zy1, 0xFF3DBA6F);
            int ky = by + Math.round(blade(now) * bh);
            g.fill(lx - 7, ky, lx + 8, ky + 1, 0xFFFFFFFF);
            if (!knife.isEmpty()) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 50);
                g.renderItem(knife, lx + 6, ky - 12);
                g.pose().popPose();
            }
        }
        g.pose().popPose();

        // Éclair vert ou rouge après un coup.
        long since = now - flashAt;
        if (since < 250) {
            float a = 1F - since / 250F;
            g.fill(bx, by, bx + bw, by + bh, Ui.alpha(flashOk ? 0x30A55E : 0xD0464B, 0.25F * a));
        }

        // Bas : coupes, ratés, temps.
        int fy = by + bh + 8;
        g.drawString(font, Ui.modernBold("Coupes " + done + " / " + cuts), x0 + 20, fy, Ui.TEXT, false);
        Component missLabel = Ui.modern("Ratés");
        int mxl = x0 + W - 20 - MAX_MISSES * 10 - 6 - font.width(missLabel);
        g.drawString(font, missLabel, mxl, fy, 0xFF9DA1A8, false);
        for (int i = 0; i < MAX_MISSES; i++) {
            int cx = x0 + W - 20 - (MAX_MISSES - i) * 10 + 2;
            Ui.smoothRound(g, cx, fy + 1, 7, 7, 3, i < misses ? 0xFFD0464B : 0x30FFFFFF);
        }
        float left = result >= 0 ? 0F : Mth.clamp(1F - (now - startAt) / (float) LIMIT_MS, 0F, 1F);
        int tw = W - 40;
        Ui.smoothRound(g, x0 + 20, fy + 14, tw, 4, 2, 0x20FFFFFF);
        if (left > 0F) Ui.smoothRound(g, x0 + 20, fy + 14, Math.max(4, Math.round(tw * left)), 4, 2, left < 0.25F ? 0xFFD0464B : 0xFFE6E6E6);

        if (result >= 0) {
            Component c = Ui.modernBig(result == 1 ? "Dépecé !" : "Corps abîmé");
            int w = font.width(c) + 24, x = (width - w) / 2, y = by + bh / 2 - 10;
            g.pose().pushPose();
            g.pose().translate(0, 0, 400);
            Ui.smoothRound(g, x, y, w, 20, 7, result == 1 ? 0xF0204A30 : 0xF04A2024);
            g.drawString(font, c, x + 12, y + 6, result == 1 ? 0xFF9FE3BF : 0xFFF0A0A4, false);
            g.pose().popPose();
        }
    }

    /** Le vrai cadavre, dans sa pose de mort, vu de côté et un peu de dessus. */
    private void drawBody(GuiGraphics g, LivingEntity body, int bx, int by, int bw, int bh) {
        float bodyRot = body.yBodyRot, bodyRotO = body.yBodyRotO, yRot = body.getYRot(), yRotO = body.yRotO;
        float xRot = body.getXRot(), xRotO = body.xRotO, head = body.yHeadRot, headO = body.yHeadRotO;
        float angle = 180F + 70F;
        body.yBodyRot = angle;
        body.yBodyRotO = angle;
        body.setYRot(angle);
        body.yRotO = angle;
        body.setXRot(0F);
        body.xRotO = 0F;
        body.yHeadRot = angle;
        body.yHeadRotO = angle;
        g.enableScissor(bx, by, bx + bw, by + bh);
        Quaternionf tilt = new Quaternionf().rotateX(-0.45F);
        Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI).mul(tilt);
        float size = Math.max(0.1F, Math.max(body.getBbHeight(), body.getBbWidth()));
        float scale = Math.min(300F, bh * 0.85F / size);
        Vector3f translate = new Vector3f(0F, body.getBbHeight() / 4F, 0F);
        InventoryScreen.renderEntityInInventory(g, bx + bw / 2F, by + bh / 2F + 10, scale, translate, pose, tilt, body);
        g.disableScissor();
        body.yBodyRot = bodyRot;
        body.yBodyRotO = bodyRotO;
        body.setYRot(yRot);
        body.yRotO = yRotO;
        body.setXRot(xRot);
        body.xRotO = xRotO;
        body.yHeadRot = head;
        body.yHeadRotO = headO;
    }
}
