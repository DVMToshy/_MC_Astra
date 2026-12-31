package fr.pandoramc.rendu.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.joml.Matrix4f;
import org.joml.Vector4f;

import fr.pandoramc.lumiere.client.LumiereClient;
import fr.pandoramc.rendu.RenduReglages;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Ce que le rendu réaliste (pack « PandoraMC », dessiné par Iris) reçoit du mod à chaque image : les réglages de l'ambiance,
 * qui glissent en douceur vers leur nouvelle valeur, la hauteur du sol autour du joueur, et les lumières proches pour leurs halos dans la brume.
 */
public final class RenduClient {
    public static final int LUMIERES = 10, FAISCEAUX = 3;
    /** Au-delà, une lumière n'a plus de halo. */
    private static final int PORTEE = 28;
    private static final float[][] TEINTES = {{1, 1, 1}, {0.72F, 0.90F, 1.25F}, {0.80F, 1.10F, 0.70F}, {1.25F, 0.98F, 0.62F}};

    private record Source(Vec3 pos, float force) {}

    /** Réglages essayés dans le menu, pas encore donnés au serveur ; null = ceux du serveur. */
    private static Map<String, Integer> essai;
    private static final float[] valeurs = new float[24], avant = new float[24], cible = new float[24];
    private static List<Source> sources = List.of();
    private static final int POINTS = 8, PAS = 8;
    private static float[] sol = new float[POINTS * POINTS];
    private static int solX, solZ;
    private static ClientLevel monde;
    private static int ticks;

    private RenduClient() {}

    public static void essayer(Map<String, Integer> reglages) {
        essai = reglages;
    }

    private static Map<String, Integer> reglages = RenduReglages.copie();

    public static boolean neige() {
        int m = reglages.get("meteo");
        return m == RenduReglages.NEIGE || m == RenduReglages.TEMPETE;
    }

    static boolean tempete() {
        return reglages.get("meteo") == RenduReglages.TEMPETE;
    }

    static float reglage(String id) {
        return reglages.get(id) / 100F;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getOverlay() == null) RenduPack.relire();
        if (mc.level == null || mc.player == null) {
            monde = null;
            sources = List.of();
            return;
        }
        reglages = essai != null ? essai : RenduReglages.copie();
        viser(mc);
        boolean arrive = monde != mc.level;
        monde = mc.level;
        System.arraycopy(valeurs, 0, avant, 0, valeurs.length);
        for (int i = 0; i < valeurs.length; i++) {
            // La neige met du temps à couvrir le sol et à fondre, sauf quand on vient d'arriver.
            if (i == 13 && !arrive && essai == null) valeurs[i] = Mth.approach(valeurs[i], cible[i], 1F / 700);
            else valeurs[i] = arrive ? cible[i] : Mth.lerp(0.12F, valeurs[i], cible[i]);
        }
        if (arrive) System.arraycopy(valeurs, 0, avant, 0, valeurs.length);
        if (ticks++ % 20 == 0 || arrive) sources = chercher(mc);
        if (ticks % 5 == 0 || arrive) releverSol(mc);
    }

    private static void viser(Minecraft mc) {
        boolean neige = neige();
        float[] t = TEINTES[reglages.get("teinte")];
        float[] v = {
                reglages.get("brume") * reglage("force"), reglages.get("hauteur"), reglage("nappes"), reglage("derive"),
                reglage("matin"), reglage("jour"), reglage("nuit"), reglage("halos"),
                t[0], t[1], t[2], 0,
                neige ? 1 : 0, reglages.get("sol") == 1 && neige || reglages.get("toujours") == 1 ? reglage("couche") : 0, reglage("vent"), tempete() ? 1 : 0,
                reglage("nuages"), reglage("etoiles"), reglage("clarte"), reglage("ombres"),
                reglage("rayons"), reglage("feux"), reglage("couleurs"), reglage("contraste")};
        System.arraycopy(v, 0, cible, 0, v.length);
    }

    /** Relève la hauteur du sol autour du joueur, un point tous les 8 blocs, toujours aux mêmes endroits du monde. */
    private static void releverSol(Minecraft mc) {
        BlockPos p = mc.gameRenderer.getMainCamera().getBlockPosition();
        int x0 = (Math.floorDiv(p.getX() + 4, PAS) - POINTS / 2) * PAS, z0 = (Math.floorDiv(p.getZ() + 4, PAS) - POINTS / 2) * PAS;
        float[] h = new float[POINTS * POINTS];
        for (int x = 0; x < POINTS; x++) for (int z = 0; z < POINTS; z++) {
            float somme = 0;
            // L'eau compte comme le sol. Pas encore chargé, ou vide : la hauteur du joueur. (Ne pas prendre getSeaLevel : 63 même en monde plat.)
            for (int k = 0; k < 4; k++) {
                int y = hauteurSol(mc.level, x0 + x * PAS + (k & 1) * 4 - 2, z0 + z * PAS + (k >> 1) * 4 - 2);
                somme += y > mc.level.getMinBuildHeight() ? y : p.getY() - 2;
            }
            h[x * POINTS + z] = somme / 4;
        }
        solX = x0;
        solZ = z0;
        sol = h;
    }

    /** Dessus du sol, sans les arbres. (La carte MOTION_BLOCKING_NO_LEAVES n'est jamais envoyée au joueur : elle est vide ici.) */
    private static int hauteurSol(ClientLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), bas = Math.max(level.getMinBuildHeight(), y - 40);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, y - 1, z);
        for (; pos.getY() > bas; pos.move(0, -1, 0)) {
            var bloc = level.getBlockState(pos);
            if (!bloc.getFluidState().isEmpty() || bloc.blocksMotion() && !bloc.is(BlockTags.LEAVES) && !bloc.is(BlockTags.LOGS)) return pos.getY() + 1;
        }
        return y;
    }

    /** Blocs qui éclairent autour du joueur ; ceux qui se touchent comptent pour un seul. */
    private static List<Source> chercher(Minecraft mc) {
        Vec3 oeil = mc.gameRenderer.getMainCamera().getPosition();
        BlockPos c = BlockPos.containing(oeil);
        List<Source> out = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int sx = SectionPos.blockToSectionCoord(c.getX() - PORTEE); sx <= SectionPos.blockToSectionCoord(c.getX() + PORTEE); sx++)
            for (int sz = SectionPos.blockToSectionCoord(c.getZ() - PORTEE); sz <= SectionPos.blockToSectionCoord(c.getZ() + PORTEE); sz++) {
                LevelChunk chunk = mc.level.getChunkSource().getChunkNow(sx, sz);
                if (chunk == null) continue;
                for (int sy = SectionPos.blockToSectionCoord(c.getY() - 16); sy <= SectionPos.blockToSectionCoord(c.getY() + 16); sy++) {
                    int i = mc.level.getSectionIndexFromSectionY(sy);
                    if (i < 0 || i >= chunk.getSectionsCount()) continue;
                    LevelChunkSection s = chunk.getSection(i);
                    if (s.hasOnlyAir() || !s.maybeHas(RenduClient::eclaire)) continue;
                    for (int n = 0; n < 4096; n++) {
                        BlockState b = s.getBlockState(n & 15, n >> 8, n >> 4 & 15);
                        if (!eclaire(b)) continue;
                        pos.set((sx << 4) + (n & 15), (sy << 4) + (n >> 8), (sz << 4) + (n >> 4 & 15));
                        Vec3 v = Vec3.atCenterOf(pos);
                        if (v.distanceToSqr(oeil) < PORTEE * PORTEE) out.add(new Source(v, b.getLightEmission(mc.level, pos) / 15F));
                    }
                }
            }
        out.sort(Comparator.comparingDouble(s -> s.pos.distanceToSqr(oeil)));
        List<Source> gardees = new ArrayList<>();
        for (Source s : out) {
            if (gardees.size() == LUMIERES) break;
            if (gardees.stream().noneMatch(g -> g.pos.distanceToSqr(s.pos) < 4)) gardees.add(s);
        }
        return gardees;
    }

    private static boolean eclaire(BlockState b) {
        return b.getLightEmission() >= 7 && b.getFluidState().isEmpty();
    }

    // ---------------------------------------------------------------- lu par le rendu, à chaque image

    private static Vec3 camera() {
        return Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
    }

    /** Quatre réglages d'un coup ; voir {@link #viser} pour l'ordre. */
    public static Vector4f groupe(int n) {
        float f = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        int i = n * 4;
        return new Vector4f(Mth.lerp(f, avant[i], valeurs[i]), Mth.lerp(f, avant[i + 1], valeurs[i + 1]), Mth.lerp(f, avant[i + 2], valeurs[i + 2]),
                Mth.lerp(f, avant[i + 3], valeurs[i + 3]));
    }

    /** Un quart de la carte du sol (4 × 4 points), hauteurs par rapport à l'oeil. */
    public static Matrix4f sols(int quart) {
        float y = (float) camera().y;
        int bx = quart / 2 * 4, bz = quart % 2 * 4;
        Matrix4f m = new Matrix4f();
        for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) m.set(x, z, sol[(bx + x) * POINTS + bz + z] - y);
        return m;
    }

    /** Coin de la carte du sol par rapport à l'oeil. */
    public static Vector4f coin() {
        Vec3 c = camera();
        return new Vector4f((float) (solX - c.x), (float) (solZ - c.z), 0, 0);
    }

    /** Lumière numéro n : où elle est par rapport à l'oeil, et sa force (0 = aucune). */
    public static Vector4f lumiere(int n) {
        List<Source> l = sources;
        if (n >= l.size()) return new Vector4f(0, 0, 0, 0);
        Source s = l.get(n);
        Vec3 d = s.pos.subtract(camera());
        float loin = (float) Mth.clamp((PORTEE - d.length()) / 8, 0, 1);
        return new Vector4f((float) d.x, (float) d.y, (float) d.z, s.force * loin);
    }

    /** Faisceau de lampe numéro n : départ et longueur (0 = aucun). */
    public static Vector4f faisceau(int n) {
        LumiereClient.Faisceau f = faisceauOuNull(n);
        if (f == null) return new Vector4f(0, 0, 0, 0);
        Vec3 d = f.depart().subtract(camera());
        return new Vector4f((float) d.x, (float) d.y, (float) d.z, f.longueur());
    }

    public static Vector4f direction(int n) {
        LumiereClient.Faisceau f = faisceauOuNull(n);
        return f == null ? new Vector4f(0, 0, 0, 0) : new Vector4f((float) f.vers().x, (float) f.vers().y, (float) f.vers().z, f.force());
    }

    private static LumiereClient.Faisceau faisceauOuNull(int n) {
        List<LumiereClient.Faisceau> l = LumiereClient.faisceaux(Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        return n < l.size() ? l.get(n) : null;
    }
}
