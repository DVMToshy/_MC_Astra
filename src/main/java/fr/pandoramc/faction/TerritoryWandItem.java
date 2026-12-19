package fr.pandoramc.faction;

import java.util.List;

import fr.pandoramc.faction.FactionModel.Faction;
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
 * Délimiteur de territoire (gestionnaires des factions) : clic droit sur un bloc = 1er coin, puis sur un 2e bloc =
 * territoire créé (sur toute la hauteur) pour la faction choisie. Maj + clic droit : faction suivante.
 * Clic droit dans le vide : annule le 1er coin.
 */
public class TerritoryWandItem extends Item {
    public TerritoryWandItem(Properties properties) {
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
        if (!Factions.canAdmin(player)) {
            say(player, "Seuls les gestionnaires des factions peuvent délimiter des territoires.");
            return InteractionResult.FAIL;
        }
        if (player.isShiftKeyDown()) {
            next(player, stack);
            return InteractionResult.SUCCESS;
        }
        Faction f = faction(stack);
        if (f == null) {
            say(player, Factions.state.factions.isEmpty()
                    ? "Crée d'abord une faction dans F6 › Systèmes › Faction."
                    : "Choisis une faction : Maj + clic droit.");
            return InteractionResult.FAIL;
        }
        BlockPos pos = context.getClickedPos();
        BlockPos first = stack.get(Factions.WAND_CORNER.get());
        if (first == null) {
            stack.set(Factions.WAND_CORNER.get(), pos.immutable());
            say(player, "1er coin posé (" + pos.getX() + ", " + pos.getZ() + "). Clic droit sur le 2e coin.");
            return InteractionResult.SUCCESS;
        }
        stack.remove(Factions.WAND_CORNER.get());
        if (Factions.state.territories.size() >= Factions.MAX_TERRITORIES) {
            say(player, "Trop de territoires : supprimes-en dans le menu Faction.");
            return InteractionResult.FAIL;
        }
        FactionModel.Territory t = Factions.addTerritory(f.id, level.dimension().location().toString(), first, pos);
        Factions.save();
        FactionNetwork.broadcastAdmin();
        say(player, "« " + t.name + " » de " + f.name + " : " + (t.x2 - t.x1 + 1) + " × " + (t.z2 - t.z1 + 1) + " blocs, sur toute la hauteur.");
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
        ItemStack stack = p.getItemInHand(hand);
        if (!level.isClientSide && p instanceof ServerPlayer player) {
            if (!Factions.canAdmin(player)) {
                say(player, "Seuls les gestionnaires des factions peuvent délimiter des territoires.");
            } else if (player.isShiftKeyDown()) {
                next(player, stack);
            } else if (stack.has(Factions.WAND_CORNER.get())) {
                stack.remove(Factions.WAND_CORNER.get());
                say(player, "Sélection annulée.");
            } else {
                Faction f = faction(stack);
                say(player, f == null ? "Choisis une faction : Maj + clic droit."
                        : "Faction « " + f.name + " » : clic droit sur un bloc pour le 1er coin.");
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private static void next(ServerPlayer player, ItemStack stack) {
        List<Faction> all = Factions.state.tree();
        if (all.isEmpty()) {
            say(player, "Crée d'abord une faction dans F6 › Systèmes › Faction.");
            return;
        }
        Faction cur = faction(stack);
        int i = cur == null ? 0 : (all.indexOf(cur) + 1) % all.size();
        stack.set(Factions.WAND_FACTION.get(), all.get(i).id);
        say(player, "Faction : " + all.get(i).name);
    }

    /** Faction choisie (côté serveur). */
    static Faction faction(ItemStack stack) {
        Integer id = stack.get(Factions.WAND_FACTION.get());
        return id == null ? null : Factions.state.faction(id);
    }

    private static void say(ServerPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.literal("Clic droit sur 2 blocs : 2 coins du territoire").withStyle(ChatFormatting.DARK_GRAY));
        lines.add(Component.literal("Maj + clic droit : changer de faction").withStyle(ChatFormatting.DARK_GRAY));
        lines.add(Component.literal("Réglages : F6 › Systèmes › Faction").withStyle(ChatFormatting.DARK_GRAY));
    }
}
