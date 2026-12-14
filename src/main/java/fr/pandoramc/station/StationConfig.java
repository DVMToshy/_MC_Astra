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
    public final List<StationRecipe> recipes = new ArrayList<>();

    public static final int MAX_SKIN_LENGTH = 256;

    public StationConfig(String name) {
        this.name = name;
    }

    /** Copie indépendante (les items sont copiés), pour l'envoyer au client sans partage. */
    public StationConfig copy() {
        StationConfig copy = new StationConfig(name);
        copy.skin = skin;
        copy.slim = slim;
        for (StationRecipe recipe : recipes) copy.recipes.add(recipe.copy());
        return copy;
    }

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", name);
        tag.putString("Skin", skin);
        tag.putBoolean("Slim", slim);
        ListTag list = new ListTag();
        for (StationRecipe recipe : recipes) list.add(recipe.save(registries));
        tag.put("Recipes", list);
        return tag;
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("Name")) name = tag.getString("Name");
        skin = tag.getString("Skin");
        slim = tag.getBoolean("Slim");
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
        buf.writeVarInt(recipes.size());
        for (StationRecipe recipe : recipes) recipe.write(buf);
    }

    public static StationConfig read(RegistryFriendlyByteBuf buf) {
        StationConfig config = new StationConfig(buf.readUtf(MAX_NAME_LENGTH * 4));
        config.skin = buf.readUtf(MAX_SKIN_LENGTH * 4);
        config.slim = buf.readBoolean();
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
