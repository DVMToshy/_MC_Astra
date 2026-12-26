package fr.pandoramc.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;

import java.util.UUID;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.jetbrains.annotations.Nullable;

/**
 * Un bloc de contenu qui s'ouvre au clic droit (coffre-fort...). Il existe en deux blocs, fermé et ouvert :
 *  - fermé -> clic droit : il devient tout de suite le bloc ouvert, dont la porte pivote de l'angle fermé à l'angle ouvert ;
 *  - ouvert -> clic droit : la porte pivote jusqu'à l'angle fermé, puis il redevient le bloc fermé.
 * La porte (groupe « porte » du modèle) est dessinée par {@link fr.pandoramc.content.client.DoorRenderer}.
 */
public class ContentDoorBlock extends ContentBlock implements EntityBlock {
    /** Durée du mouvement de la porte, en ticks (20 ticks = 1 seconde). */
    public static final int ANIMATION_TICKS = 12;
    /** Événement de bloc envoyé aux joueurs proches : la porte se referme. */
    static final int EVENT_CLOSE = 1;

    /**
     * @param open         true pour la version ouverte
     * @param partner      l'autre version (ouverte ou fermée)
     * @param model        modèle de la porte seule
     * @param angle        angle de la porte (autour de Y) dans ce bloc, en degrés
     * @param partnerAngle angle de la porte dans l'autre version
     * @param pivot        charnière, en pixels (modèle tourné vers le nord)
     * @param code         true : un pavé numérique demande un code pour l'ouvrir
     * @param storage      false : la porte s'ouvre et se ferme, mais il n'y a rien à l'intérieur (pas d'écran)
     * @param locked       true : bloqué (coffre délabré), le clic droit ne fait rien
     * @param enigme       true : coffre énigme, son code est écrit sur un cadre photo et il contient du loot (voir {@link Enigmes})
     * @param slide        tiroir (caisse enregistreuse) : déplacement complet en pixels, de fermé à ouvert ; null pour une porte.
     *                     Pour un tiroir, angle et partnerAngle valent 0 (fermé) ou 1 (ouvert).
     */
    public record Door(boolean open, ResourceLocation partner, ResourceLocation model, float angle, float partnerAngle,
                       float[] pivot, boolean code, boolean storage, boolean locked, boolean enigme, @Nullable float[] slide) {
        public boolean drawer() {
            return slide != null;
        }

        static Door fromJson(JsonObject json) {
            JsonArray p = json.getAsJsonArray("pivot");
            JsonArray s = json.has("slide") ? json.getAsJsonArray("slide") : null;
            return new Door(json.get("open").getAsBoolean(),
                    ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, json.get("partner").getAsString()),
                    ResourceLocation.parse(json.get("model").getAsString()),
                    json.get("angle").getAsFloat(), json.get("partnerAngle").getAsFloat(),
                    new float[] {p.get(0).getAsFloat(), p.get(1).getAsFloat(), p.get(2).getAsFloat()},
                    json.has("code") && json.get("code").getAsBoolean(),
                    !json.has("storage") || json.get("storage").getAsBoolean(),
                    json.has("locked") && json.get("locked").getAsBoolean(),
                    json.has("enigme") && json.get("enigme").getAsBoolean(),
                    s == null ? null : new float[] {s.get(0).getAsFloat(), s.get(1).getAsFloat(), s.get(2).getAsFloat()});
        }
    }

    private final Door door;
    private final MapCodec<ContentDoorBlock> codec;
    /** Coffre de deux blocs de haut : hitbox de la moitié du haut (bloc invisible {@link SafeTopBlock}), sinon null. */
    private final VoxelShape[] topShapes;

    public ContentDoorBlock(Properties properties, double[][] boxes, Door door) {
        this(properties, boxes, door, null);
    }

    public ContentDoorBlock(Properties properties, double[][] boxes, Door door, double[][] topBoxes) {
        super(properties, boxes);
        this.door = door;
        this.topShapes = topBoxes == null ? null : rotatedShapes(topBoxes);
        this.codec = simpleCodec(p -> new ContentDoorBlock(p, boxes, door, topBoxes));
    }

    public boolean hasTop() {
        return topShapes != null;
    }

    VoxelShape topShape(BlockState state) {
        return topShapes[shapeIndex(state)];
    }

    /** Coffre de deux blocs de haut : il faut de la place au-dessus. */
    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        if (hasTop()) {
            BlockPos pos = context.getClickedPos();
            Level level = context.getLevel();
            if (pos.getY() >= level.getMaxBuildHeight() - 1 || !level.getBlockState(pos.above()).canBeReplaced(context)) return null;
        }
        return super.getStateForPlacement(context);
    }

    public Door door() {
        return door;
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DoorBlockEntity(pos, state);
    }

    /** Celui qui pose le bloc en est le propriétaire : c'est lui qui choisit le code. */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (hasTop()) level.setBlock(pos.above(), ContentDoors.TOP.get().defaultBlockState(), Block.UPDATE_ALL);
        if (!level.isClientSide && placer instanceof Player player && level.getBlockEntity(pos) instanceof DoorBlockEntity entity) {
            entity.setOwner(player.getUUID());
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (door.locked() && !door.open()) return InteractionResult.PASS;   // bloqué : rien ne se passe
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof DoorBlockEntity entity) || entity.busy(level)) return InteractionResult.CONSUME;
        if (!(BuiltInRegistries.BLOCK.get(door.partner()) instanceof ContentDoorBlock)) return InteractionResult.PASS;
        if (door.enigme()) {
            if (player instanceof ServerPlayer sp && level instanceof ServerLevel server) Enigmes.clic(sp, server, pos, this, entity);
            return InteractionResult.CONSUME;
        }

        if (!door.open()) {
            if (door.code() && player instanceof ServerPlayer serverPlayer) {
                // Pavé numérique : taper le code, ou le choisir si le propriétaire n'en a pas encore mis.
                if (entity.hasCode()) {
                    Keypad.open(serverPlayer, pos, false);
                    return InteractionResult.CONSUME;
                }
                if (entity.canManage(player)) {
                    Keypad.open(serverPlayer, pos, true);
                    return InteractionResult.CONSUME;
                }
            }
            openFor(player, level, pos, state);
        } else if (!door.storage()) {
            // Rien à ranger dedans : un clic sur la porte ouverte la referme.
            if (level instanceof ServerLevel server) closeDoor(server, pos, entity);
        } else if (player instanceof ServerPlayer serverPlayer) {
            // Déjà ouvert : on voit tout de suite son contenu.
            showContents(serverPlayer, entity, state);
        }
        return InteractionResult.CONSUME;
    }

    /**
     * Fermé -> ouvert tout de suite : c'est le bloc ouvert qui fait pivoter sa porte.
     * Quand elle a fini (voir tick), le contenu s'ouvre pour ce joueur.
     */
    void openFor(Player player, Level level, BlockPos pos, BlockState state) {
        if (door.open() || !swap(level, pos, state)) return;
        if (level.getBlockEntity(pos) instanceof DoorBlockEntity opened) {
            opened.busyUntil = level.getGameTime() + ANIMATION_TICKS;
            if (door.storage()) {   // sans rangement, la porte reste simplement ouverte
                opened.pendingViewer = player.getUUID();
                level.scheduleTick(pos, level.getBlockState(pos).getBlock(), ANIMATION_TICKS);
            }
        }
        playOpen(level, pos);
    }

    private void playOpen(Level level, BlockPos pos) {
        if (door.drawer()) {
            // Caisse enregistreuse : petite sonnerie, puis le tiroir qui sort.
            level.playSound(null, pos, SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.BLOCKS, 0.7f, 1.6f);
            level.playSound(null, pos, SoundEvents.BARREL_OPEN, SoundSource.BLOCKS, 0.8f, 1.4f);
        } else {
            level.playSound(null, pos, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1f, 0.9f);
        }
    }

    /**
     * Ouvre le bloc sans joueur (le PNJ marchand qui ouvre sa caisse). Faux si ce n'est pas un bloc fermé
     * qui peut s'ouvrir, ou s'il bouge déjà.
     */
    public static boolean openAuto(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof ContentDoorBlock block) || block.door.open() || block.door.locked()) return false;
        if (level.getBlockEntity(pos) instanceof DoorBlockEntity entity && entity.busy(level)) return false;
        if (!block.swap(level, pos, state)) return false;
        if (level.getBlockEntity(pos) instanceof DoorBlockEntity opened) opened.busyUntil = level.getGameTime() + ANIMATION_TICKS;
        block.playOpen(level, pos);
        return true;
    }

    /** Referme le bloc sans joueur, s'il est ouvert et que personne ne regarde dedans. */
    public static void closeAuto(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ContentDoorBlock block && block.door.open()
                && level.getBlockEntity(pos) instanceof DoorBlockEntity entity && !entity.busy(level) && entity.viewers() == 0) {
            block.closeDoor(level, pos, entity);
        }
    }

    /** Ouvert -> la porte se referme chez les joueurs, puis le bloc redevient fermé (voir tick). */
    void closeDoor(ServerLevel level, BlockPos pos, DoorBlockEntity entity) {
        if (entity.closing) return;
        entity.closing = true;
        entity.busyUntil = Long.MAX_VALUE;
        level.blockEvent(pos, this, EVENT_CLOSE, 0);
        level.scheduleTick(pos, this, ANIMATION_TICKS);
    }

    /** L'écran du coffre : ses 9 cases et l'inventaire du joueur. Le fermer referme la porte. */
    private void showContents(ServerPlayer player, DoorBlockEntity entity, BlockState state) {
        if (door.enigme()) {
            Enigmes.montrer(player, player.serverLevel(), entity.getBlockPos(), entity);
            return;
        }
        // Titre : le nom du bloc fermé (« Coffre-fort », pas « Coffre-fort (ouvert) »).
        Block named = door.open() ? BuiltInRegistries.BLOCK.get(door.partner()) : this;
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new SafeMenu(id, inventory, entity.items()),
                named.getName()));
    }

    /**
     * Bloc ouvert : soit la porte a fini de se refermer (il redevient fermé),
     * soit elle a fini de s'ouvrir et le contenu s'affiche pour celui qui a tapé le code.
     */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!(level.getBlockEntity(pos) instanceof DoorBlockEntity entity)) return;
        if (!door.open()) {
            if (door.enigme()) Enigmes.reapparaitre(level, pos, state, entity);
            return;
        }
        if (entity.closing) {
            if (swap(level, pos, state)) {
                if (door.enigme() && level.getBlockEntity(pos) instanceof DoorBlockEntity now) Enigmes.programmer(level, pos, now);
                if (door.drawer()) level.playSound(null, pos, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 0.8f, 1.5f);
                else level.playSound(null, pos, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1f, 0.9f);
            }
            return;
        }
        if (entity.refermer) {   // coffre énigme déjà vidé
            entity.refermer = false;
            if (!Enigmes.regarde(level, pos, null)) closeDoor(level, pos, entity);
            return;
        }
        UUID who = entity.pendingViewer;
        entity.pendingViewer = null;
        if (who == null) return;
        if (level.getPlayerByUUID(who) instanceof ServerPlayer player && player.isAlive()
                && player.distanceToSqr(Vec3.atCenterOf(pos)) <= 8 * 8) {
            showContents(player, entity, state);
        } else if (entity.viewers() == 0) {
            closeDoor(level, pos, entity);   // parti entre-temps : on ne laisse pas le coffre ouvert
        }
    }

    /** Remplace ce bloc par l'autre version (même orientation), en gardant le propriétaire et le code. */
    private boolean swap(Level level, BlockPos pos, BlockState state) {
        if (!(BuiltInRegistries.BLOCK.get(door.partner()) instanceof ContentDoorBlock partner)) return false;
        DoorBlockEntity old = level.getBlockEntity(pos) instanceof DoorBlockEntity e ? e : null;
        level.setBlock(pos, partner.defaultBlockState().setValue(FACING, state.getValue(FACING)), Block.UPDATE_ALL);
        if (old != null && level.getBlockEntity(pos) instanceof DoorBlockEntity now) now.copyLock(old);
        return true;
    }

    /** Coffre cassé (et pas remplacé par son autre version) : il sort de la liste du menu staff. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!(newState.getBlock() instanceof ContentDoorBlock)) {
            // Cassé : son contenu tombe par terre.
            if (level.getBlockEntity(pos) instanceof DoorBlockEntity entity) Containers.dropContents(level, pos, entity.items());
            if (level instanceof ServerLevel server) {
                Safes.remove(server, pos);
                if (door.enigme() && level.getBlockEntity(pos) instanceof DoorBlockEntity entity) Enigmes.casse(server, pos, entity);
            }
            if (level.getBlockState(pos.above()).is(ContentDoors.TOP.get())) level.removeBlock(pos.above(), false);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected boolean triggerEvent(BlockState state, Level level, BlockPos pos, int id, int param) {
        BlockEntity entity = level.getBlockEntity(pos);
        return entity != null && entity.triggerEvent(id, param);
    }
}
