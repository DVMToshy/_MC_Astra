package fr.pandoramc.mob;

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
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Bandits morts qui attendent de réapparaître à leur place, avec leur équipement et leurs réglages.
 * Sauvegardé avec chaque dimension : un redémarrage du serveur ne fait rien perdre.
 */
public class BanditRespawns extends SavedData {
    private static final String NAME = "pandoramc_bandit_respawns";

    private record Pending(CompoundTag entity, BlockPos pos, long at) {}

    private final List<Pending> pending = new ArrayList<>();

    private static BanditRespawns get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(BanditRespawns::new, BanditRespawns::load, null), NAME);
    }

    /** Appelé à la mort d'un bandit qui réapparaît : il reviendra à sa place après son délai. */
    static void schedule(ServerLevel level, Bandit bandit) {
        CompoundTag tag = new CompoundTag();
        bandit.saveWithoutId(tag);
        // Le même bandit (même identifiant : il garde sa ligne dans la liste des PNJ), en pleine forme.
        for (String key : new String[] {"Health", "DeathTime", "HurtTime", "HurtByTimestamp", "Fire", "Motion",
                "active_effects", "FallDistance", "Brain", "Leash"}) {
            tag.remove(key);
        }
        BlockPos pos = bandit.home() != null ? bandit.home() : bandit.blockPosition();
        BanditRespawns data = get(level);
        data.pending.add(new Pending(tag, pos, level.getGameTime() + bandit.respawnDelay() * 20L));
        data.setDirty();
    }

    /**
     * Fait réapparaître tout de suite ce PNJ mort (au prochain passage, dès que sa place est chargée).
     * Rend sa place, ou null s'il n'attend pas de réapparaître ici.
     */
    public static BlockPos reviveNow(ServerLevel level, java.util.UUID uuid) {
        BanditRespawns data = get(level);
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
        BanditRespawns data = get(level);
        if (data.pending.isEmpty()) return;
        long now = level.getGameTime();
        Iterator<Pending> it = data.pending.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            if (now < p.at() || !level.isLoaded(p.pos())) continue;
            // Son cadavre est encore là (dépeçage, durée du corps) : il revient juste après.
            if (p.entity().hasUUID("UUID") && level.getEntity(p.entity().getUUID("UUID")) != null) continue;
            it.remove();
            data.setDirty();
            Bandit bandit = Mobs.BANDIT.get().create(level);
            if (bandit == null) continue;
            bandit.load(p.entity());
            bandit.setHealth(bandit.getMaxHealth());
            bandit.moveTo(p.pos().getX() + 0.5, p.pos().getY(), p.pos().getZ() + 0.5, level.getRandom().nextFloat() * 360F, 0F);
            if (!level.addFreshEntity(bandit)) {
                PandoraMC.LOGGER.warn("PandoraMC : un bandit n'a pas pu réapparaître en {}", p.pos());
            }
        }
    }

    private static BanditRespawns load(CompoundTag tag, HolderLookup.Provider registries) {
        BanditRespawns data = new BanditRespawns();
        ListTag list = tag.getList("Pending", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag p = list.getCompound(i);
            data.pending.add(new Pending(p.getCompound("Entity"), BlockPos.of(p.getLong("Pos")), p.getLong("At")));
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
