package fr.pandoramc.mob;

import java.util.List;

import fr.pandoramc.content.ItemEditsNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Délimiteur de zone (admins) : clic droit sur un bloc = 1er coin, puis sur un 2e bloc = zone créée
 * (sur toute la hauteur) dans la catégorie choisie. Maj + clic droit dans le vide : catégorie suivante.
 * Clic droit dans le vide : annule le 1er coin.
 */
public class ZoneWandItem extends Item {
    public ZoneWandItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(context.getPlayer() instanceof ServerPlayer player)) return InteractionResult.PASS;
        ItemStack stack = context.getItemInHand();
        if (!ItemEditsNetwork.canEdit(player)) {
            say(player, "Seuls les administrateurs peuvent délimiter des zones.");
            return InteractionResult.FAIL;
        }
        if (player.isShiftKeyDown()) {
            nextCategory(player, stack);
            return InteractionResult.SUCCESS;
        }
        Zones.Category cat = category(stack);
        if (cat == null) {
            say(player, Zones.categories().isEmpty()
                    ? "Crée d'abord une catégorie de zone dans F6 › Systèmes › Mob."
                    : "Choisis une catégorie : Maj + clic droit.");
            return InteractionResult.FAIL;
        }
        BlockPos pos = context.getClickedPos();
        BlockPos first = stack.get(Zones.WAND_CORNER.get());
        if (first == null) {
            stack.set(Zones.WAND_CORNER.get(), pos.immutable());
            say(player, "1er coin posé (" + pos.getX() + ", " + pos.getZ() + "). Clic droit sur le 2e coin.");
            return InteractionResult.SUCCESS;
        }
        stack.remove(Zones.WAND_CORNER.get());
        Zones.Zone zone = MobNetwork.createZone(player, cat.id(), first, pos);
        int w = zone.x2() - zone.x1() + 1, d = zone.z2() - zone.z1() + 1;
        say(player, "Zone « " + cat.name() + " » créée : " + w + " × " + d + " blocs, sur toute la hauteur.");
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
        ItemStack stack = p.getItemInHand(hand);
        if (!level.isClientSide && p instanceof ServerPlayer player) {
            if (!ItemEditsNetwork.canEdit(player)) {
                say(player, "Seuls les administrateurs peuvent délimiter des zones.");
            } else if (player.isShiftKeyDown()) {
                nextCategory(player, stack);
            } else if (stack.has(Zones.WAND_CORNER.get())) {
                stack.remove(Zones.WAND_CORNER.get());
                say(player, "Sélection annulée.");
            } else {
                Zones.Category cat = category(stack);
                say(player, cat == null ? "Choisis une catégorie : Maj + clic droit."
                        : "Catégorie « " + cat.name() + " » : clic droit sur un bloc pour le 1er coin.");
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private static void nextCategory(ServerPlayer player, ItemStack stack) {
        List<Zones.Category> cats = Zones.categories();
        if (cats.isEmpty()) {
            say(player, "Crée d'abord une catégorie de zone dans F6 › Systèmes › Mob.");
            return;
        }
        Zones.Category cur = category(stack);
        int i = cur == null ? 0 : (cats.indexOf(cur) + 1) % cats.size();
        stack.set(Zones.WAND_CATEGORY.get(), cats.get(i).id());
        say(player, "Catégorie : " + cats.get(i).name());
    }

    public static Zones.Category category(ItemStack stack) {
        Integer id = stack.get(Zones.WAND_CATEGORY.get());
        return id == null ? null : Zones.category(id);
    }

    private static void say(ServerPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Zones.Category cat = category(stack);
        lines.add(Component.literal("Catégorie : " + (cat == null ? "aucune" : cat.name()))
                .withStyle(cat == null ? ChatFormatting.GRAY : ChatFormatting.WHITE));
        lines.add(Component.literal("Clic droit sur 2 blocs : 2 coins de la zone").withStyle(ChatFormatting.DARK_GRAY));
        lines.add(Component.literal("Maj + clic droit : changer de catégorie").withStyle(ChatFormatting.DARK_GRAY));
        lines.add(Component.literal("Réglages : F6 › Systèmes › Mob").withStyle(ChatFormatting.DARK_GRAY));
    }
}
