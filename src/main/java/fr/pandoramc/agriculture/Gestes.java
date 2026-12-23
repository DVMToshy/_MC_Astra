package fr.pandoramc.agriculture;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.Plant.Etat;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Les gestes sur un bac, sans écran : on reste appuyé sur le clic droit et on relâche dans la zone verte de la jauge.
 * Le joueur joue chez lui ; le serveur garde le geste commencé, vérifie la distance, l'item et le temps, et change le bac.
 */
public final class Gestes {
    public enum Type { RIEN, SEMER, ARROSER, RECOLTER, ARRACHER, SOIGNER }

    /** Un geste et les emplacements touchés. {@code message} : pourquoi rien n'est possible. */
    public record Geste(Type type, List<Integer> places, @Nullable String message) {
        static Geste non(@Nullable String message) {
            return new Geste(Type.RIEN, List.of(), message);
        }

        public boolean rien() {
            return type == Type.RIEN && message == null;
        }

        /** Se joue avec la jauge ; les autres gestes sont immédiats. */
        public boolean jauge() {
            return type == Type.ARROSER || (type == Type.SEMER || type == Type.RECOLTER) && AgriReglages.oui("mini_jeux");
        }
    }

    /** Durée de la montée de la jauge, et place de la zone verte (0 à 1). */
    public static final int MONTEE = 1500;
    public static final float VERT = 0.72F, DEMI = 0.09F;
    /** Un bac vide se remplit en tant de ticks. */
    static final int REMPLIR = 80;
    private static final double PORTEE = 7;

    private record Session(ServerLevel level, BlockPos pos, Geste geste, ItemStack item, long debut) {}

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    /** Côté client : commence le geste (branché par AgricultureClient). */
    public static BiConsumer<BacBlockEntity, Geste> client = (b, g) -> {};

    private Gestes() {}

    /** Le geste possible avec cet item ; même calcul chez le joueur et sur le serveur. */
    public static Geste choisir(BacBlockEntity be, Player player, ItemStack stack, Vec3 vise) {
        if (!AgriReglages.oui("actif") || be.bloc().bac().v("actif") == 0) return Geste.non(null);
        List<Integer> proches = be.proches(vise);
        if (stack.getItem() instanceof ArrosoirItem) {
            return ArrosoirItem.eau(stack) > 0 ? new Geste(Type.ARROSER, List.of(), null) : Geste.non("L’arrosoir est vide : remplis-le dans de l’eau");
        }
        int premier = proches.getFirst();
        Plant vu = be.plant(premier);
        Plante semence = Plante.deSemence(stack);
        if (semence != null) {
            if (semence.v("actif") == 0) return Geste.non("Cette plante ne se sème pas pour l’instant");
            if (be.bloc().echelle(semence) <= 0) return Geste.non(be.bloc().bac().nom + " : " + (semence.champignon ? "les champignons" : "les légumes") + " n’y poussent pas");
            int max = semence.champignon ? AgriReglages.g("bocal_plants") : Math.min(stack.getCount(), AgriReglages.g("semer_geste"));
            List<Integer> libres = proches.stream().filter(i -> be.plant(i) == null).limit(max).toList();
            if (!libres.isEmpty()) return new Geste(Type.SEMER, libres, null);
        }
        if (vu != null && (vu.mort || player.isShiftKeyDown() && stack.isEmpty())) return new Geste(Type.ARRACHER, List.of(premier), null);
        boolean lame = stack.is(net.minecraft.world.item.Items.SHEARS) || ArrosoirItem.est(stack, "ciseaux") || ArrosoirItem.est(stack, "ciseaux_medicaux") || ArrosoirItem.est(stack, "couteau_de_cueillette") || ArrosoirItem.est(stack, "scalpel");
        if (vu != null && vu.etat() == Etat.MALADE) {
            return lame ? new Geste(Type.SOIGNER, List.of(premier), null) : stack.isEmpty() ? Geste.non("Coupe la moisissure avec des ciseaux ou un couteau") : Geste.non(null);
        }
        List<Integer> murs = proches.stream().filter(i -> be.plant(i) != null && be.plant(i).mur()).limit(AgriReglages.g("cueillir_geste")).toList();
        if (!murs.isEmpty()) return new Geste(Type.RECOLTER, murs, null);
        return Geste.non(semence != null ? "Il n’y a plus de place dans ce bac" : null);
    }

    // ---- serveur ----

    static void commence(ServerPlayer p, BacBlockEntity be, Geste g) {
        if (g.type == Type.RIEN) {
            if (g.message != null) p.displayClientMessage(Component.literal(g.message), true);
            return;
        }
        be.jardinier = p.getUUID();
        be.setChanged();
        Session s = new Session(p.serverLevel(), be.getBlockPos(), g, p.getMainHandItem().copy(), p.level().getGameTime());
        if (g.jauge()) SESSIONS.put(p.getUUID(), s);
        else finir(p, be, s, 2);
    }

    /** Client → serveur : la jauge est relâchée. */
    public record Fin(int note) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<Fin> TYPE = new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "agriculture_fin"));
        public static final StreamCodec<ByteBuf, Fin> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Fin::note, Fin::new);

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Fin.TYPE, Fin.STREAM_CODEC, (f, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer p)) return;
            Session s = SESSIONS.remove(p.getUUID());
            if (s == null || s.geste.type == Type.ARROSER || !valide(p, s)) return;
            // Une jauge ne peut pas arriver au vert plus vite qu'elle ne monte : trop tôt, c'est raté.
            long ticks = p.level().getGameTime() - s.debut;
            int note = ticks * 50 < MONTEE * 0.35F ? 1 : Math.clamp(f.note(), 1, 3);
            if (s.level.getBlockEntity(s.pos) instanceof BacBlockEntity be) finir(p, be, s, note);
        }));
    }

    private static boolean valide(ServerPlayer p, Session s) {
        return p.isAlive() && p.serverLevel() == s.level && p.getEyePosition().distanceTo(Vec3.atCenterOf(s.pos)) <= PORTEE
                && s.level.isLoaded(s.pos) && ItemStack.isSameItem(p.getMainHandItem(), s.item);
    }

    private static void finir(ServerPlayer p, BacBlockEntity be, Session s, int note) {
        ServerLevel level = s.level;
        ItemStack main = p.getMainHandItem();
        switch (s.geste.type) {
            case SEMER -> {
                Plante plante = Plante.deSemence(main);
                if (plante == null) return;
                int n = 0;
                for (int i : s.geste.places) {
                    if (be.plant(i) != null || !plante.champignon && main.isEmpty()) continue;
                    be.semer(i, plante, note);
                    if (!plante.champignon) main.consume(1, p);
                    n++;
                    terre(level, be.monde(i));
                }
                if (n == 0) return;
                if (plante.champignon && !p.hasInfiniteMaterials()) {
                    main.shrink(1);
                    if (AgriReglages.oui("bocal")) donner(p, new ItemStack(Plante.item("bocal")));
                }
                son(level, be, SoundEvents.CROP_PLANTED, 1);
                dire(p, note, plante.nom + " : " + n + (n > 1 ? " plants semés" : " plant semé"));
            }
            case RECOLTER -> {
                List<ItemStack> tout = new ArrayList<>();
                String nom = "";
                for (int i : s.geste.places) {
                    Plant x = be.plant(i);
                    if (x == null || !x.mur()) continue;
                    nom = x.plante.nom;
                    terre(level, be.monde(i));
                    tout.addAll(be.recolter(i, note, level.random));
                }
                if (tout.isEmpty()) return;
                tout.forEach(st -> donner(p, st));
                son(level, be, SoundEvents.CROP_BREAK, 0.9F);
                dire(p, note, nom + " : récolte faite");
            }
            case ARRACHER -> {
                int i = s.geste.places.getFirst();
                if (be.plant(i) == null) return;
                be.arracher(i);
                terre(level, be.monde(i));
                son(level, be, SoundEvents.CROP_BREAK, 0.7F);
            }
            case SOIGNER -> {
                int i = s.geste.places.getFirst();
                if (be.plant(i) == null) return;
                be.soigner(i);
                if (main.isDamageableItem()) main.hurtAndBreak(1, p, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
                son(level, be, SoundEvents.SHEEP_SHEAR, 1.2F);
                p.displayClientMessage(Component.literal("Moisissure coupée : la plante repart"), true);
            }
            default -> {}
        }
        p.swing(InteractionHand.MAIN_HAND, true);
    }

    private static void dire(ServerPlayer p, int note, String texte) {
        String avis = !AgriReglages.oui("mini_jeux") ? "" : note >= 3 ? ", geste parfait" : note == 2 ? ", geste correct" : ", geste raté";
        p.displayClientMessage(Component.literal(texte + avis), true);
    }

    static void donner(ServerPlayer p, ItemStack s) {
        if (!p.getInventory().add(s)) p.drop(s, false);
    }

    private static void son(ServerLevel level, BacBlockEntity be, SoundEvent son, float hauteur) {
        level.playSound(null, be.getBlockPos(), son, SoundSource.BLOCKS, 0.8F, hauteur);
    }

    private static void terre(ServerLevel level, Vec3 v) {
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DIRT.defaultBlockState()), v.x, v.y + 0.05, v.z, 6, 0.08, 0.03, 0.08, 0.02);
    }

    /** L'arrosoir verse tant que le clic reste enfoncé. */
    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (SESSIONS.isEmpty()) return;
        for (Iterator<Map.Entry<UUID, Session>> it = SESSIONS.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, Session> e = it.next();
            Session s = e.getValue();
            ServerPlayer p = event.getServer().getPlayerList().getPlayer(e.getKey());
            long age = s.level.getGameTime() - s.debut;
            if (p == null || age > 300 || !valide(p, s) || !(s.level.getBlockEntity(s.pos) instanceof BacBlockEntity be)) {
                it.remove();
                continue;
            }
            if (s.geste.type != Type.ARROSER) continue;
            ItemStack a = p.getMainHandItem();
            float cout = 100F / REMPLIR / AgriReglages.g("arrosoir"), reste = ArrosoirItem.eau(a);
            if (reste <= 0) {
                it.remove();
                p.displayClientMessage(Component.literal("L’arrosoir est vide"), true);
                continue;
            }
            be.verser(100F / REMPLIR, ArrosoirItem.sale(a) ? 1 : 0);
            if (!p.hasInfiniteMaterials()) ArrosoirItem.remplir(a, reste - cout, ArrosoirItem.sale(a));
            if (age % 3 == 0) {
                be.change();
                Vec3 v = be.monde(s.level.random.nextInt(be.places()));
                s.level.sendParticles(ParticleTypes.FALLING_WATER, v.x, v.y + 0.55, v.z, 5, 0.18, 0.05, 0.18, 0);
                s.level.sendParticles(ParticleTypes.SPLASH, v.x, v.y + 0.08, v.z, 4, 0.18, 0.02, 0.18, 0);
            }
            if (age % 14 == 0) s.level.playSound(null, s.pos, SoundEvents.POINTED_DRIPSTONE_DRIP_WATER, SoundSource.BLOCKS, 1.2F, 1.4F);
            if (age % 20 == 0) s.level.playSound(null, s.pos, SoundEvents.WATER_AMBIENT, SoundSource.BLOCKS, 0.25F, 1.7F);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SESSIONS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
    }
}
