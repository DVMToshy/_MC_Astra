package fr.pandoramc.blessures.client;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.blessures.Actes;
import fr.pandoramc.blessures.Impact;
import fr.pandoramc.blessures.Soins;
import fr.pandoramc.defibrillateur.client.DefibrillateurClient;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Mini-jeu du soignant à l'écran, dessiné sur la blessure du joueur soigné, sans ouvrir de menu : la vue se fixe sur la
 * blessure et la souris guide la main ({@link QteSoin}). Clic droit pour arrêter. Le serveur reçoit les mouvements, que
 * les autres joueurs voient (voir {@link SoinsAnimations}).
 */
public final class QteSoinClient {
    private static final int VERT = 0xFF3DBA6F, ROUGE = 0xFFE0484E;
    /** Rayon du jeu dans le monde, en blocs. */
    private static final float RAYON = 0.27F;
    private static final long BILAN_MS = 900, ESSAI_MS = 1300;
    /** Degrés sous la blessure où vise la vue : la blessure est un peu au-dessus du milieu, et la consigne tient dessous. */
    private static final float PLUS_HAUT = 6;
    /** Sensibilité qui rend nul le mouvement de la vue (elle est multipliée par 0,6 puis augmentée de 0,2). */
    private static final double SOURIS_BLOQUEE = -1D / 3D;

    private static final class Partie {
        final Actes.Payload p;
        final Soins.Qte r;
        final QteSoin jeu;
        final ItemStack objet;
        /** Menu à rouvrir après un essai ; null pour un vrai soin. */
        @Nullable
        final Screen retour;
        final boolean essai;
        final long debut = Util.getMillis();
        long dernier = debut, fauteA = -10_000, etapeA = -10_000, finA;
        /** -1 en cours, 1 réussi, 0 raté. */
        int resultat = -1;
        int erreurs, etapes;
        double sourisX, sourisY;
        boolean droitLache;

        Partie(Actes.Payload p, Soins.Qte r, ItemStack objet, boolean essai, @Nullable Screen retour) {
            this.p = p;
            this.r = r;
            this.objet = objet;
            this.essai = essai;
            this.retour = retour;
            jeu = QteSoin.creer(p.acte(), p.taille(), p.aspect(), p.graine(), new QteSoin.Reglage(r.zone() / 100F, r.vitesse() / 100F));
            Minecraft mc = Minecraft.getInstance();
            sourisX = mc.mouseHandler.xpos();
            sourisY = mc.mouseHandler.ypos();
        }

        float reste() {
            return Math.max(0, r.temps() - (Util.getMillis() - debut) / 1000F);
        }
    }

    @Nullable
    private static Partie partie;
    /** Centre du jeu à l'écran et son rayon, en pixels d'interface. */
    private static float cx, cy, rayon;
    /** Rapprochement de la vue, et sa force (la vue est déjà tout près pour une défibrillation). */
    private static float zoom, plan = 0.14F;

    private QteSoinClient() {}

    /** Le serveur annonce le début ou la fin d'un geste. */
    static void recevoir(Actes.Payload p) {
        LocalPlayer moi = Minecraft.getInstance().player;
        if (moi == null || p.soignant() != moi.getId()) return;
        if (p.ticks() > 0) {
            partie = p.jeu() ? new Partie(p, Soins.get().qte(), moi.getItemInHand(p.autreMain() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND).copy(), false, null) : null;
            rayon = 0;
            plan = p.acte() == Soins.DEFIBRILLER ? 0.1F : 0.14F;
        } else if (partie != null && !partie.essai && partie.resultat < 0) {
            partie = null;
        }
    }

    /** Essai d'un mini-jeu depuis F6, tout seul : rien n'est soigné, le menu revient à la fin. */
    public static void essayer(int acte, Soins.Qte r, ItemStack objet, int aspect, @Nullable Screen retour) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || partie != null && !partie.essai) return;
        mc.setScreen(null);
        Actes.Payload p = new Actes.Payload(mc.player.getId(), mc.player.getId(), acte, r.temps() * 20, false,
                new Impact.Point(Impact.CORPS, Impact.DEVANT, 0.5F, 0.35F), true, 2, aspect, mc.player.getRandom().nextInt());
        partie = new Partie(p, r, objet, true, retour);
        rayon = 0;
        SoinsAnimations.essai(p, objet);
    }

    static boolean enCours() {
        return partie != null && partie.resultat < 0;
    }

    private static void envoyer(Partie g, int etat) {
        float x = g.jeu.mainX(), y = g.jeu.mainY();
        if (g.p.acte() == Soins.DEFIBRILLER) {
            // Les autres voient l'électrode exactement là où il la tient, sur le buste.
            float[] m = DefibrillateurClient.raconter();
            x = m[0];
            y = m[1];
        }
        Actes.Jeu j = new Actes.Jeu(etat, g.jeu.avance(), Mth.clamp(x, -2, 2), Mth.clamp(y, -2, 2), g.jeu.appuie());
        SoinsAnimations.suivre(new Actes.Suivi(g.p.soignant(), j));
        if (!g.essai) PacketDistributor.sendToServer(j);
    }

    private static void finir(Partie g, boolean reussi) {
        g.resultat = reussi ? 1 : 0;
        g.finA = Util.getMillis();
        envoyer(g, reussi ? Actes.REUSSI : Actes.ECHEC);
        // Au défibrillateur, on entend la décharge.
        if (!reussi || g.p.acte() != Soins.DEFIBRILLER) son(reussi ? SoundEvents.PLAYER_LEVELUP : SoundEvents.VILLAGER_NO, 0.35F, reussi ? 1.7F : 0.9F);
        if (g.essai) SoinsAnimations.finEssai(g.p.soignant());
    }

    private static void abandonner(Partie g) {
        envoyer(g, Actes.ABANDON);
        if (g.essai) {
            SoinsAnimations.finEssai(g.p.soignant());
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen == null && g.retour != null) mc.setScreen(g.retour);
        }
        partie = null;
    }

    private static void son(SoundEvent s, float volume, float ton) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(s, ton, volume));
    }

    /** Une image du jeu : lit la souris et le clic. */
    private static void avancer(Partie g) {
        Minecraft mc = Minecraft.getInstance();
        long now = Util.getMillis();
        float dt = (now - g.dernier) / 1000F;
        g.dernier = now;
        double sx = mc.mouseHandler.xpos(), sy = mc.mouseHandler.ypos();
        float echelle = (float) mc.getWindow().getScreenWidth() / mc.getWindow().getGuiScaledWidth() * Math.max(20, rayon);
        float mx = (float) (sx - g.sourisX) / echelle, my = (float) (sy - g.sourisY) / echelle;
        g.sourisX = sx;
        g.sourisY = sy;
        if (g.resultat >= 0) return;
        g.jeu.pas(dt, mx, my, mc.options.keyAttack.isDown());
        float ton = g.jeu.ton();
        if (ton > 0) son(SoundEvents.NOTE_BLOCK_BIT.value(), 0.25F, ton);
        if (g.jeu.erreurs() > g.erreurs) {
            g.erreurs = g.jeu.erreurs();
            g.fauteA = now;
            envoyer(g, Actes.ERREUR);
            son(SoundEvents.SLIME_SQUISH_SMALL, 0.8F, 0.6F);
            if (g.r.erreurs() > 0 && g.erreurs >= g.r.erreurs()) {
                finir(g, false);
                return;
            }
        }
        if (g.jeu.etapes() > g.etapes) {
            g.etapes = g.jeu.etapes();
            g.etapeA = now;
            son(SoundEvents.NOTE_BLOCK_HAT.value(), 0.5F, 1.4F);
            if (!g.jeu.fini()) envoyer(g, Actes.ETAPE);
        }
        if (g.jeu.fini()) finir(g, true);
        else if (g.reste() <= 0) finir(g, false);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (!Minecraft.getInstance().options.keyUse.isDown()) relacher = false;
        else if (partie != null) relacher = true;
        Partie g = partie;
        zoom += ((g != null && !g.essai && g.resultat < 0 ? 1 : 0) - zoom) * 0.25F;
        if (g == null) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer moi = mc.player;
        if (moi == null || mc.level == null) {
            partie = null;
            return;
        }
        if (g.resultat >= 0) {
            if (Util.getMillis() - g.finA > (g.essai ? ESSAI_MS : BILAN_MS)) {
                partie = null;
                if (g.essai && g.retour != null && mc.screen == null) mc.setScreen(g.retour);
            }
            return;
        }
        // Le clic droit qui a lancé le soin doit d'abord être relâché.
        boolean droit = mc.options.keyUse.isDown();
        if (!droit) g.droitLache = true;
        if (mc.screen != null || droit && g.droitLache || !moi.isAlive()) {
            abandonner(g);
            return;
        }
        if (moi.tickCount % 2 == 0) envoyer(g, Actes.MOUVEMENT);
    }

    /** Le bouton droit est resté enfoncé depuis le dernier mini-jeu. */
    private static boolean relacher;

    // --- Commandes --------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onClic(InputEvent.InteractionKeyMappingTriggered event) {
        // Le clic droit qui arrête un soin, encore enfoncé, ne doit pas en lancer un autre.
        if (partie == null && !(relacher && event.isUseItem())) return;
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    @SubscribeEvent
    public static void onVue(CalculatePlayerTurnEvent event) {
        if (enCours()) event.setMouseSensitivity(SOURIS_BLOQUEE);
    }

    /** On ne marche pas en soignant : ça interromprait le soin. */
    @SubscribeEvent
    public static void onMarche(MovementInputUpdateEvent event) {
        if (!enCours()) return;
        var i = event.getInput();
        i.leftImpulse = i.forwardImpulse = 0;
        i.up = i.down = i.left = i.right = i.jumping = false;
    }

    @SubscribeEvent
    public static void onFov(ComputeFovModifierEvent event) {
        if (zoom > 0.01F) event.setNewFovModifier(event.getNewFovModifier() * (1 - plan * zoom));
    }

    // --- Place à l'écran --------------------------------------------------------------------------

    @SubscribeEvent
    public static void onMonde(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Partie g = partie;
        if (g == null) return;
        Minecraft mc = Minecraft.getInstance();
        float w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
        float max = Math.min(64, h * 0.17F), x = w / 2, y = h * 0.44F, r = max;
        LocalPlayer moi = mc.player;
        if (g.p.soignant() != g.p.cible() && moi != null && mc.level != null && mc.level.getEntity(g.p.cible()) instanceof Player cible) {
            float partiel = mc.getTimer().getGameTimeDeltaPartialTick(true);
            Matrix4f partie = SoinsAnimations.partie(cible, partiel, g.p.point().partie());
            Vector3f v = partie.transformPosition(Impact.local(g.p.point()));
            Vec3 plaie = cible.getPosition(partiel).add(v.x, v.y, v.z);
            boolean genoux = g.p.acte() == Soins.DEFIBRILLER;
            if (g.resultat < 0) regarder(moi, genoux ? event.getCamera().getPosition() : moi.getEyePosition(1F), plaie, (Util.getMillis() - g.dernier) / 1000F);
            Camera camera = event.getCamera();
            Vec3 c = plaie.subtract(camera.getPosition());
            Vector3f haut = camera.getUpVector();
            Matrix4f m = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).mul(event.getPoseStack().last().pose());
            if (genoux) electrodes(g, m, partie, cible.getPosition(partiel).subtract(camera.getPosition()), w, h);
            float[] a = projeter(m, c), b = projeter(m, c.add(haut.x() * RAYON, haut.y() * RAYON, haut.z() * RAYON));
            if (a != null && b != null) {
                r = Mth.clamp(Math.abs(b[1] - a[1]) / 2 * h, Math.min(34, max), max);
                x = Mth.clamp((a[0] + 1) / 2 * w, r * 1.6F, w - r * 1.6F);
                y = (1 - a[1]) / 2 * h;
            }
        }
        // Le nom du geste reste visible en haut, la consigne au-dessus des cœurs et de la soif.
        y = Math.max(r * 1.4F + 20, Math.min(y, h - 90 - r * 1.4F));
        if (rayon == 0) {
            cx = x;
            cy = y;
            rayon = r;
        } else {
            cx += (x - cx) * 0.35F;
            cy += (y - cy) * 0.35F;
            rayon += (r - rayon) * 0.2F;
        }
        avancer(g);
    }

    /** Le mini-jeu apprend où sont, à l'écran, les deux places des électrodes, et la main où elle est sur le buste. */
    private static void electrodes(Partie g, Matrix4f m, Matrix4f buste, Vec3 pieds, float w, float h) {
        if (rayon == 0) return;
        float[] p = new float[4];
        for (int i = 0; i < 2; i++) {
            float[] e = surEcran(m, buste, pieds, new Vector3f(DefibrillateurClient.place(g.p.soignant(), i)), w, h);
            if (e == null) return;
            float k = 1 / Math.max(1, Mth.sqrt(e[0] * e[0] + e[1] * e[1]) / 1.1F);
            p[2 * i] = e[0] * k;
            p[2 * i + 1] = e[1] * k;
        }
        g.jeu.placer(p[0], p[1], p[2], p[3]);
        float z = -2.5F - DefibrillateurClient.SURVOL;
        float[] o = surEcran(m, buste, pieds, new Vector3f(0, 5, z), w, h), a = surEcran(m, buste, pieds, new Vector3f(4, 5, z), w, h),
                b = surEcran(m, buste, pieds, new Vector3f(0, 9, z), w, h);
        if (o == null || a == null || b == null) return;
        float ax = a[0] - o[0], ay = a[1] - o[1], bx = b[0] - o[0], by = b[1] - o[1], det = ax * by - ay * bx, x = g.jeu.mainX() - o[0], y = g.jeu.mainY() - o[1];
        if (Math.abs(det) > 1.0E-4F) DefibrillateurClient.viser(4 * (x * by - y * bx) / det, 5 + 4 * (ax * y - ay * x) / det);
    }

    /** Un point du buste, dans les unités du jeu. */
    @Nullable
    private static float[] surEcran(Matrix4f m, Matrix4f buste, Vec3 pieds, Vector3f point, float w, float h) {
        Vector3f v = buste.transformPosition(point);
        float[] e = projeter(m, pieds.add(v.x, v.y, v.z));
        return e == null ? null : new float[] {((e[0] + 1) / 2 * w - cx) / rayon, ((1 - e[1]) / 2 * h - cy) / rayon};
    }

    @Nullable
    private static float[] projeter(Matrix4f m, Vec3 p) {
        Vector4f v = m.transform(new Vector4f((float) p.x, (float) p.y, (float) p.z, 1F));
        return v.w <= 0.05F ? null : new float[] {v.x / v.w, v.y / v.w};
    }

    /** La vue glisse vers la blessure. */
    private static void regarder(LocalPlayer moi, Vec3 oeil, Vec3 cible, float dt) {
        Vec3 d = cible.subtract(oeil);
        float k = 1 - (float) Math.exp(-7 * Math.min(0.1F, Math.max(0.001F, dt)));
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90F, pitch = (float) -(Mth.atan2(d.y, d.horizontalDistance()) * Mth.RAD_TO_DEG);
        float dy = Mth.wrapDegrees(yaw - moi.getYRot()) * k, dx = (Mth.clamp(pitch + PLUS_HAUT, -80, 85) - moi.getXRot()) * k;
        moi.setYRot(moi.getYRot() + dy);
        moi.setXRot(moi.getXRot() + dx);
        moi.yRotO += dy;
        moi.xRotO += dx;
    }

    /** Le viseur gênerait au milieu du jeu. */
    @SubscribeEvent
    public static void onViseur(RenderGuiLayerEvent.Pre event) {
        if (partie != null && event.getName().equals(VanillaGuiLayers.CROSSHAIR)) event.setCanceled(true);
    }

    // --- Dessin -----------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onEcran(RenderGuiEvent.Post event) {
        Partie g = partie;
        Minecraft mc = Minecraft.getInstance();
        if (g == null || rayon == 0 || mc.screen != null) return;
        GuiGraphics gr = event.getGuiGraphics();
        long now = Util.getMillis();
        float faute = 1 - Math.min(1, (now - g.fauteA) / 350F), ok = 1 - Math.min(1, (now - g.etapeA) / 300F);
        Ecran t = new Ecran(gr, g.objet, cx + faute * 4 * Mth.sin(now * 0.06F), cy, rayon);
        // Les mains du soignant passent devant la poitrine : on ne les assombrit presque pas.
        t.fond(g.p.acte() == Soins.DEFIBRILLER ? 0.3F : 1);
        if (g.resultat < 0) {
            g.jeu.dessiner(t);
            if (ok > 0) t.anneau(0, 0, 1.32F + 0.12F * (1 - ok), 0.05F, 0, 1, QteSoin.alpha(VERT, ok));
            if (faute > 0) t.anneau(0, 0, 1.34F, 0.09F, 0, 1, QteSoin.alpha(ROUGE, faute));
        } else {
            bilan(t, g.resultat == 1, Math.min(1, (now - g.finA) / 220F));
        }
        gr.flush();
        texte(gr, mc.font, g, now);
    }

    /** Coche verte ou croix rouge qui apparaît à la fin. */
    private static void bilan(Ecran t, boolean reussi, float k) {
        float s = 0.6F + 0.4F * k;
        t.disque(0, 0, 0.62F * s, QteSoin.alpha(reussi ? VERT : ROUGE, 0.9F * k));
        if (reussi) {
            t.ligne(-0.28F * s, 0.02F, -0.07F * s, 0.23F * s, 0.11F, 0xFFFFFFFF);
            t.ligne(-0.07F * s, 0.23F * s, 0.3F * s, -0.2F * s, 0.11F, 0xFFFFFFFF);
        } else {
            t.ligne(-0.21F * s, -0.21F * s, 0.21F * s, 0.21F * s, 0.11F, 0xFFFFFFFF);
            t.ligne(-0.21F * s, 0.21F * s, 0.21F * s, -0.21F * s, 0.11F, 0xFFFFFFFF);
        }
    }

    /** Sous le jeu : la consigne, les erreurs restantes et le temps. */
    private static void texte(GuiGraphics g, Font font, Partie p, long now) {
        boolean faute = p.resultat < 0 && now - p.fauteA < 1100;
        String dire = p.resultat == 1 ? "Bien joué !" : p.resultat == 0 ? p.reste() <= 0 ? "Trop long !" : "Soin raté" : faute ? p.jeu.raison() : p.jeu.consigne();
        Component texte = Ui.modernBold(dire);
        int w = Math.max(170, font.width(texte) + 24), h = 31, x = Math.round(cx - w / 2F), y = Math.round(cy + rayon * 1.4F) + 4;
        x = Mth.clamp(x, 4, g.guiWidth() - w - 4);
        // À la fin, le bilan prend la place du nom : le message du serveur s'affiche sous le jeu.
        Component nom = p.resultat >= 0 ? texte : Ui.modern(SoinsAnimations.nom(p.p.acte(), p.p.aspect()) + (p.essai ? " (essai)" : ""));
        Component stop = Ui.modern("clic droit : arrêter");
        int nw = font.width(nom) + 16 + (p.resultat < 0 ? font.width(stop) + 8 : 0), ny = Math.round(cy - rayon * 1.4F) - 18;
        Ui.smoothRound(g, Math.round(cx - nw / 2F), ny, nw, 14, 7, 0xC0141619);
        g.drawString(font, nom, Math.round(cx - nw / 2F) + 8, ny + 2, p.resultat == 0 ? 0xFFFF9DA0 : p.resultat == 1 ? 0xFF9FE3BF : 0xFFF2F3F5, false);
        if (p.resultat >= 0) return;
        g.drawString(font, stop, Math.round(cx - nw / 2F) + 16 + font.width(nom), ny + 2, 0xFF9DA1A8, false);
        Ui.smoothRound(g, x, y, w, h, 7, 0xD0141619);
        g.drawString(font, texte, x + (w - font.width(texte)) / 2, y + 4, faute ? 0xFFFF9DA0 : 0xFFF2F3F5, false);
        int gauche = x + 9;
        for (int i = 0; i < p.r.erreurs(); i++) {
            Ui.smoothRound(g, gauche, y + 19, 6, 6, 3, i < p.erreurs ? ROUGE : 0x38FFFFFF);
            gauche += 8;
        }
        Component s = Ui.modern(Mth.ceil(p.reste()) + " s");
        int sw = font.width(s), droite = x + w - 9 - 22;
        g.drawString(font, s, x + w - 9 - sw, y + 17, p.reste() < 8 ? 0xFFFF9DA0 : 0xFFB4B8BE, false);
        int bx = gauche + (p.r.erreurs() > 0 ? 3 : 0), bw = droite - bx;
        Ui.smoothRound(g, bx, y + 20, bw, 4, 2, 0x30FFFFFF);
        int plein = Math.round(bw * p.jeu.avance());
        if (plein >= 4) Ui.smoothRound(g, bx, y + 20, plein, 4, 2, VERT);
    }

    /** Formes aux bords adoucis, dessinées dans l'interface. */
    private static final class Ecran implements QteSoin.Toile {
        private final GuiGraphics g;
        private final ItemStack objet;
        private final float ox, oy, r, doux;
        private final Matrix4f m;

        Ecran(GuiGraphics g, ItemStack objet, float ox, float oy, float r) {
            this.g = g;
            this.objet = objet;
            this.ox = ox;
            this.oy = oy;
            this.r = r;
            doux = (float) (1 / Minecraft.getInstance().getWindow().getGuiScale());
            m = g.pose().last().pose();
        }

        private void quad(VertexConsumer b, float x1, float y1, int c1, float x2, float y2, int c2, float x3, float y3, int c3, float x4, float y4, int c4) {
            // Même sens que les rectangles de l'interface, sinon la forme est invisible.
            if ((x3 - x1) * (y4 - y2) - (y3 - y1) * (x4 - x2) > 0) {
                b.addVertex(m, x4, y4, 0).setColor(c4);
                b.addVertex(m, x3, y3, 0).setColor(c3);
                b.addVertex(m, x2, y2, 0).setColor(c2);
                b.addVertex(m, x1, y1, 0).setColor(c1);
            } else {
                b.addVertex(m, x1, y1, 0).setColor(c1);
                b.addVertex(m, x2, y2, 0).setColor(c2);
                b.addVertex(m, x3, y3, 0).setColor(c3);
                b.addVertex(m, x4, y4, 0).setColor(c4);
            }
        }

        private void bande(float x, float y, float r1, int c1, float r2, int c2, float debut, float fin) {
            VertexConsumer b = g.bufferSource().getBuffer(RenderType.gui());
            int n = Math.max(3, Mth.ceil(Math.abs(fin - debut) * Mth.clamp(r2 * 2.2F, 12, 72)));
            for (int i = 0; i < n; i++) {
                float a = (debut + (fin - debut) * i / n - 0.25F) * Mth.TWO_PI, e = (debut + (fin - debut) * (i + 1) / n - 0.25F) * Mth.TWO_PI;
                float ca = (float) Math.cos(a), sa = (float) Math.sin(a), ce = (float) Math.cos(e), se = (float) Math.sin(e);
                quad(b, x + ca * r1, y + sa * r1, c1, x + ca * r2, y + sa * r2, c2, x + ce * r2, y + se * r2, c2, x + ce * r1, y + se * r1, c1);
            }
        }

        /** Halo sombre derrière le jeu, pour bien voir les gestes. */
        void fond(float force) {
            int milieu = QteSoin.alpha(0x78101216, force), bord = QteSoin.alpha(0x68101216, force);
            bande(ox, oy, 0, milieu, r * 1.05F, bord, 0, 1);
            bande(ox, oy, r * 1.05F, bord, r * 1.55F, 0x00101216, 0, 1);
        }

        @Override
        public void disque(float x, float y, float rr, int argb) {
            float px = ox + x * r, py = oy + y * r, d = rr * r;
            bande(px, py, 0, argb, Math.max(0, d - doux / 2), argb, 0, 1);
            bande(px, py, Math.max(0, d - doux / 2), argb, d + doux / 2, argb & 0xFFFFFF, 0, 1);
        }

        @Override
        public void anneau(float x, float y, float rr, float epais, float debut, float fin, int argb) {
            if (fin <= debut) return;
            fin = Math.min(fin, debut + 1);
            float px = ox + x * r, py = oy + y * r, a = (rr - epais / 2) * r, b = (rr + epais / 2) * r;
            bande(px, py, a - doux / 2, argb & 0xFFFFFF, a + doux / 2, argb, debut, fin);
            bande(px, py, a + doux / 2, argb, b - doux / 2, argb, debut, fin);
            bande(px, py, b - doux / 2, argb, b + doux / 2, argb & 0xFFFFFF, debut, fin);
        }

        @Override
        public void ligne(float x1, float y1, float x2, float y2, float epais, int argb) {
            float ax = ox + x1 * r, ay = oy + y1 * r, bx = ox + x2 * r, by = oy + y2 * r, dx = bx - ax, dy = by - ay, l = Mth.sqrt(dx * dx + dy * dy);
            if (l < 0.01F) return;
            float nx = -dy / l, ny = dx / l, e = Math.max(doux, epais * r) / 2, i = Math.max(0, e - doux / 2), o = e + doux / 2;
            int vide = argb & 0xFFFFFF;
            VertexConsumer b = g.bufferSource().getBuffer(RenderType.gui());
            quad(b, ax + nx * i, ay + ny * i, argb, bx + nx * i, by + ny * i, argb, bx - nx * i, by - ny * i, argb, ax - nx * i, ay - ny * i, argb);
            quad(b, ax + nx * o, ay + ny * o, vide, bx + nx * o, by + ny * o, vide, bx + nx * i, by + ny * i, argb, ax + nx * i, ay + ny * i, argb);
            quad(b, ax - nx * o, ay - ny * o, vide, bx - nx * o, by - ny * o, vide, bx - nx * i, by - ny * i, argb, ax - nx * i, ay - ny * i, argb);
        }

        @Override
        public void outil(float x, float y, float angle) {
            if (objet.isEmpty()) return;
            g.flush();
            float s = Math.max(1.2F, r / 28);
            g.pose().pushPose();
            g.pose().translate(ox + x * r, oy + y * r, 0);
            g.pose().scale(s, s, 1);
            g.pose().mulPose(Axis.ZP.rotationDegrees(angle));
            g.renderItem(objet, angle == 0 ? 0 : -8, angle == 0 ? -16 : -8);
            g.pose().popPose();
        }
    }
}
