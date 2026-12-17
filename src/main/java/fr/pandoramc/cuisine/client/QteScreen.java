package fr.pandoramc.cuisine.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.math.Axis;

import fr.pandoramc.cuisine.PotBlockEntity;
import fr.pandoramc.cuisine.Qte;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Mini-jeu de cuisine, vu de près :
 * marmite = touiller en rond avec une cuillère en bois (clic maintenu), ni trop lent ni trop vite ;
 * poêle = la secouer de gauche à droite (clic maintenu) pour faire sauter ce qu'il y a dedans ;
 * planche = découper l'aliment au couteau (clic maintenu, on tranche d'un bord à l'autre).
 */
public class QteScreen extends Screen {
    private final BlockPos pos;
    private final int kind;
    private final List<ItemStack> shown = new ArrayList<>();
    private final String boardWood;
    private final float limit;

    private long last = System.nanoTime();
    private float elapsed, progress, speed, swirl, jump, splash;
    private boolean holding, sent;
    private double lastAngle = Double.NaN, lastX = Double.NaN;
    private String hint = "";
    private int hintColor = 0xFFE6E8EB;

    // Planche : coupes faites et trait en cours
    private final List<float[]> cuts = new ArrayList<>();
    private float enterX, enterY;
    private boolean inside, strokeValid;
    private int needCuts;

    public static void open(Qte.Start start) {
        Minecraft.getInstance().setScreen(new QteScreen(start.pos(), start.kind()));
    }

    private QteScreen(BlockPos pos, int kind) {
        super(Component.literal(kind == Qte.MARMITE ? "Touille !" : kind == Qte.POELE ? "Fais sauter !" : "Découpe !"));
        this.pos = pos;
        this.kind = kind;
        var level = Minecraft.getInstance().level;
        String wood = "bois";
        if (level != null && level.getBlockEntity(pos) instanceof PotBlockEntity pot) {
            for (ItemStack s : pot.items()) if (!s.isEmpty()) shown.add(s);
            if (shown.isEmpty() && !pot.dish().isEmpty()) shown.add(pot.dish());
            String path = BuiltInRegistries.BLOCK.getKey(pot.getBlockState().getBlock()).getPath();
            if (path.endsWith("noire")) wood = "noire";
            else if (path.endsWith("blanche")) wood = "blanche";
        }
        this.boardWood = wood;
        this.limit = kind == Qte.PLANCHE ? 14f : 15f;
        this.needCuts = Math.min(8, 3 + shown.size());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        holding = true;
        lastAngle = Double.NaN;
        lastX = Double.NaN;
        inside = false;
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        holding = false;
        inside = false;
        return true;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - last) / 1e9f);
        last = now;
        if (!sent) {
            elapsed += dt;
            switch (kind) {
                case Qte.MARMITE -> tickStir(mx, my, dt);
                case Qte.POELE -> tickToss(mx, dt);
                default -> tickCut(mx, my);
            }
            if (progress >= 1f) finish(true);
            else if (elapsed >= limit) finish(false);
        }
        int cx = width / 2, cy = height / 2 + 6;
        int r = (int) (Math.min(width, height) * 0.30f);
        switch (kind) {
            case Qte.MARMITE -> drawPot(g, cx, cy, r, mx, my);
            case Qte.POELE -> drawPan(g, cx, cy, r);
            default -> drawBoard(g, cx, cy, r, mx, my);
        }
        drawHud(g, cx, cy, r);
    }

    // ---- marmite : touiller en rond ----

    /** Vitesse visée (tours de cuillère, en radians par seconde) : elle bouge un peu, pour suivre le rythme. */
    private float target() {
        return 6.5f + 2f * Mth.sin(elapsed * 0.7f);
    }

    private void tickStir(int mx, int my, float dt) {
        int cx = width / 2, cy = height / 2 + 6;
        float r = Math.min(width, height) * 0.30f;
        double dx = mx - cx, dy = my - cy, dist = Math.sqrt(dx * dx + dy * dy);
        float inst = 0f;
        boolean edge = dist > r * 0.92f, centre = dist < r * 0.25f;
        if (holding && !edge && !centre) {
            double a = Math.atan2(dy, dx);
            if (!Double.isNaN(lastAngle)) {
                double d = a - lastAngle;
                while (d > Math.PI) d -= Math.PI * 2;
                while (d < -Math.PI) d += Math.PI * 2;
                inst = (float) (Math.abs(d) / Math.max(dt, 1e-3));
                swirl += (float) d;
            }
            lastAngle = a;
        } else {
            lastAngle = Double.NaN;
        }
        speed = speed * 0.88f + inst * 0.12f;
        float t = target(), lo = t - 2.2f, hi = t + 2.2f;
        if (!holding) {
            setHint("Maintiens le clic droit et touille en rond", 0xFFE6E8EB);
            progress = Math.max(0f, progress - dt * 0.06f);
        } else if (edge) {
            setHint("Pas contre le bord !", 0xFFFFB86B);
        } else if (centre) {
            setHint("Touille plus large", 0xFFFFB86B);
        } else if (speed < lo) {
            setHint("Plus vite !", 0xFFFFB86B);
            progress = Math.max(0f, progress - dt * 0.06f);
        } else if (speed > hi) {
            setHint("Trop fort, ça déborde !", 0xFFFF8A80);
            progress = Math.max(0f, progress - dt * 0.22f);
            if (splash <= 0f) sound(SoundEvents.GENERIC_SPLASH, 1.4f);
            splash = 0.4f;
        } else {
            setHint("Parfait, continue comme ça", 0xFF9BE59B);
            progress += dt / 4.5f;
        }
        splash = Math.max(0f, splash - dt);
    }

    private void drawPot(GuiGraphics g, int cx, int cy, int r, int mx, int my) {
        disc(g, cx, cy + 6, r + 14, 0x66000000);
        disc(g, cx, cy, r + 12, 0xFF2E3136);
        disc(g, cx, cy, r + 6, 0xFF4C5057);
        disc(g, cx, cy, r, 0xFF9A4F1F);
        disc(g, cx, cy, (int) (r * 0.8f), 0xFFAA5A25);
        // Remous : petits arcs clairs qui tournent avec la cuillère
        for (int i = 0; i < 18; i++) {
            float a = swirl * 0.6f + i * 0.35f;
            float rr = r * (0.25f + 0.04f * i);
            int px = cx + (int) (Math.cos(a) * rr), py = cy + (int) (Math.sin(a) * rr);
            g.fill(px - 2, py - 1, px + 2, py + 1, 0x55FFD3A0);
        }
        // Ingrédients qui tournent dans la soupe
        for (int i = 0; i < shown.size(); i++) {
            float a = swirl * 0.5f + i * (float) (Math.PI * 2 / shown.size());
            float rr = shown.size() == 1 ? 0f : r * 0.5f;
            item(g, shown.get(i), cx + Mth.cos(a) * rr, cy + Mth.sin(a) * rr + Mth.sin(elapsed * 3 + i) * 3, 2.6f, a * 40f);
        }
        if (splash > 0f) {
            for (int i = 0; i < 10; i++) {
                float a = i * 0.63f + elapsed * 5;
                float rr = r + 10 + splash * 40 * ((i % 3) + 1) / 3f;
                int px = cx + (int) (Math.cos(a) * rr), py = cy + (int) (Math.sin(a) * rr);
                g.fill(px - 2, py - 2, px + 2, py + 2, 0xCCB5652A);
            }
        }
        // Cuillère en bois : la tête sous la souris, le manche vers l'extérieur
        double ang = Math.toDegrees(Math.atan2(my - cy, mx - cx)) + 90;
        g.pose().pushPose();
        g.pose().translate(mx, my, 400);
        g.pose().mulPose(Axis.ZP.rotationDegrees((float) ang));
        g.fill(-3, -r - 30, 3, -6, 0xFF8B5A2B);
        g.fill(-1, -r - 30, 1, -6, 0xFFA06A35);
        disc(g, 0, 0, 9, 0xFF9C6A38);
        disc(g, -1, -1, 6, 0xFFB07A44);
        g.pose().popPose();
    }

    // ---- poêle : secouer de gauche à droite ----

    private void tickToss(int mx, float dt) {
        float r = Math.min(width, height) * 0.30f;
        float inst = 0f;
        if (holding) {
            if (!Double.isNaN(lastX)) inst = (float) (Math.abs(mx - lastX) / Math.max(dt, 1e-3) / r);
            lastX = mx;
        } else {
            lastX = Double.NaN;
        }
        speed = speed * 0.9f + inst * 0.1f;
        float t = 4.5f + 1.5f * Mth.sin(elapsed * 0.8f), lo = t - 1.8f, hi = t + 1.8f;
        if (!holding) {
            setHint("Maintiens le clic et secoue la poêle de gauche à droite", 0xFFE6E8EB);
            progress = Math.max(0f, progress - dt * 0.06f);
        } else if (speed < lo) {
            setHint("Secoue plus vite, ça accroche !", 0xFFFFB86B);
            progress = Math.max(0f, progress - dt * 0.06f);
        } else if (speed > hi) {
            setHint("Doucement, tout va tomber !", 0xFFFF8A80);
            progress = Math.max(0f, progress - dt * 0.22f);
        } else {
            setHint("Ça saute bien, continue", 0xFF9BE59B);
            progress += dt / 4.5f;
            if (jump <= 0.05f) sound(SoundEvents.FIRE_EXTINGUISH, 1.8f);
        }
        // Les ingrédients sautent quand on secoue au bon rythme
        float push = Math.min(1f, speed / Math.max(1f, hi));
        jump = Math.max(0f, jump - dt * 2.2f);
        if (push > 0.5f && jump <= 0f) jump = 0.6f + push * 0.4f;
    }

    private void drawPan(GuiGraphics g, int cx, int cy, int r) {
        float sway = holding && !Double.isNaN(lastX) ? Mth.clamp((float) (lastX - cx) * 0.15f, -r * 0.3f, r * 0.3f) : 0f;
        int px = cx + (int) sway;
        disc(g, px, cy + 6, r + 10, 0x66000000);
        g.fill(px + r, cy - 8, px + r + (int) (r * 0.9f), cy + 8, 0xFF2A2A2D);
        g.fill(px + r + (int) (r * 0.55f), cy - 9, px + r + (int) (r * 0.9f), cy + 9, 0xFF6B4423);
        disc(g, px, cy, r + 8, 0xFF2A2A2D);
        disc(g, px, cy, r, 0xFF3D3E43);
        disc(g, px, cy, (int) (r * 0.75f), 0xFF45464C);
        float h = jump <= 0f ? 0f : Mth.sin(jump / 1f * (float) Math.PI) * r * 0.35f;
        for (int i = 0; i < shown.size(); i++) {
            float a = i * (float) (Math.PI * 2 / Math.max(1, shown.size())) + elapsed * 0.3f;
            float rr = shown.size() == 1 ? 0f : r * 0.45f;
            float s = 2.4f + h / r;   // plus gros en l'air (plus près de nous)
            item(g, shown.get(i), px + Mth.cos(a) * rr, cy + Mth.sin(a) * rr - h * (0.7f + 0.3f * (i % 2)), s, jump * 360f * (i % 2 == 0 ? 1 : -1));
        }
    }

    // ---- planche : découper ----

    private int[] itemBox() {
        int s = 16 * 4;
        int n = Math.max(1, shown.size());
        int w = n * s + (n - 1) * 6;
        int x = width / 2 - w / 2, y = height / 2 + 6 - s / 2;
        return new int[] {x - 6, y - 6, x + w + 6, y + s + 6};
    }

    private void tickCut(int mx, int my) {
        int[] b = itemBox();
        boolean in = mx >= b[0] && mx <= b[2] && my >= b[1] && my <= b[3];
        if (!holding) {
            setHint("Maintiens le clic et tranche l'aliment d'un bord à l'autre", 0xFFE6E8EB);
            inside = false;
            return;
        }
        if (in && !inside) {
            inside = true;
            enterX = mx;
            enterY = my;
            // Un trait qui commence au milieu ne compte pas : il faut entrer par un bord.
            strokeValid = Math.min(Math.min(mx - b[0], b[2] - mx), Math.min(my - b[1], b[3] - my)) < 14;
        } else if (!in && inside) {
            inside = false;
            float len = Mth.sqrt((mx - enterX) * (mx - enterX) + (my - enterY) * (my - enterY));
            float min = Math.min(b[2] - b[0], b[3] - b[1]) * 0.8f;
            if (strokeValid && len >= min) {
                float midX = (enterX + mx) / 2f, midY = (enterY + my) / 2f;
                boolean near = false;
                for (float[] c : cuts) {
                    float ox = (c[0] + c[2]) / 2f - midX, oy = (c[1] + c[3]) / 2f - midY;
                    if (ox * ox + oy * oy < 100) near = true;
                }
                if (near) {
                    setHint("Coupe à un autre endroit", 0xFFFFB86B);
                } else {
                    cuts.add(new float[] {enterX, enterY, mx, my});
                    sound(SoundEvents.SHEEP_SHEAR, 1.2f + cuts.size() * 0.05f);
                    progress = cuts.size() / (float) needCuts;
                    setHint("Tranche ! " + cuts.size() + " / " + needCuts, 0xFF9BE59B);
                }
            } else {
                setHint("Coupe d'un bord à l'autre", 0xFFFFB86B);
            }
        }
    }

    private void drawBoard(GuiGraphics g, int cx, int cy, int r, int mx, int my) {
        int base = switch (boardWood) {
            case "noire" -> 0xFF26272B;
            case "blanche" -> 0xFFE8E6DF;
            default -> 0xFFB98A55;
        };
        int line = switch (boardWood) {
            case "noire" -> 0xFF303136;
            case "blanche" -> 0xFFD8D5CC;
            default -> 0xFFA97A48;
        };
        int w = (int) (r * 1.6f), h = (int) (r * 1.0f);
        g.fill(cx - w + 6, cy - h + 8, cx + w + 6, cy + h + 8, 0x66000000);
        g.fill(cx - w, cy - h, cx + w, cy + h, base);
        for (int i = -h + 6; i < h; i += 9) g.fill(cx - w + 4, cy + i, cx + w - 4, cy + i + 1, line);
        int[] b = itemBox();
        int s = 64;
        for (int i = 0; i < shown.size(); i++) item(g, shown.get(i), b[0] + 6 + i * (s + 6) + s / 2f, b[1] + 6 + s / 2f, 4f, 0f);
        // Traits de coupe
        for (float[] c : cuts) thickLine(g, c[0], c[1], c[2], c[3], 0xEEFFFFFF);
        if (holding && inside) thickLine(g, enterX, enterY, mx, my, 0x88FFFFFF);
        // Couteau sous la souris
        g.pose().pushPose();
        g.pose().translate(mx, my, 400);
        g.pose().mulPose(Axis.ZP.rotationDegrees(-35f));
        g.fill(-2, -46, 4, 0, 0xFFD5D9DE);
        g.fill(-2, -46, 0, 0, 0xFFF3F5F7);
        g.fill(-3, 0, 5, 26, 0xFF2B2B2E);
        g.pose().popPose();
    }

    // ---- commun ----

    private void drawHud(GuiGraphics g, int cx, int cy, int r) {
        g.drawCenteredString(font, title, cx, 14, 0xFFFFFFFF);
        g.drawCenteredString(font, hint, cx, 28, hintColor);
        // Temps restant
        int bw = 160, bx = cx - bw / 2, by = 42;
        float left = Math.max(0f, 1f - elapsed / limit);
        g.fill(bx, by, bx + bw, by + 4, 0x55000000);
        g.fill(bx, by, bx + (int) (bw * left), by + 4, left < 0.25f ? 0xFFFF6B5E : 0xFFE6E8EB);
        // Préparation réussie à …
        int py = height - 26;
        g.fill(bx, py, bx + bw, py + 8, 0x55000000);
        g.fill(bx, py, bx + (int) (bw * Math.min(1f, progress)), py + 8, 0xFF7BD389);
        g.drawCenteredString(font, Component.literal("Préparation"), cx, py - 11, 0xFFB4B8BE);
        if (kind == Qte.PLANCHE) return;
        // Jauge de vitesse : la zone verte bouge, il faut rester dedans.
        int gx = cx + r + 40, gy = cy - r, gh = r * 2;
        float max = kind == Qte.MARMITE ? 14f : 10f;
        float t = kind == Qte.MARMITE ? target() : 4.5f + 1.5f * Mth.sin(elapsed * 0.8f);
        float band = kind == Qte.MARMITE ? 2.2f : 1.8f;
        g.fill(gx, gy, gx + 12, gy + gh, 0x66000000);
        int zTop = gy + gh - (int) (gh * Math.min(1f, (t + band) / max)), zBot = gy + gh - (int) (gh * Math.max(0f, (t - band) / max));
        g.fill(gx, zTop, gx + 12, zBot, 0xAA7BD389);
        int ny = gy + gh - (int) (gh * Math.min(1f, speed / max));
        g.fill(gx - 4, ny - 1, gx + 16, ny + 2, 0xFFFFFFFF);
        g.drawCenteredString(font, Component.literal(kind == Qte.MARMITE ? "Vitesse" : "Rythme"), gx + 6, gy + gh + 6, 0xFFB4B8BE);
    }

    private void setHint(String text, int color) {
        hint = text;
        hintColor = color;
    }

    private void finish(boolean ok) {
        if (sent) return;
        sent = true;
        PacketDistributor.sendToServer(new Qte.Result(pos, ok));
        onClose();
    }

    @Override
    public void removed() {
        // Fermé avant la fin (Échap) : c'est raté.
        if (!sent) {
            sent = true;
            PacketDistributor.sendToServer(new Qte.Result(pos, false));
        }
        super.removed();
    }

    private static void sound(SoundEvent event, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, 0.5f));
    }

    private void item(GuiGraphics g, ItemStack stack, float x, float y, float scale, float rot) {
        g.pose().pushPose();
        g.pose().translate(x, y, 100);
        g.pose().mulPose(Axis.ZP.rotationDegrees(rot));
        g.pose().scale(scale, scale, 1f);
        g.renderItem(stack, -8, -8);
        g.pose().popPose();
    }

    private static void disc(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int dy = -r; dy <= r; dy++) {
            int w = (int) Math.sqrt((double) r * r - (double) dy * dy);
            g.fill(cx - w, cy + dy, cx + w + 1, cy + dy + 1, color);
        }
    }

    private static void thickLine(GuiGraphics g, float x1, float y1, float x2, float y2, int color) {
        float dx = x2 - x1, dy = y2 - y1;
        int steps = (int) Math.max(1, Math.max(Math.abs(dx), Math.abs(dy)) / 2);
        for (int i = 0; i <= steps; i++) {
            int x = (int) (x1 + dx * i / steps), y = (int) (y1 + dy * i / steps);
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            g.fill(x - 1, y - 1, x + 2, y + 2, color);
            g.pose().popPose();
        }
    }
}
