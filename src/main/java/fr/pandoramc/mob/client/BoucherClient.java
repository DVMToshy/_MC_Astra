package fr.pandoramc.mob.client;

import java.util.List;
import java.util.Random;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import fr.pandoramc.mob.Corps;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * La découpe d'une carcasse à la hache de boucher, à genoux devant elle : on maintient le clic, la hache se lève et la jauge monte
 * et descend ; on relâche dans le vert et elle tombe. Un bon coup détache une tranche ; deux mauvais et la tranche est gâchée.
 * On peut s'arrêter en marchant, et reprendre plus tard : les tranches enlevées le restent.
 */
public final class BoucherClient {
    private static final long LIMITE_MS = 60_000, TOMBE_MS = 110, PAUSE_MS = 520;
    private static final float DEMI = 0.11F, REPOS = 0.3F;

    private static final class Jeu {
        final int corps, parts;
        final long debut = Util.getMillis();
        final Random hasard = new Random();
        int faites, rates = 0, bouge = 0;
        boolean relache = false;
        /** Quand le clic a été pressé, et quand la hache est lâchée ; -1 sinon. */
        long leveA = -1, lacheA = -1, repos = debut + 500, finA = -1;
        float force, zone;

        Jeu(int corps, int parts, int faites) {
            this.corps = corps;
            this.parts = parts;
            this.faites = faites;
            zone();
        }

        void zone() {
            zone = 0.56F + hasard.nextFloat() * 0.3F;
        }

        /** La jauge monte puis descend, un peu plus vite à chaque tranche. */
        float jauge(long now) {
            if (leveA < 0) return 0;
            float t = (now - leveA) / (1500F * (float) Math.pow(0.93, faites));
            t -= (float) Math.floor(t);
            return 1 - Math.abs(2 * t - 1);
        }
    }

    private static @Nullable Jeu jeu = null;
    /** Le trait de coupe à l'écran. */
    private static float[][] trait = new float[0][];

    private BoucherClient() {}

    static void open(Corps.Open open) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !(mc.level.getEntity(open.entity()) instanceof LivingEntity corps)) return;
        Silhouette.Place place = Silhouette.place(corps, mc.player);
        boolean loin = (place == null ? Corps.ecart(mc.player, corps) : place.ecart()) > Corps.PORTEE;
        if (loin || !PeauClient.prepare(corps)) {
            PacketDistributor.sendToServer(new Corps.Done(open.entity(), Corps.ABANDON));
            if (loin) mc.player.displayClientMessage(Component.literal(Corps.TROP_LOIN), true);
            return;
        }
        jeu = new Jeu(open.entity(), Math.max(1, open.cuts()), open.faits());
        DepeceurClient.commence(open.entity());
    }

    private static void quitte(Jeu j) {
        PacketDistributor.sendToServer(new Corps.Done(j.corps, Corps.ABANDON));
        DepeceurClient.finit();
        jeu = null;
    }

    private static void son(SoundEvent s, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(s, pitch, volume));
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Jeu j = jeu;
        if (j == null) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            jeu = null;
            return;
        }
        long now = Util.getMillis();
        if (!(mc.level.getEntity(j.corps) instanceof LivingEntity corps) || !p.isAlive()
                || Corps.ecart(p, corps) > Corps.PORTEE + Corps.DEPASSE + Corps.MARGE || !Corps.isCleaver(p.getMainHandItem()) && !Corps.isCleaver(p.getOffhandItem())
                || j.bouge >= 5 || now - j.debut > LIMITE_MS || j.finA >= 0 && now - j.finA > 1700) {
            quitte(j);
            return;
        }
        PeauClient.Trait t = PeauClient.trait(j.corps, p.position().subtract(corps.position()).toVector3f(), 1);
        Vec3 cible = t == null ? null : corps.position().add(t.point().x, t.point().y * 0.8, t.point().z);
        DepecageClient.approche(p, now - j.debut < 700 ? Silhouette.place(corps, p) : null, cible, now - j.debut < 700 ? 0.3F : 0.12F);
    }

    @SubscribeEvent
    public static void onMarche(MovementInputUpdateEvent event) {
        Jeu j = jeu;
        if (j == null) return;
        Input i = event.getInput();
        boolean marche = i.up || i.down || i.left || i.right;
        j.relache |= !marche;
        j.bouge = marche && j.relache ? j.bouge + 1 : 0;
        i.forwardImpulse = i.leftImpulse = 0;
        i.up = i.down = i.left = i.right = i.jumping = i.shiftKeyDown = false;
    }

    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (jeu == null) return;
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    /** La hache touche la viande. */
    private static void frappe(Jeu j) {
        boolean bien = Math.abs(j.force - j.zone) <= DEMI;
        if (!bien) j.rates++;
        son(bien ? SoundEvents.AXE_STRIP : SoundEvents.BONE_BLOCK_HIT, bien ? 0.7F : 0.6F, 0.9F);
        son(SoundEvents.SLIME_SQUISH, 0.8F, 0.6F);
        DepeceurClient.eclats(PeauClient.ligne(j.corps), bien ? 14 : 4);
        if (bien || j.rates >= 2) {
            PacketDistributor.sendToServer(new Corps.Tranche(j.corps, j.faites, bien));
            j.faites++;
            j.rates = 0;
            PeauClient.tranche(j.corps, j.faites);
            if (j.faites >= j.parts) j.finA = Util.getMillis();
        } else {
            DepeceurClient.tremble();
            Minecraft.getInstance().player.displayClientMessage(Component.literal(j.force < j.zone ? "Pas assez fort." : "Trop fort : la lame a dévié."), true);
        }
        j.zone();
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) return;
        Jeu j = jeu;
        trait = new float[0][];
        if (j == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !(mc.level.getEntity(j.corps) instanceof LivingEntity corps)) return;
        long now = Util.getMillis();
        boolean appuie = mc.options.keyAttack.isDown() && mc.screen == null;
        if (j.lacheA >= 0) {
            if (now - j.lacheA >= TOMBE_MS) {
                j.lacheA = -1;
                j.repos = now + PAUSE_MS;
                frappe(j);
            }
        } else if (j.leveA < 0) {
            if (appuie && j.finA < 0 && now >= j.repos) j.leveA = now;
        } else if (!appuie) {
            j.force = j.jauge(now);
            // Un clic trop court ne compte pas : il faut lever la hache.
            boolean leve = now - j.leveA > 180;
            j.leveA = -1;
            if (leve) {
                j.lacheA = now;
                DepeceurClient.frappe();
            }
        }
        PeauClient.Trait t = PeauClient.trait(j.corps, mc.player.position().subtract(corps.position()).toVector3f(), DepeceurClient.droitier(mc.player) ? 1 : -1);
        if (t == null) return;
        // L'autre main ramasse la tranche qui vient de tomber.
        Vector3f prise = j.leveA < 0 && j.lacheA < 0 ? PeauClient.aRamasser(j.corps) : null;
        DepeceurClient.viseHache(t.point(), t.dir(), j.leveA < 0 ? REPOS : REPOS + (1 - REPOS) * j.jauge(now), prise != null ? prise : t.appui());
        if (j.finA >= 0) return;
        Matrix4f m = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        Vector3f o = corps.getPosition(event.getPartialTick().getGameTimeDeltaPartialTick(false)).subtract(event.getCamera().getPosition()).toVector3f();
        List<Vector3f> l = t.ligne();
        float[][] pts = new float[l.size()][];
        for (int i = 0; i < pts.length; i++) {
            Vector4f v = m.transform(new Vector4f(new Vector3f(l.get(i)).add(o), 1));
            if (v.w > 0.05F) pts[i] = new float[]{(v.x / v.w + 1) / 2 * mc.getWindow().getGuiScaledWidth(), (1 - v.y / v.w) / 2 * mc.getWindow().getGuiScaledHeight()};
        }
        trait = pts;
    }

    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Post event) {
        Jeu j = jeu;
        Minecraft mc = Minecraft.getInstance();
        if (j == null || j.finA >= 0) return;
        GuiGraphics g = event.getGuiGraphics();
        long now = Util.getMillis();
        // Le trait de coupe, en pointillés sur la viande.
        for (float[] p : trait) if (p != null) g.fill(Math.round(p[0]) - 1, Math.round(p[1]) - 1, Math.round(p[0]) + 1, Math.round(p[1]) + 1, 0xE0FFFFFF);
        int h = 90, x = g.guiWidth() / 2 + 112, y = (g.guiHeight() - h) / 2 - 6;
        g.fill(x - 1, y - 1, x + 9, y + h + 1, 0xA0101114);
        g.fill(x, y, x + 8, y + h, 0x60FFFFFF);
        int z0 = y + Math.round((1 - j.zone - DEMI) * h), z1 = y + Math.round((1 - j.zone + DEMI) * h);
        g.fill(x, z0, x + 8, z1, 0xFF3DBA6F);
        float f = j.lacheA >= 0 || now < j.repos && j.repos - now > PAUSE_MS - 300 ? j.force : j.jauge(now);
        int k = y + Math.round((1 - f) * h);
        g.fill(x - 4, k - 1, x + 12, k + 1, 0xFFFFFFFF);
        String texte = "Tranche " + (j.faites + 1) + "/" + j.parts + "  Ratés " + "●".repeat(j.rates) + "○".repeat(2 - j.rates) + "  ·  "
                + (j.leveA < 0 ? "maintiens le clic : lève la hache" : "relâche dans le vert");
        g.drawCenteredString(mc.font, texte, g.guiWidth() / 2, g.guiHeight() - 84, 0xFFEDEDED);
    }
}
