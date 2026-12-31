package fr.pandoramc.immobilier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.food.Fridges;
import fr.pandoramc.content.DoorBlockEntity;
import fr.pandoramc.immobilier.Immobilier.Bien;
import fr.pandoramc.immobilier.Immobilier.Invite;
import fr.pandoramc.profil.Joueurs;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Chez soi : dès qu'un bien mesuré a un habitant, seuls lui, ceux qu'il autorise et les administrateurs y cassent, construisent et
 * ouvrent. L'habitant règle ces droits avec Maj + clic droit sur sa sonnette. Tout est vérifié ici, côté serveur.
 */
public final class Logement {
    /** Ce que l'habitant peut permettre. */
    public static final int CONSTRUIRE = 1, PORTES = 2, COFFRES = 4, UTILISER = 8, TOUT = 15;
    public static final int MAX_INVITES = 40;
    /** Droits d'une personne qu'on vient d'ajouter. */
    private static final int DEPART = PORTES | UTILISER;
    /** Demandes de l'écran. */
    public static final int TOUS = 0, AJOUTER = 1, REGLER = 2, RETIRER = 3, QUITTER = 4;

    /** Branché par le client. */
    public static Consumer<AccesPayload> surAcces = p -> {};
    /** Blocs qui font quelque chose quand on clique dessus. */
    private static final Map<Class<?>, Boolean> REAGIT = new ConcurrentHashMap<>();

    private Logement() {}

    // ---------------------------------------------------------------- droits

    /** Le logement habité qui contient cette case, ou null. */
    static Bien chez(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel s)) return null;
        for (Bien b : ImmobilierData.get(s.getServer()).habites()) if (b.terrain.pres(level, pos, 0)) return b;
        return null;
    }

    /** Cette case est-elle dans un logement habité ? (feu, liquides...) */
    public static boolean protege(Level level, BlockPos pos) {
        return chez(level, pos) != null;
    }

    /** Quelque chose (eau, piston...) passe-t-il de {@code de} à l'intérieur d'un logement habité dont il ne vient pas ? */
    public static boolean entre(Level level, BlockPos de, BlockPos vers) {
        Bien b = chez(level, vers);
        return b != null && !b.terrain.pres(level, de, 0);
    }

    private static boolean peut(Player p, Bien b, int droit) {
        if (b == null || p.getUUID().equals(b.habitant)) return true;
        Invite i = b.invite(p.getUUID());
        return ((b.tous | (i == null ? 0 : i.droits())) & droit) == droit || p instanceof ServerPlayer sp && ItemEditsNetwork.canEdit(sp);
    }

    /** Ce joueur peut-il construire (et brancher un digicode) à cet endroit ? */
    public static boolean peutConstruire(Player p, BlockPos pos) {
        return peut(p, chez(p.level(), pos), CONSTRUIRE);
    }

    /** Vrai (et on le lui dit) si ce joueur n'a pas ce droit ici. */
    private static boolean interdit(Player p, BlockPos pos, int droit) {
        Bien b = chez(p.level(), pos);
        if (peut(p, b, droit)) return false;
        refuser(p, b);
        return true;
    }

    private static void refuser(Player p, Bien b) {
        p.displayClientMessage(Component.literal(b.nom.isEmpty() ? "C'est un logement privé." : "« " + b.nom + " » est un logement privé."), true);
    }

    /** Le client a déjà montré le résultat de son geste : on lui rend les vrais blocs et ses objets. */
    private static void rendre(Player p, BlockPos pos) {
        if (!(p instanceof ServerPlayer sp) || sp.connection == null) return;
        for (BlockPos q : new BlockPos[]{pos, pos.above(), pos.below()}) sp.connection.send(new ClientboundBlockUpdatePacket(p.level(), q));
        sp.containerMenu.sendAllDataToRemote();
    }

    // ---------------------------------------------------------------- blocs

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void surFrappe(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START && !event.getLevel().isClientSide
                && interdit(event.getEntity(), event.getPos(), CONSTRUIRE)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void surCasse(BlockEvent.BreakEvent event) {
        if (interdit(event.getPlayer(), event.getPos(), CONSTRUIRE)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void surPose(BlockEvent.EntityPlaceEvent event) {
        // La sonnette a ses propres règles : l'agent la pose aussi chez un habitant.
        if (!(event.getEntity() instanceof Player p) || event.getPlacedBlock().getBlock() instanceof SonnetteBlock) return;
        List<BlockPos> cases = event instanceof BlockEvent.EntityMultiPlaceEvent m
                ? m.getReplacedBlockSnapshots().stream().map(BlockSnapshot::getPos).toList() : List.of(event.getPos());
        for (BlockPos q : cases) {
            if (!interdit(p, q, CONSTRUIRE)) continue;
            event.setCanceled(true);
            rendre(p, q);
            return;
        }
    }

    /** Le droit qu'il faut pour cliquer sur ce bloc, 0 s'il ne fait rien. */
    private static int besoin(Level level, BlockPos pos, BlockState state) {
        Block b = state.getBlock();
        if (b instanceof fr.pandoramc.content.DigicodeBlock || b instanceof fr.pandoramc.content.PorteBlindee) return 0;   // connaître le code suffit
        if (b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof fr.pandoramc.trappe.TrappeBlock || b instanceof FenceGateBlock || b instanceof ButtonBlock || b instanceof LeverBlock) return PORTES;
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof Container || be instanceof DoorBlockEntity || Fridges.estFroid(level, pos) || fr.pandoramc.loot.Loot.forBlock(b) != null
                || level.getCapability(Capabilities.ItemHandler.BLOCK, pos, state, be, null) != null) return COFFRES;
        return REAGIT.computeIfAbsent(b.getClass(), Logement::reagit) ? UTILISER : 0;
    }

    private static boolean reagit(Class<?> c) {
        for (; c != null && c != Block.class; c = c.getSuperclass()) {
            for (var m : c.getDeclaredMethods()) if (m.getName().equals("useWithoutItem") || m.getName().equals("useItemOn")) return true;
        }
        return false;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void surClic(PlayerInteractEvent.RightClickBlock event) {
        Level level = event.getLevel();
        Player p = event.getEntity();
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof SonnetteBlock) {
            if (!p.isShiftKeyDown()) return;
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (event.getHand() == InteractionHand.MAIN_HAND && p instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof SonnetteBlockEntity s) sonnette(sp, s);
            return;
        }
        if (level.isClientSide) return;
        ItemStack stack = event.getItemStack();
        Bien ici = chez(level, pos);
        // Accroupi avec un objet en main, le bloc ne réagit pas : on pose contre lui.
        boolean contre = p.isShiftKeyDown() && !(p.getMainHandItem().isEmpty() && p.getOffhandItem().isEmpty());
        int besoin = ici == null || contre ? 0 : besoin(level, pos, state);
        if (!peut(p, ici, besoin)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            refuser(p, ici);
            rendre(p, pos);
            return;
        }
        if (stack.isEmpty() || stack.getItem() instanceof SonnetteItem) return;
        Bien face = event.getFace() == null ? null : chez(level, pos.relative(event.getFace()));
        Bien non = !peut(p, ici, CONSTRUIRE) ? ici : !peut(p, face, CONSTRUIRE) ? face : null;
        if (non == null) return;
        // Manger, tirer... reste permis : seul l'objet appliqué sur le bloc est refusé.
        event.setUseItem(TriState.FALSE);
        if (besoin == 0 && stack.getItem() instanceof BlockItem) refuser(p, non);
        rendre(p, pos.relative(event.getFace() == null ? Direction.UP : event.getFace()));
    }

    /** Seaux : le jeu cherche lui-même la case visée. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void surObjet(PlayerInteractEvent.RightClickItem event) {
        Player p = event.getEntity();
        if (event.getLevel().isClientSide || !(event.getItemStack().getItem() instanceof BucketItem)) return;
        if (!(p.pick(p.blockInteractionRange(), 1F, event.getItemStack().is(Items.BUCKET)) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos face = hit.getBlockPos().relative(hit.getDirection());
        if (!interdit(p, hit.getBlockPos(), CONSTRUIRE) && !interdit(p, face, CONSTRUIRE)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
        rendre(p, hit.getBlockPos());
        rendre(p, face);
    }

    // ---------------------------------------------------------------- cadres, porte-armures, chariots

    private static boolean meuble(Entity e) {
        return e instanceof HangingEntity || e instanceof ArmorStand || e instanceof ContainerEntity;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void surEntite(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide || !meuble(event.getTarget()) || !interdit(event.getEntity(), event.getTarget().blockPosition(), COFFRES)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
        rendre(event.getEntity(), event.getTarget().blockPosition());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void surEntitePrecise(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getLevel().isClientSide || !meuble(event.getTarget()) || !interdit(event.getEntity(), event.getTarget().blockPosition(), COFFRES)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
        rendre(event.getEntity(), event.getTarget().blockPosition());
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void surCoup(AttackEntityEvent event) {
        if (!event.getEntity().level().isClientSide && meuble(event.getTarget())
                && interdit(event.getEntity(), event.getTarget().blockPosition(), CONSTRUIRE)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void surProjectile(ProjectileImpactEvent event) {
        Projectile pr = event.getProjectile();
        if (pr.level().isClientSide || !(event.getRayTraceResult() instanceof EntityHitResult hit) || !meuble(hit.getEntity())) return;
        Bien b = chez(pr.level(), hit.getEntity().blockPosition());
        if (b != null && !(pr.getOwner() instanceof Player p && peut(p, b, CONSTRUIRE))) event.setCanceled(true);
    }

    // ---------------------------------------------------------------- explosions, pistons, cultures

    @SubscribeEvent
    public static void surExplosion(ExplosionEvent.Detonate event) {
        Level level = event.getLevel();
        if (level.isClientSide) return;
        event.getAffectedBlocks().removeIf(q -> protege(level, q));
        event.getAffectedEntities().removeIf(e -> meuble(e) && protege(level, e.blockPosition()));
    }

    /** Un piston posé dehors ne pousse ni ne tire rien dans un logement. */
    @SubscribeEvent
    public static void surPiston(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level) || ImmobilierData.get(level.getServer()).habites().isEmpty()) return;
        PistonStructureResolver r = event.getStructureHelper();
        if (r == null || !r.resolve()) return;
        List<BlockPos> touches = new ArrayList<>(r.getToDestroy());
        for (BlockPos q : r.getToPush()) {
            touches.add(q);
            touches.add(q.relative(r.getPushDirection()));
        }
        for (BlockPos q : touches) {
            if (!entre(level, event.getPos(), q)) continue;
            event.setCanceled(true);
            return;
        }
    }

    @SubscribeEvent
    public static void surPietinement(BlockEvent.FarmlandTrampleEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Bien b = chez(level, event.getPos());
        if (b != null && !(event.getEntity() instanceof Player p && peut(p, b, CONSTRUIRE))) event.setCanceled(true);
    }

    // ---------------------------------------------------------------- écran de l'habitant

    /** Serveur → client : les accès de ce logement ; {@code ouvrir} faux = seulement mettre à jour l'écran ouvert. */
    public record AccesPayload(boolean ouvrir, String message, CompoundTag etat) implements CustomPacketPayload {
        public static final Type<AccesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "logement_acces"));
        public static final StreamCodec<ByteBuf, AccesPayload> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.BOOL, AccesPayload::ouvrir,
                ByteBufCodecs.STRING_UTF8, AccesPayload::message, ByteBufCodecs.TRUSTED_COMPOUND_TAG, AccesPayload::etat, AccesPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : {@code qui} est un pseudo (AJOUTER) ou l'identifiant d'un invité. */
    public record ReglerPayload(int bien, int action, String qui, int droits) implements CustomPacketPayload {
        public static final Type<ReglerPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "logement_regler"));
        public static final StreamCodec<ByteBuf, ReglerPayload> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, ReglerPayload::bien,
                ByteBufCodecs.VAR_INT, ReglerPayload::action, ByteBufCodecs.stringUtf8(40), ReglerPayload::qui, ByteBufCodecs.VAR_INT, ReglerPayload::droits,
                ReglerPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(PayloadRegistrar r) {
        r.playToClient(AccesPayload.TYPE, AccesPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> surAcces.accept(p)));
        r.playToServer(ReglerPayload.TYPE, ReglerPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) regler(sp, p);
        }));
    }

    /** Maj + clic droit : l'habitant règle les accès, l'agent ouvre la fiche du bien, un visiteur sonne. */
    private static void sonnette(ServerPlayer p, SonnetteBlockEntity s) {
        Bien b = s.fiche();
        if (b != null && b.supprime == 0) {
            if (maitre(p, b)) {
                envoyer(p, b, true, "");
                return;
            }
            if (ImmobilierNetwork.peut(p, b, 0)) {
                ImmobilierNetwork.envoyer(p, ImmobilierNetwork.FICHE, b.id, ImmobilierData.get(p.server).cleDuBien(b.id));
                return;
            }
        }
        SonnetteBlock.sonner(p, p.level(), s.getBlockPos(), s);
    }

    /** Seuls l'habitant et un administrateur règlent les accès. */
    private static boolean maitre(ServerPlayer p, Bien b) {
        return b.habitant != null && (p.getUUID().equals(b.habitant) || ItemEditsNetwork.canEdit(p));
    }

    private static void envoyer(ServerPlayer p, Bien b, boolean ouvrir, String message) {
        CompoundTag t = new CompoundTag();
        t.putInt("Bien", b.id);
        t.putString("Nom", b.nom);
        t.putString("Habitant", p.getUUID().equals(b.habitant) ? "" : b.habitantNom);
        t.putBoolean("Acquis", b.acquis);
        t.putBoolean("Mesure", b.terrain != null && b.terrain.haut() > 0);
        t.putInt("Tous", b.tous);
        if (b.expulsion != null && b.expulsion.fin() > 0) t.putString("Depart", Expulsions.date(b.expulsion.fin()));
        ListTag l = new ListTag(), autour = new ListTag();
        for (Invite i : b.invites) l.add(i.save());
        t.put("Invites", l);
        for (ServerPlayer q : p.server.getPlayerList().getPlayers()) {
            if (!q.getUUID().equals(b.habitant) && b.invite(q.getUUID()) == null) autour.add(StringTag.valueOf(q.getGameProfile().getName()));
        }
        t.put("Connectes", autour);
        PacketDistributor.sendToPlayer(p, new AccesPayload(ouvrir, message, t));
    }

    static void regler(ServerPlayer p, ReglerPayload a) {
        ImmobilierData data = ImmobilierData.get(p.server);
        String cle = data.cleDuBien(a.bien());
        Bien b = cle == null ? null : data.agences.get(cle).bien(a.bien());
        if (b == null || b.supprime > 0 || !maitre(p, b)) return;
        if (a.action() == QUITTER) {
            // Partir de soi-même : seulement l'habitant, pas l'administrateur qui regarde ses accès.
            if (!p.getUUID().equals(b.habitant)) return;
            ImmobilierNetwork.loger(p.server, b, null);
            ImmobilierNetwork.change(p.server);
            p.displayClientMessage(net.minecraft.network.chat.Component.literal("Tu as quitté " + (b.nom.isEmpty() ? "ton logement" : "« " + b.nom + " »") + "."), true);
            return;
        }
        String message = "";
        if (a.action() == TOUS) b.tous = a.droits() & TOUT;
        else if (a.action() == AJOUTER) {
            UUID qui = Joueurs.chercher(p.server, a.qui().strip());
            if (qui == null) message = "Aucun joueur connu ne s'appelle " + a.qui().strip() + ".";
            else if (qui.equals(b.habitant)) message = "C'est déjà chez " + (qui.equals(p.getUUID()) ? "toi." : "lui.");
            else if (b.invite(qui) != null) message = "Cette personne est déjà dans la liste.";
            else if (b.invites.size() >= MAX_INVITES) message = MAX_INVITES + " personnes au plus.";
            else b.invites.add(new Invite(qui, Joueurs.pseudo(p.server, qui), DEPART));
        } else {
            Invite i = b.invites.stream().filter(x -> x.id().toString().equals(a.qui())).findFirst().orElse(null);
            if (i != null && a.action() == RETIRER) b.invites.remove(i);
            else if (i != null && a.action() == REGLER) b.invites.set(b.invites.indexOf(i), new Invite(i.id(), i.nom(), a.droits() & TOUT));
        }
        data.setDirty();
        envoyer(p, b, false, message);
    }
}
