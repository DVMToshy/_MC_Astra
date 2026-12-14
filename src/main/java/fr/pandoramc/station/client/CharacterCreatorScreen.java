package fr.pandoramc.station.client;

import java.util.Random;

import com.mojang.blaze3d.platform.NativeImage;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.station.CharacterLook;
import fr.pandoramc.station.SkinLibrary;
import fr.pandoramc.station.SkinPng;
import fr.pandoramc.station.StationNetwork;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Créateur de personnage (en caleçon) : peau, forme du visage, yeux, sourcils, nez, bouche, lèvres,
 * détails de peau, cheveux, barbe, corps. Le skin est fabriqué à partir de ces choix (voir
 * {@link CharacterLook}), avec un aperçu de face, de dos et un gros plan du visage. « Retoucher » ouvre l'éditeur au pixel ; « Appliquer » met le skin sur le PNJ choisi.
 * Prévu pour servir aussi, plus tard, à la création de personnage des joueurs à leur arrivée.
 */
public class CharacterCreatorScreen extends Screen {
    private static final int W = 400;
    private static final int H = 248;
    private static final int ROW_Y = 26;
    private static final int ROW_STEP = 16;
    private static final int STYLE_X = 226;
    private static final int COLOR_X = 336;
    /** Lignes : libellé, champ de style, champ de couleur (-1 = aucun). */
    private static final Object[][] ROWS = {
            {"Peau", CharacterLook.SKIN, -1},
            {"Visage", CharacterLook.FACE, -1},
            {"Yeux", CharacterLook.EYE, CharacterLook.EYE_COLOR},
            {"Sourcils", CharacterLook.BROW, -1},
            {"Nez", CharacterLook.NOSE, -1},
            {"Bouche", CharacterLook.MOUTH, CharacterLook.LIP},
            {"Détails", CharacterLook.MARK, -1},
            {"Cheveux", CharacterLook.HAIR_STYLE, CharacterLook.HAIR_COLOR},
            {"Barbe", CharacterLook.BEARD, -1},
            {"Corps", CharacterLook.BODY_SHAPE, -1},
            {"Caleçon", CharacterLook.UNDERWEAR_STYLE, CharacterLook.UNDERWEAR_COLOR}};

    /** Dernier personnage créé, gardé pendant la partie (pour viser un PNJ puis revenir). */
    private static CharacterLook last = new CharacterLook();

    /** Où va le skin quand on clique « Appliquer ». */
    public interface Target {
        String label();

        boolean available();

        void apply(byte[] png, NativeImage copy, boolean slim);

        /** Le PNJ dont le menu de configuration est ouvert. */
        static Target npcMenu() {
            return new Target() {
                @Override
                public String label() {
                    return "Pour le PNJ en cours de configuration";
                }

                @Override
                public boolean available() {
                    return true;
                }

                @Override
                public void apply(byte[] png, NativeImage copy, boolean slim) {
                    EditScreen.upload(png, copy, slim);
                }
            };
        }

        /** Un PNJ visé (menu admin F6) ; {@code entityId} &lt; 0 = aucun. */
        static Target entity(int entityId, String name) {
            return new Target() {
                @Override
                public String label() {
                    return entityId >= 0 ? "Pour « " + name + " »" : "Vise un PNJ puis F6 pour l'appliquer";
                }

                @Override
                public boolean available() {
                    return entityId >= 0;
                }

                @Override
                public void apply(byte[] png, NativeImage copy, boolean slim) {
                    SkinCache.put(SkinLibrary.idOf(png), copy);
                    PacketDistributor.sendToServer(new StationNetwork.ApplySkinPayload(entityId, png, slim));
                }
            };
        }
    }

    private final Screen parent;
    private final Target target;
    private final CharacterLook look = last.copy();
    private final Random random = new Random();
    private final long openedAt = Util.getMillis();
    private NativeImage image;
    private DynamicTexture texture;
    private final ResourceLocation textureId = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "character_preview");
    private SkinEditor editor;
    /** Derniers pixels dessinés (ARGB), pour un PNG compact. */
    private int[] pixels;
    private Ui.FlatButton armsButton;
    private Ui.FlatButton applyButton;
    private int x0;
    private int y0;

    public CharacterCreatorScreen(Screen parent, Target target) {
        super(Component.literal("Créateur de personnage"));
        this.parent = parent;
        this.target = target;
    }

    @Override
    protected void init() {
        x0 = (width - W) / 2;
        y0 = (height - H) / 2;
        if (texture == null) {
            image = new NativeImage(CharacterLook.RES, CharacterLook.RES, true);
            texture = new DynamicTexture(image);
            minecraft.getTextureManager().register(textureId, texture);
            refresh();
        }
        for (int r = 0; r < ROWS.length; r++) {
            int y = y0 + ROW_Y + r * ROW_STEP;
            int style = (int) ROWS[r][1];
            int color = (int) ROWS[r][2];
            addRenderableWidget(new Ui.FlatButton(x0 + STYLE_X, y, 12, 13, Component.literal("<"), b -> change(style, -1)));
            addRenderableWidget(new Ui.FlatButton(x0 + STYLE_X + 92, y, 12, 13, Component.literal(">"), b -> change(style, 1)));
            if (color >= 0) {
                addRenderableWidget(new Ui.FlatButton(x0 + COLOR_X, y, 12, 13, Component.literal("<"), b -> change(color, -1)));
                addRenderableWidget(new Ui.FlatButton(x0 + COLOR_X + 38, y, 12, 13, Component.literal(">"), b -> change(color, 1)));
            }
        }
        int armsY = y0 + ROW_Y + ROWS.length * ROW_STEP;
        armsButton = addRenderableWidget(new Ui.FlatButton(x0 + STYLE_X, armsY, 104, 13, Component.literal(""), b -> {
            look.slim = !look.slim;
            refresh();
        }));
        addRenderableWidget(new Ui.FlatButton(x0 + 8, y0 + 188, 70, 14, Component.literal("Aléatoire"), b -> {
            look.randomize(random);
            refresh();
        }));
        addRenderableWidget(new Ui.FlatButton(x0 + 82, y0 + 188, 70, 14, Component.literal("Retoucher"), b -> retouch()));
        addRenderableWidget(new Ui.FlatButton(x0 + 8, y0 + 224, 70, 14, Component.literal("Retour"), b -> onClose()));
        applyButton = addRenderableWidget(new Ui.FlatButton(x0 + 82, y0 + 224, 70, 14, Component.literal("Appliquer"),
                b -> apply()));
        updateButtons();
    }

    private void change(int field, int delta) {
        look.step(field, delta);
        refresh();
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
        last = look.copy();
        updateButtons();
    }

    private void updateButtons() {
        if (armsButton != null) armsButton.setMessage(Component.literal(look.slim ? "Bras fins" : "Bras larges"));
        if (applyButton != null) applyButton.active = target.available();
    }

    private NativeImage copyImage() {
        NativeImage copy = new NativeImage(CharacterLook.RES, CharacterLook.RES, true);
        copy.copyFrom(image);
        return copy;
    }

    private void retouch() {
        editor = new SkinEditor(copyImage(), look.slim, () -> editor = null, (png, copy, slim) -> {
            if (target.available()) {
                target.apply(png, copy, slim);
                onClose();
            } else {
                copy.close();
            }
        });
    }

    private void apply() {
        if (!target.available()) return;
        try {
            byte[] png = SkinPng.encode(pixels, CharacterLook.RES, CharacterLook.RES);
            if (png.length > SkinLibrary.MAX_BYTES) return;
            target.apply(png, copyImage(), look.slim);
            onClose();
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : skin non appliqué : {}", e.toString());
        }
    }

    // --- Dessin ----------------------------------------------------------------------------

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        // Libellés et choix (au-dessus du fond, sous les bulles).
        for (int r = 0; r < ROWS.length; r++) {
            int y = y0 + ROW_Y + r * ROW_STEP;
            int style = (int) ROWS[r][1];
            int color = (int) ROWS[r][2];
            g.drawString(font, (String) ROWS[r][0], x0 + 164, y + 3, Ui.MUTED, false);
            String name = font.plainSubstrByWidth(look.name(style), 78);
            g.drawCenteredString(font, name, x0 + STYLE_X + 52, y + 3, Ui.TEXT);
            int swatchField = color >= 0 ? color : style == CharacterLook.SKIN ? style : -1;
            if (swatchField >= 0) {
                int sx = x0 + COLOR_X + 15;
                g.fill(sx, y + 1, sx + 20, y + 12, look.swatch(swatchField));
                Ui.outline(g, sx, y + 1, 20, 11, 0x40FFFFFF);
            }
        }
        g.drawString(font, "Bras", x0 + 164, y0 + ROW_Y + ROWS.length * ROW_STEP + 3, Ui.MUTED, false);
        String label = font.plainSubstrByWidth(target.label(), 146);
        g.drawString(font, label, x0 + 8, y0 + 210, target.available() ? Ui.MUTED : Ui.BAD, false);

        if (editor != null) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 500);
            editor.render(g, font, mouseX, mouseY, width, height);
            g.pose().popPose();
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Ui.panel(g, x0, y0, W, H);
        g.drawString(font, title, x0 + 8, y0 + 7, Ui.TEXT, false);
        Ui.accent(g, x0 + 8, y0 + 17, font.width(title), openedAt);
        g.fill(x0 + 156, y0 + 24, x0 + 157, y0 + H - 8, 0x18FFFFFF);
        // Aperçu : personnage de face (avec un léger balancement), gros plan du visage, dos.
        float bob = (float) Math.sin((Util.getMillis() - openedAt) / 600.0) * 1.5F;
        g.fill(x0 + 8, y0 + 24, x0 + 152, y0 + 182, 0x22000000);
        g.pose().pushPose();
        g.pose().translate(0, bob, 0);
        SkinFigure.draw(g, textureId, x0 + 10, y0 + 36, 4, look.slim, false);
        g.pose().popPose();
        SkinFigure.head(g, textureId, x0 + 86, y0 + 30, 7);
        Ui.outline(g, x0 + 85, y0 + 29, 58, 58, 0x30FFFFFF);
        SkinFigure.draw(g, textureId, x0 + 98, y0 + 100, 2, look.slim, true);
        g.drawCenteredString(font, "Face", x0 + 42, y0 + 170, Ui.MUTED);
        g.drawCenteredString(font, "Dos", x0 + 114, y0 + 170, Ui.MUTED);
    }

    // --- Entrées ---------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (editor != null) return editor.mouseClicked(mouseX, mouseY, button);
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (editor != null) return editor.mouseDragged(mouseX, mouseY, button);
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (editor != null) {
            editor.mouseReleased();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (editor != null) return editor.keyPressed(keyCode);
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (editor != null) editor.close();
        Minecraft mc = Minecraft.getInstance();
        Screen back = parent;
        // Si le menu du PNJ a été fermé entre-temps, on ne le rouvre pas.
        if (back instanceof AbstractContainerScreen<?> screen
                && (mc.player == null || mc.player.containerMenu != screen.getMenu())) {
            back = null;
        }
        mc.setScreen(back);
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
