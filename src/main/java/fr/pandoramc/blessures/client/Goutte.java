package fr.pandoramc.blessures.client;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.blessures.Blessure;
import fr.pandoramc.blessures.Blessures;
import fr.pandoramc.blessures.Impact;
import fr.pandoramc.blessures.Soins;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

/** Goutte de sang qui tombe d'une blessure grave, s'écrase et laisse une tache au sol quelques secondes. */
public final class Goutte extends TextureSheetParticle {
    /** Distance où l'on voit encore les gouttes des autres. */
    private static final double PORTEE = 32;
    private static SpriteSet images;

    private final Quaternionf sol;
    private final float tache;
    private boolean posee;

    private Goutte(ClientLevel level, double x, double y, double z, boolean pire) {
        super(level, x, y, z);
        xd = yd = zd = 0;
        gravity = 0.7F;
        friction = 0.99F;
        lifetime = 80;
        setSize(0.02F, 0.02F);
        quadSize = 0.035F;
        tache = (pire ? 0.13F : 0.08F) * (0.7F + 0.6F * random.nextFloat());
        float ton = 0.42F + 0.12F * random.nextFloat();
        setColor(ton, 0.03F, 0.03F);
        sol = new Quaternionf().rotateX(-Mth.HALF_PI).rotateZ(random.nextFloat() * Mth.TWO_PI);
        setSprite(images.get(0, 1));
    }

    @Override
    public void tick() {
        super.tick();
        if (posee) {
            alpha = Math.min(1F, (lifetime - age) / 40F);
        } else if (onGround) {
            posee = true;
            age = 0;
            lifetime = 200 + random.nextInt(160);
            gravity = 0;
            xd = yd = zd = 0;
            quadSize = tache;
            // Un peu au-dessus du sol, chacune à sa hauteur, pour que deux taches ne clignotent pas.
            y += 0.004 + 0.01 * random.nextDouble();
            yo = y;
            setSprite(images.get(1, 1));
        }
    }

    @Override
    public void render(VertexConsumer buffer, Camera camera, float partialTicks) {
        if (posee) renderRotatedQuad(buffer, camera, sol, partialTicks);
        else super.render(buffer, camera, partialTicks);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public static void register(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(Blessures.SANG.get(), set -> {
            images = set;
            return (type, level, x, y, z, dx, dy, dz) -> new Goutte(level, x, y, z, false);
        });
    }

    /** À chaque instant : une goutte par seconde environ pour une plaie grave, trois pour une très grave. */
    static void tomber() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused() || images == null || Blessures.CLIENT.isEmpty()
                || !Soins.get().etats().gouttes() || mc.options.particles().get() == ParticleStatus.MINIMAL) return;
        for (Player joueur : mc.level.players()) {
            if (joueur.isInvisible() || joueur.isSpectator() || joueur.isInWater() || joueur.distanceToSqr(mc.player) > PORTEE * PORTEE) continue;
            for (Blessure b : Blessures.marques(joueur)) {
                if (!b.saigne() || b.taille() < 3) continue;
                boolean pire = b.taille() == 4;
                if (mc.level.random.nextInt(pire ? 7 : 22) != 0) continue;
                Vector3f p = Impact.placer(Blessures.pose(joueur, joueur.yBodyRot), b.partie())
                        .transformPosition(Impact.local(new Impact.Point(b.partie(), b.face(), b.u(), b.v())));
                mc.particleEngine.add(new Goutte(mc.level, joueur.getX() + p.x, joueur.getY() + p.y, joueur.getZ() + p.z, pire));
            }
        }
    }
}
