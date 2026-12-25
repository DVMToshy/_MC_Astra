package fr.pandoramc.labo.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.agriculture.Ensachage;
import fr.pandoramc.agriculture.Plante;
import fr.pandoramc.labo.Effet;
import fr.pandoramc.labo.Labo;
import fr.pandoramc.labo.LaboBlockEntity;
import fr.pandoramc.labo.LaboReglages.Objet;
import fr.pandoramc.labo.LaboReglages.Cle;
import fr.pandoramc.labo.Machine;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Mini-jeux du labo, vus de près avec les vrais modèles : tourner la manivelle du broyeur, arrêter la cuve sur la bonne couleur,
 * tirer le levier de la presse, tenir l'aiguille de l'alambic avec la vanne, remplir et fermer un sachet.
 */
public class LaboScreen extends Screen {
    private static final int BLANC = 0xFFE6E8EB, VERT = 0xFF9BE59B, ORANGE = 0xFFFFB86B, ROUGE = 0xFFFF8A80;

    /** Vue de chaque machine : point regardé (pixels), rotation, inclinaison, taille à l'écran (part de la hauteur pour un bloc). */
    private record Camera(float x, float y, float z, float yaw, float tilt, float taille) {}

    private static Camera camera(Machine m) {
        return switch (m) {
            case BROYEUR -> new Camera(9.5F, 7.4F, 8, 232, 20, 0.62F);
            case CUVE -> new Camera(8, 9, 7, 180, 62, 0.62F);
            case PRESSE -> new Camera(8, 9, 5, 212, 26, 0.52F);
            default -> new Camera(8.4F, 11.2F, 8, 180, 12, 0.50F);
        };
    }

    private final net.minecraft.core.BlockPos pos;
    private final Machine machine;
    private final Camera cam;
    private final float cible;
    private final String signe;
    private final List<String> connus;
    private final Random random = new Random();
    private final List<float[]> grains = new ArrayList<>();

    private long last = System.nanoTime();
    private double mx, my;
    private float temps, pause, fin = -1, envoi;
    private boolean tient, envoye, lance;
    private int note, detail;
    private String motif = "etoile", aide = "", bilan = "";
    private int couleurAide = BLANC;

    // broyeur
    private double dernier = Double.NaN;
    private float vitesse, tours, bon, total, lent, exces, arriere, force, dur;
    private int coince, forces, perdus;
    private boolean bloque;
    private final List<Float> durs = new ArrayList<>();
    // presse
    private int phase, coups, mous, forts;
    private final float[] remplis = new float[4];
    private float levier, retombe;
    private boolean rattrapage;
    // alambic
    private float chaleur = 0.35F, vanne = 0.4F, alerte = -1, ouverte;
    private boolean sauve;
    // sachet
    private int dedans, touches;
    /** Graines à mettre en sachet (agriculture) ; null : des chapeaux séchés. */
    @Nullable
    private final Plante graines;
    /** Poignées à mettre dans le sachet, et largeur de son ouverture. */
    private final int par;
    private final float large;
    private float chute = -1, chuteX, zip, zipFaute;
    private boolean zippe;

    public static void open(Labo.Ouvre o) {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new LaboScreen(o, null));
    }

    /** Des graines à mettre en sachet, sur la table de semis. */
    public static void graines(net.minecraft.core.BlockPos pos, Plante plante) {
        Minecraft.getInstance().setScreen(new LaboScreen(new Labo.Ouvre(pos, Machine.TABLE.ordinal(), -1, "", List.of()), plante));
    }

    private LaboScreen(Labo.Ouvre o, @Nullable Plante graines) {
        super(Component.literal(graines == null ? Machine.values()[o.machine()].nom : "Graines : " + graines.nom.toLowerCase(java.util.Locale.ROOT)));
        this.graines = graines;
        this.par = graines == null ? Cle.SACHET_CHAPEAUX.val() : 3;
        this.large = graines == null ? Cle.SACHET_LARGE.pct() : 1;
        this.pos = o.pos();
        this.machine = Machine.values()[o.machine()];
        this.cam = camera(machine);
        this.cible = o.cible();
        this.signe = o.signe();
        this.connus = o.connus();
        LaboBlockEntity be = be();
        if (be != null) {
            tours = machine == Machine.BROYEUR ? be.tours() * Cle.TOURS.val() : 0;
            LaboBlockEntity.Geste g = be.geste;
            g.joueur = Minecraft.getInstance().player == null ? 0 : Minecraft.getInstance().player.getId();
            g.etape = Labo.PREPARE;
            g.avance = g.force = 0;
        }
        for (float t = 1.6F + random.nextFloat() * 2; t < Cle.TOURS.val() - 0.8F; t += 2.2F + random.nextFloat() * 3) durs.add(t);
        durs.removeIf(t -> t < tours);
    }

    private LaboBlockEntity be() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockEntity(pos) instanceof LaboBlockEntity b ? b : null;
    }

    /** Ce geste est-il celui qu'on est en train de faire ? */
    boolean montre(LaboBlockEntity.Geste g) {
        LaboBlockEntity be = be();
        return be != null && be.geste == g;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- souris ----

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        tient = true;
        dernier = Double.NaN;
        if (fin >= 0 || pause > 0) return true;
        switch (machine) {
            case CUVE -> {
                if (!lance) lancer(SoundEvents.PISTON_EXTEND);
                else if (temps > 0.4F) arreterCuve();
            }
            case ALAMBIC -> {
                if (!lance) lancer(SoundEvents.FLINTANDSTEEL_USE);
            }
            case PRESSE -> {
                if (phase != 0) return true;
                int n = signe.isEmpty() ? 2 : 3;
                for (int i = 0; i < n; i++) {
                    int bx = width / 2 - n * 40 + i * 80, by = height - 66;
                    if (x < bx + 4 || x >= bx + 76 || y < by || y >= by + 44) continue;
                    motif = i == 0 ? "etoile" : i == 1 ? "oeil" : "signe";
                    LaboBlockEntity be = be();
                    if (be != null) be.geste.motif = motif;
                    phase = 1;
                    son(SoundEvents.UI_BUTTON_CLICK.value(), 1, 0.4F);
                }
            }
            case TABLE -> {
                if (dedans < par && chute < 0) {
                    chute = 0;
                    chuteX = (float) x;
                } else if (dedans >= par && !zippe && Math.abs(x - zipX(0)) < 22 && Math.abs(y - zipY()) < 18) {
                    zippe = true;
                    zip = 0;
                }
            }
            default -> { }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        tient = false;
        if (fin >= 0) return true;
        if (machine == Machine.PRESSE && phase == 2 && levier > 0.12F) coup();
        if (machine == Machine.TABLE && zippe) lacherZip();
        return true;
    }

    private void lancer(SoundEvent s) {
        lance = true;
        temps = 0;
        son(s, 1, 0.7F);
        envoi = 1;
    }

    // ---- boucle ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Minecraft mc = Minecraft.getInstance();
        mx = mc.mouseHandler.xpos() * width / Math.max(1, mc.getWindow().getScreenWidth());
        my = mc.mouseHandler.ypos() * height / Math.max(1, mc.getWindow().getScreenHeight());
        long now = System.nanoTime();
        float dt = Math.min(0.1F, (now - last) / 1e9F);
        last = now;
        LaboBlockEntity be = be();
        LocalPlayer p = mc.player;
        if (p == null || be == null && machine != Machine.TABLE || p.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 33) {
            onClose();
            return;
        }
        // Frappé : le geste attend.
        if (p.hurtTime > 0) pause = 1.2F;
        pause = Math.max(0, pause - dt);
        if (fin >= 0) {
            fin += dt;
            if (fin > (machine == Machine.PRESSE ? 1.7F : 1.1F)) {
                conclure();
                return;
            }
        } else if (pause > 0) {
            dire("Tu es touché ! Le geste est en pause.", ROUGE);
            dernier = Double.NaN;
        } else {
            temps += dt;
            switch (machine) {
                case BROYEUR -> tickBroyeur(dt);
                case CUVE -> tickCuve();
                case PRESSE -> tickPresse(dt);
                case ALAMBIC -> tickAlambic(dt);
                default -> tickSachet(dt);
            }
        }
        if (be != null) {
            montrer(be.geste, dt);
            envoi += dt;
            if (envoi > 0.12F && !envoye) {
                envoi = 0;
                PacketDistributor.sendToServer(new Labo.Pas(pos, lance || machine == Machine.BROYEUR || machine == Machine.PRESSE && phase == 2 ? Labo.MARCHE : Labo.PREPARE,
                        be.geste.angle, be.geste.avance, be.geste.force));
            }
            dessinerMachine(g, be, partialTick);
        } else {
            dessinerSachet(g);
        }
        dessinerGrains(g, dt);
        g.pose().pushPose();
        g.pose().translate(0, 0, 950);
        cadre(g);
        switch (machine) {
            case BROYEUR -> jaugeVitesse(g);
            case CUVE -> hudCuve(g);
            case PRESSE -> hudPresse(g);
            case ALAMBIC -> hudAlambic(g);
            default -> { }
        }
        g.pose().popPose();
    }

    /** Met à jour ce que la machine montre. */
    private void montrer(LaboBlockEntity.Geste g, float dt) {
        g.etape = fin >= 0 ? Labo.FINI : lance || machine == Machine.BROYEUR || machine == Machine.PRESSE && phase == 2 ? Labo.MARCHE : Labo.PREPARE;
        switch (machine) {
            case BROYEUR -> {
                g.avance = Mth.clamp(tours / Cle.TOURS.val(), 0, 1);
                g.force = Mth.clamp(vitesse / 12, 0, 1);
            }
            case CUVE -> {
                g.avance = fin >= 0 ? detail / 1000F : lance ? couleur() : 0;
                float v = fin >= 0 ? 540 * Math.max(0, 1 - fin * 1.4F) : lance ? 420 + 900 * couleur() : 26;
                g.angle += v * dt;
                g.force = lance ? 1 : 0;
            }
            case PRESSE -> {
                g.force = levier;
                g.avance = phase < 2 ? (remplis[0] + remplis[1] + remplis[2] + remplis[3]) / 4 : Math.min(1, coups / 3F);
            }
            case ALAMBIC -> {
                g.angle = vanne * 300;
                g.force = fin >= 0 ? g.force * 0.97F : chaleur;
                g.avance = lance ? Math.min(1, temps / Cle.ALAMBIC_DUREE.val()) : 0;
            }
            default -> { }
        }
        g.butAngle = g.angle;
        g.butAvance = g.avance;
        g.butForce = g.force;
    }

    // ---- vue 3D ----

    private float echelle() {
        return Math.min(height, width * 0.7F) * cam.taille;
    }

    private void vue(GuiGraphics g, float dx, float dy) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(width / 2F + dx, height / 2F + 6 + dy, 400);
        float s = echelle();
        ps.scale(s, -s, s);
        ps.mulPose(Axis.XP.rotationDegrees(cam.tilt));
        ps.mulPose(Axis.YP.rotationDegrees(cam.yaw));
        ps.translate(-cam.x / 16, -cam.y / 16, -cam.z / 16);
    }

    /** Point du modèle (pixels) → point de l'écran. */
    private float[] ecran(float x, float y, float z) {
        Vector3f v = new Vector3f((x - cam.x) / 16, (y - cam.y) / 16, (z - cam.z) / 16);
        new Quaternionf().rotateX(cam.tilt * Mth.DEG_TO_RAD).rotateY(cam.yaw * Mth.DEG_TO_RAD).transform(v);
        return new float[] {width / 2F + v.x * echelle(), height / 2F + 6 - v.y * echelle()};
    }

    private void dessinerMachine(GuiGraphics g, LaboBlockEntity be, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        float choc = machine == Machine.ALAMBIC && lance && fin < 0 ? Math.max(0, chaleur - 0.75F) * 9 + (alerte >= 0 ? 2 : 0)
                : machine == Machine.CUVE && lance && fin < 0 ? 0.9F : machine == Machine.PRESSE ? retombe * 5 : 0;
        float dx = Mth.sin(temps * 71) * choc, dy = Mth.cos(temps * 83) * choc * 0.7F;
        // Ombre au sol, puis lueur du mélange
        float s = echelle();
        float[] sol = ecran(8, 0, 8);
        for (int k = 0; k < 4; k++) {
            int w = (int) (s * (machine == Machine.ALAMBIC ? 2F : 1.35F) * (1 + k * 0.07F)), h = (int) Math.max(10, w * Mth.sin(cam.tilt * Mth.DEG_TO_RAD));
            Ui.smoothRound(g, (int) sol[0] - w / 2, (int) sol[1] - h / 2, w, h, h / 2, Ui.alpha(0, 0.16F));
        }
        Lighting.setupFor3DItems();
        vue(g, dx, dy);
        mc.getBlockRenderer().renderSingleBlock(be.getBlockState().getBlock().defaultBlockState(), g.pose(), g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        LaboRenderer.dessiner(be, partialTick, g.pose(), g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        if (fin < 0) mains(g, be);
        g.flush();
        g.pose().popPose();
        Lighting.setupFor3DItems();
        g.flush();
        RenderSystem.clear(256, Minecraft.ON_OSX);
    }

    /** La main du joueur sur la manivelle, le levier ou la vanne. */
    private void mains(GuiGraphics g, LaboBlockEntity be) {
        switch (machine) {
            case BROYEUR -> {
                float a = be.geste.angle * Mth.DEG_TO_RAD;
                bras(g, 17.4F, 7.2F + 5.5F * Mth.cos(a), 8 + 5.5F * Mth.sin(a), 0.75F, -0.75F);
            }
            case PRESSE -> {
                if (phase < 2) return;
                float a = -52 * levier * Mth.DEG_TO_RAD, z = -7 - 8.6F, y = 0;
                bras(g, 12.25F, 19.4F + y * Mth.cos(a) - z * Mth.sin(a), 8.6F + y * Mth.sin(a) + z * Mth.cos(a), 0.55F, -0.8F);
            }
            case ALAMBIC -> {
                float a = (be.geste.angle + 200) * Mth.DEG_TO_RAD;
                bras(g, 2.2F + 1.7F * Mth.cos(a), 7.4F + 1.7F * Mth.sin(a), 0.4F, 0.35F, -0.95F);
            }
            default -> { }
        }
    }

    /** Bras du joueur : la main en (x, y, z), le coude vers le joueur, à droite ({@code cote}) et en bas ({@code bas}) de l'écran. */
    private void bras(GuiGraphics g, float x, float y, float z, float cote, float bas) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(p) instanceof PlayerRenderer r)) return;
        Vector3f versCoude = new Vector3f(cote, bas, 0.9F).normalize();
        new Quaternionf().rotateX(cam.tilt * Mth.DEG_TO_RAD).rotateY(cam.yaw * Mth.DEG_TO_RAD).conjugate().transform(versCoude);
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(x / 16, y / 16, z / 16);
        ps.mulPose(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), versCoude.negate()));
        ps.scale(0.8F, 0.8F, 0.8F);
        // dans le modèle, le bout de la main est à 12 pixels de l'épaule, à 6 pixels du milieu du corps
        ps.translate(6 / 16F, -10.5F / 16F, 0);
        r.renderRightHand(ps, g.bufferSource(), LightTexture.FULL_BRIGHT, p);
        ps.popPose();
    }

    // ---- broyeur : tourner la manivelle ----

    private float visee() {
        return (6.2F + 1.2F * Mth.sin(temps * 0.6F)) * Cle.BROYEUR_VITESSE.pct();
    }

    private float bande() {
        return 2.3F * Cle.BROYEUR_VITESSE.pct() * Cle.BROYEUR_ZONE.pct();
    }

    private void tickBroyeur(float dt) {
        LaboBlockEntity be = be();
        if (be == null) return;
        float[] c = ecran(15.4F, 7.2F, 8);
        double ex = mx - c[0], ey = my - c[1];
        float d = 0;
        if (tient && ex * ex + ey * ey > 100) {
            double a = Math.atan2(ey, ex);
            if (!Double.isNaN(dernier)) {
                d = (float) Mth.wrapDegrees(Math.toDegrees(a - dernier));
                if (dur > 0) d *= 0.62F;   // un morceau dur freine la manivelle
            }
            dernier = a;
        } else {
            dernier = Double.NaN;
        }
        boolean commence = tours > 0.05F;
        float inst = Math.abs(d) * Mth.DEG_TO_RAD / Math.max(dt, 1e-3F);
        vitesse += (inst - vitesse) * (1 - (float) Math.exp(-dt / 0.22F));
        dur = Math.max(0, dur - dt);
        if (bloque) {
            // Coincé : un tour en arrière le libère ; forcer trois fois abîme un chapeau.
            float jeu = Mth.clamp(d, -40, 0);
            be.geste.angle -= jeu;
            arriere += -jeu / 360;
            if (d > 0) force += d / 360;
            dire("Coincé ! Tourne dans l'autre sens.", ROUGE);
            if (arriere >= 1) debloquer("Libéré, reprends !");
            else if (force > 0.35F) {
                force = 0;
                forces++;
                son(SoundEvents.ANVIL_LAND, 1.6F, 0.35F);
                grains(ecran(8, 12, 8), 6, 0xFF8E6BFF);
                if (forces >= 3) {
                    forces = 0;
                    perdus = Math.min(1, perdus + 1);
                    debloquer("Une part est écrasée, perdue !");
                }
            }
            return;
        }
        be.geste.angle -= d;
        float avant = tours;
        tours += Math.abs(d) / 360;
        if (Math.floor(tours * 4) != Math.floor(avant * 4)) son(SoundEvents.GRINDSTONE_USE, 0.7F + vitesse * 0.07F, 0.18F);
        while (!durs.isEmpty() && tours > durs.getFirst()) {
            durs.removeFirst();
            dur = 1.1F;
            son(SoundEvents.STONE_BREAK, 1.4F, 0.6F);
        }
        float v = visee(), b = bande();
        if (!commence) {
            dire("Garde le clic enfoncé et tourne la manivelle avec la souris", BLANC);
            return;
        }
        total += dt;
        if (vitesse > v + b) {
            exces += dt;
            lent = 0;
            dire("Trop vite, ça chauffe !", ROUGE);
            if (random.nextFloat() < dt * 12) grains(ecran(13.4F, 7.2F, 8), 1, 0xFFFFC46B);
            if (exces > 2.6F) {
                finir(1, "Trop vite : le broyeur a surchauffé.");
                return;
            }
        } else if (vitesse < v - b) {
            lent += dt;
            dire(dur > 0 ? "Un morceau dur : pousse plus fort !" : "Plus vite, ça va se coincer !", ORANGE);
            if (lent > 1.7F) {
                lent = 0;
                coince++;
                bloque = true;
                arriere = force = 0;
                vitesse = 0;
                son(SoundEvents.CHAIN_BREAK, 0.7F, 0.8F);
            }
        } else {
            bon += dt;
            lent = Math.max(0, lent - dt * 2);
            dire(dur > 0 ? "Un morceau dur, tiens bon !" : "Parfait, garde ce rythme", VERT);
        }
        if (random.nextFloat() < dt * vitesse) grains(ecran(8, 5, 4), 1, 0xFFA48BFF);
        if (tours >= Cle.TOURS.val()) {
            boolean parfait = bon / Math.max(0.1F, total) >= 0.7F && coince == 0 && perdus == 0;
            finir(parfait ? 3 : 2, parfait ? "Poudre fine, parfaite !" : "Poudre un peu grossière.");
        }
    }

    private void debloquer(String texte) {
        bloque = false;
        lent = -1;
        dire(texte, VERT);
        son(SoundEvents.CHAIN_PLACE, 1.2F, 0.7F);
    }

    // ---- cuve : arrêter sur la bonne couleur ----

    /** Où en est le passage des couleurs : de plus en plus vite. */
    private float couleur() {
        return Math.min(1, (float) Math.pow(temps / Cle.CUVE_DUREE.val(), 1.45));
    }

    private void tickCuve() {
        if (!lance) {
            dire(cible >= 0 ? "Clique pour lancer, puis arrête sur la couleur notée" : "Clique pour lancer, puis devine la bonne couleur", BLANC);
            return;
        }
        dire("Clique pour arrêter la cuve !", VERT);
        if (random.nextFloat() < 0.25F) {
            float a = random.nextFloat() * Mth.TWO_PI, r = 5 * random.nextFloat();
            grains(ecran(8 + Mth.cos(a) * r, 11, 8 + Mth.sin(a) * r), 1, 0xFF000000 | Effet.tourbillon(couleur()));
        }
        if (random.nextFloat() < 0.05F) son(SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, 0.7F + couleur(), 0.5F);
        if (couleur() >= 1) arreterCuve();
    }

    private void arreterCuve() {
        detail = Math.round(couleur() * 1000);
        son(SoundEvents.PISTON_CONTRACT, 1, 0.8F);
        finir(1, "Cuve arrêtée. Voyons ce que ça donne…");
    }

    // ---- presse : motif, poudre, levier ----

    private void tickPresse(float dt) {
        retombe = Math.max(0, retombe - dt * 5);
        if (phase == 0) {
            dire("Choisis le motif gravé sur tes pastilles", BLANC);
        } else if (phase == 1) {
            dire("Garde le clic et étale la poudre dans les quatre empreintes", BLANC);
            boolean plein = true;
            for (int i = 0; i < 4; i++) {
                float[] c = ecran(LaboRenderer.MOULES[i][0], 4.4F, LaboRenderer.MOULES[i][1]);
                double dx = mx - c[0], dy = my - c[1];
                if (tient && dx * dx + dy * dy < echelle() * echelle() * 0.02F && remplis[i] < 1) {
                    remplis[i] = Math.min(1, remplis[i] + dt * 1.7F);
                    if (random.nextFloat() < dt * 14) {
                        grains(c, 1, 0xFF000000 | teinte());
                        son(SoundEvents.SAND_HIT, 1.6F, 0.3F);
                    }
                }
                plein &= remplis[i] >= 1;
            }
            if (plein) {
                phase = 2;
                son(SoundEvents.NOTE_BLOCK_HAT.value(), 1.4F, 0.6F);
            }
        } else {
            float v = 0.95F * Cle.PRESSE_VITESSE.pct() * (1 + 0.18F * coups);
            if (tient) {
                if (levier == 0) son(SoundEvents.IRON_TRAPDOOR_OPEN, 0.7F, 0.4F);
                levier = Math.min(1, levier + dt * v);
                dire("Relâche dans la zone verte !", VERT);
                if (levier >= 1) coup();
            } else {
                levier = Math.max(0, levier - dt * 3.5F);
                dire(rattrapage ? "Trop friable : une dernière presse pour les sauver" : "Garde le clic pour tirer le levier (" + coups + "/3)", rattrapage ? ORANGE : BLANC);
            }
        }
    }

    private float zoneBas() {
        return 0.73F - demiZone() + (coups % 3 - 1) * 0.07F;
    }

    private float demiZone() {
        return 0.09F * Cle.PRESSE_ZONE.pct();
    }

    private void coup() {
        float bas = zoneBas(), haut = bas + demiZone() * 2;
        boolean ok = levier >= bas && levier <= haut, fort = levier > haut;
        coups++;
        tient = false;
        retombe = levier;
        son(SoundEvents.ANVIL_PLACE, fort ? 0.6F : 0.9F, fort ? 0.7F : 0.4F);
        for (float[] m : LaboRenderer.MOULES) grains(ecran(m[0], 5, m[1]), 3, 0xFF000000 | teinte());
        if (rattrapage) {
            finirPresse(1, ok ? 3 : 2, ok ? "Sauvées de justesse." : "Friables, mais il en reste.");
            return;
        }
        if (!ok) {
            if (fort) forts++;
            else mous++;
        }
        if (coups < 3) return;
        int rates = forts + mous;
        if (rates == 0) finirPresse(3, 4, "Quatre pastilles nettes, parfait !");
        else if (rates == 1) finirPresse(2, 3, "Une pastille s'est cassée.");
        else if (forts >= mous) finirPresse(1, 1, "Trop fort : presque tout est en miettes.");
        else rattrapage = true;
    }

    private void finirPresse(int n, int pastilles, String texte) {
        detail = pastilles;
        finir(n, texte);
        LaboBlockEntity be = be();
        if (be != null) be.geste.recu = net.minecraft.Util.getMillis();
        levier = 0;
    }

    private int teinte() {
        LaboBlockEntity be = be();
        return Effet.couleur(be == null ? List.of() : be.effets());
    }

    // ---- alambic : l'aiguille dans le vert ----

    private float avancee() {
        return Mth.clamp(temps / Cle.ALAMBIC_DUREE.val(), 0, 1);
    }

    private float milieu() {
        return 0.5F + 0.15F * Mth.sin(temps * 0.42F) + 0.06F * Mth.sin(temps * 1.1F + 1);
    }

    private float demiVert() {
        return Mth.lerp(avancee(), 0.17F, 0.09F) * Cle.ALAMBIC_ZONE.pct();
    }

    private void tickAlambic(float dt) {
        float but = (float) Mth.clamp((mx - (width / 2F - 110)) / 220, 0, 1);
        if (tient || lance) vanne += (but - vanne) * (1 - (float) Math.exp(-dt / 0.12F));
        if (!lance) {
            dire("Clique pour allumer. La souris ouvre et ferme la vanne.", BLANC);
            return;
        }
        if (alerte >= 0) {
            alerte -= dt;
            chaleur = 1;
            dire("ÇA VA ÉCLATER ! Ouvre la vanne à fond, à droite !", ROUGE);
            if (random.nextFloat() < dt * 8) son(SoundEvents.FIRE_EXTINGUISH, 1.8F, 0.5F);
            grains(ecran(2.2F, 19, 8), 1, 0xFFE8EEF0);
            ouverte = vanne > 0.93F ? ouverte + dt : 0;
            if (ouverte > 0.45F) {
                alerte = -1;
                chaleur = 0.72F;
                sauve = true;
                son(SoundEvents.LAVA_EXTINGUISH, 1.2F, 0.8F);
            } else if (alerte < 0) {
                finir(0, "L'alambic éclate !");
            }
            return;
        }
        // Vanne fermée : ça chauffe ; ouverte : ça refroidit.
        float derive = 0.30F - vanne * 0.58F + 0.05F * Mth.sin(temps * 1.7F);
        chaleur = Mth.clamp(chaleur + derive * dt, 0, 1);
        total += dt;
        float ecart = chaleur - milieu(), h = demiVert();
        if (Math.abs(ecart) <= h) {
            bon += dt;
            dire("Parfait, ça coule goutte à goutte", VERT);
        } else if (ecart > 0) {
            dire("Trop chaud : ouvre la vanne", chaleur > 0.85F ? ROUGE : ORANGE);
            if (random.nextFloat() < dt * 3) son(SoundEvents.FIRE_EXTINGUISH, 1.7F, 0.15F + chaleur * 0.25F);
        } else {
            dire("Trop froid : ferme la vanne", ORANGE);
        }
        if (random.nextFloat() < dt * 6) son(SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, 0.6F + chaleur, 0.3F);
        if (random.nextFloat() < dt * 5) grains(ecran(2.2F, 18.8F, 8.2F), 1, 0xFFDDE6EA);
        if (chaleur >= 1) {
            alerte = Cle.SECOURS.val();
            ouverte = 0;
            son(SoundEvents.NOTE_BLOCK_BELL.value(), 2, 1);
        }
        if (temps >= Cle.ALAMBIC_DUREE.val()) {
            float part = bon / Math.max(0.1F, total);
            if (sauve) finir(1, "Sauvé de justesse : une fiole trouble.");
            else if (part >= 0.72F) finir(3, "Distillation parfaite !");
            else if (part >= 0.45F) finir(2, "Une partie s'est perdue en route.");
            else finir(1, "Trop irrégulier : une fiole trouble.");
        }
    }

    // ---- sachet : trois chapeaux, puis la fermeture ----

    private float tailleSachet() {
        return Math.min(height, width) * 0.60F;
    }

    private float sachetX() {
        return width / 2F + (dedans < par && fin < 0 ? Mth.sin(temps * 0.9F) * 34 : 0);
    }

    private float zipX(float t) {
        return width / 2F + (t - 0.5F) * tailleSachet() * 0.62F;
    }

    private float zipY() {
        return height / 2F + 40 - tailleSachet() * 0.333F;
    }

    private void tickSachet(float dt) {
        float s = tailleSachet(), haut = zipY() - s * 0.13F;
        if (dedans < par) {
            dire((graines == null ? "Clique pour le lâcher" : "Clique pour lâcher les graines") + " dans le sachet, sans toucher les bords (" + dedans + "/" + par + ")", BLANC);
            if (chute < 0) return;
            float avant = chute;
            chute += dt * 2.4F;
            float ouverture = s * 0.27F * large, ecart = Math.abs(chuteX - sachetX());
            if (avant < 0.35F && chute >= 0.35F) {
                if (ecart > ouverture * 1.25F) {   // à côté : il retombe sur la table
                    son(SoundEvents.WOOL_FALL, 1, 0.7F);
                    dire("À côté !", ORANGE);
                    chute = -1;
                    return;
                }
                if (ecart > ouverture * 0.55F) {
                    touches++;
                    son(SoundEvents.WOOL_HIT, 1.7F, 0.8F);
                    grains(new float[] {chuteX, haut}, 5, 0xFFDCE8F0);
                    if (touches >= 3) {
                        finir(0, "Le sachet s'est déchiré !");
                        return;
                    }
                }
            }
            if (chute >= 1) {
                dedans++;
                chute = -1;
                son(SoundEvents.WOOL_PLACE, 1.3F, 0.7F);
            }
            return;
        }
        if (!zippe) {
            dire("Attrape le curseur à gauche et suis la fermeture jusqu'au bout", BLANC);
            return;
        }
        float t = (float) Mth.clamp((mx - zipX(0)) / (zipX(1) - zipX(0)), 0, 1);
        boolean droit = Math.abs(my - zipY()) < 12;
        if (droit && t > zip) {
            if (t - zip > dt * 1.5F) zipFaute += dt * 2;   // trop vite : des dents sautent
            if (Math.floor(t * 14) != Math.floor(zip * 14)) son(SoundEvents.TRIPWIRE_CLICK_ON, 1.6F + t * 0.4F, 0.35F);
            zip = t;
        }
        if (!droit) zipFaute += dt;
        dire(droit ? "Doucement, jusqu'au bout" : "Reste sur la fermeture !", droit ? VERT : ORANGE);
        if (zip >= 0.985F) {
            son(SoundEvents.UI_STONECUTTER_TAKE_RESULT, 1.8F, 0.7F);
            if (zipFaute > 0.35F) finir(1, graines == null ? "Fermé de travers : il va falloir le refermer." : "Fermé de travers : des graines sont perdues.");
            else finir(touches == 0 ? 3 : 2, touches == 0 ? "Sachet parfait !" : "Sachet fermé.");
        }
    }

    private void lacherZip() {
        zippe = false;
        if (zip > 0.55F && zip < 0.985F) finir(1, "Pas fermé jusqu'au bout.");
        else zip = 0;
    }

    private void objet(GuiGraphics g, ItemStack s, float x, float y, float z, float taille, float tilt, float yaw) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(x, y, z);
        ps.scale(taille, -taille, taille);
        ps.mulPose(Axis.XP.rotationDegrees(tilt));
        ps.mulPose(Axis.YP.rotationDegrees(yaw));
        Minecraft mc = Minecraft.getInstance();
        mc.getItemRenderer().renderStatic(s, ItemDisplayContext.NONE, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ps, g.bufferSource(), mc.level, 0);
        ps.popPose();
    }

    private ItemStack sachet(boolean plein) {
        if (graines != null) return new ItemStack(Labo.item(plein ? graines.semence() : Labo.SACHET));
        return (plein ? Objet.SACHET_SORTIE : Objet.SACHET_VIDE).pile();
    }

    /** Ce qu'on lâche dans le sachet : un chapeau séché, ou une pincée de graines. */
    private void contenu(GuiGraphics g, float x, float y, float z, float taille, float tilt, float yaw) {
        if (graines == null) {
            objet(g, Objet.SACHET_ENTREE.pile(), x, y, z, taille, tilt, yaw);
            return;
        }
        BlockState couleur = (switch (graines) {
            case COURGETTE -> Blocks.WHITE_TERRACOTTA;
            case POMME_DE_TERRE -> Blocks.PACKED_MUD;
            case HARICOT -> Blocks.RED_TERRACOTTA;
            case PETIT_POIS -> Blocks.LIME_TERRACOTTA;
            case LENTILLE -> Blocks.ORANGE_TERRACOTTA;
            case CAROTTE -> Blocks.BROWN_TERRACOTTA;
            case OIGNON -> Blocks.BLACK_TERRACOTTA;
            case LAITUE -> Blocks.LIGHT_GRAY_TERRACOTTA;
            case MAIS -> Blocks.YELLOW_TERRACOTTA;
            default -> Blocks.SMOOTH_SANDSTONE;
        }).defaultBlockState();
        boolean rond = graines == Plante.PETIT_POIS || graines == Plante.HARICOT || graines == Plante.MAIS;
        PoseStack ps = g.pose();
        for (int i = 0; i < 9; i++) {
            float a = i * 2.4F + yaw * Mth.DEG_TO_RAD, r = taille * 0.13F * Mth.sqrt(i), k = taille * 0.17F;
            ps.pushPose();
            ps.translate(x + Mth.cos(a) * r, y + Mth.sin(a) * r * 0.6F, z + i);
            ps.scale(k, -k, k);
            ps.mulPose(Axis.ZP.rotationDegrees(i * 47 + yaw));
            ps.mulPose(Axis.XP.rotationDegrees(tilt + i * 13));
            ps.scale(1, 0.72F, rond ? 0.72F : 0.35F);
            ps.translate(-0.5F, -0.5F, -0.5F);
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(couleur, ps, g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            ps.popPose();
        }
    }

    private void dessinerSachet(GuiGraphics g) {
        float s = tailleSachet(), x = sachetX(), y = height / 2F + 40;
        Ui.smoothRound(g, (int) (width / 2F - s * 0.75F), (int) (y + s * 0.36F), (int) (s * 1.5F), 16, 8, 0x50000000);
        Lighting.setupFor3DItems();
        boolean plein = fin >= 0 && note > 0;
        float gonfle = 1 + 0.02F * dedans;
        // Les chapeaux dedans, derrière le film
        if (!plein) for (int i = 0; i < dedans; i++) contenu(g, x + (i - 1) * s * 0.13F, y + s * (0.2F - (i == 1 ? 0.1F : 0)), 300, s * 0.30F, 25, i * 70);
        if (chute >= 0) {
            float t = chute, but = y + s * 0.12F, de = zipY() - s * 0.30F;
            contenu(g, Mth.lerp(Math.max(0, t - 0.35F) / 0.65F, chuteX, x), Mth.lerp(t * t, de, but), t < 0.4F ? 520 : 300, s * 0.32F, 20 + t * 40, t * 200);
        } else if (dedans < par && fin < 0) {
            contenu(g, (float) mx, zipY() - s * 0.30F, 520, s * 0.32F, 20, 30);
        }
        g.flush();
        Lighting.setupForFlatItems();   // de face, le film et les bandes gardent leurs vraies couleurs
        objet(g, sachet(plein), x, y, 400, s * gonfle, 4, dedans < par ? Mth.sin(temps * 0.9F) * 6 : 0);
        g.flush();
        Lighting.setupFor3DItems();
        RenderSystem.clear(256, Minecraft.ON_OSX);
        g.pose().pushPose();
        g.pose().translate(0, 0, 900);
        if (dedans < par && fin < 0) {
            int w = (int) (s * 0.27F * large * 0.55F), by = (int) (zipY() - s * 0.16F);
            Ui.smoothRound(g, (int) x - w, by, w * 2, 3, 1, 0xB07BD389);
        } else if (dedans >= par && !plein && fin < 0) {
            int a = (int) zipX(0), b = (int) zipX(1), zy = (int) zipY();
            int haut = Math.max(6, Math.round(s * 0.085F)), c = (int) zipX(zip), pulse = zippe ? 0 : (int) (2 * Mth.sin(temps * 6));
            Ui.smoothRound(g, a - 2, zy - haut / 2, b - a + 4, haut, 1, 0xFF2B5AA8);
            Ui.smoothRound(g, a - 2, zy - haut / 2, Math.max(4, c - a), haut, 1, 0xFF7BD389);
            Ui.smoothRound(g, c - 6 - pulse, zy - haut / 2 - 3 - pulse, 12 + pulse * 2, haut + 6 + pulse * 2, 3, 0xFFC4372F);
            Ui.smoothRound(g, c - 2, zy - haut / 2 - 1, 4, haut + 2, 1, 0xFFF0A08A);
        }
        g.pose().popPose();
    }

    // ---- affichage 2D ----

    private void dire(String texte, int couleur) {
        aide = texte;
        couleurAide = couleur;
    }

    private void cadre(GuiGraphics g) {
        int cx = width / 2;
        Component t = Ui.modernBold(title.getString()), h = Ui.modern(aide);
        int w = Math.max(220, font.width(h) + 28);
        Ui.smoothRound(g, cx - w / 2, 6, w, 44, 10, 0xC0101216);
        g.drawString(font, t, cx - font.width(t) / 2, 12, 0xFFFFFFFF, false);
        g.drawString(font, h, cx - font.width(h) / 2, 25, couleurAide, false);
        float p = switch (machine) {
            case BROYEUR -> tours / Cle.TOURS.val();
            case CUVE -> lance ? couleur() : 0;
            case PRESSE -> phase == 0 ? 0 : phase == 1 ? (remplis[0] + remplis[1] + remplis[2] + remplis[3]) / 8 : 0.5F + coups / 6F;
            case ALAMBIC -> lance ? avancee() : 0;
            default -> (dedans + zip) / (par + 1F);
        };
        Ui.smoothRound(g, cx - 90, 40, 180, 5, 2, 0x40FFFFFF);
        if (p > 0.02F) Ui.smoothRound(g, cx - 90, 40, Math.max(5, (int) (180 * Math.min(1, p))), 5, 2, 0xFF8E9BFF);
        if (fin < 0 || bilan.isEmpty()) return;
        float a = Math.min(1, 0.4F + fin * 4);
        Component b = Ui.modernBold(bilan);
        int bw = font.width(b) + 36;
        Ui.smoothRound(g, cx - bw / 2, height - 62, bw, 28, 10, Ui.alpha(0x101216, 0.9F * a));
        g.drawString(font, b, cx - font.width(b) / 2, height - 52, machine == Machine.CUVE ? BLANC : note >= 3 ? VERT : note == 2 ? BLANC : note == 1 ? ORANGE : ROUGE, false);
    }

    /** Jauge verticale : zone verte de {@code bas} à {@code haut}, curseur en {@code v} (tout entre 0 et 1). */
    private void jauge(GuiGraphics g, String nom, float bas, float haut, float v, boolean ok) {
        int gh = 130, gx = width / 2 + Math.min(width / 2 - 40, (int) (echelle() * 1.05F)), gy = height / 2 - gh / 2 + 8;
        Ui.smoothRound(g, gx - 9, gy - 8, 32, gh + 30, 8, 0xC0101216);
        g.fill(gx, gy, gx + 14, gy + gh, 0x40FFFFFF);
        rect(g, gx, gy + gh * (1 - Math.min(1, haut)), 14, gh * (Math.min(1, haut) - Math.max(0, bas)), 0xCC7BD389);
        rect(g, gx - 4, gy + gh * (1 - Mth.clamp(v, 0, 1)) - 1.5F, 22, 3, ok ? 0xFFFFFFFF : 0xFFFFB86B);
        Component c = Ui.modern(nom);
        g.drawString(font, c, gx + 7 - font.width(c) / 2, gy + gh + 6, 0xFFB4B8BE, false);
    }

    private static void rect(GuiGraphics g, float x, float y, float w, float h, int c) {
        if (w <= 0 || h <= 0) return;
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(x, y, 0);
        ps.scale(w, h, 1);
        g.fill(0, 0, 1, 1, c);
        ps.popPose();
    }

    private void jaugeVitesse(GuiGraphics g) {
        float max = 12.5F * Cle.BROYEUR_VITESSE.pct(), v = visee(), b = bande();
        jauge(g, "Vitesse", (v - b) / max, (v + b) / max, vitesse / max, Math.abs(vitesse - v) <= b);
    }

    private void hudCuve(GuiGraphics g) {
        // Le carnet : les couleurs que le joueur connaît déjà.
        int w = 116, x = Math.max(6, width / 2 - (int) (echelle() * 0.72F) - w), y = 60, n = Math.min(9, connus.size());
        LaboBlockEntity be = be();
        String ici = be == null ? "" : Labo.cle(be.effets());
        Ui.smoothRound(g, x, y, w, 40 + Math.max(1, n) * 13, 8, 0xC0101216);
        g.drawString(font, Ui.modernBold("Couleurs notées"), x + 8, y + 7, 0xFFFFFFFF, false);
        if (n == 0) g.drawString(font, Ui.modern("Aucune encore"), x + 8, y + 22, 0xFF8A8E95, false);
        for (int i = 0; i < n; i++) {
            String k = connus.get(connus.size() - 1 - i);
            List<String> e = List.of(k.split("\\+"));
            boolean moi = k.equals(ici);
            Ui.smoothRound(g, x + 8, y + 21 + i * 13, 9, 9, 4, 0xFF000000 | Effet.tourbillon(Effet.place(e)));
            String nom = Effet.noms(e);
            while (font.width(Ui.modern(nom)) > w - 28 && nom.length() > 4) nom = nom.substring(0, nom.length() - 2) + "…";
            g.drawString(font, Ui.modern(nom), x + 21, y + 22 + i * 13, moi ? 0xFFFFFFFF : 0xFF9A9EA5, false);
        }
        if (fin >= 0) return;
        // Ce mélange : sa couleur à viser, ou un point d'interrogation.
        int bx = width / 2 - 70, by = height - 44;
        Ui.smoothRound(g, bx, by, 140, 32, 9, 0xC0101216);
        Ui.smoothRound(g, bx + 8, by + 7, 18, 18, 6, cible >= 0 ? 0xFF000000 | Effet.tourbillon(cible) : 0xFF3A3F47);
        if (cible < 0) g.drawString(font, Ui.modernBold("?"), bx + 15, by + 12, 0xFFFFFFFF, false);
        String nom = Effet.noms(be == null ? List.of() : be.effets());
        g.drawString(font, Ui.modern(cible >= 0 ? "À viser :" : "Couleur inconnue"), bx + 34, by + 6, 0xFF9A9EA5, false);
        g.drawString(font, Ui.modern(nom), bx + 34, by + 17, 0xFFFFFFFF, false);
    }

    private void hudPresse(GuiGraphics g) {
        if (phase == 0) {
            int n = signe.isEmpty() ? 2 : 3;
            for (int i = 0; i < n; i++) {
                int bx = width / 2 - n * 40 + i * 80, by = height - 66;
                boolean h = mx >= bx + 4 && mx < bx + 76 && my >= by && my < by + 44;
                Ui.smoothRound(g, bx + 4, by, 72, 44, 8, h ? 0xE02A2F38 : 0xC0101216);
                graver(g, i, bx + 40, by + 16, 0xFF000000 | teinte());
                Component c = Ui.modern(i == 0 ? "Étoile" : i == 1 ? "Œil" : "Faction");
                g.drawString(font, c, bx + 40 - font.width(c) / 2, by + 32, BLANC, false);
            }
            return;
        }
        if (phase == 2 && fin < 0) jauge(g, "Force", zoneBas(), zoneBas() + demiZone() * 2, levier, true);
    }

    /** Le motif, en petits carrés : étoile, œil, ou l'initiale de la faction. */
    private void graver(GuiGraphics g, int m, int cx, int cy, int couleur) {
        if (m == 2) {
            Component c = Ui.modernTitle(signe.substring(0, 1).toUpperCase(java.util.Locale.ROOT));
            g.drawString(font, c, cx - font.width(c) / 2, cy - 5, couleur, false);
            return;
        }
        String[] d = m == 0 ? new String[] {"....#....", "...###...", "#########", ".#######.", "..#####..", ".###.###.", ".#.....#."}
                : new String[] {"...###...", ".##...##.", "#...#...#", "#..###..#", "#...#...#", ".##...##.", "...###..."};
        for (int y = 0; y < d.length; y++) for (int x = 0; x < 9; x++) {
            if (d[y].charAt(x) == '#') g.fill(cx - 9 + x * 2, cy - 7 + y * 2, cx - 7 + x * 2, cy - 5 + y * 2, couleur);
        }
    }

    private void hudAlambic(GuiGraphics g) {
        float m = milieu(), h = demiVert();
        if (lance && fin < 0) jauge(g, "Chaleur", m - h, m + h, chaleur, Math.abs(chaleur - m) <= h);
        if (fin >= 0) return;
        int x = width / 2 - 110, y = height - 30;
        Ui.smoothRound(g, x - 12, y - 18, 244, 36, 9, 0xC0101216);
        g.drawString(font, Ui.modern("Vanne fermée"), x, y - 13, 0xFFFFB86B, false);
        Component o = Ui.modern("ouverte");
        g.drawString(font, o, x + 220 - font.width(o), y - 13, 0xFF8FD0FF, false);
        Ui.smoothRound(g, x, y + 2, 220, 6, 3, 0x40FFFFFF);
        Ui.smoothRound(g, x + (int) (vanne * 210), y - 2, 10, 14, 4, 0xFFF2F5F8);
        if (alerte >= 0) {
            float a = 0.25F + 0.2F * Mth.sin(temps * 18);
            g.fill(0, 0, width, 5, Ui.alpha(0xFF3B30, a * 2));
            g.fill(0, height - 5, width, height, Ui.alpha(0xFF3B30, a * 2));
            Component s = Ui.modernBig(String.format(java.util.Locale.ROOT, "%.1f", Math.max(0, alerte)).replace('.', ','));
            g.drawString(font, s, width / 2 - font.width(s) / 2, 58, ROUGE, false);
        }
    }

    private void grains(float[] c, int n, int couleur) {
        for (int i = 0; i < n; i++) {
            grains.add(new float[] {c[0] + random.nextFloat() * 8 - 4, c[1] + random.nextFloat() * 6 - 3, (random.nextFloat() - 0.5F) * 70, -30 - random.nextFloat() * 50, 0,
                    0.5F + random.nextFloat() * 0.5F, Float.intBitsToFloat(couleur & 0xFFFFFF)});
        }
    }

    private void dessinerGrains(GuiGraphics g, float dt) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 900);
        grains.removeIf(b -> (b[4] += dt) >= b[5]);
        for (float[] b : grains) {
            b[0] += b[2] * dt;
            b[1] += b[3] * dt;
            b[3] += 110 * dt;
            int x = (int) b[0], y = (int) b[1];
            g.fill(x - 1, y - 1, x + 1, y + 1, Ui.alpha(Float.floatToRawIntBits(b[6]), 1 - b[4] / b[5]));
        }
        g.pose().popPose();
    }

    // ---- fin ----

    private void finir(int n, String texte) {
        if (fin >= 0) return;
        note = n;
        bilan = texte;
        fin = 0;
        if (machine == Machine.CUVE) return;
        son(n >= 3 ? SoundEvents.PLAYER_LEVELUP : n > 0 ? SoundEvents.NOTE_BLOCK_CHIME.value() : SoundEvents.GENERIC_EXPLODE.value(), n >= 3 ? 1.6F : 1, 0.5F);
        if (n == 0) conclure();
    }

    private void conclure() {
        if (!envoye) {
            envoye = true;
            envoyerFin();
        }
        onClose();
    }

    private void envoyerFin() {
        if (graines != null) PacketDistributor.sendToServer(new Ensachage.Fin(note));
        else PacketDistributor.sendToServer(new Labo.Fin(pos, note, machine == Machine.BROYEUR ? perdus : detail, motif));
    }

    /** Plus de courant : le serveur a déjà arrêté la machine. */
    void coupure() {
        envoye = true;
        onClose();
    }

    @Override
    public void removed() {
        // Échap : une machine lancée ne s'oublie pas, l'alambic refroidit et la cuve tourne trop longtemps.
        if (!envoye) {
            envoye = true;
            if (fin >= 0) envoyerFin();
            else if (graines != null) PacketDistributor.sendToServer(new Ensachage.Fin(-1));
            else if (lance && machine == Machine.ALAMBIC) PacketDistributor.sendToServer(new Labo.Fin(pos, alerte >= 0 ? 0 : 1, 0, motif));
            else if (lance && machine == Machine.CUVE) PacketDistributor.sendToServer(new Labo.Fin(pos, 1, 1000, motif));
            else if (machine != Machine.TABLE) {
                PacketDistributor.sendToServer(new Labo.Pas(pos, Labo.QUITTE, 0, machine == Machine.BROYEUR ? tours / Cle.TOURS.val() : 0, 0));
            }
        }
        LaboBlockEntity be = be();
        if (be != null) {
            be.geste.joueur = -1;
            be.geste.etape = Labo.PREPARE;
            be.geste.butForce = be.geste.butAvance = 0;
        }
        super.removed();
    }

    private static void son(SoundEvent s, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(s, pitch, volume));
    }
}
