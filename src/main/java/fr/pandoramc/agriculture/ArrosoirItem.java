package fr.pandoramc.agriculture;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.GiantPartBlock;

/** Arrosoir : se remplit dans de l'eau (0 à 100 %), puis verse tant qu'on reste appuyé sur un bac (voir {@link Gestes}). */
public class ArrosoirItem extends Item {
    public ArrosoirItem(Properties properties) {
        super(properties);
    }

    static boolean est(ItemStack s, String id) {
        return !s.isEmpty() && s.is(Plante.item(id));
    }

    public static float eau(ItemStack s) {
        return s.getOrDefault(Agriculture.EAU.get(), 0F);
    }

    /** L'eau versée n'est pas filtrée. */
    public static boolean sale(ItemStack s) {
        return s.getOrDefault(Agriculture.EAU_SALE.get(), false);
    }

    static void remplir(ItemStack s, float eau, boolean sale) {
        s.set(Agriculture.EAU.get(), Math.clamp(eau, 0F, 100F));
        s.set(Agriculture.EAU_SALE.get(), sale && eau > 0);
    }

    private static void puiser(Level level, Player player, ItemStack s, BlockPos pos, boolean sale) {
        if (level.isClientSide) return;
        remplir(s, 100, sale);
        if (player instanceof ServerPlayer p) Gestes.geste(p, Gestes.Type.REMPLIR);
        level.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.PLAYERS, 0.8F, 1.1F);
        player.displayClientMessage(Component.literal(sale ? "Arrosoir rempli, eau non filtrée" : "Arrosoir rempli, eau propre"), true);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack s = player.getItemInHand(hand);
        BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        if (hit.getType() != HitResult.Type.BLOCK || !level.getFluidState(hit.getBlockPos()).is(FluidTags.WATER) || !level.mayInteract(player, hit.getBlockPos())) {
            return InteractionResultHolder.pass(s);
        }
        puiser(level, player, s, hit.getBlockPos(), true);
        return InteractionResultHolder.sidedSuccess(s, level.isClientSide);
    }

    /** Chaudron, récupérateur d'eau de pluie (non filtrée) ou filtre de fortune (propre). */
    @Override
    public InteractionResult useOn(UseOnContext c) {
        BlockPos pos = c.getClickedPos();
        BlockState state = c.getLevel().getBlockState(pos);
        if (state.getBlock() instanceof GiantPartBlock) state = c.getLevel().getBlockState(GiantPartBlock.main(state, pos));
        boolean filtre = bloc(state, "filtre_a_eau");
        if (c.getPlayer() == null || !filtre && !bloc(state, "recuperateur_eau") && !state.is(Blocks.WATER_CAULDRON)) return InteractionResult.PASS;
        puiser(c.getLevel(), c.getPlayer(), c.getItemInHand(), pos, !filtre);
        return InteractionResult.sidedSuccess(c.getLevel().isClientSide);
    }

    private static boolean bloc(BlockState state, String id) {
        Block b = state.getBlock();
        var cle = BuiltInRegistries.BLOCK.getKey(b);
        return cle.getNamespace().equals(PandoraMC.MODID) && cle.getPath().equals(id);
    }

    @Override
    public boolean isBarVisible(ItemStack s) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack s) {
        return Math.round(13 * eau(s) / 100);
    }

    @Override
    public int getBarColor(ItemStack s) {
        return sale(s) ? 0x9BA36A : 0x4AA8FF;
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack avant, ItemStack apres, boolean slotChanged) {
        return slotChanged || avant.getItem() != apres.getItem();
    }

    @Override
    public void appendHoverText(ItemStack s, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(s, context, lines, flag);
        lines.add(Component.literal(eau(s) <= 0 ? "Vide" : "Eau : " + Math.round(eau(s)) + " %" + (sale(s) ? " (non filtrée)" : "")).withStyle(ChatFormatting.AQUA));
    }
}
