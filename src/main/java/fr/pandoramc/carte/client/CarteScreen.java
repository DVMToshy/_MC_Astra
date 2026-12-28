package fr.pandoramc.carte.client;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;

import com.google.common.hash.Hashing;
import com.mojang.logging.LogUtils;

import fr.pandoramc.carte.Carte;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Attente pendant que la carte se télécharge (la première fois) puis s'installe dans le nouveau monde. */
public final class CarteScreen extends Screen {
    private static final int LARGEUR = 260, ORANGE = 0xFFD9822B;

    private static final String OR_DU_PACK = "d959e00a6c71b81ed8f6bdf1aad022faec30a376047d2a55665b92bf71023ec1";

    private final Screen retour;
    private final Path monde;
    private final Runnable suite;

    private volatile Carte.Etape etape = Carte.Etape.TELECHARGEMENT;
    private volatile float part;
    private volatile long fait, total;
    private volatile boolean annule;
    /** Ce qui n'a pas marché, ou null. */
    private Component erreur;
    private boolean lance;

    public CarteScreen(Screen retour, Path monde, Runnable suite) {
        super(Component.translatable("pandoramc.carte.titre"));
        this.retour = retour;
        this.monde = monde;
        this.suite = suite;
    }

    @Override
    protected void init() {
        int y = height / 2 + 44;
        if (erreur == null) {
            addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(width / 2 - 75, y, 150, 20).build());
            if (!lance) demarrer();
        } else {
            addRenderableWidget(Button.builder(Component.translatable("pandoramc.carte.reessayer"), b -> {
                erreur = null;
                rebuildWidgets();
            }).bounds(width / 2 - 154, y, 150, 20).build());
            addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, b -> onClose()).bounds(width / 2 + 4, y, 150, 20).build());
        }
    }

    private void demarrer() {
        lance = true;
        part = 0;
        boolean pack = packActif();
        Thread t = new Thread(() -> {
            try {
                Carte.installer(monde, pack, new Carte.Suivi() {
                    @Override
                    public void avance(Carte.Etape e, float p, long f, long n) {
                        etape = e;
                        part = p;
                        fait = f;
                        total = n;
                    }

                    @Override
                    public boolean getAsBoolean() {
                        return annule;
                    }
                });
                minecraft.execute(suite);
            } catch (CancellationException e) {
                minecraft.execute(() -> minecraft.setScreen(retour));
            } catch (Exception | OutOfMemoryError e) {
                LogUtils.getLogger().error("Installation de la carte impossible", e);
                minecraft.execute(() -> echec(e));
            }
        }, "PandoraMC installation de la carte");
        t.setDaemon(true);
        t.start();
    }

    /** Vrai si le pack de textures de la carte est allumé : on le reconnaît à son bloc d'or, qui est un mur de briques. */
    private static boolean packActif() {
        try (InputStream in = Minecraft.getInstance().getResourceManager().open(ResourceLocation.withDefaultNamespace("textures/block/gold_block.png"))) {
            return Hashing.sha256().hashBytes(in.readAllBytes()).toString().equals(OR_DU_PACK);
        } catch (IOException e) {
            return false;
        }
    }

    private void echec(Throwable e) {
        if (annule) {
            minecraft.setScreen(retour);
            return;
        }
        lance = false;
        erreur = e instanceof Carte.PlaceInsuffisante p
                ? Component.translatable("pandoramc.carte.place", String.format("%.1f", Math.max(0.1, p.manque / 1e9)))
                : Component.translatable(etape == Carte.Etape.INSTALLATION ? "pandoramc.carte.erreur" : "pandoramc.carte.erreur_reseau");
        rebuildWidgets();
    }

    /** Annuler : on attend que le travail en cours s'arrête proprement avant de revenir. */
    @Override
    public void onClose() {
        annule = true;
        if (!lance) minecraft.setScreen(retour);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int x = width / 2, y = height / 2;
        g.pose().pushPose();
        g.pose().translate(x, y - 62, 0);
        g.pose().scale(2, 2, 1);
        g.drawCenteredString(font, title, 0, 0, 0xFFFFFFFF);
        g.pose().popPose();
        if (erreur != null) {
            int ligne = y - 26;
            for (var l : font.split(erreur, 320)) {
                g.drawCenteredString(font, l, x, ligne, 0xFFFF9080);
                ligne += 12;
            }
            return;
        }
        Component quoi = annule ? Component.translatable("pandoramc.carte.annulation") : switch (etape) {
            case TELECHARGEMENT -> total == 0 ? Component.translatable("pandoramc.carte.connexion")
                    : Component.translatable("pandoramc.carte.telechargement", fait / 1_000_000, total / 1_000_000);
            case VERIFICATION -> Component.translatable("pandoramc.carte.verification");
            case INSTALLATION -> Component.translatable("pandoramc.carte.installation");
        };
        g.drawCenteredString(font, quoi, x, y - 22, 0xFFE8E0D8);
        int gauche = x - LARGEUR / 2;
        g.fill(gauche - 1, y - 5, gauche + LARGEUR + 1, y + 7, 0xFF8A8078);
        g.fill(gauche, y - 4, gauche + LARGEUR, y + 6, 0xFF15110E);
        g.fill(gauche, y - 4, gauche + Mth.floor(LARGEUR * Mth.clamp(part, 0, 1)), y + 6, ORANGE);
        g.drawCenteredString(font, Mth.floor(part * 100) + " %", x, y - 3, 0xFFFFFFFF);
        if (etape != Carte.Etape.INSTALLATION) {
            g.drawCenteredString(font, Component.translatable("pandoramc.carte.une_fois"), x, y + 18, 0xFFA8A098);
        }
    }
}
