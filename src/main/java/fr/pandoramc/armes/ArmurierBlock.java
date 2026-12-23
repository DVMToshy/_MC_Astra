package fr.pandoramc.armes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Établi d'armes : clic droit = atelier d'armurier (voir {@link Armurerie}). */
public class ArmurierBlock extends ContentBlock {
    private final MapCodec<ArmurierBlock> codec;

    /** Où l'arme en cours de montage est posée, en pixels sur le modèle tourné vers le nord. */
    private final double[] place;

    public ArmurierBlock(Properties properties, double[][] boxes, boolean flames, double steam, double[] place) {
        super(properties, boxes, flames, steam);
        this.place = place;
        this.codec = simpleCodec(p -> new ArmurierBlock(p, boxes, flames, steam, place));
    }

    /** Identifiants de toutes les tables d'armurier du mod (« pandoramc:etabli_d_armes… »), toujours dans le même ordre. */
    public static List<String> tables() {
        List<String> out = new ArrayList<>();
        for (Block b : BuiltInRegistries.BLOCK) if (b instanceof ArmurierBlock) out.add(id(b));
        Collections.sort(out);
        return out;
    }

    public static String id(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).toString();
    }

    /** Nom affiché d'une table. */
    public static String nom(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        // le nom choisi dans content/blocks est porté par l'item, pas par le bloc
        return rl == null ? id : new ItemStack(BuiltInRegistries.BLOCK.get(rl)).getHoverName().getString();
    }

    public double[] place() {
        return place;
    }

    /** Quarts de tour du modèle (nord 0, est 1, sud 2, ouest 3). */
    public static int tour(BlockState state) {
        return shapeIndex(state);
    }

    /** Direction du regard (degrés) de quelqu'un qui travaille à l'établi, face à lui. */
    public static float regard(BlockState state) {
        return state.getValue(FACING).getOpposite().toYRot();
    }

    /** Point du monde où se tient celui qui travaille : collé à l'établi, devant l'arme. */
    public Vec3 poste(BlockState state, BlockPos pos) {
        return poste(state, pos, place[0]);
    }

    /** Même chose devant le point {@code px} (pixels) d'une machine de deux blocs de large. */
    static Vec3 poste(BlockState state, BlockPos pos, double px) {
        double x = px / 16 - 0.5, z = -0.36 - 0.5;
        return switch (tour(state)) {
            case 1 -> new Vec3(pos.getX() + 0.5 - z, pos.getY(), pos.getZ() + 0.5 + x);
            case 2 -> new Vec3(pos.getX() + 0.5 - x, pos.getY(), pos.getZ() + 0.5 - z);
            case 3 -> new Vec3(pos.getX() + 0.5 + z, pos.getY(), pos.getZ() + 0.5 - x);
            default -> new Vec3(pos.getX() + 0.5 + x, pos.getY(), pos.getZ() + 0.5 + z);
        };
    }

    /** Le joueur est-il devant l'établi (ou la machine à composants), tout près ? */
    public static boolean devant(BlockState state, BlockPos pos, Player player) {
        double dx = player.getX() - pos.getX() - 0.5, dz = player.getZ() - pos.getZ() - 0.5;
        double x, z;
        switch (tour(state)) {
            case 1 -> { x = dz; z = -dx; }
            case 2 -> { x = -dx; z = -dz; }
            case 3 -> { x = -dz; z = dx; }
            default -> { x = dx; z = dz; }
        }
        // l'établi va de -1 à 1 sur x et commence à -0,5 sur z
        return x > -1.3 && x < 1.3 && z > -1.75 && z < -0.4 && Math.abs(player.getY() - pos.getY()) < 1.1;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) {
            if (!devant(state, pos, player)) sp.displayClientMessage(Component.literal("Mets-toi devant l'établi, tout près."), true);
            else if (Montage.occupe(sp, pos)) sp.displayClientMessage(Component.literal("Quelqu'un travaille déjà sur cet établi."), true);
            else Armurerie.open(sp, pos.immutable());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
