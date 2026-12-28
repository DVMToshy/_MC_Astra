package fr.pandoramc.accueil.client;

import java.io.IOException;
import java.io.Reader;
import java.util.concurrent.ThreadLocalRandom;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;

import fr.pandoramc.PandoraMC;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Remplace l'écran d'accueil de Minecraft par un de ceux de PandoraMC, tiré au hasard à chaque fois. */
@EventBusSubscriber(modid = PandoraMC.MODID, value = Dist.CLIENT)
final class Accueil {
    private Accueil() {}

    @SubscribeEvent
    static void ouvrir(ScreenEvent.Opening event) {
        // seulement l'accueil d'origine : celui d'un autre mod reste en place
        if (event.getNewScreen() == null || event.getNewScreen().getClass() != TitleScreen.class) return;
        event.setNewScreen(ThreadLocalRandom.current().nextBoolean() ? new AshwoodScreen() : new InfirmerieScreen());
    }

    static ResourceLocation id(String chemin) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, chemin);
    }

    /** Un réglage de accueil/accueil.json ({@code serveur} : adresse, {@code discord} : invitation), vide s'il n'est pas rempli. */
    static String reglage(String nom) {
        try (Reader r = Minecraft.getInstance().getResourceManager().openAsReader(id("accueil/accueil.json"))) {
            JsonObject o = GsonHelper.parse(r);
            return GsonHelper.getAsString(o, nom, "").strip();
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().warn("Réglages de l'écran d'accueil illisibles", e);
            return "";
        }
    }
}
