package fr.pandoramc.mob.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import fr.pandoramc.flore.Flore;
import fr.pandoramc.mob.Corps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

/** Une mouche autour d'une carcasse : elle vole en zigzag, se pose un instant, et s'écarte quand quelqu'un approche. */
public final class Mouche extends TextureSheetParticle {
    /** Elles arrivent au bout d'une demi-minute, puis une de plus toutes les dix secondes ; on les voit jusqu'à cette distance. */
    private static final int ARRIVE = 600, ENCORE = 200, PORTEE = 28;
    private static SpriteSet images;
    private static final Map<Integer, List<Mouche>> MOUCHES = new HashMap<>();

    private final LivingEntity corps;
    private double bx, by, bz;
    private int change, posee;
    private boolean part;

    private Mouche(ClientLevel level, LivingEntity corps, double x, double y, double z) {
        super(level, x, y, z);
        this.corps = corps;
        lifetime = 300 + random.nextInt(500);
        quadSize = 0.065F + 0.025F * random.nextFloat();
        gravity = 0;
        hasPhysics = false;
        setSize(0.02F, 0.02F);
        xd = yd = zd = 0;
        setSprite(images.get(0, 1));
        vise();
    }

    /** Un nouvel endroit au-dessus du corps, ou sur lui. */
    private void vise() {
        double r = corps.getBbWidth() * 0.55 + 0.1;
        boolean pose = !part && random.nextInt(4) == 0;
        bx = corps.getX() + (random.nextDouble() * 2 - 1) * r;
        bz = corps.getZ() + (random.nextDouble() * 2 - 1) * r;
        by = corps.getY() + (pose ? 0.06 + 0.02 * random.nextDouble() : 0.15 + random.nextDouble() * (0.3 + corps.getBbHeight() * 0.7));
        change = pose ? 30 : 6 + random.nextInt(16);
        posee = pose ? -1 : 0;
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (age++ >= lifetime && !part) part();
        if (corps.isRemoved() && !part) part();
        if (part && age > lifetime) {
            remove();
            return;
        }
        if (posee > 0) {
            // Posée : elle ne bouge plus, sauf si on s'approche.
            setSprite(images.get(1, 1));
            if (--posee == 0 || level.getNearestPlayer(x, y, z, 1.2, false) != null) {
                posee = 0;
                vise();
            }
            return;
        }
        setSprite(images.get(age % 2, 1));
        if (!part && --change <= 0) vise();
        double dx = bx - x, dy = by - y, dz = bz - z, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (posee < 0 && d < 0.04) {
            posee = 20 + random.nextInt(50);
            xd = yd = zd = 0;
            return;
        }
        double k = posee < 0 ? 0.09 : 0.016 / Math.max(0.25, d), f = posee < 0 ? 0.55 : 0.86, s = posee < 0 ? 0.004 : 0.035;
        xd = xd * f + dx * k + (random.nextDouble() - 0.5) * s;
        yd = yd * f + dy * k + (random.nextDouble() - 0.5) * s;
        zd = zd * f + dz * k + (random.nextDouble() - 0.5) * s;
        x += xd;
        y += yd;
        z += zd;
        setPos(x, y, z);
        if (part) alpha = Mth.clamp((lifetime - age) / 15F, 0, 1);
    }

    /** Elle s'envole et disparaît. */
    private void part() {
        part = true;
        posee = 0;
        lifetime = age + 30;
        bx = x + (random.nextDouble() - 0.5) * 6;
        by = y + 2;
        bz = z + (random.nextDouble() - 0.5) * 6;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public static void register(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(Flore.MOUCHE.get(), set -> {
            images = set;
            return (type, level, x, y, z, dx, dy, dz) -> null;
        });
    }

    /** Combien de mouches il faut autour de ce corps : peu sur des os, moins la nuit, aucune sous la pluie. */
    private static int nombre(ClientLevel level, LivingEntity e) {
        if (e.deathTime < ARRIVE || !Corps.handles(e) || !Corps.decoupable(e) || level.isRainingAt(e.blockPosition().above())) return 0;
        float gros = Mth.clamp(0.35F + e.getBbWidth() * 0.6F, 0.4F, 1.3F);
        int n = Math.round(Math.min(12, 2 + (e.deathTime - ARRIVE) / ENCORE) * gros);
        if (PeauClient.vide(e.getId())) n = Math.min(n, Math.round(6 * gros));
        // Côté client, seule l'heure dit s'il fait nuit.
        long heure = level.getDayTime() % 24000;
        return Math.max(1, heure > 13000 && heure < 23000 ? n / 3 : n);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || images == null) {
            MOUCHES.clear();
            return;
        }
        if (mc.isPaused() || mc.level.getGameTime() % 10 != 0) return;
        ParticleStatus reglage = mc.options.particles().get();
        MOUCHES.values().forEach(l -> l.removeIf(m -> !m.isAlive() || m.level != mc.level));
        MOUCHES.values().removeIf(List::isEmpty);
        if (reglage == ParticleStatus.MINIMAL) return;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity corps) || e instanceof Player || corps.deathTime < ARRIVE || e.distanceToSqr(mc.player) > PORTEE * PORTEE) continue;
            int n = nombre(mc.level, corps);
            if (reglage == ParticleStatus.DECREASED) n = (n + 1) / 2;
            List<Mouche> la = MOUCHES.computeIfAbsent(corps.getId(), k -> new ArrayList<>());
            // Deux à la fois au plus : elles arrivent de côté, une par une.
            for (int i = 0; i < 2 && la.size() < n; i++) {
                double a = mc.level.random.nextDouble() * Math.PI * 2;
                Mouche m = new Mouche(mc.level, corps, corps.getX() + Math.cos(a) * 1.6, corps.getY() + 0.5 + mc.level.random.nextDouble(), corps.getZ() + Math.sin(a) * 1.6);
                la.add(m);
                mc.particleEngine.add(m);
            }
            for (int i = n; i < la.size(); i++) if (!la.get(i).part) la.get(i).part();
            // Un bourdonnement discret, tout près.
            if (la.size() > 2 && mc.level.getGameTime() % 60 == 0 && e.distanceToSqr(mc.player) < 36)
                mc.level.playLocalSound(corps.getX(), corps.getY() + 0.4, corps.getZ(), SoundEvents.BEE_LOOP, SoundSource.AMBIENT, 0.05F + 0.01F * la.size(), 1.8F, false);
        }
    }
}
