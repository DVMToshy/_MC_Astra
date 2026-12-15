package fr.pandoramc.outfit;

import net.minecraft.world.item.Item;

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
}
