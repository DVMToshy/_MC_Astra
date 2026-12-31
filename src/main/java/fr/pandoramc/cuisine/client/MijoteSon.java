package fr.pandoramc.cuisine.client;

import java.util.HashMap;
import java.util.Map;
import java.util.function.DoubleSupplier;

import fr.pandoramc.cuisine.GrillBlockEntity;
import fr.pandoramc.cuisine.PotBlockEntity;
import fr.pandoramc.cuisine.Sons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

/** La cuisson d'une marmite, d'une poêle ou d'un grill : en boucle tant que ça cuit, puis s'éteint en fondu. */
public class MijoteSon extends AbstractTickableSoundInstance {
    private static final Map<BlockPos, MijoteSon> EN_COURS = new HashMap<>();
    private static final double PORTEE = 16;
    private final BlockEntity bloc;
    /** Volume voulu en ce moment (0 = plus rien ne cuit). */
    private final DoubleSupplier force;

    private MijoteSon(BlockEntity bloc, SoundEvent son, DoubleSupplier force, double x, double y, double z) {
        super(son, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
        this.bloc = bloc;
        this.force = force;
        this.x = x;
        this.y = y;
        this.z = z;
        looping = true;
        delay = 0;
        volume = 0.02f;
        pitch = 0.95f + random.nextFloat() * 0.1f;
    }

    /** Appelé à chaque tick par une marmite ou une poêle qui cuit : lance le son s'il ne tourne pas déjà. */
    public static void suivre(PotBlockEntity pot, double x, double y, double z) {
        lancer(pot, () -> Sons.mijote(pot.dish(), pot.spec() == null || pot.spec().liquid()),
                () -> !pot.cooking() || pot.burnt() ? 0 : pot.done() ? 0.3 : 0.75, x, y, z);
    }

    /** Pareil pour un grill : les braises et le gras. */
    public static void suivre(GrillBlockEntity grill, double x, double y, double z) {
        lancer(grill, Sons.BRAISES, () -> grill.cooking() ? 0.75 : 0, x, y, z);
    }

    private static void lancer(BlockEntity bloc, java.util.function.Supplier<SoundEvent> son, DoubleSupplier force, double x, double y, double z) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.distanceToSqr(x, y, z) > PORTEE * PORTEE) return;
        MijoteSon s = EN_COURS.get(bloc.getBlockPos());
        if (s != null && s.bloc == bloc && mc.getSoundManager().isActive(s)) return;
        if (s != null && s.bloc == bloc && !s.isStopped() && bloc.getLevel() != null && bloc.getLevel().getGameTime() % 40 != 0) return;
        s = new MijoteSon(bloc, son.get(), force, x, y, z);
        EN_COURS.put(bloc.getBlockPos().immutable(), s);
        mc.getSoundManager().play(s);
    }

    /** Petite bulle de la couleur de la sauce, ou goutte de gras doré dans la poêle. */
    public static DustParticleOptions bulle(PotBlockEntity pot) {
        return new DustParticleOptions(Vec3.fromRGB24(pot.spec() != null && !pot.spec().liquid() ? 0xF3D27A : PotRenderer.sauce(pot.dish())).toVector3f(), 0.45f);
    }

    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        boolean la = !bloc.isRemoved() && bloc.getLevel() == mc.level
                && mc.player != null && mc.player.distanceToSqr(x, y, z) < (PORTEE + 4) * (PORTEE + 4);
        float but = la ? (float) force.getAsDouble() : 0f;
        volume += (but - volume) * 0.12f;
        if (but <= 0f && volume < 0.02f) {
            EN_COURS.remove(bloc.getBlockPos(), this);
            stop();
        }
    }
}
