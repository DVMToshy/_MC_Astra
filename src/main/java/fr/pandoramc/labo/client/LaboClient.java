package fr.pandoramc.labo.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3f;

import fr.pandoramc.labo.Effet;
import fr.pandoramc.labo.Labo;
import fr.pandoramc.labo.LaboBlockEntity;
import fr.pandoramc.labo.LaboItem;
import fr.pandoramc.labo.Nappes;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

/** Côté client du labo : mini-jeux, gestes des autres, flaques et fumées, particules, teinte des produits. */
public final class LaboClient {
    private record Nappe(Vec3 centre, int sorte, long fin) {}

    private static final List<Nappe> NAPPES = new ArrayList<>();

    private LaboClient() {}

    public static void init() {
        Labo.ouvreur = LaboScreen::open;
        Labo.spectateur = LaboClient::voir;
        Labo.nappeur = p -> NAPPES.add(new Nappe(Vec3.atCenterOf(p.pos()), p.sorte(), Util.getMillis() + p.ticks() * 50L));
        Labo.ambiance = LaboClient::ambiance;
        Labo.coupeur = () -> {
            if (Minecraft.getInstance().screen instanceof LaboScreen s) s.coupure();
        };
        fr.pandoramc.guide.client.GuideScreen.dessin("labo.cuve", 58, LaboClient::couleursCuve);
    }

    /** Guide du labo : le passage des couleurs de la cuve, et où s'arrêter pour chaque effet. */
    private static void couleursCuve(fr.pandoramc.guide.client.GuideScreen s, net.minecraft.client.gui.GuiGraphics g, int x, int y, int w) {
        for (int i = 0; i < w; i++) g.fill(x + i, y + 22, x + i + 1, y + 32, 0xFF000000 | Effet.tourbillon(i / (float) w));
        g.renderOutline(x - 1, y + 21, w + 2, 12, 0xFF2C2621);
        List<Effet> tous = java.util.Arrays.stream(Effet.values()).filter(Effet::actif).sorted(java.util.Comparator.comparing(Effet::place)).toList();
        for (int i = 0; i < tous.size(); i++) {
            // Une étiquette sur deux passe dessous, sur deux hauteurs, pour que les noms ne se touchent pas.
            Effet e = tous.get(i);
            int cx = x + Math.round(e.place() * w), rang = i / 2 % 2 * 8;
            boolean haut = i % 2 == 0;
            g.fill(cx, haut ? y + 8 + rang : y + 33, cx + 1, haut ? y + 21 : y + 38 + rang, 0xFF6E5A40);
            float demi = 22, tx = Math.clamp(cx, x + demi, x + w - demi);
            s.legende(g, e.nom(), tx, haut ? y + 6 + rang : y + 44 + rang, 44, 0xFF2C2621);
        }
    }

    public static void couleurs(RegisterColorHandlersEvent.Item event) {
        for (String id : LaboItem.IDS) event.register(LaboItem::teinte, Labo.item(id));
    }

    /** Modèle de la pastille selon son motif : 0 étoile, 1 œil, 2 signe de faction. */
    public static void motifs(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> net.minecraft.client.renderer.item.ItemProperties.register(Labo.item(Labo.PASTILLE),
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(fr.pandoramc.PandoraMC.MODID, "motif"), (stack, level, entity, seed) -> {
                    String m = fr.pandoramc.labo.Lot.de(stack).motif();
                    return m.equals("oeil") ? 1 : m.startsWith("signe") ? 2 : 0;
                }));
    }

    private static void voir(Labo.Vue v) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !(level.getBlockEntity(v.pos()) instanceof LaboBlockEntity be)) return;
        if (Minecraft.getInstance().screen instanceof LaboScreen s && s.montre(be.geste)) return;
        LaboBlockEntity.Geste g = be.geste;
        g.joueur = v.etape() == Labo.FINI ? -1 : v.joueur();
        g.etape = v.etape();
        g.butAngle = v.etape() == Labo.FINI ? g.angle : v.angle();
        g.butAvance = v.avance();
        g.butForce = v.force();
        g.recu = Util.getMillis();
    }

    /** Point du modèle (pixels, tourné vers le nord) → dans le monde. */
    private static Vec3 monde(LaboBlockEntity be, float x, float y, float z) {
        double a = (x - 8) / 16, c = (z - 8) / 16;
        double[] r = switch (be.getBlockState().getValue(fr.pandoramc.labo.LaboBlock.FACING)) {
            case EAST -> new double[] {-c, a};
            case SOUTH -> new double[] {-a, -c};
            case WEST -> new double[] {c, -a};
            default -> new double[] {a, c};
        };
        return new Vec3(be.getBlockPos().getX() + 0.5 + r[0], be.getBlockPos().getY() + y / 16, be.getBlockPos().getZ() + 0.5 + r[1]);
    }

    private static void ambiance(LaboBlockEntity be) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        RandomSource r = level.random;
        LaboBlockEntity.Geste g = be.geste;
        boolean marche = g.joueur >= 0 && g.etape == Labo.MARCHE;
        switch (be.machine()) {
            case SECHOIR -> {
                if (be.nombre() > 0 && be.sechage(0) < 1 && r.nextInt(be.souffle() ? 8 : 25) == 0) {
                    Vec3 p = monde(be, 3 + r.nextFloat() * 10, 13, 3 + r.nextFloat() * 10);
                    level.addParticle(poussiere(0x8FB8FF, 0.5F), p.x, p.y, p.z, 0, 0.02, 0);
                }
            }
            case BROYEUR -> {
                if (marche && g.force > 0.2F && r.nextInt(3) == 0) {
                    Vec3 p = monde(be, 6 + r.nextFloat() * 4, 15.5F, 6 + r.nextFloat() * 4);
                    level.addParticle(poussiere(0xA48BFF, 0.6F), p.x, p.y, p.z, 0, 0.03, 0);
                }
            }
            case CUVE -> {
                if (marche && r.nextInt(2) == 0) {
                    Vec3 p = monde(be, 4 + r.nextFloat() * 8, 12.5F, 4 + r.nextFloat() * 8);
                    level.addParticle(poussiere(Effet.tourbillon(g.avance), 0.8F), p.x, p.y, p.z, 0, 0.04, 0);
                }
            }
            case ALAMBIC -> {
                if (be.casse() && r.nextInt(6) == 0) {
                    Vec3 p = monde(be, 2.2F, 14, 8);
                    level.addParticle(ParticleTypes.SMOKE, p.x, p.y, p.z, 0, 0.03, 0);
                }
                if (marche) {
                    if (r.nextInt(3) == 0) {
                        Vec3 p = monde(be, 2.2F, 19, 8.2F);
                        level.addParticle(ParticleTypes.WHITE_SMOKE, p.x, p.y, p.z, (r.nextFloat() - 0.5) * 0.02, 0.04 + 0.06 * g.force, (r.nextFloat() - 0.5) * 0.02);
                    }
                    if (r.nextInt(5) == 0) {
                        Vec3 p = monde(be, -2 + r.nextFloat() * 8, 4.6F, 4 + r.nextFloat() * 8);
                        level.addParticle(ParticleTypes.SMALL_FLAME, p.x, p.y, p.z, 0, 0.004, 0);
                    }
                }
            }
            default -> { }
        }
    }

    static DustParticleOptions poussiere(int rgb, float taille) {
        return new DustParticleOptions(new Vector3f((rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F), taille);
    }

    /** Un objet d'ailleurs sorti du labo montre aussi sa qualité et son effet. */
    @SubscribeEvent
    public static void onInfobulle(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent event) {
        if (event.getItemStack().getItem() instanceof LaboItem) return;
        java.util.List<net.minecraft.network.chat.Component> lignes = new java.util.ArrayList<>();
        LaboItem.decrire(event.getItemStack(), event.getContext().level(), lignes);
        event.getToolTip().addAll(Math.min(1, event.getToolTip().size()), lignes);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.isPaused() || NAPPES.isEmpty()) return;
        long now = Util.getMillis();
        NAPPES.removeIf(n -> n.fin < now);
        RandomSource r = mc.level.random;
        for (Nappe n : NAPPES) {
            double a = r.nextDouble() * Math.PI * 2, d = Math.sqrt(r.nextDouble()) * Nappes.RAYON;
            if (n.sorte == Nappes.FUMEE) {
                for (int i = 0; i < 4; i++) {
                    a += 1.7;
                    mc.level.addParticle(i == 0 ? poussiere(0x7FBF4A, 2.5F) : ParticleTypes.CAMPFIRE_COSY_SMOKE, n.centre.x + Math.cos(a) * d, n.centre.y - 0.3 + r.nextDouble() * 1.6,
                            n.centre.z + Math.sin(a) * d, 0, 0.004, 0);
                }
                continue;
            }
            mc.level.addParticle(poussiere(Effet.tourbillon(r.nextFloat()), 1.4F), n.centre.x + Math.cos(a) * d, n.centre.y - 0.45, n.centre.z + Math.sin(a) * d, 0, 0, 0);
            // Le sol glisse : on garde presque toute sa vitesse.
            Vec3 m = p.getDeltaMovement();
            double v = m.horizontalDistance();
            if (p.onGround() && !p.isSpectator() && p.position().distanceToSqr(n.centre.x, p.getY(), n.centre.z) < Nappes.RAYON * Nappes.RAYON && Math.abs(p.getY() - n.centre.y) < 1.2
                    && v > 0.01 && v < 0.45) p.setDeltaMovement(m.x * 1.7, m.y, m.z * 1.7);
        }
    }

    @SubscribeEvent
    public static void onQuitte(ClientPlayerNetworkEvent.LoggingOut event) {
        NAPPES.clear();
        fr.pandoramc.labo.Trip.VUS.clear();
    }
}
