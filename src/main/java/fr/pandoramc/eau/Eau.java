package fr.pandoramc.eau;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.AgriReglages;
import fr.pandoramc.agriculture.ArrosoirItem;
import fr.pandoramc.agriculture.Gestes;
import fr.pandoramc.agriculture.Plante;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Système Eau : récupérer l'eau, la rendre potable, la mettre en bouteille. Réglages : F6 › Systèmes › Eau. */
public final class Eau {
    /** Items : bouteille vide, d'eau potable, d'eau non potable. */
    public static final String VIDE = "bouteille_vide", PROPRE = "bouteille_eau", SALE = "bouteille_eau_contaminee";

    private static final List<DeferredBlock<? extends Block>> MACHINES = new ArrayList<>();
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EauBlockEntity>> MACHINE = BLOCK_ENTITIES.register("machine_a_eau",
            () -> BlockEntityType.Builder.of(EauBlockEntity::new, MACHINES.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    private Eau() {}

    public static void add(DeferredBlock<? extends Block> block) {
        MACHINES.add(block);
    }

    public static void register(IEventBus bus) {
        BLOCK_ENTITIES.register(bus);
        NeoForge.EVENT_BUS.register(Eau.class);
    }

    static ItemStack item(String id) {
        return new ItemStack(Plante.item(id));
    }

    public static boolean vide(ItemStack s) {
        return ArrosoirItem.est(s, VIDE);
    }

    /** Une bouteille vide devient une bouteille d'eau. */
    public static void remplir(ServerPlayer p, ItemStack vide, boolean sale) {
        vide.consume(1, p);
        Gestes.donner(p, item(sale ? SALE : PROPRE));
    }

    /** Bouteille vide dans une rivière ou un lac : de l'eau, mais pas potable. */
    @SubscribeEvent
    public static void onRiviere(PlayerInteractEvent.RightClickItem event) {
        if (!vide(event.getItemStack()) || !AgriReglages.oui(Machine.PAGE, "bouteille", "riviere")) return;
        Level level = event.getLevel();
        Player player = event.getEntity();
        Vec3 oeil = player.getEyePosition();
        BlockHitResult hit = level.clip(new ClipContext(oeil, oeil.add(player.getLookAngle().scale(player.blockInteractionRange())), ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, player));
        if (hit.getType() != HitResult.Type.BLOCK || !level.getFluidState(hit.getBlockPos()).is(FluidTags.WATER) || !level.mayInteract(player, hit.getBlockPos())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
        if (!(player instanceof ServerPlayer p)) return;
        remplir(p, event.getItemStack(), true);
        Gestes.geste(p, Gestes.Type.REMPLIR);
        level.playSound(null, hit.getBlockPos(), SoundEvents.BOTTLE_FILL, SoundSource.PLAYERS, 0.8F, 1.1F);
        p.displayClientMessage(Component.literal("Bouteille remplie, eau non potable"), true);
    }

    /** Accroupi avec un objet en main, un clic droit sur une cuve de pluie ouvre quand même son toit. Un bloc ou un tuyau se pose. */
    @SubscribeEvent
    public static void onToit(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getEntity().isSecondaryUseActive() || event.getEntity().getMainHandItem().getItem() instanceof BlockItem) return;
        Level level = event.getLevel();
        if (level.getBlockState(EauBlockEntity.principal(level, event.getPos())).getBlock() instanceof EauBlock b && b.machine().cuve()) event.setUseBlock(TriState.TRUE);
    }

    /** Une bouteille bue redevient une bouteille vide. */
    @SubscribeEvent
    public static void onBoire(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.hasInfiniteMaterials() || !AgriReglages.oui(Machine.PAGE, "bouteille", "rendue")) return;
        if (ArrosoirItem.est(event.getItem(), PROPRE) || ArrosoirItem.est(event.getItem(), SALE)) Gestes.donner(p, item(VIDE));
    }
}
