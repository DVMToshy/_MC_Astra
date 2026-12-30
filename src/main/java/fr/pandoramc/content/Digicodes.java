package fr.pandoramc.content;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonObject;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.immobilier.Logement;
import fr.pandoramc.mob.Mobs;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

/**
 * Digicodes et portes à code. Un digicode ouvre la porte à laquelle il est relié : une porte en fer, ou la porte blindée
 * ({@link PorteBlindee}), qui a aussi son propre digicode intégré. Une porte double s'ouvre en entier. Plusieurs digicodes du même joueur peuvent commander la même porte
 * (un dehors, un dedans) : ils ont alors le même code. Le code se choisit une fois, ensuite seul le staff le change (menu F6).
 */
public final class Digicodes {
    /** Portée du lien entre un digicode et sa porte, et portée de la recherche automatique à la pose (blocs). */
    static final int PORTEE = 8;
    private static final int AUTO = 3;
    /** Temps d'ouverture, et temps du voyant rouge (ticks). */
    private static final int OUVERTURE = 100, ROUGE = 25;
    /** Temps pour cliquer sur la porte après avoir choisi le digicode. */
    private static final int DELAI = 20 * 120;

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);
    private static final List<DeferredBlock<? extends Block>> DIGICODES = new ArrayList<>(), PORTES = new ArrayList<>();
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DigicodeBlockEntity>> DIGICODE = BLOCK_ENTITIES.register("digicode",
            () -> BlockEntityType.Builder.of(DigicodeBlockEntity::new, DIGICODES.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PorteBlindeeEntity>> PORTE = BLOCK_ENTITIES.register("porte_blindee",
            () -> BlockEntityType.Builder.of(PorteBlindeeEntity::new, PORTES.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    private record Choix(GlobalPos digicode, long fin) {}

    /** Serveur : digicode choisi par chaque joueur, en attente de sa porte. */
    private static final Map<UUID, Choix> CHOIX = new HashMap<>();

    private Digicodes() {}

    static void add(DeferredBlock<? extends Block> block) {
        DIGICODES.add(block);
    }

    /** Bloc de contenu "porte" : une vraie porte de Minecraft, de deux blocs de haut. */
    static DeferredBlock<PorteBlindee> porte(String id, JsonObject json) {
        DeferredBlock<PorteBlindee> block = PandoraMC.BLOCKS.register(id, () -> new PorteBlindee(json.get("hardness").getAsFloat(), !json.has("interieur")));
        PORTES.add(block);
        return block;
    }

    private static void dire(Player player, String texte) {
        player.displayClientMessage(Component.literal(texte), true);
    }

    // ---------------------------------------------------------------- portes

    /** Une porte qu'un digicode peut commander : celles qui ne s'ouvrent pas à la main. */
    static boolean aCode(BlockState state) {
        return state.getBlock() instanceof DoorBlock d && !d.type().canOpenByHand();
    }

    private static BlockPos bas(BlockState state, BlockPos pos) {
        return state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos.immutable();
    }

    /** L'autre battant d'une porte double, ou null. */
    @Nullable
    private static BlockPos battant(Level level, BlockPos porte) {
        BlockState s = level.getBlockState(porte);
        Direction f = s.getValue(DoorBlock.FACING);
        boolean gauche = s.getValue(DoorBlock.HINGE) == net.minecraft.world.level.block.state.properties.DoorHingeSide.LEFT;
        BlockPos q = porte.relative(gauche ? f.getClockWise() : f.getCounterClockWise());
        BlockState t = level.getBlockState(q);
        return t.is(s.getBlock()) && t.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER && t.getValue(DoorBlock.FACING) == f
                && t.getValue(DoorBlock.HINGE) != s.getValue(DoorBlock.HINGE) && memeProprietaire(level, porte, q) ? q : null;
    }

    /** Deux portes blindées de joueurs différents, côte à côte, ne forment pas une porte double : chacun la sienne. */
    private static boolean memeProprietaire(Level level, BlockPos a, BlockPos b) {
        return !(level.getBlockEntity(a) instanceof PorteBlindeeEntity x) || !(level.getBlockEntity(b) instanceof PorteBlindeeEntity y) || java.util.Objects.equals(x.owner(), y.owner());
    }

    /** Tous les battants de la porte (1 ou 2), vide si elle n'est plus là. */
    private static List<BlockPos> battants(Level level, @Nullable BlockPos porte) {
        if (porte == null || !level.isLoaded(porte) || !aCode(level.getBlockState(porte))) return List.of();
        BlockPos autre = battant(level, porte);
        return autre == null ? List.of(porte) : List.of(porte, autre);
    }

    /** Les digicodes reliés à cette porte. */
    private static List<DigicodeBlockEntity> digicodes(Level level, List<BlockPos> battants) {
        List<DigicodeBlockEntity> out = new ArrayList<>();
        if (battants.isEmpty()) return out;
        BlockPos p = battants.get(0);
        int r = PORTEE + 1;
        for (int x = p.getX() - r >> 4; x <= p.getX() + r >> 4; x++) for (int z = p.getZ() - r >> 4; z <= p.getZ() + r >> 4; z++) {
            if (!level.hasChunk(x, z)) continue;
            for (var be : level.getChunk(x, z).getBlockEntities().values()) {
                if (be instanceof DigicodeBlockEntity d && !d.isRemoved() && d.porte() != null && battants.contains(d.porte())) out.add(d);
            }
        }
        return out;
    }

    /** Tous les digicodes de la même porte que celui-ci, lui compris. */
    private static List<DigicodeBlockEntity> groupe(Level level, DigicodeBlockEntity be) {
        List<DigicodeBlockEntity> l = digicodes(level, battants(level, be.porte()));
        if (!l.contains(be)) l.add(be);
        return l;
    }

    /** Le même code pour tous les digicodes de cette porte. */
    static void code(ServerLevel level, DigicodeBlockEntity be, String code) {
        for (DigicodeBlockEntity d : groupe(level, be)) d.setCode(code);
    }

    // ---------------------------------------------------------------- relier

    /** Pourquoi ce joueur ne peut pas relier ce digicode à cette porte, ou null. */
    @Nullable
    private static String refus(ServerPlayer player, ServerLevel level, DigicodeBlockEntity be, BlockPos porte) {
        if (!be.getBlockPos().closerThan(porte, PORTEE)) return "La porte est trop loin du digicode (" + PORTEE + " blocs au plus).";
        List<BlockPos> battants = battants(level, porte);
        if (battants.isEmpty()) return "Cette porte n'existe plus.";
        for (BlockPos q : battants) if (!Logement.peutConstruire(player, q)) return "Cette porte est dans un logement privé.";
        for (DigicodeBlockEntity d : digicodes(level, battants)) if (d != be && !d.canManage(player)) return "Cette porte a déjà le digicode de quelqu'un d'autre.";
        return null;
    }

    private static void relier(ServerPlayer player, ServerLevel level, DigicodeBlockEntity be, BlockPos porte) {
        // La porte d'avant ne reste pas ouverte.
        if (be.etat() == DigicodeBlock.OUVERT) fermer(level, be);
        String code = "";
        for (DigicodeBlockEntity d : digicodes(level, battants(level, porte))) if (d != be && d.hasCode()) code = d.code();
        be.setPorte(porte);
        if (!code.isEmpty()) be.setCode(code);
        else if (be.hasCode()) code(level, be, be.code());
        signe(player, level, be.getBlockPos());
        signe(player, level, porte);
        level.playSound(null, be.getBlockPos(), SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 0.6F, 1.6F);
        // Nom de l'objet : c'est lui qui porte le nom français des blocs de contenu.
        player.displayClientMessage(Component.literal("Digicode relié : ").append(new ItemStack(level.getBlockState(porte).getBlock()).getHoverName())
                .append(". " + (!code.isEmpty() ? "Même code que l'autre digicode de cette porte." : be.hasCode() ? "Il garde son code." : "Clic droit dessus pour choisir le code.")), true);
    }

    private static void signe(ServerPlayer player, ServerLevel level, BlockPos pos) {
        Vec3 c = Vec3.atCenterOf(pos);
        level.sendParticles(player, net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER, true, c.x, c.y, c.z, 10, 0.35, 0.35, 0.35, 0);
    }

    /** Vient d'être posé : il se relie à la porte à code la plus proche. */
    static void pose(ServerPlayer player, ServerLevel level, DigicodeBlockEntity be) {
        BlockPos ici = be.getBlockPos(), choisie = null;
        for (BlockPos q : BlockPos.betweenClosed(ici.offset(-AUTO, -2, -AUTO), ici.offset(AUTO, 1, AUTO))) {
            BlockState s = level.getBlockState(q);
            if (!aCode(s) || s.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER) continue;
            if (choisie != null && q.distSqr(ici) >= choisie.distSqr(ici)) continue;
            if (refus(player, level, be, q.immutable()) == null) choisie = q.immutable();
        }
        if (choisie != null) relier(player, level, be, choisie);
        else dire(player, "Pas de porte en fer ou blindée à côté : Maj + clic droit sur le digicode, puis clic droit sur la porte.");
    }

    /** Une porte blindée vient d'être posée, avec son digicode : même code que son autre battant ou que ses digicodes au mur. */
    static void porte(ServerPlayer player, ServerLevel level, PorteBlindeeEntity be) {
        be.setOwner(player.getUUID());
        for (DigicodeBlockEntity d : groupe(level, be)) {
            if (d == be || !d.hasCode() || !d.canManage(player)) continue;
            be.setCode(d.code());
            dire(player, "Porte double : même code que l'autre battant.");
            return;
        }
        dire(player, "Clic droit sur la porte pour choisir son code.");
    }

    /** Toutes les portes à code, pour leur dessin. */
    public static List<String> portes() {
        return PORTES.stream().map(p -> p.getId().getPath()).toList();
    }

    /** Clic sur la porte blindée : le digicode dehors ; dedans elle s'ouvre sans code, sauf une cellule. */
    static void clicPorte(ServerPlayer player, ServerLevel level, PorteBlindeeEntity be, boolean dedans) {
        if (dedans && be.etat() != DigicodeBlock.OUVERT) {
            if (!((PorteBlindee) be.getBlockState().getBlock()).ouvreDedans) {
                dire(player, "Verrouillée : le digicode est de l'autre côté.");
                return;
            }
            level.playSound(null, be.getBlockPos(), SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.7F, 0.6F);
            ouvrir(player, level, be);
        } else clic(player, level, be);
    }

    /** Un bloc à poser en main (sauf un digicode ou une porte, qu'on tient souvent encore après les avoir posés). */
    private static boolean construit(ItemStack stack) {
        return stack.getItem() instanceof BlockItem b && !(b.getBlock() instanceof DigicodeBlock) && !(b.getBlock() instanceof DoorBlock);
    }

    /** Maj + clic droit sur le digicode, puis clic droit sur une porte. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void surClic(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (event.getHand() != InteractionHand.MAIN_HAND || player.isSpectator()) return;
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof DigicodeBlock) {
            if (!player.isShiftKeyDown() || construit(event.getItemStack())) return;
            fini(event);
            if (!(player instanceof ServerPlayer sp) || !(level.getBlockEntity(pos) instanceof DigicodeBlockEntity be)) return;
            if (!be.canManage(player)) {
                dire(player, "Ce digicode n'est pas à toi.");
                return;
            }
            CHOIX.put(player.getUUID(), new Choix(GlobalPos.of(level.dimension(), pos.immutable()), sp.server.overworld().getGameTime() + DELAI));
            signe(sp, sp.serverLevel(), pos);
            dire(player, "Digicode choisi. Maintenant, clic droit sur la porte en fer ou la porte blindée.");
        } else if (player instanceof ServerPlayer sp && CHOIX.containsKey(player.getUUID()) && state.getBlock() instanceof DoorBlock) {
            Choix choix = CHOIX.remove(player.getUUID());
            if (sp.server.overworld().getGameTime() > choix.fin() || !choix.digicode().dimension().equals(level.dimension())) return;
            fini(event);
            if (!aCode(state)) {
                CHOIX.put(player.getUUID(), choix);
                dire(player, "Cette porte s'ouvre à la main : prends une porte en fer ou une porte blindée.");
                return;
            }
            ServerLevel sl = sp.serverLevel();
            if (!sl.isLoaded(choix.digicode().pos()) || !(sl.getBlockEntity(choix.digicode().pos()) instanceof DigicodeBlockEntity be) || !be.canManage(player)) {
                dire(player, "Ce digicode n'existe plus.");
                return;
            }
            BlockPos porte = bas(state, pos);
            String non = refus(sp, sl, be, porte);
            if (non != null) dire(player, non);
            else relier(sp, sl, be, porte);
        }
    }

    private static void fini(PlayerInteractEvent.RightClickBlock event) {
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    // ---------------------------------------------------------------- ouvrir

    static void clic(ServerPlayer player, ServerLevel level, DigicodeBlockEntity be) {
        List<BlockPos> battants = battants(level, be.porte());
        if (battants.isEmpty()) {
            dire(player, be.canManage(player) ? "Relié à aucune porte : Maj + clic droit sur le digicode, puis clic droit sur la porte." : "Ce digicode n'est relié à aucune porte.");
        } else if (!be.hasCode()) {
            if (be.canManage(player)) Keypad.open(player, be.getBlockPos(), true);
            else dire(player, "Ce digicode n'a pas encore de code.");
        } else if (be.etat() == DigicodeBlock.OUVERT) {
            fermer(level, be);   // déjà ouverte : un clic la referme tout de suite
        } else Keypad.open(player, be.getBlockPos(), false);
    }

    /** Code tapé (ou choisi) sur le pavé : vrai s'il est bon, et la porte s'ouvre. */
    static boolean saisie(ServerPlayer player, ServerLevel level, DigicodeBlockEntity be, boolean choisir, String code) {
        if (!code.matches("[0-9]{4}") || battants(level, be.porte()).isEmpty()) return false;
        if (choisir) {
            if (be.hasCode() || !be.canManage(player)) return false;
            code(level, be, code);
        } else {
            if (!be.hasCode() || level.getGameTime() < be.lockedUntil) return false;
            if (!be.code().equals(code)) {
                // Tous les digicodes de la porte attendent, sinon on essaierait deux fois plus vite.
                for (DigicodeBlockEntity d : groupe(level, be)) d.lockedUntil = level.getGameTime() + 20;
                if (be.etat() != DigicodeBlock.OUVERT) {
                    be.setEtat(level, DigicodeBlock.REFUS);
                    level.scheduleTick(be.getBlockPos(), be.getBlockState().getBlock(), ROUGE);
                }
                // Celui qui tape l'entend déjà par son écran (KeypadScreen) : ici, c'est pour les autres.
                level.playSound(player, be.getBlockPos(), Mobs.DIGICODE_ECHEC.get(), SoundSource.BLOCKS, 0.8F, 1F);
                return false;
            }
        }
        level.playSound(player, be.getBlockPos(), Mobs.DIGICODE_REUSSITE.get(), SoundSource.BLOCKS, 0.8F, 1F);
        ouvrir(player, level, be);
        return true;
    }

    /** Ouvre la porte pour quelques secondes. */
    private static void ouvrir(ServerPlayer player, ServerLevel level, DigicodeBlockEntity be) {
        bouger(level, be, player, true);
        for (DigicodeBlockEntity d : groupe(level, be)) {
            d.setEtat(level, DigicodeBlock.OUVERT);
            d.fermeture = level.getGameTime() + OUVERTURE;
            d.setChanged();
            level.scheduleTick(d.getBlockPos(), d.getBlockState().getBlock(), OUVERTURE);
        }
    }

    private static void bouger(ServerLevel level, DigicodeBlockEntity be, @Nullable Player player, boolean ouvrir) {
        for (BlockPos q : battants(level, be.porte())) {
            BlockState s = level.getBlockState(q);
            ((DoorBlock) s.getBlock()).setOpen(player, level, s, q, ouvrir);
        }
    }

    static void fermer(ServerLevel level, DigicodeBlockEntity be) {
        bouger(level, be, null, false);
        for (DigicodeBlockEntity d : groupe(level, be)) {
            d.fermeture = 0;
            d.setChanged();
            d.setEtat(level, DigicodeBlock.ATTENTE);
        }
    }

    static void tick(ServerLevel level, DigicodeBlockEntity be) {
        int etat = be.etat();
        if (etat == DigicodeBlock.REFUS) be.setEtat(level, DigicodeBlock.ATTENTE);
        if (etat != DigicodeBlock.OUVERT) return;
        long reste = be.fermeture - level.getGameTime();
        // Rouverte entre-temps, zone de la porte pas chargée, ou quelqu'un dans le passage : on attend encore.
        boolean attendre = reste > 0 || be.porte() != null && !level.isLoaded(be.porte());
        for (BlockPos q : battants(level, be.porte())) attendre |= !level.getEntitiesOfClass(LivingEntity.class, new AABB(q).expandTowards(0, 1, 0), e -> !e.isSpectator()).isEmpty();
        if (attendre) level.scheduleTick(be.getBlockPos(), be.getBlockState().getBlock(), (int) Math.clamp(reste, 10, OUVERTURE));
        else fermer(level, be);
    }

    // ---------------------------------------------------------------- casser

    /** Un digicode et la porte blindée qu'il garde ne se cassent que par leur propriétaire ou un admin. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void surCasse(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player) || !(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos();
        BlockState state = event.getState();
        boolean refus = false;
        if (state.getBlock() instanceof DigicodeBlock) refus = level.getBlockEntity(pos) instanceof DigicodeBlockEntity be && !be.canManage(player);
        else if (state.getBlock() instanceof PorteBlindee) {
            for (DigicodeBlockEntity d : digicodes(level, battants(level, bas(state, pos)))) refus |= !d.canManage(player);
        }
        if (!refus) return;
        event.setCanceled(true);
        dire(player, state.getBlock() instanceof DigicodeBlock ? "Ce digicode n'est pas à toi." : "Cette porte n'est pas à toi.");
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
