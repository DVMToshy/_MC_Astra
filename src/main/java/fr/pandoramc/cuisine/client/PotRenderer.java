package fr.pandoramc.cuisine.client;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ContentItems;
import fr.pandoramc.cuisine.PotBlock;
import fr.pandoramc.cuisine.PotBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ModelEvent;

/**
 * Dessine le contenu de la marmite ou de la poêle.
 * Marmite : les ingrédients disparaissent dedans, puis le plat monte petit à petit pendant la cuisson
 * et baisse à chaque bol servi. Poêle : les ingrédients flottent, fondent, et le plat apparaît dans la poêle.
 */
public class PotRenderer implements BlockEntityRenderer<PotBlockEntity> {
    private static final Direction[] SIDES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, null};
    /** Modèles « plat dans l'ustensile » (content/cuisson), par nom : ex. chili_con_carne_marmite. */
    private static final Set<String> MODELS = new HashSet<>();
    /** Repères des modèles de cuisson : centre x, z, niveau du contenu, fond, rayon intérieur (en pixels). */
    private static final float[] MARMITE = {7.67f, 7.5f, 5.6f, 0.2f, 4.2f};
    private static final float[] POELE = {4.97f, 7.5f, 1.0f, 1.0f, 4.2f};   // posé sur l'huile, le fond visible
    /** Modèle « marmite » servi dans une poêle : seule la couche du dessus (y 4,2 à 5) est posée au fond de la poêle. */
    private static final float[] MARMITE_EN_POELE = {7.67f, 7.5f, 5.0f, 4.2f, 4.2f};

    /**
     * Repère du modèle vraiment dessiné. Un plat sans modèle pour cet ustensile prend celui de l'autre :
     * il faut alors le recentrer d'après son propre modèle, sinon il sort de l'ustensile.
     */
    static float[] refFor(String model, boolean liquid) {
        if (model.endsWith("_poele")) return POELE;
        return liquid ? MARMITE : MARMITE_EN_POELE;
    }

    /** Second modèle d'un plat : ses morceaux, posés sur la sauce, qui tournent quand on touille. */
    private static final String TOP = "_dessus";
    /** Poêle : les morceaux sont en trois groupes, qui arrivent puis sautent chacun à leur tour. */
    private static final String[] GROUPS = {TOP, "_saut1", "_saut2"};
    private static final double TOP_DISTANCE = 32;

    private static boolean hasTop(String model) {
        return MODELS.contains(model + TOP);
    }

    /** Ce plat a un modèle en morceaux fait pour la poêle. */
    static boolean hasPanTop(ItemStack dish) {
        String name = modelFor(dish, false);
        return name != null && name.endsWith("_poele") && hasTop(name);
    }

    /** Ce plat a des morceaux en 3D qui peuvent tourner dans la marmite. */
    static boolean hasTop(ItemStack dish, boolean liquid) {
        String name = modelFor(dish, liquid);
        return name != null && hasTop(name);
    }

    private static void turn(PoseStack pose, float[] ref, float degrees) {
        pose.translate(ref[0] / 16f, 0, ref[1] / 16f);
        pose.mulPose(Axis.YP.rotationDegrees(degrees));
        pose.translate(-ref[0] / 16f, 0, -ref[1] / 16f);
    }

    /** Couleur de la sauce, pour les bulles et les gouttes du mini-jeu. */
    static int sauce(ItemStack dish) {
        return switch (BuiltInRegistries.ITEM.getKey(dish.getItem()).getPath()) {
            case "chili_con_carne" -> 0x8E3A1C;
            case "ragout_de_viande" -> 0x8A5228;
            case "bol_de_ragout" -> 0x9A6430;
            case "civet_de_mulot" -> 0x6A2A34;
            case "ragout_du_boucher" -> 0x96402A;
            case "soupe_de_legumes" -> 0xE8A048;
            case "ramen" -> 0xD8A24A;
            case "mac_and_cheese", "tartiflette" -> 0xF4B434;
            case "puree_maison" -> 0xF2E2B4;
            case "hachis_parmentier" -> 0xDCA850;
            case "compote_de_pommes" -> 0xE0AC54;
            case "bol_de_riz" -> 0xF2EEE2;
            case "bol_de_pate" -> 0xE6C064;
            case "soupe_d_orties" -> 0x5C9A34;
            case "soupe_de_champignons_des_bois" -> 0xC8A878;
            case "bouillon_d_os" -> 0xDDB858;
            case "potee_de_sanglier" -> 0x8A5228;
            case "civet_de_lievre" -> 0x6A2A34;
            case "daube_de_cerf" -> 0x5A3018;
            case "ragout_de_castor" -> 0x9A5A24;
            case "cassoulet_de_fortune" -> 0xC46A30;
            case "chili_du_bunker" -> 0x8E3A1C;
            case "soupe_de_lentilles" -> 0x8C5C1E;
            case "veloute_de_mais" -> 0xF0C040;
            case "riz_aux_pois_chiches" -> 0xF0E0B4;
            case "bouillie_de_glands" -> 0x9A6838;
            case "compote_de_mures" -> 0x6A2468;
            case "pates_au_thon" -> 0xD65428;
            case "soupe_du_pecheur" -> 0xA4B084;
            case "navarin_de_mouton" -> 0xA8582A;
            case "curry_de_mouton" -> 0xD8901C;
            case "poule_au_pot" -> 0xDDB858;
            case "boeuf_aux_raisins" -> 0x511C2A;
            case "soupe_a_l_oignon" -> 0xBE8428;
            case "pot_au_feu" -> 0xC08632;
            case "petit_sale_aux_lentilles" -> 0x8C5C1E;
            case "blanquette_de_dinde" -> 0xE6D2A8;
            case "cerf_du_reveillon" -> 0x642028;
            case "tisane_d_ortie" -> 0xA2B034;
            case "tisane_de_coquelicot" -> 0xD8788A;
            case "cafe_de_glands" -> 0x341A0C;
            case "chocolat_chaud" -> 0x70381C;
            case "raisin_chaud_aux_epices" -> 0x601436;
            case "riz_au_lait" -> 0xF0E4C4;
            case "confiture_de_fraises" -> 0xBC1A20;
            default -> 0xD65428;
        };
    }

    /** Pose le modèle : centré en (x, z), son fond au fond de l'ustensile, son dessus au niveau surface (pixels) quand level = 1. */
    private static void place(PoseStack pose, float[] ref, float x, float z, float surface, float s, float level) {
        pose.translate(x / 16f, (surface - (ref[2] - ref[3]) * s) / 16f, z / 16f);
        pose.scale(s, s * level, s);
        pose.translate(-ref[0] / 16f, -ref[3] / 16f, -ref[1] / 16f);
    }

    private final ItemRenderer items;
    private final RandomSource random = RandomSource.create();

    public PotRenderer(BlockEntityRendererProvider.Context context) {
        this.items = context.getItemRenderer();
    }

    public static void registerModels(ModelEvent.RegisterAdditional event) {
        MODELS.clear();
        try (InputStream in = ContentItems.class.getResourceAsStream("cuisson.json")) {
            if (in != null) {
                for (JsonElement e : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray()) {
                    MODELS.add(e.getAsString());
                }
            }
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : modèles de cuisson illisibles", e);
        }
        for (String name : MODELS) {
            event.register(ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "cuisson/" + name)));
        }
    }

    /** Le modèle du plat pour cet ustensile (sinon celui de l'autre ustensile), ou null. */
    static String modelFor(ItemStack result, boolean liquid) {
        if (result.isEmpty()) return null;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(result.getItem());
        if (!PandoraMC.MODID.equals(id.getNamespace())) return null;
        String a = id.getPath() + (liquid ? "_marmite" : "_poele");
        String b = id.getPath() + (liquid ? "_poele" : "_marmite");
        if (MODELS.contains(a)) return a;
        return MODELS.contains(b) ? b : null;
    }

    @Override
    public void render(PotBlockEntity pot, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        PotBlock.Spec spec = pot.spec();
        List<ItemStack> list = pot.items();
        if (spec == null || (list.isEmpty() && !pot.cooking())) return;
        float t = pot.progress(partialTick);
        boolean done = pot.done();
        long time = pot.getLevel() == null ? 0 : pot.getLevel().getGameTime();
        int quarter = (pot.getBlockState().getValue(PotBlock.FACING).get2DDataValue() + 2) % 4;
        float yRot = 90f * quarter;
        String modelName = pot.cooking() && !spec.board() ? modelFor(pot.dish(), spec.liquid()) : null;

        // Dans la marmite, les ingrédients disparaissent dans le fond : on ne les dessine pas.
        int n = done || spec.liquid() ? 0 : list.size();
        float fade = pot.cooking() ? Math.min(1f, t * 1.2f) : 0f;
        float smooth = fade * fade * (3f - 2f * fade);
        float[] tint = pot.cooking() ? new float[] {1f - 0.35f * t, 1f - 0.5f * t, 1f - 0.6f * t} : null;
        float r = spec.radius() / 16f;
        float size = n == 1 ? r * 1.4f : n <= 3 ? r * 1.0f : r * 0.8f;
        float ring = n == 1 ? 0f : r * 0.5f;
        for (int i = 0; i < n; i++) {
            float tt = time + partialTick;
            float k = spec.board() ? 0f : (pot.cooking() ? 1f : 0.5f) * 0.6f;   // sur la planche, rien ne bouge
            double a = Math.PI * 2 * i / n + 0.4 + tt * 0.012 * k;
            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-yRot));
            pose.translate(-0.5, 0, -0.5);
            pose.translate(spec.x() / 16f + Math.cos(a) * ring, spec.height() / 16f + 0.003f + i * 0.004f, spec.z() / 16f + Math.sin(a) * ring);
            double bob = Math.sin(tt * 0.18 + i * 1.7) * 0.012 + Math.max(0, Math.sin(tt * 0.9 + i * 2.3)) * 0.008 * (pot.cooking() ? 1 : 0);
            pose.translate(0, (0.012 + bob) * k, 0);
            pose.mulPose(Axis.YP.rotationDegrees(i * 137.5f + 20f + tt * (i % 2 == 0 ? 1.6f : -1.3f) * k));
            pose.mulPose(Axis.XP.rotationDegrees((float) Math.sin(tt * 0.13 + i) * 7f * k));
            pose.mulPose(Axis.ZP.rotationDegrees((float) Math.cos(tt * 0.11 + i * 1.3) * 7f * k));
            GrillRenderer.draw(items, list.get(i), pose, buffers, light, overlay, size, size, 1f, 1f - smooth, tint, i);
            pose.popPose();
        }
        if (!pot.cooking()) return;

        if (modelName != null) {
            float level = Math.max(0.03f, pot.level(partialTick));
            float[] ref = refFor(modelName, spec.liquid());
            float s = spec.radius() / ref[4];
            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-yRot));
            pose.translate(-0.5, 0, -0.5);
            // Le fond du plat posé au fond de l'ustensile, centré dessus ; il « monte » en grandissant vers le haut.
            place(pose, ref, spec.x(), spec.z(), spec.height(), s, level);
            // Il crame : le plat noircit petit à petit, puis devient tout noir.
            float dark = pot.burnt() ? 0.8f : pot.scorching() * 0.45f;
            if (pot.getLevel() != null) {
                drawModel(pot.getLevel(), modelName, quarter, pose, buffers, light, overlay, 1f - dark);
                // Les morceaux tournent doucement pendant la cuisson. De très loin on ne les voit pas : on ne les dessine pas.
                var eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
                boolean near = pot.getBlockPos().distToCenterSqr(eye) < TOP_DISTANCE * TOP_DISTANCE;
                if (near && modelName.endsWith("_poele")) {
                    // Dans la poêle, les morceaux dorent et gonflent un groupe après l'autre, ceux du dessous d'abord.
                    for (int k = 0; k < GROUPS.length; k++) {
                        float grow = Math.min(1f, (level - (2 - k) * 0.15f) / 0.7f);
                        if (grow <= 0f || !MODELS.contains(modelName + GROUPS[k])) continue;
                        pose.pushPose();
                        place(pose, ref, ref[0], ref[1], ref[3], 1f, Math.max(0.2f, grow) / level);
                        drawModel(pot.getLevel(), modelName + GROUPS[k], quarter, pose, buffers, light, overlay, 1f - dark);
                        pose.popPose();
                    }
                } else if (near && hasTop(modelName)) {
                    turn(pose, ref, pot.progress(partialTick) * 90f);
                    drawModel(pot.getLevel(), modelName + TOP, quarter, pose, buffers, light, overlay, 1f - dark);
                }
            }
            pose.popPose();
        } else if (smooth > 0.01f) {
            // Pas de modèle de cuisson pour ce plat : l'objet du plat apparaît au milieu.
            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-yRot));
            pose.translate(-0.5, 0, -0.5);
            float tt = time + partialTick;
            float mv = spec.board() ? 0f : 1f;   // sur la planche, le plat ne bouge pas
            pose.translate(spec.x() / 16f, spec.height() / 16f + 0.003f + 0.03f * mv + Math.sin(tt * 0.15) * 0.01 * mv, spec.z() / 16f);
            pose.mulPose(Axis.YP.rotationDegrees(tt * 1.2f * mv));
            float dk = pot.burnt() ? 1f : 1f - pot.scorching() * 0.45f;
            GrillRenderer.draw(items, pot.result(), pose, buffers, light, overlay, r * 1.5f, r * 1.5f, 1f, smooth,
                    dk >= 1f ? null : new float[] {dk, dk, dk}, 99);
            pose.popPose();
        }
    }

    /**
     * Le plat dans une marmite seule (modèle « marmite », vue du mini-jeu) : posé au fond, monté jusqu'à level (0 à 1).
     * swirl : de combien de degrés la cuillère a fait tourner les morceaux. La pose est celle du bloc (0 à 1).
     */
    public static void drawDish(Level level, ItemStack dish, boolean liquid, float fill, float swirl, PoseStack pose, MultiBufferSource buffers,
                                int light, int overlay) {
        String name = modelFor(dish, liquid);
        if (name == null || level == null) return;
        float[] box = liquid ? MARMITE : POELE;
        pose.pushPose();
        float[] ref = refFor(name, liquid);
        place(pose, ref, box[0], box[1], box[2], 1f, Math.max(0.03f, fill));
        drawModel(level, name, 0, pose, buffers, light, overlay, 1f);
        if (hasTop(name)) {
            turn(pose, ref, -swirl);
            drawModel(level, name + TOP, 0, pose, buffers, light, overlay, 1f);
        }
        pose.popPose();
    }

    /** Le plat dans une poêle seule (vue du mini-jeu) : jump va de 1 à 0, les groupes de morceaux sautent
     * l'un après l'autre. Celui du dessus part le premier, monte le plus haut et retombe le dernier : rien ne se traverse. */
    static void drawPanDish(Level level, ItemStack dish, float jump, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        String name = modelFor(dish, false);
        if (name == null || level == null) return;
        drawModel(level, name, 0, pose, buffers, light, overlay, 1f);
        float p = 1f - Math.max(0f, jump);
        for (int k = 0; k < GROUPS.length; k++) {
            if (!MODELS.contains(name + GROUPS[k])) continue;
            float q = Math.clamp((p - k * 0.12f) / (1f - k * 0.24f), 0f, 1f);
            pose.pushPose();
            pose.translate(POELE[0] / 16f, POELE[2] / 16f + (float) Math.sin(q * Math.PI) * (3.6f - k * 0.7f) / 16f, POELE[1] / 16f);
            pose.mulPose(Axis.ZP.rotationDegrees((float) Math.sin(q * Math.PI * 2) * 9f));
            pose.translate(-POELE[0] / 16f, -POELE[2] / 16f, -POELE[1] / 16f);
            drawModel(level, name + GROUPS[k], 0, pose, buffers, light, overlay, 1f);
            pose.popPose();
        }
    }

    /** Hauteur (en blocs) du dessus du plat dans une marmite (ou poêle) seule, rempli à level (0 à 1). */
    public static float dishTop(ItemStack dish, boolean liquid, float fill) {
        float[] box = liquid ? MARMITE : POELE;
        String name = modelFor(dish, liquid);
        float[] ref = name == null ? box : refFor(name, liquid);
        float depth = ref[2] - ref[3];
        return (box[2] - depth + depth * Math.max(0.03f, fill)) / 16f;
    }

    private static final RandomSource MODEL_RANDOM = RandomSource.create();

    /** Le modèle de cet aliment fait pour la grille du grill (content/cuisson/<item>_grill), ou null. */
    static String grillModel(ItemStack stack) {
        if (stack.isEmpty()) return null;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        String name = switch (id) {
            case "boeuf_cru" -> "beef";
            case "cotelette_de_porc_crue" -> "porkchop";
            case "poulet_cru" -> "chicken";
            default -> id;
        } + "_grill";
        return MODELS.contains(name) ? name : null;
    }

    /** Le modèle cuit qui va avec ce modèle cru (pour une cuisson ratée : le même, noirci). */
    static String grillCooked(String raw) {
        if (raw == null) return null;
        String id = raw.substring(0, raw.length() - "_grill".length());
        for (String cooked : new String[] {"cooked_" + id, id + "_cuite", id + "_grillee", "baked_" + id, "dried_" + id,
                id.replace("_crue", "_cuite"), id.replace("_cru", "_cuit")}) {
            if (!cooked.equals(id) && MODELS.contains(cooked + "_grill")) return cooked + "_grill";
        }
        return raw;
    }

    static boolean has(String name) {
        return MODELS.contains(name);
    }

    private static void drawModel(Level level, String name, int quarter, PoseStack pose, MultiBufferSource buffers, int light, int overlay, float bright) {
        drawModel(level, name, quarter, pose, buffers, light, overlay, bright, bright, bright);
    }

    static void drawModel(Level level, String name, int quarter, PoseStack pose, MultiBufferSource buffers, int light, int overlay, float r, float g, float b) {
        BakedModel model = Minecraft.getInstance().getModelManager()
                .getModel(ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "cuisson/" + name)));
        VertexConsumer consumer = buffers.getBuffer(RenderType.cutout());
        PoseStack.Pose last = pose.last();
        RandomSource random = MODEL_RANDOM;
        for (Direction side : SIDES) {
            random.setSeed(42L);
            for (BakedQuad quad : model.getQuads(null, side, random)) {
                Direction world = quad.getDirection();
                if (world.getAxis().isHorizontal()) for (int i = 0; i < quarter; i++) world = world.getClockWise();
                float shade = level.getShade(world, quad.isShade());
                consumer.putBulkData(last, quad, shade * r, shade * g, shade * b, 1f, light, overlay);
            }
        }
    }
}
