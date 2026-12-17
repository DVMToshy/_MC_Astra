package fr.pandoramc.personnage.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.personnage.Personnage;
import fr.pandoramc.station.CharacterLook;
import fr.pandoramc.station.SkinLibrary;
import fr.pandoramc.station.SkinPng;
import fr.pandoramc.station.client.SkinCache;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Création de personnage des joueurs, copie de la maquette « Studio sombre – dock » (1440 × 900).
 *
 * <p>Tout est dessiné dans un canevas virtuel de 1440 de large, avec les mêmes positions, tailles et
 * couleurs que la maquette, puis mis à l'échelle de la fenêtre : l'écran a donc le même aspect quelle que
 * soit l'échelle de l'interface choisie dans les options. Étapes : Identité, Apparence, Corps, Histoire,
 * puis « Bienvenue ». « Terminer » envoie le personnage et son skin au serveur.
 */
public class PersonnageScreen extends Screen {
    // Couleurs de la maquette.
    private static final int BG = 0xFF050506;
    private static final int WHITE = 0xFFF5F5F7;
    private static final int INK = 0xFF0B0B0C;
    private static final int MUTED = 0xFF8E8E96;
    private static final int SOFT = 0xFFA0A0A8;
    private static final int DIM = 0xFF6E6E76;
    private static final int CHIP_TEXT = 0xFFD8D8DC;
    private static final int GLASS = 0x0FFFFFFF;
    private static final int GLASS_EDGE = 0x17FFFFFF;
    private static final int CHIP = 0x12FFFFFF;
    private static final int CHIP_HOVER = 0x24FFFFFF;
    private static final int TAB_ON = 0xFF2C2D33;
    private static final int RED = 0xFFE57373;

    private static final ResourceLocation MEDIUM = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "ui_medium");
    private static final ResourceLocation SEMI = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "ui_semibold");
    private static final ResourceLocation HUGE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "ui_huge");
    private static final String TEX = "textures/gui/personnage/";
    private static final ResourceLocation FOND = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, TEX + "fond.png");
    private static final ResourceLocation PLATEAU = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, TEX + "plateau.png");

    private static final float VW = 1440F;
    private static final String[] STEPS = {"Identité", "Apparence", "Corps", "Histoire"};
    private static final int BRAS = -2;

    /** Une catégorie de la barre du bas : icône, options en pastilles et/ou couleurs. */
    private record Cat(String label, String icon, int chips, int colors) {
        ResourceLocation texture() {
            return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, TEX + "icone_" + icon + ".png");
        }
    }

    private static final Cat[] APPARENCE = {
            new Cat("Teint", "teint", -1, CharacterLook.SKIN),
            new Cat("Visage", "visage", CharacterLook.FACE, -1),
            new Cat("Yeux", "yeux", CharacterLook.EYE, CharacterLook.EYE_COLOR),
            new Cat("Sourcils", "sourcils", CharacterLook.BROW, -1),
            new Cat("Nez", "nez", CharacterLook.NOSE, -1),
            new Cat("Bouche", "bouche", CharacterLook.MOUTH, CharacterLook.LIP),
            new Cat("Détails", "details", CharacterLook.MARK, -1),
            new Cat("Cheveux", "cheveux", CharacterLook.HAIR_STYLE, CharacterLook.HAIR_COLOR),
            new Cat("Barbe", "barbe", CharacterLook.BEARD, -1)};
    private static final Cat[] CORPS = {
            new Cat("Corpulence", "corpulence", CharacterLook.BODY_SHAPE, -1),
            new Cat("Bras", "bras", BRAS, -1),
            new Cat("Sous-vêtement", "sousvetement", CharacterLook.UNDERWEAR_STYLE, CharacterLook.UNDERWEAR_COLOR)};
    private static final Cat HASARD = new Cat("Hasard", "hasard", -1, -1);

    /** Zone cliquable, en coordonnées de la maquette (refaite à chaque image). */
    private record Hit(float x, float y, float w, float h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<Hit> hits = new ArrayList<>();
    private final CharacterLook look = new CharacterLook();
    private final Random random = new Random();
    private final ResourceLocation textureId = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "personnage_preview");
    private NativeImage image;
    private DynamicTexture texture;
    private int[] pixels;
    private PlayerModel<LivingEntity> wide;
    private PlayerModel<LivingEntity> slimModel;

    private int step;
    private int catApparence = 2;
    private int catCorps = 2;
    private int chipStart;
    private float yaw = -18;
    private boolean dragging;
    private String error = "";

    // Identité. focus : 0 aucun, 1 prénom, 2 nom, 3 ville, 4 histoire.
    private final String[] fields = new String[5];
    private int focus;
    private int age;
    private boolean femme;

    /** Échelle : pixels de l'interface par pixel de maquette ; VH = hauteur du canevas virtuel. */
    private float k;
    private float vh;
    private float mx;
    private float my;

    public static void open(CompoundTag data) {
        Minecraft.getInstance().setScreen(new PersonnageScreen(data));
    }

    public PersonnageScreen(CompoundTag data) {
        super(Component.literal("Création de personnage"));
        fields[0] = "";
        fields[1] = data.getString("prenom");
        fields[2] = data.getString("nom");
        fields[3] = data.getString("ville");
        fields[4] = data.getString("histoire");
        age = data.contains("age") ? data.getInt("age") : 25;
        femme = "femme".equals(data.getString("sexe"));
        int[] values = data.getIntArray("look");
        if (values.length == CharacterLook.FIELDS) {
            for (int i = 0; i < values.length; i++) look.value[i] = Math.floorMod(values[i], CharacterLook.count(i));
            look.slim = data.getBoolean("slim");
        }
        focus = fields[1].isEmpty() ? 1 : 0;
    }

    private String prenom() {
        return fields[1].strip();
    }

    private String nom() {
        return fields[2].strip();
    }

    @Override
    protected void init() {
        if (texture == null) {
            image = new NativeImage(CharacterLook.RES, CharacterLook.RES, true);
            texture = new DynamicTexture(image);
            minecraft.getTextureManager().register(textureId, texture);
            wide = new PlayerModel<>(minecraft.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
            slimModel = new PlayerModel<>(minecraft.getEntityModels().bakeLayer(ModelLayers.PLAYER_SLIM), true);
            refresh();
        }
    }

    /** Refait l'image du skin après un changement. */
    private void refresh() {
        int[] px = look.paint();
        pixels = px;
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int abgr = (c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >> 16) & 0xFF);
            image.setPixelRGBA(i % CharacterLook.RES, i / CharacterLook.RES, abgr);
        }
        texture.upload();
    }

    private void go(int target) {
        if (target > 0 && (prenom().isEmpty() || nom().isEmpty())) {
            step = 0;
            error = "Donne un prénom et un nom à ton personnage.";
            focus = prenom().isEmpty() ? 1 : 2;
        } else {
            step = target;
            error = "";
            focus = target == 3 ? 4 : 0;
        }
        chipStart = 0;
    }

    private void finish() {
        if (prenom().isEmpty() || nom().isEmpty()) {
            go(1);
            return;
        }
        try {
            byte[] png = SkinPng.encode(pixels, CharacterLook.RES, CharacterLook.RES);
            if (png.length > SkinLibrary.MAX_BYTES) {
                error = "Skin trop lourd, essaie d'autres choix.";
                return;
            }
            CompoundTag data = new CompoundTag();
            data.putString("prenom", prenom());
            data.putString("nom", nom());
            data.putInt("age", age);
            data.putString("sexe", femme ? "femme" : "homme");
            data.putString("ville", fields[3].strip());
            data.putString("histoire", fields[4].strip());
            data.putIntArray("look", look.value.clone());
            data.putBoolean("slim", look.slim);
            String id = SkinLibrary.idOf(png);
            NativeImage copy = new NativeImage(CharacterLook.RES, CharacterLook.RES, true);
            copy.copyFrom(image);
            SkinCache.put(id, copy);
            if (minecraft.player != null) PlayerSkins.set(minecraft.player.getUUID(), id, look.slim);
            PacketDistributor.sendToServer(new Personnage.SavePayload(data, png));
            step = 4;
            focus = 0;
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : personnage non envoyé : {}", e.toString());
            error = "Impossible d'enregistrer le personnage.";
        }
    }

    // --- Texte (police Inter mise à la taille de la maquette) ----------------------------------

    private static Component styled(String text, ResourceLocation font) {
        return Component.literal(text).withStyle(Style.EMPTY.withFont(font));
    }

    private static float base(ResourceLocation font) {
        return font == HUGE ? 26F : 6.5F;
    }

    /** Largeur d'un texte de {@code size} pixels de maquette. */
    private float width(String text, ResourceLocation font, float size) {
        return font().width(styled(text, font)) * size / base(font);
    }

    private net.minecraft.client.gui.Font font() {
        return minecraft.font;
    }

    /** Écrit un texte dont le milieu des lettres tombe sur {@code centerY}. */
    private void text(GuiGraphics g, String text, ResourceLocation font, float size, float x, float centerY, int color) {
        float scale = size / base(font);
        float mid = font == HUGE ? 18F : 5F;
        g.pose().pushPose();
        g.pose().translate(x, centerY - mid * scale, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font(), styled(text, font), 0, 0, color, false);
        g.pose().popPose();
    }

    private void textCentered(GuiGraphics g, String text, ResourceLocation font, float size, float cx, float cy, int color) {
        text(g, text, font, size, cx - width(text, font, size) / 2, cy, color);
    }

    private static void rect(GuiGraphics g, float x, float y, float w, float h, float r, int color) {
        Ui.smoothRound(g, Math.round(x), Math.round(y), Math.round(w), Math.round(h), Math.round(r), color);
    }

    private boolean hover(float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static void image(GuiGraphics g, ResourceLocation tex, float x, float y, float w, float h, int texW, int texH) {
        Minecraft.getInstance().getTextureManager().getTexture(tex).setFilter(true, false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(w / texW, h / texH, 1);
        g.blit(tex, 0, 0, 0, 0, texW, texH, texW, texH);
        g.pose().popPose();
        RenderSystem.disableBlend();
    }

    // --- Dessin --------------------------------------------------------------------------------

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Tout est dessiné dans render().
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        hits.clear();
        k = width / VW;
        vh = height / k;
        mx = mouseX / k;
        my = mouseY / k;
        g.fill(0, 0, width, height, BG);
        g.pose().pushPose();
        g.pose().scale(k, k, 1);
        image(g, FOND, 0, 0, VW, vh, 720, 450);

        switch (step) {
            case 0 -> renderIdentity(g);
            case 1 -> renderDockStep(g, APPARENCE, catApparence, true);
            case 2 -> renderDockStep(g, CORPS, catCorps, false);
            case 3 -> renderStory(g);
            default -> renderDone(g);
        }
        if (step < 4) renderTop(g);
        g.pose().popPose();
    }

    /** Plateau rond et personnage en 3D dont les pieds sont au centre du plateau. */
    private void stage(GuiGraphics g, float cx, float feetY, float figureH, boolean arrows) {
        image(g, PLATEAU, cx - 250, feetY - 40 - 20, 500, 180, 1000, 360);
        float s = figureH / 32F;
        renderModel(g, cx, feetY, s);
        hits.add(new Hit(cx - 9 * s, feetY - 33 * s, 18 * s, 33 * s, () -> dragging = true));
        if (arrows) {
            float ay = feetY - figureH * 0.5F;
            roundButton(g, cx - 300, ay, "‹", () -> yaw -= 30);
            roundButton(g, cx + 252, ay, "›", () -> yaw += 30);
        }
    }

    private void roundButton(GuiGraphics g, float x, float cy, String label, Runnable action) {
        float y = cy - 24;
        rect(g, x, y, 48, 48, 24, hover(x, y, 48, 48) ? CHIP_HOVER : CHIP);
        textCentered(g, label, MEDIUM, 22, x + 24, cy, WHITE);
        hits.add(new Hit(x, y, 48, 48, action));
    }

    private void renderModel(GuiGraphics g, float cx, float feetY, float s) {
        PlayerModel<LivingEntity> model = look.slim ? slimModel : wide;
        model.young = false;
        model.crouching = false;
        model.riding = false;
        model.head.xRot = 0;
        model.head.yRot = 0;
        model.hat.copyFrom(model.head);
        model.rightArm.zRot = 0.06F;
        model.leftArm.zRot = -0.06F;
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        g.flush();
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, feetY, 150);
        pose.scale(s * 16, s * 16, -s * 16);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.translate(0, -1.5F, 0);
        Lighting.setupForEntityInInventory();
        VertexConsumer consumer = g.bufferSource().getBuffer(model.renderType(textureId));
        model.renderToBuffer(pose, consumer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, -1);
        g.flush();
        Lighting.setupFor3DItems();
        pose.popPose();
    }

    private void renderTop(GuiGraphics g) {
        boolean named = !prenom().isEmpty() || !nom().isEmpty();
        String title = named ? (prenom() + " " + nom()).strip() : "Nouveau personnage";
        text(g, title, HUGE, 32, 48, 59, WHITE);
        String sub = named ? age + " ans" + (fields[3].isBlank() ? "" : (femme ? " · Née à " : " · Né à ") + fields[3].strip())
                : "Commence par qui il est";
        text(g, sub, MEDIUM, 14, 48, 92, MUTED);

        // Étapes : pilule de 500 × 42 centrée.
        float tx = 470;
        float ty = 40;
        rect(g, tx, ty, 500, 42, 14, GLASS);
        float seg = 492F / STEPS.length;
        for (int i = 0; i < STEPS.length; i++) {
            float sx = tx + 4 + i * seg;
            boolean on = i == step;
            if (on) rect(g, sx, ty + 4, seg, 34, 10, TAB_ON);
            else if (hover(sx, ty + 4, seg, 34)) rect(g, sx, ty + 4, seg, 34, 10, 0x0CFFFFFF);
            String label = STEPS[i] + (i < step ? "  ✓" : "");
            textCentered(g, label, on ? SEMI : MEDIUM, 13, sx + seg / 2, ty + 21, on ? WHITE : i < step ? DIM : SOFT);
            int target = i;
            hits.add(new Hit(sx, ty + 4, seg, 34, () -> go(target)));
        }

        boolean last = step == 3;
        String next = last ? "Terminer" : "Continuer";
        float bw = width(next, SEMI, 14) + 52;
        float bx = VW - 48 - bw;
        rect(g, bx, 40, bw, 44, 22, hover(bx, 40, bw, 44) ? 0xFFFFFFFF : WHITE);
        textCentered(g, next, SEMI, 14, bx + bw / 2, 62, INK);
        hits.add(new Hit(bx, 40, bw, 44, () -> {
            if (last) finish();
            else go(step + 1);
        }));
        if (!error.isEmpty()) {
            text(g, error, MEDIUM, 13, VW - 48 - width(error, MEDIUM, 13), 104, RED);
        }
    }

    // --- Identité ------------------------------------------------------------------------------

    private void renderIdentity(GuiGraphics g) {
        float panelH = 226;
        float panelY = vh - 84 - panelH;
        float feet = panelY - 80;
        stage(g, 720, feet, Math.min(440, feet - 90), false);

        float px = 300;
        rect(g, px - 1, panelY - 1, 842, panelH + 2, 25, GLASS_EDGE);
        rect(g, px, panelY, 840, panelH, 24, 0xF0101114);
        rect(g, px, panelY, 840, panelH, 24, GLASS);
        float colW = (840 - 48 - 32) / 3F;
        String[] labels = {"Prénom", "Nom", "Ville de naissance"};
        String[] hints = {"Clara", "Vidal", "Lyon"};
        for (int i = 0; i < 3; i++) {
            float fx = px + 24 + i * (colW + 16);
            text(g, labels[i], MEDIUM, 12, fx, panelY + 31, MUTED);
            field(g, i + 1, fx, panelY + 46, colW, 44, hints[i]);
        }
        float rowY = panelY + 24 + 66 + 16;
        text(g, "Âge", MEDIUM, 12, px + 24, rowY + 7, MUTED);
        float by = rowY + 22;
        square(g, px + 24, by, "−", () -> age = Math.max(Personnage.MIN_AGE, age - 1));
        rect(g, px + 76, by, colW - 104, 44, 12, CHIP);
        textCentered(g, age + " ans", MEDIUM, 15, px + 76 + (colW - 104) / 2, by + 22, WHITE);
        square(g, px + 24 + colW - 44, by, "+", () -> age = Math.min(Personnage.MAX_AGE, age + 1));

        float sx = px + 24 + colW + 16;
        text(g, "Sexe", MEDIUM, 12, sx, rowY + 7, MUTED);
        float half = (2 * colW + 16 - 8) / 2;
        choice(g, sx, by, half, "Homme", !femme, () -> femme = false);
        choice(g, sx + half + 8, by, half, "Femme", femme, () -> femme = true);
        text(g, "Prénom et nom obligatoires. Âge de 18 à 80 ans.", MEDIUM, 12, px + 24, panelY + panelH - 26, DIM);
    }

    private void square(GuiGraphics g, float x, float y, String label, Runnable action) {
        rect(g, x, y, 44, 44, 12, hover(x, y, 44, 44) ? CHIP_HOVER : CHIP);
        textCentered(g, label, MEDIUM, 15, x + 22, y + 22, WHITE);
        hits.add(new Hit(x, y, 44, 44, action));
    }

    private void choice(GuiGraphics g, float x, float y, float w, String label, boolean on, Runnable action) {
        rect(g, x, y, w, 44, 12, on ? WHITE : hover(x, y, w, 44) ? CHIP_HOVER : CHIP);
        textCentered(g, label, on ? SEMI : MEDIUM, 13, x + w / 2, y + 22, on ? INK : CHIP_TEXT);
        hits.add(new Hit(x, y, w, 44, action));
    }

    /** Champ de texte d'une ligne (police Inter), avec curseur qui clignote quand il est actif. */
    private void field(GuiGraphics g, int index, float x, float y, float w, float h, String hint) {
        boolean active = focus == index;
        if (active) rect(g, x - 1, y - 1, w + 2, h + 2, 13, 0x40FFFFFF);
        rect(g, x, y, w, h, 12, active ? 0xFF1E1F24 : CHIP);
        String value = fields[index];
        float cy = y + h / 2;
        if (value.isEmpty() && !active) {
            text(g, hint, MEDIUM, 15, x + 14, cy, DIM);
        } else {
            String shown = value;
            while (width(shown, MEDIUM, 15) > w - 30 && shown.length() > 1) shown = shown.substring(1);
            text(g, shown, MEDIUM, 15, x + 14, cy, WHITE);
            if (active && (Util.getMillis() / 500) % 2 == 0) {
                float cx = x + 14 + width(shown, MEDIUM, 15) + 2;
                g.fill(Math.round(cx), Math.round(cy - 9), Math.round(cx) + 1, Math.round(cy + 9), WHITE);
            }
        }
        hits.add(new Hit(x, y, w, h, () -> focus = index));
    }

    // --- Histoire ------------------------------------------------------------------------------

    private void renderStory(GuiGraphics g) {
        float panelH = 226;
        float panelY = vh - 84 - panelH;
        float feet = panelY - 80;
        stage(g, 720, feet, Math.min(440, feet - 90), false);

        float px = 300;
        rect(g, px - 1, panelY - 1, 842, panelH + 2, 25, GLASS_EDGE);
        rect(g, px, panelY, 840, panelH, 24, 0xF0101114);
        rect(g, px, panelY, 840, panelH, 24, GLASS);
        text(g, "Son histoire (facultatif)", MEDIUM, 12, px + 24, panelY + 31, MUTED);
        String count = fields[4].length() + " / " + Personnage.MAX_STORY;
        text(g, count, MEDIUM, 12, px + 816 - width(count, MEDIUM, 12), panelY + 31, MUTED);

        float ax = px + 24;
        float ay = panelY + 46;
        float aw = 792;
        float ah = 120;
        boolean active = focus == 4;
        if (active) rect(g, ax - 1, ay - 1, aw + 2, ah + 2, 13, 0x40FFFFFF);
        rect(g, ax, ay, aw, ah, 12, active ? 0xFF1E1F24 : CHIP);
        hits.add(new Hit(ax, ay, aw, ah, () -> focus = 4));
        String value = fields[4];
        float scale = 15 / 6.5F;
        if (value.isEmpty() && !active) {
            text(g, "Qui est ton personnage ? D'où vient-il, pourquoi arrive-t-il en ville ?", MEDIUM, 15, ax + 14, ay + 24, DIM);
        } else {
            List<FormattedCharSequence> lines = font().split(FormattedText.of(value, Style.EMPTY.withFont(MEDIUM)),
                    (int) ((aw - 28) / scale));
            int max = 4;
            int first = Math.max(0, lines.size() - max);
            float ly = ay + 24;
            FormattedCharSequence lastLine = FormattedCharSequence.EMPTY;
            for (int i = first; i < lines.size(); i++) {
                g.pose().pushPose();
                g.pose().translate(ax + 14, ly - 5 * scale, 0);
                g.pose().scale(scale, scale, 1);
                g.drawString(font(), lines.get(i), 0, 0, WHITE, false);
                g.pose().popPose();
                lastLine = lines.get(i);
                ly += 24;
            }
            if (active && (Util.getMillis() / 500) % 2 == 0) {
                boolean newLine = value.endsWith("\n") || lines.isEmpty();
                float cx = ax + 14 + (newLine ? 0 : font().width(lastLine) * scale) + 2;
                float cy = newLine ? ly : ly - 24;
                g.fill(Math.round(cx), Math.round(cy - 9), Math.round(cx) + 1, Math.round(cy + 9), WHITE);
            }
        }
        text(g, "Seuls toi et le staff pouvez lire ce texte.", MEDIUM, 12, px + 24, panelY + panelH - 26, DIM);
    }

    // --- Apparence et Corps : plateau, pastilles et barre du bas ---------------------------------

    private void renderDockStep(GuiGraphics g, Cat[] cats, int selected, boolean dice) {
        float dockY = vh - 118;
        float chipsY = dockY - 66;
        Cat cat = cats[selected];
        boolean twoRows = cat.chips() != -1 && cat.colors() >= 0;
        float rowTop = twoRows ? chipsY - 46 : chipsY;
        float feet = rowTop - 66;
        stage(g, 720, feet, Math.min(540, feet - 110), true);

        if (!dice) {
            // Corps : rappel des choix à gauche.
            float cardY = 300 - (900 - vh) / 2;
            rect(g, 47, cardY - 1, 252, 158, 21, GLASS_EDGE);
            rect(g, 48, cardY, 250, 156, 20, 0xF00C0D10);
            text(g, "Corpulence", MEDIUM, 12, 66, cardY + 25, MUTED);
            text(g, look.name(CharacterLook.BODY_SHAPE), SEMI, 17, 66, cardY + 52, WHITE);
            text(g, "Bras", MEDIUM, 12, 66, cardY + 88, MUTED);
            text(g, look.slim ? "Fins" : "Larges", SEMI, 17, 66, cardY + 115, WHITE);
        }

        // Barre du bas (dock) : icône + nom de chaque catégorie.
        List<Cat> items = new ArrayList<>(List.of(cats));
        if (dice) items.add(HASARD);
        float itemW = 72;
        float sep = dice ? 21 : 0;
        float dockW = items.size() * itemW + (items.size() - 1) * 4 + 20 + sep;
        float dx = 720 - dockW / 2;
        rect(g, dx - 1, dockY - 1, dockW + 2, 78, 25, GLASS_EDGE);
        rect(g, dx, dockY, dockW, 76, 24, 0xF0111215);
        float x = dx + 10;
        for (int i = 0; i < items.size(); i++) {
            Cat item = items.get(i);
            if (dice && item == HASARD) {
                g.fill(Math.round(x + 8), Math.round(dockY + 18), Math.round(x + 9), Math.round(dockY + 58), 0xFF2C2D33);
                x += sep;
            }
            boolean on = i == selected && item != HASARD;
            boolean over = hover(x, dockY + 9, itemW, 58);
            if (on) rect(g, x, dockY + 9, itemW, 58, 16, 0x1AFFFFFF);
            else if (over) rect(g, x, dockY + 9, itemW, 58, 16, 0x0DFFFFFF);
            int tint = on ? WHITE : SOFT;
            RenderSystem.setShaderColor(((tint >> 16) & 0xFF) / 255F, ((tint >> 8) & 0xFF) / 255F, (tint & 0xFF) / 255F, 1F);
            image(g, item.texture(), x + itemW / 2 - 11, dockY + 17, 22, 22, 64, 64);
            RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
            textCentered(g, item.label(), MEDIUM, 11, x + itemW / 2, dockY + 52, tint);
            int index = i;
            if (item == HASARD) {
                hits.add(new Hit(x, dockY + 9, itemW, 58, () -> {
                    look.randomize(random);
                    refresh();
                }));
            } else {
                hits.add(new Hit(x, dockY + 9, itemW, 58, () -> {
                    if (dice) catApparence = index;
                    else catCorps = index;
                    chipStart = 0;
                }));
            }
            x += itemW + 4;
        }

        // Choix de la catégorie au-dessus de la barre.
        if (cat.chips() == BRAS) {
            chipsRow(g, cat.label(), List.of("Larges", "Fins"), look.slim ? 1 : 0, chipsY, i -> {
                look.slim = i == 1;
                refresh();
            });
        } else if (cat.chips() >= 0) {
            List<String> names = new ArrayList<>();
            for (int i = 0; i < CharacterLook.count(cat.chips()); i++) names.add(CharacterLook.option(cat.chips(), i));
            int field = cat.chips();
            chipsRow(g, cat.label(), names, look.value[field], chipsY, i -> {
                look.value[field] = i;
                refresh();
            });
        }
        if (cat.colors() >= 0) {
            swatches(g, cat.colors(), twoRows ? chipsY - 46 : chipsY, twoRows ? "Couleur" : cat.label());
        }
    }

    /** Pastilles de 38 de haut, centrées, avec flèches quand toutes ne tiennent pas. */
    private void chipsRow(GuiGraphics g, String label, List<String> names, int selected, float y,
                          java.util.function.IntConsumer pick) {
        float labW = width(label, MEDIUM, 13) + 16;
        float arrowW = 38;
        float avail = Math.min(VW - 120, 1100) - labW - 2 * (arrowW + 8);
        if (chipStart >= names.size()) chipStart = 0;
        int end = chipStart;
        float used = 0;
        while (end < names.size()) {
            float w = chipW(names.get(end)) + 8;
            if (used + w > avail && end > chipStart) break;
            used += w;
            end++;
        }
        boolean left = chipStart > 0;
        boolean right = end < names.size();
        float rowW = labW + used - 8 + (left ? arrowW + 8 : 0) + (right ? arrowW + 8 : 0);
        float x = 720 - rowW / 2;
        text(g, label, MEDIUM, 13, x, y + 19, MUTED);
        x += labW;
        if (left) {
            int back = chipStart;
            chip(g, x, y, arrowW, "‹", false, () -> chipStart = previousPage(names, back, avail));
            x += arrowW + 8;
        }
        for (int i = chipStart; i < end; i++) {
            float w = chipW(names.get(i));
            int index = i;
            chip(g, x, y, w, names.get(i), i == selected, () -> pick.accept(index));
            x += w + 8;
        }
        if (right) {
            int next = end;
            chip(g, x, y, arrowW, "›", false, () -> chipStart = next);
        }
    }

    private float chipW(String name) {
        return width(name, MEDIUM, 13) + 36;
    }

    private int previousPage(List<String> names, int start, float avail) {
        float used = 0;
        int i = start;
        while (i > 0) {
            float w = chipW(names.get(i - 1)) + 8;
            if (used + w > avail) break;
            used += w;
            i--;
        }
        return i;
    }

    private void chip(GuiGraphics g, float x, float y, float w, String label, boolean on, Runnable action) {
        rect(g, x, y, w, 38, 19, on ? WHITE : hover(x, y, w, 38) ? CHIP_HOVER : CHIP);
        textCentered(g, label, on ? SEMI : MEDIUM, 13, x + w / 2, y + 19, on ? INK : CHIP_TEXT);
        hits.add(new Hit(x, y, w, 38, action));
    }

    /** Ronds de couleur de 26, celui choisi entouré de blanc. */
    private void swatches(GuiGraphics g, int field, float y, String label) {
        int n = CharacterLook.count(field);
        float size = 26;
        float gap = 10;
        String name = look.name(field);
        float labW = width(label + "  ·  ", MEDIUM, 13);
        float nameW = width(name, SEMI, 13);
        float rowW = labW + nameW + 20 + n * (size + gap) - gap;
        float x = 720 - rowW / 2;
        float cy = y + 19;
        text(g, label + "  ·  ", MEDIUM, 13, x, cy, MUTED);
        text(g, name, SEMI, 13, x + labW, cy, WHITE);
        x += labW + nameW + 20;
        CharacterLook probe = look.copy();
        for (int i = 0; i < n; i++) {
            probe.value[field] = i;
            int color = probe.swatch(field) | 0xFF000000;
            boolean on = look.value[field] == i;
            float sy = cy - size / 2;
            if (on) {
                rect(g, x - 4, sy - 4, size + 8, size + 8, (size + 8) / 2, WHITE);
                rect(g, x - 2, sy - 2, size + 4, size + 4, (size + 4) / 2, BG);
            } else if (hover(x, sy, size, size)) {
                rect(g, x - 3, sy - 3, size + 6, size + 6, (size + 6) / 2, 0x50FFFFFF);
            }
            rect(g, x, sy, size, size, size / 2, color);
            int index = i;
            hits.add(new Hit(x - 4, sy - 4, size + 8, size + 8, () -> {
                look.value[field] = index;
                refresh();
            }));
            x += size + gap;
        }
    }

    // --- Fin -----------------------------------------------------------------------------------

    private void renderDone(GuiGraphics g) {
        float feet = vh - 260;
        stage(g, 720, feet, Math.min(560, feet - 190), false);
        textCentered(g, "Personnage créé", MEDIUM, 14, 720, 74, MUTED);
        String big = "Bienvenue, " + prenom() + ".";
        float size = Math.min(52, 52 * 1100 / Math.max(1, width(big, HUGE, 52)));
        textCentered(g, big, HUGE, size, 720, 128, WHITE);
        textCentered(g, "Ce skin remplace celui de ton compte sur le serveur. Tout le monde le voit déjà.",
                MEDIUM, 14, 720, vh - 160, SOFT);
        String edit = "Modifier";
        String enter = "Entrer en ville";
        float w1 = width(edit, MEDIUM, 15) + 52;
        float w2 = width(enter, SEMI, 15) + 68;
        float x = 720 - (w1 + w2 + 10) / 2;
        float y = vh - 124;
        rect(g, x, y, w1, 50, 25, hover(x, y, w1, 50) ? CHIP_HOVER : CHIP);
        textCentered(g, edit, MEDIUM, 15, x + w1 / 2, y + 25, WHITE);
        hits.add(new Hit(x, y, w1, 50, () -> go(1)));
        float x2 = x + w1 + 10;
        rect(g, x2, y, w2, 50, 25, WHITE);
        textCentered(g, enter, SEMI, 15, x2 + w2 / 2, y + 25, INK);
        hits.add(new Hit(x2, y, w2, 50, this::onClose));
    }

    // --- Entrées -------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && k > 0) {
            double vx = mouseX / k;
            double vy = mouseY / k;
            for (int i = hits.size() - 1; i >= 0; i--) {
                Hit hit = hits.get(i);
                if (hit.contains(vx, vy)) {
                    focus = 0;
                    hit.action().run();
                    return true;
                }
            }
            focus = 0;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging) {
            yaw += (float) (dragX / k) * 0.6F;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private int maxLength(int index) {
        return switch (index) {
            case 3 -> Personnage.MAX_CITY;
            case 4 -> Personnage.MAX_STORY;
            default -> Personnage.MAX_NAME;
        };
    }

    private void type(String text) {
        if (focus == 0) return;
        StringBuilder clean = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c == '\n' && focus == 4) clean.append(c);
            else if (c >= ' ' && c != '\u00A7' && c != 127) clean.append(c);
        }
        String value = fields[focus] + clean;
        if (value.length() > maxLength(focus)) value = value.substring(0, maxLength(focus));
        fields[focus] = value;
        if (focus <= 2) error = "";
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (focus != 0) {
            type(String.valueOf(codePoint));
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (focus != 0) {
            String value = fields[focus];
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                if (!value.isEmpty()) {
                    if (Screen.hasControlDown()) {
                        String trimmed = value.stripTrailing();
                        int cut = Math.max(trimmed.lastIndexOf(' '), trimmed.lastIndexOf('\n')) + 1;
                        fields[focus] = trimmed.substring(0, cut);
                    } else {
                        fields[focus] = value.substring(0, value.length() - 1);
                    }
                }
                return true;
            }
            if (Screen.isPaste(keyCode)) {
                type(minecraft.keyboardHandler.getClipboard());
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                if (focus == 4) type("\n");
                else if (focus < 3) focus++;
                else go(1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_TAB) {
                if (step == 0) focus = focus % 3 + 1;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                focus = 0;
                return true;
            }
            // Les autres touches (lettres…) arrivent par charTyped ; on ne laisse pas passer l'inventaire.
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        if (texture != null) {
            minecraft.getTextureManager().release(textureId);
            texture = null;
        }
        super.removed();
    }
}
