package fr.pandoramc.accueil.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix4f;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;

import net.minecraft.SharedConstants;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.fml.ModList;

import fr.pandoramc.PandoraMC;

/**
 * Base des écrans d'accueil : une page de 1600 × 900 comme sur les maquettes, agrandie à la taille de la fenêtre, devant
 * une image qui remplit tout. Hérite de {@link TitleScreen} pour que le jeu et les autres mods la reconnaissent.
 */
abstract class AccueilScreen extends TitleScreen {
    private static final float TAILLE = 9;
    private static final ResourceLocation TEXTE = Accueil.id("accueil_texte");

    private final List<ResourceLocation> ouvertes = new ArrayList<>();
    /** Pixels d'interface pour 1 de maquette, et taille de la page (au moins 1600 × 900). */
    float k = 1, vw = 1600, vh = 900;
    /** Pixels de page pour 1 pixel du décor, et coin haut gauche du décor. */
    float e = 1, dx, dy;

    // --- Images --------------------------------------------------------------------------------

    abstract void charger() throws IOException;

    abstract void decor(GuiGraphics g, float mx, float my);

    @Override
    public void added() {
        super.added();
        try {
            charger();
        } catch (IOException | RuntimeException ex) {
            LogUtils.getLogger().error("Décor de l'écran d'accueil illisible", ex);
        }
    }

    @Override
    public void removed() {
        super.removed();
        // les décors sont lourds : rien ne reste en mémoire pendant la partie
        ouvertes.forEach(minecraft.getTextureManager()::release);
        ouvertes.clear();
    }

    Photo photo(String nom) throws IOException {
        Photo p = Photo.lire(Accueil.id("accueil/" + nom + ".jpg"));
        ResourceLocation id = decorId(nom);
        Minecraft.getInstance().getTextureManager().register(id, p);
        ouvertes.add(id);
        return p;
    }

    static ResourceLocation decorId(String nom) {
        return Accueil.id("accueil_decor/" + nom);
    }

    // --- Cadre ---------------------------------------------------------------------------------

    @Override
    protected void init() {
        mesurer();
        liens();
    }

    @Override
    public void tick() {
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Tout est dessiné dans render().
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        mesurer();
        g.fill(0, 0, width, height, 0xFF050403);
        g.flush();
        g.pose().pushPose();
        g.pose().scale(k, k, 1);
        if (!ouvertes.isEmpty()) decor(g, mouseX / k, mouseY / k);
        page(g);
        g.pose().popPose();
        renderables.forEach(r -> r.render(g, mouseX, mouseY, partialTick));
        g.flush();
    }

    private void mesurer() {
        k = Math.min(width / 1600F, height / 900F);
        vw = width / k;
        vh = height / k;
        e = Math.max(vw / 1920, vh / 1080);
        dx = (vw - 1920 * e) / 2;
        dy = (vh - 1080 * e) / 2;
    }

    static float secondes() {
        return Util.getMillis() % 86_400_000L / 1000F;
    }

    /** Version du mod, et la mention demandée par Mojang. */
    private void mentions(GuiGraphics g) {
        int couleur = 0xFFB4B4B4;
        String v = "PandoraMC " + ModList.get().getModContainerById(PandoraMC.MODID).map(m -> m.getModInfo().getVersion().toString()).orElse("")
                + " · Minecraft " + SharedConstants.getCurrentVersion().getName();
        texte(g, v, TEXTE, 18, 84, vh - 50, couleur);
        String m = "Copyright Mojang AB. Do not distribute!";
        texte(g, m, TEXTE, 13, vw - 16 - largeur(m, TEXTE, 13), vh - 14, couleur & 0xFFFFFF | 0x90000000);
    }

    // --- Actions -------------------------------------------------------------------------------

    void rejoindre() {
        String adresse = Accueil.reglage("serveur");
        if (adresse.isEmpty() || !ServerAddress.isValidAddress(adresse)) {
            minecraft.setScreen(new JoinMultiplayerScreen(this));
            return;
        }
        ConnectScreen.startConnecting(this, minecraft, ServerAddress.parseString(adresse),
                new ServerData("PandoraMC", adresse, ServerData.Type.OTHER), false, null);
    }

    void solo() {
        minecraft.setScreen(new SelectWorldScreen(this));
    }

    void options() {
        minecraft.setScreen(new OptionsScreen(this, minecraft.options));
    }

    void discord() {
        ConfirmLinkScreen.confirmLinkNow(this, Accueil.reglage("discord"));
    }

    void quitter() {
        minecraft.stop();
    }

    // --- Dessin --------------------------------------------------------------------------------

    void image(GuiGraphics g, ResourceLocation texture, float x, float y, float w, float h, int argb, boolean lumiere) {
        g.flush();
        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionTexColorShader);
        melange(lumiere);
        Matrix4f m = g.pose().last().pose();
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        b.addVertex(m, x, y, 0).setUv(0, 0).setColor(argb);
        b.addVertex(m, x, y + h, 0).setUv(0, 1).setColor(argb);
        b.addVertex(m, x + w, y + h, 0).setUv(1, 1).setColor(argb);
        b.addVertex(m, x + w, y, 0).setUv(1, 0).setColor(argb);
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.defaultBlendFunc();
    }

    /** Image lissée de textures/gui/accueil. */
    void dessin(GuiGraphics g, String nom, float x, float y, float w, float h, int argb, boolean lumiere) {
        ResourceLocation t = Accueil.id("textures/gui/accueil/" + nom + ".png");
        minecraft.getTextureManager().getTexture(t).setFilter(true, false);
        image(g, t, x, y, w, h, argb, lumiere);
    }

    /** Rectangle dégradé, une couleur par coin : haut gauche, haut droite, bas droite, bas gauche. */
    static void degrade(GuiGraphics g, float x0, float y0, float x1, float y1, int hg, int hd, int bd, int bg, boolean lumiere) {
        g.flush();
        RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionColorShader);
        melange(lumiere);
        Matrix4f m = g.pose().last().pose();
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        b.addVertex(m, x0, y0, 0).setColor(hg);
        b.addVertex(m, x0, y1, 0).setColor(bg);
        b.addVertex(m, x1, y1, 0).setColor(bd);
        b.addVertex(m, x1, y0, 0).setColor(hd);
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.defaultBlendFunc();
    }

    static void rect(GuiGraphics g, float x, float y, float w, float h, int argb) {
        degrade(g, x, y, x + w, y + h, argb, argb, argb, argb, false);
    }

    /** {@code lumiere} : la couleur s'ajoute à ce qui est derrière, comme une lueur. */
    static void melange(boolean lumiere) {
        RenderSystem.enableBlend();
        if (lumiere) RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        else RenderSystem.defaultBlendFunc();
    }

    static int alpha(int rgb, float a) {
        return Math.round(Mth.clamp(a, 0, 1) * 255) << 24 | rgb & 0xFFFFFF;
    }

    private static Component ecrit(String s, ResourceLocation police) {
        return Component.literal(s).withStyle(Style.EMPTY.withFont(police));
    }

    static float largeur(String s, ResourceLocation police, float taille) {
        return Minecraft.getInstance().font.width(ecrit(s, police)) * taille / TAILLE;
    }

    /** Écrit une ligne dont le milieu des majuscules tombe sur {@code cy}. */
    static void texte(GuiGraphics g, String s, ResourceLocation police, float taille, float x, float cy, int couleur) {
        float z = taille / TAILLE;
        g.pose().pushPose();
        g.pose().translate(x, cy + taille * 0.36F - 7 * z, 0);
        g.pose().scale(z, z, 1);
        g.drawString(Minecraft.getInstance().font, ecrit(s, police), 0, 0, couleur, false);
        g.pose().popPose();
    }

    // --- Menu ----------------------------------------------------------------------------------

    /** Haut d'une page de 900 centrée dans la fenêtre. */
    private float haut() {
        return (vh - 900) / 2;
    }

    /** Ombre à gauche, pour que le menu se lise sur tous les décors. */
    private void fondMenu(GuiGraphics g) {
        int a = 0xE0000000, b = 0x99000000;
        degrade(g, 0, 0, 410, vh, a, b, b, a, false);
        // la fin s'éteint en douceur, sinon son bord se voit sur un ciel clair
        int pas = 12;
        for (int i = 0; i < pas; i++) {
            int c = ombre((float) i / pas), d = ombre((i + 1F) / pas);
            degrade(g, 410 + 500F * i / pas, 0, 410 + 500F * (i + 1) / pas, vh, c, d, d, c, false);
        }
    }

    private static int ombre(float v) {
        return alpha(0, 0.6F * (1 - v * v * (3 - 2 * v)));
    }

    /** Le titre et le menu sont les mêmes sur tous les écrans d'accueil : seul le décor change. */
    private void page(GuiGraphics g) {
        fondMenu(g);
        dessin(g, "titre", 80, haut() + 292, 680, 130, -1, false);
        mentions(g);
    }

    /** Le même menu, en noir et blanc, sur tous les écrans d'accueil. */
    private void liens() {
        float y = haut() + 450;
        lien("Rejoindre le serveur", 84, y, largeur("Rejoindre le serveur", TEXTE, 32) + 64, 74, this::rejoindre, (g, l, choisi) -> {
            if (choisi) rect(g, l.x - 4, l.y - 4, l.w + 8, l.h + 8, 0xFFFFFFFF);
            rect(g, l.x, l.y, l.w, l.h, choisi ? 0xFF0A0A0A : 0xFFFFFFFF);
            texte(g, l.nom, TEXTE, 32, l.x + 32, l.y + l.h / 2, choisi ? 0xFFFFFFFF : 0xFF0A0A0A);
        });
        y += 88;
        y = simple("Jouer en solo", y, this::solo);
        y = simple("Options", y, this::options);
        if (!Accueil.reglage("discord").isEmpty()) y = simple("Discord", y, this::discord);
        simple("Quitter", y, this::quitter);
    }

    private float simple(String nom, float y, Runnable action) {
        lien(nom, 84, y, largeur(nom, TEXTE, 32) + 24, 54, action, (g, l, choisi) -> {
            if (choisi) rect(g, l.x, l.y + 13, 5, 28, 0xFFFFFFFF);
            texte(g, l.nom, TEXTE, 32, l.x + (choisi ? 18 : 0), l.y + l.h / 2, choisi ? 0xFFFFFFFF : 0xFFD6D6D6);
        });
        return y + 56;
    }

    // --- Liens du menu -------------------------------------------------------------------------

    /** Un vrai bouton du jeu (souris, touche Tab, narrateur) placé et dessiné dans la page. */
    final class Lien extends AbstractButton {
        final String nom;
        final float x, y, w, h;
        private final Runnable action;
        private final Trait trait;

        interface Trait {
            void dessiner(GuiGraphics g, Lien lien, boolean choisi);
        }

        Lien(String nom, float x, float y, float w, float h, Runnable action, Trait trait) {
            super(Math.round(x * k), Math.round(y * k), Math.round(w * k), Math.round(h * k), Component.literal(nom));
            this.nom = nom;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.action = action;
            this.trait = trait;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            g.pose().pushPose();
            g.pose().scale(k, k, 1);
            trait.dessiner(g, this, isHoveredOrFocused());
            g.pose().popPose();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput sortie) {
            defaultButtonNarrationText(sortie);
        }
    }

    void lien(String nom, float x, float y, float w, float h, Runnable action, Lien.Trait trait) {
        addRenderableWidget(new Lien(nom, x, y, w, h, action, trait));
    }
}
