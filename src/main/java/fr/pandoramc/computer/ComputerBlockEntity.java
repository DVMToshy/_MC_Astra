package fr.pandoramc.computer;

import fr.pandoramc.laptop.LaptopBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Bloc-entité des ordinateurs : le même que le PC portable (contenu, mot de passe, session, animation de l'écran). */
public class ComputerBlockEntity extends LaptopBlockEntity {
    public ComputerBlockEntity(BlockPos pos, BlockState state) {
        super(Computers.BLOCK_ENTITY.get(), pos, state);
    }
}
