package fr.pandoramc.lumiere.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.lwjgl.glfw.GLFW;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.mixin.client.BakedOverrideAccessor;
import fr.pandoramc.lumiere.LumiereItem;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Vraie lumière autour de tous ceux qui portent une lumière allumée (le joueur, les autres, les objets jetés au sol).
 * Calculée par chaque client, sans toucher au monde : {@link #ajouter} complète la lumière lue par le jeu quand il dessine
 * les blocs et les entités, et les morceaux de monde concernés sont redessinés quand la source bouge.
 */
public final class LumiereClient {
    private static final KeyMapping FRONTALE = new KeyMapping("key.pandoramc.frontale", GLFW.GLFW_KEY_J, "key.categories.pandoramc");
    /** Au-delà, une lumière ne se voit pas assez pour la calculer. */
    private static final double VUE = 72;
    /** Au-delà, la lampe d'un autre joueur est recalculée un tick sur trois : à cette distance, ça ne se voit pas. */
    private static final double DETAIL = 24;
    private static final Halo[] AUCUN = {};

    /** Ce qu'éclaire un porteur, et d'où : recalculé seulement s'il a bougé. */
    private record Porteur(Vec3 pos, Vec3 regard, List<ItemStack> objets, List<Halo> halos) {}

    private static final Map<Integer, Porteur> PORTEURS = new HashMap<>();
    private static volatile Halo[] halos = AUCUN;
    private static ClientLevel monde;

    private LumiereClient() {}

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener((RegisterKeyMappingsEvent event) -> event.register(FRONTALE));
        modEventBus.addListener((FMLClientSetupEvent event) -> event.enqueueWork(() -> BuiltInRegistries.ITEM.stream()
                .filter(LumiereItem.class::isInstance)
                .forEach(item -> ItemProperties.register(item, ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "allume"),
                        (stack, level, entity, seed) -> LumiereItem.allume(stack) ? 1 : 0))));
        modEventBus.addListener(LumiereClient::sansOmbre);
    }

    /**
     * En main, Minecraft assombrit chaque face selon son orientation, même celles d'une flamme : les faces qui brillent
     * des modèles allumés sont donc toutes tournées « vers le haut », la direction la plus claire.
     */
    private static void sansOmbre(ModelEvent.ModifyBakingResult event) {
        BuiltInRegistries.ITEM.stream().filter(LumiereItem.class::isInstance).forEach(item -> {
            BakedModel eteint = event.getModels().get(ModelResourceLocation.inventory(BuiltInRegistries.ITEM.getKey(item)));
            if (eteint == null) return;
            for (ItemOverrides.BakedOverride autre : eteint.getOverrides().getOverrides()) {
                BakedModel allume = ((BakedOverrideAccessor) (Object) autre).pandoramc$modele();
                if (allume == null) continue;
                try {
                    allume.getQuads(null, null, RandomSource.create()).replaceAll(q -> q.isShade() ? q
                            : new BakedQuad(q.getVertices(), q.getTintIndex(), Direction.UP, q.getSprite(), false, q.hasAmbientOcclusion()));
                } catch (UnsupportedOperationException e) {
                    PandoraMC.LOGGER.warn("PandoraMC : flammes de {} dessinées avec des ombres", item);
                }
            }
        });
    }

    // ---------------------------------------------------------------- lumière lue par le jeu

    /** Lumière d'un bloc (format de Minecraft : 16 crans par niveau) complétée par les lumières portées. */
    public static int ajouter(int lumiere, int x, int y, int z) {
        Halo[] h = halos;
        if (h.length == 0) return lumiere;
        float plus = 0;
        for (Halo halo : h) plus = Math.max(plus, halo.en(x, y, z));
        int bloc = lumiere & 0xFFFF, nouveau = Math.min(240, (int) (plus * 16));
        return nouveau > bloc ? lumiere & 0xFFFF0000 | nouveau : lumiere;
    }

    /** Lumière d'une entité : son objet, son armure… sont lus par niveaux entiers. */
    public static int entite(int lumiere, Entity entity, float partialTick) {
        if (halos.length == 0) return lumiere;
        BlockPos p = BlockPos.containing(entity.getLightProbePosition(partialTick));
        return ajouter(lumiere, p.getX(), p.getY(), p.getZ());
    }

    // ---------------------------------------------------------------- sources

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (FRONTALE.consumeClick()) {
            if (mc.player != null && mc.screen == null && mc.player.getItemBySlot(EquipmentSlot.HEAD).getItem() instanceof LumiereItem.Frontale) {
                PacketDistributor.sendToServer(new LumiereItem.Bascule());
                mc.player.playSound(net.minecraft.sounds.SoundEvents.STONE_BUTTON_CLICK_ON, 0.4F, 1.4F);
            }
        }
        if (mc.level != monde) {
            PORTEURS.clear();
            halos = AUCUN;
            monde = mc.level;
        }
        if (monde == null || mc.isPaused()) return;
        Vec3 oeil = mc.gameRenderer.getMainCamera().getPosition();
        Set<Integer> vus = new HashSet<>();
        List<Halo> change = new ArrayList<>();
        for (Entity e : monde.entitiesForRendering()) {
            List<ItemStack> objets = allumes(e);
            if (objets.isEmpty() || e.isSpectator() || e.distanceToSqr(oeil) > VUE * VUE) continue;
            vus.add(e.getId());
            Porteur avant = PORTEURS.get(e.getId());
            Vec3 pos = e.position(), regard = e.getViewVector(1);
            if (avant != null && e != mc.getCameraEntity() && (monde.getGameTime() + e.getId()) % 3 != 0
                    && e.distanceToSqr(oeil) > DETAIL * DETAIL && memes(avant.objets, objets)) continue;
            boolean bouge = avant == null || !memes(avant.objets, objets) || avant.pos.distanceToSqr(pos) > 0.0025 || avant.regard.dot(regard) < 0.99995;
            if (!bouge && monde.getGameTime() % 10 != e.getId() % 10) continue;   // de temps en temps : une porte a pu s'ouvrir
            List<Halo> neufs = halos(e, objets);
            // Seules les boules qui ont changé font redessiner : tourner la tête ne touche pas à celle qui entoure le porteur.
            List<Halo> anciens = avant == null ? List.of() : avant.halos;
            int deja = change.size();
            for (Halo h : anciens) if (neufs.stream().noneMatch(h::pareil)) change.add(h);
            for (Halo h : neufs) if (anciens.stream().noneMatch(h::pareil)) change.add(h);
            if (change.size() == deja) continue;
            PORTEURS.put(e.getId(), new Porteur(pos, regard, objets, neufs));
        }
        PORTEURS.entrySet().removeIf(p -> {
            if (vus.contains(p.getKey())) return false;
            change.addAll(p.getValue().halos);
            return true;
        });
        if (change.isEmpty()) return;
        List<Halo> tous = new ArrayList<>();
        PORTEURS.values().forEach(p -> tous.addAll(p.halos));
        halos = tous.toArray(AUCUN);
        redessiner(mc, change);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        PORTEURS.clear();
        halos = AUCUN;
    }

    private static List<ItemStack> allumes(Entity e) {
        if (e instanceof ItemEntity sol) return LumiereItem.allume(sol.getItem()) ? List.of(sol.getItem()) : List.of();
        if (!(e instanceof LivingEntity v)) return List.of();
        List<ItemStack> out = List.of();
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD}) {
            ItemStack s = v.getItemBySlot(slot);
            if (!LumiereItem.allume(s)) continue;
            if (out.isEmpty()) out = new ArrayList<>();
            out.add(s);
        }
        return out;
    }

    private static boolean memes(List<ItemStack> a, List<ItemStack> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!a.get(i).is(b.get(i).getItem())) return false;
        return true;
    }

    private static List<Halo> halos(Entity e, List<ItemStack> objets) {
        List<Halo> out = new ArrayList<>();
        boolean sol = e instanceof ItemEntity;
        Vec3 yeux = e.getEyePosition(), regard = e.getViewVector(1);
        for (ItemStack s : objets) {
            LumiereItem.Reglages r = ((LumiereItem) s.getItem()).reglages;
            float force = ((LumiereItem) s.getItem()).force(s);
            if (r.flamme() && e.isEyeInFluid(FluidTags.WATER)) continue;
            // Autour du porteur ; une lampe éclaire surtout devant elle.
            boolean lampe = r.faisceau() > 0;
            Vec3 main = sol ? e.position().add(0, 0.3, 0) : yeux.add(0, -0.35, 0);
            out.add(new Halo(monde, main, lampe ? force * 0.6F : force, r.rayon()));
            if (!lampe || sol) continue;
            // Faisceau : une tache là où il touche, plus large si c'est loin, et des boules le long du trajet pour les murs d'un couloir.
            BlockHitResult hit = monde.clip(new ClipContext(yeux, yeux.add(regard.scale(r.faisceau())), ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, e));
            double loin = hit.getLocation().distanceTo(yeux);
            for (double d = 4; d < loin - 2.5; d += 4.5) {
                out.add(new Halo(monde, yeux.add(regard.scale(d)), force * (float) (1 - 0.5 * d / r.faisceau()), (float) (2.2 + 0.2 * d)));
            }
            if (hit.getType() == HitResult.Type.MISS) continue;
            Vec3 tache = hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(0.4));
            out.add(new Halo(monde, tache, force * (float) (1 - 0.25 * loin / r.faisceau()), (float) (3 + 0.22 * loin)));
        }
        return out;
    }

    /** Fait redessiner les morceaux de monde (16×16×16) touchés par ces lumières, sauf ceux qui sont vides. */
    private static void redessiner(Minecraft mc, List<Halo> change) {
        Set<Long> sections = new HashSet<>();
        for (Halo h : change) {
            for (int x = SectionPos.blockToSectionCoord(h.ox - 1); x <= SectionPos.blockToSectionCoord(h.ox + h.cote); x++)
                for (int y = SectionPos.blockToSectionCoord(h.oy - 1); y <= SectionPos.blockToSectionCoord(h.oy + h.cote); y++)
                    for (int z = SectionPos.blockToSectionCoord(h.oz - 1); z <= SectionPos.blockToSectionCoord(h.oz + h.cote); z++)
                        if (h.touche(x, y, z)) sections.add(SectionPos.asLong(x, y, z));
        }
        for (long s : sections) {
            int x = SectionPos.x(s), y = SectionPos.y(s), z = SectionPos.z(s);
            if (y < monde.getMinSection() || y >= monde.getMaxSection()) continue;
            LevelChunk chunk = monde.getChunkSource().getChunkNow(x, z);
            if (chunk == null || chunk.getSection(monde.getSectionIndexFromSectionY(y)).hasOnlyAir()) continue;
            mc.levelRenderer.setSectionDirty(x, y, z);
        }
    }

    /** Faisceau d'une lampe tenue ou portée, pour le voir dans la brume. */
    public record Faisceau(Vec3 depart, Vec3 vers, float longueur, float force) {}

    /** Les lampes à faisceau allumées, la plus proche d'abord. */
    public static List<Faisceau> faisceaux(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (monde == null || PORTEURS.isEmpty()) return List.of();
        List<Faisceau> out = new ArrayList<>();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        for (Map.Entry<Integer, Porteur> p : PORTEURS.entrySet()) {
            Entity e = monde.getEntity(p.getKey());
            if (e == null || e instanceof ItemEntity) continue;
            for (ItemStack s : p.getValue().objets) {
                LumiereItem.Reglages r = ((LumiereItem) s.getItem()).reglages;
                if (r.faisceau() <= 0) continue;
                Vec3 regard = e.getViewVector(partialTick), droite = regard.cross(new Vec3(0, 1, 0)).normalize();
                boolean tete = s.getItem() instanceof LumiereItem.Frontale;
                Vec3 depart = e.getEyePosition(partialTick).add(tete ? new Vec3(0, 0.15, 0) : droite.scale(0.3).add(0, -0.3, 0)).add(regard.scale(0.4));
                out.add(new Faisceau(depart, regard, r.faisceau(), ((LumiereItem) s.getItem()).force(s) / 15F));
            }
        }
        out.sort(java.util.Comparator.comparingDouble(f -> f.depart.distanceToSqr(camera)));
        return out;
    }

    // ---------------------------------------------------------------- vue des autres

    /** Une lampe allumée se tient bras tendu vers ce qu'on regarde. L'affichage « 3e personne » des modèles allumés est réglé pour ce bras. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (model.swimAmount > 0 || entity.isFallFlying() || entity.isSleeping()) return;
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack s = entity.getItemInHand(hand);
            if (!LumiereItem.allume(s) || s.getItem() instanceof LumiereItem.Frontale || ((LumiereItem) s.getItem()).reglages.faisceau() <= 0) continue;
            boolean droit = (hand == InteractionHand.MAIN_HAND) == (entity.getMainArm() == HumanoidArm.RIGHT);
            ModelPart bras = droit ? model.rightArm : model.leftArm;
            float geste = hand == InteractionHand.MAIN_HAND ? Mth.sin(model.attackTime * Mth.PI) * 0.25F : 0;
            bras.xRot = model.head.xRot - 77 * Mth.DEG_TO_RAD + geste;
            bras.yRot = model.head.yRot;
            bras.zRot = 0;
        }
    }
}
