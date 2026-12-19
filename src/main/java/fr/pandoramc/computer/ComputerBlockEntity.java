package fr.pandoramc.computer;

import fr.pandoramc.laptop.LaptopBlockEntity;
import fr.pandoramc.laptop.LaptopData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;

/** Bloc-entité des ordinateurs : le même que le PC portable (contenu, mot de passe, session, animation de l'écran). */
public class ComputerBlockEntity extends LaptopBlockEntity {
    public ComputerBlockEntity(BlockPos pos, BlockState state) {
        super(Computers.BLOCK_ENTITY.get(), pos, state);
        // PC de faction : bureau réduit (Dossiers, Notes, Paramètres, Générateur, Gestion, Document ; + Administration).
        if (state.getBlock() instanceof ComputerBlock block && block.spec().terminal()) useData(LaptopData.terminal(block.spec().admin()));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (getBlockState().getBlock() instanceof ComputerBlock block && block.spec().terminal()) data().upgradeTerminal(block.spec().admin());
    }
}
