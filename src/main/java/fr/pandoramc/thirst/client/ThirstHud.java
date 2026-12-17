package fr.pandoramc.thirst.client;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.thirst.Thirst;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/** Barre de soif (10 gouttes) dessinée juste au-dessus des cuisses de la faim. */
public final class ThirstHud {
    private static final ResourceLocation LAYER = id("soif");
    private static final ResourceLocation FULL = id("hud/soif_plein");
    private static final ResourceLocation HALF = id("hud/soif_moitie");
    private static final ResourceLocation EMPTY = id("hud/soif_vide");
    private static final ResourceLocation BAD_FULL = id("hud/soif_contamine");
    private static final ResourceLocation BAD_HALF = id("hud/soif_contamine_moitie");
    private static final RandomSource RANDOM = RandomSource.create();

    private ThirstHud() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, path);
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(ThirstHud::registerLayers);
    }

    private static void registerLayers(RegisterGuiLayersEvent event) {
        // Juste après la faim : les bulles d'air (sous l'eau) se placent alors au-dessus de la soif.
        event.registerAbove(VanillaGuiLayers.FOOD_LEVEL, LAYER, ThirstHud::render);
    }

    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.gameMode == null || !mc.gameMode.canHurtPlayer()) return;
        if (!(mc.getCameraEntity() instanceof Player player)) return;
        if (!fr.pandoramc.food.FoodSettings.get().water()) return; // soif coupée dans Systèmes › Nourriture › Eau

        int level = Thirst.clientLevel;
        boolean bad = player.hasEffect(MobEffects.POISON);
        int right = graphics.guiWidth() / 2 + 91;
        int y = graphics.guiHeight() - mc.gui.rightHeight;
        int ticks = mc.gui.getGuiTicks();
        RANDOM.setSeed(ticks * 312871L);

        for (int i = 0; i < 10; i++) {
            int x = right - i * 8 - 9;
            int iy = y;
            // Comme la faim : les gouttes tremblent quand on a très soif.
            if (level <= 6 && ticks % (level * 3 + 1) == 0) iy += RANDOM.nextInt(3) - 1;
            int value = i * 2 + 1;
            ResourceLocation sprite;
            if (value < level) sprite = bad ? BAD_FULL : FULL;
            else if (value == level) sprite = bad ? BAD_HALF : HALF;
            else sprite = EMPTY;
            graphics.blitSprite(sprite, x, iy, 9, 9);
        }
        mc.gui.rightHeight += 10;
    }

    /** Plus de sprint quand la soif est à 0. */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Player player = Minecraft.getInstance().player;
        if (player != null && Thirst.clientLevel == 0 && player.isSprinting()
                && !player.isCreative() && !player.isSpectator()) {
            player.setSprinting(false);
        }
    }
}
