package fr.pandoramc.outfit.client;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.outfit.OutfitItem;
import fr.pandoramc.outfit.Outfits;
import fr.pandoramc.outfit.Outfits.Bone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderArmEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Branchements côté client des tenues : chargement, dessin sur les joueurs, icônes, bras en 1re personne. */
public final class OutfitClient {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static BlockEntityWithoutLevelRenderer itemRenderer;

    private OutfitClient() {}

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(OutfitClient::reloadListeners);
        modEventBus.addListener(OutfitClient::addLayers);
        modEventBus.addListener(OutfitClient::clientExtensions);
        NeoForge.EVENT_BUS.register(OutfitClient.class);
    }

    private static void reloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(OutfitModels.INSTANCE);
    }

    /** Ajoute le dessin des tenues aux joueurs (bras larges et fins). Le PNJ marchand l'ajoute lui-même. */
    private static void addLayers(EntityRenderersEvent.AddLayers event) {
        for (PlayerSkin.Model skin : event.getSkins()) {
            EntityRenderer<? extends Player> renderer = event.getSkin(skin);
            if (renderer instanceof PlayerRenderer player) {
                boolean slim = skin == PlayerSkin.Model.SLIM;
                player.addLayer(new OutfitLayer<>(player, p -> slim));
            }
        }
    }

    /** Icône 3D des pièces de tenue. */
    private static void clientExtensions(RegisterClientExtensionsEvent event) {
        Item[] items = BuiltInRegistries.ITEM.stream().filter(i -> i instanceof fr.pandoramc.outfit.OutfitPieceItem).toArray(Item[]::new);
        if (items.length == 0) return;
        event.registerItem(new IClientItemExtensions() {
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (itemRenderer == null) itemRenderer = new OutfitItemRenderer();
                return itemRenderer;
            }
        }, items);
        PandoraMC.LOGGER.info("PandoraMC : {} pièce(s) de tenue", items.length);
    }

    private static Outfits.Piece worn(Player player, EquipmentSlot slot) {
        ItemStack stack = player.getItemBySlot(slot);
        return stack.getItem() instanceof OutfitItem item && item.piece().slot() == slot ? item.piece() : null;
    }

    /**
     * Cache la 2e couche du skin (veste, manches, pantalon, chapeau) sous les vêtements :
     * elle est un peu plus large que le corps et dépasserait à travers le tissu.
     */
    @SubscribeEvent
    static void beforePlayer(RenderPlayerEvent.Pre event) {
        PlayerModel<AbstractClientPlayer> model = event.getRenderer().getModel();
        for (EquipmentSlot slot : SLOTS) {
            Outfits.Piece piece = worn(event.getEntity(), slot);
            if (piece == null) continue;
            for (Bone bone : piece.covers()) {
                switch (bone) {
                    case HEAD -> model.hat.visible = false;
                    case BODY -> model.jacket.visible = false;
                    case RIGHT_ARM -> model.rightSleeve.visible = false;
                    case LEFT_ARM -> model.leftSleeve.visible = false;
                    case RIGHT_LEG -> model.rightPants.visible = false;
                    case LEFT_LEG -> model.leftPants.visible = false;
                }
            }
        }
    }

    /** En quittant un monde, on oublie l'équipement des joueurs vus (les ids d'entité changent). */
    @SubscribeEvent
    static void loggingOut(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        fr.pandoramc.inventory.EquipSync.CLIENT.clear();
    }

    /** Vue à la 1re personne : la manche du haut porté est dessinée sur le bras. */
    @SubscribeEvent
    static void firstPersonArm(RenderArmEvent event) {
        AbstractClientPlayer player = event.getPlayer();
        boolean right = event.getArm() == HumanoidArm.RIGHT;
        Bone bone = right ? Bone.RIGHT_ARM : Bone.LEFT_ARM;
        // La manche du haut, puis les accessoires portés au bras (gants, montre, bracelet...).
        java.util.List<OutfitModels.Mesh> meshes = new java.util.ArrayList<>(Ajustement.tenue(player));
        Outfits.Piece piece = worn(player, EquipmentSlot.CHEST);
        meshes.removeIf(mesh -> !mesh.has(bone));
        if (meshes.isEmpty()) return;
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;

        // Même chose que PlayerRenderer.renderHand, avec la manche de la tenue en plus.
        PlayerModel<AbstractClientPlayer> model = renderer.getModel();
        ResourceLocation skin = player.getSkin().texture();
        model.attackTime = 0f;
        model.crouching = false;
        model.swimAmount = 0f;
        model.setupAnim(player, 0f, 0f, 0f, 0f, 0f);
        ModelPart arm = right ? model.rightArm : model.leftArm;
        ModelPart sleeve = right ? model.rightSleeve : model.leftSleeve;
        arm.xRot = 0f;
        arm.visible = true;
        arm.render(event.getPoseStack(), event.getMultiBufferSource().getBuffer(RenderType.entitySolid(skin)),
                event.getPackedLight(), OverlayTexture.NO_OVERLAY);
        if ((piece == null || !piece.covers().contains(bone)) && player.isModelPartShown(right ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE)) {
            sleeve.xRot = 0f;
            sleeve.visible = true;
            sleeve.render(event.getPoseStack(), event.getMultiBufferSource().getBuffer(RenderType.entityTranslucent(skin)),
                    event.getPackedLight(), OverlayTexture.NO_OVERLAY);
        }
        boolean slim = player.getSkin().model() == PlayerSkin.Model.SLIM;
        for (OutfitModels.Mesh mesh : meshes) {
            OutfitModels.renderPart(mesh, bone, arm, slim, event.getPoseStack(), event.getMultiBufferSource(),
                    event.getPackedLight(), OverlayTexture.NO_OVERLAY);
        }
        event.setCanceled(true);
    }
}
