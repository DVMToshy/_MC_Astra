package fr.pandoramc.personnage.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.NativeImage;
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
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Création de personnage des joueurs (maquette « Studio sombre – dock ») : fond noir, personnage en 3D
 * sur un plateau, étapes en haut (Identité, Apparence, Corps, Histoire), choix dans une barre en bas.
 * « Terminer » envoie le personnage et son skin au serveur, qui le met sur le joueur pour tout le monde.
 */
public class PersonnageScreen extends Screen {
    private static final int BG = 0xFF050506;
    private static final int WHITE = 0xFFF5F5F7;
    private static final int MUTED = 0xFF8E8E96;
    private static final int DIM = 0xFF6E6E76;
    private static final int GLASS = 0x10FFFFFF;
    private static final int CHIP = 0x14FFFFFF;
    private static final int CHIP_HOVER = 0x26FFFFFF;
    private static final int TAB_ON = 0xFF2C2D33;
    private static final ResourceLocation HUGE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "ui_huge");

    private static final String[] STEPS = {"Identité", "Apparence", "Corps", "Histoire"};
    private static final int BRAS = -2;

    /** Une catégorie de la barre du bas : options en pastilles et/ou couleurs. */
    private record Cat(String label, int chips, int colors) {}

    private static final Cat[] APPARENCE = {
            new Cat("Teint", -1, CharacterLook.SKIN),
            new Cat("Visage", CharacterLook.FACE, -1),
            new Cat("Yeux", CharacterLook.EYE, CharacterLook.EYE_COLOR),
            new Cat("Sourcils", CharacterLook.BROW, -1),
            new Cat("Nez", CharacterLook.NOSE, -1),
            new Cat("Bouche", CharacterLook.MOUTH, CharacterLook.LIP),
            new Cat("Détails", CharacterLook.MARK, -1),
            new Cat("Cheveux", CharacterLook.HAIR_STYLE, CharacterLook.HAIR_COLOR),
            new Cat("Barbe", CharacterLook.BEARD, -1)};
    private static final Cat[] CORPS = {
            new Cat("Corpulence", CharacterLook.BODY_SHAPE, -1),
            new Cat("Bras", BRAS, -1),
            new Cat("Sous-vêtement", CharacterLook.UNDERWEAR_STYLE, CharacterLook.UNDERWEAR_COLOR)};

    /** Zone cliquable dessinée à l'écran (refaite à chaque image). */
    private record Hit(int x, int y, int w, int h, Runnable action) {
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
    private float yaw = 20;
    private boolean dragging;
    private String error = "";

    private String prenom;
    private String nom;
    private String ville;
    private String histoire;
    private int age;
    private boolean femme;

    private EditBox prenomBox;
    private EditBox nomBox;
    private EditBox villeBox;
    private MultiLineEditBox histoireBox;

    // Disposition (recalculée à chaque init).
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;

    public static void open(CompoundTag data) {
        Minecraft.getInstance().setScreen(new PersonnageScreen(data));
    }

    public PersonnageScreen(CompoundTag data) {
        super(Component.literal("Création de personnage"));
        prenom = data.getString("prenom");
        nom = data.getString("nom");
        ville = data.getString("ville");
        histoire = data.getString("histoire");
        age = data.contains("age") ? data.getInt("age") : 25;
        femme = "femme".equals(data.getString("sexe"));
        int[] values = data.getIntArray("look");
        if (values.length == CharacterLook.FIELDS) {
            for (int i = 0; i < values.length; i++) look.value[i] = Math.floorMod(values[i], CharacterLook.count(i));
            look.slim = data.getBoolean("slim");
        }
    }

    // --- Mise en place -------------------------------------------------------------------------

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
        panelW = Math.min(360, width - 24);
        panelX = (width - panelW) / 2;
        panelH = 84;
        panelY = height - panelH - 8;

        int fieldW = (panelW - 24 - 12) / 3;
        int fy = panelY + 20;
        prenomBox = box(panelX + 12, fy, fieldW, prenom, Personnage.MAX_NAME, v -> prenom = v);
        nomBox = box(panelX + 12 + fieldW + 6, fy, fieldW, nom, Personnage.MAX_NAME, v -> nom = v);
        villeBox = box(panelX + 12 + 2 * (fieldW + 6), fy, fieldW, ville, Personnage.MAX_CITY, v -> ville = v);
        prenomBox.setHint(Component.literal("Clara").withStyle(s -> s.withColor(DIM & 0xFFFFFF)));
        nomBox.setHint(Component.literal("Vidal").withStyle(s -> s.withColor(DIM & 0xFFFFFF)));
        villeBox.setHint(Component.literal("Lyon").withStyle(s -> s.withColor(DIM & 0xFFFFFF)));

        histoireBox = new MultiLineEditBox(font, panelX + 12, panelY + 18, panelW - 24, panelH - 36,
                Component.literal("Qui est ton personnage ? D'où vient-il, pourquoi arrive-t-il en ville ?"),
                Component.literal("Son histoire"));
        histoireBox.setCharacterLimit(Personnage.MAX_STORY);
        histoireBox.setValue(histoire);
        histoireBox.setValueListener(v -> histoire = v);
        addRenderableWidget(histoireBox);
        updateWidgets();
    }

    private EditBox box(int x, int y, int w, String value, int max, java.util.function.Consumer<String> listener) {
        EditBox box = new EditBox(font, x + 6, y + 5, w - 12, 10, Component.empty());
        box.setBordered(false);
        box.setMaxLength(max);
        box.setValue(value);
        box.setTextColor(WHITE);
        box.setResponder(listener);
        addRenderableWidget(box);
        return box;
    }

    private void updateWidgets() {
        boolean identity = step == 0;
        prenomBox.visible = identity;
        nomBox.visible = identity;
        villeBox.visible = identity;
        histoireBox.visible = step == 3;
        if (!identity) {
            prenomBox.setFocused(false);
            nomBox.setFocused(false);
            villeBox.setFocused(false);
        }
        if (step != 3) histoireBox.setFocused(false);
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
        if (target > 0 && (prenom.isBlank() || nom.isBlank())) {
            step = 0;
            error = "Donne un prénom et un nom à ton personnage.";
        } else {
            step = target;
            error = "";
        }
        chipStart = 0;
        updateWidgets();
    }

    private void finish() {
        if (prenom.isBlank() || nom.isBlank()) {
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
            data.putString("prenom", prenom.strip());
            data.putString("nom", nom.strip());
            data.putInt("age", age);
            data.putString("sexe", femme ? "femme" : "homme");
            data.putString("ville", ville.strip());
            data.putString("histoire", histoire.strip());
            data.putIntArray("look", look.value.clone());
            data.putBoolean("slim", look.slim);
            String id = SkinLibrary.idOf(png);
            NativeImage copy = new NativeImage(CharacterLook.RES, CharacterLook.RES, true);
            copy.copyFrom(image);
            SkinCache.put(id, copy);
            if (minecraft.player != null) PlayerSkins.set(minecraft.player.getUUID(), id, look.slim);
            PacketDistributor.sendToServer(new Personnage.SavePayload(data, png));
            step = 4;
            updateWidgets();
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : personnage non envoyé : {}", e.toString());
            error = "Impossible d'enregistrer le personnage.";
        }
    }

    // --- Dessin --------------------------------------------------------------------------------

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        hits.clear();
        // Screen.render dessine d'abord le fond (renderBackground, ci-dessous : tout l'écran), puis les champs de texte.
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, BG);
        // Halo doux derrière le personnage.
        int hx = width / 2;
        int hy = height * 2 / 5;
        for (int i = 6; i >= 1; i--) {
            int rw = width * i / 9;
            int rh = height * i / 8;
            Ui.smoothRound(g, hx - rw / 2, hy - rh / 2, rw, rh, Math.min(rw, rh) / 2, 0x0C2A2D38);
        }

        int bottom = switch (step) {
            case 0, 3 -> panelY;
            case 4 -> height - 70;
            default -> height - 86;
        };
        int top = step == 4 ? 70 : 34;
        float s = Mth.clamp((bottom - top - 14) / 33F, 2F, 9F);
        int feetY = bottom - 12;
        int cx = width / 2;
        int platW = (int) (s * 30);
        int platH = Math.max(8, (int) (s * 5));
        Ui.smoothRound(g, cx - platW / 2 - 1, feetY - platH / 2 - 1, platW + 2, platH + 2, platH / 2 + 1, 0x18FFFFFF);
        Ui.smoothRound(g, cx - platW / 2, feetY - platH / 2, platW, platH, platH / 2, 0xFF17181C);
        renderModel(g, cx, feetY - (int) (s * 0.6F), s);
        if (step != 4) {
            int armX = (int) (s * 15);
            hits.add(new Hit(cx - armX, feetY - (int) (s * 34), 2 * armX, (int) (s * 34), () -> dragging = true));
            round(g, cx - armX - 16, feetY - (int) (s * 18), 16, 16, "‹", mouseX, mouseY, () -> yaw -= 30);
            round(g, cx + armX, feetY - (int) (s * 18), 16, 16, "›", mouseX, mouseY, () -> yaw += 30);
        }

        if (step == 4) {
            renderDone(g, mouseX, mouseY);
        } else {
            renderTop(g, mouseX, mouseY);
            switch (step) {
                case 0 -> renderIdentity(g, mouseX, mouseY);
                case 1 -> renderDock(g, APPARENCE, catApparence, i -> catApparence = i, true, mouseX, mouseY);
                case 2 -> renderDock(g, CORPS, catCorps, i -> catCorps = i, false, mouseX, mouseY);
                default -> renderStory(g);
            }
        }
    }

    private void renderModel(GuiGraphics g, int cx, int feetY, float s) {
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

    private void renderTop(GuiGraphics g, int mouseX, int mouseY) {
        boolean named = !prenom.isBlank() || !nom.isBlank();
        String title = named ? (prenom.strip() + " " + nom.strip()).strip() : "Nouveau personnage";
        g.drawString(font, Ui.modernTitle(font.plainSubstrByWidth(title, 140)), 12, 10, WHITE, false);
        String sub = named ? age + " ans" + (ville.isBlank() ? "" : (femme ? " · Née à " : " · Né à ") + ville.strip())
                : "Commence par qui il est";
        g.drawString(font, Ui.modern(sub), 12, 23, MUTED, false);

        int tw = Math.min(220, width - 2 * 150);
        int tx = (width - tw) / 2;
        Ui.smoothRound(g, tx, 9, tw, 18, 6, GLASS);
        int seg = (tw - 4) / STEPS.length;
        for (int i = 0; i < STEPS.length; i++) {
            int sx = tx + 2 + i * seg;
            boolean on = i == step;
            boolean hover = !on && mouseX >= sx && mouseX < sx + seg && mouseY >= 11 && mouseY < 25;
            if (on) Ui.smoothRound(g, sx, 11, seg, 14, 5, TAB_ON);
            else if (hover) Ui.smoothRound(g, sx, 11, seg, 14, 5, 0x0CFFFFFF);
            String label = STEPS[i] + (i < step ? " ✓" : "");
            Component text = on ? Ui.modernBold(label) : Ui.modern(label);
            g.drawString(font, text, sx + (seg - font.width(text)) / 2, 14, on ? WHITE : i < step ? DIM : 0xFFA0A0A8, false);
            int target = i;
            hits.add(new Hit(sx, 11, seg, 14, () -> go(target)));
        }

        boolean last = step == 3;
        Component next = Ui.modernBold(last ? "Terminer" : "Continuer");
        int bw = font.width(next) + 20;
        int bx = width - bw - 12;
        boolean hover = mouseX >= bx && mouseX < bx + bw && mouseY >= 9 && mouseY < 27;
        Ui.smoothRound(g, bx, 9, bw, 18, 9, hover ? 0xFFFFFFFF : WHITE);
        g.drawString(font, next, bx + 10, 14, 0xFF0B0B0C, false);
        hits.add(new Hit(bx, 9, bw, 18, () -> {
            if (last) finish();
            else go(step + 1);
        }));
        if (!error.isEmpty()) {
            Component e = Ui.modern(error);
            g.drawString(font, e, width - 12 - font.width(e), 31, 0xFFE57373, false);
        }
    }

    private void renderIdentity(GuiGraphics g, int mouseX, int mouseY) {
        Ui.smoothRound(g, panelX, panelY, panelW, panelH, 10, GLASS);
        int fieldW = (panelW - 24 - 12) / 3;
        String[] labels = {"Prénom", "Nom", "Ville de naissance"};
        for (int i = 0; i < 3; i++) {
            int fx = panelX + 12 + i * (fieldW + 6);
            g.drawString(font, Ui.modern(labels[i]), fx, panelY + 9, MUTED, false);
            Ui.smoothRound(g, fx, panelY + 20, fieldW, 20, 6, CHIP);
        }
        int rowY = panelY + 52;
        g.drawString(font, Ui.modern("Âge"), panelX + 12, rowY - 8, MUTED, false);
        round(g, panelX + 12, rowY, 18, 18, "−", mouseX, mouseY, () -> age = Math.max(Personnage.MIN_AGE, age - 1));
        Ui.smoothRound(g, panelX + 33, rowY, 50, 18, 6, CHIP);
        Component ageText = Ui.modernBold(age + " ans");
        g.drawString(font, ageText, panelX + 58 - font.width(ageText) / 2, rowY + 5, WHITE, false);
        round(g, panelX + 86, rowY, 18, 18, "+", mouseX, mouseY, () -> age = Math.min(Personnage.MAX_AGE, age + 1));

        int sx = panelX + 12 + fieldW + 6;
        g.drawString(font, Ui.modern("Sexe"), sx, rowY - 8, MUTED, false);
        int half = (panelW - 12 - (sx - panelX) - 4) / 2;
        chip(g, sx, rowY, half, 18, "Homme", !femme, mouseX, mouseY, () -> femme = false);
        chip(g, sx + half + 4, rowY, half, 18, "Femme", femme, mouseX, mouseY, () -> femme = true);
    }

    private void renderStory(GuiGraphics g) {
        Ui.smoothRound(g, panelX, panelY, panelW, panelH, 10, GLASS);
        g.drawString(font, Ui.modern("Son histoire (facultatif)"), panelX + 12, panelY + 7, MUTED, false);
        Component count = Ui.modern(histoire.length() + " / " + Personnage.MAX_STORY);
        g.drawString(font, count, panelX + panelW - 12 - font.width(count), panelY + 7, MUTED, false);
        g.drawString(font, Ui.modern("Seuls toi et le staff pouvez le lire."), panelX + 12, panelY + panelH - 13, DIM, false);
    }

    private void renderDock(GuiGraphics g, Cat[] cats, int selected, java.util.function.IntConsumer select,
                            boolean dice, int mouseX, int mouseY) {
        // Barre du bas : une case par catégorie (+ « Hasard »).
        List<Component> labels = new ArrayList<>();
        for (Cat cat : cats) labels.add(Ui.modern(cat.label()));
        if (dice) labels.add(Ui.modern("Hasard"));
        int pad = 8;
        int total = 8;
        for (Component c : labels) total += font.width(c) + 2 * pad + 2;
        if (dice) total += 6;
        int dockH = 22;
        int dockY = height - dockH - 8;
        int dx = (width - total) / 2;
        Ui.smoothRound(g, dx - 1, dockY - 1, total + 2, dockH + 2, 9, 0x14FFFFFF);
        Ui.smoothRound(g, dx, dockY, total, dockH, 8, 0xF0111215);
        int x = dx + 4;
        for (int i = 0; i < labels.size(); i++) {
            if (dice && i == cats.length) {
                g.fill(x + 2, dockY + 5, x + 3, dockY + dockH - 5, 0xFF2C2D33);
                x += 6;
            }
            Component c = labels.get(i);
            int w = font.width(c) + 2 * pad;
            boolean on = i == selected;
            boolean hover = mouseX >= x && mouseX < x + w && mouseY >= dockY + 3 && mouseY < dockY + dockH - 3;
            if (on) Ui.smoothRound(g, x, dockY + 3, w, dockH - 6, 6, 0x1FFFFFFF);
            else if (hover) Ui.smoothRound(g, x, dockY + 3, w, dockH - 6, 6, 0x0FFFFFFF);
            g.drawString(font, c, x + pad, dockY + 8, on ? WHITE : 0xFFA0A0A8, false);
            int index = i;
            if (dice && i == cats.length) {
                hits.add(new Hit(x, dockY, w, dockH, () -> {
                    look.randomize(random);
                    refresh();
                }));
            } else {
                hits.add(new Hit(x, dockY, w, dockH, () -> {
                    select.accept(index);
                    chipStart = 0;
                }));
            }
            x += w + 2;
        }

        // Choix de la catégorie : pastilles puis couleurs, au-dessus de la barre.
        Cat cat = cats[selected];
        int rowY = dockY - 22;
        if (cat.chips() == BRAS) {
            chipsRow(g, List.of("Larges", "Fins"), look.slim ? 1 : 0, rowY, cat.label(), mouseX, mouseY, i -> {
                look.slim = i == 1;
                refresh();
            });
        } else if (cat.chips() >= 0) {
            List<String> names = new ArrayList<>();
            for (int i = 0; i < CharacterLook.count(cat.chips()); i++) names.add(CharacterLook.option(cat.chips(), i));
            int field = cat.chips();
            chipsRow(g, names, look.value[field], rowY, cat.label(), mouseX, mouseY, i -> {
                look.value[field] = i;
                refresh();
            });
        }
        if (cat.colors() >= 0) {
            int y = cat.chips() == -1 ? rowY + 2 : rowY - 18;
            swatches(g, cat.colors(), y, cat.chips() == -1 ? cat.label() : "Couleur", mouseX, mouseY);
        }
    }

    /** Une rangée de pastilles centrée, avec flèches quand tout ne tient pas. */
    private void chipsRow(GuiGraphics g, List<String> names, int selected, int y, String label, int mouseX, int mouseY,
                          java.util.function.IntConsumer pick) {
        int maxW = Math.min(width - 40, 520);
        Component lab = Ui.modern(label);
        int labW = font.width(lab) + 8;
        int arrowW = 16;
        int avail = maxW - labW - 2 * (arrowW + 3);
        if (chipStart >= names.size()) chipStart = 0;
        int end = chipStart;
        int used = 0;
        while (end < names.size()) {
            int w = font.width(Ui.modern(names.get(end))) + 14 + 3;
            if (used + w > avail && end > chipStart) break;
            used += w;
            end++;
        }
        boolean left = chipStart > 0;
        boolean right = end < names.size();
        int rowW = labW + used - 3 + (left ? arrowW + 3 : 0) + (right ? arrowW + 3 : 0);
        int x = (width - rowW) / 2;
        g.drawString(font, lab, x, y + 4, MUTED, false);
        x += labW;
        if (left) {
            int back = chipStart;
            chip(g, x, y, arrowW, 15, "‹", false, mouseX, mouseY, () -> chipStart = previousPage(names, back, avail));
            x += arrowW + 3;
        }
        for (int i = chipStart; i < end; i++) {
            int w = font.width(Ui.modern(names.get(i))) + 14;
            int index = i;
            chip(g, x, y, w, 15, names.get(i), i == selected, mouseX, mouseY, () -> pick.accept(index));
            x += w + 3;
        }
        if (right) {
            int next = end;
            chip(g, x, y, arrowW, 15, "›", false, mouseX, mouseY, () -> chipStart = next);
        }
    }

    private int previousPage(List<String> names, int start, int avail) {
        int used = 0;
        int i = start;
        while (i > 0) {
            int w = font.width(Ui.modern(names.get(i - 1))) + 14 + 3;
            if (used + w > avail) break;
            used += w;
            i--;
        }
        return i;
    }

    private void swatches(GuiGraphics g, int field, int y, String label, int mouseX, int mouseY) {
        int n = CharacterLook.count(field);
        int size = 11;
        int gap = 4;
        Component lab = Ui.modern(label + " · ");
        Component name = Ui.modernBold(look.name(field));
        int textW = font.width(lab) + font.width(name) + 10;
        int rowW = n * (size + gap) - gap + textW;
        int x = (width - rowW) / 2;
        g.drawString(font, lab, x, y + 2, MUTED, false);
        g.drawString(font, name, x + font.width(lab), y + 2, WHITE, false);
        x += textW;
        CharacterLook probe = look.copy();
        for (int i = 0; i < n; i++) {
            probe.value[field] = i;
            int color = probe.swatch(field) | 0xFF000000;
            boolean on = look.value[field] == i;
            boolean hover = mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size;
            if (on || hover) Ui.smoothRound(g, x - 2, y - 2, size + 4, size + 4, (size + 4) / 2, on ? WHITE : 0x60FFFFFF);
            if (on) Ui.smoothRound(g, x - 1, y - 1, size + 2, size + 2, (size + 2) / 2, BG);
            Ui.smoothRound(g, x, y, size, size, size / 2, color);
            int index = i;
            hits.add(new Hit(x - 1, y - 1, size + 2, size + 2, () -> {
                look.value[field] = index;
                refresh();
            }));
            x += size + gap;
        }
    }

    private void renderDone(GuiGraphics g, int mouseX, int mouseY) {
        Component small = Ui.modern("Personnage créé");
        g.drawString(font, small, (width - font.width(small)) / 2, 18, MUTED, false);
        Component big = Component.literal("Bienvenue, " + prenom.strip() + ".").withStyle(Style.EMPTY.withFont(HUGE));
        int bw = font.width(big);
        if (bw > width - 20) big = Ui.modernTitle("Bienvenue, " + prenom.strip() + ".");
        g.drawString(font, big, (width - font.width(big)) / 2, 32, WHITE, false);

        Component info = Ui.modern("Ce skin remplace celui de ton compte sur le serveur. Tout le monde le voit déjà.");
        g.drawString(font, info, (width - font.width(info)) / 2, height - 58, 0xFFA0A0A8, false);
        Component edit = Ui.modern("Modifier");
        Component enter = Ui.modernBold("Entrer en ville");
        int w1 = font.width(edit) + 24;
        int w2 = font.width(enter) + 28;
        int x = (width - w1 - w2 - 6) / 2;
        int y = height - 40;
        boolean h1 = mouseX >= x && mouseX < x + w1 && mouseY >= y && mouseY < y + 20;
        Ui.smoothRound(g, x, y, w1, 20, 10, h1 ? 0x26FFFFFF : 0x14FFFFFF);
        g.drawString(font, edit, x + 12, y + 6, WHITE, false);
        hits.add(new Hit(x, y, w1, 20, () -> go(1)));
        int x2 = x + w1 + 6;
        Ui.smoothRound(g, x2, y, w2, 20, 10, WHITE);
        g.drawString(font, enter, x2 + 14, y + 6, 0xFF0B0B0C, false);
        hits.add(new Hit(x2, y, w2, 20, this::onClose));
    }

    private void chip(GuiGraphics g, int x, int y, int w, int h, String label, boolean on, int mouseX, int mouseY,
                      Runnable action) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        Ui.smoothRound(g, x, y, w, h, h / 2, on ? WHITE : hover ? CHIP_HOVER : CHIP);
        Component text = on ? Ui.modernBold(label) : Ui.modern(label);
        g.drawString(font, text, x + (w - font.width(text)) / 2, y + (h - 8) / 2 + 1, on ? 0xFF0B0B0C : 0xFFD8D8DC, false);
        hits.add(new Hit(x, y, w, h, action));
    }

    private void round(GuiGraphics g, int x, int y, int w, int h, String label, int mouseX, int mouseY, Runnable action) {
        chip(g, x, y, w, h, label, false, mouseX, mouseY, action);
    }

    // --- Entrées -------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (int i = hits.size() - 1; i >= 0; i--) {
                Hit hit = hits.get(i);
                if (hit.contains(mouseX, mouseY)) {
                    hit.action().run();
                    setFocused(null);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging) {
            yaw += (float) dragX * 2F;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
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
