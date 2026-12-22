package fr.pandoramc.station;

import java.util.List;

import fr.pandoramc.food.Expiry;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Menu de configuration (réservé aux OP) d'une station ou d'un PNJ marchand.
 * Pas de limite : ni sur le nombre de recettes, ni sur le nombre d'items donnés ou reçus.
 * Les items de la recette sont des cases dessinées par l'écran ; chaque clic dessus est
 * envoyé au serveur (action « item »), qui copie l'item tenu en main sans le consommer.
 */
public class EditMenu extends BaseMenu implements ConfigMenu {
    // Boutons (envoyés au serveur par MenuActionPayload).
    public static final int BUTTON_PREVIOUS = 0;
    public static final int BUTTON_NEXT = 1;
    public static final int BUTTON_DELETE = 2;
    public static final int BUTTON_SKIN_PREVIOUS = 3;
    public static final int BUTTON_SKIN_NEXT = 4;
    public static final int BUTTON_ADD = 5;
    public static final int BUTTON_SLIM = 6;
    public static final int BUTTON_QTE_NEXT = 7;
    public static final int BUTTON_QTE_PREVIOUS = 8;
    public static final int BUTTON_IMMORTAL = 9;
    /** 20 à 23 : -10, -1, +1, +10 points de vie. */
    public static final int BUTTON_HEALTH = 20;
    public static final int[] HEALTH_STEPS = {-10, -1, 1, 10};
    /** 30 à 35 : -300, -60, -10, +10, +60, +300 secondes avant réapparition. */
    public static final int BUTTON_RESPAWN = 30;
    /** PNJ : figer / libérer, puis le tourner (TURN_STEPS degrés). */
    public static final int BUTTON_FROZEN = 40;
    /** PNJ : réapparaît après sa mort (oui / non) ; les monstres l'attaquent (oui / non). */
    public static final int BUTTON_RESPAWN_TOGGLE = 80, BUTTON_ATTACKABLE = 81;
    /** 90 + n : réaction face aux monstres (0 rien, 1 s'enfuit, 2 se défend). */
    public static final int BUTTON_REACTION = 90;
    /** 100 à 103 : -5, -1, +1, +5 points de vie de dégâts par coup (0 = selon l'arme). */
    public static final int BUTTON_DAMAGE = 100;
    public static final int[] DAMAGE_STEPS = {-5, -1, 1, 5};
    /** PNJ : le supprimer pour de bon (son coffre tombe par terre, pas de réapparition). */
    public static final int BUTTON_REMOVE_NPC = 82;
    public static final int BUTTON_TURN = 41;
    /** PNJ : cacher / afficher son nom au-dessus de sa tête. */
    public static final int BUTTON_HIDE_NAME = 50;
    /** Base du PNJ : ‹ le détache, › le relie au générateur le plus proche. */
    public static final int BUTTON_FACTION_PREVIOUS = 60, BUTTON_FACTION_NEXT = 61;
    /** Liste déroulante des factions : FACTION_SET | n (0 = aucune, n = n-ième faction de la liste). */
    public static final int FACTION_SET = 1 << 24;
    /** PNJ : l'article choisi accepte le troc (ses items demandés remplacent le prix). */
    public static final int BUTTON_TROC = 70;
    public static final int[] TURN_STEPS = {-45, -15, 15, 45};
    public static final int[] RESPAWN_STEPS = {-300, -60, -10, 10, 60, 300};
    /** 10 à 15 : -60, -10, -1, +1, +10, +60 secondes. */
    public static final int BUTTON_TIME = 10;
    public static final int[] TIME_STEPS = {-60, -10, -1, 1, 10, 60};
    /** 1000 + n : sélectionne la recette n dans la liste. */
    public static final int BUTTON_SELECT = 1000;

    /**
     * Clic sur une case d'item : ITEM | (OUTPUT si côté « reçoit ») | (op &lt;&lt; 20) | index.
     * index = taille de la liste pour la case « + ».
     */
    public static final int ITEM = 1 << 26;
    /** Prix de l'article (PNJ) : PRICE | prix en centimes. */
    public static final int PRICE = 1 << 28;
    public static final int OUTPUT = 1 << 25;
    private static final int INDEX_MASK = (1 << 20) - 1;
    public static final int OP_LEFT = 0;   // poser l'item tenu / main vide : retirer
    public static final int OP_RIGHT = 1;  // +1 avec le même item / main vide : -1
    public static final int OP_PLUS = 2;   // molette : +1
    public static final int OP_MINUS = 3;  // molette : -1
    public static final int OP_REMOVE = 4; // retirer l'item (bouton ×)
    public static final int MAX_COUNT = 99;

    public static int itemAction(boolean output, int op, int index) {
        return ITEM | (output ? OUTPUT : 0) | (op << 20) | (index & INDEX_MASK);
    }

    // Positions dans l'écran (partagées avec EditScreen).
    public static final int EDITOR_X = 182;
    public static final int INV_X = 10;
    public static final int INV_Y = 166;
    public static final int HEIGHT = INV_Y + 82;

    private static final int FLAG_MACHINE = 1;
    private static final int FLAG_SKIN = 2;

    private final RecipeHost host; // null côté client
    /** Ouvert de loin (liste des PNJ du F6) : pas de limite de distance. */
    private boolean remote;
    private final ServerPlayer viewer; // null côté client
    /** Les recettes ont changé : à renvoyer au client pour mettre l'écran à jour. */
    private boolean dirty = false;
    private final ContainerData data;
    private StationConfig clientConfig = new StationConfig("");
    /** Côté serveur : clés des factions, dans l'ordre de la liste déroulante envoyée au client. */
    private final List<String> factionKeys = new java.util.ArrayList<>();
    private int page = 0;

    /** Ouvre le menu de configuration pour un OP. */
    public static void open(ServerPlayer player, RecipeHost host) {
        open(player, host, false);
    }

    /** {@code remote} : ouvert depuis la liste des PNJ du F6, le PNJ peut être loin du joueur. */
    public static void open(ServerPlayer player, RecipeHost host, boolean remote) {
        String what = host.isMachine() ? "la station" : "le PNJ";
        StationNetwork.open(player, new SimpleMenuProvider(
                (id, inventory, p) -> {
                    EditMenu menu = new EditMenu(host.hasSkin() ? StationRegistry.EDIT_MERCHANT_MENU.get()
                            : StationRegistry.EDIT_MENU.get(), id, inventory, host);
                    menu.remote = remote;
                    return menu;
                },
                Component.literal("Configurer " + what)), host.config());
    }

    /** Côté client : configuration d'une station. */
    public EditMenu(int id, Inventory inventory) {
        this(StationRegistry.EDIT_MENU.get(), id, inventory, null, new SimpleContainerData(7));
    }

    /** Côté client : configuration d'un PNJ marchand (écran admin dédié). */
    public static EditMenu merchant(int id, Inventory inventory) {
        return new EditMenu(StationRegistry.EDIT_MERCHANT_MENU.get(), id, inventory, null, new SimpleContainerData(7));
    }

    /** Côté serveur. */
    public EditMenu(MenuType<?> type, int id, Inventory inventory, RecipeHost host) {
        this(type, id, inventory, host, null);
    }

    private EditMenu(MenuType<?> type, int id, Inventory inventory, RecipeHost host, ContainerData data) {
        super(type, id);
        this.host = host;
        this.viewer = host != null && inventory.player instanceof ServerPlayer serverPlayer ? serverPlayer : null;
        this.data = data != null ? data : new ContainerData() {
            @Override
            public int get(int index) {
                StationRecipe current = page < recipes() ? EditMenu.this.host.config().recipes.get(page) : null;
                return switch (index) {
                    case 0 -> page;
                    case 1 -> current != null ? current.seconds : 0;
                    case 2 -> recipes();
                    case 3 -> (EditMenu.this.host.isMachine() ? FLAG_MACHINE : 0)
                            | (EditMenu.this.host.hasSkin() ? FLAG_SKIN : 0);
                    case 5 -> EditMenu.this.host instanceof net.minecraft.world.entity.Entity e ? e.getId() & 0xFFFF : 0xFFFF;
                    case 6 -> EditMenu.this.host instanceof net.minecraft.world.entity.Entity e ? (e.getId() >>> 16) & 0xFFFF : 0xFFFF;
                    default -> current != null ? current.qte : 0;
                };
            }

            @Override
            public void set(int index, int value) {}

            @Override
            public int getCount() {
                return 7;
            }
        };
        addPlayerInventory(inventory, INV_X, INV_Y);
        addDataSlots(this.data);
        // PNJ marchand : liste des factions pour la liste déroulante de l'écran admin.
        if (host instanceof MerchantNpc npc && npc.getServer() != null) {
            factionKeys.addAll(fr.pandoramc.generateur.Bases.factions(npc.getServer()));
            npc.config().factionChoices.clear();
            for (String key : factionKeys) {
                net.minecraft.core.BlockPos p = fr.pandoramc.generateur.Bases.pos(key);
                npc.config().factionChoices.add(fr.pandoramc.generateur.Bases.name(npc.getServer(), key)
                        + "\t" + p.getX() + " " + p.getY() + " " + p.getZ());
            }
        }
    }

    // --- Valeurs lues par l'écran -------------------------------------------------------

    public int page() {
        return data.get(0);
    }

    public int seconds() {
        return data.get(1);
    }

    public int recipeCount() {
        return data.get(2);
    }

    public boolean isMachine() {
        return (data.get(3) & FLAG_MACHINE) != 0;
    }

    public boolean hasSkin() {
        return (data.get(3) & FLAG_SKIN) != 0;
    }

    public int qte() {
        return data.get(4);
    }

    /** Numéro de l'entité PNJ éditée (pour l'aperçu de sa tenue), -1 pour une machine. */
    public int entityId() {
        return (data.get(5) & 0xFFFF) | ((data.get(6) & 0xFFFF) << 16);
    }

    /** Ce qui est édité (côté serveur seulement). */
    /** Ouvert de loin depuis la liste des PNJ du F6. */
    public boolean remote() {
        return remote;
    }

    public RecipeHost host() {
        return host;
    }

    /** Recette affichée dans l'éditeur (côté client : d'après la dernière liste reçue). */
    public StationRecipe shownRecipe() {
        List<StationRecipe> list = config().recipes;
        int index = page();
        return index >= 0 && index < list.size() ? list.get(index) : null;
    }

    @Override
    public StationConfig config() {
        return host != null ? host.config() : clientConfig;
    }

    @Override
    public void receiveConfig(StationConfig config) {
        this.clientConfig = config;
    }

    // --- Actions (côté serveur) ---------------------------------------------------------

    private int recipes() {
        return host.config().recipes.size();
    }

    /** Recette affichée ; la crée si on est sur la page « nouvelle recette ». */
    private StationRecipe recipe(boolean create) {
        var list = host.config().recipes;
        if (page < list.size()) return list.get(page);
        if (!create) return null;
        StationRecipe recipe = new StationRecipe();
        list.add(recipe);
        page = list.size() - 1;
        return recipe;
    }

    public void rename(String name) {
        if (host != null) host.rename(name);
    }

    /** Skin tapé par l'admin (pseudo ou lien). */
    public void setSkin(String source, boolean slim) {
        if (host == null || !host.hasSkin()) return;
        String clean = MerchantSkins.normalize(source);
        if (clean == null) return;
        host.setSkin(clean, slim);
        dirty = true;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (host == null || !fr.pandoramc.staff.Staff.isOp(player) || id < 0) return false;
        int count = recipes();
        if ((id & PRICE) != 0) {
            if (host.isMachine()) return false;
            recipe(true).price = Math.min(id & (PRICE - 1), StationRecipe.MAX_PRICE);
        } else if ((id & ITEM) != 0) {
            if (!clickItem(id)) return false;
        } else if ((id & FACTION_SET) != 0) {
            if (!(host instanceof MerchantNpc npc)) return false;
            int n = id & (FACTION_SET - 1);
            if (n > factionKeys.size()) return false;
            String key = n == 0 ? "" : factionKeys.get(n - 1);
            npc.config().base = key;
            npc.config().baseName = key.isEmpty() ? "" : fr.pandoramc.generateur.Bases.name(npc.getServer(), key);
            fr.pandoramc.generateur.Ressources.touch(npc);
        } else if (id >= BUTTON_SELECT) {
            page = Math.min(id - BUTTON_SELECT, count);
        } else if (id == BUTTON_PREVIOUS) {
            page = page == 0 ? count : page - 1;
        } else if (id == BUTTON_NEXT) {
            page = page >= count ? 0 : page + 1;
        } else if (id == BUTTON_ADD) {
            host.config().recipes.add(new StationRecipe());
            page = recipes() - 1;
        } else if (id == BUTTON_DELETE) {
            if (page < count) host.config().recipes.remove(page);
            page = Math.min(page, recipes());
        } else if (id == BUTTON_SKIN_PREVIOUS || id == BUTTON_SKIN_NEXT) {
            if (!host.hasSkin()) return false;
            int current = MerchantSkins.presetIndex(host.config().skin);
            boolean onPreset = MerchantSkins.kind(host.config().skin) == MerchantSkins.Kind.PRESET;
            int next = !onPreset ? 0 : current + (id == BUTTON_SKIN_NEXT ? 1 : -1);
            host.setSkin(MerchantSkins.preset(next), host.config().slim);
        } else if (id == BUTTON_SLIM) {
            if (!host.hasSkin()) return false;
            host.setSkin(host.config().skin, !host.config().slim);
        } else if (id == BUTTON_QTE_NEXT || id == BUTTON_QTE_PREVIOUS) {
            if (!host.isMachine()) return false;
            StationRecipe recipe = recipe(true);
            recipe.qte = Math.floorMod(recipe.qte + (id == BUTTON_QTE_NEXT ? 1 : -1), StationRecipe.QTE_COUNT);
        } else if (id == BUTTON_IMMORTAL) {
            if (!host.hasSkin()) return false;
            host.config().immortal = !host.config().immortal;
            host.lifeChanged();
        } else if (id >= BUTTON_HEALTH && id < BUTTON_HEALTH + HEALTH_STEPS.length) {
            if (!host.hasSkin()) return false;
            StationConfig config = host.config();
            config.health = Math.clamp(config.health + HEALTH_STEPS[id - BUTTON_HEALTH], 1, StationConfig.MAX_HEALTH);
            host.lifeChanged();
        } else if (id == BUTTON_RESPAWN_TOGGLE) {
            if (!host.hasSkin()) return false;
            host.config().respawn = !host.config().respawn;
        } else if (id == BUTTON_REMOVE_NPC) {
            if (!(host instanceof MerchantNpc npc)) return false;
            npc.discard();
            player.closeContainer();
            return true;
        } else if (id >= BUTTON_REACTION && id < BUTTON_REACTION + MerchantDanger.NAMES.length) {
            if (!host.hasSkin()) return false;
            host.config().reaction = id - BUTTON_REACTION;
        } else if (id >= BUTTON_DAMAGE && id < BUTTON_DAMAGE + DAMAGE_STEPS.length) {
            if (!host.hasSkin()) return false;
            StationConfig config = host.config();
            config.damage = Math.clamp(config.damage + DAMAGE_STEPS[id - BUTTON_DAMAGE], 0, StationConfig.MAX_DAMAGE);
        } else if (id == BUTTON_ATTACKABLE) {
            if (!host.hasSkin()) return false;
            host.config().attackable = !host.config().attackable;
        } else if (id == BUTTON_FROZEN) {
            if (!host.hasSkin()) return false;
            host.config().frozen = !host.config().frozen;
        } else if (id == BUTTON_HIDE_NAME) {
            if (!host.hasSkin()) return false;
            host.config().hideName = !host.config().hideName;
            host.rename(host.config().name);
        } else if (id == BUTTON_TROC) {
            if (host.isMachine()) return false;
            StationRecipe recipe = recipe(true);
            recipe.troc = !recipe.troc;
        } else if (id == BUTTON_FACTION_PREVIOUS || id == BUTTON_FACTION_NEXT) {
            if (!(host instanceof MerchantNpc npc)) return false;
            String key = "";
            if (id == BUTTON_FACTION_NEXT && npc.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                net.minecraft.core.BlockPos gen = fr.pandoramc.generateur.Bases.nearest(sl, npc.blockPosition());
                if (gen != null) key = fr.pandoramc.generateur.Bases.key(sl, gen);
            }
            npc.config().base = key;
            npc.config().baseName = key.isEmpty() ? "" : fr.pandoramc.generateur.Bases.name(npc.getServer(), key);
            fr.pandoramc.generateur.Ressources.touch(npc);
        } else if (id >= BUTTON_TURN && id < BUTTON_TURN + TURN_STEPS.length) {
            if (!host.hasSkin()) return false;
            host.turn(TURN_STEPS[id - BUTTON_TURN]);
        } else if (id >= BUTTON_RESPAWN && id < BUTTON_RESPAWN + RESPAWN_STEPS.length) {
            if (!host.hasSkin()) return false;
            StationConfig config = host.config();
            config.respawnSeconds = Math.clamp(config.respawnSeconds + RESPAWN_STEPS[id - BUTTON_RESPAWN], 0,
                    StationConfig.MAX_RESPAWN);
        } else if (id >= BUTTON_TIME && id < BUTTON_TIME + TIME_STEPS.length) {
            StationRecipe recipe = recipe(true);
            recipe.seconds = Math.clamp(recipe.seconds + TIME_STEPS[id - BUTTON_TIME], 0, StationRecipe.MAX_SECONDS);
        } else {
            return false;
        }
        changed();
        return true;
    }

    /**
     * Clic sur une case d'item de la recette :
     * clic gauche avec un item = le pose (copie), clic droit avec le même item = +1,
     * clic gauche main vide = retire la case, clic droit main vide = -1, molette = ±1.
     */
    private boolean clickItem(int id) {
        boolean output = (id & OUTPUT) != 0;
        int op = (id >> 20) & 0x7;
        int index = id & INDEX_MASK;
        ItemStack carried = getCarried().isEmpty() ? ItemStack.EMPTY : Expiry.withoutExpiry(getCarried());
        StationRecipe existing = recipe(false);
        List<ItemStack> side = existing != null ? existing.side(output) : List.of();
        if (index > side.size()) return false;

        if (index == side.size()) { // case « + »
            if (carried.isEmpty() || op == OP_MINUS || op == OP_REMOVE) return false;
            ItemStack added = op == OP_LEFT ? carried.copyWithCount(Math.min(carried.getCount(), MAX_COUNT))
                    : carried.copyWithCount(1);
            recipe(true).side(output).add(added);
            return true;
        }

        ItemStack current = side.get(index);
        switch (op) {
            case OP_REMOVE -> side.remove(index);
            case OP_LEFT -> {
                if (carried.isEmpty()) side.remove(index);
                else side.set(index, carried.copyWithCount(Math.min(carried.getCount(), MAX_COUNT)));
            }
            case OP_RIGHT -> {
                if (carried.isEmpty()) addCount(side, index, -1);
                else if (StationRecipe.same(current, carried)) addCount(side, index, 1);
                else side.set(index, carried.copyWithCount(1));
            }
            case OP_PLUS -> addCount(side, index, 1);
            default -> addCount(side, index, -1);
        }
        return true;
    }

    /** Ajoute un item choisi dans la recherche (écran admin du marchand) à la recette affichée. */
    public void addItem(Player player, boolean output, Item item) {
        if (host == null || !fr.pandoramc.staff.Staff.isOp(player) || item == Items.AIR) return;
        List<ItemStack> side = recipe(true).side(output);
        for (int i = 0; i < side.size(); i++) {
            if (side.get(i).is(item) && side.get(i).getComponentsPatch().isEmpty()) {
                addCount(side, i, 1);
                changed();
                return;
            }
        }
        side.add(new ItemStack(item));
        changed();
    }

    private static void addCount(List<ItemStack> side, int index, int delta) {
        ItemStack stack = side.get(index);
        int count = stack.getCount() + delta;
        if (count <= 0) side.remove(index);
        else side.set(index, stack.copyWithCount(Math.min(count, MAX_COUNT)));
    }

    private void changed() {
        host.markChanged();
        dirty = true;
    }

    /** Appelé à chaque tick côté serveur : renvoie la liste des recettes si elle a changé. */
    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (dirty && viewer != null) {
            dirty = false;
            StationNetwork.sendRecipes(viewer, containerId, host.config());
        }
    }

    /** À la fermeture : on retire les recettes restées vides. */
    @Override
    public void removed(Player player) {
        super.removed(player);
        if (host != null && host.config().recipes.removeIf(StationRecipe::isBlank)) host.markChanged();
    }

    /** Maj + clic sur un item de l'inventaire : l'ajoute aux items donnés de la recette affichée. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (host == null || !fr.pandoramc.staff.Staff.isOp(player)) return ItemStack.EMPTY;
        ItemStack stack = slots.get(index).getItem();
        if (stack.isEmpty()) return ItemStack.EMPTY;
        recipe(true).inputs.add(Expiry.withoutExpiry(stack).copyWithCount(Math.min(stack.getCount(), MAX_COUNT)));
        changed();
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        if (!fr.pandoramc.staff.Staff.isOp(player)) return false;
        if (host == null) return true;
        if (remote && host instanceof net.minecraft.world.entity.Entity e) return e.isAlive();
        return host.stillValid(player);
    }
}
