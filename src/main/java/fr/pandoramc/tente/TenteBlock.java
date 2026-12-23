package fr.pandoramc.tente;

import java.util.List;

import com.google.gson.JsonArray;
import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Containers;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Tente ou abri dont l'intérieur s'aménage (voir {@link Tentes}). Le casser rend les meubles et ce qu'ils contiennent. */
public class TenteBlock extends ContentBlock implements EntityBlock {
    private final MapCodec<TenteBlock> codec;
    private final List<Tentes.Emplacement> emplacements;

    public static TenteBlock fromJson(Properties properties, double[][] boxes, JsonArray liste) {
        return new TenteBlock(properties, boxes, Tentes.lire(liste));
    }

    private TenteBlock(Properties properties, double[][] boxes, List<Tentes.Emplacement> emplacements) {
        super(properties, boxes);
        this.emplacements = emplacements;
        this.codec = simpleCodec(p -> new TenteBlock(p, boxes, emplacements));
    }

    public List<Tentes.Emplacement> emplacements() {
        return emplacements;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TenteBlockEntity(pos, state);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!state.is(now.getBlock()) && level.getBlockEntity(pos) instanceof TenteBlockEntity tente) {
            Containers.dropContents(level, pos, tente.objets());
            tente.viderRangements();
            var lumieres = level.getAuxLightManager(pos);
            if (lumieres != null) lumieres.removeLightAt(pos);
        }
        super.onRemove(state, level, pos, now, moving);
    }

    /** La lumière vient de la lampe installée : elle dépend du contenu, pas de l'état du bloc. */
    @Override
    public boolean hasDynamicLightEmission(BlockState state) {
        return true;
    }

    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        var lumieres = level.getAuxLightManager(pos);
        return lumieres == null ? 0 : lumieres.getLightAt(pos);
    }
}
