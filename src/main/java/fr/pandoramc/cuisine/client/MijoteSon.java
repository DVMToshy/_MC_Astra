package fr.pandoramc.cuisine.client;

import java.util.HashMap;
import java.util.Map;

import fr.pandoramc.cuisine.PotBlockEntity;
import fr.pandoramc.cuisine.Sons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** La cuisson d'une marmite ou d'une poêle : en boucle tant que ça cuit, plus doux une fois cuit, puis s'éteint en fondu. */
public class MijoteSon extends AbstractTickableSoundInstance {
    private static final Map<BlockPos, MijoteSon> EN_COURS = new HashMap<>();
    private static final double PORTEE = 16;
    private final PotBlockEntity pot;

    private MijoteSon(PotBlockEntity pot, double x, double y, double z) {
        super(Sons.mijote(pot.dish(), pot.spec() == null || pot.spec().liquid()), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
        this.pot = pot;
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
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.distanceToSqr(x, y, z) > PORTEE * PORTEE) return;
        MijoteSon s = EN_COURS.get(pot.getBlockPos());
        if (s != null && s.pot == pot && mc.getSoundManager().isActive(s)) return;
        if (s != null && s.pot == pot && !s.isStopped() && pot.getLevel() != null && pot.getLevel().getGameTime() % 40 != 0) return;
        s = new MijoteSon(pot, x, y, z);
        EN_COURS.put(pot.getBlockPos().immutable(), s);
        mc.getSoundManager().play(s);
    }

    /** Petite bulle de la couleur de la sauce, ou goutte de gras doré dans la poêle. */
    public static DustParticleOptions bulle(PotBlockEntity pot) {
        return new DustParticleOptions(Vec3.fromRGB24(pot.spec() != null && !pot.spec().liquid() ? 0xF3D27A : PotRenderer.sauce(pot.dish())).toVector3f(), 0.45f);
    }

    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        boolean la = !pot.isRemoved() && pot.getLevel() == mc.level && pot.cooking() && !pot.burnt()
                && mc.player != null && mc.player.distanceToSqr(x, y, z) < (PORTEE + 4) * (PORTEE + 4);
        float but = !la ? 0f : pot.done() ? 0.3f : 0.75f;
        volume += (but - volume) * 0.12f;
        if (!la && volume < 0.02f) {
            EN_COURS.remove(pot.getBlockPos(), this);
            stop();
        }
    }
}
