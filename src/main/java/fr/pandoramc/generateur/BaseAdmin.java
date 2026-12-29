package fr.pandoramc.generateur;


import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.staff.Grade;
import fr.pandoramc.staff.Staff;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Réglages des factions par l'admin. Une faction = un générateur posé : l'admin lui donne un nom, une couleur,
 * la portée de ses terminaux, la fréquence des pannes, le verrou (seuls les membres l'allument / l'éteignent),
 * et peut retirer des membres. Ouvert par Maj + clic droit sur un générateur, à la pose d'un générateur, ou depuis
 * F6 › Systèmes › Faction (liste de toutes les factions). Tout est revérifié ici (admins seulement).
 */
public final class BaseAdmin {
    private BaseAdmin() {}

    public record ActionPayload(String json) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(rl("faction_reglages_action"));
        public static final StreamCodec<ByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(2048), ActionPayload::json, ActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record StatePayload(String json, String msg, boolean open) implements CustomPacketPayload {
        public static final Type<StatePayload> TYPE = new Type<>(rl("faction_reglages_etat"));
        public static final StreamCodec<ByteBuf, StatePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 20), StatePayload::json, ByteBufCodecs.stringUtf8(512), StatePayload::msg,
                ByteBufCodecs.BOOL, StatePayload::open, StatePayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Côté client : état reçu (branché par le client). */
    public static java.util.function.Consumer<StatePayload> onState = p -> {};

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path);
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.STREAM_CODEC, BaseAdmin::handle);
        registrar.playToClient(StatePayload.TYPE, StatePayload.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> onState.accept(p)));
    }

    public static boolean isAdmin(ServerPlayer player) {
        return fr.pandoramc.staff.Staff.isOp(player) || Staff.shown(player) == Grade.ADMINISTRATEUR;
    }

    /** Ouvre l'écran de réglages sur la faction de ce générateur. */
    static void open(ServerPlayer player, ServerLevel level, BlockPos pos) {
        Bases.placed(level, pos);
        send(player, Bases.key(level, pos), "", true);
    }

    private static void handle(ActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !isAdmin(player)) return;
            JsonObject o;
            try {
                o = JsonParser.parseString(payload.json()).getAsJsonObject();
            } catch (Exception e) {
                return;
            }
            String key = str(o, "cle");
            String msg = "";
            MinecraftServer server = player.server;
            boolean known = Bases.generators(server).contains(key);
            switch (str(o, "op")) {
                case "maj" -> {
                    if (!known) break;
                    Bases.Base b = Bases.edit(server, key);
                    if (o.has("nom")) {
                        Bases.rename(server, key, str(o, "nom"));
                        b = Bases.edit(server, key);
                    }
                    if (o.has("couleur")) b.color = integer(o, "couleur", b.color) & 0xFFFFFF;
                    if (o.has("portee")) b.range = Math.clamp(integer(o, "portee", b.range), Bases.MIN_RANGE, Bases.MAX_RANGE);
                    if (o.has("pannes")) b.pannes = Math.clamp(integer(o, "pannes", b.pannes), 0, 3);
                    if (o.has("verrou")) b.verrou = integer(o, "verrou", 0) != 0;
                    if (o.has("nom") || o.has("couleur")) Comptes.actualiserPc(server);
                    if (o.has("conso")) b.conso = Math.clamp(integer(o, "conso", b.conso), Carburant.MIN_CONSO, Carburant.MAX_CONSO);
                    if (o.has("reservoir")) b.reservoir = Math.clamp(integer(o, "reservoir", b.reservoir), Carburant.MIN_RESERVOIR, Carburant.MAX_RESERVOIR);
                    if (str(o, "silencieux").isEmpty()) msg = "Faction enregistrée.";
                }
                case "remplir" -> {
                    if (!known) break;
                    Carburant.adminFill(server, key);
                    msg = "Réservoir rempli.";
                }
                case "neuf" -> {
                    if (!known) break;
                    Carburant.reset(server, key);
                    msg = "Usure remise à zéro.";
                }
                case "retirer_membre" -> {
                    Bases.Base b = Bases.get(server, key);
                    if (b != null && Comptes.adminRemove(b, str(o, "uuid"))) {
                        Bases.edit(server, key);
                        msg = "Supprimé de la faction.";
                    }
                }
                case "reinitialiser" -> {
                    Bases.Base b = Bases.get(server, key);
                    if (b != null) {
                        Comptes.reset(b);
                        Bases.edit(server, key);
                        msg = "Comptes et grades effacés : le PC administration redemandera la création.";
                    }
                }
                case "effacer_blason" -> {
                    Bases.Base b = Bases.get(server, key);
                    if (b != null) {
                        b.blason = null;
                        Bases.edit(server, key);
                        msg = "Blason effacé.";
                    }
                }
                case "supprimer" -> {
                    String nom = Bases.name(server, key);
                    if (Bases.delete(server, key)) msg = "Faction « " + nom + " » supprimée : ses membres sont libres.";
                }
                case "protection" -> {
                    boolean on = integer(o, "on", 1) != 0;
                    if (Bases.setProtege(server, key, on)) msg = on ? "Générateur de nouveau incassable." : "Protection retirée : le générateur peut être cassé.";
                }
                case "teleporter" -> {
                    if (!known) break;
                    ServerLevel level = level(server, key);
                    if (level == null) break;
                    BlockPos p = Bases.pos(key);
                    player.teleportTo(level, p.getX() + 0.5, p.getY() + Bases.modele(server, key).haut - 0.8, p.getZ() + 0.5, player.getYRot(), player.getXRot());
                    msg = "Téléporté au générateur.";
                }
                default -> {
                }
            }
            send(player, key, msg, false);
        });
    }

    private static ServerLevel level(MinecraftServer server, String key) {
        int bar = key.indexOf('|');
        if (bar < 0) return null;
        ResourceLocation dim = ResourceLocation.tryParse(key.substring(0, bar));
        return dim == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
    }

    /** La liste de toutes les factions et le détail de celle choisie ({@code key}, sinon la première). */
    static void send(ServerPlayer player, String wanted, String msg, boolean open) {
        MinecraftServer server = player.server;
        JsonObject o = new JsonObject();
        JsonArray list = new JsonArray();
        String first = "";
        List<String> all = Bases.listed(server);
        for (String k : all) {
            if (first.isEmpty()) first = k;
            JsonObject v = new JsonObject();
            v.addProperty("cle", k);
            v.addProperty("nom", Bases.name(server, k) + (Bases.orphan(server, k) ? " (sans générateur)" : ""));
            v.addProperty("couleur", Bases.color(server, k));
            list.add(v);
        }
        o.add("liste", list);
        final String key = wanted == null || wanted.isEmpty() || !all.contains(wanted) ? first : wanted;
        if (!key.isEmpty()) {
            Bases.Base b = Bases.get(server, key);
            JsonObject f = new JsonObject();
            f.addProperty("cle", key);
            f.addProperty("nom", Bases.name(server, key));
            f.addProperty("nomPerso", b != null && !b.name.isBlank());
            f.addProperty("couleur", b == null ? Bases.DEFAULT_COLOR : b.color);
            f.addProperty("blason", b != null && b.blason != null);
            f.addProperty("portee", b == null ? Bases.RANGE : b.range);
            f.addProperty("pannes", b == null ? 2 : b.pannes);
            f.addProperty("verrou", b != null && b.verrou);
            Carburant.describe(server, key, f);
            BlockPos p = Bases.pos(key);
            ServerLevel level = level(server, key);
            GeneratorBlock.Etat etat = level == null ? null : Bases.etat(level, p);
            f.addProperty("etat", etat == null ? "?" : etat.name().toLowerCase(java.util.Locale.ROOT));
            String dim = key.substring(0, Math.max(0, key.indexOf('|')));
            f.addProperty("pos", p.getX() + " " + p.getY() + " " + p.getZ()
                    + (dim.equals(Level.OVERWORLD.location().toString()) ? "" : " (" + dim.replace("minecraft:", "") + ")"));
            Ressources.Data rd = Ressources.Data.get(server);
            f.addProperty("caisse", rd.state.caisse.getOrDefault(key, 0L));
            long npcs = rd.state.npcs.values().stream().filter(n -> key.equals(n.base)).count();
            f.addProperty("pnj", npcs);
            f.add("membres", Comptes.adminList(b));
            f.addProperty("creee", b != null && b.creee);
            f.addProperty("protege", Bases.protege(server, key));
            f.addProperty("orphelin", Bases.orphan(server, key));
            o.add("faction", f);
        }
        PacketDistributor.sendToPlayer(player, new StatePayload(o.toString(), msg, open));
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static int integer(JsonObject o, String k, int def) {
        try {
            return o.has(k) ? o.get(k).getAsInt() : def;
        } catch (Exception e) {
            return def;
        }
    }
}
