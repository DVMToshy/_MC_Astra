package fr.pandoramc.agriculture;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.agriculture.Plant.Etat;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ItemParticleOption;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Les gestes sur un bac, sans écran. Semer : on secoue le sachet tant que le clic droit est tenu. Arroser : pareil. Récolter : on relâche
 * dans la zone verte de la jauge. Le serveur garde le geste commencé, vérifie la distance, l'item et le temps, change le bac,
 * et montre le geste à tous les joueurs autour.
 */
public final class Gestes {
    public enum Type { RIEN, SEMER, ARROSER, RECOLTER, ARRACHER, SOIGNER, TABLE, REMPLIR, ENGRAIS, GREFFER, SERRER }

    /** Un geste et les emplacements touchés. {@code message} : pourquoi rien n'est possible. */
    public record Geste(Type type, List<Integer> places, @Nullable String message) {
        static Geste non(@Nullable String message) {
            return new Geste(Type.RIEN, List.of(), message);
        }

        public boolean rien() {
            return type == Type.RIEN && message == null;
        }

        /** Se joue avec la jauge. */
        public boolean jauge() {
            return type == Type.RECOLTER && AgriReglages.oui("mini_jeux");
        }

        /** Dure tant que le clic est tenu ; les autres gestes sont immédiats. */
        public boolean tenu() {
            return type == Type.ARROSER || type == Type.SEMER || type == Type.ENGRAIS || jauge();
        }
    }

    /** Durée de la montée de la jauge, et place de la zone verte (0 à 1). */
    public static final int MONTEE = 1500;
    public static final float VERT = 0.72F, DEMI = 0.09F;
    /** Un bac vide se remplit en tant de ticks. */
    static final int REMPLIR = 80;
    /** Une dose d'engrais est versée en tant de ticks. */
    private static final int VERSER = 26;
    private static final double PORTEE = 7;

    private static final class Session {
        final ServerLevel level;
        final BlockPos pos;
        final Geste geste;
        final ItemStack item;
        final long debut;
        /** Semis : plante, plants déjà semés, et clic relâché avant le premier. */
        final Plante plante;
        int fait, semes;
        boolean lache;

        Session(ServerPlayer p, BlockPos pos, Geste geste) {
            this.level = p.serverLevel();
            this.pos = pos;
            this.geste = geste;
            this.item = p.getMainHandItem().copy();
            this.debut = level.getGameTime();
            this.plante = Plante.deSemence(item);
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    /** Côté client : commence le geste (branché par AgricultureClient). */
    public static BiConsumer<BacBlockEntity, Geste> client = (b, g) -> {};

    private Gestes() {}

    /** Le geste possible avec cet item ; même calcul chez le joueur et sur le serveur. */
    public static Geste choisir(BacBlockEntity be, Player player, ItemStack stack, Vec3 vise) {
        if (!AgriReglages.oui("actif") || be.bloc().bac().v("actif") == 0) return Geste.non(null);
        if (stack.getItem() instanceof Lance) return Geste.non(null);   // le jet part, il ne cueille pas
        List<Integer> proches = be.proches(vise);
        if (stack.getItem() instanceof ArrosoirItem) {
            return ArrosoirItem.eau(stack) > 0 ? new Geste(Type.ARROSER, List.of(), null) : Geste.non("L’arrosoir est vide : remplis-le dans de l’eau");
        }
        Engrais engrais = Engrais.deDose(stack);
        if (engrais != null) {
            String refus = be.refuse(engrais);
            int n = be.bloc().bac().blocs;
            if (refus == null && stack.getCount() < n && !player.hasInfiniteMaterials()) refus = "Il faut " + n + " doses pour un bac de cette taille";
            return refus != null ? Geste.non(refus) : new Geste(Type.ENGRAIS, List.of(), null);
        }
        int premier = proches.getFirst();
        Plant vu = be.plant(premier);
        Plante semence = Plante.deSemence(stack);
        if (semence != null) {
            if (semence.v("actif") == 0) return Geste.non("Cette plante ne se sème pas pour l’instant");
            if (be.bloc().echelle(semence) <= 0) return Geste.non(be.bloc().bac().nom + " : " + (semence.champignon ? "les champignons" : "les légumes") + " n’y poussent pas");
            int max = semence.champignon ? AgriReglages.g("bocal_plants") : player.hasInfiniteMaterials() ? be.places() : stack.getCount();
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
        Session avant = SESSIONS.get(p.getUUID());
        if (avant != null && avant.geste.type == Type.ENGRAIS) return;   // la dose en cours se finit d'abord
        be.jardinier = p.getUUID();
        be.setChanged();
        Session s = new Session(p, be.getBlockPos(), g);
        montrer(p, g.type, true);
        if (g.tenu()) {
            SESSIONS.put(p.getUUID(), s);
            return;
        }
        finir(p, be, s, 2);
        montrer(p, g.type, false);
    }

    /** Serveur → joueurs autour : ce joueur commence ou finit un geste. */
    public record Vue(int joueur, int geste, boolean debut) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<Vue> TYPE = new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "agriculture_vue"));
        public static final StreamCodec<ByteBuf, Vue> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Vue::joueur, ByteBufCodecs.VAR_INT, Vue::geste,
                ByteBufCodecs.BOOL, Vue::debut, Vue::new);

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Côté client : anime le geste d'un joueur (branché par AgricultureClient). */
    public static Consumer<Vue> spectateur = v -> {};

    static void montrer(ServerPlayer p, Type type, boolean debut) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p, new Vue(p.getId(), type.ordinal(), debut));
    }

    /** Un geste d'un instant, qui n'est pas sur un bac (table de semis, arrosoir qu'on remplit). */
    public static void geste(ServerPlayer p, Type type) {
        montrer(p, type, true);
        montrer(p, type, false);
    }

    /** Client → serveur : le clic est relâché. */
    public record Fin(int note) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<Fin> TYPE = new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "agriculture_fin"));
        public static final StreamCodec<ByteBuf, Fin> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Fin::note, Fin::new);

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Vue.TYPE, Vue.STREAM_CODEC, (v, ctx) -> ctx.enqueueWork(() -> spectateur.accept(v)))
                .playToServer(Fin.TYPE, Fin.STREAM_CODEC, (f, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer p)) return;
            Session s = SESSIONS.get(p.getUUID());
            if (s == null) return;
            if (s.geste.type == Type.SEMER && s.plante != null && (s.fait == 0 || s.plante.champignon) && valide(p, s)) {
                s.lache = true;   // le premier plant est toujours semé, et un bocal ouvert se vide jusqu'au bout
                return;
            }
            if (s.geste.type == Type.ENGRAIS && valide(p, s)) return;   // une dose commencée est versée en entier
            SESSIONS.remove(p.getUUID());
            montrer(p, s.geste.type, false);
            if (s.geste.type != Type.RECOLTER || f.note() <= 0 || !valide(p, s)) return;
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
            case RECOLTER -> {
                List<ItemStack> tout = new ArrayList<>();
                String nom = "";
                boolean pique = false;
                for (int i : s.geste.places) {
                    Plant x = be.plant(i);
                    if (x == null || !x.mur()) continue;
                    nom = x.plante.nom;
                    pique |= Genes.effet(x.genes, Trait.RESISTANT) > 0;
                    terre(level, be.monde(i));
                    tout.addAll(be.recolter(i, note, level.random));
                }
                if (tout.isEmpty()) return;
                if (pique && main.isEmpty()) p.hurt(p.damageSources().cactus(), 1);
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
    }

    private static void dire(ServerPlayer p, int note, String texte) {
        String avis = !AgriReglages.oui("mini_jeux") ? "" : note >= 3 ? ", geste parfait" : note == 2 ? ", geste correct" : ", geste raté";
        p.displayClientMessage(Component.literal(texte + avis), true);
    }

    public static void donner(ServerPlayer p, ItemStack s) {
        ItemStack nommer = Variete.aNommer(s) ? s.copy() : ItemStack.EMPTY;
        if (!p.getInventory().add(s)) p.drop(s, false);
        if (!nommer.isEmpty()) Variete.demander(p, nommer);
    }

    private static void son(ServerLevel level, BacBlockEntity be, SoundEvent son, float hauteur) {
        level.playSound(null, be.getBlockPos(), son, SoundSource.BLOCKS, 0.8F, hauteur);
    }

    private static void terre(ServerLevel level, Vec3 v) {
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DIRT.defaultBlockState()), v.x, v.y + 0.05, v.z, 6, 0.08, 0.03, 0.08, 0.02);
    }

    /** Le sachet est secoué : un plant tombe à intervalle régulier. Faux quand il n'y a plus rien à semer. */
    private static boolean semer(ServerPlayer p, BacBlockEntity be, Session s, long age) {
        ItemStack main = p.getMainHandItem();
        int cadence = Math.max(1, AgriReglages.g("semer_cadence") * 2);
        Vec3 vers = be.monde(s.geste.places.get(Math.min(s.fait, s.geste.places.size() - 1)));
        if (age % 2 == 0) {
            s.level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(s.plante.champignon ? Items.BONE_MEAL : Items.WHEAT_SEEDS)),
                    vers.x, vers.y + 0.45, vers.z, 2, 0.06, 0.03, 0.06, 0);
        }
        if (age % 4 == 0) s.level.playSound(null, s.pos, SoundEvents.SAND_HIT, SoundSource.PLAYERS, 0.35F, 1.6F + s.level.random.nextFloat() * 0.3F);
        if (age == 0 || age % cadence != 0) return true;
        while (s.fait < s.geste.places.size() && be.plant(s.geste.places.get(s.fait)) != null) s.fait++;
        if (s.fait >= s.geste.places.size()) return false;
        if (!s.plante.champignon) main.consume(1, p);   // un bocal, lui, est rendu vide à la fin
        int i = s.geste.places.get(s.fait++);
        be.semer(i, s.plante, Genes.aSemer(s.item));
        s.semes++;
        terre(s.level, be.monde(i));
        s.level.playSound(null, s.pos, SoundEvents.CROP_PLANTED, SoundSource.BLOCKS, 0.7F, 1);
        p.displayClientMessage(Component.literal(s.plante.nom + " : " + s.semes + (s.semes > 1 ? " plants semés" : " plant semé")), true);
        return s.fait < s.geste.places.size() && (s.plante.champignon || !main.isEmpty() && !s.lache);
    }

    /** L'engrais tombe sur tout le bac, puis agit. Faux quand c'est fini. */
    private static boolean engrais(ServerPlayer p, BacBlockEntity be, Session s, long age) {
        Engrais e = Engrais.deDose(s.item);
        ItemStack main = p.getMainHandItem();
        int n = be.bloc().bac().blocs;
        if (e == null || be.refuse(e) != null || main.getCount() < n && !p.hasInfiniteMaterials()) return false;
        if (age > 5) {
            Vec3 v = be.monde((int) (age * 7 % be.places()));
            if (e == Engrais.PURIN_DE_FOUGERE) s.level.sendParticles(ParticleTypes.FALLING_SPORE_BLOSSOM, v.x, v.y + 0.5, v.z, 4, 0.12, 0.05, 0.12, 0);
            else s.level.sendParticles(poudre(e), v.x, v.y + 0.35, v.z, 1, 0.1, 0.05, 0.1, 0);
            if (age % 6 == 0) s.level.playSound(null, s.pos, e == Engrais.PURIN_DE_FOUGERE ? SoundEvents.BOTTLE_EMPTY : SoundEvents.ROOTED_DIRT_PLACE, SoundSource.PLAYERS, 0.5F, 1.2F);
        }
        if (age < VERSER) return true;
        main.consume(n, p);
        p.displayClientMessage(Component.literal(be.fertiliser(e)), true);
        for (int i = 0; i < be.places(); i++) terre(s.level, be.monde(i));
        return false;
    }

    /** Fins grains qui tombent, de la couleur de l'engrais. */
    private static BlockParticleOption poudre(Engrais e) {
        return new BlockParticleOption(ParticleTypes.FALLING_DUST, (switch (e) {
            case SEAU_DE_CENDRE -> Blocks.GRAVEL;
            case ENGRAIS_CHIMIQUE -> Blocks.WHITE_CONCRETE_POWDER;
            case FUMIER -> Blocks.PODZOL;
            default -> Blocks.DIRT;
        }).defaultBlockState());
    }

    private static void fini(ServerPlayer p, Session s) {
        montrer(p, s.geste.type, false);
        if (s.geste.type != Type.SEMER || !s.plante.champignon || s.semes == 0 || p.hasInfiniteMaterials()) return;
        // Le bocal entamé est vidé, même si le joueur est parti ou l'a rangé.
        if (p.getInventory().clearOrCountMatchingItems(i -> ItemStack.isSameItem(i, s.item), 1, p.inventoryMenu.getCraftSlots()) > 0 && AgriReglages.oui("bocal")) {
            donner(p, new ItemStack(Plante.item("bocal")));
        }
    }

    /** L'arrosoir verse et le sachet se secoue tant que le clic reste enfoncé. */
    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (SESSIONS.isEmpty()) return;
        for (Iterator<Map.Entry<UUID, Session>> it = SESSIONS.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, Session> e = it.next();
            Session s = e.getValue();
            ServerPlayer p = event.getServer().getPlayerList().getPlayer(e.getKey());
            long age = s.level.getGameTime() - s.debut;
            if (p == null) {
                it.remove();
                continue;
            }
            if (age > 600 || !valide(p, s) || !(s.level.getBlockEntity(s.pos) instanceof BacBlockEntity be)) {
                it.remove();
                fini(p, s);
                continue;
            }
            if (s.geste.type == Type.SEMER) {
                if (!semer(p, be, s, age)) {
                    it.remove();
                    fini(p, s);
                }
                continue;
            }
            if (s.geste.type == Type.ENGRAIS) {
                if (!engrais(p, be, s, age)) {
                    it.remove();
                    fini(p, s);
                }
                continue;
            }
            if (s.geste.type != Type.ARROSER) continue;
            ItemStack a = p.getMainHandItem();
            float cout = 100F / REMPLIR / AgriReglages.g("arrosoir"), reste = ArrosoirItem.eau(a);
            if (reste <= 0) {
                it.remove();
                fini(p, s);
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
        Session s = SESSIONS.remove(event.getEntity().getUUID());
        if (s != null && event.getEntity() instanceof ServerPlayer p) fini(p, s);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
    }
}
