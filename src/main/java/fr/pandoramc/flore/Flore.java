package fr.pandoramc.flore;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Champignons et plantes : particule commune (spore), colorée selon la plante. */
public final class Flore {
    public static final DeferredRegister<ParticleType<?>> PARTICLES = DeferredRegister.create(Registries.PARTICLE_TYPE, PandoraMC.MODID);
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> SPORE = PARTICLES.register("spore", () -> new SimpleParticleType(false));

    private Flore() {}
}
