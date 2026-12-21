package fr.pandoramc.mob;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.armes.Tacz;
import fr.pandoramc.armes.TaczGuns;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.station.SkinLibrary;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Réglages des bandits qui ne sont pas des nombres : leurs apparences (skin fait avec le créateur de
 * personnage + tenue portée) et leurs armes (armes à feu TaCZ ou armes blanches). Chaque bandit qui
 * apparaît en prend une de chaque au hasard. Réglé dans Systèmes › Mob › Bandit, gardé dans la sauvegarde.
 */
public final class Bandits {
    public static final int MAX = 32;
    /** Emplacements de la tenue d'une apparence, dans l'ordre : tête, torse, jambes, pieds. */
    public static final EquipmentSlot[] OUTFIT = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    /** Une apparence : le skin (« custom:… » fait avec le créateur), bras fins ou non, et la tenue portée. */
    public record Look(String skin, boolean slim, List<ItemStack> outfit) {
        public ItemStack piece(int i) {
            return i < outfit.size() ? outfit.get(i) : ItemStack.EMPTY;
        }
    }

    private static volatile List<Look> looks = List.of();
    private static volatile List<ItemStack> weapons = List.of();

    /** Appelé quand la liste change (menu Mob ouvert). */
    public static Runnable listener = () -> {};

    private Bandits() {}

    public static List<Look> looks() {
        return looks;
    }

    public static List<ItemStack> weapons() {
        return weapons;
    }

    // ---- sauvegarde ----

    /** Les apparences et armes des bandits, dans la sauvegarde du monde. */
    public static final class Data extends SavedData {
        private static final String NAME = "pandoramc_bandits";
        private CompoundTag tag = new CompoundTag();

        static Data get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(
                    new SavedData.Factory<>(Data::new, Data::load, null), NAME);
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            data.tag = tag.copy();
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.merge(this.tag);
            return tag;
        }
    }

    private static void read(CompoundTag tag, HolderLookup.Provider registries) {
        List<Look> l = new ArrayList<>();
        ListTag lt = tag.getList("Apparences", Tag.TAG_COMPOUND);
        for (int i = 0; i < lt.size() && l.size() < MAX; i++) {
            CompoundTag c = lt.getCompound(i);
            List<ItemStack> outfit = new ArrayList<>();
            ListTag ot = c.getList("Tenue", Tag.TAG_COMPOUND);
            for (int j = 0; j < OUTFIT.length; j++) {
                outfit.add(j < ot.size() ? ItemStack.parseOptional(registries, ot.getCompound(j)) : ItemStack.EMPTY);
            }
            l.add(new Look(c.getString("Skin"), c.getBoolean("Fins"), List.copyOf(outfit)));
        }
        List<ItemStack> w = new ArrayList<>();
        ListTag wt = tag.getList("Armes", Tag.TAG_COMPOUND);
        for (int i = 0; i < wt.size() && w.size() < MAX; i++) {
            ItemStack stack = ItemStack.parseOptional(registries, wt.getCompound(i));
            if (!stack.isEmpty()) w.add(stack);
        }
        looks = List.copyOf(l);
        weapons = List.copyOf(w);
    }

    private static CompoundTag write(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        ListTag lt = new ListTag();
        for (Look look : looks) {
            CompoundTag c = new CompoundTag();
            c.putString("Skin", look.skin());
            c.putBoolean("Fins", look.slim());
            ListTag ot = new ListTag();
            for (int j = 0; j < OUTFIT.length; j++) ot.add(look.piece(j).saveOptional(registries));
            c.put("Tenue", ot);
            lt.add(c);
        }
        tag.put("Apparences", lt);
        ListTag wt = new ListTag();
        for (ItemStack stack : weapons) wt.add(stack.saveOptional(registries));
        tag.put("Armes", wt);
        return tag;
    }

    private static void save(MinecraftServer server) {
        Data data = Data.get(server);
        data.tag = write(server.registryAccess());
        data.setDirty();
        PacketDistributor.sendToAllPlayers(new AllPayload(looks, weapons));
    }

    // ---- réseau ----

    private static final StreamCodec<RegistryFriendlyByteBuf, Look> LOOK_CODEC = StreamCodec.of(
            (buf, look) -> {
                buf.writeUtf(look.skin(), 256);
                buf.writeBoolean(look.slim());
                for (int j = 0; j < OUTFIT.length; j++) ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, look.piece(j));
            },
            buf -> {
                String skin = buf.readUtf(256);
                boolean slim = buf.readBoolean();
                List<ItemStack> outfit = new ArrayList<>();
                for (int j = 0; j < OUTFIT.length; j++) outfit.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
                return new Look(skin, slim, List.copyOf(outfit));
            });

    /** Serveur → client : toutes les apparences et armes. */
    public record AllPayload(List<Look> looks, List<ItemStack> weapons) implements CustomPacketPayload {
        public static final Type<AllPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "bandits"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AllPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.looks().size());
                    for (Look look : p.looks()) LOOK_CODEC.encode(buf, look);
                    buf.writeVarInt(p.weapons().size());
                    for (ItemStack stack : p.weapons()) ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
                },
                buf -> {
                    int n = Math.min(MAX, buf.readVarInt());
                    List<Look> l = new ArrayList<>();
                    for (int i = 0; i < n; i++) l.add(LOOK_CODEC.decode(buf));
                    int m = Math.min(MAX, buf.readVarInt());
                    List<ItemStack> w = new ArrayList<>();
                    for (int i = 0; i < m; i++) w.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
                    return new AllPayload(List.copyOf(l), List.copyOf(w));
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client → serveur : un administrateur change les bandits. {@code action} : « apparence » (png + fins :
     * nouvelle apparence faite avec le créateur), « tenue » (index : met la tenue que porte l'admin),
     * « retirer_apparence », « arme_main » (l'arme qu'il tient), « arme_tacz » (arg = identifiant TaCZ),
     * « retirer_arme », « reequiper » (les bandits déjà posés reprennent une apparence et une arme).
     */
    public record ActionPayload(String action, int index, String arg, byte[] png, boolean slim) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "bandits_action"));
        public static final StreamCodec<FriendlyByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUtf(p.action(), 32);
                    buf.writeVarInt(p.index());
                    buf.writeUtf(p.arg(), 256);
                    buf.writeByteArray(p.png());
                    buf.writeBoolean(p.slim());
                },
                buf -> new ActionPayload(buf.readUtf(32), buf.readVarInt(), buf.readUtf(256),
                        buf.readByteArray(SkinLibrary.MAX_BYTES), buf.readBoolean()));

        public static ActionPayload of(String action, int index, String arg) {
            return new ActionPayload(action, index, arg, new byte[0], false);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(AllPayload.TYPE, AllPayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            looks = p.looks();
            weapons = p.weapons();
            listener.run();
        }));
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, Bandits::handle);
    }

    private static void handle(ActionPayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                player.displayClientMessage(Component.literal("Seuls les administrateurs peuvent modifier les bandits."), true);
                return;
            }
            MinecraftServer server = player.server;
            List<Look> l = new ArrayList<>(looks);
            List<ItemStack> w = new ArrayList<>(weapons);
            switch (p.action()) {
                case "apparence" -> {
                    if (l.size() >= MAX || !SkinLibrary.looksLikePng(p.png())) return;
                    String id = SkinLibrary.get(server).add(p.png());
                    l.add(new Look(id, p.slim(), List.of(ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY)));
                    say(player, "Apparence ajoutée aux bandits");
                }
                case "tenue" -> {
                    if (p.index() < 0 || p.index() >= l.size()) return;
                    Look old = l.get(p.index());
                    List<ItemStack> outfit = new ArrayList<>();
                    for (EquipmentSlot slot : OUTFIT) outfit.add(player.getItemBySlot(slot).copyWithCount(1));
                    l.set(p.index(), new Look(old.skin(), old.slim(), List.copyOf(outfit)));
                    boolean naked = outfit.stream().allMatch(ItemStack::isEmpty);
                    say(player, naked ? "Tenue retirée (tu ne portes rien)" : "Ta tenue est copiée sur cette apparence");
                }
                case "retirer_apparence" -> {
                    if (p.index() < 0 || p.index() >= l.size()) return;
                    l.remove(p.index());
                }
                case "arme_main" -> {
                    ItemStack held = player.getMainHandItem();
                    if (held.isEmpty()) {
                        say(player, "Prends d'abord une arme en main");
                        return;
                    }
                    if (w.size() >= MAX) return;
                    ItemStack copy = held.copyWithCount(1);
                    if (Tacz.loaded() && TaczGuns.isGun(copy)) TaczGuns.refill(copy);
                    w.add(copy);
                    say(player, copy.getHoverName().getString() + " ajouté aux armes des bandits");
                }
                case "arme_tacz" -> {
                    if (!Tacz.loaded() || w.size() >= MAX) return;
                    ItemStack gun = TaczGuns.build(p.arg(), server.registryAccess());
                    if (gun.isEmpty()) {
                        say(player, "Arme TaCZ introuvable : " + p.arg());
                        return;
                    }
                    w.add(gun);
                    say(player, gun.getHoverName().getString() + " ajouté aux armes des bandits");
                }
                case "retirer_arme" -> {
                    if (p.index() < 0 || p.index() >= w.size()) return;
                    w.remove(p.index());
                }
                case "reequiper" -> {
                    int n = 0;
                    for (ServerLevel level : server.getAllLevels()) {
                        for (Entity e : level.getAllEntities()) {
                            if (e instanceof Bandit bandit && bandit.isAlive()) {
                                bandit.equipRandom();
                                n++;
                            }
                        }
                    }
                    say(player, n + " bandit(s) rééquipé(s)");
                    return;
                }
                default -> {
                    return;
                }
            }
            looks = List.copyOf(l);
            weapons = List.copyOf(w);
            save(server);
        });
    }

    /** Menu d'un bandit : ajoute son apparence ou son arme aux listes (prises au hasard par les nouveaux bandits). */
    static boolean addLook(MinecraftServer server, Look look) {
        if (looks.size() >= MAX) return false;
        List<Look> l = new ArrayList<>(looks);
        l.add(look);
        looks = List.copyOf(l);
        save(server);
        return true;
    }

    static void removeLook(MinecraftServer server, int index) {
        if (index < 0 || index >= looks.size()) return;
        List<Look> l = new ArrayList<>(looks);
        l.remove(index);
        looks = List.copyOf(l);
        save(server);
    }

    static boolean addWeapon(MinecraftServer server, ItemStack weapon) {
        if (weapon.isEmpty() || weapons.size() >= MAX) return false;
        List<ItemStack> w = new ArrayList<>(weapons);
        w.add(weapon.copyWithCount(1));
        weapons = List.copyOf(w);
        save(server);
        return true;
    }

    static void removeWeapon(MinecraftServer server, int index) {
        if (index < 0 || index >= weapons.size()) return;
        List<ItemStack> w = new ArrayList<>(weapons);
        w.remove(index);
        weapons = List.copyOf(w);
        save(server);
    }

    private static void say(ServerPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        read(Data.get(event.getServer()).tag, event.getServer().registryAccess());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        looks = List.of();
        weapons = List.of();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new AllPayload(looks, weapons));
        }
    }
}
