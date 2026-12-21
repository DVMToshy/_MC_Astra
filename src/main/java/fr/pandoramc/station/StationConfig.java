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
    /** PNJ : invincible, sinon points de vie et réapparition après sa mort. */
    public boolean immortal = true;
    public int health = 20;
    /** PNJ mortel : revient à sa place après sa mort, au bout de {@link #respawnSeconds} secondes. */
    public boolean respawn = true;
    public int respawnSeconds = 30;
    /** PNJ : les monstres hostiles le prennent pour cible (ils l'attaquent même s'il est immortel, sans lui faire mal). */
    public boolean attackable = false;
    /** PNJ face aux monstres : {@link MerchantDanger#NOTHING}, {@link MerchantDanger#FLEE} ou {@link MerchantDanger#DEFEND}. */
    public int reaction = MerchantDanger.NOTHING;
    /** PNJ qui se défend : dégâts de chaque coup en points de vie (0 = selon son arme). */
    public int damage = 0;
    public static final int MAX_DAMAGE = 200;
    /** PNJ figé : ne tourne plus la tête vers les joueurs, garde l'orientation choisie. */
    public boolean frozen = false;
    /** PNJ : nom caché (rien n'est écrit au-dessus de sa tête). */
    public boolean hideName = false;
    /** PNJ relié à une base (clé de son générateur, "" = aucune) et son nom (pour l'écran admin) : stock limité, ventes suivies. */
    public String base = "";
    public String baseName = "";
    /** Écran admin d'un PNJ : noms des factions de la liste déroulante (envoyés par le serveur, jamais sauvegardés). */
    public final List<String> factionChoices = new ArrayList<>();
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
        copy.respawn = respawn;
        copy.respawnSeconds = respawnSeconds;
        copy.attackable = attackable;
        copy.reaction = reaction;
        copy.damage = damage;
        copy.frozen = frozen;
        copy.hideName = hideName;
        copy.base = base;
        copy.baseName = baseName;
        copy.factionChoices.addAll(factionChoices);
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
        tag.putBoolean("Respawns", respawn);
        tag.putInt("Respawn", respawnSeconds);
        tag.putBoolean("Attackable", attackable);
        tag.putInt("Reaction", reaction);
        tag.putInt("Degats", damage);
        tag.putBoolean("Frozen", frozen);
        tag.putBoolean("HideName", hideName);
        if (!base.isEmpty()) {
            tag.putString("Base", base);
            tag.putString("BaseNom", baseName);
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
        if (tag.contains("Respawns")) {
            respawn = tag.getBoolean("Respawns");
        } else if (respawnSeconds == 0) {
            // Ancienne sauvegarde : 0 seconde voulait dire « ne revient pas ».
            respawn = false;
            respawnSeconds = 30;
        }
        attackable = tag.getBoolean("Attackable");
        reaction = Math.clamp(tag.getInt("Reaction"), 0, MerchantDanger.NAMES.length - 1);
        damage = Math.clamp(tag.getInt("Degats"), 0, MAX_DAMAGE);
        frozen = tag.getBoolean("Frozen");
        hideName = tag.getBoolean("HideName");
        base = tag.getString("Base");
        baseName = tag.getString("BaseNom");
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
        buf.writeBoolean(respawn);
        buf.writeVarInt(respawnSeconds);
        buf.writeBoolean(attackable);
        buf.writeVarInt(reaction);
        buf.writeVarInt(damage);
        buf.writeBoolean(frozen);
        buf.writeBoolean(hideName);
        buf.writeUtf(base, 256);
        buf.writeUtf(baseName, 256);
        buf.writeVarInt(factionChoices.size());
        for (String f : factionChoices) buf.writeUtf(f, 256);
        buf.writeVarInt(recipes.size());
        for (StationRecipe recipe : recipes) recipe.write(buf);
    }

    public static StationConfig read(RegistryFriendlyByteBuf buf) {
        StationConfig config = new StationConfig(buf.readUtf(MAX_NAME_LENGTH * 4));
        config.skin = buf.readUtf(MAX_SKIN_LENGTH * 4);
        config.slim = buf.readBoolean();
        config.immortal = buf.readBoolean();
        config.health = buf.readVarInt();
        config.respawn = buf.readBoolean();
        config.respawnSeconds = buf.readVarInt();
        config.attackable = buf.readBoolean();
        config.reaction = Math.clamp(buf.readVarInt(), 0, MerchantDanger.NAMES.length - 1);
        config.damage = Math.clamp(buf.readVarInt(), 0, MAX_DAMAGE);
        config.frozen = buf.readBoolean();
        config.hideName = buf.readBoolean();
        config.base = buf.readUtf(256);
        config.baseName = buf.readUtf(256);
        int factions = buf.readVarInt();
        for (int i = 0; i < factions; i++) config.factionChoices.add(buf.readUtf(256));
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
