package fr.pandoramc.cuisine;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.carnet.Recipes;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Les ingrédients mis dans une marmite ou une poêle, dans l'ordre où on les a ajoutés. */
public class PotBlockEntity extends BlockEntity {
    private final List<ItemStack> items = new ArrayList<>();
    /** Plat en train de cuire (ou cuit) : vide si aucun. */
    private ItemStack result = ItemStack.EMPTY;
    private int progress, total;
    /** Marmite : parts restantes (une par bol) et parts au départ. */
    private int portions, servings;
    /** Ticks passés depuis la fin de la cuisson (le plat crame au bout d'un moment). */
    private int over;
    private boolean burnt;
    /** Le plat d'avant qu'il crame (pour garder son modèle, noirci). */
    private ItemStack dish = ItemStack.EMPTY;

    public PotBlockEntity(BlockPos pos, BlockState state) {
        super(Cuisine.POT.get(), pos, state);
    }

    public PotBlock.Spec spec() {
        return getBlockState().getBlock() instanceof PotBlock pot ? pot.spec() : null;
    }

    public int size() {
        return items.size();
    }

    public List<ItemStack> items() {
        return items;
    }

    /** Une recette cuit (ou est cuite) : on ne peut plus rien ajouter. */
    public boolean cooking() {
        return !result.isEmpty();
    }

    public boolean done() {
        return cooking() && progress >= total;
    }

    public ItemStack result() {
        return result;
    }

    /** Le plat a cramé (oublié trop longtemps sur le feu). */
    public boolean burnt() {
        return burnt;
    }

    /** Le plat à dessiner : celui de la recette, même s'il a cramé. */
    public ItemStack dish() {
        return burnt && !dish.isEmpty() ? dish : result;
    }

    /** De 0 à 1 : le plat prêt commence à cramer (fumée de plus en plus forte). */
    public float scorching() {
        var s = fr.pandoramc.food.FoodSettings.get();
        if (!done() || burnt || !s.scorch()) return 0f;
        return Math.min(1f, over / (float) Math.max(20, s.scorchSec() * 20));
    }

    /** Avancement de la cuisson, de 0 à 1. */
    public float progress(float partialTick) {
        if (!cooking() || total <= 0) return 0f;
        return Math.min(1f, (progress + (done() ? 0f : partialTick)) / total);
    }

    public int percent() {
        return Math.round(progress(0f) * 100);
    }

    /** Les ingrédients d'une recette, un par un, dans l'ordre (2 tomates = tomate, tomate). */
    private static List<String> sequence(Recipes.Recipe r) {
        List<String> out = new ArrayList<>();
        for (Recipes.Ing ing : r.ingredients()) for (int i = 0; i < Math.max(1, ing.count()); i++) out.add(ing.item());
        return out;
    }

    private List<String> current() {
        List<String> out = new ArrayList<>();
        for (ItemStack s : items) out.add(BuiltInRegistries.ITEM.getKey(s.getItem()).toString());
        return out;
    }

    /**
     * Après un ajout : si les ingrédients sont exactement ceux d'une recette, dans le bon ordre, la cuisson démarre.
     * @return 1 = cuisson lancée, 2 = bonne recette mais pas dans le carnet du joueur, 0 = début d'une recette (continuer),
     *         -1 = aucune recette ne commence comme ça
     */
    int check(net.minecraft.world.entity.player.Player player) {
        List<String> now = current();
        boolean prefix = false;
        for (Recipes.Recipe r : Recipes.all()) {
            // Marmite et poêle acceptent les recettes « marmite » comme « poêle » (pas le grill ni « à la main »).
            if (!r.method().equals("marmite") && !r.method().equals("poele")) continue;
            List<String> seq = sequence(r);
            if (seq.equals(now)) {
                ItemStack out = Recipes.stack(r.result());
                if (out.isEmpty()) continue;
                // Recette obligatoire : il faut l'avoir dans son carnet.
                if (fr.pandoramc.food.FoodSettings.get().needRecipe() && !knows(player, r)) return 2;
                PotBlock.Spec spec = spec();
                if (spec != null && spec.liquid()) {
                    // Marmite : « Donne ×N » = nombre de bols qu'on pourra se servir.
                    servings = portions = Math.max(1, r.count());
                    out.setCount(1);
                } else {
                    servings = portions = 0;
                    out.setCount(Math.max(1, r.count()));
                }
                result = out;
                progress = over = 0;
                burnt = false;
                total = Math.max(20, r.seconds() * 20);
                changed();
                // Recette cachée trouvée par le joueur : elle s'écrit dans son carnet.
                fr.pandoramc.carnet.Carnet.discover(player, r);
                return 1;
            }
            if (seq.size() > now.size() && seq.subList(0, now.size()).equals(now)) prefix = true;
        }
        return prefix ? 0 : -1;
    }

    /**
     * Le joueur connaît la recette : de base, cachée (ouverte à tous), ou dans un carnet de son inventaire
     * qui est le sien (Ethan : seul le propriétaire du carnet profite de ses recettes).
     */
    static boolean knows(net.minecraft.world.entity.player.Player player, Recipes.Recipe r) {
        if (r.learn().equals("base") || r.learn().equals("cache")) return true;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.getItem() instanceof fr.pandoramc.carnet.RecipeBookItem && fr.pandoramc.carnet.Carnet.isOwner(s, player)
                    && fr.pandoramc.carnet.RecipeBookItem.learned(s).contains(r.id())) return true;
        }
        return false;
    }

    void add(ItemStack stack) {
        items.add(stack);
        changed();
    }

    ItemStack removeLast() {
        ItemStack out = items.remove(items.size() - 1);
        changed();
        return out;
    }

    /** Marmite cuite : il reste des parts à servir dans des bols. */
    public boolean servable() {
        return done() && portions > 0;
    }

    /** Hauteur du plat dans l'ustensile, de 0 (vide) à 1 : il monte pendant la cuisson, baisse à chaque bol servi. */
    public float level(float partialTick) {
        if (!cooking()) return 0f;
        if (!done()) return progress(partialTick);
        return servings > 0 ? Math.max(0.12f, portions / (float) servings) : 1f;
    }

    /** Une part servie dans un bol : le plat (version gamelle si on tend une gamelle). */
    ItemStack serve(boolean gamelle) {
        ItemStack out = result.copyWithCount(1);
        if (gamelle) {
            net.minecraft.resources.ResourceLocation id = BuiltInRegistries.ITEM.getKey(result.getItem());
            var g = BuiltInRegistries.ITEM.getOptional(id.withPath(id.getPath() + "_gamelle"));
            if (g.isPresent()) out = new ItemStack(g.get());
        }
        if (--portions <= 0) {
            result = ItemStack.EMPTY;
            items.clear();
            progress = total = servings = portions = over = 0;
            burnt = false;
        }
        changed();
        return out;
    }

    /** Le plat cuit, à reprendre : la marmite redevient vide. */
    ItemStack takeResult() {
        ItemStack out = result.copy();
        result = ItemStack.EMPTY;
        items.clear();
        progress = total = servings = portions = over = 0;
        burnt = false;
        changed();
        return out;
    }

    /** Tout ce qu'il y a dedans : le plat s'il est cuit, sinon les ingrédients. */
    List<ItemStack> clear() {
        List<ItemStack> out = new ArrayList<>();
        if (done()) out.add(portions > 0 ? result.copyWithCount(portions) : result.copy());
        else out.addAll(items);
        boolean any = !items.isEmpty() || cooking();
        items.clear();
        result = ItemStack.EMPTY;
        progress = total = servings = portions = over = 0;
        burnt = false;
        if (any) changed();
        return out;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, PotBlockEntity pot) {
        if (!pot.cooking()) return;
        if (pot.done()) {
            // Oublié sur le feu : au bout du temps réglé, le plat crame.
            var s = fr.pandoramc.food.FoodSettings.get();
            if (pot.burnt || !s.scorch()) return;
            pot.over++;
            if (pot.over >= Math.max(20, s.scorchSec() * 20)) {
                var burntItem = BuiltInRegistries.ITEM.getOptional(Cuisine.BURNT);
                // Marmite : toutes les parts restantes crament (on les reprend d'un coup, sans bol).
                int n = pot.portions > 0 ? pot.portions : pot.result.getCount();
                pot.dish = pot.result.copyWithCount(1);
                if (burntItem.isPresent()) pot.result = new ItemStack(burntItem.get(), Math.max(1, n));
                pot.portions = pot.servings = 0;
                pot.burnt = true;
                level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.8F, 0.7F);
                PotBlock.Spec spec = pot.spec();
                if (spec != null && level instanceof net.minecraft.server.level.ServerLevel server) {
                    float[] c = worldCentre(state, spec);
                    server.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + c[0], pos.getY() + spec.height() / 16.0 + 0.1,
                            pos.getZ() + c[1], 14, spec.radius() / 32.0, 0.1, spec.radius() / 32.0, 0.02);
                }
                pot.changed();
            } else if (pot.over % 20 == 0) {
                pot.changed();
            }
            return;
        }
        pot.progress++;
        if (pot.done()) {
            // Fini : « ding » de minuteur de cuisine et petites étincelles autour de l'ustensile.
            level.playSound(null, pos, SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.BLOCKS, 1.0F, 1.6F);
            level.playSound(null, pos, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.6F, 2.0F);
            PotBlock.Spec spec = pot.spec();
            if (spec != null && level instanceof net.minecraft.server.level.ServerLevel server) {
                float[] c = worldCentre(state, spec);
                double x = pos.getX() + c[0], y = pos.getY() + spec.height() / 16.0 + 0.15, z = pos.getZ() + c[1];
                double r = spec.radius() / 16.0 + 0.1;
                for (int i = 0; i < 16; i++) {
                    double a = Math.PI * 2 * i / 16;
                    server.sendParticles(ParticleTypes.HAPPY_VILLAGER, x + Math.cos(a) * r, y, z + Math.sin(a) * r, 1, 0, 0.05, 0, 0);
                }
                server.sendParticles(ParticleTypes.WAX_ON, x, y + 0.2, z, 12, r * 0.6, 0.15, r * 0.6, 0.02);
            }
            pot.changed();
        } else if (pot.progress % 100 == 0) {
            pot.setChanged();
        }
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, PotBlockEntity pot) {
        PotBlock.Spec spec = pot.spec();
        if (spec == null || !pot.cooking()) return;
        RandomSource random = level.random;
        if (!pot.done()) pot.progress = Math.min(pot.progress + 1, pot.total - 1);
        float[] c = PotBlockEntity.worldCentre(state, spec);
        double x = pos.getX() + c[0], y = pos.getY() + spec.height() / 16.0 + 0.05, z = pos.getZ() + c[1];
        double r = spec.radius() / 16.0;
        if (pot.done()) {
            if (pot.burnt) {
                // Cramé : fumée noire.
                if (random.nextInt(3) == 0) level.addParticle(ParticleTypes.LARGE_SMOKE, x + (random.nextDouble() - 0.5) * r, y + 0.05,
                        z + (random.nextDouble() - 0.5) * r, 0, 0.03, 0);
                return;
            }
            float sc = pot.scorching();
            if (sc > 0.4f) {
                // Ça commence à attacher : fumée grise de plus en plus forte, petit grésillement.
                if (random.nextFloat() < (sc - 0.4f) * 0.8f) level.addParticle(ParticleTypes.SMOKE, x + (random.nextDouble() - 0.5) * r, y + 0.05,
                        z + (random.nextDouble() - 0.5) * r, 0, 0.03, 0);
                if (random.nextInt(25) == 0) level.playLocalSound(x, y, z, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.15F + sc * 0.2F, 1.6F, false);
            }
            if (random.nextInt(20) == 0) level.addParticle(ParticleTypes.WHITE_SMOKE, x, y + 0.05, z, 0, 0.015, 0);
            return;
        }
        // Ça mijote : bulles et vapeur dans la marmite, grésillement et fumée dans la poêle.
        if (spec.liquid()) {
            if (random.nextInt(3) == 0) level.addParticle(ParticleTypes.BUBBLE_POP, x + (random.nextDouble() - 0.5) * r * 1.4, y,
                    z + (random.nextDouble() - 0.5) * r * 1.4, 0, 0.02, 0);
            if (random.nextInt(5) == 0) level.addParticle(ParticleTypes.WHITE_SMOKE, x + (random.nextDouble() - 0.5) * r, y + 0.05,
                    z + (random.nextDouble() - 0.5) * r, 0, 0.03, 0);
            if (random.nextInt(40) == 0) level.playLocalSound(x, y, z, SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.BLOCKS, 0.4F, 0.9F + random.nextFloat() * 0.2F, false);
        } else {
            if (random.nextInt(4) == 0) level.addParticle(ParticleTypes.SMOKE, x + (random.nextDouble() - 0.5) * r * 1.4, y,
                    z + (random.nextDouble() - 0.5) * r * 1.4, 0, 0.02, 0);
            if (random.nextInt(30) == 0) level.playLocalSound(x, y, z, SoundEvents.SMOKER_SMOKE, SoundSource.BLOCKS, 0.8F, 1.0F + random.nextFloat() * 0.2F, false);
        }
    }

    /** Centre de l'ustensile dans le bloc (0 à 1), tourné comme le bloc. */
    public static float[] worldCentre(BlockState state, PotBlock.Spec spec) {
        float x = spec.x() / 16f, z = spec.z() / 16f;
        return switch (state.getValue(PotBlock.FACING)) {
            case EAST -> new float[] {1 - z, x};
            case SOUTH -> new float[] {1 - x, 1 - z};
            case WEST -> new float[] {z, 1 - x};
            default -> new float[] {x, z};
        };
    }

    private void changed() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag list = new ListTag();
        for (ItemStack stack : items) if (!stack.isEmpty()) list.add(stack.save(registries));
        tag.put("Ingredients", list);
        if (cooking()) {
            tag.put("Plat", result.save(registries));
            tag.putInt("Progres", progress);
            tag.putInt("Duree", total);
            tag.putInt("Parts", portions);
            tag.putInt("PartsDepart", servings);
            tag.putInt("Trop", over);
            tag.putBoolean("Brule", burnt);
            if (burnt && !dish.isEmpty()) tag.put("PlatAvant", dish.save(registries));
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items.clear();
        ListTag list = tag.getList("Ingredients", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            ItemStack stack = ItemStack.parseOptional(registries, list.getCompound(i));
            if (!stack.isEmpty()) items.add(stack);
        }
        result = ItemStack.parseOptional(registries, tag.getCompound("Plat"));
        progress = tag.getInt("Progres");
        total = Math.max(1, tag.getInt("Duree"));
        portions = tag.getInt("Parts");
        servings = tag.getInt("PartsDepart");
        over = tag.getInt("Trop");
        burnt = tag.getBoolean("Brule");
        dish = ItemStack.parseOptional(registries, tag.getCompound("PlatAvant"));
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
