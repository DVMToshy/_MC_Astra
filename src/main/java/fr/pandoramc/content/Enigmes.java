package fr.pandoramc.content;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import fr.pandoramc.cadre.CadreBlock;
import fr.pandoramc.cadre.CadreBlockEntity;
import fr.pandoramc.loot.Loot;
import fr.pandoramc.loot.LootMenu;
import fr.pandoramc.loot.LootNetwork;
import fr.pandoramc.staff.ClientStaff;
import fr.pandoramc.staff.Grade;
import fr.pandoramc.staff.Staff;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Coffres énigmes (blocs avec "enigme": true) : leur code est écrit sur un cadre photo posé dans le monde.
 * Le staff (ou un joueur en créatif) les relie : accroupi + clic droit sur le coffre, puis clic droit sur le cadre. Le serveur tire
 * un code, l'écrit sur la photo, et le coffre ne s'ouvre plus qu'avec ce code. Dedans : le loot réglé dans Systèmes › Loot.
 * Quand le loot réapparaît, un nouveau code peut remplacer l'ancien, sur le coffre et sur la photo.
 */
public final class Enigmes {
    /** Temps pour cliquer sur la photo après avoir choisi le coffre. */
    private static final int DELAI = 20 * 120;
    /** Il faut être tout contre le coffre pour l'ouvrir (la fouille se ferme quand on s'éloigne). */
    private static final double PRES = 2.5;

    private record Choix(GlobalPos coffre, long fin) {}

    /** Serveur : coffre choisi par chaque membre du staff, en attente de sa photo. */
    private static final Map<UUID, Choix> CHOIX = new HashMap<>();

    private Enigmes() {}

    public static boolean est(Block block) {
        return block instanceof ContentDoorBlock b && b.door().enigme();
    }

    /** Coffre énigme fermé (celui qu'on pose) : la version ouverte n'apparaît que pendant la fouille. */
    public static boolean estFerme(Block block) {
        return block instanceof ContentDoorBlock b && b.door().enigme() && !b.door().open();
    }

    private static boolean peutRelier(Player player) {
        if (player.isCreative()) return true;
        return player instanceof ServerPlayer sp ? Staff.shown(sp) != Grade.AUCUN : player.level().isClientSide && ClientStaff.grade != Grade.AUCUN;
    }

    private static void dire(Player player, String texte) {
        player.displayClientMessage(Component.literal(texte), true);
    }

    // ---------------------------------------------------------------- relier un coffre à une photo

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void surClic(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (event.getHand() != InteractionHand.MAIN_HAND || player.isSpectator() || !peutRelier(player)) return;
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        if (level.getBlockState(pos).is(ContentDoors.TOP.get())) pos = pos.below();
        Block block = level.getBlockState(pos).getBlock();
        if (est(block)) {
            // Un autre bloc en main : on le pose contre le coffre, comme d'habitude.
            if (!player.isShiftKeyDown() || construit(event.getItemStack())) return;
            fini(event);
            if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) choisir(sp, sl, pos.immutable());
        } else if (block instanceof CadreBlock c && c.vide() == null) {
            if (level.isClientSide) {
                if (player.isShiftKeyDown() && !construit(event.getItemStack())) fini(event);
                return;
            }
            if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl) || !(level.getBlockEntity(pos) instanceof CadreBlockEntity cadre)) return;
            Choix choix = CHOIX.remove(player.getUUID());
            if (choix != null && sl.getServer().overworld().getGameTime() <= choix.fin()) {
                fini(event);
                if (!choix.coffre().dimension().equals(level.dimension())) dire(sp, "Le coffre énigme et la photo doivent être dans le même monde.");
                else relier(sp, sl, choix.coffre().pos(), cadre);
            } else if (player.isShiftKeyDown() && !construit(event.getItemStack())) {
                fini(event);
                BlockPos lie = cadre.coffre();
                dire(sp, lie == null ? "Choisis d'abord un coffre énigme : accroupi + clic droit dessus."
                        : "Cette photo donne le code du coffre énigme en " + lie.getX() + " " + lie.getY() + " " + lie.getZ() + ".");
            }
        }
    }

    /** Un bloc à poser en main (sauf un coffre ou un cadre, qu'on a souvent encore en main juste après les avoir posés). */
    private static boolean construit(ItemStack stack) {
        return stack.getItem() instanceof BlockItem b && !(b.getBlock() instanceof ContentDoorBlock) && !(b.getBlock() instanceof CadreBlock);
    }

    private static void fini(PlayerInteractEvent.RightClickBlock event) {
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    private static void choisir(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof DoorBlockEntity coffre)) return;
        CHOIX.put(player.getUUID(), new Choix(GlobalPos.of(level.dimension(), pos), player.server.overworld().getGameTime() + DELAI));
        signe(player, level, pos);
        level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.5F, 1.4F);
        dire(player, (coffre.hasCode() ? "Coffre énigme choisi (code actuel : " + coffre.code() + ")." : "Coffre énigme choisi.")
                + " Maintenant, clic droit sur une photo posée.");
    }

    private static void relier(ServerPlayer player, ServerLevel level, BlockPos pos, CadreBlockEntity cadre) {
        if (!est(level.getBlockState(pos).getBlock()) || !(level.getBlockEntity(pos) instanceof DoorBlockEntity coffre)) {
            dire(player, "Ce coffre énigme n'existe plus.");
            return;
        }
        BlockPos photo = cadre.getBlockPos().immutable();
        // Un coffre a une seule photo, une photo un seul coffre : on défait les anciens liens.
        if (coffre.cadre != null && !coffre.cadre.equals(photo)) effacer(level, coffre.cadre, pos);
        if (cadre.coffre() != null && !cadre.coffre().equals(pos) && level.getBlockEntity(cadre.coffre()) instanceof DoorBlockEntity ancien
                && photo.equals(ancien.cadre)) ancien.relier("", null);
        String code = tirer(level, coffre);
        coffre.relier(code, photo);
        cadre.ecrire(code, pos.immutable());
        signe(player, level, photo);
        signe(player, level, pos);
        level.playSound(null, photo, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.BLOCKS, 0.8F, 1.1F);
        dire(player, "Relié ! Le code " + code + " est écrit sur la photo et ouvre le coffre énigme.");
    }

    private static String tirer(ServerLevel level, DoorBlockEntity coffre) {
        String code;
        do code = String.format("%04d", level.random.nextInt(10000)); while (code.equals(coffre.code()));
        return code;
    }

    /** Efface le code de la photo, si elle est bien reliée à ce coffre. */
    private static void effacer(ServerLevel level, BlockPos photo, BlockPos coffre) {
        if (level.getBlockEntity(photo) instanceof CadreBlockEntity cadre && coffre.equals(cadre.coffre())) cadre.ecrire("", null);
    }

    /** Petites étincelles, vues seulement par celui qui relie. */
    private static void signe(ServerPlayer player, ServerLevel level, BlockPos pos) {
        Vec3 c = Vec3.atCenterOf(pos);
        level.sendParticles(player, ParticleTypes.WAX_ON, true, c.x, c.y, c.z, 14, 0.4, 0.4, 0.4, 0.5);
    }

    // ---------------------------------------------------------------- ouvrir

    /** Clic droit normal : le pavé numérique, ou la porte si elle est restée ouverte. */
    static void clic(ServerPlayer player, ServerLevel level, BlockPos pos, ContentDoorBlock block, DoorBlockEntity coffre) {
        if (player.position().distanceToSqr(Vec3.atBottomCenterOf(pos)) > PRES * PRES) {
            dire(player, "Approche-toi du coffre");
        } else if (block.door().open()) {
            if (regarde(level, pos, null)) montrer(player, level, pos, coffre);
            else block.closeDoor(level, pos, coffre);
        } else if (coffre.hasCode()) {
            Keypad.open(player, pos, false);
        } else {
            level.playSound(null, pos, SoundEvents.CHEST_LOCKED, SoundSource.BLOCKS, 0.7F, 1.2F);
            dire(player, peutRelier(player) ? "Coffre énigme sans photo : accroupi + clic droit dessus, puis clic droit sur une photo posée." : "Verrouillé");
        }
    }

    /** La porte vient de s'ouvrir : le loot, ou rien s'il a déjà été pris (la porte se referme alors toute seule). */
    static void montrer(ServerPlayer player, ServerLevel level, BlockPos pos, DoorBlockEntity coffre) {
        Loot.Category loot = Loot.forBlock(level.getBlockState(pos).getBlock());
        long fin = loot == null ? 0 : LootNetwork.fouiller(player, level, pos, loot, coffre.renouveler);
        if (fin != coffre.renouveler) {
            coffre.renouveler = fin;
            coffre.setChanged();
        }
        if (!regarde(level, pos, null)) {
            coffre.refermer = true;
            coffre.busyUntil = level.getGameTime() + 20;
            level.scheduleTick(pos, level.getBlockState(pos).getBlock(), 20);
        }
    }

    /** Quelqu'un (à part ce joueur) fouille-t-il ce coffre ? */
    static boolean regarde(ServerLevel level, BlockPos pos, Player sauf) {
        for (ServerPlayer p : level.players()) if (p != sauf && p.containerMenu instanceof LootMenu m && pos.equals(m.pos())) return true;
        return false;
    }

    /** Un joueur ferme la fouille : le dernier referme la porte. */
    public static void quitte(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        if (level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof ContentDoorBlock block && block.door().enigme() && block.door().open()
                && level.getBlockEntity(pos) instanceof DoorBlockEntity coffre && !regarde(level, pos, player)) block.closeDoor(level, pos, coffre);
    }

    // ---------------------------------------------------------------- réapparition

    /** Coffre refermé : on se réveille quand son loot réapparaît. */
    static void programmer(ServerLevel level, BlockPos pos, DoorBlockEntity coffre) {
        if (coffre.renouveler <= 0) return;
        long reste = Math.max(1, coffre.renouveler - level.getGameTime());
        level.getBlockTicks().clearArea(new BoundingBox(pos));   // un ancien réveil au même endroit empêcherait le nouveau
        level.scheduleTick(pos, level.getBlockState(pos).getBlock(), (int) Math.min(reste, Integer.MAX_VALUE));
    }

    /** Le loot est revenu : nouveau code sur le coffre et sur sa photo (si c'est réglé ainsi, et si la photo est toujours là). */
    static void reapparaitre(ServerLevel level, BlockPos pos, BlockState state, DoorBlockEntity coffre) {
        if (coffre.renouveler <= 0) return;
        if (level.getGameTime() < coffre.renouveler) {
            programmer(level, pos, coffre);
            return;
        }
        coffre.renouveler = 0;
        coffre.setChanged();
        Loot.Category loot = Loot.forBlock(state.getBlock());
        if (loot == null || !loot.nouveauCode() || coffre.cadre == null) return;
        if (!(level.getBlockEntity(coffre.cadre) instanceof CadreBlockEntity cadre) || !pos.equals(cadre.coffre())) return;
        String code = tirer(level, coffre);
        coffre.relier(code, coffre.cadre);
        cadre.ecrire(code, pos.immutable());
    }

    /** Coffre cassé : la photo perd son code. */
    static void casse(ServerLevel level, BlockPos pos, DoorBlockEntity coffre) {
        LootNetwork.oublier(level, pos);
        if (coffre.cadre != null && level.isLoaded(coffre.cadre)) effacer(level, coffre.cadre, pos);
    }

    @SubscribeEvent
    public static void surDepart(PlayerEvent.PlayerLoggedOutEvent event) {
        CHOIX.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void surArret(ServerStoppedEvent event) {
        CHOIX.clear();
    }
}
