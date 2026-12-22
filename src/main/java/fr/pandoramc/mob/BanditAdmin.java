package fr.pandoramc.mob;

import java.util.function.Consumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.armes.Tacz;
import fr.pandoramc.armes.TaczGuns;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.generateur.Bases;
import fr.pandoramc.station.SkinLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Menu d'un bandit posé (Maj + clic droit par un administrateur) : apparence, équipement, zone de
 * déplacement, réapparition et factions qu'il épargne. Le serveur envoie l'état, le client renvoie les actions.
 */
public final class BanditAdmin {
    private BanditAdmin() {}

    /** Client : ouvre ou rafraîchit le menu (branché par le code client). */
    public static Consumer<StatePayload> onState = p -> {};

    /** Serveur → client : l'état d'un bandit et la liste des factions. */
    public record StatePayload(int entityId, CompoundTag state, ItemStack weapon) implements CustomPacketPayload {
        public static final Type<StatePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "bandit_etat"));
        public static final StreamCodec<RegistryFriendlyByteBuf, StatePayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.entityId());
                    buf.writeNbt(p.state());
                    ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.weapon());
                },
                buf -> new StatePayload(buf.readVarInt(), buf.readNbt(), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client → serveur : une action sur un bandit (voir {@link #handle}). */
    public record EditPayload(int entityId, String action, int value, String arg, byte[] png, boolean slim) implements CustomPacketPayload {
        public static final Type<EditPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "bandit_action"));
        public static final StreamCodec<FriendlyByteBuf, EditPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.entityId());
                    buf.writeUtf(p.action(), 32);
                    buf.writeVarInt(p.value());
                    buf.writeUtf(p.arg(), 8192);
                    buf.writeByteArray(p.png());
                    buf.writeBoolean(p.slim());
                },
                buf -> new EditPayload(buf.readVarInt(), buf.readUtf(32), buf.readVarInt(), buf.readUtf(8192),
                        buf.readByteArray(SkinLibrary.MAX_BYTES), buf.readBoolean()));

        public static EditPayload of(int entityId, String action, int value, String arg) {
            return new EditPayload(entityId, action, value, arg, new byte[0], false);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(StatePayload.TYPE, StatePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> onState.accept(p)));
        registrar.playToServer(EditPayload.TYPE, EditPayload.STREAM_CODEC, BanditAdmin::handle);
    }

    /** Envoie l'état du bandit à l'admin (ouvre son menu). */
    public static void open(ServerPlayer player, Bandit bandit) {
        CompoundTag s = new CompoundTag();
        BlockPos home = bandit.home() != null ? bandit.home() : bandit.blockPosition();
        s.putInt("X", home.getX());
        s.putInt("Y", home.getY());
        s.putInt("Z", home.getZ());
        s.putInt("Rayon", bandit.radius());
        s.putBoolean("Reapparait", bandit.respawns());
        s.putInt("Delai", bandit.respawnDelay());
        s.putBoolean("Mobs", bandit.attackedByMobs());
        s.putString("Skin", bandit.skinSource());
        s.putBoolean("SkinFins", bandit.slimArms());
        ListTag spared = new ListTag();
        for (String key : bandit.spared()) spared.add(StringTag.valueOf(key));
        s.put("Epargne", spared);
        ListTag factions = new ListTag();
        for (String key : Bases.factions(player.server)) {
            CompoundTag f = new CompoundTag();
            f.putString("Cle", key);
            f.putString("Nom", Bases.name(player.server, key));
            f.putInt("Couleur", Bases.color(player.server, key));
            factions.add(f);
        }
        s.put("Factions", factions);
        // Ses réglages de combat / comportement, et ceux qu'il a à lui (les autres = valeurs de base).
        CompoundTag stats = new CompoundTag();
        Mobs.Def def = Mobs.def(Bandit.ID);
        if (def != null) for (Mobs.Stat st : def.all()) stats.putInt(st.key(), bandit.stat(st.key()));
        s.put("Reglages", stats);
        Butin.Entry loot = Butin.of(bandit, Bandit.ID);
        s.putString("Butin", Butin.entryJson(loot));
        s.putBoolean("ButinPropre", bandit.loot() != null);
        s.putString("Nom", bandit.hasCustomName() ? bandit.getCustomName().getString() : "");
        s.putBoolean("NomVisible", bandit.isCustomNameVisible());
        PacketDistributor.sendToPlayer(player, new StatePayload(bandit.getId(), s, bandit.weapon()));
    }

    private static void handle(EditPayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!ItemEditsNetwork.canEdit(player)) {
                say(player, "Seuls les administrateurs peuvent régler les bandits.");
                return;
            }
            if (!(player.level().getEntity(p.entityId()) instanceof Bandit bandit) || !bandit.isAlive()) return;
            if (bandit.distanceToSqr(player) > 96 * 96 && !fr.pandoramc.station.NpcDirectory.remote(player, bandit)) return;
            switch (p.action()) {
                case "apparence" -> {
                    if (p.value() < 0) bandit.lookFromList(bandit.getRandom().nextInt(Math.max(1, Bandits.looks().size())));
                    else bandit.lookFromList(p.value());
                }
                case "skin" -> {
                    if (!SkinLibrary.looksLikePng(p.png())) return;
                    bandit.setLook(SkinLibrary.get(player.server).add(p.png()), p.slim());
                }
                case "tenue_moi" -> {
                    for (int i = 0; i < Bandits.OUTFIT.length; i++) bandit.setOutfit(i, player.getItemBySlot(Bandits.OUTFIT[i]));
                    say(player, "Ta tenue est copiée sur ce bandit");
                }
                case "tenue_retirer" -> {
                    for (int i = 0; i < Bandits.OUTFIT.length; i++) bandit.setOutfit(i, ItemStack.EMPTY);
                }
                case "arme_main" -> {
                    ItemStack held = player.getMainHandItem();
                    if (held.isEmpty()) {
                        say(player, "Prends d'abord une arme en main");
                        return;
                    }
                    bandit.setWeapon(held.copyWithCount(1));
                }
                case "arme_tacz" -> {
                    if (!Tacz.loaded()) return;
                    ItemStack gun = TaczGuns.build(p.arg(), player.server.registryAccess());
                    if (gun.isEmpty()) {
                        say(player, "Arme TaCZ introuvable : " + p.arg());
                        return;
                    }
                    bandit.setWeapon(gun);
                }
                case "arme_liste" -> {
                    if (p.value() >= 0 && p.value() < Bandits.weapons().size()) bandit.setWeapon(Bandits.weapons().get(p.value()));
                }
                case "arme_retirer" -> bandit.setWeapon(ItemStack.EMPTY);
                case "rayon" -> bandit.setRadius(p.value());
                case "centre_ici" -> bandit.setHome(player.blockPosition());
                case "centre_bandit" -> bandit.setHome(bandit.blockPosition());
                case "reapparait" -> bandit.setRespawn(p.value() != 0);
                case "delai" -> bandit.setRespawnDelay(p.value());
                case "mobs" -> bandit.setAttackedByMobs(p.value() != 0);
                case "epargne" -> {
                    if (p.value() != 0) bandit.spared().add(p.arg());
                    else bandit.spared().remove(p.arg());
                    // Il lâche tout de suite une cible qu'il doit maintenant épargner.
                    bandit.setTarget(null);
                }
                case "reglage" -> bandit.setStat(p.arg(), p.value());
                case "reglages_base" -> bandit.resetStats();
                case "butin" -> {
                    Butin.Entry entry = Butin.parseEntry(p.arg());
                    if (entry != null) bandit.setLoot(entry);
                }
                case "butin_base" -> bandit.setLoot(null);
                case "nom" -> {
                    String name = p.arg().strip();
                    if (name.length() > 32) name = name.substring(0, 32);
                    bandit.setCustomName(name.isEmpty() ? null : Component.literal(name));
                    fr.pandoramc.station.NpcDirectory.seen(bandit, "bandit", "", false);
                    say(player, name.isEmpty() ? "Nom retiré" : "Bandit renommé « " + name + " »");
                }
                case "nom_visible" -> bandit.setCustomNameVisible(p.value() != 0);
                case "liste_apparence" -> {
                    java.util.List<ItemStack> outfit = new java.util.ArrayList<>();
                    for (EquipmentSlot slot : Bandits.OUTFIT) outfit.add(bandit.getItemBySlot(slot).copyWithCount(1));
                    say(player, Bandits.addLook(player.server, new Bandits.Look(bandit.skinSource(), bandit.slimArms(), java.util.List.copyOf(outfit)))
                            ? "Apparence enregistrée dans la liste" : "La liste est pleine");
                }
                case "liste_apparence_retirer" -> Bandits.removeLook(player.server, p.value());
                case "liste_arme" -> say(player, Bandits.addWeapon(player.server, bandit.weapon())
                        ? "Arme enregistrée dans la liste" : "Rien à enregistrer, ou liste pleine");
                case "liste_arme_retirer" -> Bandits.removeWeapon(player.server, p.value());
                case "supprimer" -> {
                    fr.pandoramc.station.NpcDirectory.forget(bandit);
                    bandit.discard();
                    say(player, "Bandit retiré (il ne réapparaîtra pas)");
                    return;
                }
                default -> {
                    return;
                }
            }
            open(player, bandit);
        });
    }

    private static void say(ServerPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    /** Pour les tenues : l'emplacement n° i (tête, torse, jambes, pieds). */
    public static EquipmentSlot slot(int i) {
        return Bandits.OUTFIT[i];
    }
}
