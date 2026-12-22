package fr.pandoramc.station;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * PNJ morts qui attendent de réapparaître à leur place, avec leurs recettes, leur nom et leur skin.
 * Sauvegardé avec chaque dimension : un redémarrage du serveur ne fait rien perdre.
 */
public class MerchantRespawns extends SavedData {
    private static final String NAME = "pandoramc_merchant_respawns";

    private record Pending(CompoundTag entity, BlockPos pos, long at) {}

    private final List<Pending> pending = new ArrayList<>();

    private static MerchantRespawns get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(MerchantRespawns::new, MerchantRespawns::load, null), NAME);
    }

    /** Appelé quand un PNJ mortel meurt : il reviendra dans {@code seconds} secondes. */
    static void schedule(ServerLevel level, MerchantNpc npc, int seconds) {
        CompoundTag tag = new CompoundTag();
        npc.saveWithoutId(tag);
        for (String key : new String[] {"Health", "DeathTime", "HurtTime", "HurtByTimestamp", "Fire", "Motion",
                "active_effects", "FallDistance", "Danger", "HandItems"}) {
            tag.remove(key);
        }
        // Mort en fuyant ou en se battant : il revient à sa place d'origine, tourné comme avant.
        net.minecraft.nbt.ListTag rotation = new net.minecraft.nbt.ListTag();
        rotation.add(net.minecraft.nbt.FloatTag.valueOf(npc.homeYaw()));
        rotation.add(net.minecraft.nbt.FloatTag.valueOf(0F));
        tag.put("Rotation", rotation);
        MerchantRespawns data = get(level);
        data.pending.add(new Pending(tag, npc.homePos(), level.getGameTime() + seconds * 20L));
        data.setDirty();
    }

    /**
     * Fait réapparaître tout de suite ce PNJ mort (au prochain passage, dès que sa place est chargée).
     * Rend sa place, ou null s'il n'attend pas de réapparaître ici.
     */
    public static BlockPos reviveNow(ServerLevel level, java.util.UUID uuid) {
        MerchantRespawns data = get(level);
        for (int i = 0; i < data.pending.size(); i++) {
            Pending p = data.pending.get(i);
            if (p.entity().hasUUID("UUID") && p.entity().getUUID("UUID").equals(uuid)) {
                data.pending.set(i, new Pending(p.entity(), p.pos(), 0L));
                data.setDirty();
                return p.pos();
            }
        }
        return null;
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getGameTime() % 20 != 0) return;
        MerchantRespawns data = get(level);
        if (data.pending.isEmpty()) return;
        long now = level.getGameTime();
        Iterator<Pending> it = data.pending.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            if (now < p.at() || !level.isLoaded(p.pos())) continue;
            it.remove();
            data.setDirty();
            Entity entity = StationRegistry.MERCHANT.get().create(level);
            if (!(entity instanceof MerchantNpc npc)) continue;
            npc.load(p.entity());
            npc.setHealth(npc.getMaxHealth());
            npc.moveTo(p.pos().getX() + 0.5, p.pos().getY(), p.pos().getZ() + 0.5, npc.getYRot(), 0F);
            npc.danger().snapHome(); // pile à sa place exacte, s'il en a une
            if (!level.addFreshEntity(npc)) {
                PandoraMC.LOGGER.warn("PandoraMC : le PNJ « {} » n'a pas pu réapparaître", npc.config().name);
            }
        }
    }

    private static MerchantRespawns load(CompoundTag tag, HolderLookup.Provider registries) {
        MerchantRespawns data = new MerchantRespawns();
        ListTag list = tag.getList("Pending", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag p = list.getCompound(i);
            data.pending.add(new Pending(p.getCompound("Entity"),
                    BlockPos.of(p.getLong("Pos")), p.getLong("At")));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Pending p : pending) {
            CompoundTag entry = new CompoundTag();
            entry.put("Entity", p.entity());
            entry.putLong("Pos", p.pos().asLong());
            entry.putLong("At", p.at());
            list.add(entry);
        }
        tag.put("Pending", list);
        return tag;
    }
}
