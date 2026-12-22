package fr.pandoramc.station.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import com.google.gson.JsonObject;

import fr.pandoramc.carnet.Recipes;
import fr.pandoramc.content.ItemEdits;
import fr.pandoramc.content.ItemEditsNetwork;
import fr.pandoramc.cuisine.Cuisine;
import fr.pandoramc.dependance.Dependance;
import fr.pandoramc.food.FoodSettings;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Menu Systèmes › Nourriture (maquette « Nourriture ») : plats (nutrition, saturation, soif, péremption de chaque
 * aliment), tableau de nutrition, péremption (durée par défaut, info-bulle, frigo), cuisson au grill, et les
 * méthodes à venir (casserole, marmite, recettes). « Actualiser » envoie tout au serveur, sans redémarrer.
 */
public class NourritureScreen extends Screen {
    private static final int HEAD = 34;
    private static final int LEFT = 100;
    private static final int TOAST_MS = 2600;
    private static final int ORANGE = 0xFFB340, BLUE = 0x5AC8FA, RED = 0xFF6B6B;

    private enum Tab {
        PLATS("Plats"), NUTRITION("Nutrition"), EAU("Eau"), PEREMPTION("Péremption"), CUISSON("Cuisson"), DEPENDANCE("Dépendance"), MINI_JEUX("Mini-jeux"), RECETTES("Recettes"), BLOCS("Blocs de cuisson");
        final String label;

        Tab(String label) {
            this.label = label;
        }
    }

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private final ModernField search = new ModernField(40, "Rechercher", c -> true);
    private final ModernField pickSearch = new ModernField(40, "Rechercher", c -> true);
    private Tab tab = Tab.PLATS;
    private String sel = "";
    private int scroll = 0, contentH = 0, gridScroll = 0, gridMax = 0;

    // Réglages en cours de modification
    private int days;
    private boolean tooltip, fridge;
    private int fridgePct;
    /** Consommation d'un frigo / congélateur en marche sur son générateur (dixièmes de L/h). */
    private int fridgeLoad, freezerLoad;
    private final List<String> fridges = new ArrayList<>();
    /** Frigos doubles (54 cases). */
    private final List<String> doubleFridges = new ArrayList<>();
    private boolean freezer;
    private final List<String> freezers = new ArrayList<>();
    /** La fenêtre de choix de blocs remplit la liste du congélateur (sinon celle du frigo). */
    private boolean pickFreezer = false;
    /** Cuissons en cours de modification : {cru, cuit, secondes, bloc} (ids complets, bloc "" = tous). */
    private final List<String[]> cooks = new ArrayList<>();
    private boolean cooksTouched = false;
    /** Cuisson ratée : activée, chance au début (%), cuissons pour ne plus rater. */
    private boolean burn;
    /** Recette obligatoire : sans la recette dans son carnet, pas de cuisson. */
    private boolean needRecipe;
    /** Eau : soif active, minutes de plein à vide, fois plus vite en courant. */
    private boolean water;
    private int waterMinutes, waterSprint;
    private int burnPct, burnXp;
    /** Plat qui crame : activé, secondes après la fin de la cuisson. */
    private boolean scorch;
    private int scorchSec;
    /** Mini-jeux de cuisine : activés, chance (%) qu'une cuisson en marmite / poêle en demande un. */
    private boolean qte;
    private int qtePct;
    /** Difficulté de chaque mini-jeu. */
    private FoodSettings.QteTuning tune = FoodSettings.QteTuning.NORMAL;
    /** Secondes pour qu'un aliment sorti du congélateur dégèle. */
    private int thawSec;
    /** Types de dépendance en cours de modification, et celui qui est affiché. */
    private final List<Dependance.Kind> deps = new ArrayList<>();
    private int depSel = 0;
    /** « Supprimer » demande un second clic. */
    private boolean depDelete = false;
    private final ModernField depName = new ModernField(30, "Nom de la dépendance", c -> true);
    private final ModernField depMessage = new ModernField(60, "Aucun message", c -> true);
    private boolean depTouched = false;
    /** Choix d'un item pour une cuisson : ligne et case (0 = cru, 1 = cuit) ; -1 = on choisit des blocs. */
    private int pickRow = -1, pickField = 0;
    /** Aliments modifiés pas encore envoyés : id → valeurs « food » (expiryDays -1 = durée par défaut). */
    private final Map<String, JsonObject> pending = new HashMap<>();
    private boolean dirty = false;
    /** Recettes du carnet en cours de modification (onglet Recettes). */
    private final List<Rec> recipes = new ArrayList<>();
    private boolean recipesTouched = false;
    /** Recette ouverte (-1 = la liste). */
    private int recSel = -1;
    private final ModernField recName = new ModernField(40, "Nom (sinon celui du plat)", c -> true);
    /** Raretés des pages en cours de modification. */
    private final List<Rar> rars = new ArrayList<>();
    /** Écran des raretés ouvert (sinon la liste ou une recette). */
    private boolean rarView = false;
    /** Rareté dont on modifie le nom (-1 = aucune). */
    private int rarEdit = -1;
    private final ModernField rarName = new ModernField(24, "Nom de la rareté", c -> true);
    /** Choix d'un item pour une recette : que faire de l'item choisi (null = autre choix). */
    private Consumer<String> pickItem = null;
    private String pickTitle = "", pickCurrent = "";

    private boolean dragging = false;
    private int sliderX = 0, sliderW = 1;
    private boolean picker = false;
    private int pickScroll = 0, pickMax = 0;
    private long toastAt = -TOAST_MS;
    private String toastText = "";

    public NourritureScreen(Screen parent) {
        super(Component.literal("Nourriture"));
        this.parent = parent;
        reloadSettings();
        FoodSettings.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !dirty) reloadSettings();
        };
        reloadDependance();
        depName.onChange = v -> editDep(k -> k.with("nom", v));
        depMessage.onChange = v -> editDep(k -> k.with("message", v));
        Dependance.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !depTouched) reloadDependance();
        };
        List<String> foods = foods("");
        if (!foods.isEmpty()) sel = foods.get(0);
        search.onChange = v -> gridScroll = 0;
        reloadRecipes();
        Recipes.listener = () -> {
            if (minecraft != null && minecraft.screen == this && !recipesTouched) {
                drop = null;
                reloadRecipes();
            }
        };
        recName.onChange = v -> {
            if (recSel >= 0 && recSel < recipes.size()) {
                recipes.get(recSel).name = v;
                touchRecipes();
            }
        };
        rarName.onChange = v -> {
            if (rarEdit >= 0 && rarEdit < rars.size()) {
                rars.get(rarEdit).name = v;
                touchRecipes();
            }
        };
    }

    private void reloadSettings() {
        FoodSettings.Settings s = FoodSettings.get();
        days = (int) Math.max(1, Math.round(FoodSettings.defaultDays()));
        tooltip = s.tooltip();
        fridge = s.fridge();
        fridgePct = s.fridgePct();
        fridgeLoad = s.fridgeLoad();
        freezerLoad = s.freezerLoad();
        fridges.clear();
        fridges.addAll(s.fridges());
        doubleFridges.clear();
        doubleFridges.addAll(s.doubleFridges());
        freezer = s.freezer();
        freezers.clear();
        freezers.addAll(s.freezers());
        cooks.clear();
        for (FoodSettings.Cook c : Cuisine.cooks()) cooks.add(new String[] {c.raw(), c.result(), String.valueOf(c.seconds()), c.block()});
        cooksTouched = false;
        burn = s.burn();
        needRecipe = s.needRecipe();
        water = s.water();
        waterMinutes = (int) Math.round(FoodSettings.waterMinutes());
        waterSprint = s.waterSprint();
        burnPct = s.burnPct();
        burnXp = s.burnXp();
        scorch = s.scorch();
        scorchSec = s.scorchSec();
        qte = s.qte();
        qtePct = s.qtePct();
        tune = s.qteTuning();
        thawSec = s.thawSec();
    }

    private void reloadDependance() {
        String open = depSel < deps.size() ? deps.get(depSel).id() : "";
        deps.clear();
        deps.addAll(Dependance.get().kinds());
        int i = 0;
        while (i < deps.size() && !deps.get(i).id().equals(open)) i++;
        // Une ligne en cours de frappe n'est pas remplacée si le type affiché n'a pas changé.
        if (i == deps.size() || !depName.focused && !depMessage.focused) openDependance(i == deps.size() ? 0 : i);
        else depSel = i;
        depTouched = false;
    }

    /** Cuisson (en cours de modification) de cet item cru, ou null. */
    private String[] cookOf(String raw) {
        for (String[] c : cooks) if (c[0].equals(raw)) return c;
        return null;
    }

    private void touchCooks() {
        cooksTouched = true;
        dirty = true;
    }

    private static ItemStack itemStack(String fullId) {
        ResourceLocation rl = ResourceLocation.tryParse(fullId);
        return fullId.isEmpty() || rl == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(rl));
    }

    private static String blockName(String fullId) {
        if (fullId.isEmpty()) return "Tous les grills";
        ResourceLocation rl = ResourceLocation.tryParse(fullId);
        if (rl == null) return fullId;
        Block block = BuiltInRegistries.BLOCK.get(rl);
        return block.asItem() == Items.AIR ? rl.getPath() : new ItemStack(block.asItem()).getHoverName().getString();
    }

    // ---- données ----

    private static boolean edible(String id) {
        String t = ItemEdits.typeOf(id);
        return t.equals("food") || t.equals("drink");
    }

    private static List<String> foods(String query) {
        String q = query.toLowerCase(Locale.ROOT).strip();
        List<String> out = new ArrayList<>();
        for (String id : ItemEdits.ids()) {
            if (!edible(id)) continue;
            if (!q.isEmpty() && !name(id).toLowerCase(Locale.ROOT).contains(q) && !id.contains(q)) continue;
            out.add(id);
        }
        return out;
    }

    private static String name(String id) {
        JsonObject m = ItemEdits.current(id);
        return m.has("name") ? m.get("name").getAsString() : id;
    }

    private static ItemStack stack(String id) {
        Item item = ItemEdits.item(id);
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    /** Valeurs « food » actuelles d'un aliment (avec ce qui n'est pas encore envoyé). */
    private JsonObject food(String id) {
        JsonObject m = ItemEdits.current(id);
        JsonObject f = m.has("food") ? m.getAsJsonObject("food").deepCopy() : new JsonObject();
        JsonObject p = pending.get(id);
        if (p != null) p.entrySet().forEach(e -> f.add(e.getKey(), e.getValue()));
        return f;
    }

    private int nutrition(String id) {
        JsonObject f = food(id);
        return f.has("nutrition") ? f.get("nutrition").getAsInt() : 4;
    }

    private float saturation(String id) {
        JsonObject f = food(id);
        return f.has("saturation") ? f.get("saturation").getAsFloat() : 0.3F;
    }

    private int thirst(String id) {
        JsonObject f = food(id);
        return f.has("thirst") ? f.get("thirst").getAsInt() : 0;
    }

    /** Jours de péremption de l'aliment : -1 = durée par défaut. */
    private double expiry(String id) {
        JsonObject f = food(id);
        return f.has("expiryDays") ? f.get("expiryDays").getAsDouble() : -1;
    }

    private boolean baseHasExpiry(String id) {
        JsonObject m = ItemEdits.current(id);
        JsonObject edit = ItemEdits.all().get(id);
        boolean inEdit = edit != null && edit.has("food") && edit.getAsJsonObject("food").has("expiryDays");
        return !inEdit && m.has("food") && m.getAsJsonObject("food").has("expiryDays");
    }

    private void change(String id, String key, Number value) {
        pending.computeIfAbsent(id, k -> new JsonObject()).addProperty(key, value);
        dirty = true;
    }

    private void actualiser() {
        List<FoodSettings.Cook> cookList = FoodSettings.get().cooks();
        if (cooksTouched) {
            cookList = new ArrayList<>();
            for (String[] c : cooks) {
                if (c[0].isEmpty() || c[1].isEmpty()) continue;
                cookList.add(new FoodSettings.Cook(c[0], c[1], Integer.parseInt(c[2]), c[3]));
            }
        }
        FoodSettings.Settings s = new FoodSettings.Settings(days, tooltip, fridge, fridgePct, List.copyOf(fridges),
                freezer, List.copyOf(freezers), cookList == null ? null : List.copyOf(cookList),
                burn, burnPct, burnXp, needRecipe, water, waterMinutes, waterSprint, scorch, scorchSec, qte, qtePct, thawSec, tune,
                fridgeLoad, freezerLoad, List.copyOf(doubleFridges));
        PacketDistributor.sendToServer(new FoodSettings.SavePayload(s.toJson().toString()));
        if (depTouched) {
            PacketDistributor.sendToServer(new Dependance.SavePayload(new Dependance.Settings(List.copyOf(deps)).toJson().toString()));
            depTouched = false;
        }
        for (Map.Entry<String, JsonObject> e : pending.entrySet()) {
            String id = e.getKey();
            JsonObject old = ItemEdits.all().get(id);
            JsonObject edit = old == null ? new JsonObject() : old.deepCopy();
            JsonObject f = edit.has("food") ? edit.getAsJsonObject("food") : new JsonObject();
            e.getValue().entrySet().forEach(x -> {
                if (x.getKey().equals("expiryDays") && x.getValue().getAsDouble() < 0) f.remove("expiryDays");
                else f.add(x.getKey(), x.getValue());
            });
            edit.add("food", f);
            PacketDistributor.sendToServer(new ItemEditsNetwork.SavePayload(id, edit.toString()));
        }
        pending.clear();
        if (recipesTouched) {
            List<Recipes.Recipe> list = new ArrayList<>();
            for (Rec r : recipes) list.add(r.toRecipe());
            List<Recipes.Rarity> rl = new ArrayList<>();
            for (Rar r : rars) rl.add(new Recipes.Rarity(r.id, r.name.isBlank() ? "Rareté" : r.name.strip(), r.rate));
            PacketDistributor.sendToServer(new Recipes.SavePayload(Recipes.toJson(new Recipes.State(List.copyOf(rl), List.copyOf(list)))));
            recipesTouched = false;
        }
        cooksTouched = false;
        dirty = false;
        toast("Nourriture actualisée pour tout le serveur");
    }

    // ---- géométrie ----

    private int W() {
        return Math.min(width - 16, 460);
    }

    private int H() {
        return Math.min(height - 16, 290);
    }

    private int x0() {
        return (width - W()) / 2;
    }

    private int y0() {
        return (height - H()) / 2;
    }

    private int bodyTop() {
        return y0() + HEAD + 1;
    }

    private int bodyBottom() {
        return y0() + H() - 4;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        FoodSettings.listener = () -> {};
        Recipes.listener = () -> {};
        Dependance.listener = () -> {};
        minecraft.setScreen(parent);
    }

    // ---- dessin ----

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        hits.clear();
        int x0 = x0(), y0 = y0(), W = W(), H = H();
        int hx = picker || drop != null ? -1 : mx, hy = picker || drop != null ? -1 : my;
        Ui.smoothRound(g, x0, y0, W, H, 9, 0xE0141619);
        renderHeader(g, hx, hy);
        g.fill(x0, y0 + HEAD, x0 + W, y0 + HEAD + 1, 0x18FFFFFF);
        g.fill(x0 + LEFT - 1, bodyTop(), x0 + LEFT, bodyBottom(), 0x14FFFFFF);
        renderTabs(g, hx, hy);
        int top = bodyTop() + 1, bottom = bodyBottom();
        boolean inView = hy >= top && hy < bottom;
        int vx = inView ? hx : -1, vy = inView ? hy : -1;
        String hover = null;
        if (tab == Tab.PLATS) hover = renderPlats(g, vx, vy);
        else {
            g.enableScissor(x0 + LEFT, top, x0 + W, bottom);
            int before = hits.size();
            int y = top + 8 - scroll;
            int end = switch (tab) {
                case NUTRITION -> renderNutrition(g, y, vx, vy);
                case PEREMPTION -> renderPeremption(g, y, vx, vy);
                case CUISSON -> renderCuisson(g, y, vx, vy);
                case DEPENDANCE -> renderDependance(g, y, vx, vy);
                case MINI_JEUX -> renderMiniJeux(g, y, vx, vy);
                case EAU -> renderEau(g, y, vx, vy);
                case RECETTES -> renderRecettes(g, y, vx, vy);
                default -> renderBlocs(g, y, vx, vy);
            };
            contentH = end + scroll - top + 6;
            g.disableScissor();
            // Ce qui défile sous l'en-tête ne doit pas prendre les clics : on coupe les zones cliquables au cadre visible.
            List<Hit> content = new ArrayList<>(hits.subList(before, hits.size()));
            hits.subList(before, hits.size()).clear();
            for (Hit h : content) {
                int a = Math.max(h.y(), top), b = Math.min(h.y() + h.h(), bottom);
                if (b > a) hits.add(new Hit(h.x(), a, h.w(), b - a, h.action()));
            }
        }
        renderToast(g);
        if (drop != null && !picker) renderDrop(g, mx, my);
        if (picker) {
            hits.clear();
            renderPicker(g, mx, my);
        } else if (hover != null) {
            g.renderTooltip(font, stack(hover), mx, my);
        }
    }

    private void renderHeader(GuiGraphics g, int mx, int my) {
        int x0 = x0(), y0 = y0(), W = W();
        boolean back = SystemsScreen.in(mx, my, x0 + 8, y0 + 8, 18, 18);
        Ui.smoothRound(g, x0 + 8, y0 + 8, 18, 18, 6, back ? 0x33FFFFFF : 0x1AFFFFFF);
        Ui.icon(g, SystemsScreen.icon("retour"), x0 + 12, y0 + 12, 10);
        hits.add(new Hit(x0 + 8, y0 + 8, 18, 18, this::onClose));
        Ui.smoothRound(g, x0 + 31, y0 + 8, 18, 18, 6, Ui.alpha(ORANGE, 0.2F));
        Ui.icon(g, SystemsScreen.icon("nourriture"), x0 + 33, y0 + 10, 14);
        g.drawString(font, Ui.modern("Systèmes"), x0 + 55, y0 + 6, 0xFF8E9298, false);
        g.drawString(font, Ui.modernTitle("Nourriture"), x0 + 55, y0 + 17, Ui.TEXT, false);
        Component act = Ui.modernBold(dirty ? "Actualiser •" : "Actualiser");
        int bw = font.width(act) + 20, bx = x0 + W - bw - 10, by = y0 + 9;
        pill(g, act, bx, by, bw, 16, SystemsScreen.in(mx, my, bx, by, bw, 16) ? 0xFF3DBA6F : 0xFF30A55E, 0xFFFFFFFF);
        hits.add(new Hit(bx, by, bw, 16, this::actualiser));
    }

    private void renderTabs(GuiGraphics g, int mx, int my) {
        int x = x0() + 6, y = bodyTop() + 8, w = LEFT - 12;
        for (Tab t : Tab.values()) {
            boolean on = t == tab, hover = SystemsScreen.in(mx, my, x, y, w, 18);
            if (on || hover) Ui.smoothRound(g, x, y, w, 18, 5, on ? 0x2AFFFFFF : 0x12FFFFFF);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, t.label, w - 22)), x + 7, ty(y, 18), Ui.TEXT, false);
            String count = t == Tab.PLATS ? String.valueOf(foods("").size()) : t == Tab.CUISSON ? String.valueOf(cooks.size())
                    : t == Tab.RECETTES ? String.valueOf(recipes.size()) : "";
            if (!count.isEmpty()) {
                Component c = Ui.modern(count);
                g.drawString(font, c, x + w - font.width(c) - 6, ty(y, 18), 0xFF8E9298, false);
            }
            hits.add(new Hit(x, y, w, 18, () -> {
                tab = t;
                scroll = 0;
                if (t == Tab.DEPENDANCE) openDependance(depSel);
                depName.focused = false;
                depMessage.focused = false;
                recName.focused = false;
                rarName.focused = false;
            }));
            y += 20;
        }
    }

    // ---- Plats ----

    private String renderPlats(GuiGraphics g, int mx, int my) {
        int ficheW = 150;
        int gx0 = x0() + LEFT + 8, gw = W() - LEFT - ficheW - 24, top = bodyTop() + 6;
        Ui.smoothRound(g, gx0, top, gw, 16, 5, search.focused ? 0x2EFFFFFF : 0x16FFFFFF);
        search.render(g, font, gx0 + 6, ty(top, 16), gw - 12, Ui.TEXT, false);
        hits.add(new Hit(gx0, top, gw, 16, () -> search.focused = true));

        List<String> list = foods(search.value());
        int cell = 22, cols = Math.max(1, gw / cell), gy = top + 22, viewH = bodyBottom() - gy - 2;
        int gxs = gx0 + (gw - cols * cell) / 2;
        g.enableScissor(gx0 - 2, gy, gx0 + gw + 2, gy + viewH);
        String hover = null;
        for (int i = 0; i < list.size(); i++) {
            int cx = gxs + (i % cols) * cell, cy = gy + (i / cols) * cell - gridScroll;
            if (cy + cell < gy || cy > gy + viewH) continue;
            String id = list.get(i);
            boolean on = id.equals(sel), hv = SystemsScreen.in(mx, my, cx, cy, cell - 2, cell - 2) && my >= gy && my < gy + viewH;
            Ui.smoothRound(g, cx, cy, cell - 2, cell - 2, 4, on ? 0x44FFB340 : hv ? 0x26FFFFFF : 0x10FFFFFF);
            g.renderItem(stack(id), cx + 2, cy + 2);
            if (pending.containsKey(id)) Ui.smoothRound(g, cx + cell - 7, cy + 1, 4, 4, 2, 0xFF000000 | ORANGE);
            if (hv) hover = id;
            if (cy >= gy - 2 && cy + cell <= gy + viewH + 2) hits.add(new Hit(cx, cy, cell - 2, cell - 2, () -> {
                sel = id;
                search.focused = false;
            }));
        }
        g.disableScissor();
        gridMax = Math.max(0, ((list.size() + cols - 1) / cols) * cell - viewH);
        if (list.isEmpty()) g.drawString(font, Ui.modern("Rien ne correspond"), gx0 + 4, gy + 6, 0xFF8E9298, false);

        // Fiche de l'aliment choisi
        int fx = x0() + W() - ficheW - 8, fy = top;
        g.fill(fx - 6, bodyTop(), fx - 5, bodyBottom(), 0x14FFFFFF);
        if (sel.isEmpty() || !edible(sel)) {
            g.drawString(font, Ui.modern("Choisis un aliment"), fx, fy + 4, 0xFF8E9298, false);
            return hover;
        }
        Ui.smoothRound(g, fx, fy, 40, 40, 8, 0x14FFFFFF);
        g.pose().pushPose();
        g.pose().translate(fx + 4, fy + 4, 0);
        g.pose().scale(2F, 2F, 1F);
        g.renderItem(stack(sel), 0, 0);
        g.pose().popPose();
        g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, name(sel), ficheW - 48)), fx + 46, fy + 6, Ui.TEXT, false);
        String tabName = ItemEdits.folders().getOrDefault(ItemEdits.tabOf(sel), "");
        if (!tabName.isEmpty()) {
            Component t = Ui.modern(SystemsScreen.fit(font, tabName, ficheW - 56));
            Ui.smoothRound(g, fx + 46, fy + 19, font.width(t) + 10, 12, 6, Ui.alpha(ORANGE, 0.18F));
            g.drawString(font, t, fx + 51, fy + 21, 0xFFFFD08A, false);
        }
        int y = fy + 48;
        String id = sel;
        stepper(g, "Nutrition (sur 20)", nutrition(id) + " / 20", fx, y, ficheW, mx, my, d -> change(id, "nutrition", clamp(nutrition(id) + d, 0, 20)));
        y += 28;
        stepper(g, "Saturation", String.format(Locale.FRANCE, "%.1f", saturation(id)), fx, y, ficheW, mx, my,
                d -> change(id, "saturation", Math.round(Math.max(0F, Math.min(2F, saturation(id) + d * 0.1F)) * 10F) / 10F));
        y += 28;
        stepper(g, "Soif rendue (sur 20)", thirst(id) == 0 ? "aucune" : "+" + thirst(id), fx, y, ficheW, mx, my,
                d -> change(id, "thirst", clamp(thirst(id) + d, 0, 20)));
        y += 28;
        double exp = expiry(id);
        String expLabel = exp < 0 ? "Défaut (" + days + " j)" : exp == 0 ? "Ne périme pas" : fmtDays(exp);
        stepper(g, "Péremption", expLabel, fx, y, ficheW, mx, my, d -> {
            double now = expiry(id);
            int min = baseHasExpiry(id) ? 0 : -1;
            int next = clamp((int) Math.round(now) + (d > 0 ? Math.max(1, d / 10 * 5) : Math.min(-1, d / 10 * 5)), min, 60);
            change(id, "expiryDays", next);
        });
        y += 30;
        // Cuisson : une seule ligne, qui reste dans le cadre.
        String[] cook = cookOf(fullId(id));
        int ch = 18;
        y = Math.min(y, bodyBottom() - ch - 4);
        Ui.smoothRound(g, fx, y, ficheW, ch, 6, 0x12FFFFFF);
        Component cl = Ui.modernBold("Cuisson");
        g.drawString(font, cl, fx + 6, ty(y, ch), Ui.TEXT, false);
        int tx = fx + 10 + font.width(cl), tw = ficheW - (tx - fx) - 6;
        if (cook != null) {
            ItemStack out = itemStack(cook[1]);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, cook[2] + " s → " + out.getHoverName().getString(), tw)),
                    tx, ty(y, ch), 0xFFFFD08A, false);
        } else {
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "aucune pour l'instant", tw)), tx, ty(y, ch), 0xFF8E9298, false);
        }
        return hover;
    }

    // ---- Nutrition ----

    // ---- Eau (soif) ----

    private static String fmtMinutes(double m) {
        if (m < 60) return Math.round(m) + " min";
        long h = (long) m / 60, r = Math.round(m - h * 60);
        return h + " h" + (r > 0 ? " " + r : "");
    }

    private int renderEau(GuiGraphics g, int y, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        // Soif active
        Ui.smoothRound(g, ex, y, ew, 34, 8, 0x14FFFFFF);
        Ui.smoothRound(g, ex + 8, y + 8, 18, 18, 6, Ui.alpha(BLUE, 0.2F));
        g.renderItem(stack("bouteille_eau"), ex + 9, y + 9);
        g.drawString(font, Ui.modernBold("Barre de soif"), ex + 32, y + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, water ? "Les joueurs doivent boire pour ne pas perdre de vie"
                : "Désactivée : la barre de soif est cachée", ew - 72)), ex + 32, y + 19, 0xFF8A8E95, false);
        toggle(g, ex + ew - 30, y + 11, water, () -> water = !water);
        y += 40;
        if (water) {
            // Vitesse
            Ui.smoothRound(g, ex, y, ew, 70, 8, 0x12FFFFFF);
            int hw = (ew - 24) / 2;
            stepper(g, "Barre pleine → vide en", fmtMinutes(waterMinutes), ex + 8, y + 6, hw, mx, my,
                    d -> waterMinutes = clamp(waterMinutes + (waterMinutes > 60 || (waterMinutes == 60 && d > 0) ? d * 10 : d * 5), 5, 600));
            stepper(g, "En courant", "×" + waterSprint + (waterSprint == 1 ? " (pareil)" : " plus vite"), ex + 16 + hw, y + 6, hw, mx, my,
                    d -> waterSprint = clamp(waterSprint + Integer.signum(d), 1, 5));
            double perDrop = waterMinutes / 10.0;
            String ex1 = "Une goutte se vide toutes les " + (perDrop < 1 ? Math.round(perDrop * 60) + " s" : fmtMinutes(perDrop))
                    + " · 1 jour de jeu = 20 min";
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, ex1, ew - 16)), ex + 8, y + 40, 0xFF9DA1A8, false);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "À 0 : lenteur, plus de course, puis perte de vie.", ew - 16)),
                    ex + 8, y + 52, 0xFF8A8E95, false);
            y += 76;
        }

        // Boissons : soif rendue par chacune (sur 20 = 10 gouttes)
        g.drawString(font, Ui.modernBold("Ce que rend chaque boisson"), ex, y + 2, Ui.TEXT, false);
        y += 15;
        List<String> drinks = new ArrayList<>();
        for (String id : ItemEdits.ids()) if (ItemEdits.typeOf(id).equals("drink") || thirst(id) > 0) drinks.add(id);
        if (drinks.isEmpty()) {
            g.drawString(font, Ui.modern("Aucune boisson pour l'instant."), ex, y + 2, 0xFF8E9298, false);
            return y + 16;
        }
        int cw = (ew - 6) / 2;
        for (int i = 0; i < drinks.size(); i++) {
            String id = drinks.get(i);
            int cx = ex + (i % 2) * (cw + 6), cy = y + (i / 2) * 24;
            Ui.smoothRound(g, cx, cy, cw, 22, 6, pending.containsKey(id) ? 0x1CFFB340 : 0x12FFFFFF);
            g.renderItem(stack(id), cx + 3, cy + 3);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, name(id), cw - 98)), cx + 22, ty(cy, 22), Ui.TEXT, false);
            int t = thirst(id);
            inline(g, t == 0 ? "0" : (t % 2 == 0 ? t / 2 + " g" : t / 2 + ",5 g"), cx + cw - 72, cy + 3, 68, mx, my,
                    d -> change(id, "thirst", clamp(thirst(id) + Integer.signum(d), 0, 20)));
        }
        y += ((drinks.size() + 1) / 2) * 24 + 2;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "g = gouttes rendues (la barre en a 10). Un clic = une demi-goutte.", ew)),
                ex, y, 0xFF8A8E95, false);
        return y + 14;
    }

    private int renderNutrition(GuiGraphics g, int y, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        g.drawString(font, Ui.modernBold("Tous les aliments"), ex, y, Ui.TEXT, false);
        Component hint = Ui.modern("nutrition · saturation · soif");
        g.drawString(font, hint, ex + ew - font.width(hint), y, 0xFF8A8E95, false);
        y += 13;
        List<String> list = foods("");
        list.sort((a, b) -> nutrition(b) - nutrition(a));
        for (String id : list) {
            boolean hv = SystemsScreen.in(mx, my, ex, y, ew, 22);
            Ui.smoothRound(g, ex, y, ew, 22, 6, hv ? 0x22FFFFFF : 0x12FFFFFF);
            g.renderItem(stack(id), ex + 3, y + 3);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, name(id), ew - 190)), ex + 24, ty(y, 22), Ui.TEXT, false);
            int bx = ex + ew - 160, n = nutrition(id);
            Ui.smoothRound(g, bx, y + 10, 70, 3, 1, 0x30FFFFFF);
            if (n > 0) Ui.smoothRound(g, bx, y + 10, Math.max(3, 70 * n / 20), 3, 1, 0xFF000000 | ORANGE);
            g.drawString(font, Ui.modernBold(String.valueOf(n)), bx + 74, ty(y, 22), Ui.TEXT, false);
            g.drawString(font, Ui.modern(String.format(Locale.FRANCE, "%.1f", saturation(id))), ex + ew - 62, ty(y, 22), 0xFFC8CBD0, false);
            int th = thirst(id);
            g.drawString(font, Ui.modern(th > 0 ? "+" + th : "—"), ex + ew - 24, ty(y, 22), th > 0 ? 0xFF7CC8FF : 0xFF6E727A, false);
            hits.add(new Hit(ex, y, ew, 22, () -> {
                sel = id;
                tab = Tab.PLATS;
            }));
            y += 24;
        }
        return y;
    }

    // ---- Péremption (et frigo) ----

    private int renderPeremption(GuiGraphics g, int y, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        // Durée par défaut
        Ui.smoothRound(g, ex, y, ew, 36, 8, 0x12FFFFFF);
        g.drawString(font, Ui.modernBold("Durée par défaut"), ex + 8, y + 7, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Pour les aliments sans durée à eux. 1 jour = 20 min.", ew - 130)), ex + 8, y + 20, 0xFF8A8E95, false);
        inline(g, days + (days > 1 ? " jours" : " jour"), ex + ew - 108, y + 10, 100, mx, my, d -> days = clamp(days + Integer.signum(d), 1, 30));
        y += 42;
        // Info-bulle
        Ui.smoothRound(g, ex, y, ew, 24, 8, 0x12FFFFFF);
        g.drawString(font, Ui.modern("Afficher le temps restant dans l'info-bulle"), ex + 8, ty(y, 24), Ui.TEXT, false);
        toggle(g, ex + ew - 30, y + 6, tooltip, () -> tooltip = !tooltip);
        y += 30;

        // Frigo
        Ui.smoothRound(g, ex, y, ew, 144 + ((fridges.size() + 1) / 2) * 24, 8, 0x14FFFFFF);
        Ui.smoothRound(g, ex + 8, y + 8, 18, 18, 6, Ui.alpha(BLUE, 0.2F));
        g.fill(ex + 16, y + 11, ex + 18, y + 23, 0xFF5AC8FA);
        g.fill(ex + 11, y + 16, ex + 23, y + 18, 0xFF5AC8FA);
        g.drawString(font, Ui.modernBold("Frigo"), ex + 32, y + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern("Dans un frigo, la nourriture périme moins vite"), ex + 32, y + 19, 0xFF8A8E95, false);
        toggle(g, ex + ew - 30, y + 11, fridge, () -> fridge = !fridge);
        y += 34;
        String label = !fridge ? "désactivé" : fridgePct >= 100 ? "ne périme plus" : "−" + fridgePct + " %";
        g.drawString(font, Ui.modern("Réduction de la péremption · "), ex + 8, y, 0xFFB4B8BE, false);
        g.drawString(font, Ui.modernBold(label), ex + 8 + font.width(Ui.modern("Réduction de la péremption · ")), y, Ui.TEXT, false);
        y += 13;
        int sx = ex + 12, sw = ew - 24;
        sliderX = sx;
        sliderW = sw;
        boolean sh = SystemsScreen.in(mx, my, sx - 4, y - 4, sw + 8, 12) || dragging;
        Ui.smoothRound(g, sx, y, sw, 3, 1, 0x30FFFFFF);
        int kx = sx + sw * fridgePct / 100;
        if (fridgePct > 0) Ui.smoothRound(g, sx, y, Math.max(3, kx - sx), 3, 1, fridge ? 0xFF000000 | BLUE : 0xFF6E727A);
        Ui.smoothRound(g, kx - 4, y - 3, 9, 9, 4, sh ? 0xFFFFFFFF : 0xFFE2E4E8);
        y += 11;
        String ex1;
        if (!fridge) ex1 = "Le frigo ne change rien à la péremption.";
        else if (fridgePct >= 100) ex1 = "Rien ne périme tant que c'est dans un frigo.";
        else if (fridgePct == 0) ex1 = "Le frigo ne ralentit rien (0 %).";
        else ex1 = "Un aliment qui périme en " + days + " j se garde " + fmtDays(days / (1 - fridgePct / 100.0)) + " au frigo.";
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, ex1, ew - 16)), ex + 8, y, 0xFF9DA1A8, false);
        y += 14;
        // Il faut un générateur allumé à portée ; chaque frigo en marche lui fait consommer plus.
        stepper(g, "Consommation sur le générateur", fmtLoad(fridgeLoad), ex + 8, y, Math.min(150, ew - 16), mx, my,
                d -> fridgeLoad = clamp(fridgeLoad + Integer.signum(d) * (Math.abs(d) >= 10 ? 10 : 1), 0, FoodSettings.Settings.MAX_LOAD));
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Marche seulement avec un générateur allumé à portée.", ew - 16)),
                ex + 8, y + 31, 0xFF8A8E95, false);
        y += 44;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Blocs qui comptent comme frigo (×2 = frigo double, 54 cases)", ew - 16)), ex + 8, y, 0xFFB4B8BE, false);
        y += 12;
        int cw = (ew - 20) / 2;
        for (int i = 0; i < fridges.size(); i++) {
            int cx = ex + 8 + (i % 2) * (cw + 4), cy = y + (i / 2) * 24;
            String fid = fridges.get(i);
            Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(fid));
            Ui.smoothRound(g, cx, cy, cw, 20, 6, Ui.alpha(BLUE, 0.14F));
            g.renderItem(new ItemStack(block.asItem()), cx + 2, cy + 2);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, new ItemStack(block).getHoverName().getString(), cw - 60)), cx + 21, ty(cy, 20), Ui.TEXT, false);
            // « ×2 » : frigo double, 54 cases au lieu de 27.
            boolean dbl = doubleFridges.contains(fid);
            int px = cx + cw - 38;
            boolean ph = SystemsScreen.in(mx, my, px, cy + 3, 22, 14);
            Ui.smoothRound(g, px, cy + 3, 22, 14, 5, dbl ? (0xFF000000 | BLUE) : ph ? 0x30FFFFFF : 0x16FFFFFF);
            Component two = Ui.modernBold("×2");
            g.drawString(font, two, px + 11 - font.width(two) / 2, ty(cy + 3, 14), dbl ? 0xFFFFFFFF : 0xFF8E9298, false);
            hits.add(new Hit(px, cy + 3, 22, 14, () -> {
                if (!doubleFridges.remove(fid)) doubleFridges.add(fid);
                dirty = true;
            }));
            boolean xh = SystemsScreen.in(mx, my, cx + cw - 13, cy, 13, 20);
            g.drawString(font, Ui.modernBold("×"), cx + cw - 10, ty(cy, 20), xh ? 0xFFFF8A80 : 0xFF8E9298, false);
            int idx = i;
            hits.add(new Hit(cx + cw - 13, cy, 13, 20, () -> {
                doubleFridges.remove(fridges.remove(idx));
                dirty = true;
            }));
        }
        y += ((fridges.size() + 1) / 2) * 24;
        y = button(g, "+ Ajouter un bloc frigo", ex + 8, y, ew - 16, mx, my, () -> openPicker(false)) + 14;
        y += 6;

        // Congélateur : rien n'y périme.
        Ui.smoothRound(g, ex, y, ew, 66 + (freezer ? 88 : 0) + ((freezers.size() + 1) / 2) * 24, 8, 0x14FFFFFF);
        Ui.smoothRound(g, ex + 8, y + 8, 18, 18, 6, Ui.alpha(BLUE, 0.2F));
        g.fill(ex + 16, y + 11, ex + 18, y + 23, 0xFFCFEEFF);
        g.fill(ex + 11, y + 16, ex + 23, y + 18, 0xFFCFEEFF);
        g.fill(ex + 13, y + 13, ex + 15, y + 15, 0xFFCFEEFF);
        g.fill(ex + 19, y + 19, ex + 21, y + 21, 0xFFCFEEFF);
        g.fill(ex + 19, y + 13, ex + 21, y + 15, 0xFFCFEEFF);
        g.fill(ex + 13, y + 19, ex + 15, y + 21, 0xFFCFEEFF);
        g.drawString(font, Ui.modernBold("Congélateur"), ex + 32, y + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, freezer ? "Dans un congélateur, rien ne périme (9 cases)" : "Désactivé : la nourriture y périme normalement", ew - 72)),
                ex + 32, y + 19, 0xFF8A8E95, false);
        toggle(g, ex + ew - 30, y + 11, freezer, () -> freezer = !freezer);
        y += 34;
        if (freezer) {
            // Décongélation : un aliment sorti reste gelé (bleu) un moment ; le manger gelé = gelé sur place + 1 cœur.
            stepper(g, "Décongélation une fois sorti", fmtSeconds(thawSec), ex + 8, y, Math.min(150, ew - 16), mx, my, d -> {
                int step = thawSec < 60 || (thawSec == 60 && d < 0) ? 5 : thawSec < 600 || (thawSec == 600 && d < 0) ? 30 : 300;
                thawSec = clamp(thawSec + Integer.signum(d) * step * (Math.abs(d) >= 10 ? 4 : 1), 5, 7200);
            });
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Manger un aliment encore gelé : figé ~10 s et 1 cœur de dégâts.", ew - 16)),
                    ex + 8, y + 31, 0xFF8A8E95, false);
            y += 44;
            stepper(g, "Consommation sur le générateur", fmtLoad(freezerLoad), ex + 8, y, Math.min(150, ew - 16), mx, my,
                    d -> freezerLoad = clamp(freezerLoad + Integer.signum(d) * (Math.abs(d) >= 10 ? 10 : 1), 0, FoodSettings.Settings.MAX_LOAD));
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Marche seulement avec un générateur allumé à portée.", ew - 16)),
                    ex + 8, y + 31, 0xFF8A8E95, false);
            y += 44;
        }
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Blocs qui comptent comme congélateur (clic droit = rangement)", ew - 16)), ex + 8, y, 0xFFB4B8BE, false);
        y += 12;
        for (int i = 0; i < freezers.size(); i++) {
            int cx = ex + 8 + (i % 2) * (cw + 4), cy = y + (i / 2) * 24;
            Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(freezers.get(i)));
            Ui.smoothRound(g, cx, cy, cw, 20, 6, Ui.alpha(BLUE, 0.14F));
            g.renderItem(new ItemStack(block.asItem()), cx + 2, cy + 2);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, new ItemStack(block).getHoverName().getString(), cw - 36)), cx + 21, ty(cy, 20), Ui.TEXT, false);
            boolean xh = SystemsScreen.in(mx, my, cx + cw - 13, cy, 13, 20);
            g.drawString(font, Ui.modernBold("×"), cx + cw - 10, ty(cy, 20), xh ? 0xFFFF8A80 : 0xFF8E9298, false);
            int idx = i;
            hits.add(new Hit(cx + cw - 13, cy, 13, 20, () -> {
                freezers.remove(idx);
                dirty = true;
            }));
        }
        y += ((freezers.size() + 1) / 2) * 24;
        y = button(g, "+ Ajouter un bloc congélateur", ex + 8, y, ew - 16, mx, my, () -> openPicker(true)) + 14;
        return y;
    }

    /** Dixièmes de litre par heure : « + 1,5 L/h », ou « rien » à 0. */
    private static String fmtLoad(int tenths) {
        if (tenths <= 0) return "rien";
        return "+ " + (tenths % 10 == 0 ? String.valueOf(tenths / 10) : (tenths / 10) + "," + (tenths % 10)) + " L/h";
    }

    private static String fmtSeconds(int s) {
        if (s < 60) return s + " s";
        int m = s / 60, r = s % 60;
        if (m < 60) return m + " min" + (r > 0 ? " " + r + " s" : "");
        return m / 60 + " h" + (m % 60 > 0 ? " " + m % 60 : "");
    }

    // ---- Cuisson ----

    private static String fullId(String contentId) {
        return contentId.contains(":") ? contentId : "pandoramc:" + contentId;
    }

    private int renderCuisson(GuiGraphics g, int y, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        g.drawString(font, Ui.modernBold("Ce qui se cuit, et comment"), ex, y, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Clique sur un item pour le changer, sur le bloc pour en choisir un autre.", ew)),
                ex, y + 11, 0xFF8E9298, false);
        y += 25;
        if (cooks.isEmpty()) {
            g.drawString(font, Ui.modern("Aucune cuisson pour l'instant."), ex, y + 2, 0xFF8E9298, false);
            y += 14;
        }
        List<ResourceLocation> blocks = Cuisine.cookingBlocks();
        int bw = 96, sw = 62;
        for (int i = 0; i < cooks.size(); i++) {
            String[] c = cooks.get(i);
            int row = i;
            Ui.smoothRound(g, ex, y, ew, 24, 6, 0x12FFFFFF);
            // Cru → cuit : deux cases cliquables.
            for (int f = 0; f < 2; f++) {
                int cx = ex + 3 + f * 30;
                boolean hv = SystemsScreen.in(mx, my, cx, y + 2, 20, 20);
                Ui.smoothRound(g, cx, y + 2, 20, 20, 5, hv ? 0x30FFFFFF : 0x16FFFFFF);
                ItemStack st = itemStack(c[f]);
                if (st.isEmpty()) g.drawString(font, Ui.modernBold("?"), cx + 8, ty(y, 24), 0xFFC8CBD0, false);
                else g.renderItem(st, cx + 2, y + 4);
                int field = f;
                hits.add(new Hit(cx, y + 2, 20, 20, () -> openItemPicker(row, field)));
            }
            g.drawString(font, Ui.modern("→"), ex + 24, ty(y, 24), 0xFF8E9298, false);
            String rawName = c[0].isEmpty() ? "Choisis l'item cru" : itemStack(c[0]).getHoverName().getString();
            String outName = c[1].isEmpty() ? "choisis l'item cuit" : itemStack(c[1]).getHoverName().getString();
            int nx = ex + 58, nw = ew - 58 - bw - sw - 26;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, rawName + " → " + outName, nw)), nx, ty(y, 24), Ui.TEXT, false);
            // Bloc de cuisson : un clic passe au suivant.
            int bx = ex + ew - bw - sw - 20;
            boolean bh = SystemsScreen.in(mx, my, bx, y + 4, bw, 16);
            Ui.smoothRound(g, bx, y + 4, bw, 16, 5, bh ? 0x34FFFFFF : 0x1CFFFFFF);
            Component bn = Ui.modern(SystemsScreen.fit(font, blockName(c[3]), bw - 10));
            g.drawString(font, bn, bx + (bw - font.width(bn)) / 2, ty(y + 4, 16), 0xFFFFD08A, false);
            hits.add(new Hit(bx, y + 4, bw, 16, () -> {
                int idx = c[3].isEmpty() ? -1 : blocks.indexOf(ResourceLocation.tryParse(c[3]));
                c[3] = idx + 1 >= blocks.size() ? "" : blocks.get(idx + 1).toString();
                touchCooks();
            }));
            // Durée en secondes (par 5 s, Maj = par 50 s).
            inline(g, c[2] + " s", ex + ew - sw - 16, y + 4, sw, mx, my, d -> {
                c[2] = String.valueOf(clamp(Integer.parseInt(c[2]) + d * 5, 5, 3600));
                cooksTouched = true;
            });
            // Supprimer
            boolean xh = SystemsScreen.in(mx, my, ex + ew - 13, y, 13, 24);
            g.drawString(font, Ui.modernBold("×"), ex + ew - 10, ty(y, 24), xh ? 0xFFFF8A80 : 0xFF8E9298, false);
            hits.add(new Hit(ex + ew - 13, y, 13, 24, () -> {
                cooks.remove(row);
                touchCooks();
            }));
            y += 26;
        }
        y = button(g, "+ Ajouter une cuisson", ex, y + 2, ew, mx, my, () -> {
            cooks.add(new String[] {"", "", "30", ""});
            touchCooks();
            openItemPicker(cooks.size() - 1, 0);
        }) + 8;
        // Cuisson ratée selon l'expérience
        Ui.smoothRound(g, ex, y, ew, burn ? 98 : 34, 8, 0x14FFFFFF);
        Ui.smoothRound(g, ex + 8, y + 8, 18, 18, 6, Ui.alpha(ORANGE, 0.2F));
        g.renderItem(itemStack("pandoramc:nourriture_brulee"), ex + 9, y + 9);
        g.drawString(font, Ui.modernBold("Cuisson ratée"), ex + 32, y + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, burn ? "Si ça rate, l'aliment devient de la nourriture brûlée"
                : "Désactivé : la cuisson réussit toujours", ew - 72)), ex + 32, y + 19, 0xFF8A8E95, false);
        toggle(g, ex + ew - 30, y + 11, burn, () -> burn = !burn);
        y += 34;
        if (burn) {
            int hw = (ew - 24) / 2;
            stepper(g, "Chance de rater au début", burnPct + " %", ex + 8, y, hw, mx, my, d -> burnPct = clamp(burnPct + d * 5, 0, 100));
            stepper(g, "Cuissons pour ne plus rater", String.valueOf(burnXp), ex + 16 + hw, y, hw, mx, my, d -> burnXp = clamp(burnXp + d * 5, 5, 1000));
            y += 32;
            int mid = Math.round(burnPct / 2F);
            String ex1 = burnPct == 0 ? "La cuisson ne rate jamais."
                    : "Débutant : " + burnPct + " % de rater · après " + burnXp / 2 + " cuissons : " + mid + " % · après " + burnXp + " : 0 %";
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, ex1, ew - 16)), ex + 8, y, 0xFF9DA1A8, false);
            y += 12;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Chaque joueur gagne 1 point d'expérience à chaque aliment posé sur le grill.", ew - 16)),
                    ex + 8, y, 0xFF8A8E95, false);
            y += 20;
        }
        y += 6;
        // Plat qui crame : oublié dans la marmite ou la poêle une fois prêt.
        Ui.smoothRound(g, ex, y, ew, scorch ? 66 : 34, 8, 0x14FFFFFF);
        Ui.smoothRound(g, ex + 8, y + 8, 18, 18, 6, Ui.alpha(ORANGE, 0.2F));
        g.renderItem(itemStack("pandoramc:marmite"), ex + 9, y + 9);
        g.drawString(font, Ui.modernBold("Plat qui crame"), ex + 32, y + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, scorch ? "Laissé trop longtemps sur le feu, le plat devient de la nourriture brûlée"
                : "Désactivé : le plat attend sans brûler", ew - 72)), ex + 32, y + 19, 0xFF8A8E95, false);
        toggle(g, ex + ew - 30, y + 11, scorch, () -> scorch = !scorch);
        y += 34;
        if (scorch) {
            int hw = (ew - 24) / 2;
            stepper(g, "Temps avant de cramer", scorchSec + " s", ex + 8, y, hw, mx, my, d -> scorchSec = clamp(scorchSec + d, 1, 3600));
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Compté à partir du « ding » : récupère ton plat avant !", hw)),
                    ex + 16 + hw, y + 10, 0xFF9DA1A8, false);
            y += 32;
        }
        y += 6;
        return y + 6;
    }

    // ---- Dépendance (viande humaine) ----

    /** Remplace les réglages de dépendance en cours, avec la liste d'items du menu. */
    /** Nouveaux types proposés : nom, puis ses produits de départ. */
    private static final String[][] DEP_MODELS = {{"Alcool", "biere", "bourbon"}, {"Cigarette", "cigarette"}, {"Drogue", "morphine"}, {"Nouvelle dépendance"}};

    private void editDep(java.util.function.UnaryOperator<Dependance.Kind> change) {
        if (depSel >= deps.size()) return;
        deps.set(depSel, change.apply(deps.get(depSel)));
        depTouched = true;
        dirty = true;
    }

    private void openDependance(int index) {
        depSel = index;
        depDelete = false;
        depName.focused = false;
        depMessage.focused = false;
        if (index >= deps.size()) return;
        Dependance.Kind k = deps.get(index);
        depName.setValue(k.name());
        depMessage.setValue(k.message());
        // Vide au premier affichage de l'écran : rien à demander tant que l'onglet n'est pas ouvert.
        if (tab == Tab.DEPENDANCE) PacketDistributor.sendToServer(new Dependance.PlayerPayload(k.id(), "", 0));
    }

    private void newDependance(String[] model) {
        Map<String, Integer> items = new java.util.LinkedHashMap<>();
        for (int i = 1; i < model.length; i++) if (ItemEdits.item(model[i]) != null) items.put("pandoramc:" + model[i], 10);
        deps.add(Dependance.Kind.create("t" + Long.toString(System.currentTimeMillis(), 36), model[0], items,
                java.util.EnumSet.of(Dependance.Effect.FAIBLESSE, Dependance.Effect.LENTEUR)));
        depTouched = true;
        dirty = true;
        scroll = 0;
        openDependance(deps.size() - 1);
        depName.focused = model.length == 1;
    }

    /** Peut-on prendre cet item (le manger, le boire, le fumer, se l'injecter) ? */
    private static boolean takeable(Item item) {
        ItemStack stack = new ItemStack(item);
        return item instanceof fr.pandoramc.dependance.ProduitItem || stack.has(net.minecraft.core.component.DataComponents.FOOD)
                || item instanceof net.minecraft.world.item.PotionItem || item == Items.MILK_BUCKET;
    }

    private void pickTakeable(String title, Consumer<String> set) {
        openPicker(false);
        pickTakeable = true;
        pickTitle = title;
        pickCurrent = "";
        pickItem = set;
        depName.focused = false;
        depMessage.focused = false;
    }

    /** Titre et sous-titre d'une carte de {@code h} pixels, avec son icône. */
    private void depCard(GuiGraphics g, ItemStack icon, String title, String sub, int x, int y, int w, int h, int room) {
        Ui.smoothRound(g, x, y, w, h, 8, 0x14FFFFFF);
        Ui.smoothRound(g, x + 8, y + 8, 18, 18, 6, Ui.alpha(RED, 0.2F));
        g.renderItem(icon, x + 9, y + 9);
        g.drawString(font, Ui.modernBold(title), x + 32, y + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, sub, w - 40 - room)), x + 32, y + 19, 0xFF8A8E95, false);
    }

    private void textField(GuiGraphics g, ModernField field, int x, int y, int w) {
        Ui.smoothRound(g, x, y, w, 16, 5, field.focused ? 0x2EFFFFFF : 0x16FFFFFF);
        field.render(g, font, x + 6, ty(y, 16), w - 12, Ui.TEXT, false);
        hits.add(new Hit(x, y, w, 16, () -> {
            depName.focused = field == depName;
            depMessage.focused = field == depMessage;
        }));
    }

    private void cross(GuiGraphics g, int x, int y, int h, int mx, int my, Runnable action) {
        boolean over = SystemsScreen.in(mx, my, x, y, 13, h);
        g.drawString(font, Ui.modernBold("×"), x + 3, ty(y, h), over ? 0xFFFF8A80 : 0xFF8E9298, false);
        hits.add(new Hit(x, y, 13, h, action));
    }

    private int renderDependance(GuiGraphics g, int y, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16, hw = (ew - 24) / 2;
        // Type affiché, et création d'un nouveau
        int nw = 74;
        if (!deps.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (Dependance.Kind k : deps) names.add(k.name().isBlank() ? "Sans nom" : k.name());
            dropdown(g, "Type", names, Math.min(depSel, deps.size() - 1), ex, y, ew - nw - 6, mx, my, this::openDependance);
        }
        if (deps.size() < Dependance.MAX_KINDS) {
            int nx = ex + ew - nw, ny = y;
            pill(g, Ui.modernBold("+ Nouveau"), nx, y, nw, 16, SystemsScreen.in(mx, my, nx, y, nw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
            hits.add(new Hit(nx, y, nw, 16, () -> drop = new Drop(nx, ny + 17, nw, List.of("Alcool", "Cigarette", "Drogue", "Autre…"), -1,
                    i -> newDependance(DEP_MODELS[i]))));
        }
        y += 22;
        if (depSel >= deps.size()) return note(g, "Aucun type de dépendance : crée-en un avec « + Nouveau ».", ex, y + 4, ew) + 6;
        Dependance.Kind s = deps.get(depSel);

        // Nom, activé, supprimer
        Component del = Ui.modern(depDelete ? "Confirmer ?" : "Supprimer");
        int dw = font.width(del) + 14;
        Ui.smoothRound(g, ex, y, ew, 28, 8, 0x14FFFFFF);
        textField(g, depName, ex + 8, y + 6, ew - dw - 54);
        pill(g, del, ex + ew - dw - 38, y + 6, dw, 16, depDelete ? Ui.alpha(RED, 0.4F) : 0x1CFFFFFF, 0xFFFFB3AD);
        hits.add(new Hit(ex + ew - dw - 38, y + 6, dw, 16, () -> {
            if (!depDelete) {
                depDelete = true;
                return;
            }
            deps.remove(depSel);
            depTouched = true;
            dirty = true;
            openDependance(Math.max(0, depSel - 1));
        }));
        toggle(g, ex + ew - 30, y + 8, s.active(), () -> editDep(k -> k.with("actif", !k.active())));
        y += 34;

        // Produits et points gagnés à chaque prise
        g.drawString(font, Ui.modernBold("Produits"), ex, y + 2, Ui.TEXT, false);
        Component hint = Ui.modern("points de dépendance par prise");
        g.drawString(font, hint, ex + ew - font.width(hint), y + 2, 0xFF8A8E95, false);
        y += 15;
        for (Map.Entry<String, Integer> e : s.items().entrySet()) {
            String id = e.getKey();
            int points = e.getValue();
            Ui.smoothRound(g, ex, y, ew, 22, 6, 0x12FFFFFF);
            g.renderItem(itemStack(id), ex + 3, y + 3);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, itemName(id), ew - 124)), ex + 24, ty(y, 22), Ui.TEXT, false);
            inline(g, "+" + points, ex + ew - 86, y + 3, 68, mx, my, d -> editDep(k -> k.item(id, clamp(points + d, 0, Dependance.MAX))));
            cross(g, ex + ew - 13, y, 22, mx, my, () -> editDep(k -> k.item(id, null)));
            y += 24;
        }
        if (s.items().size() < Dependance.MAX_ITEMS) {
            y = button(g, "+ Ajouter un produit", ex, y + 2, ew, mx, my, () -> pickTakeable("Produit qui rend dépendant",
                    id -> editDep(k -> k.items().containsKey(id) ? k : k.item(id, 10))));
        }
        y += 10;

        // Manque
        ItemStack icon = s.items().isEmpty() ? stack("viande_humaine") : itemStack(s.items().keySet().iterator().next());
        depCard(g, icon, "Manque", "Les effets restent actifs tant qu'on n'en a pas repris", ex, y, ew, 144, 0);
        y += 34;
        stepper(g, "Dépendant à partir de", s.threshold() + " / 100", ex + 8, y, hw, mx, my, d -> editDep(k -> k.with("seuil", clamp(k.threshold() + d * 5, 5, Dependance.MAX))));
        stepper(g, "En manque après", fmtMinutes(s.delayMin()), ex + 16 + hw, y, hw, mx, my, d -> editDep(k -> k.with("delaiMin", k.delayMin() + d)));
        y += 32;
        label(g, "Effets (plus forts à partir de " + Dependance.STRONG + ")", ex + 8, y);
        y += 11;
        int cw = (ew - 16 - 6) / 3, n = 0;
        for (Dependance.Effect e : Dependance.Effect.values()) {
            choice(g, e.label, ex + 8 + n % 3 * (cw + 3), y + n / 3 * 19, cw, s.effects().contains(e), RED, mx, my, () -> editDep(k -> k.flip(e)));
            n++;
        }
        y += 40;
        label(g, "Message", ex + 8, y + 4);
        textField(g, depMessage, ex + 58, y, ew - 66);
        y += 33;

        // Cure
        depCard(g, s.cure().isEmpty() ? stack("boite_de_medicaments") : itemStack(s.cure().get(0)), "Cure",
                s.cure().isEmpty() ? "Aucun médicament : impossible de guérir" : "Seul moyen de guérir, le temps ne suffit pas", ex, y, ew, 66, 0);
        y += 34;
        stepper(g, "Doses pour guérir", String.valueOf(s.doses()), ex + 8, y, hw, mx, my, d -> editDep(k -> k.with("doses", k.doses() + d)));
        stepper(g, "Entre deux doses", s.doseMin() == 0 ? "aucune attente" : fmtMinutes(s.doseMin()), ex + 16 + hw, y, hw, mx, my,
                d -> editDep(k -> k.with("doseMin", k.doseMin() + d)));
        y += 36;
        for (String id : s.cure()) {
            Ui.smoothRound(g, ex, y, ew, 22, 6, 0x12FFFFFF);
            g.renderItem(itemStack(id), ex + 3, y + 3);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, itemName(id), ew - 44)), ex + 24, ty(y, 22), Ui.TEXT, false);
            cross(g, ex + ew - 13, y, 22, mx, my, () -> editDep(k -> k.medicine(id, false)));
            y += 24;
        }
        if (s.cure().size() < Dependance.MAX_ITEMS) {
            y = button(g, "+ Ajouter un médicament", ex, y + 2, ew, mx, my, () -> pickTakeable("Médicament de la cure",
                    id -> editDep(k -> k.medicine(id, true))));
        }
        y += 10;

        // Nausée
        depCard(g, icon, "Nausée", "Après une prise, tant qu'on n'est pas dépendant", ex, y, ew, 86, 0);
        stepper(g, "Chance de nausée", s.nauseaPct() == 0 ? "jamais" : s.nauseaPct() + " %", ex + 8, y + 34, hw, mx, my, d -> editDep(k -> k.with("nauseePct", k.nauseaPct() + d * 5)));
        stepper(g, "Durée", s.nauseaSec() + " s", ex + 16 + hw, y + 34, hw, mx, my, d -> editDep(k -> k.with("nauseeSec", k.nauseaSec() + d)));
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, s.habituation() ? "Accoutumance : la nausée baisse peu à peu"
                : "Accoutumance : non, la nausée ne baisse pas peu à peu", ew - 46)), ex + 8, y + 69, 0xFF9DA1A8, false);
        toggle(g, ex + ew - 30, y + 67, s.habituation(), () -> editDep(k -> k.with("accoutumance", !k.habituation())));
        y += 96;

        // Joueurs connectés : changé tout de suite, sans « Actualiser ».
        if (Dependance.get().kind(s.id()) == null) return note(g, "Clique sur « Actualiser » pour créer ce type et voir les joueurs.", ex, y, ew) + 6;
        g.drawString(font, Ui.modernBold("Joueurs connectés"), ex, y + 2, Ui.TEXT, false);
        Component now = Ui.modern("changé tout de suite");
        g.drawString(font, now, ex + ew - font.width(now), y + 2, 0xFF8A8E95, false);
        y += 15;
        if (!Dependance.clientKind.equals(s.id())) return y + 6;
        for (Dependance.Row row : Dependance.clientPlayers) {
            Ui.smoothRound(g, ex, y, ew, 22, 6, 0x12FFFFFF);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, row.name(), ew - 200)), ex + 8, ty(y, 22), Ui.TEXT, false);
            String state = row.doses() > 0 ? "cure " + row.doses() + " / " + s.doses() : row.lacking() ? "en manque" : row.level() >= s.threshold() ? "dépendant" : "";
            if (!state.isEmpty()) {
                Component c = Ui.modern(state);
                g.drawString(font, c, ex + ew - 90 - font.width(c), ty(y, 22), 0xFF000000 | (row.doses() > 0 ? BLUE : RED), false);
            }
            inline(g, row.level() + " / 100", ex + ew - 82, y + 3, 78, mx, my, false, d -> PacketDistributor.sendToServer(
                    new Dependance.PlayerPayload(s.id(), row.id(), clamp(row.level() + (Math.abs(d) >= 10 ? d * 10 : d * 5), 0, Dependance.MAX))));
            y += 24;
        }
        return y + 6;
    }

    // ---- Mini-jeux ----

    private interface TuneEdit {
        FoodSettings.QteTuning apply(FoodSettings.QteTuning t, int d);
    }

    private void tuneStepper(GuiGraphics g, String label, String value, int x, int y, int w, int mx, int my, TuneEdit edit) {
        stepper(g, label, value, x, y, w, mx, my, d -> tune = edit.apply(tune, d).clamped());
    }

    private static String fmtTenths(int tenths) {
        return tenths % 10 == 0 ? (tenths / 10) + " s" : String.format(Locale.FRANCE, "%.1f s", tenths / 10F);
    }

    private int renderMiniJeux(GuiGraphics g, int y, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        int hw = (ew - 24) / 2;
        // Activés + chance + délai pour commencer.
        Ui.smoothRound(g, ex, y, ew, qte ? 66 : 34, 8, 0x14FFFFFF);
        Ui.smoothRound(g, ex + 8, y + 8, 18, 18, 6, Ui.alpha(ORANGE, 0.2F));
        g.renderItem(itemStack("pandoramc:planche_a_decouper"), ex + 9, y + 9);
        g.drawString(font, Ui.modernBold("Mini-jeux de cuisine"), ex + 32, y + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, qte ? "Touiller la marmite, faire sauter la poêle, découper sur la planche"
                : "Désactivé : tout se fait tout seul", ew - 72)), ex + 32, y + 19, 0xFF8A8E95, false);
        toggle(g, ex + ew - 30, y + 11, qte, () -> qte = !qte);
        y += 34;
        if (!qte) return y + 6;
        stepper(g, "Chance par cuisson (marmite, poêle)", qtePct + " %", ex + 8, y, hw, mx, my, d -> qtePct = clamp(qtePct + d * 5, 0, 100));
        tuneStepper(g, "Délai pour lancer le mini-jeu", tune.startSec() + " s", ex + 16 + hw, y, hw, mx, my,
                (t, d) -> new FoodSettings.QteTuning(t.potSpeed(), t.potZone(), t.potHold(), t.potTime(), t.panSpeed(), t.panZone(), t.panHold(),
                        t.panTime(), t.cutCount(), t.cutTol(), t.cutMiss(), t.cutTime(), t.startSec() + d));
        y += 38;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Passé ce délai sans jouer, ou si c'est raté : le plat est fichu. Sur la planche, il faut toujours découper.", ew)),
                ex, y, 0xFF9DA1A8, false);
        y += 16;
        // Niveaux tout prêts.
        label(g, "Difficulté", ex, y);
        y += 11;
        String[] names = {"Facile", "Normal", "Difficile"};
        FoodSettings.QteTuning[] presets = {FoodSettings.QteTuning.EASY, FoodSettings.QteTuning.NORMAL, FoodSettings.QteTuning.HARD};
        int cx = ex;
        boolean custom = true;
        for (int i = 0; i < 3; i++) {
            boolean on = tune.equals(presets[i]);
            if (on) custom = false;
            Component c = Ui.modernBold(names[i]);
            int w = font.width(c) + 18;
            boolean hv = SystemsScreen.in(mx, my, cx, y, w, 16);
            pill(g, c, cx, y, w, 16, on ? 0xFF30A55E : hv ? 0x34FFFFFF : 0x1CFFFFFF, on ? 0xFFFFFFFF : 0xFFC8CBD0);
            FoodSettings.QteTuning p = presets[i];
            hits.add(new Hit(cx, y, w, 16, () -> {
                tune = p;
                dirty = true;
            }));
            cx += w + 6;
        }
        if (custom) {
            Component c = Ui.modernBold("Personnalisé");
            pill(g, c, cx, y, font.width(c) + 18, 16, 0x30FFB340, 0xFFFFD08A);
        }
        y += 24;
        // Marmite
        y = gameCard(g, "pandoramc:marmite", "Marmite : touiller", "Garder la cuillère dans la zone verte de vitesse", ex, y, ew);
        tuneStepper(g, "Vitesse demandée", tune.potSpeed() + " %", ex + 8, y, hw, mx, my,
                (t, d) -> new FoodSettings.QteTuning(t.potSpeed() + d * 10, t.potZone(), t.potHold(), t.potTime(), t.panSpeed(), t.panZone(), t.panHold(),
                        t.panTime(), t.cutCount(), t.cutTol(), t.cutMiss(), t.cutTime(), t.startSec()));
        tuneStepper(g, "Largeur de la zone verte", tune.potZone() + " %", ex + 16 + hw, y, hw, mx, my,
                (t, d) -> new FoodSettings.QteTuning(t.potSpeed(), t.potZone() + d * 10, t.potHold(), t.potTime(), t.panSpeed(), t.panZone(), t.panHold(),
                        t.panTime(), t.cutCount(), t.cutTol(), t.cutMiss(), t.cutTime(), t.startSec()));
        y += 30;
        tuneStepper(g, "Temps à tenir dans la zone", fmtTenths(tune.potHold()), ex + 8, y, hw, mx, my,
                (t, d) -> new FoodSettings.QteTuning(t.potSpeed(), t.potZone(), t.potHold() + d * 5, t.potTime(), t.panSpeed(), t.panZone(), t.panHold(),
                        t.panTime(), t.cutCount(), t.cutTol(), t.cutMiss(), t.cutTime(), t.startSec()));
        tuneStepper(g, "Temps limite", tune.potTime() + " s", ex + 16 + hw, y, hw, mx, my,
                (t, d) -> new FoodSettings.QteTuning(t.potSpeed(), t.potZone(), t.potHold(), t.potTime() + d, t.panSpeed(), t.panZone(), t.panHold(),
                        t.panTime(), t.cutCount(), t.cutTol(), t.cutMiss(), t.cutTime(), t.startSec()));
        y += 38;
        // Poêle
        y = gameCard(g, "pandoramc:poele", "Poêle : faire sauter", "Secouer la poêle au bon rythme", ex, y, ew);
        tuneStepper(g, "Rythme demandé", tune.panSpeed() + " %", ex + 8, y, hw, mx, my,
                (t, d) -> new FoodSettings.QteTuning(t.potSpeed(), t.potZone(), t.potHold(), t.potTime(), t.panSpeed() + d * 10, t.panZone(), t.panHold(),
                        t.panTime(), t.cutCount(), t.cutTol(), t.cutMiss(), t.cutTime(), t.startSec()));
        tuneStepper(g, "Largeur de la zone verte", tune.panZone() + " %", ex + 16 + hw, y, hw, mx, my,
                (t, d) -> new FoodSettings.QteTuning(t.potSpeed(), t.potZone(), t.potHold(), t.potTime(), t.panSpeed(), t.panZone() + d * 10, t.panHold(),
                        t.panTime(), t.cutCount(), t.cutTol(), t.cutMiss(), t.cutTime(), t.startSec()));
        y += 30;
        tuneStepper(g, "Temps à tenir dans la zone", fmtTenths(tune.panHold()), ex + 8, y, hw, mx, my,
                (t, d) -> new FoodSettings.QteTuning(t.potSpeed(), t.potZone(), t.potHold(), t.potTime(), t.panSpeed(), t.panZone(), t.panHold() + d * 5,
                        t.panTime(), t.cutCount(), t.cutTol(), t.cutMiss(), t.cutTime(), t.startSec()));
        tuneStepper(g, "Temps limite", tune.panTime() + " s", ex + 16 + hw, y, hw, mx, my,
                (t, d) -> new FoodSettings.QteTuning(t.potSpeed(), t.potZone(), t.potHold(), t.potTime(), t.panSpeed(), t.panZone(), t.panHold(),
                        t.panTime() + d, t.cutCount(), t.cutTol(), t.cutMiss(), t.cutTime(), t.startSec()));
        y += 38;
        // Planche
        y = gameCard(g, "pandoramc:planche_a_decouper", "Planche : découper", "Un clic sur chaque trait, de gauche à droite", ex, y, ew);
        tuneStepper(g, "Nombre de traits", tune.cutCount() == 0 ? "Selon les ingrédients" : String.valueOf(tune.cutCount()), ex + 8, y, hw, mx, my,
                (t, d) -> {
                    int n = t.cutCount() + Integer.signum(d);
                    n = n < 2 ? (d < 0 ? 0 : 2) : n;
                    return new FoodSettings.QteTuning(t.potSpeed(), t.potZone(), t.potHold(), t.potTime(), t.panSpeed(), t.panZone(), t.panHold(),
                            t.panTime(), n, t.cutTol(), t.cutMiss(), t.cutTime(), t.startSec());
                });
        tuneStepper(g, "Largeur de la zone de coupe", tune.cutTol() + " %", ex + 16 + hw, y, hw, mx, my,
                (t, d) -> new FoodSettings.QteTuning(t.potSpeed(), t.potZone(), t.potHold(), t.potTime(), t.panSpeed(), t.panZone(), t.panHold(),
                        t.panTime(), t.cutCount(), t.cutTol() + d * 10, t.cutMiss(), t.cutTime(), t.startSec()));
        y += 30;
        tuneStepper(g, "Coups ratés avant l'échec", String.valueOf(tune.cutMiss()), ex + 8, y, hw, mx, my,
                (t, d) -> new FoodSettings.QteTuning(t.potSpeed(), t.potZone(), t.potHold(), t.potTime(), t.panSpeed(), t.panZone(), t.panHold(),
                        t.panTime(), t.cutCount(), t.cutTol(), t.cutMiss() + Integer.signum(d), t.cutTime(), t.startSec()));
        tuneStepper(g, "Temps limite", tune.cutTime() + " s", ex + 16 + hw, y, hw, mx, my,
                (t, d) -> new FoodSettings.QteTuning(t.potSpeed(), t.potZone(), t.potHold(), t.potTime(), t.panSpeed(), t.panZone(), t.panHold(),
                        t.panTime(), t.cutCount(), t.cutTol(), t.cutMiss(), t.cutTime() + d, t.startSec()));
        y += 36;
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, "100 % et « Normal » = réglages d'origine. Pense à « Actualiser ».", ew)),
                ex, y, 0xFF9DA1A8, false);
        return y + 18;
    }

    /** En-tête d'une carte de mini-jeu ; renvoie le y où mettre les réglages. */
    private int gameCard(GuiGraphics g, String icon, String title, String sub, int ex, int y, int ew) {
        Ui.smoothRound(g, ex, y, ew, 96, 8, 0x14FFFFFF);
        Ui.smoothRound(g, ex + 8, y + 8, 18, 18, 6, Ui.alpha(ORANGE, 0.2F));
        g.renderItem(itemStack(icon), ex + 9, y + 9);
        g.drawString(font, Ui.modernBold(title), ex + 32, y + 8, Ui.TEXT, false);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, sub, ew - 40)), ex + 32, y + 19, 0xFF8A8E95, false);
        return y + 34;
    }

    // ---- Recettes du carnet ----

    /** Une recette en cours de modification. */
    private static final class Rec {
        final String id;
        String name, result, method, tool, learn, rarity;
        int count, seconds;
        final String[] ing = {"", "", "", "", "", ""};
        final int[] qty = {1, 1, 1, 1, 1, 1};
        /** Astuces : {ingrédient en plus, bonus, moment (voir Recipes.Tip)}. */
        final List<String[]> tips = new ArrayList<>();

        Rec(Recipes.Recipe r) {
            id = r.id();
            name = r.name();
            result = r.result();
            method = r.method();
            tool = r.tool();
            learn = r.learn();
            rarity = r.rarity();
            count = r.count();
            seconds = r.seconds();
            for (int i = 0; i < r.ingredients().size() && i < 6; i++) {
                ing[i] = r.ingredients().get(i).item();
                qty[i] = r.ingredients().get(i).count();
            }
            for (Recipes.Tip t : r.tips()) tips.add(new String[] {t.item(), t.bonus(), String.valueOf(t.when())});
        }

        Recipes.Recipe toRecipe() {
            List<Recipes.Ing> list = new ArrayList<>();
            for (int i = 0; i < 6; i++) if (!ing[i].isEmpty()) list.add(new Recipes.Ing(ing[i], qty[i]));
            List<Recipes.Tip> t = new ArrayList<>();
            for (String[] x : tips) if (!x[0].isEmpty()) t.add(new Recipes.Tip(x[0], x[1], Integer.parseInt(x[2])));
            return new Recipes.Recipe(id, name.strip(), result, count, method, seconds, tool, List.copyOf(list), learn, rarity, List.copyOf(t));
        }
    }

    private static final String[][] LEARN = {
            {"base", "De base", "Déjà écrite dans chaque carnet de recettes, dès le début."},
            {"page", "Page à trouver", "Tirée au hasard sur une page de recette (trouvée dans le loot), selon sa rareté."},
            {"cache", "Cachée", "Jamais tirée sur une page : personne ne l'a dans son carnet. On peut quand même cuisiner le plat."}};

    private void reloadRecipes() {
        recipes.clear();
        for (Recipes.Recipe r : Recipes.all()) recipes.add(new Rec(r));
        rars.clear();
        for (Recipes.Rarity r : Recipes.rarities()) rars.add(new Rar(r.id(), r.name(), r.rate()));
        rarEdit = -1;
        rarName.focused = false;
        recipesTouched = false;
        if (recSel >= recipes.size()) recSel = -1;
        if (recSel >= 0) recName.setValue(recipes.get(recSel).name);
    }

    private void touchRecipes() {
        recipesTouched = true;
        dirty = true;
    }

    private void openRecipe(int i) {
        recSel = i;
        rarView = false;
        scroll = 0;
        recName.setValue(i >= 0 ? recipes.get(i).name : "");
        recName.focused = false;
    }

    private String newId() {
        String id;
        boolean used;
        do {
            id = "r" + Long.toString(System.currentTimeMillis() % 2_000_000_000L, 36) + Integer.toString((int) (Math.random() * 1296), 36);
            used = false;
            for (Rec r : recipes) used |= r.id.equals(id);
        } while (used);
        return id;
    }

    private static String itemName(String fullId) {
        ItemStack s = itemStack(fullId);
        return s.isEmpty() ? "" : s.getHoverName().getString();
    }

    private static String recTitle(Rec r) {
        if (!r.name.isBlank()) return r.name;
        String n = itemName(r.result);
        return n.isEmpty() ? "Nouvelle recette" : n;
    }

    private static int learnColor(String learn) {
        return switch (learn) {
            case "base" -> 0x8BE0A8;
            case "page" -> 0xFFD27A;
            default -> 0xC8CBD0;
        };
    }

    private static String[] learnOf(String learn) {
        for (String[] l : LEARN) if (l[0].equals(learn)) return l;
        return LEARN[1];
    }

    /** Une rareté en cours de modification. */
    private static final class Rar {
        final String id;
        String name;
        int rate;

        Rar(String id, String name, int rate) {
            this.id = id;
            this.name = name;
            this.rate = rate;
        }
    }

    private static final int[] RAR_COLORS = {0xC8CBD0, 0x8BE0A8, 0x5AC8FA, 0xBF8BFF, 0xFFD27A, 0xFF8A80, 0xFFB340, 0x7FE3E0};

    private Rar rarOf(String id) {
        for (Rar r : rars) if (r.id.equals(id)) return r;
        return rars.get(0);
    }

    private int rarColor(Rar r) {
        return RAR_COLORS[Math.max(0, rars.indexOf(r)) % RAR_COLORS.length];
    }

    /** Recettes « à trouver » de cette rareté. */
    private int pageCount(Rar ra) {
        int n = 0;
        for (Rec x : recipes) if (x.learn.equals("page") && rarOf(x.rarity) == ra) n++;
        return n;
    }

    /** Part des pages (en %) qui tirent cette rareté : son taux parmi les raretés qui ont au moins une recette. */
    private float rarShare(Rar ra) {
        if (pageCount(ra) == 0) return 0;
        int total = 0;
        for (Rar x : rars) if (pageCount(x) > 0) total += x.rate;
        return total == 0 ? 0 : ra.rate * 100F / total;
    }

    /** Chance (en %) qu'une page tire cette recette. */
    private String pagePct(Rec r) {
        Rar ra = rarOf(r.rarity);
        int n = pageCount(ra);
        return pct(n == 0 ? 0 : rarShare(ra) / n);
    }

    private static String pct(float v) {
        if (v <= 0) return "0";
        if (v >= 10 || Math.abs(v - Math.round(v)) < 0.05F) return String.valueOf(Math.round(v));
        return String.format(Locale.FRANCE, "%.1f", v);
    }

    private void openRarities() {
        rarView = true;
        scroll = 0;
        rarEdit = -1;
        recName.focused = false;
        rarName.focused = false;
    }

    /** Raretés des pages : nom, taux, part des pages ; on en ajoute ou en supprime. */
    private int renderRarities(GuiGraphics g, int y, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        Component back = Ui.modernBold(recSel >= 0 ? "‹ Retour à la recette" : "‹ Toutes les recettes");
        int bw = font.width(back) + 16;
        pill(g, back, ex, y, bw, 16, SystemsScreen.in(mx, my, ex, y, bw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
        hits.add(new Hit(ex, y, bw, 16, () -> {
            rarView = false;
            rarEdit = -1;
            rarName.focused = false;
            scroll = 0;
        }));
        y += 24;
        g.drawString(font, Ui.modernBold("Raretés des pages de recette"), ex, y, Ui.TEXT, false);
        y += 12;
        y = note(g, "Quand une page arrive dans l'inventaire, on tire une rareté selon son taux, puis une recette « à trouver » de cette rareté.",
                ex, y, ew) + 6;
        int total = 0;
        for (int i = 0; i < rars.size(); i++) {
            Rar ra = rars.get(i);
            int k = i, col = rarColor(ra);
            total += ra.rate;
            Ui.smoothRound(g, ex, y, ew, 26, 6, 0x12FFFFFF);
            Ui.smoothRound(g, ex + 7, y + 9, 8, 8, 4, 0xFF000000 | col);
            // Nom (clic pour l'écrire)
            int nw = Math.min(130, ew - 200), nx = ex + 20;
            boolean editing = rarEdit == i && rarName.focused;
            boolean nh = SystemsScreen.in(mx, my, nx, y + 5, nw, 16);
            Ui.smoothRound(g, nx, y + 5, nw, 16, 5, editing ? 0x2EFFFFFF : nh ? 0x1CFFFFFF : 0x0AFFFFFF);
            if (editing) rarName.render(g, font, nx + 6, ty(y + 5, 16), nw - 12, Ui.TEXT, false);
            else g.drawString(font, Ui.modern(SystemsScreen.fit(font, ra.name, nw - 12)), nx + 6, ty(y + 5, 16), 0xFF000000 | col, false);
            hits.add(new Hit(nx, y + 5, nw, 16, () -> {
                rarEdit = k;
                rarName.setValue(ra.name);
                rarName.focused = true;
                recName.focused = false;
            }));
            // Taux (Maj = par 10)
            int sx = nx + nw + 8, sw = 70;
            inline(g, "Taux " + ra.rate, sx, y + 5, sw, mx, my, d -> {
                ra.rate = clamp(ra.rate + d, 1, 100);
                recipesTouched = true;
            });
            int n = pageCount(ra);
            String info = n == 0 ? "aucune recette : jamais tirée" : pct(rarShare(ra)) + " % des pages · " + n + (n > 1 ? " recettes" : " recette");
            int ix = sx + sw + 8;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, info, ex + ew - ix - 18)), ix, ty(y + 5, 16), n == 0 ? 0xFF8A8E95 : 0xFFFFD27A, false);
            if (rars.size() > 1) {
                boolean xh = SystemsScreen.in(mx, my, ex + ew - 14, y, 14, 26);
                g.drawString(font, Ui.modernBold("×"), ex + ew - 10, ty(y + 1, 24), xh ? 0xFFFF8A80 : 0xFF8E9298, false);
                hits.add(new Hit(ex + ew - 14, y, 14, 26, () -> {
                    rars.remove(k);
                    // Les recettes de cette rareté passent à la première.
                    for (Rec x : recipes) if (x.rarity.equals(ra.id)) x.rarity = rars.get(0).id;
                    rarEdit = -1;
                    rarName.focused = false;
                    touchRecipes();
                }));
            }
            y += 28;
        }
        if (rars.size() < Recipes.MAX_RARITIES) {
            y = button(g, "+ Ajouter une rareté", ex, y + 2, ew, mx, my, () -> {
                Rar ra = new Rar(newRarId(), "Nouvelle rareté", 10);
                rars.add(ra);
                rarEdit = rars.size() - 1;
                rarName.setValue("");
                rarName.focused = true;
                touchRecipes();
            }) + 6;
        }
        y = note(g, "Total des taux : " + total + ". Pas besoin de faire 100 : chaque taux compte par rapport aux autres "
                + "(une rareté sans recette n'est jamais tirée). Clique sur un nom pour l'écrire.", ex, y + 2, ew);
        return y + 4;
    }

    private String newRarId() {
        String id;
        boolean used;
        do {
            id = "k" + Integer.toString((int) (Math.random() * 1_679_616), 36);
            used = false;
            for (Rar r : rars) used |= r.id.equals(id);
        } while (used);
        return id;
    }

    private int renderRecettes(GuiGraphics g, int y, int mx, int my) {
        if (recSel >= recipes.size()) recSel = -1;
        if (rarView) return renderRarities(g, y, mx, my);
        if (recSel >= 0) return renderRecipe(g, recipes.get(recSel), y, mx, my);
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        g.drawString(font, Ui.modernBold("Recettes du carnet"), ex, y, Ui.TEXT, false);
        int base = 0, page = 0, hidden = 0;
        for (Rec r : recipes) {
            switch (r.learn) {
                case "base" -> base++;
                case "page" -> page++;
                default -> hidden++;
            }
        }
        String sub = "Carnet : " + base + " de base · " + page + " à trouver" + (hidden > 0 ? " · " + hidden + (hidden > 1 ? " cachées" : " cachée") : "");
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, sub, ew)), ex, y + 11, 0xFF8E9298, false);
        y += 25;
        // Raretés des pages : résumé + bouton pour les modifier
        {
            boolean hv = SystemsScreen.in(mx, my, ex, y, ew, 24);
            Ui.smoothRound(g, ex, y, ew, 24, 6, hv ? 0x22FFFFFF : 0x12FFFFFF);
            g.drawString(font, Ui.modernBold("Raretés"), ex + 8, ty(y, 24), Ui.TEXT, false);
            Component mod = Ui.modernBold("Modifier ›");
            int mw = font.width(mod);
            int tx = ex + 14 + font.width(Ui.modernBold("Raretés")), tmax = ex + ew - mw - 14;
            for (Rar ra : rars) {
                String t = ra.name + " " + ra.rate;
                int w = font.width(Ui.modern(t));
                if (tx + 12 + w > tmax) {
                    g.drawString(font, Ui.modern("…"), tx, ty(y, 24), 0xFF8E9298, false);
                    break;
                }
                Ui.smoothRound(g, tx, y + 9, 6, 6, 3, 0xFF000000 | rarColor(ra));
                g.drawString(font, Ui.modern(t), tx + 9, ty(y, 24), 0xFFC8CBD0, false);
                tx += 9 + w + 8;
            }
            g.drawString(font, mod, ex + ew - mw - 8, ty(y, 24), 0xFFFFD27A, false);
            hits.add(new Hit(ex, y, ew, 24, this::openRarities));
            y += 28;
        }
        // Recette obligatoire pour cuisiner
        {
            Ui.smoothRound(g, ex, y, ew, 34, 8, 0x14FFFFFF);
            Ui.smoothRound(g, ex + 8, y + 8, 18, 18, 6, Ui.alpha(ORANGE, 0.2F));
            g.renderItem(itemStack("pandoramc:livre_de_recettes"), ex + 9, y + 9);
            g.drawString(font, Ui.modernBold("Recette obligatoire"), ex + 32, y + 8, Ui.TEXT, false);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, needRecipe
                    ? "Sans la recette dans son carnet, on n'a pas les compétences pour la cuisiner"
                    : "Désactivé : tout le monde peut cuisiner toutes les recettes", ew - 72)), ex + 32, y + 19, 0xFF8A8E95, false);
            toggle(g, ex + ew - 30, y + 11, needRecipe, () -> needRecipe = !needRecipe);
            y += 38;
        }
        if (page == 0) {
            Ui.smoothRound(g, ex, y, ew, 20, 6, Ui.alpha(ORANGE, 0.16F));
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, "Aucune recette « à trouver » : les pages de recette restent vierges.", ew - 16)),
                    ex + 8, ty(y, 20), 0xFFFFD27A, false);
            y += 24;
        }
        if (recipes.isEmpty()) {
            g.drawString(font, Ui.modern("Aucune recette pour l'instant."), ex, y + 2, 0xFF8E9298, false);
            y += 14;
        }
        for (int i = 0; i < recipes.size(); i++) {
            Rec r = recipes.get(i);
            int row = i;
            boolean hv = SystemsScreen.in(mx, my, ex, y, ew, 24);
            Ui.smoothRound(g, ex, y, ew, 24, 6, hv ? 0x22FFFFFF : 0x12FFFFFF);
            ItemStack st = itemStack(r.result);
            if (st.isEmpty()) g.drawString(font, Ui.modernBold("?"), ex + 10, ty(y, 24), 0xFFFFD27A, false);
            else g.renderItem(st, ex + 4, y + 4);
            int n = 0;
            for (String s : r.ing) if (!s.isEmpty()) n++;
            String how = Recipes.methodName(r.method) + (r.method.equals("main") || r.method.equals("planche") ? "" : " · " + r.seconds + " s") + " · " + n + (n > 1 ? " ingrédients" : " ingrédient");
            if (r.learn.equals("page")) how = rarOf(r.rarity).name + " · " + how;
            Component badge = Ui.modernBold(learnOf(r.learn)[1] + (r.learn.equals("page") ? " · " + pagePct(r) + " %" : ""));
            int bw = font.width(badge) + 10, nw = ew - 26 - bw - 12;
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, recTitle(r), nw)), ex + 24, y + 4, r.result.isEmpty() ? 0xFFFFD27A : Ui.TEXT, false);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, how, nw)), ex + 24, y + 13, 0xFF8E9298, false);
            int bx = ex + ew - bw - 6;
            Ui.smoothRound(g, bx, y + 6, bw, 12, 6, Ui.alpha(learnColor(r.learn), 0.18F));
            g.drawString(font, badge, bx + 5, y + 8, 0xFF000000 | learnColor(r.learn), false);
            hits.add(new Hit(ex, y, ew, 24, () -> openRecipe(row)));
            y += 26;
        }
        if (recipes.size() < Recipes.MAX_RECIPES) {
            y = button(g, "+ Nouvelle recette", ex, y + 2, ew, mx, my, () -> {
                recipes.add(new Rec(new Recipes.Recipe(newId(), "", "", 1, "marmite", 30, "", List.of(), "page", rars.get(0).id, List.of())));
                touchRecipes();
                openRecipe(recipes.size() - 1);
                Rec r = recipes.get(recSel);
                openItemChoice("Plat (le résultat)", "plats", r.result, id -> r.result = id);
            }) + 8;
        }
        y = note(g, "Les pages de recette se trouvent dans le loot. Quand une page arrive dans l'inventaire d'un joueur, "
                + "une recette « à trouver » y est tirée au hasard selon sa rareté. Il la lâche ensuite sur son carnet.", ex, y, ew);
        return y + 4;
    }

    /** Fiche d'une recette : plat, méthode, 6 ingrédients dans l'ordre, ustensile, comment on l'apprend, rareté, astuces. */
    private int renderRecipe(GuiGraphics g, Rec r, int y, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        Component back = Ui.modernBold("‹ Toutes les recettes");
        int bw = font.width(back) + 16;
        pill(g, back, ex, y, bw, 16, SystemsScreen.in(mx, my, ex, y, bw, 16) ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
        hits.add(new Hit(ex, y, bw, 16, () -> openRecipe(-1)));
        Component del = Ui.modernBold("Supprimer");
        int dw = font.width(del) + 16, dx = ex + ew - dw;
        pill(g, del, dx, y, dw, 16, SystemsScreen.in(mx, my, dx, y, dw, 16) ? 0x50FF453A : 0x28FF453A, 0xFFFF8A80);
        hits.add(new Hit(dx, y, dw, 16, () -> {
            recipes.remove(r);
            touchRecipes();
            openRecipe(-1);
        }));
        y += 24;

        // Plat : résultat, nom, quantité
        label(g, "Plat", ex, y);
        y += 10;
        slot(g, r.result, ex, y, 22, mx, my, () -> openItemChoice("Plat (le résultat)", "plats", r.result, id -> r.result = id));
        int qw = 64, fx = ex + 28, fw = ew - 28 - qw - 6;
        Ui.smoothRound(g, fx, y + 3, fw, 16, 5, recName.focused ? 0x2EFFFFFF : 0x16FFFFFF);
        recName.render(g, font, fx + 6, ty(y + 3, 16), fw - 12, Ui.TEXT, false);
        hits.add(new Hit(fx, y + 3, fw, 16, () -> recName.focused = true));
        inline(g, ("marmite".equals(r.method) ? "Bols ×" : "Donne ×") + r.count, ex + ew - qw, y + 3, qw, mx, my, d -> {
            r.count = clamp(r.count + d, 1, 64);
            recipesTouched = true;
        });
        y += 30;

        // Méthode + temps
        label(g, "Méthode", ex, y);
        y += 10;
        int pw4 = (ew - 3 * (Recipes.METHODS.size() - 1)) / Recipes.METHODS.size();
        for (int i = 0; i < Recipes.METHODS.size(); i++) {
            String m = Recipes.METHODS.get(i);
            choice(g, Recipes.methodName(m), ex + i * (pw4 + 3), y, pw4, r.method.equals(m), ORANGE, mx, my, () -> {
                r.method = m;
                if (m.equals("planche") && r.tool.isEmpty()) r.tool = Recipes.KNIFE;   // couteau d'office
                touchRecipes();
            });
        }
        y += 22;
        if (!r.method.equals("main") && !r.method.equals("planche")) {
            stepper(g, "Temps de cuisson (Maj = par 50 s)", r.seconds + " s", ex, y, 110, mx, my, d -> {
                r.seconds = clamp(r.seconds + d * 5, 5, 3600);
                recipesTouched = true;
            });
            y += 32;
        }

        // 6 ingrédients, dans l'ordre
        label(g, "Ingrédients, dans l'ordre où on les met", ex, y);
        y += 11;
        int cw = (ew - 5 * 4) / 6;
        for (int i = 0; i < 6; i++) {
            int k = i, cx = ex + i * (cw + 4);
            Ui.smoothRound(g, cx, y, cw, 46, 6, 0x10FFFFFF);
            g.drawString(font, Ui.modern(String.valueOf(i + 1)), cx + 4, y + 3, 0xFF6E727A, false);
            slot(g, r.ing[i], cx + (cw - 22) / 2, y + 3, 22, mx, my, () -> openItemChoice("Ingrédient n° " + (k + 1), "ingredients", r.ing[k], id -> r.ing[k] = id));
            if (!r.ing[i].isEmpty()) {
                boolean xh = SystemsScreen.in(mx, my, cx + cw - 10, y + 1, 10, 10);
                g.drawString(font, Ui.modernBold("×"), cx + cw - 8, y + 2, xh ? 0xFFFF8A80 : 0xFF8E9298, false);
                hits.add(new Hit(cx + cw - 10, y + 1, 10, 10, () -> {
                    r.ing[k] = "";
                    r.qty[k] = 1;
                    touchRecipes();
                }));
                inline(g, "×" + r.qty[i], cx + 1, y + 28, cw - 2, mx, my, d -> {
                    r.qty[k] = clamp(r.qty[k] + d, 1, 64);
                    recipesTouched = true;
                });
            }
        }
        y += 52;

        // Ustensile
        if (r.method.equals("planche") && r.tool.isEmpty()) r.tool = Recipes.KNIFE;
        label(g, r.method.equals("planche") ? "Ustensile (pas consommé, obligatoire sur la planche)" : "Ustensile (pas consommé, facultatif)", ex, y);
        y += 10;
        slot(g, r.tool, ex, y, 20, mx, my, () -> openItemChoice("Ustensile", null, r.tool, id -> r.tool = id));
        String tn = r.tool.isEmpty() ? "Aucun" : itemName(r.tool);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, tn, ew - 60)), ex + 26, ty(y, 20), r.tool.isEmpty() ? 0xFF8E9298 : Ui.TEXT, false);
        if (!r.tool.isEmpty() && !r.method.equals("planche")) {
            int tx = ex + 30 + font.width(Ui.modern(SystemsScreen.fit(font, tn, ew - 60)));
            boolean xh = SystemsScreen.in(mx, my, tx, y + 4, 12, 12);
            g.drawString(font, Ui.modernBold("×"), tx + 3, ty(y, 20), xh ? 0xFFFF8A80 : 0xFF8E9298, false);
            hits.add(new Hit(tx, y + 4, 12, 12, () -> {
                r.tool = "";
                touchRecipes();
            }));
        }
        y += 28;

        // Comment on l'apprend + rareté
        label(g, "Dans le carnet", ex, y);
        y += 10;
        int pw3 = (ew - 6) / 3;
        for (int i = 0; i < 3; i++) {
            String[] l = LEARN[i];
            choice(g, l[1], ex + i * (pw3 + 3), y, pw3, r.learn.equals(l[0]), learnColor(l[0]), mx, my, () -> {
                r.learn = l[0];
                touchRecipes();
            });
        }
        y += 20;
        y = note(g, learnOf(r.learn)[2], ex, y, ew) + 6;
        if (r.learn.equals("page")) {
            label(g, "Rareté sur les pages", ex, y);
            Component mod = Ui.modernBold("Gérer les raretés ›");
            int mw = font.width(mod) + 12, mxx = ex + ew - mw;
            boolean mh = SystemsScreen.in(mx, my, mxx, y - 3, mw, 13);
            Ui.smoothRound(g, mxx, y - 3, mw, 13, 5, mh ? 0x30FFFFFF : 0x16FFFFFF);
            g.drawString(font, mod, mxx + 6, y - 1, 0xFFFFD27A, false);
            hits.add(new Hit(mxx, y - 3, mw, 13, this::openRarities));
            y += 12;
            int per = Math.min(4, rars.size()), cw2 = (ew - (per - 1) * 3) / per;
            Rar cur = rarOf(r.rarity);
            for (int i = 0; i < rars.size(); i++) {
                Rar ra = rars.get(i);
                int cx = ex + (i % per) * (cw2 + 3), cy = y + (i / per) * 19;
                choice(g, ra.name + " · " + ra.rate, cx, cy, cw2, ra == cur, rarColor(ra), mx, my, () -> {
                    r.rarity = ra.id;
                    touchRecipes();
                });
            }
            y += ((rars.size() + per - 1) / per) * 19 + 2;
            g.drawString(font, Ui.modern("Sort sur " + pagePct(r) + " % des pages de recette"), ex, y, 0xFFFFD27A, false);
            y += 16;
        }

        // Astuces du carnet : l'ingrédient en plus, quand le mettre et son bonus (menus déroulants).
        label(g, "Astuces du carnet (3 au plus)", ex, y);
        y += 11;
        List<String> ings = new ArrayList<>();
        for (String id : r.ing) if (!id.isEmpty()) ings.add(id);
        List<Integer> whens = new ArrayList<>();
        List<String> whenNames = new ArrayList<>();
        whens.add(Recipes.Tip.ANY);
        whenNames.add("N'importe quand");
        if (!ings.isEmpty()) {
            whens.add(0);
            whenNames.add("En premier");
            for (int k = 1; k < ings.size(); k++) {
                whens.add(k);
                whenNames.add("Après " + k + ". " + itemName(ings.get(k - 1)));
            }
            whens.add(Recipes.Tip.END);
            whenNames.add("À la fin");
        }
        List<String> bonusNames = new ArrayList<>();
        for (String b : Recipes.BONUSES) bonusNames.add(Recipes.bonusName(b));
        for (int i = 0; i < r.tips.size(); i++) {
            String[] t = r.tips.get(i);
            int k = i;
            Ui.smoothRound(g, ex, y, ew, 46, 6, 0x12FFFFFF);
            g.drawString(font, Ui.modernBold("✦"), ex + 6, ty(y, 24), 0xFFFFD27A, false);
            slot(g, t[0], ex + 16, y + 2, 20, mx, my, () -> openItemChoice("Astuce : l'ingrédient en plus", "ingredients", t[0], id -> t[0] = id));
            String nm = t[0].isEmpty() ? "Choisis l'ingrédient en plus" : "1 " + itemName(t[0]).toLowerCase(Locale.ROOT) + " en plus";
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, nm, ew - 60)), ex + 42, ty(y, 24), t[0].isEmpty() ? 0xFFFFD27A : Ui.TEXT, false);
            boolean xh = SystemsScreen.in(mx, my, ex + ew - 14, y, 14, 24);
            g.drawString(font, Ui.modernBold("×"), ex + ew - 10, ty(y, 24), xh ? 0xFFFF8A80 : 0xFF8E9298, false);
            hits.add(new Hit(ex + ew - 14, y, 14, 24, () -> {
                r.tips.remove(k);
                touchRecipes();
            }));
            // Deuxième ligne : « Quand » puis « Bonus », chacun en menu déroulant.
            int ly = y + 26, half = (ew - 16 - 6) / 2;
            int w = new Recipes.Tip("", "", Integer.parseInt(t[2])).when(ings.size());
            int wi = Math.max(0, whens.indexOf(w));
            dropdown(g, "Quand", whenNames, wi, ex + 8, ly, half, mx, my, idx -> {
                t[2] = String.valueOf(whens.get(idx));
                touchRecipes();
            });
            dropdown(g, "Bonus", bonusNames, Math.max(0, Recipes.BONUSES.indexOf(t[1])), ex + 8 + half + 6, ly, half, mx, my, idx -> {
                t[1] = Recipes.BONUSES.get(idx);
                touchRecipes();
            });
            y += 48;
        }
        if (r.tips.size() < Recipes.MAX_TIPS) {
            y = button(g, "+ Ajouter une astuce", ex, y + 2, ew, mx, my, () -> {
                String[] t = {"", "nut2", String.valueOf(Recipes.Tip.ANY)};
                r.tips.add(t);
                touchRecipes();
                openItemChoice("Astuce : l'ingrédient en plus", "ingredients", "", id -> t[0] = id);
            }) + 6;
        }
        y = note(g, "« Quand » dit à quel moment mettre l'ingrédient en plus (par exemple juste après le 2e ingrédient). "
                + "Les astuces s'affichent dans le carnet de ceux qui ont la recette ; leur effet viendra avec la cuisson à la marmite.", ex, y + 4, ew);
        return y + 4;
    }

    // ---- menu déroulant ----

    /** Menu déroulant ouvert (null = aucun) : sous le bouton (x, y, w), ses choix, celui qui est pris et l'action. */
    private record Drop(int x, int y, int w, List<String> labels, int selected, IntConsumer pick) {}
    private Drop drop;
    /** Cadre du menu ouvert au dernier dessin (un clic en dehors le ferme). */
    private int dropX, dropY, dropW, dropH;

    /** Bouton « Titre : choix ▾ » qui ouvre un menu déroulant. */
    private void dropdown(GuiGraphics g, String title, List<String> labels, int selected, int x, int y, int w, int mx, int my, IntConsumer pick) {
        boolean open = drop != null && drop.x() == x && drop.y() == y + 17;
        boolean hv = SystemsScreen.in(mx, my, x, y, w, 16);
        Ui.smoothRound(g, x, y, w, 16, 5, open ? 0x38FFFFFF : hv ? 0x30FFFFFF : 0x1CFFFFFF);
        Component head = Ui.modern(title + " : ");
        g.drawString(font, head, x + 6, ty(y, 16), 0xFF8E9298, false);
        int tx = x + 6 + font.width(head);
        g.drawString(font, Ui.modern(SystemsScreen.fit(font, labels.get(selected), x + w - 14 - tx)), tx, ty(y, 16), 0xFFFFD08A, false);
        g.drawString(font, Ui.modern("▾"), x + w - 10, ty(y, 16), 0xFF8E9298, false);
        hits.add(new Hit(x, y, w, 16, () -> drop = new Drop(x, y + 17, w, labels, selected, pick)));
    }

    private void renderDrop(GuiGraphics g, int mx, int my) {
        Drop d = drop;
        int n = d.labels().size(), rowH = 14, h = n * rowH + 4, x = d.x(), y = d.y();
        int w = d.w();
        for (String l : d.labels()) w = Math.max(w, font.width(Ui.modern(l)) + 14);
        w = Math.min(w, width - 8);
        x = Math.min(x, width - 4 - w);
        if (y + h > height - 4) y = d.y() - 17 - 2 - h; // pas la place en dessous : au-dessus du bouton
        dropX = x;
        dropY = y;
        dropW = w;
        dropH = h;
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        Ui.smoothRound(g, x - 1, y - 1, w + 2, h + 2, 7, 0x40FFFFFF);
        Ui.smoothRound(g, x, y, w, h, 6, 0xFC2A2D33);
        for (int i = 0; i < n; i++) {
            int ry = y + 2 + i * rowH, k = i;
            boolean sel = i == d.selected(), hv = SystemsScreen.in(mx, my, x + 2, ry, w - 4, rowH);
            if (sel || hv) Ui.smoothRound(g, x + 2, ry, w - 4, rowH, 4, sel ? Ui.alpha(ORANGE, 0.24F) : 0x1CFFFFFF);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, d.labels().get(i), w - 12)), x + 6, ty(ry, rowH), sel ? 0xFFFFD08A : Ui.TEXT, false);
            hits.add(new Hit(x + 2, ry, w - 4, rowH, () -> {
                drop = null;
                d.pick().accept(k);
            }));
        }
        g.pose().popPose();
    }

    /** Case d'item cliquable (« + » si vide). */
    private void slot(GuiGraphics g, String id, int x, int y, int s, int mx, int my, Runnable action) {
        boolean hv = SystemsScreen.in(mx, my, x, y, s, s);
        Ui.smoothRound(g, x, y, s, s, 5, hv ? 0x30FFFFFF : 0x16FFFFFF);
        ItemStack st = itemStack(id);
        if (st.isEmpty()) {
            Component c = Ui.modernBold("+");
            g.drawString(font, c, x + (s - font.width(c)) / 2, ty(y, s), 0xFF8E9298, false);
        } else {
            g.renderItem(st, x + (s - 16) / 2, y + (s - 16) / 2);
        }
        hits.add(new Hit(x, y, s, s, action));
    }

    /** Bouton d'un choix (allumé dans sa couleur s'il est choisi). */
    private void choice(GuiGraphics g, String text, int x, int y, int w, boolean on, int rgb, int mx, int my, Runnable action) {
        boolean hv = SystemsScreen.in(mx, my, x, y, w, 16);
        Ui.smoothRound(g, x, y, w, 16, 5, on ? Ui.alpha(rgb, 0.26F) : hv ? 0x24FFFFFF : 0x12FFFFFF);
        Component c = Ui.modern(SystemsScreen.fit(font, text, w - 8));
        g.drawString(font, c, x + (w - font.width(c)) / 2, ty(y, 16), on ? 0xFF000000 | rgb : 0xFFC8CBD0, false);
        hits.add(new Hit(x, y, w, 16, action));
    }

    /** Petit texte gris sur plusieurs lignes ; renvoie le bas. */
    private int note(GuiGraphics g, String text, int x, int y, int w) {
        for (FormattedCharSequence l : font.split(Ui.modern(text), w)) {
            g.drawString(font, l, x, y, 0xFF8A8E95, false);
            y += 10;
        }
        return y;
    }

    // ---- Blocs de cuisson ----

    private int renderBlocs(GuiGraphics g, int y, int mx, int my) {
        int ex = x0() + LEFT + 8, ew = W() - LEFT - 16;
        g.drawString(font, Ui.modernBold("Méthodes de cuisson"), ex, y, Ui.TEXT, false);
        y += 13;
        int cw = (ew - 8) / 3;
        String[][] methods = {
                {"Grill", "Viande et poisson posés sur la grille", "pandoramc:ck_grill", "1"},
                {"Casserole", "Pâtes, riz, soupes : tout ce qui bout", "pandoramc:cm_electric_stove|pandoramc:feu_de_camp_gamelle", "0"},
                {"Marmite", "Ragoûts et plats qui mijotent", "pandoramc:cm_electric_pot|pandoramc:cm_rice_pot", "0"}};
        for (int i = 0; i < 3; i++) {
            String[] m = methods[i];
            boolean live = m[3].equals("1");
            int cx = ex + i * (cw + 4);
            Ui.smoothRound(g, cx, y, cw, 96, 8, live ? 0x1A34C759 : 0x12FFFFFF);
            g.drawString(font, Ui.modernBig(m[0]), cx + 8, y + 7, Ui.TEXT, false);
            badge(g, live ? "En jeu" : "Bientôt", cx + 8, y + 21, live);
            g.drawString(font, Ui.modern(SystemsScreen.fit(font, m[1], cw - 14)), cx + 8, y + 37, 0xFF9DA1A8, false);
            int by = y + 50;
            for (String id : m[2].split("\\|")) {
                ResourceLocation rl = ResourceLocation.parse(id);
                if (!BuiltInRegistries.BLOCK.containsKey(rl)) continue;
                Block block = BuiltInRegistries.BLOCK.get(rl);
                g.renderItem(new ItemStack(block.asItem()), cx + 6, by);
                g.drawString(font, Ui.modern(SystemsScreen.fit(font, new ItemStack(block).getHoverName().getString(), cw - 30)), cx + 25, by + 4, Ui.TEXT, false);
                by += 20;
            }
        }
        return y + 102;
    }

    // ---- petits éléments ----

    private interface Step {
        void apply(int delta);
    }

    private void label(GuiGraphics g, String text, int x, int y) {
        g.drawString(font, Ui.modern(text), x, y, 0xFFB4B8BE, false);
    }

    private void stepper(GuiGraphics g, String label, String value, int x, int y, int w, int mx, int my, Step step) {
        label(g, label, x, y);
        inline(g, value, x, y + 10, w, mx, my, step);
    }

    /** « − valeur + » ; Maj = par 10. */
    private void inline(GuiGraphics g, String value, int x, int y, int w, int mx, int my, Step step) {
        inline(g, value, x, y, w, mx, my, true, step);
    }

    /** {@code save} : le changement attend « Actualiser » (faux = envoyé tout de suite). */
    private void inline(GuiGraphics g, String value, int x, int y, int w, int mx, int my, boolean save, Step step) {
        int h = 16;
        Ui.smoothRound(g, x, y, w, h, 5, 0x16FFFFFF);
        boolean lh = SystemsScreen.in(mx, my, x, y, 16, h), rh = SystemsScreen.in(mx, my, x + w - 16, y, 16, h);
        Ui.smoothRound(g, x + 2, y + 2, 12, 12, 6, lh ? 0x40FFFFFF : 0x20FFFFFF);
        Ui.smoothRound(g, x + w - 14, y + 2, 12, 12, 6, rh ? 0x40FFFFFF : 0x20FFFFFF);
        g.fill(x + 5, y + 7, x + 11, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 11, y + 7, x + w - 5, y + 9, 0xFFE6E8EB);
        g.fill(x + w - 9, y + 5, x + w - 7, y + 11, 0xFFE6E8EB);
        Component v = Ui.modern(SystemsScreen.fit(font, value, w - 34));
        g.drawString(font, v, x + (w - font.width(v)) / 2, ty(y, h), Ui.TEXT, false);
        hits.add(new Hit(x, y, 16, h, () -> {
            step.apply(hasShiftDown() ? -10 : -1);
            if (save) dirty = true;
        }));
        hits.add(new Hit(x + w - 16, y, 16, h, () -> {
            step.apply(hasShiftDown() ? 10 : 1);
            if (save) dirty = true;
        }));
    }

    /** Interrupteur vert / gris, comme sur iPhone. */
    private void toggle(GuiGraphics g, int x, int y, boolean on, Runnable flip) {
        Ui.smoothRound(g, x, y, 22, 12, 6, on ? 0xFF34C759 : 0x40FFFFFF);
        Ui.smoothRound(g, on ? x + 11 : x + 1, y + 1, 10, 10, 5, 0xFFFFFFFF);
        hits.add(new Hit(x - 2, y - 2, 26, 16, () -> {
            flip.run();
            dirty = true;
        }));
    }

    private void badge(GuiGraphics g, String text, int x, int y, boolean live) {
        Component c = Ui.modernBold(text);
        int w = font.width(c) + 10;
        Ui.smoothRound(g, x, y, w, 12, 6, live ? 0x3034C759 : 0x22FFFFFF);
        g.drawString(font, c, x + 5, y + 2, live ? 0xFF8BE0A8 : 0xFFC8CBD0, false);
    }

    private static int ty(int y, int h) {
        return y + (h - 8) / 2 - 1;
    }

    private void pill(GuiGraphics g, Component text, int x, int y, int w, int h, int bg, int color) {
        Ui.smoothRound(g, x, y, w, h, Math.min(6, h / 2), bg);
        g.drawString(font, text, x + (w - font.width(text)) / 2, ty(y, h), color, false);
    }

    private int button(GuiGraphics g, String text, int x, int y, int w, int mx, int my, Runnable action) {
        boolean h = SystemsScreen.in(mx, my, x, y, w, 18);
        pill(g, Ui.modernBold(text), x, y, w, 18, h ? 0x30FFFFFF : 0x1CFFFFFF, Ui.TEXT);
        hits.add(new Hit(x, y, w, 18, action));
        return y + 18;
    }

    private static String fmtDays(double d) {
        double r = Math.round(d * 10) / 10.0;
        String s = r == Math.floor(r) ? String.valueOf((long) r) : String.format(Locale.FRANCE, "%.1f", r);
        return s + " j";
    }

    // ---- choix d'un bloc frigo ----

    private void openItemPicker(int row, int field) {
        openPicker(false);
        pickRow = row;
        pickField = field;
    }

    /**
     * Choix d'un item pour une recette : {@code set} reçoit l'id complet de l'item choisi.
     * {@code tab} = onglet de l'inventaire créatif dont on propose les items (« plats », « ingredients »), null = tous.
     */
    private void openItemChoice(String title, String tab, String current, Consumer<String> set) {
        openPicker(false);
        pickTab = tab;
        pickTitle = title;
        pickCurrent = current;
        pickItem = id -> {
            set.accept(id);
            touchRecipes();
        };
        recName.focused = false;
    }

    /** Onglet créatif dont le choix d'item propose les items (null = tous). */
    private String pickTab;
    /** Ne propose que ce qui se prend (dépendance). */
    private boolean pickTakeable = false;

    private void openPicker(boolean forFreezer) {
        pickTakeable = false;
        pickTab = null;
        pickRow = -1;
        pickItem = null;
        pickFreezer = forFreezer;
        picker = true;
        pickScroll = 0;
        pickSearch.setValue("");
        pickSearch.focused = true;
        search.focused = false;
    }

    private List<ResourceLocation> pickList() {
        String q = pickSearch.value().toLowerCase(Locale.ROOT).strip();
        List<ResourceLocation> mod = new ArrayList<>(), other = new ArrayList<>();
        if (pickItem != null && pickTab != null) {
            // Seulement les items de l'onglet voulu (Ethan : plat = onglet Plats, ingrédients = onglet Ingrédients).
            List<Item> inTab = fr.pandoramc.content.ContentItems.itemsInTab(pickTab);
            for (Item item : inTab) {
                ResourceLocation rl = BuiltInRegistries.ITEM.getKey(item);
                if (!q.isEmpty() && !rl.getPath().contains(q) && !new ItemStack(item).getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)) continue;
                mod.add(rl);
            }
            if (!inTab.isEmpty()) return mod;
        }
        if (pickRow >= 0 || pickItem != null) {
            for (Item item : BuiltInRegistries.ITEM) {
                if (item == Items.AIR || pickTakeable && !takeable(item)) continue;
                ResourceLocation rl = BuiltInRegistries.ITEM.getKey(item);
                if (!q.isEmpty() && !rl.getPath().contains(q) && !new ItemStack(item).getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)) continue;
                (rl.getNamespace().equals("pandoramc") ? mod : other).add(rl);
            }
            mod.addAll(other);
            return mod;
        }
        for (Block block : BuiltInRegistries.BLOCK) {
            if (block.asItem() == Items.AIR) continue;
            ResourceLocation rl = BuiltInRegistries.BLOCK.getKey(block);
            if (!q.isEmpty() && !new ItemStack(block).getHoverName().getString().toLowerCase(Locale.ROOT).contains(q) && !rl.getPath().contains(q)) continue;
            (rl.getNamespace().equals("pandoramc") ? mod : other).add(rl);
        }
        mod.addAll(other);
        return mod;
    }

    private int pw() {
        return Math.min(W() - 40, 300);
    }

    private int ph() {
        return Math.min(H() - 30, 220);
    }

    private void renderPicker(GuiGraphics g, int mx, int my) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(x0(), y0(), x0() + W(), y0() + H(), 0x80000000);
        int w = pw(), h = ph(), x = (width - w) / 2, y = (height - h) / 2;
        Ui.smoothRound(g, x, y, w, h, 8, 0xF61B1D22);
        String title = pickItem != null ? pickTitle : pickRow >= 0 ? (pickField == 0 ? "Item cru" : "Item cuit") : pickFreezer ? "Blocs congélateur" : "Blocs frigo";
        g.drawString(font, Ui.modernBold(SystemsScreen.fit(font, title, w - 170)), x + 8, ty(y + 5, 16), Ui.TEXT, false);
        int sw = 90, sx = x + w - sw - 60;
        Ui.smoothRound(g, sx, y + 5, sw, 16, 5, 0x1FFFFFFF);
        pickSearch.render(g, font, sx + 6, ty(y + 5, 16), sw - 12, Ui.TEXT, false);
        hits.add(new Hit(sx, y + 5, sw, 16, () -> pickSearch.focused = true));
        Component ok = Ui.modernBold("Terminé");
        int ow = font.width(ok) + 18, ox = x + w - ow - 6;
        pill(g, ok, ox, y + 5, ow, 16, 0xFFE6E6E6, 0xFF111111);
        hits.add(new Hit(ox, y + 5, ow, 16, () -> picker = false));
        g.fill(x, y + 25, x + w, y + 26, 0x18FFFFFF);

        List<ResourceLocation> list = pickList();
        List<String> chosen = pickFreezer ? freezers : fridges;
        int cell = 22, cols = (w - 12) / cell, gx = x + 6 + ((w - 12) - cols * cell) / 2, gy = y + 30;
        int viewH = h - 34;
        g.enableScissor(x, gy, x + w, gy + viewH);
        Component hover = null;
        for (int i = 0; i < list.size(); i++) {
            int cx = gx + (i % cols) * cell, cy = gy + (i / cols) * cell - pickScroll;
            if (cy + cell < gy || cy > gy + viewH) continue;
            ResourceLocation rl = list.get(i);
            String key = rl.toString();
            boolean recipe = pickItem != null;
            boolean items = recipe || (pickRow >= 0 && pickRow < cooks.size());
            boolean on = recipe ? key.equals(pickCurrent) : items ? cooks.get(pickRow)[pickField].equals(key) : chosen.contains(key);
            ItemStack shown = items ? new ItemStack(BuiltInRegistries.ITEM.get(rl)) : new ItemStack(BuiltInRegistries.BLOCK.get(rl).asItem());
            boolean hv = SystemsScreen.in(mx, my, cx, cy, cell - 2, cell - 2) && my >= gy && my < gy + viewH;
            Ui.smoothRound(g, cx, cy, cell - 2, cell - 2, 4, on ? 0x40FFFFFF : hv ? 0x22FFFFFF : 0x0EFFFFFF);
            if (on) Ui.smoothRound(g, cx + cell - 8, cy + 1, 5, 5, 2, 0xFF000000 | BLUE);
            g.renderItem(shown, cx + 2, cy + 2);
            if (hv) hover = shown.getHoverName();
            if (cy >= gy - 2 && cy + cell <= gy + viewH + 2) hits.add(new Hit(cx, cy, cell - 2, cell - 2, () -> {
                if (recipe) {
                    Consumer<String> set = pickItem;
                    picker = false;
                    pickItem = null;
                    set.accept(key);
                    return;
                }
                if (items) {
                    cooks.get(pickRow)[pickField] = key;
                    touchCooks();
                    picker = false;
                    // Juste après l'item cru d'une nouvelle cuisson, on choisit l'item cuit.
                    if (pickField == 0 && cooks.get(pickRow)[1].isEmpty()) openItemPicker(pickRow, 1);
                    return;
                }
                if (!chosen.remove(key) && chosen.size() < 64) chosen.add(key);
                dirty = true;
            }));
        }
        g.disableScissor();
        int rows = (list.size() + cols - 1) / cols;
        pickMax = Math.max(0, rows * cell - viewH);
        if (list.isEmpty()) g.drawCenteredString(font, Ui.modern("Rien ne correspond"), x + w / 2, gy + 20, 0xFF8E9298);
        if (hover != null) g.renderTooltip(font, hover, mx, my);
        g.pose().popPose();
    }

    // ---- toast ----

    private void toast(String text) {
        toastText = text;
        toastAt = Util.getMillis();
    }

    private void renderToast(GuiGraphics g) {
        long age = Util.getMillis() - toastAt;
        if (age >= TOAST_MS) return;
        float a = age < 150 ? age / 150F : age > TOAST_MS - 300 ? (TOAST_MS - age) / 300F : 1F;
        if (a < 0.05F) return;
        Component c = Ui.modernBold(toastText);
        int w = font.width(c) + 20, x = (width - w) / 2;
        int y = y0() + H() + 4;
        if (y + 16 > height) y = y0() + H() - 22;
        Ui.smoothRound(g, x, y, w, 16, 6, Ui.alpha(0x14301E, 0.95F * a));
        g.drawString(font, c, x + 10, y + 4, Ui.alpha(0x9FE3BF, Math.max(0.1F, a)), false);
    }

    // ---- souris et clavier ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        if (drop != null && !picker && !SystemsScreen.in(mx, my, dropX, dropY, dropW, dropH)) {
            drop = null;
            click();
            return true;
        }
        if (picker) {
            int w = pw(), h = ph(), x = (width - w) / 2, y = (height - h) / 2;
            if (!SystemsScreen.in(mx, my, x, y, w, h)) {
                picker = false;
                click();
                return true;
            }
        } else if (tab == Tab.PEREMPTION && my >= bodyTop() && my < bodyBottom()) {
            // Curseur du frigo : position calculée au dernier dessin.
            int sy = sliderY();
            if (sy >= 0 && SystemsScreen.in(mx, my, sliderX - 4, sy - 5, sliderW + 8, 14)) {
                dragging = true;
                drag(mx);
                return true;
            }
        }
        if (!picker) {
            recName.focused = false;
            rarName.focused = false;
            depName.focused = false;
            depMessage.focused = false;
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (SystemsScreen.in(mx, my, h.x(), h.y(), h.w(), h.h())) {
                h.action().run();
                click();
                return true;
            }
        }
        search.focused = false;
        return super.mouseClicked(mx, my, button);
    }

    /** Hauteur du curseur du frigo (même calcul que renderPeremption). */
    private int sliderY() {
        return bodyTop() + 1 + 8 - scroll + 42 + 30 + 34 + 13;
    }

    private void drag(double mx) {
        int v = (int) Math.round((mx - sliderX) * 100.0 / sliderW);
        v = clamp(Math.round(v / 10F) * 10, 0, 100);
        if (v != fridgePct) {
            fridgePct = v;
            dirty = true;
        }
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragging) {
            drag(mx);
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (dragging) {
            dragging = false;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        int step = (int) Math.round(scrollY * 18);
        drop = null;
        if (picker) {
            pickScroll = clamp(pickScroll - step, 0, pickMax);
        } else if (tab == Tab.PLATS) {
            gridScroll = clamp(gridScroll - step, 0, gridMax);
        } else if (mx >= x0() + LEFT) {
            int view = H() - HEAD - 5;
            scroll = clamp(scroll - step, 0, Math.max(0, contentH - view));
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (drop != null && key == 256) { // Échap ferme le menu déroulant
            drop = null;
            return true;
        }
        if (picker) {
            if (key == 256) {
                picker = false;
                return true;
            }
            if (pickSearch.keyPressed(key)) pickScroll = 0;
            return true;
        }
        if (recName.focused) {
            if (key == 256 || key == 257 || key == 335) {
                recName.focused = false;
                return true;
            }
            return recName.keyPressed(key) || true;
        }
        for (ModernField f : new ModernField[] {depName, depMessage}) {
            if (!f.focused) continue;
            if (key == 256 || key == 257 || key == 335) f.focused = false;
            else f.keyPressed(key);
            return true;
        }
        if (rarName.focused) {
            if (key == 256 || key == 257 || key == 335) {
                rarName.focused = false;
                return true;
            }
            return rarName.keyPressed(key) || true;
        }
        if (search.focused) {
            if (key == 256) {
                search.focused = false;
                return true;
            }
            return search.keyPressed(key) || true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (picker) {
            if (pickSearch.charTyped(c)) pickScroll = 0;
            return true;
        }
        if (recName.charTyped(c) || rarName.charTyped(c) || depName.charTyped(c) || depMessage.charTyped(c)) return true;
        return search.charTyped(c) || super.charTyped(c, modifiers);
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
