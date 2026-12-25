package fr.pandoramc.flore.client;

import fr.pandoramc.flore.Flore;
import fr.pandoramc.flore.FloreBlock;
import fr.pandoramc.flore.FloreReglages;
import fr.pandoramc.flore.Poison;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

/** Spore, pollen, braise, nuage toxique ou bave : petit carré coloré et lumineux qui apparaît puis s'efface en douceur. */
public class FloreParticle extends TextureSheetParticle {
    private static SpriteSet sprites;

    private final String move;
    private final Vec3 out;
    private final float size, phase;
    /** Attente avant d'apparaître : le jeu crée les particules par paquets, on les étale dans le temps. */
    private int delay;

    private FloreParticle(ClientLevel level, Vec3 at, FloreBlock.Particules p, Direction outward, RandomSource random) {
        super(level, at.x, at.y, at.z);
        move = p.mouvement();
        out = Vec3.atLowerCornerOf(outward.getNormal());
        rCol = (p.couleur() >> 16 & 255) / 255F;
        gCol = (p.couleur() >> 8 & 255) / 255F;
        bCol = (p.couleur() & 255) / 255F;
        size = p.taille() / 16F * (0.7F + random.nextFloat() * 0.5F);
        quadSize = size;
        phase = random.nextFloat() * Mth.TWO_PI;
        alpha = 0;
        gravity = 0;
        friction = 1;
        setSize(0.02F, 0.02F);
        boolean jet = move.equals("jet");
        delay = random.nextInt(jet ? 12 : 50);
        lifetime = jet ? 35 + random.nextInt(25) : 60 + random.nextInt(50);
        xd = yd = zd = 0;
        if (jet) {
            // Bouffée : part vite, s'étale et ralentit.
            xd = out.x * 0.05 + (random.nextDouble() - 0.5) * 0.025;
            yd = out.y * 0.05 + (random.nextDouble() - 0.5) * 0.025;
            zd = out.z * 0.05 + (random.nextDouble() - 0.5) * 0.025;
            friction = 0.95F;
        }
        pickSprite(sprites);
    }

    @Override
    public void tick() {
        if (delay > 0) {
            delay--;
            return;
        }
        xo = x;
        yo = y;
        zo = z;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        float t = (float) age / lifetime, w = age * 0.09F + phase;
        switch (move) {
            case "monte" -> speed(out.x * 0.008 + Mth.sin(w) * 0.004, out.y < 0 ? -0.008 : 0.006 + out.y * 0.004, out.z * 0.008 + Mth.cos(w) * 0.004);
            case "tombe" -> speed(Mth.sin(w) * 0.004, -0.01, Mth.cos(w * 0.7F) * 0.004);
            case "flotte" -> speed(Mth.sin(w) * 0.007, Mth.sin(w * 0.6F) * 0.004 + 0.001, Mth.cos(w) * 0.007);
            case "nuage" -> speed(Mth.sin(w * 0.5F) * 0.006, Mth.sin(w * 0.35F) * 0.003, Mth.cos(w * 0.5F) * 0.006);
            case "goutte" -> yd = Math.max(yd - 0.012, -0.4);
            default -> {   // jet : le nuage grossit
                quadSize = size * (1 + t * 2);
                xd *= friction;
                yd *= friction;
                zd *= friction;
            }
        }
        move(xd, yd, zd);
        if (onGround && !move.equals("jet")) {
            remove();
            return;
        }
        alpha = switch (move) {
            case "goutte" -> 1;
            case "nuage" -> Mth.sin(Mth.PI * t) * 0.28F;
            case "jet" -> (1 - t) * 0.75F;
            default -> Mth.sin(Mth.PI * t);
        };
    }

    private void speed(double x, double y, double z) {
        xd = x;
        yd = y;
        zd = z;
    }

    /** Toujours bien visible, même dans le noir. */
    @Override
    protected int getLightColor(float partialTick) {
        return 0xF000F0;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public static void register(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(Flore.SPORE.get(), set -> {
            sprites = set;
            return (type, level, x, y, z, dx, dy, dz) -> new FloreParticle(level, new Vec3(x, y, z),
                    new FloreBlock.Particules("flotte", 0xFFFFFF, 1, 0.4F, new double[6]), Direction.UP, level.random);
        });
    }

    private static final FloreBlock.Particules CLOUD = new FloreBlock.Particules("nuage", 0xB4C63C, 1, 3.2F, new double[6]);

    /** Nuage d'une plante toxique : il remplit la zone où l'on est empoisonné. */
    public static void cloud(BlockState state, Level level, BlockPos pos, RandomSource random) {
        FloreReglages.Plante s = FloreReglages.get().plante(state);
        Minecraft mc = Minecraft.getInstance();
        ParticleStatus status = mc.options.particles().get();
        if (!s.poison() || sprites == null || status == ParticleStatus.MINIMAL || !(level instanceof ClientLevel client)) return;
        int n = Math.min(70, 8 + s.rayon() * s.rayon() * 2);
        if (status == ParticleStatus.DECREASED) n /= 3;
        Vec3 from = Poison.source(state, pos);
        for (int i = 0; i < n; i++) {
            Vec3 way = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize();
            Vec3 at = from.add(way.scale(s.rayon() * Math.cbrt(random.nextDouble())));
            if (!level.getBlockState(BlockPos.containing(at)).getCollisionShape(level, BlockPos.containing(at)).isEmpty()) continue;
            if (!s.murs() && !Poison.open(level, from, at)) continue;
            mc.particleEngine.add(new FloreParticle(client, at, CLOUD, Direction.UP, random));
        }
    }

    /** Une petite lueur qui monte doucement (OGM lumineux). */
    public static void lueur(Level level, Vec3 at, int couleur, RandomSource random) {
        Minecraft mc = Minecraft.getInstance();
        ParticleStatus status = mc.options.particles().get();
        if (sprites == null || status == ParticleStatus.MINIMAL || status == ParticleStatus.DECREASED && random.nextInt(3) > 0 || !(level instanceof ClientLevel client)) return;
        mc.particleEngine.add(new FloreParticle(client, at, new FloreBlock.Particules("monte", couleur, 1, 0.3F, new double[6]), Direction.UP, random));
    }

    /** Appelé de temps en temps par le jeu pour chaque plante proche du joueur. */
    public static void spawn(FloreBlock block, FloreBlock.Particules p, BlockState state, Level level, BlockPos pos, RandomSource random) {
        Minecraft mc = Minecraft.getInstance();
        ParticleStatus status = mc.options.particles().get();
        if (sprites == null || status == ParticleStatus.MINIMAL || !(level instanceof ClientLevel client)) return;
        int n = Math.max(1, Math.round(p.nombre() * (status == ParticleStatus.DECREASED ? 0.2F : 0.5F)));
        double[] z = p.zone();
        for (int i = 0; i < n; i++) {
            Vec3 at = block.toWorld(state, pos, Mth.lerp(random.nextDouble(), z[0], z[3]), Mth.lerp(random.nextDouble(), z[1], z[4]),
                    Mth.lerp(random.nextDouble(), z[2], z[5]));
            mc.particleEngine.add(new FloreParticle(client, at, p, FloreBlock.outward(state), random));
        }
    }
}
