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
 * La découpe d'une carcasse à la hache de boucher, à genoux devant elle : on maintient le clic, le bras lève la hache, qui se balance
 * au-dessus du trait ; on relâche quand elle est haute et juste au-dessus, et elle tombe. Il faut plusieurs coups par tranche : la viande
 * s'ouvre, l'os casse, puis la tranche se détache. Trois coups à côté et sa viande est gâchée.
 * On peut s'arrêter en marchant, et reprendre plus tard : les tranches enlevées et l'entaille commencée restent.
 */
public final class BoucherClient {
    /** Sans un seul coup pendant ce temps, il se relève. */
    private static final long LIMITE_MS = 60_000, TOMBE_MS = 130, PAUSE_MS = 400, PLANTEE_MS = 220;
    /** Le temps de lever la hache tout en haut, et quand le bras fatigue. */
    private static final float MONTE_MS = 750, FATIGUE_MS = 2600;
    private static final float JUSTE = 0.32F, HAUTE = 0.85F, REPOS = 0.3F;
    private static final int RATES = 3;

    private static final class Jeu {
        final int corps, parts;
        final long debut = Util.getMillis();
        final Random hasard = new Random();
        int faites, rates = 0, bouge = 0, quoi = 0;
        boolean relache = false;
        /** Quand le clic a été pressé, quand la hache est lâchée, et le dernier coup ; -1 sinon. */
        long leveA = -1, lacheA = -1, repos = debut + 500, finA = -1, coupA = debut;
        /** Le coup lâché : son écart. Et d'où part le balancement. */
        float ecart, phase;
        String dit = "";
        /** Le dernier coup porté : quand, et où la lame est plantée. Et ce que regarde le boucher, sans à-coups. */
        long toucheA = -10_000;
        @Nullable Vector3f plante;
        @Nullable Vec3 regard;

        boolean plantee(long now) {
            return plante != null && now - toucheA < PLANTEE_MS;
        }

        Jeu(int corps, int parts, int faites) {
            this.corps = corps;
            this.parts = parts;
            this.faites = faites;
        }

        /** De combien la hache est levée, de 0 à 1. */
        float force(long now) {
            if (leveA < 0) return 0;
            float t = Math.min(1, (now - leveA) / MONTE_MS);
            return t * t * (3 - 2 * t);
        }

        /** De combien elle est à côté du trait, de -1 à 1 : le bras se balance, un peu plus vite à chaque tranche, et de plus en plus s'il attend. */
        float ecart(long now) {
            if (leveA < 0) return 0;
            float t = now - leveA, fatigue = Math.max(0, t - FATIGUE_MS) / 1000F;
            float e = (float) Math.sin(phase + t / (2200F * (float) Math.pow(0.94, faites)) * Math.PI * 2) * Math.min(1, t / 300F);
            return Math.clamp(e + Math.min(0.35F, fatigue * 0.12F) * (float) Math.sin(t / 47F), -1, 1);
        }

        /** Il reste un os à casser, là où en est l'entaille. */
        boolean os() {
            float p = PeauClient.entaille(corps);
            return PeauClient.gros(corps) && p > 0.3F && p < 0.6F;
        }
    }

    private static @Nullable Jeu jeu = null;
    /** Le trait de coupe à l'écran. */
    private static float[][] trait = new float[0][], lame = new float[0][];
    /** La hache est haute, et au-dessus du trait. */
    private static boolean juste = false;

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
                || j.bouge >= 5 || now - j.coupA > LIMITE_MS || j.finA >= 0 && now - j.finA > 1700) {
            quitte(j);
            return;
        }
        PeauClient.Trait t = PeauClient.trait(j.corps, p.position().subtract(corps.position()).toVector3f(), 1, 0);
        Vec3 cible = t == null ? null : corps.position().add(t.point().x, t.point().y * 0.8, t.point().z);
        // Le regard glisse vers la coupe suivante, une fois la hache ressortie.
        if (cible != null && !j.plantee(now)) j.regard = j.regard == null ? cible : j.regard.lerp(cible, 0.16);
        DepecageClient.approche(p, now - j.debut < 700 ? Silhouette.place(corps, p) : null, j.regard, now - j.debut < 700 ? 0.3F : 0.2F);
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

    /** La hache est lâchée : ce qu'elle va faire. */
    private static void lache(Jeu j, long now) {
        float force = j.force(now), p = PeauClient.entaille(j.corps), jeu = PeauClient.jeu(j.corps);
        j.ecart = j.ecart(now);
        boolean os = j.os(), gros = PeauClient.gros(j.corps), haute = force >= HAUTE;
        if (Math.abs(j.ecart) > JUSTE) {
            j.quoi = Corps.A_COTE;
            j.dit = "À côté du trait.";
            p += 0.05F;
        } else if (os && !haute) {
            j.quoi = Corps.RESISTE;
            j.dit = "L'os résiste : lève la hache plus haut.";
            p += 0.06F;
        } else {
            j.quoi = os ? Corps.OS : Corps.VIANDE;
            j.dit = os ? "L'os a cédé." : haute ? "" : "Pas assez fort : lève-la plus haut.";
            float apres = p + (gros ? 0.335F : 0.5F) * (haute ? 1 : 0.6F);
            // La viande s'arrête à l'os.
            p = gros && p <= 0.3F ? Math.min(apres, 0.34F) : apres;
        }
        // Un coup à côté n'achève jamais une tranche.
        p = p >= 0.94F ? j.quoi == Corps.A_COTE ? 0.93F : 1 : p;
        j.leveA = -1;
        j.lacheA = j.coupA = now;
        DepeceurClient.frappe(j.ecart * jeu, p, j.quoi);
    }

    /** Elle touche. */
    private static void frappe(Jeu j) {
        boolean os = j.quoi >= Corps.OS;
        if (j.quoi == Corps.A_COTE) j.rates++;
        son(j.quoi == Corps.VIANDE ? SoundEvents.AXE_STRIP : os ? j.quoi == Corps.OS ? SoundEvents.BONE_BLOCK_BREAK : SoundEvents.BONE_BLOCK_HIT : SoundEvents.SLIME_BLOCK_HIT, 0.7F, 1);
        son(SoundEvents.SLIME_SQUISH, 0.8F, 0.6F);
        DepeceurClient.touche();
        if (PeauClient.entaille(j.corps) >= 0.99F) {
            son(SoundEvents.SLIME_BLOCK_BREAK, 0.6F, 0.9F);
            PacketDistributor.sendToServer(new Corps.Tranche(j.corps, j.faites, j.rates < RATES));
            j.faites++;
            j.rates = 0;
            j.dit = "";
            j.repos += 350;
            PeauClient.tranche(j.corps, j.faites);
            if (j.faites >= j.parts) j.finA = Util.getMillis();
        }
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) return;
        Jeu j = jeu;
        trait = lame = new float[0][];
        if (j == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !(mc.level.getEntity(j.corps) instanceof LivingEntity corps)) return;
        long now = Util.getMillis();
        boolean appuie = mc.options.keyAttack.isDown() && mc.screen == null;
        if (j.lacheA >= 0) {
            if (now - j.lacheA >= TOMBE_MS) {
                j.lacheA = -1;
                j.toucheA = now;
                j.repos = now + PAUSE_MS;
                frappe(j);
            }
        } else if (j.leveA < 0) {
            if (appuie && j.finA < 0 && now >= j.repos) {
                j.leveA = now;
                j.phase = (float) (j.hasard.nextFloat() * Math.PI * 2);
            }
        } else if (!appuie) {
            // Un clic trop court ne compte pas : il faut lever la hache.
            if (now - j.leveA > 200) lache(j, now);
            else j.leveA = -1;
        }
        // Pendant qu'elle tombe, elle garde son écart ; au repos, elle est sur le trait.
        float e = j.lacheA >= 0 ? j.ecart : j.ecart(now), leve = j.force(now);
        Vector3f vers = mc.player.position().subtract(corps.position()).toVector3f();
        float cote = DepeceurClient.droitier(mc.player) ? 1 : -1;
        PeauClient.Trait t = PeauClient.trait(j.corps, vers, cote, 0), h = PeauClient.trait(j.corps, vers, cote, e * PeauClient.jeu(j.corps));
        if (t == null || h == null) return;
        // L'autre main ramasse la tranche qui vient de tomber.
        Vector3f prise = j.leveA < 0 && j.lacheA < 0 ? PeauClient.aRamasser(j.corps) : null;
        // Après le coup, la lame reste un instant plantée au fond de l'entaille.
        if (j.lacheA >= 0) j.plante = new Vector3f(h.point()).sub(0, j.quoi == Corps.RESISTE ? 0.03F : 0.08F, 0);
        Vector3f point = j.lacheA >= 0 ? h.point() : j.plantee(now) ? j.plante : h.point();
        DepeceurClient.viseHache(point, t.dir(), REPOS + (1 - REPOS) * leve, prise != null ? prise : t.appui());
        if (j.finA >= 0) return;
        Matrix4f m = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        Vector3f o = corps.getPosition(event.getPartialTick().getGameTimeDeltaPartialTick(false)).subtract(event.getCamera().getPosition()).toVector3f();
        trait = ecran(mc, m, o, t.ligne());
        lame = j.leveA >= 0 && leve > 0.25F ? ecran(mc, m, o, h.ligne()) : new float[0][];
        juste = Math.abs(e) <= JUSTE && leve >= HAUTE;
    }

    /** Une ligne du corps, sur l'écran. */
    private static float[][] ecran(Minecraft mc, Matrix4f m, Vector3f o, List<Vector3f> l) {
        float[][] pts = new float[l.size()][];
        if (pts.length == 0) return pts;
        // Seulement le côté du corps qu'on voit.
        Vector3f milieu = new Vector3f(l.getFirst()).add(l.getLast()).mul(0.5F), oeil = new Vector3f(o).negate();
        for (int i = 0; i < pts.length; i++) {
            if (new Vector3f(l.get(i)).sub(milieu).normalize().dot(new Vector3f(oeil).sub(l.get(i)).normalize()) < 0) continue;
            Vector4f v = m.transform(new Vector4f(new Vector3f(l.get(i)).add(o), 1));
            if (v.w > 0.05F) pts[i] = new float[]{(v.x / v.w + 1) / 2 * mc.getWindow().getGuiScaledWidth(), (1 - v.y / v.w) / 2 * mc.getWindow().getGuiScaledHeight()};
        }
        return pts;
    }

    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Post event) {
        Jeu j = jeu;
        Minecraft mc = Minecraft.getInstance();
        if (j == null || j.finA >= 0) return;
        GuiGraphics g = event.getGuiGraphics();
        long now = Util.getMillis();
        // Le trait de coupe, en pointillés sur la viande, et l'endroit où la hache va tomber.
        for (float[] p : trait) if (p != null) g.fill(Math.round(p[0]) - 1, Math.round(p[1]) - 1, Math.round(p[0]) + 1, Math.round(p[1]) + 1, 0xB0FFFFFF);
        for (int i = 0; i + 1 < lame.length; i++) if (lame[i] != null && lame[i + 1] != null) for (int k = 0; k < 4; k++) {
            int x = Math.round(lame[i][0] + (lame[i + 1][0] - lame[i][0]) * k / 4), y = Math.round(lame[i][1] + (lame[i + 1][1] - lame[i][1]) * k / 4);
            g.fill(x - 1, y - 1, x + 1, y + 1, juste ? 0xE03DDA6F : 0xD0FFC861);
        }
        String texte = "Tranche " + (j.faites + 1) + "/" + j.parts + (j.rates > 0 ? "  ·  Abîmée " + "●".repeat(Math.min(RATES, j.rates)) + "○".repeat(Math.max(0, RATES - j.rates)) : "") + "  ·  "
                + (!j.dit.isEmpty() && (j.lacheA < 0 || j.quoi == Corps.VIANDE) && now - j.toucheA < 1300 ? j.dit : j.os() ? "l'os : lève la hache bien haut" : "maintiens le clic, relâche au-dessus du trait");
        g.drawCenteredString(mc.font, texte, g.guiWidth() / 2, g.guiHeight() - 84, 0xFFEDEDED);
    }
}
