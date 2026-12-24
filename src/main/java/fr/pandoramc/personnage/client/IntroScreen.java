package fr.pandoramc.personnage.client;

import org.lwjgl.glfw.GLFW;

import fr.pandoramc.PandoraMC;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

/**
 * Tout premier écran d'un nouveau joueur : fond noir, trois phrases qui se suivent et une musique angoissante, puis
 * quelques secondes de noir. Les temps sont calés sur la musique (sounds/intro/musique.ogg, 34 s) : la dernière phrase
 * tombe avec le coup grave, à 14 s, et le créateur s'ouvre avec le bruit de la lampe, à 26 s ; la musique finit dessous.
 */
public class IntroScreen extends Screen {
    /** Une phrase : apparition, durée de l'apparition, disparition, durée de la disparition (secondes), taille. */
    private record Phrase(String texte, float debut, float entree, float fin, float sortie, float taille) {}

    private static final Phrase[] PHRASES = {
            new Phrase("Le monde d’avant n’existe plus.", 1.5F, 1.8F, 5.6F, 1.3F, 31),
            new Phrase("Sous terre, on croyait pouvoir survivre.", 7.3F, 1.8F, 11.9F, 1.4F, 31),
            new Phrase("On n’en revient jamais.", 14F, 0.12F, 18.2F, 2.6F, 46)};
    private static final float FIN = 26F;
    /** Durée du fondu quand on passe l'intro. */
    private static final float PASSER = 0.7F;

    private static final ResourceLocation POLICE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "carnet_grand");
    private static final ResourceLocation PETIT = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "ui_medium");
    private static final ResourceLocation MUSIQUE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "intro.musique");

    private final Runnable suite;
    private SoundInstance musique;
    private long debut;
    private long passe;
    private boolean fini;

    IntroScreen(Runnable suite) {
        super(Component.literal("Introduction"));
        this.suite = suite;
    }

    @Override
    protected void init() {
        if (musique != null) return; // la fenêtre a seulement changé de taille
        minecraft.getMusicManager().stopPlaying();
        musique = new SimpleSoundInstance(MUSIQUE, SoundSource.MASTER, 1, 1, SoundInstance.createUnseededRandom(), false, 0,
                SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        minecraft.getSoundManager().play(musique);
        debut = Util.getMillis();
    }

    @Override
    public void tick() {
        minecraft.getMusicManager().stopPlaying();
    }

    /** À chaque image plutôt qu'à chaque tick : la lampe du créateur doit s'allumer avec son bruit. */
    private void avancer() {
        long t = Util.getMillis();
        if (fini || (passe == 0 ? t - debut < FIN * 1000 : t - passe < PASSER * 1000)) return;
        fini = true;
        if (passe != 0) minecraft.getSoundManager().stop(musique);
        suite.run();
    }

    private void passer() {
        if (passe == 0 && Util.getMillis() - debut > 400) passe = Util.getMillis();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Tout est dessiné dans render().
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xFF000000);
        minecraft.tell(this::avancer);
        long now = Util.getMillis();
        float t = (now - debut) / 1000F;
        float reste = passe == 0 ? 1 : Math.max(0, 1 - (now - passe) / 1000F / PASSER);
        for (Phrase p : PHRASES) {
            float a = doux((t - p.debut) / p.entree) * (1 - doux((t - p.fin) / p.sortie)) * reste;
            // La phrase avance très lentement vers le joueur.
            if (a > 0.02F) texte(g, p.texte, POLICE, 16.5F, 9.5F, p.taille * (1 + 0.012F * (t - p.debut)), height / 2F, a, 0xE9E4D8);
        }
        float aide = doux((t - 3) / 1.5F) * (1 - doux((t - 12) / 1)) * reste * 0.4F;
        if (aide > 0.02F) texte(g, "Clique pour passer", PETIT, 6.5F, 5, 14, height - 34 * width / 1440F, aide, 0xFFFFFF);
    }

    private static float doux(float x) {
        x = Mth.clamp(x, 0, 1);
        return x * x * (3 - 2 * x);
    }

    /** Texte centré ; {@code taille} pour une fenêtre de 1440 de large, {@code base} et {@code milieu} : ceux de la police. */
    private void texte(GuiGraphics g, String s, ResourceLocation police, float base, float milieu, float taille, float cy, float alpha, int rgb) {
        Component c = Component.literal(s).withStyle(Style.EMPTY.withFont(police));
        float k = taille * width / 1440F / base;
        g.pose().pushPose();
        g.pose().translate(width / 2F - font.width(c) * k / 2, cy - milieu * k, 0);
        g.pose().scale(k, k, 1);
        g.drawString(font, c, 0, 0, Math.round(alpha * 255) << 24 | rgb, false);
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        passer();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_SPACE || keyCode == GLFW.GLFW_KEY_ENTER) passer();
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        if (!fini && musique != null) minecraft.getSoundManager().stop(musique);
    }
}
