package fr.pandoramc.ambiance;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Animation d'un {@link AmbianceBlock} chez un joueur ; rien n'est enregistré ni envoyé. */
public class AmbianceBlockEntity extends BlockEntity {
    /** Au-delà, ni particules ni sons. */
    private static final double PORTEE = 24;
    /** Distance (blocs) au point devant la table où un joueur la fait marcher. */
    private static final double DEVANT = 1.4;

    /** Mise en marche de 0 à 1 (un joueur est devant), et temps de marche cumulé en secondes. */
    private float force, forceAvant;
    private double marche, marcheAvant;
    private int ticks;

    public AmbianceBlockEntity(BlockPos pos, BlockState state) {
        super(Ambiance.TYPE.get(), pos, state);
        ticks = (int) Math.floorMod(pos.asLong() * 31, 1000L);   // deux tables côte à côte ne bougent pas pareil
    }

    /** Temps en secondes pour les pièces qui bougent toujours. */
    public double temps(float partialTick) {
        return (ticks + partialTick) / 20;
    }

    /** Temps en secondes pour les pièces qui ne bougent que si un joueur est devant. */
    public double marche(float partialTick) {
        return Mth.lerp(partialTick, marcheAvant, marche);
    }

    void tick(Level level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof AmbianceBlock bloc)) return;
        AmbianceBlock.Reglages r = bloc.reglages();
        ticks++;
        double[] d = r.devant();
        Vec3 devant = AmbianceBlock.point(pos, state, d[0], d[1], d[2]);
        Player joueur = level.getNearestPlayer(devant.x, devant.y, devant.z, PORTEE, false);
        boolean proche = joueur != null && joueur.position().distanceToSqr(devant) < DEVANT * DEVANT;
        force = Mth.approach(force, proche ? 1 : 0, 0.05F);
        marcheAvant = marche;
        marche += force / 20;
        if (joueur == null) return;

        RandomSource random = level.random;
        for (AmbianceBlock.Particule p : r.particules()) {
            if (p.proche() && force < 0.5F || random.nextInt(p.delai()) != 0) continue;
            ParticleOptions type = particule(p);
            if (type == null) continue;
            double[] o = p.point(), e = p.etendue();
            Vec3 v = AmbianceBlock.point(pos, state, o[0] + (random.nextDouble() - 0.5) * e[0], o[1], o[2] + (random.nextDouble() - 0.5) * e[1]);
            level.addParticle(type, v.x, v.y, v.z, 0, p.montee(), 0);
        }
        for (AmbianceBlock.Son s : r.sons()) {
            if (s.proche() && force < 0.5F || (s.rythme() ? ticks % s.delai() != 0 : random.nextInt(s.delai()) != 0)) continue;
            SoundEvent son = BuiltInRegistries.SOUND_EVENT.get(s.son());
            if (son == null) continue;
            Vec3 v = AmbianceBlock.point(pos, state, s.point()[0], s.point()[1], s.point()[2]);
            level.playLocalSound(v.x, v.y, v.z, son, SoundSource.BLOCKS, s.volume() * (0.8F + random.nextFloat() * 0.4F),
                    s.ton() * (0.9F + random.nextFloat() * 0.2F), false);
        }
    }

    private static ParticleOptions particule(AmbianceBlock.Particule p) {
        var type = BuiltInRegistries.PARTICLE_TYPE.get(p.type());
        // « block » : poussière de planches (sciure).
        if (type == ParticleTypes.BLOCK) return new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OAK_PLANKS.defaultBlockState());
        return type instanceof ParticleOptions simple ? simple : null;
    }
}
