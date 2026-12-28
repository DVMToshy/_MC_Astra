package fr.pandoramc.personnage.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.joml.Matrix4f;
import org.joml.Vector3f;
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
import fr.pandoramc.station.Tattoos;
import fr.pandoramc.station.client.SkinCache;
import fr.pandoramc.station.client.SkinEditor;
import fr.pandoramc.station.client.SkinTarget;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Création de personnage des joueurs, d'après les maquettes « Studio sombre » (1440 × 900) : identité et
 * fin avec le plateau au centre, apparence en cases (« bento »).
 *
 * <p>Tout est dessiné dans un canevas virtuel de 1440 de large, avec les mêmes positions, tailles et
 * couleurs que la maquette, puis mis à l'échelle de la fenêtre : l'écran a donc le même aspect quelle que
 * soit l'échelle de l'interface choisie dans les options. Étapes : Identité, Apparence, Questions
 * (une seule fois par personnage, voir {@link QuestionsEtape}), son départ ({@link DepartEtape}), puis « Bienvenue ». « Terminer » envoie le personnage, son
 * skin et ses réponses au serveur.
 *
 * <p>Le même écran habille les PNJ et les bandits (voir {@link SkinTarget}) : il n'a alors que l'étape Apparence.
 */
public class PersonnageScreen extends Screen {
    // Couleurs de la maquette.
    private static final int BG = 0xFF050506;
    static final int WHITE = 0xFFF5F5F7;
    static final int INK = 0xFF0B0B0C;
    static final int MUTED = 0xFF8E8E96;
    private static final int SOFT = 0xFFA0A0A8;
    static final int DIM = 0xFF6E6E76;
    static final int CHIP_TEXT = 0xFFD8D8DC;
    private static final int GLASS = 0x0FFFFFFF;
    private static final int GLASS_EDGE = 0x17FFFFFF;
    static final int CHIP = 0x12FFFFFF;
    static final int CHIP_HOVER = 0x24FFFFFF;
    private static final int TAB_ON = 0xFF2C2D33;
    private static final int RED = 0xFFE57373;
    static final int CARD = 0xFF141417;
    static final int CARD_EDGE = 0xFF1E1E22;
    static final int INPUT = 0xFF1F1F24;
    static final int INPUT_HOVER = 0xFF2A2A30;
    private static final int SEG_ON = 0xFF34343B;
    private static final int LINE = 0x0DFFFFFF;

    static final ResourceLocation MEDIUM = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "ui_medium");
    static final ResourceLocation SEMI = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "ui_semibold");
    static final ResourceLocation HUGE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "ui_huge");
    private static final String TEX = "textures/gui/personnage/";
    private static final ResourceLocation FOND = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, TEX + "fond.png");
    static final ResourceLocation PLATEAU = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, TEX + "plateau.png");
    static final ResourceLocation SCENE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, TEX + "scene.png");

    private static final float VW = 1440F;
    private static final String[] STEPS = {"Identité", "Apparence", "Questions", "Départ"};
    /** Étape du choix du départ, puis l'écran de fin. */
    private static final int DEPART = 3, FIN = 4;

    /** Lignes « ‹ valeur › » de la case Visage. */
    private static final int[] VISAGE = {CharacterLook.FACE, CharacterLook.EYE, CharacterLook.EYE_COLOR,
            CharacterLook.BROW, CharacterLook.NOSE, CharacterLook.MOUTH, CharacterLook.LIP, CharacterLook.MARK,
            CharacterLook.BEARD, CharacterLook.MAKEUP};
    private static final String[] VISAGE_NAMES = {"Forme", "Yeux", "Couleur des yeux", "Sourcils", "Nez", "Bouche",
            "Lèvres", "Détails", "Barbe", "Maquillage"};

    /** Zone cliquable, en coordonnées de la maquette (refaite à chaque image). */
    private record Hit(float x, float y, float w, float h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<Hit> hits = new ArrayList<>();
    private CharacterLook look;
    /** L'autre point de départ (personnage neuf ou skin du compte), pour y revenir sans perdre ses choix. */
    private CharacterLook other;
    private boolean loadingSkin;
    /** Dernier PNJ dessiné pendant la partie : sert de départ quand le PNJ visé n'a pas de choix connus. */
    private static CharacterLook lastNpc = new CharacterLook();
    /** PNJ ou bandit qu'on habille, ou null pour le personnage du joueur. */
    private final SkinTarget target;
    private final Screen parent;
    private SkinEditor editor;
    private final Random random = new Random();
    private final ResourceLocation textureId = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "personnage_preview");
    private final ResourceLocation tattooSheet = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "personnage_tatouages");
    private int sheetW;
    private int sheetH;
    private NativeImage image;
    private DynamicTexture texture;
    private int[] pixels;
    private PlayerModel<LivingEntity> wide;
    private PlayerModel<LivingEntity> slimModel;

    private int step;
    private float yaw = -18;
    private int hairPage;
    private boolean dragging;
    private int tattooSlot;
    private int tattooPage;
    private boolean tattooDrag;
    /** Décalage entre la souris et le centre du tatouage qu'on fait glisser (pixels du skin). */
    private int grabX;
    private int grabY;
    /** Souris au dernier clic, en pixels de l'interface (ceux du modèle 3D). */
    private double gx;
    private double gy;
    /** Parties du modèle 3D telles que dessinées à la dernière image, pour savoir ce qui est sous la souris. */
    private final List<Pick> picks = new ArrayList<>();
    private static final RandomSource PICK_RANDOM = RandomSource.create();

    /** Une partie du modèle : matrice vers l'écran et pavé (en 1/16 de bloc). */
    private record Pick(int part, Matrix4f matrix, float x0, float y0, float z0, float x1, float y1, float z1) {}
    private String error = "";

    /** Questions tirées au sort par le serveur ; vide si le joueur y a déjà répondu (ou pour un PNJ). */
    private final int[] tirage;
    private QuestionsEtape questions;
    /** Choix de l'endroit où commencer ; null s'il n'y a rien à choisir (déjà arrivé, un seul départ ouvert). */
    private final DepartEtape depart;
    /** Premier personnage d'un joueur : on ne peut pas fermer avant d'avoir fini, sauf un admin. */
    private boolean arrivee;
    private long apparition;
    private final boolean admin;

    // Identité. focus : 0 aucun, 1 prénom, 2 nom, 3 ville.
    private final String[] fields = new String[4];
    private int focus;
    private int age;
    private boolean femme;

    /** Échelle : pixels de l'interface par pixel de maquette ; VH = hauteur du canevas virtuel. */
    private float k;
    private float vh;
    private float mx;
    private float my;
    /** Mise à l'échelle des cases quand la fenêtre est trop basse : virtuel = o + local × sc. */
    private float ox;
    private float oy;
    private float sc = 1;

    public static void open(CompoundTag data) {
        if (data.getBoolean("arrivee")) Arrivee.demarrer(data);
        else Minecraft.getInstance().setScreen(new PersonnageScreen(data));
    }

    public PersonnageScreen(CompoundTag data) {
        super(Component.literal("Création de personnage"));
        target = null;
        parent = null;
        tirage = data.getIntArray("tirage");
        arrivee = data.getBoolean("arrivee");
        admin = data.getBoolean("admin");
        depart = data.contains("departs") ? new DepartEtape(this, data.getIntArray("departs"), data.getIntArray("departs_vides")) : null;
        fields[0] = "";
        fields[1] = data.getString("prenom");
        fields[2] = data.getString("nom");
        fields[3] = data.getString("ville");
        age = data.contains("age") ? data.getInt("age") : 25;
        femme = "femme".equals(data.getString("sexe"));
        int[] values = data.getIntArray("look");
        look = values.length > 0 ? Personnage.look(data) : new CharacterLook();
        focus = fields[1].isEmpty() ? 1 : 0;
    }

    /** Pour un PNJ ou un bandit : seulement l'étape Apparence, qui reprend les choix de son skin actuel. */
    public PersonnageScreen(Screen parent, SkinTarget target) {
        super(Component.literal("Création de personnage"));
        this.target = target;
        this.parent = parent;
        tirage = new int[0];
        admin = false;
        depart = null;
        java.util.Arrays.fill(fields, "");
        CharacterLook current = SkinCache.look(target.source());
        look = current != null ? current : lastNpc.copy();
        step = 1;
    }

    /** Fin de l'intro : la lampe s'allume sur le personnage, puis le menu glisse à sa place. */
    void apparaitre() {
        apparition = Util.getMillis();
    }

    /** Avancement (0 à 1) d'un mouvement de l'apparition qui commence à {@code debut} secondes. */
    private float apparu(float debut, float duree) {
        float x = Math.clamp(((Util.getMillis() - apparition) / 1000F - debut) / duree, 0, 1);
        return 1 - (1 - x) * (1 - x) * (1 - x);
    }

    /** Noir par-dessus le personnage : la lampe grésille deux fois avant de s'allumer (calé sur la musique de l'intro). */
    private void lampe(GuiGraphics g) {
        float t = (Util.getMillis() - apparition) / 1000F;
        if (t > 1.4F) return;
        float jour = t < 0.07F ? 0.75F : t < 0.24F ? 0.03F : t < 0.36F ? 0.55F : t < 0.62F ? 0.05F : 0.6F + 0.4F * Math.min(1, (t - 0.62F) / 0.7F);
        g.flush();
        g.pose().pushPose();
        g.pose().translate(0, 0, 500);
        rect(g, 0, 0, VW, vh + 1, 0, Math.round((1 - jour) * 255) << 24);
        g.pose().popPose();
    }

    /** Étapes à remplir : les questions et le départ ne se choisissent qu'une fois. */
    private int[] steps() {
        if (tirage.length > 0) return depart != null ? new int[] {0, 1, 2, DEPART} : new int[] {0, 1, 2};
        return depart != null ? new int[] {0, 1, DEPART} : new int[] {0, 1};
    }

    /** Les questions sont-elles la dernière étape ? */
    boolean derniere() {
        return depart == null;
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
            loadTattooSheet();
            refresh();
            if (tirage.length > 0) {
                if (questions == null) questions = new QuestionsEtape(this, tirage, wide, slimModel);
                if (step == 2) questions.entrer(look, femme, prenom());
            }
            if (step == DEPART) entrerDepart();
        }
    }

    /** Range toutes les images de tatouages dans une seule texture, pour la case Tatouages. */
    private void loadTattooSheet() {
        int count = Tattoos.ALL.length;
        sheetW = SHEET_COLUMNS * SHEET_CELL;
        sheetH = (count + SHEET_COLUMNS - 1) / SHEET_COLUMNS * SHEET_CELL;
        NativeImage sheet = new NativeImage(sheetW, sheetH, true);
        for (int i = 0; i < count; i++) {
            Tattoos.Picture art = Tattoos.picture(i);
            int x0 = i % SHEET_COLUMNS * SHEET_CELL;
            int y0 = i / SHEET_COLUMNS * SHEET_CELL;
            for (int y = 0; y < Math.min(SHEET_CELL, art.h()); y++) {
                for (int x = 0; x < Math.min(SHEET_CELL, art.w()); x++) {
                    int c = art.argb()[y * art.w() + x];
                    sheet.setPixelRGBA(x0 + x, y0 + y, (c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >> 16) & 0xFF));
                }
            }
        }
        minecraft.getTextureManager().register(tattooSheet, new DynamicTexture(sheet));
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
        if (target != null) lastNpc = look.copy();
    }

    /** Choisit le point de départ : un personnage neuf, ou le skin du compte Minecraft. */
    private void startFrom(boolean account) {
        if (loadingSkin || account == (look.base() != null)) return;
        error = "";
        if (!account) {
            swap(other != null ? other : new CharacterLook());
            return;
        }
        loadingSkin = true;
        SkinCache.accountSkin().whenCompleteAsync((base, failure) -> {
            loadingSkin = false;
            if (texture == null || minecraft.screen != this) return;
            if (failure != null) {
                PandoraMC.LOGGER.warn("PandoraMC : skin du compte illisible : {}", failure.toString());
                error = "Impossible de récupérer ton skin Minecraft.";
                return;
            }
            // Même skin qu'avant : on retrouve ses choix. Si le joueur a changé de skin, on repart du nouveau.
            swap(other != null && base.same(other.base()) ? other : CharacterLook.from(base));
        }, minecraft);
    }

    private void swap(CharacterLook next) {
        other = look;
        look = next;
        refresh();
    }

    private NativeImage copyImage() {
        NativeImage copy = new NativeImage(CharacterLook.RES, CharacterLook.RES, true);
        copy.copyFrom(image);
        return copy;
    }

    /** Donne le skin au PNJ, puis revient au menu précédent. */
    private void applyToNpc() {
        if (!target.available()) return;
        try {
            byte[] png = SkinPng.encode(pixels, CharacterLook.RES, CharacterLook.RES, look);
            if (png.length > SkinLibrary.MAX_BYTES) {
                error = "Skin trop lourd, essaie d'autres choix.";
                return;
            }
            target.apply(png, copyImage(), look.slim);
            onClose();
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : skin non appliqué : {}", e.toString());
            error = "Impossible d'enregistrer ce skin.";
        }
    }

    /** Retouche au pixel du skin d'un PNJ. */
    private void retouch() {
        editor = new SkinEditor(copyImage(), look.slim, () -> editor = null, (png, copy, slim) -> {
            target.apply(png, copy, slim);
            onClose();
        });
    }

    private void entrerDepart() {
        depart.entrer(look, questions != null ? questions.voie() : null);
    }

    /** Le modèle à la carrure du personnage. */
    PlayerModel<LivingEntity> modele() {
        return look.slim ? slimModel : wide;
    }

    private void go(int target) {
        if (target > 0 && (prenom().isEmpty() || nom().isEmpty())) {
            step = 0;
            error = "Donne un prénom et un nom à ton personnage.";
            focus = prenom().isEmpty() ? 1 : 2;
        } else {
            if (target == 2 && step != 2) questions.entrer(look, femme, prenom());
            if (target == DEPART && step != DEPART) entrerDepart();
            step = target;
            error = "";
            focus = 0;
        }
    }

    void finish() {
        if (prenom().isEmpty() || nom().isEmpty()) {
            go(1);
            return;
        }
        if (questions != null && questions.manquantes() > 0) {
            go(2);
            questions.allerAuManque();
            return;
        }
        if (depart != null && depart.choix() == null) {
            go(DEPART);
            return;
        }
        if (questions == null && depart == null) enregistrer();
        else { // dernier coup d'œil : tout reste modifiable jusqu'à « Entrer en ville »
            step = FIN;
            focus = 0;
            error = "";
        }
    }

    /** Envoie le personnage au serveur ; faux si ce n'est pas possible (voir {@link #error}). */
    private boolean enregistrer() {
        try {
            byte[] png = SkinPng.encode(pixels, CharacterLook.RES, CharacterLook.RES);
            if (png.length > SkinLibrary.MAX_BYTES) {
                error = "Skin trop lourd, essaie d'autres choix.";
                return false;
            }
            CompoundTag data = new CompoundTag();
            data.putString("prenom", prenom());
            data.putString("nom", nom());
            data.putInt("age", age);
            data.putString("sexe", femme ? "femme" : "homme");
            data.putString("ville", fields[3].strip());
            if (questions != null) data.putIntArray("reponses", questions.reponses());
            if (depart != null) data.putString("depart", depart.choix().id);
            data.putIntArray("look", look.value.clone());
            data.putBoolean("slim", look.slim);
            if (look.base() != null) {
                byte[] base = look.base().pack();
                if (png.length + base.length > SkinLibrary.MAX_BYTES) { // le tout part en un seul paquet
                    error = "Skin trop lourd, essaie d'autres choix.";
                    return false;
                }
                data.putByteArray("base", base);
                data.putInt("garde", look.kept());
            }
            String id = SkinLibrary.idOf(png);
            SkinCache.put(id, copyImage());
            if (minecraft.player != null) PlayerSkins.set(minecraft.player.getUUID(), id, look.slim);
            PacketDistributor.sendToServer(new Personnage.SavePayload(data, png));
            step = FIN;
            focus = 0;
            arrivee = false;
            Arrivee.finir();
            return true;
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : personnage non envoyé : {}", e.toString());
            error = "Impossible d'enregistrer le personnage.";
            return false;
        }
    }

    /** Rien n'est envoyé avant « Entrer en ville » : sinon, le personnage l'est dès « Terminer ». */
    private boolean aConfirmer() {
        return questions != null || depart != null;
    }

    private void entrerEnVille() {
        if (aConfirmer()) {
            if (!enregistrer()) return;
            if (questions != null) Avantages.annoncer(questions.voie());
        }
        fermer();
    }

    // --- Texte (police Inter mise à la taille de la maquette) ----------------------------------

    private static Component styled(String text, ResourceLocation font) {
        return Component.literal(text).withStyle(Style.EMPTY.withFont(font));
    }

    private static float base(ResourceLocation font) {
        return font == HUGE ? 26F : 6.5F;
    }

    /** Largeur d'un texte de {@code size} pixels de maquette. */
    float width(String text, ResourceLocation font, float size) {
        return font().width(styled(text, font)) * size / base(font);
    }

    private net.minecraft.client.gui.Font font() {
        return minecraft.font;
    }

    /** Écrit un texte dont le milieu des lettres tombe sur {@code centerY}. */
    void text(GuiGraphics g, String text, ResourceLocation font, float size, float x, float centerY, int color) {
        float scale = size / base(font);
        float mid = font == HUGE ? -0.5F : 5F;
        g.pose().pushPose();
        g.pose().translate(x, centerY - mid * scale, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font(), styled(text, font), 0, 0, color, false);
        g.pose().popPose();
    }

    void textCentered(GuiGraphics g, String text, ResourceLocation font, float size, float cx, float cy, int color) {
        text(g, text, font, size, cx - width(text, font, size) / 2, cy, color);
    }

    static void rect(GuiGraphics g, float x, float y, float w, float h, float r, int color) {
        Ui.smoothRound(g, Math.round(x), Math.round(y), Math.round(w), Math.round(h), Math.round(r), color);
    }

    /** Coupe un texte en lignes de {@code max} pixels de maquette au plus. */
    List<String> couper(String text, ResourceLocation font, float size, float max) {
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String word : text.replace(" ?", "\u00A0?").split(" ")) {
            String longer = line.isEmpty() ? word : line + " " + word;
            if (!line.isEmpty() && width(longer, font, size) > max) {
                lines.add(line);
                line = word;
            } else line = longer;
        }
        lines.add(line);
        return lines;
    }

    /** Zone où glisser la souris tourne les personnages. */
    void saisir(float x, float y, float w, float h) {
        hit(x, y, w, h, () -> dragging = true);
    }

    boolean hover(float x, float y, float w, float h) {
        float lx = (mx - ox) / sc;
        float ly = (my - oy) / sc;
        return lx >= x && lx < x + w && ly >= y && ly < y + h;
    }

    /** Ajoute une zone cliquable (coordonnées locales, converties en coordonnées de la maquette). */
    void hit(float x, float y, float w, float h, Runnable action) {
        hits.add(new Hit(ox + x * sc, oy + y * sc, w * sc, h * sc, action));
    }

    static void image(GuiGraphics g, ResourceLocation tex, float x, float y, float w, float h, int texW, int texH) {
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
        int realX = mouseX;
        int realY = mouseY;
        hits.clear();
        if (editor != null) { // l'éditeur couvre l'écran : rien ne réagit dessous
            mouseX = -9999;
            mouseY = -9999;
        }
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
            case 1 -> renderLook(g);
            case 2 -> questions.render(g, vh, yaw);
            case DEPART -> depart.render(g, vh);
            default -> renderDone(g);
        }
        if (target != null) renderNpcTop(g);
        else if (step < FIN) {
            g.pose().pushPose();
            g.pose().translate(0, -140 * (1 - apparu(1.5F, 0.9F)), 0);
            renderTop(g);
            g.pose().popPose();
        }
        g.pose().popPose();
        if (editor != null) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 600);
            editor.render(g, font(), realX, realY, width, height);
            g.pose().popPose();
        }
    }

    /** Haut de l'écran pour un PNJ : titre à gauche, boutons à droite. */
    private void renderNpcTop(GuiGraphics g) {
        text(g, "Création de personnage", SEMI, 15, 48, 61, WHITE);
        float right = VW - 48;
        if (target.available()) {
            String apply = "Appliquer";
            float w = width(apply, SEMI, 14) + 52;
            right -= w;
            rect(g, right, 40, w, 44, 22, hover(right, 40, w, 44) ? 0xFFFFFFFF : WHITE);
            textCentered(g, apply, SEMI, 14, right + w / 2, 62, INK);
            hit(right, 40, w, 44, this::applyToNpc);
            right = topChip(g, "Retoucher", right - 10, this::retouch);
            right -= 10;
        }
        right = topChip(g, "Retour", right, this::onClose);
        if (!error.isEmpty()) text(g, error, MEDIUM, 13, right - 20 - width(error, MEDIUM, 13), 62, RED);
    }

    /** Bouton sombre dont le bord droit est en {@code right} ; renvoie son bord gauche. */
    private float topChip(GuiGraphics g, String label, float right, Runnable action) {
        float w = width(label, MEDIUM, 14) + 44;
        float x = right - w;
        rect(g, x, 40, w, 44, 22, hover(x, 40, w, 44) ? CHIP_HOVER : CHIP);
        textCentered(g, label, MEDIUM, 14, x + w / 2, 62, WHITE);
        hit(x, 40, w, 44, action);
        return x;
    }

    /** Plateau rond et personnage en 3D dont les pieds sont au centre du plateau. */
    private void stage(GuiGraphics g, float cx, float feetY, float figureH, boolean arrows) {
        // Plateau de la maquette : ellipse de 320 × 72 pour un personnage de 440 de haut (texture 440 × 180).
        float p = figureH / 440F;
        image(g, PLATEAU, cx - 220 * p, feetY - 56 * p, 440 * p, 180 * p, 880, 360);
        float s = figureH / 32F;
        renderModel(g, cx, feetY, s);
        hit(cx - 9 * s, feetY - 33 * s, 18 * s, 33 * s, () -> {
            if (step != 1 || !grabTattoo()) dragging = true;
        });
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
        hit(x, y, 48, 48, action);
    }

    private void renderModel(GuiGraphics g, float cx, float feetY, float s) {
        PlayerModel<LivingEntity> model = modele();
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
        // Retient où chaque partie est dessinée (même ordre que CharacterLook.place : tête, corps, bras, jambes).
        picks.clear();
        ModelPart[] parts = {model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
        for (int i = 0; i < parts.length; i++) {
            pose.pushPose();
            parts[i].translateAndRotate(pose);
            ModelPart.Cube c = parts[i].getRandomCube(PICK_RANDOM);
            picks.add(new Pick(i, new Matrix4f(pose.last().pose()), c.minX / 16F, c.minY / 16F, c.minZ / 16F,
                    c.maxX / 16F, c.maxY / 16F, c.maxZ / 16F));
            pose.popPose();
        }
        Lighting.setupForEntityInInventory();
        VertexConsumer consumer = g.bufferSource().getBuffer(model.renderType(textureId));
        model.renderToBuffer(pose, consumer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, -1);
        g.flush();
        Lighting.setupFor3DItems();
        pose.popPose();
    }

    /** « 41 ans · Porto » */
    private String subtitle() {
        return age + " ans" + (fields[3].isBlank() ? "" : " · " + fields[3].strip());
    }

    private void renderTop(GuiGraphics g) {
        if (step == 1) {
            // Le nom est déjà au-dessus du personnage, dans la case du milieu.
            text(g, "Création de personnage", SEMI, 15, 48, 61, WHITE);
        } else {
            boolean named = !prenom().isEmpty() || !nom().isEmpty();
            String title = named ? (prenom() + " " + nom()).strip() : "Nouveau personnage";
            text(g, title, HUGE, 32, 48, 59, WHITE);
            text(g, named ? subtitle() : "Commence par qui il est", MEDIUM, 14, 48, 92, MUTED);
        }

        // Étapes : pilule de 500 × 42 centrée.
        float tx = 470;
        float ty = 40;
        rect(g, tx, ty, 500, 42, 14, GLASS);
        int[] etapes = steps();
        float seg = 492F / etapes.length;
        for (int n = 0; n < etapes.length; n++) {
            int i = etapes[n];
            float sx = tx + 4 + n * seg;
            boolean on = i == step;
            if (on) rect(g, sx, ty + 4, seg, 34, 10, TAB_ON);
            else if (hover(sx, ty + 4, seg, 34)) rect(g, sx, ty + 4, seg, 34, 10, 0x0CFFFFFF);
            String label = STEPS[i] + (i < step ? "  ✓" : "");
            textCentered(g, label, on ? SEMI : MEDIUM, 13, sx + seg / 2, ty + 21, on ? WHITE : i < step ? DIM : SOFT);
            int target = i;
            hit(sx, ty + 4, seg, 34, () -> go(target));
        }

        float right = VW - 48;
        if (step != 2 && (step != DEPART || depart.choix() != null)) { // les questions avancent toutes seules et ont leur propre bouton
            boolean last = step == etapes[etapes.length - 1];
            String next = last ? "Terminer" : "Continuer";
            float bw = width(next, SEMI, 14) + 52;
            right -= bw;
            rect(g, right, 40, bw, 44, 22, hover(right, 40, bw, 44) ? 0xFFFFFFFF : WHITE);
            textCentered(g, next, SEMI, 14, right + bw / 2, 62, INK);
            hit(right, 40, bw, 44, () -> {
                if (last) finish();
                else go(step == 1 && questions == null ? DEPART : step + 1);
            });
            right -= 10;
        }
        if (step == 1) right = topChip(g, "Retour", right, () -> go(0)) - 10;
        else if (step == DEPART) right = topChip(g, "Retour", right, () -> go(questions == null ? 1 : 2)) - 10;
        else if (step == 2) right = topChip(g, "Modifier le personnage", right, () -> go(1)) - 10;
        if (arrivee && admin) topChip(g, "Plus tard", right, this::plusTard);
        if (!error.isEmpty()) {
            text(g, error, MEDIUM, 13, VW - 48 - width(error, MEDIUM, 13), 104, RED);
        }
    }

    // --- Identité ------------------------------------------------------------------------------

    private void renderIdentity(GuiGraphics g) {
        float panelH = 226;
        float panelY = vh - 84 - panelH;
        float feet = panelY - 80;
        float tourne = yaw;
        yaw -= 55 * (1 - apparu(0.6F, 2.2F));
        stage(g, 720, feet, Math.min(440, feet - 90), false);
        yaw = tourne;
        lampe(g);
        panelY += (vh - panelY + 10) * (1 - apparu(1.3F, 0.9F));

        float px = 300;
        rect(g, px - 1, panelY - 1, 842, panelH + 2, 25, GLASS_EDGE);
        rect(g, px, panelY, 840, panelH, 24, 0xF0101114);
        rect(g, px, panelY, 840, panelH, 24, GLASS);
        float colW = (840 - 48 - 32) / 3F;
        String[] labels = {"Prénom", "Nom", "Origine"};
        String[] hints = {"Clara", "Vidal", "Portugal"};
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
        hit(x, y, 44, 44, action);
    }

    private void choice(GuiGraphics g, float x, float y, float w, String label, boolean on, Runnable action) {
        rect(g, x, y, w, 44, 12, on ? WHITE : hover(x, y, w, 44) ? CHIP_HOVER : CHIP);
        textCentered(g, label, on ? SEMI : MEDIUM, 13, x + w / 2, y + 22, on ? INK : CHIP_TEXT);
        hit(x, y, w, 44, action);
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
        hit(x, y, w, h, () -> focus = index);
    }

    // --- Apparence : cases (« bento ») autour du personnage -----------------------------------

    private static final float TOP = 112;
    private static final float PAD = 22;
    private static final float COL = 360;
    private static final float INNER = COL - 2 * PAD;
    private static final float TEINT_H = 164;
    private static final float HAIR_H = 336;
    private static final float ROW = 34;
    private static final float CORPS_H = 50 + 4 * ROW + 12;
    private static final float TATTOO_H = 50 + 3 * 36 + 40;
    /** Motifs de tatouage par page (2 lignes de 5 images). */
    private static final int TATTOO_PAGE = 10;
    /** Planche des images de tatouages : cases de 48 pixels, 13 par ligne. */
    private static final int SHEET_CELL = 48;
    private static final int SHEET_COLUMNS = 13;
    /** Coupes de cheveux par page (4 lignes de 3). */
    private static final int HAIR_PAGE = 12;
    private static final float GAP = 20;

    private void renderLook(GuiGraphics g) {
        float avail = vh - 28 - TOP;
        float need = Math.max(TEINT_H + GAP + 66 + VISAGE.length * 36 + 16, HAIR_H + GAP + CORPS_H + GAP + TATTOO_H);
        sc = Math.min(1F, avail / need);
        ox = 720 - 720 * sc;
        oy = TOP - TOP * sc;
        float colH = avail / sc;
        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale(sc, sc, 1);

        // Gauche : teint puis visage (la case visage descend jusqu'en bas).
        float lx = 40;
        card(g, lx, TOP, COL, TEINT_H);
        header(g, lx, TOP, "Teint", valueName(CharacterLook.SKIN));
        swatchGrid(g, CharacterLook.SKIN, lx + PAD, TOP + 50, 10, 24, 10);
        float vy = TOP + TEINT_H + GAP;
        float visH = colH - TEINT_H - GAP;
        card(g, lx, vy, COL, visH);
        header(g, lx, vy, "Visage", null);
        float rh = Math.min(44, (visH - 66) / VISAGE.length);
        for (int i = 0; i < VISAGE.length; i++) {
            listRow(g, lx + PAD, vy + 50 + i * rh, rh, VISAGE_NAMES[i], VISAGE[i]);
        }

        // Milieu : le personnage sur son plateau.
        float cx = 420;
        image(g, SCENE, cx, TOP, 600, colH, 600, 780);
        String name = target != null ? target.title() : (prenom() + " " + nom()).strip();
        String under = target != null ? target.label() : subtitle();
        float size = Math.min(30, 30 * 540 / Math.max(1, width(name, HUGE, 30)));
        textCentered(g, name, HUGE, size, 720, TOP + 46, WHITE);
        textCentered(g, under, MEDIUM, 13, 720, TOP + 76, MUTED);
        float by = TOP + colH - 30 - 42;
        float feet = by - 56;
        boolean mine = look.base() != null;
        stage(g, 720, feet, Math.min(440, feet - TOP - (target != null ? 130 : mine ? 212 : 176)), false);
        if (target == null) renderStart(g, mine);
        String dice = "Au hasard";
        float pw = width(dice, MEDIUM, 13) + 36;
        float bx = 720 - (42 + 10 + pw + 10 + 42) / 2;
        circleButton(g, bx, by, "‹", () -> yaw -= 30);
        rect(g, bx + 52, by, pw, 42, 21, hover(bx + 52, by, pw, 42) ? CHIP_HOVER : CHIP);
        textCentered(g, dice, MEDIUM, 13, bx + 52 + pw / 2, by + 21, WHITE);
        hit(bx + 52, by, pw, 42, () -> {
            if (look.base() != null) startFrom(false); // un personnage au hasard est un personnage neuf
            look.randomize(random);
            refresh();
        });
        circleButton(g, bx + 52 + pw + 10, by, "›", () -> yaw += 30);

        // Droite : cheveux, corps, puis l'étape suivante s'il reste de la place.
        float rx = 1040;
        card(g, rx, TOP, COL, HAIR_H);
        String style = valueName(CharacterLook.HAIR_STYLE);
        text(g, "Cheveux", SEMI, 13, rx + PAD, TOP + PAD + 8, WHITE);
        text(g, style, MEDIUM, 13, rx + PAD + width("Cheveux", SEMI, 13) + 10, TOP + PAD + 8, MUTED);
        int styles = CharacterLook.count(CharacterLook.HAIR_STYLE);
        int pages = (styles + HAIR_PAGE - 1) / HAIR_PAGE;
        hairPage = Math.floorMod(hairPage, pages);
        String pageLabel = (hairPage + 1) + " / " + pages;
        float pr = rx + COL - PAD;
        circleSmall(g, pr - 26, TOP + PAD - 5, "›", () -> hairPage++);
        textCentered(g, pageLabel, MEDIUM, 12, pr - 52, TOP + PAD + 8, MUTED);
        circleSmall(g, pr - 104, TOP + PAD - 5, "‹", () -> hairPage--);
        float cw = (INNER - 12) / 3;
        for (int k = 0; k < HAIR_PAGE; k++) {
            int i = hairPage * HAIR_PAGE + k;
            if (i >= styles) break;
            float chx = rx + PAD + (k % 3) * (cw + 6);
            float chy = TOP + 50 + (k / 3) * 36;
            gridChip(g, chx, chy, cw, 30, CharacterLook.option(CharacterLook.HAIR_STYLE, i),
                    chosen(CharacterLook.HAIR_STYLE, i), () -> set(CharacterLook.HAIR_STYLE, i));
        }
        float hy = TOP + 50 + 4 * 36 + 8;
        text(g, "Couleur", MEDIUM, 12, rx + PAD, hy + 8, MUTED);
        String hairColor = valueName(CharacterLook.HAIR_COLOR);
        text(g, hairColor, MEDIUM, 12, rx + COL - PAD - width(hairColor, MEDIUM, 12), hy + 8, WHITE);
        swatchGrid(g, CharacterLook.HAIR_COLOR, rx + PAD, hy + 26, 11, 22, 10);

        float cy = TOP + HAIR_H + GAP;
        float nextH = Math.min(170, colH - HAIR_H - GAP - CORPS_H - GAP - TATTOO_H - GAP);
        boolean next = target == null && tirage.length > 0 && nextH >= 96;
        card(g, rx, cy, COL, CORPS_H);
        header(g, rx, cy, "Corps", null);
        float ry = cy + 50;
        listRow(g, rx + PAD, ry, ROW, "Corpulence", CharacterLook.BODY_SHAPE);
        toggleRow(g, rx + PAD, ry + ROW, ROW, "Bras fins", look.slim, () -> {
            look.slim = !look.slim;
            refresh();
        });
        listRow(g, rx + PAD, ry + 2 * ROW, ROW, "Sous-vêtement", CharacterLook.UNDERWEAR_STYLE);
        listRow(g, rx + PAD, ry + 3 * ROW, ROW, "Couleur", CharacterLook.UNDERWEAR_COLOR);

        // Tatouages : un choix par emplacement (« Aucun » pour rien).
        float ty = cy + CORPS_H + GAP;
        float tattooH = next ? TATTOO_H : colH - HAIR_H - GAP - CORPS_H - GAP;
        card(g, rx, ty, COL, tattooH);
        renderTattoos(g, rx, ty);

        if (next) {
            float ny = ty + TATTOO_H + GAP;
            float nh = colH - HAIR_H - GAP - CORPS_H - GAP - TATTOO_H - GAP;
            rect(g, rx, ny, COL, nh, 24, hover(rx, ny, COL, nh) ? 0xFFFFFFFF : WHITE);
            text(g, "Étape suivante", MEDIUM, 13, rx + 24, ny + 32, DIM);
            text(g, "Son enfance", HUGE, 28, rx + 24, ny + nh - 40, INK);
            text(g, "→", MEDIUM, 28, rx + COL - 24 - width("→", MEDIUM, 28), ny + nh - 40, INK);
            hit(rx, ny, COL, nh, () -> go(2));
        }

        g.pose().popPose();
        ox = 0;
        oy = 0;
        sc = 1;
    }

    private static final String[] ZONES = {"Teint", "Visage", "Cheveux", "Tenue"};

    /** Point de départ, au-dessus du personnage ; puis, pour le skin du joueur, ce qu'on en garde. */
    private void renderStart(GuiGraphics g, boolean mine) {
        float w = 300;
        float x = 720 - w / 2;
        float y = TOP + 98;
        rect(g, x, y, w, 36, 18, CHIP);
        for (int i = 0; i < 2; i++) {
            boolean account = i == 1;
            boolean on = account == mine;
            float sx = x + 3 + i * (w - 6) / 2;
            float sw = (w - 6) / 2;
            if (on) rect(g, sx, y + 3, sw, 30, 15, WHITE);
            else if (hover(sx, y + 3, sw, 30)) rect(g, sx, y + 3, sw, 30, 15, CHIP_HOVER);
            String label = !account ? "Nouveau" : loadingSkin ? "Chargement…" : "Mon skin";
            textCentered(g, label, on ? SEMI : MEDIUM, 13, sx + sw / 2, y + 18, on ? INK : CHIP_TEXT);
            hit(sx, y + 3, sw, 30, () -> startFrom(account));
        }
        if (!mine) return;
        String keep = "Garder :";
        float cw = 84;
        float kw = width(keep, MEDIUM, 12) + 12;
        float cx = 720 - (kw + ZONES.length * (cw + 6) - 6) / 2;
        float cy = y + 46;
        text(g, keep, MEDIUM, 12, cx, cy + 14, MUTED);
        cx += kw;
        for (int i = 0; i < ZONES.length; i++) {
            int zone = 1 << i; // même ordre que SkinBase.TONE, FACE, HAIR, OUTFIT
            gridChip(g, cx, cy, cw, 28, ZONES[i], look.keeps(zone), () -> {
                look.toggle(zone);
                refresh();
            });
            cx += cw + 6;
        }
    }

    /** Nom du choix actuel, ou « Mon skin » s'il est gardé du skin de départ. */
    private String valueName(int field) {
        return look.keptField(field) ? "Mon skin" : look.name(field);
    }

    private boolean chosen(int field, int value) {
        return look.value[field] == value && !look.keptField(field);
    }

    private void set(int field, int value) {
        look.value[field] = Math.floorMod(value, CharacterLook.count(field));
        look.changed(field);
        refresh();
    }

    /**
     * Case Tatouages : 4 tatouages (pastilles 1 à 4) et la liste des motifs. Le motif choisi apparaît sur le
     * personnage ; on le fait ensuite glisser à la souris directement sur le personnage, où on veut.
     */
    private void renderTattoos(GuiGraphics g, float x, float y) {
        text(g, "Tatouages", SEMI, 13, x + PAD, y + PAD + 8, WHITE);
        for (int i = 0; i < CharacterLook.TATTOO_SLOTS; i++) {
            int slot = i;
            float bx = x + COL - PAD - 26 - (CharacterLook.TATTOO_SLOTS - 1 - i) * 32;
            boolean on = tattooSlot == i;
            boolean used = look.value[CharacterLook.TATTOO + 4 * i] > 0;
            rect(g, bx, y + PAD - 5, 26, 26, 13, on ? WHITE : hover(bx, y + PAD - 5, 26, 26) ? CHIP_HOVER : CHIP);
            textCentered(g, Integer.toString(i + 1), used || on ? SEMI : MEDIUM, 13, bx + 13, y + PAD + 8,
                    on ? INK : used ? WHITE : DIM);
            hit(bx, y + PAD - 5, 26, 26, () -> selectTattoo(slot));
        }

        int f = CharacterLook.TATTOO + 4 * tattooSlot;
        int count = CharacterLook.count(f);
        int pages = (count + TATTOO_PAGE - 1) / TATTOO_PAGE;
        tattooPage = Math.floorMod(tattooPage, pages);
        float cw = (INNER - 4 * 6) / 5;
        float ch = 51;
        String hint = look.value[f] > 0 ? "Glisse-le sur le personnage" : "Choisis un motif";
        for (int k = 0; k < TATTOO_PAGE; k++) {
            int i = tattooPage * TATTOO_PAGE + k;
            if (i >= count) break;
            float chx = x + PAD + (k % 5) * (cw + 6);
            float chy = y + 48 + (k / 5) * (ch + 6);
            boolean over = hover(chx, chy, cw, ch);
            if (over) hint = CharacterLook.option(f, i);
            if (i == 0) gridChip(g, chx, chy, cw, ch, "Aucun", look.value[f] == 0, () -> set(f, 0));
            else tattooTile(g, chx, chy, cw, ch, i, look.value[f] == i, over, () -> set(f, i));
        }

        float by = y + 50 + 3 * 36 + 4;
        float pr = x + COL - PAD;
        float room = pr - 112 - x - PAD;
        text(g, hint, MEDIUM, Math.min(12, 12 * room / Math.max(1, width(hint, MEDIUM, 12))), x + PAD, by + 13, DIM);
        circleSmall(g, pr - 26, by, "›", () -> tattooPage++);
        textCentered(g, (tattooPage + 1) + " / " + pages, MEDIUM, 12, pr - 52, by + 13, MUTED);
        circleSmall(g, pr - 104, by, "‹", () -> tattooPage--);
    }

    /** Case d'un motif : son image sur la couleur de peau du personnage ; un cadre blanc montre celui qui est choisi. */
    private void tattooTile(GuiGraphics g, float x, float y, float w, float h, int design, boolean on, boolean over,
            Runnable action) {
        int skin = look.swatch(CharacterLook.SKIN) | 0xFF000000;
        if (on || over) rect(g, x - 2, y - 2, w + 4, h + 4, 12, on ? WHITE : CHIP_HOVER);
        rect(g, x, y, w, h, 10, skin);
        Tattoos.Picture art = Tattoos.picture(design - 1);
        int aw = Math.min(SHEET_CELL, art.w());
        int ah = Math.min(SHEET_CELL, art.h());
        float size = Math.min(1.6F, Math.min((w - 10) / aw, (h - 6) / ah));
        int u = (design - 1) % SHEET_COLUMNS * SHEET_CELL;
        int v = (design - 1) / SHEET_COLUMNS * SHEET_CELL;
        minecraft.getTextureManager().getTexture(tattooSheet).setFilter(true, false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.pose().pushPose();
        g.pose().translate(x + (w - aw * size) / 2, y + (h - ah * size) / 2, 0);
        g.pose().scale(size, size, 1);
        g.blit(tattooSheet, 0, 0, u, v, aw, ah, sheetW, sheetH);
        g.pose().popPose();
        RenderSystem.disableBlend();
        hit(x, y, w, h, action);
    }

    private void selectTattoo(int slot) {
        tattooSlot = slot;
        tattooPage = look.value[CharacterLook.TATTOO + 4 * slot] / TATTOO_PAGE;
    }

    /** Ce qu'il y a sous la souris sur le personnage 3D : {endroit, x, y} en pixels du skin, ou null. */
    private int[] pick(double mouseX, double mouseY) {
        int[] best = null;
        float bestZ = Float.NEGATIVE_INFINITY;
        for (Pick p : picks) {
            for (int face = 0; face < 4; face++) {
                // Coins de la face : origine (haut gauche de la texture), droite, bas.
                Vector3f o;
                Vector3f u;
                Vector3f v;
                switch (face) {
                    case 0 -> { o = vec(p.x0, p.y0, p.z0); u = vec(p.x1, p.y0, p.z0); v = vec(p.x0, p.y1, p.z0); }
                    case 1 -> { o = vec(p.x1, p.y0, p.z1); u = vec(p.x0, p.y0, p.z1); v = vec(p.x1, p.y1, p.z1); }
                    case 2 -> { o = vec(p.x0, p.y0, p.z1); u = vec(p.x0, p.y0, p.z0); v = vec(p.x0, p.y1, p.z1); }
                    default -> { o = vec(p.x1, p.y0, p.z0); u = vec(p.x1, p.y0, p.z1); v = vec(p.x1, p.y1, p.z0); }
                }
                p.matrix.transformPosition(o);
                p.matrix.transformPosition(u);
                p.matrix.transformPosition(v);
                float ux = u.x - o.x;
                float uy = u.y - o.y;
                float vx = v.x - o.x;
                float vy = v.y - o.y;
                float det = ux * vy - uy * vx;
                if (Math.abs(det) < 1e-4F) continue;
                float dx = (float) mouseX - o.x;
                float dy = (float) mouseY - o.y;
                float a = (dx * vy - dy * vx) / det;
                float b = (ux * dy - uy * dx) / det;
                if (a < 0 || a >= 1 || b < 0 || b >= 1) continue;
                float z = o.z + a * (u.z - o.z) + b * (v.z - o.z);
                if (z <= bestZ) continue;
                int place = CharacterLook.place(p.part, face);
                if (place < 0) continue;
                int[] size = look.placeSize(place);
                bestZ = z;
                best = new int[] {place, (int) (a * size[0]), (int) (b * size[1])};
            }
        }
        return best;
    }

    private static Vector3f vec(float x, float y, float z) {
        return new Vector3f(x, y, z);
    }

    /** Clic sur le personnage : attrape le tatouage qui est sous la souris, s'il y en a un. */
    private boolean grabTattoo() {
        int[] at = pick(gx, gy);
        if (at == null) return false;
        int found = -1;
        for (int n = 0; n < CharacterLook.TATTOO_SLOTS; n++) {
            int slot = (tattooSlot + n) % CharacterLook.TATTOO_SLOTS;
            int f = CharacterLook.TATTOO + 4 * slot;
            int design = look.value[f];
            if (design <= 0) continue;
            int[] offset = look.tattooOffset(slot, at[0], at[1], at[2]);
            if (offset == null) continue;
            int[] size = CharacterLook.tattooSize(design);
            if (Math.abs(offset[0]) <= size[0] / 2 + 1 && Math.abs(offset[1]) <= size[1] / 2 + 1) {
                found = slot;
                grabX = -offset[0];
                grabY = -offset[1];
                break;
            }
        }
        if (found < 0) return false;
        if (found != tattooSlot) selectTattoo(found);
        tattooDrag = true;
        return true;
    }

    /** Fait suivre la souris au tatouage attrapé, sur n'importe quelle partie du corps. */
    private void dragTattoo(double mouseX, double mouseY) {
        int[] at = pick(mouseX, mouseY);
        if (at == null) return;
        int f = CharacterLook.TATTOO + 4 * tattooSlot;
        int[] size = look.placeSize(at[0]);
        int tx = Math.max(0, Math.min(size[0] - 1, at[1] + grabX));
        int ty = Math.max(0, Math.min(size[1] - 1, at[2] + grabY));
        if (look.value[f + 1] == at[0] && look.value[f + 2] == tx && look.value[f + 3] == ty) return;
        look.value[f + 1] = at[0];
        look.value[f + 2] = tx;
        look.value[f + 3] = ty;
        refresh();
    }

    /** Case sombre arrondie avec un fin liseré clair. */
    private static void card(GuiGraphics g, float x, float y, float w, float h) {
        rect(g, x, y, w, h, 24, CARD_EDGE);
        rect(g, x + 1, y + 1, w - 2, h - 2, 23, CARD);
    }

    /** Titre de case, et à droite le choix actuel en gris. */
    private void header(GuiGraphics g, float x, float y, String title, String value) {
        text(g, title, SEMI, 13, x + PAD, y + PAD + 8, WHITE);
        if (value != null) text(g, value, MEDIUM, 13, x + COL - PAD - width(value, MEDIUM, 13), y + PAD + 8, MUTED);
    }

    /** Petit bouton rond de 26 (pages des coupes). */
    private void circleSmall(GuiGraphics g, float x, float y, String label, Runnable action) {
        rect(g, x, y, 26, 26, 13, hover(x, y, 26, 26) ? CHIP_HOVER : CHIP);
        textCentered(g, label, MEDIUM, 14, x + 13, y + 13, WHITE);
        hit(x, y, 26, 26, action);
    }

    private void circleButton(GuiGraphics g, float x, float y, String label, Runnable action) {
        rect(g, x, y, 42, 42, 21, hover(x, y, 42, 42) ? CHIP_HOVER : CHIP);
        textCentered(g, label, MEDIUM, 18, x + 21, y + 21, WHITE);
        hit(x, y, 42, 42, action);
    }

    /** Ronds de couleur sur plusieurs lignes, qui prennent toute la largeur de la case. */
    private void swatchGrid(GuiGraphics g, int field, float x, float y, int perRow, float size, float rowGap) {
        int n = CharacterLook.count(field);
        float gap = (INNER - perRow * size) / (perRow - 1);
        CharacterLook probe = look.copy();
        for (int i = 0; i < n; i++) {
            float sx = x + (i % perRow) * (size + gap);
            float sy = y + (i / perRow) * (size + rowGap);
            probe.value[field] = i;
            probe.changed(field);
            int color = probe.swatch(field) | 0xFF000000;
            if (chosen(field, i)) {
                rect(g, sx - 4, sy - 4, size + 8, size + 8, (size + 8) / 2, WHITE);
                rect(g, sx - 2, sy - 2, size + 4, size + 4, (size + 4) / 2, CARD);
            } else if (hover(sx, sy, size, size)) {
                rect(g, sx - 3, sy - 3, size + 6, size + 6, (size + 6) / 2, 0x50FFFFFF);
            }
            rect(g, sx, sy, size, size, size / 2, color);
            int index = i;
            hit(sx - 3, sy - 3, size + 6, size + 6, () -> set(field, index));
        }
    }

    /** Ligne « Nom ‹ valeur › » : flèche de gauche = choix précédent, le reste = suivant. */
    private void listRow(GuiGraphics g, float x, float y, float h, String label, int field) {
        listRow(g, x, y, INNER, h, label, field);
    }

    private void listRow(GuiGraphics g, float x, float y, float w, float h, String label, int field) {
        g.fill(Math.round(x), Math.round(y), Math.round(x + w), Math.round(y) + 1, LINE);
        float cy = y + h / 2;
        text(g, label, MEDIUM, 13, x, cy, MUTED);
        float right = x + w;
        float valueW = 122;
        float vx = right - 16 - valueW;
        boolean overPrev = hover(vx - 22, y, 22 + valueW / 2, h);
        boolean overNext = hover(vx + valueW / 2, y, valueW / 2 + 16, h);
        textCentered(g, "‹", MEDIUM, 16, vx - 10, cy, overPrev ? WHITE : DIM);
        textCentered(g, "›", MEDIUM, 16, right - 6, cy, overNext ? WHITE : DIM);
        String value = valueName(field);
        float size = Math.min(13, 13 * (valueW - 6) / Math.max(1, width(value, MEDIUM, 13)));
        textCentered(g, value, MEDIUM, size, vx + valueW / 2, cy, WHITE);
        boolean colored = field == CharacterLook.EYE_COLOR || field == CharacterLook.LIP || field == CharacterLook.UNDERWEAR_COLOR;
        if (colored && !look.keptField(field)) {
            float tw = width(value, MEDIUM, size);
            rect(g, vx + valueW / 2 - tw / 2 - 18, cy - 6, 12, 12, 6, look.swatch(field) | 0xFF000000);
        }
        // Depuis « Mon skin », le premier clic montre le choix déjà préparé.
        int current = look.value[field];
        int step = look.keptField(field) ? 0 : 1;
        hit(vx - 22, y, 22 + valueW / 2, h, () -> set(field, current - step));
        hit(vx + valueW / 2, y, valueW / 2 + 16, h, () -> set(field, current + step));
    }

    /** Ligne avec un interrupteur à droite. */
    private void toggleRow(GuiGraphics g, float x, float y, float h, String label, boolean on, Runnable action) {
        g.fill(Math.round(x), Math.round(y), Math.round(x + INNER), Math.round(y) + 1, LINE);
        float cy = y + h / 2;
        text(g, label, MEDIUM, 13, x, cy, MUTED);
        float tx = x + INNER - 46;
        rect(g, tx, cy - 14, 46, 28, 14, on ? WHITE : SEG_ON);
        rect(g, on ? tx + 21 : tx + 3, cy - 11, 22, 22, 11, on ? INK : WHITE);
        hit(x, y, INNER, h, action);
    }

    /** Pastille d'une grille (coupes de cheveux) ; le texte rétrécit s'il ne tient pas. */
    private void gridChip(GuiGraphics g, float x, float y, float w, float h, String label, boolean on, Runnable action) {
        rect(g, x, y, w, h, 10, on ? WHITE : hover(x, y, w, h) ? INPUT_HOVER : INPUT);
        float size = Math.min(12, 12 * (w - 10) / Math.max(1, width(label, MEDIUM, 12)));
        textCentered(g, label, on ? SEMI : MEDIUM, size, x + w / 2, y + h / 2, on ? INK : CHIP_TEXT);
        hit(x, y, w, h, action);
    }

    // --- Fin -----------------------------------------------------------------------------------

    private void renderDone(GuiGraphics g) {
        float cx = questions == null ? 720 : 370;
        float feet = vh - 260;
        stage(g, cx, feet, Math.min(560, feet - 190), false);
        textCentered(g, !aConfirmer() ? "Personnage créé" : "Ton personnage est prêt", MEDIUM, 14, 720, 74, MUTED);
        String big = "Bienvenue, " + prenom() + ".";
        float size = Math.min(52, 52 * 1100 / Math.max(1, width(big, HUGE, 52)));
        textCentered(g, big, HUGE, size, 720, 128, WHITE);
        if (questions != null) questions.resultat(g, 700, (190 + vh - 180) / 2, 640);
        String info = !aConfirmer() ? "Ce skin remplace celui de ton compte sur le serveur. Tout le monde le voit déjà."
                : (depart == null ? "" : depart.choix().nom + ". ") + "Tu peux encore tout changer. Ton personnage sera enregistré quand tu entreras en ville.";
        textCentered(g, error.isEmpty() ? info : error, MEDIUM, 14, 720, vh - 146, error.isEmpty() ? SOFT : RED);
        String enter = "Entrer en ville";
        List<String> edits = new ArrayList<>(List.of(aConfirmer() ? "Modifier le personnage" : "Modifier"));
        List<Integer> etapes = new ArrayList<>(List.of(1));
        if (questions != null) {
            edits.add("Modifier mes réponses");
            etapes.add(2);
        }
        if (depart != null) {
            edits.add("Modifier mon départ");
            etapes.add(DEPART);
        }
        float w2 = width(enter, SEMI, 15) + 68;
        float total = w2;
        for (String edit : edits) total += width(edit, MEDIUM, 15) + 52 + 10;
        float x = 720 - total / 2;
        float y = vh - 116;
        for (int i = 0; i < edits.size(); i++) {
            float w1 = width(edits.get(i), MEDIUM, 15) + 52;
            int etape = etapes.get(i);
            rect(g, x, y, w1, 50, 25, hover(x, y, w1, 50) ? CHIP_HOVER : CHIP);
            textCentered(g, edits.get(i), MEDIUM, 15, x + w1 / 2, y + 25, WHITE);
            hit(x, y, w1, 50, () -> go(etape));
            x += w1 + 10;
        }
        rect(g, x, y, w2, 50, 25, WHITE);
        textCentered(g, enter, SEMI, 15, x + w2 / 2, y + 25, INK);
        hit(x, y, w2, 50, this::entrerEnVille);
    }

    // --- Entrées -------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (editor != null) return editor.mouseClicked(mouseX, mouseY, button);
        if (button == 0 && k > 0) {
            double vx = mouseX / k;
            double vy = mouseY / k;
            mx = (float) vx;
            my = (float) vy;
            gx = mouseX;
            gy = mouseY;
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
        if (editor != null) return editor.mouseDragged(mouseX, mouseY, button);
        if (dragging) {
            yaw += (float) (dragX / k) * 0.6F;
            return true;
        }
        if (tattooDrag) {
            dragTattoo(mouseX, mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (editor != null) {
            editor.mouseReleased();
            return true;
        }
        dragging = false;
        tattooDrag = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private int maxLength(int index) {
        return switch (index) {
            case 3 -> Personnage.MAX_CITY;
            default -> Personnage.MAX_NAME;
        };
    }

    private void type(String text) {
        if (focus == 0) return;
        StringBuilder clean = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c >= ' ' && c != '\u00A7' && c != 127) clean.append(c);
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
        if (editor != null) return editor.keyPressed(keyCode);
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
                if (focus < 3) focus++;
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
        if (step == 2 && questions.touche(keyCode)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Un admin reprendra la création à sa prochaine connexion, ou avec /personnage. */
    private void plusTard() {
        arrivee = false;
        Arrivee.finir();
        PacketDistributor.sendToServer(new Personnage.PlusTardPayload());
        onClose();
    }

    @Override
    public void onClose() {
        if (arrivee) { // le menu Échap, pour pouvoir quitter ; l'écran revient quand il se ferme (voir Arrivee)
            minecraft.setScreen(new PauseScreen(true));
            return;
        }
        if (step == FIN && aConfirmer()) { // rien n'est encore enregistré : on revient à la dernière étape
            go(depart != null ? DEPART : 2);
            return;
        }
        fermer();
    }

    private void fermer() {
        Screen back = parent;
        // Si le menu du PNJ a été fermé entre-temps, on ne le rouvre pas.
        if (back instanceof AbstractContainerScreen<?> screen
                && (minecraft.player == null || minecraft.player.containerMenu != screen.getMenu())) {
            back = null;
        }
        minecraft.setScreen(back);
    }

    @Override
    public void removed() {
        if (editor != null) editor.close();
        if (texture != null) {
            minecraft.getTextureManager().release(textureId);
            minecraft.getTextureManager().release(tattooSheet);
            texture = null;
            if (questions != null) questions.fermer();
            if (depart != null) depart.fermer();
        }
        super.removed();
    }
}
