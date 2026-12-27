package fr.pandoramc.outfit;

import java.util.List;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** Item qui porte une pièce de tenue (dessinée en 3D) : vêtement d'armure ou accessoire. */
public class OutfitPieceItem extends Item {
    private final Outfits.Piece piece;

    public OutfitPieceItem(Properties properties, Outfits.Piece piece) {
        super(properties.stacksTo(1));
        this.piece = piece;
    }

    public Outfits.Piece piece() {
        return piece;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Protection.bulle(piece, lines);
    }
}
