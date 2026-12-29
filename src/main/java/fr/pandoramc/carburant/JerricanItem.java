package fr.pandoramc.carburant;

import java.util.List;
import java.util.Map;

import fr.pandoramc.dependance.ProduitItem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;

/** Jerrican plein ou vide : il se pose au sol. Un vide peut garder quelques litres, s'il a été rempli à moitié par un siphon. */
public class JerricanItem extends ProduitItem {
    /** Le jerrican en main et son bloc une fois posé. */
    public static final Map<String, String> POSES = Map.of("jerrican", "jerrican_rouge", "jerrican_olive", "jerrican_militaire",
            "jerrican_vide", "jerrican_rouge_vide", "jerrican_olive_vide", "jerrican_militaire_vide");

    public JerricanItem(Properties properties) {
        super(properties);
    }

    /** Litres dans un jerrican pas encore plein. */
    public static int litres(ItemStack s) {
        return s.getOrDefault(Siphon.LITRES.get(), 0);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        String bloc = POSES.get(BuiltInRegistries.ITEM.getKey(this).getPath());
        return bloc != null && BuiltInRegistries.ITEM.get(FuelSourceBlock.rl(bloc)) instanceof BlockItem b ? b.place(new BlockPlaceContext(context)) : super.useOn(context);
    }

    @Override
    public void appendHoverText(ItemStack s, TooltipContext context, List<Component> lignes, TooltipFlag flag) {
        super.appendHoverText(s, context, lignes, flag);
        if (litres(s) > 0) lignes.add(Component.literal("Contient " + litres(s) + "/" + Pompage.JERRICAN + " L").withStyle(ChatFormatting.GOLD));
    }
}
