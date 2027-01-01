package fr.pandoramc.ambiance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;

import fr.pandoramc.atelier.Atelier;
import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Bloc animé (champ "ambiance" du JSON : tables de craft, forges) : pièces qui bougent, particules et sons.
 * Tout se passe côté client, rien n'est enregistré. Points et axes en pixels du modèle tourné vers le nord.
 */
public class AmbianceBlock extends ContentBlock implements EntityBlock {
    /** BALANCE = pend et oscille, TOURNE = tour complet, LEVIER = bascule et revient, GLISSE = va-et-vient (amplitude en pixels). */
    public enum Mouvement { BALANCE, TOURNE, LEVIER, GLISSE }

    /** proche = ne bouge que si un joueur est devant ; periode en secondes, amplitude en degrés (pixels pour GLISSE). */
    public record Piece(float[] pivot, Mouvement mouvement, Direction.Axis axe, float amplitude, float periode, boolean proche) {}

    /** delai = une fois tous les N ticks en moyenne, ou pile tous les N ticks si rythme. etendue = largeur, profondeur en pixels. */
    public record Particule(ResourceLocation type, double[] point, double[] etendue, double montee, int delai, boolean proche) {}

    public record Son(ResourceLocation son, double[] point, float volume, float ton, int delai, boolean rythme, boolean proche) {}

    public record Reglages(double[] devant, Map<String, Piece> pieces, List<Particule> particules, List<Son> sons) {}

    private final Reglages reglages;
    private final MapCodec<AmbianceBlock> codec;

    /** Dossier de crafts ouvert au clic droit (champ "atelier"), ou null. */
    private final Atelier.Dossier atelier;
    /** Niveau de la table (champ "niveau"), pour celles qui en ont plusieurs. */
    private final int niveau;

    public AmbianceBlock(Properties properties, double[][] boxes, Reglages reglages, @Nullable Atelier.Dossier atelier, int niveau) {
        super(properties, boxes);
        this.reglages = reglages;
        this.atelier = atelier;
        this.niveau = niveau;
        this.codec = simpleCodec(p -> new AmbianceBlock(p, boxes, reglages, atelier, niveau));
    }

    public static AmbianceBlock fromJson(Properties properties, double[][] boxes, JsonObject json, @Nullable Atelier.Dossier atelier, int niveau) {
        Map<String, Piece> pieces = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("mobiles").entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            double[] p = nombres(o, "pivot");
            pieces.put(e.getKey(), new Piece(new float[] {(float) p[0], (float) p[1], (float) p[2]},
                    Mouvement.valueOf(o.get("mouvement").getAsString().toUpperCase(java.util.Locale.ROOT)),
                    Direction.Axis.byName(o.get("axe").getAsString()), o.get("amplitude").getAsFloat(), o.get("periode").getAsFloat(), o.get("proche").getAsBoolean()));
        }
        List<Particule> particules = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("particules")) {
            JsonObject o = e.getAsJsonObject();
            particules.add(new Particule(ResourceLocation.parse(o.get("type").getAsString()), nombres(o, "point"), nombres(o, "etendue"),
                    o.get("montee").getAsDouble(), o.get("delai").getAsInt(), o.get("proche").getAsBoolean()));
        }
        List<Son> sons = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray("sons")) {
            JsonObject o = e.getAsJsonObject();
            sons.add(new Son(ResourceLocation.parse(o.get("son").getAsString()), nombres(o, "point"), o.get("volume").getAsFloat(), o.get("ton").getAsFloat(),
                    o.get("delai").getAsInt(), o.get("rythme").getAsBoolean(), o.get("proche").getAsBoolean()));
        }
        return new AmbianceBlock(properties, boxes, new Reglages(nombres(json, "devant"), pieces, particules, sons), atelier, niveau);
    }

    private static double[] nombres(JsonObject json, String champ) {
        JsonArray a = json.getAsJsonArray(champ);
        double[] out = new double[a.size()];
        for (int i = 0; i < out.length; i++) out[i] = a.get(i).getAsDouble();
        return out;
    }

    public Reglages reglages() {
        return reglages;
    }

    @Nullable
    public Atelier.Dossier atelier() {
        return atelier;
    }

    public int niveau() {
        return niveau;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (atelier == null) return super.useWithoutItem(state, level, pos, player, hit);
        if (player instanceof ServerPlayer sp) Atelier.ouvrir(sp, pos.immutable(), atelier);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Un point du modèle (pixels) dans le monde. */
    public static Vec3 point(BlockPos pos, BlockState state, double x, double y, double z) {
        return turned(shapeIndex(state), x, y, z).add(Vec3.atLowerCornerOf(pos));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AmbianceBlockEntity(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (!level.isClientSide || type != Ambiance.TYPE.get()) return null;
        return (l, p, s, be) -> ((AmbianceBlockEntity) be).tick(l, p, s);
    }

    /** Bloc posé avant qu'il soit animé : le monde n'a pas encore son animation, on la crée. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        super.animateTick(state, level, pos, random);
        if (level.getChunkAt(pos).getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK) == null) {
            level.getBlockEntity(pos);
            level.sendBlockUpdated(pos, state, state, Block.UPDATE_IMMEDIATE);
        }
    }
}
