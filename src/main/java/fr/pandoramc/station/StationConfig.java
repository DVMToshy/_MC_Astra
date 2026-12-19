package fr.pandoramc.station;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;

/**
 * Ce qu'un admin règle sur une station ou un PNJ : son nom et ses recettes (sans limite de nombre).
 * Sauvegardé avec le monde (côté serveur) et envoyé au joueur quand il ouvre le menu.
 */
public class StationConfig {
    public static final int MAX_NAME_LENGTH = 48;

    public String name;
    /** Skin d'un PNJ : « default:steve », un pseudo Minecraft ou un lien vers une image de skin. */
    public String skin = "";
    /** Bras fins (modèle « Alex »). Ignoré pour un pseudo : Minecraft le sait déjà. */
    public boolean slim = false;
    /** PNJ : invincible (sauf joueur en créatif), sinon points de vie et réapparition après sa mort. */
    public boolean immortal = true;
    public int health = 20;
    /** Secondes avant de réapparaître à sa place (0 = ne revient pas). */
    public int respawnSeconds = 30;
    /** PNJ figé : ne tourne plus la tête vers les joueurs, garde l'orientation choisie. */
    public boolean frozen = false;
    /** PNJ : nom caché (rien n'est écrit au-dessus de sa tête). */
    public boolean hideName = false;
    /** PNJ relié à une faction (0 = aucune) et son nom (pour l'écran admin) : stock limité, ventes suivies. */
    public int faction = 0;
    public String factionName = "";
    public final List<StationRecipe> recipes = new ArrayList<>();

    public static final int MAX_SKIN_LENGTH = 256;
    public static final int MAX_HEALTH = 1024;
    public static final int MAX_RESPAWN = 86400;

    public StationConfig(String name) {
        this.name = name;
    }

    /** Copie indépendante (les items sont copiés), pour l'envoyer au client sans partage. */
    public StationConfig copy() {
        StationConfig copy = new StationConfig(name);
        copy.skin = skin;
        copy.slim = slim;
        copy.immortal = immortal;
        copy.health = health;
        copy.respawnSeconds = respawnSeconds;
        copy.frozen = frozen;
        copy.hideName = hideName;
        copy.faction = faction;
        copy.factionName = factionName;
        for (StationRecipe recipe : recipes) copy.recipes.add(recipe.copy());
        return copy;
    }

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", name);
        tag.putString("Skin", skin);
        tag.putBoolean("Slim", slim);
        tag.putBoolean("Immortal", immortal);
        tag.putInt("Health", health);
        tag.putInt("Respawn", respawnSeconds);
        tag.putBoolean("Frozen", frozen);
        tag.putBoolean("HideName", hideName);
        if (faction != 0) {
            tag.putInt("Faction", faction);
            tag.putString("FactionNom", factionName);
        }
        ListTag list = new ListTag();
        for (StationRecipe recipe : recipes) list.add(recipe.save(registries));
        tag.put("Recipes", list);
        return tag;
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("Name")) name = tag.getString("Name");
        skin = tag.getString("Skin");
        slim = tag.getBoolean("Slim");
        immortal = !tag.contains("Immortal") || tag.getBoolean("Immortal");
        if (tag.contains("Health")) health = Math.clamp(tag.getInt("Health"), 1, MAX_HEALTH);
        if (tag.contains("Respawn")) respawnSeconds = Math.clamp(tag.getInt("Respawn"), 0, MAX_RESPAWN);
        frozen = tag.getBoolean("Frozen");
        hideName = tag.getBoolean("HideName");
        faction = tag.getInt("Faction");
        factionName = tag.getString("FactionNom");
        recipes.clear();
        ListTag list = tag.getList("Recipes", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            StationRecipe recipe = StationRecipe.load(list.getCompound(i), registries);
            if (!recipe.isBlank()) recipes.add(recipe);
        }
    }

    public void write(RegistryFriendlyByteBuf buf) {
        buf.writeUtf(name, MAX_NAME_LENGTH * 4);
        buf.writeUtf(skin, MAX_SKIN_LENGTH * 4);
        buf.writeBoolean(slim);
        buf.writeBoolean(immortal);
        buf.writeVarInt(health);
        buf.writeVarInt(respawnSeconds);
        buf.writeBoolean(frozen);
        buf.writeBoolean(hideName);
        buf.writeVarInt(faction);
        buf.writeUtf(factionName, 256);
        buf.writeVarInt(recipes.size());
        for (StationRecipe recipe : recipes) recipe.write(buf);
    }

    public static StationConfig read(RegistryFriendlyByteBuf buf) {
        StationConfig config = new StationConfig(buf.readUtf(MAX_NAME_LENGTH * 4));
        config.skin = buf.readUtf(MAX_SKIN_LENGTH * 4);
        config.slim = buf.readBoolean();
        config.immortal = buf.readBoolean();
        config.health = buf.readVarInt();
        config.respawnSeconds = buf.readVarInt();
        config.frozen = buf.readBoolean();
        config.hideName = buf.readBoolean();
        config.faction = buf.readVarInt();
        config.factionName = buf.readUtf(256);
        int count = buf.readVarInt();
        for (int i = 0; i < count; i++) config.recipes.add(StationRecipe.read(buf));
        return config;
    }

    public static String cleanName(String name, String fallback) {
        String clean = name.strip();
        if (clean.isEmpty()) return fallback;
        return clean.length() > MAX_NAME_LENGTH ? clean.substring(0, MAX_NAME_LENGTH) : clean;
    }
}
