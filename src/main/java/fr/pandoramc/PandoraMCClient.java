package fr.pandoramc;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

import fr.pandoramc.content.ContentDoors;
import fr.pandoramc.content.client.DoorRenderer;
import fr.pandoramc.food.ExpiryTooltip;
import fr.pandoramc.station.StationRegistry;
import fr.pandoramc.station.client.AdminKeys;
import fr.pandoramc.station.client.EditScreen;
import fr.pandoramc.station.client.MerchantAdminScreen;
import fr.pandoramc.station.client.MachineScreen;
import fr.pandoramc.station.client.MerchantRenderer;
import fr.pandoramc.station.client.TradeScreen;

/**
 * Code uniquement côté client (affichage, menus...). Cette classe n'est jamais chargée sur un serveur dédié.
 */
@Mod(value = PandoraMC.MODID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = PandoraMC.MODID, value = Dist.CLIENT)
public class PandoraMCClient {
    public PandoraMCClient(ModContainer container, IEventBus modEventBus) {
        // Rendu réaliste : ses fichiers, là où Iris les lit.
        fr.pandoramc.rendu.client.RenduPack.installer();
        // Ajoute un bouton "Config" dans le menu Mods du jeu.
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        modEventBus.addListener(PandoraMCClient::registerScreens);
        modEventBus.addListener(PandoraMCClient::registerRenderers);
        // Spores, pollen, braises... des champignons et plantes.
        modEventBus.addListener(fr.pandoramc.flore.client.FloreParticle::register);
        modEventBus.addListener(fr.pandoramc.mob.client.Mouche::register);
        modEventBus.addListener(fr.pandoramc.blessures.client.Goutte::register);
        // Touche F6 : menu admin (créateur de personnage).
        modEventBus.addListener(AdminKeys::register);
        NeoForge.EVENT_BUS.register(AdminKeys.class);
        // Touche F7 : profil du joueur.
        modEventBus.addListener(fr.pandoramc.profil.client.ProfilKeys::register);
        NeoForge.EVENT_BUS.register(fr.pandoramc.profil.client.ProfilKeys.class);
        // Touche M : carte du monde, en créatif.
        modEventBus.addListener(fr.pandoramc.carte.client.CarteTouche::register);
        NeoForge.EVENT_BUS.register(fr.pandoramc.carte.client.CarteTouche.class);
        // Tenues : dessin sur les joueurs, icônes, manches en vue à la 1re personne.
        fr.pandoramc.outfit.client.OutfitClient.register(modEventBus);
        fr.pandoramc.armes.client.DeuxMainsClient.register(modEventBus);
        fr.pandoramc.armes.client.PortClient.register(modEventBus);
        fr.pandoramc.armes.client.ArcRendu.register(modEventBus);
        fr.pandoramc.armes.client.ArbaleteRendu.register(modEventBus);
        fr.pandoramc.armes.client.JavelotRendu.register();
        fr.pandoramc.peche.Peche.carnet = fr.pandoramc.peche.client.CarnetPecheScreen::ouvrir;
        fr.pandoramc.peche.Peche.pris = fr.pandoramc.peche.client.PecheHud::pris;
        NeoForge.EVENT_BUS.register(fr.pandoramc.peche.client.PecheRendu.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.peche.client.PecheHud.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.peche.client.NasseRendu.class);
        fr.pandoramc.armes.client.MeleeRendu.register();
        // Chaises et lits : joueurs assis ou allongés.
        fr.pandoramc.assise.client.AssiseClient.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.tente.client.TenteClient.class);
        // Porte des blocs qui s'ouvrent (coffre-fort) : modèle à part, dessiné tourné autour de sa charnière.
        modEventBus.addListener(DoorRenderer::registerModels);
        modEventBus.addListener(fr.pandoramc.content.client.PorteBlindeeRenderer::registerModels);
        modEventBus.addListener(fr.pandoramc.trappe.client.TrappeRenderer::registerModels);
        NeoForge.EVENT_BUS.register(fr.pandoramc.trappe.client.TrappeGeste.class);
        modEventBus.addListener(fr.pandoramc.epave.client.EpaveModel::registerModels);
        // Mémoire : avant tous ceux qui habillent les modèles, puis une fois que tout est en place.
        modEventBus.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, fr.pandoramc.content.client.ModelesLegers::alleger);
        modEventBus.addListener(net.neoforged.bus.api.EventPriority.LOWEST, fr.pandoramc.content.client.ModelesLegers::oublier);
        // Générateurs : pièces montées ajoutées au modèle, avant l'agrandissement des plus gros.
        modEventBus.addListener(fr.pandoramc.generateur.client.GeneratorModel::wrap);
        // Blocs agrandis ("echelle") : leur modèle est agrandi après le chargement.
        modEventBus.addListener(fr.pandoramc.content.client.GiantModel::wrap);
        modEventBus.addListener(fr.pandoramc.flore.client.PousseModel::wrap);
        modEventBus.addListener(fr.pandoramc.cuisine.client.PotRenderer::registerModels);
        // Agriculture : plants dessinés dans les bacs, jauge des gestes et fiche du bac.
        modEventBus.addListener(fr.pandoramc.agriculture.client.BacModel::registerModels);
        modEventBus.addListener(fr.pandoramc.agriculture.client.BacModel::wrap);
        modEventBus.addListener(fr.pandoramc.agriculture.client.TuyauModel::wrap);
        modEventBus.addListener(fr.pandoramc.agriculture.client.RampeModel::wrap);
        modEventBus.addListener(fr.pandoramc.cadre.client.CadreModel::registerModels);
        modEventBus.addListener(fr.pandoramc.cadre.client.CadreModel::wrap);
        modEventBus.addListener(fr.pandoramc.blason.client.DrapeauRenderer::registerModels);
        // Appareil photo instantané : viseur, images reçues, dessin de l'appareil et des photos.
        fr.pandoramc.polaroid.client.PolaroidRendu.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.polaroid.client.ViseurPolaroid.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.polaroid.client.Images.class);
        fr.pandoramc.agriculture.client.AgricultureClient.init();
        NeoForge.EVENT_BUS.register(fr.pandoramc.eau.client.EauClient.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.agriculture.client.AgricultureClient.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.agriculture.client.GestesAnimations.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.agriculture.client.LanceRenderer.class);
        fr.pandoramc.agriculture.client.SerrageClient.init();
        NeoForge.EVENT_BUS.register(fr.pandoramc.agriculture.client.SerrageClient.class);
        // Labo : pièces mobiles des machines, mini-jeux, teinte des produits et hallucinations.
        modEventBus.addListener(fr.pandoramc.labo.client.LaboRenderer::registerModels);
        modEventBus.addListener(fr.pandoramc.atelier.client.AtelierClient::modeles);
        // Échecs et dames : pièces, caméra penchée sur le plateau, bras de celui qui joue.
        modEventBus.addListener(fr.pandoramc.plateau.client.PlateauRenderer::registerModels);
        fr.pandoramc.plateau.client.PlateauVue.init();
        NeoForge.EVENT_BUS.register(fr.pandoramc.plateau.client.PlateauVue.class);
        // Casino : roues, cartes et jetons, caméra penchée sur la table, bras de ceux qui jouent.
        modEventBus.addListener(fr.pandoramc.casino.client.CasinoRenderer::registerModels);
        fr.pandoramc.casino.client.CasinoVue.init();
        NeoForge.EVENT_BUS.register(fr.pandoramc.casino.client.CasinoVue.class);
        modEventBus.addListener(fr.pandoramc.atelier.client.AtelierClient::filtres);
        modEventBus.addListener(fr.pandoramc.atelier.client.AtelierClient::recharger);
        modEventBus.addListener(fr.pandoramc.ambiance.client.AmbianceRenderer::registerModels);
        modEventBus.addListener(fr.pandoramc.labo.client.LaboClient::couleurs);
        modEventBus.addListener(fr.pandoramc.labo.client.LaboClient::motifs);
        modEventBus.addListener(fr.pandoramc.labo.client.Hallucinations::couches);
        modEventBus.addListener((net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent event) ->
                event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) m -> fr.pandoramc.labo.client.Hallucinations.recharger()));
        fr.pandoramc.labo.client.LaboClient.init();
        fr.pandoramc.guide.Guides.ouvreur = nom -> net.minecraft.client.Minecraft.getInstance().setScreen(new fr.pandoramc.guide.client.GuideScreen(nom));
        NeoForge.EVENT_BUS.register(fr.pandoramc.labo.client.LaboClient.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.labo.client.Hallucinations.class);
        modEventBus.addListener(fr.pandoramc.laptop.client.LaptopRenderer::registerModels);
        modEventBus.addListener(fr.pandoramc.computer.client.ComputerRenderer::registerModels);
        // Lumières portables : lumière autour des joueurs, touche de la lampe frontale.
        fr.pandoramc.lumiere.client.LumiereClient.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.lumiere.client.LumiereClient.class);
        // Rendu réaliste : réglages de l'ambiance donnés à Iris.
        NeoForge.EVENT_BUS.register(fr.pandoramc.rendu.client.RenduClient.class);
        // Date de péremption dans l'infobulle des aliments.
        NeoForge.EVENT_BUS.register(ExpiryTooltip.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.client.TaczNotice.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.client.ArmurerieClient.class);
        fr.pandoramc.armes.client.ArmurerieClient.init();
        fr.pandoramc.armes.client.ImpactsClient.init();
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.client.ImpactsClient.class);
        // Montage d'une arme : arme posée sur l'établi et gestes du joueur, vus par tous.
        fr.pandoramc.armes.client.MontageClient.init();
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.client.MontageClient.class);
        // Machine à composants : écran, parties qui tournent et gestes du joueur.
        fr.pandoramc.armes.client.UsinageClient.init();
        fr.pandoramc.atelier.client.AtelierScreen.brancher();
        NeoForge.EVENT_BUS.register(fr.pandoramc.atelier.client.AtelierClient.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.client.UsinageClient.class);
        modEventBus.addListener(fr.pandoramc.armes.client.UsinageClient::registerModels);
        NeoForge.EVENT_BUS.register(fr.pandoramc.personnage.client.PlayerSkins.class);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) ->
                fr.pandoramc.food.FoodSettings.set(fr.pandoramc.food.FoodSettings.Settings.DEFAULT));
        // Mini-jeux de cuisine (touiller, faire sauter, découper).
        fr.pandoramc.cuisine.Qte.opener = fr.pandoramc.cuisine.client.QteScreen::open;
        // Dépeçage d'un cadavre au couteau de cuisine : mini-jeu joué sur le corps, sans écran.
        fr.pandoramc.flore.client.CueilletteClient.init();
        NeoForge.EVENT_BUS.register(fr.pandoramc.flore.client.CueilletteClient.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.flore.client.CueilleurClient.class);
        fr.pandoramc.mob.Corps.opener = fr.pandoramc.mob.client.DepecageClient::open;
        fr.pandoramc.mob.Corps.peau = fr.pandoramc.mob.client.PeauClient::recevoir;
        fr.pandoramc.mob.Corps.spectateur = fr.pandoramc.mob.client.DepeceurClient::recevoir;
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.client.DepeceurClient.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.client.DepecageClient.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.client.BoucherClient.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.client.Mouche.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.client.CarcasseClient.class);
        fr.pandoramc.mob.Portage.vue = fr.pandoramc.mob.client.PortageClient::recevoir;
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.client.PortageClient.class);
        fr.pandoramc.tableau.Tableaux.opener = fr.pandoramc.tableau.client.FeuilleTableauScreen::open;
        // Livre de comptes lu en grand (clic droit).
        fr.pandoramc.comptes.Ledgers.opener = fr.pandoramc.comptes.client.LedgerScreen::open;
        fr.pandoramc.catalogue.Catalogues.opener = fr.pandoramc.catalogue.client.CatalogueScreen::receive;
        // Catalogue immobilier : livre, photos salies et appareil photo de l'agent.
        fr.pandoramc.immobilier.client.ClientImmo.init();
        NeoForge.EVENT_BUS.register(fr.pandoramc.immobilier.client.ClientImmo.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.immobilier.client.Viseur.class);
        // Feuille ouverte en grand pour écrire / dessiner.
        fr.pandoramc.ecriture.Ecriture.open = fr.pandoramc.ecriture.client.FeuilleScreen::open;
        // Réparation du groupe électrogène (tournevis).
        fr.pandoramc.generateur.Reparation.opener = fr.pandoramc.generateur.client.ReparationScreen::open;
        fr.pandoramc.carburant.client.SiphonClient.init();
        NeoForge.EVENT_BUS.register(fr.pandoramc.carburant.client.SiphonClient.class);
        fr.pandoramc.carburant.Pompage.opener = fr.pandoramc.carburant.client.PompageScreen::open;
        fr.pandoramc.generateur.Carburant.opener = fr.pandoramc.generateur.client.MaintenanceScreen::open;
        // Carnet de recettes : écran (clic droit sur le carnet) et petites notifications.
        fr.pandoramc.carnet.Carnet.openBook = fr.pandoramc.carnet.client.CarnetScreen::open;
        fr.pandoramc.carnet.Carnet.openPage = fr.pandoramc.carnet.client.CarnetScreen::openPage;
        fr.pandoramc.carnet.Carnet.showToast = fr.pandoramc.carnet.client.CarnetToast::show;
        // Documents des terminaux : état reçu du serveur, lecture d'un document imprimé.
        fr.pandoramc.document.client.DocumentClient.install();
        fr.pandoramc.laptop.client.GestionApp.install();
        fr.pandoramc.laptop.client.FactionAdminApp.install();
        fr.pandoramc.laptop.client.ImmobilierApp.install();
        fr.pandoramc.station.client.FactionAdminScreen.install();
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) ->
                fr.pandoramc.document.client.DocumentClient.clear());
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) ->
                fr.pandoramc.carnet.Recipes.set(fr.pandoramc.carnet.Recipes.State.EMPTY));
        // Zones anti-spawn : visibles en tenant le délimiteur ; oubliées à la déconnexion.
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.client.ZoneRenderer.class);
        // Veilleur : vue forcée à la première personne pour le joueur qu'il attrape.
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.client.VeilleurVue.class);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) ->
                fr.pandoramc.mob.Zones.load(""));
        // Blessures peintes sur le skin des joueurs.
        NeoForge.EVENT_BUS.register(fr.pandoramc.blessures.client.BlessuresClient.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.blessures.client.ImpactClient.class);
        // Gestes de soin : bras du soignant et du blessé, barre d'avancée.
        fr.pandoramc.blessures.client.SoinsAnimations.init(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.blessures.client.SoinsAnimations.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.blessures.client.QteSoinClient.class);
        fr.pandoramc.defibrillateur.client.DefibrillateurClient.init();
        NeoForge.EVENT_BUS.register(fr.pandoramc.defibrillateur.client.DefibrillateurClient.class);
        // Fossoyeur : joueur traîné par les jambes, sa vue et ses coups de pied.
        modEventBus.addListener(fr.pandoramc.mob.client.TraineClient::couches);
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.client.TraineClient.class);
        // Marée de rats mutants : le joueur englouti.
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.client.MareeClient.class);
        // Coma : regard vers le ciel, voile rouge et compte à rebours.
        modEventBus.addListener(fr.pandoramc.coma.client.ComaClient::couches);
        NeoForge.EVENT_BUS.register(fr.pandoramc.coma.client.ComaClient.class);
        // Barre de soif au-dessus de la faim.
        fr.pandoramc.thirst.client.ThirstHud.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.thirst.client.ThirstHud.class);
        // Inventaire RP (2 rangées, sac, cases d'équipement) à la place de celui de Minecraft.
        fr.pandoramc.inventory.client.InventoryClient.init();
        NeoForge.EVENT_BUS.register(fr.pandoramc.inventory.client.InventoryClient.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.inventory.client.ReserveSlots.class);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) ->
                fr.pandoramc.loot.Loot.load(""));
        // Animation de fouille (bras + objet trouvé), à la 1re personne et vue par les autres.
        NeoForge.EVENT_BUS.register(fr.pandoramc.loot.client.SearchAnimations.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.loot.client.EmptyHint.class);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) ->
                fr.pandoramc.loot.SearchAnim.clear());
        modEventBus.addListener((EntityRenderersEvent.AddLayers event) -> {
            for (net.minecraft.client.resources.PlayerSkin.Model skin : event.getSkins()) {
                if (event.getSkin(skin) instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer player) {
                    player.addLayer(new fr.pandoramc.loot.client.SearchAnimations.HeldLayer(player));
                    player.addLayer(new fr.pandoramc.armes.client.ArcRendu.Couche(player));
                    player.addLayer(new fr.pandoramc.armes.client.ArbaleteRendu.Couche(player));
                    player.addLayer(new fr.pandoramc.armes.client.JavelotRendu.Couche(player));
                    player.addLayer(new fr.pandoramc.peche.client.PecheRendu.Couche(player));
                    player.addLayer(new fr.pandoramc.armes.client.MeleeRendu.Couche(player));
                    player.addLayer(new fr.pandoramc.armes.client.MontageClient.OutilLayer(player));
                    player.addLayer(new fr.pandoramc.atelier.client.AtelierClient.OutilLayer(player));
                    player.addLayer(new fr.pandoramc.blessures.client.SoinsAnimations.AutreMainLayer(player));
                    player.addLayer(new fr.pandoramc.mob.client.DepeceurClient.CouteauLayer(player));
                    player.addLayer(new fr.pandoramc.flore.client.CueilleurClient.CouteauLayer(player));
                    player.addLayer(new fr.pandoramc.mob.client.PortageClient.CorpsLayer(player));
                    player.addLayer(new fr.pandoramc.polaroid.client.PolaroidRendu.VisageLayer(player));
                }
            }
        });
        // Système Mob : en quittant un serveur, les monstres reprennent leurs réglages de base.
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) ->
                fr.pandoramc.mob.Mobs.load(""));
        // Menu Systèmes › Items : en quittant un serveur, les items redeviennent comme sur la plateforme.
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) ->
                fr.pandoramc.content.ItemEdits.loadState(""));
    }

    /** Relie chaque menu (station, PNJ, configuration) à son écran. */
    private static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(StationRegistry.MACHINE_MENU.get(), MachineScreen::new);
        event.register(StationRegistry.TRADE_MENU.get(), TradeScreen::new);
        event.register(StationRegistry.SALE_CHEST_MENU.get(), fr.pandoramc.station.client.SaleChestScreen::new);
        event.register(StationRegistry.EDIT_MENU.get(), EditScreen::new);
        event.register(StationRegistry.EDIT_MERCHANT_MENU.get(), MerchantAdminScreen::new);
        event.register(ContentDoors.SAFE_MENU.get(), fr.pandoramc.content.client.SafeScreen::new);
        event.register(fr.pandoramc.loot.LootNetwork.MENU.get(), fr.pandoramc.loot.client.LootChestScreen::new);
        event.register(fr.pandoramc.food.Fridges.MENU.get(), fr.pandoramc.food.client.ColdScreen::new);
        event.register(fr.pandoramc.food.Fridges.FREEZER_MENU.get(), fr.pandoramc.food.client.ColdScreen::new);
        event.register(fr.pandoramc.food.Fridges.DOUBLE_MENU.get(), fr.pandoramc.food.client.ColdScreen::new);
        event.register(fr.pandoramc.imprimante.Printers.MENU.get(), fr.pandoramc.imprimante.client.PrinterScreen::new);
        event.register(fr.pandoramc.generateur.Carburant.MENU.get(), fr.pandoramc.generateur.client.GeneratorScreen::new);
    }

    /** Apparence du PNJ marchand (modèle de joueur) et portes des blocs qui s'ouvrent. */
    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(StationRegistry.MERCHANT.get(), MerchantRenderer::new);
        event.registerEntityRenderer(fr.pandoramc.peche.Peche.NASSE.get(), fr.pandoramc.peche.client.NasseRendu::new);
        event.registerEntityRenderer(fr.pandoramc.peche.Peche.LIGNE.get(), fr.pandoramc.peche.client.LigneRendu::new);
        event.registerEntityRenderer(fr.pandoramc.armes.Arc.FLECHE.get(), fr.pandoramc.armes.client.FlecheRendu::new);
        event.registerEntityRenderer(fr.pandoramc.mob.Mobs.FOSSOYEUR.get(), fr.pandoramc.mob.client.FossoyeurRenderer::new);
        event.registerEntityRenderer(fr.pandoramc.mob.Mobs.VEILLEUR.get(), fr.pandoramc.mob.client.VeilleurRenderer::new);
        event.registerEntityRenderer(fr.pandoramc.mob.Mobs.BANDIT.get(), fr.pandoramc.mob.client.BanditRenderer::new);
        fr.pandoramc.mob.Adoption.surFiche = fr.pandoramc.station.client.FicheAnimalScreen::recevoir;
        fr.pandoramc.mob.BanditAdmin.onState = fr.pandoramc.station.client.BanditScreen::receive;
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.RAT.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                fr.pandoramc.mob.Rat.ID, new String[] {"classique", "urbain", "albinos"}, 0.15F));
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.MULOT.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                fr.pandoramc.mob.Mulot.ID, fr.pandoramc.mob.Mulot.COLORS, 0.08F));
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.RATON_LAVEUR.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                fr.pandoramc.mob.RatonLaveur.ID, fr.pandoramc.mob.RatonLaveur.COLORS, 0.2F));
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.CHENILLE.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                fr.pandoramc.mob.Chenille.ID, fr.pandoramc.mob.Chenille.COLORS, fr.pandoramc.mob.Chenille.MODELES, 0.12F));
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.LOUP.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                fr.pandoramc.mob.Loup.ID, fr.pandoramc.mob.Loup.COLORS, fr.pandoramc.mob.Loup.MODELES, 0.5F));
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.LOUP_MUTANT.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                fr.pandoramc.mob.Loup.MUTANT, fr.pandoramc.mob.Loup.COLORS_MUTANT, fr.pandoramc.mob.Loup.MODELES_MUTANT, 0.55F));
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.OURS.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                fr.pandoramc.mob.Ours.ID, fr.pandoramc.mob.Ours.COLORS, 0.9F));
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.OURS_MUTANT.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                fr.pandoramc.mob.Ours.MUTANT, fr.pandoramc.mob.Ours.COLORS_MUTANT, 1F));
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.RAT_MUTANT.get(), fr.pandoramc.mob.client.RatMutantRenderer::new);
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.CHIEN.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                fr.pandoramc.mob.Chien.ID, fr.pandoramc.mob.Chien.COLORS, 0.35F));
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.CHAT.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                fr.pandoramc.mob.Chat.ID, fr.pandoramc.mob.Chat.COLORS, 0.2F));
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.CHIEN_MUTANT.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                fr.pandoramc.mob.ChienMutant.ID, fr.pandoramc.mob.ChienMutant.COLORS, 0.4F));
        event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Mobs.CHAT_MUTANT.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                fr.pandoramc.mob.ChatMutant.ID, fr.pandoramc.mob.ChatMutant.COLORS, 0.22F));
        for (fr.pandoramc.mob.Elevage e : fr.pandoramc.mob.Elevage.values()) {
            float ombre = e.forme.largeur() * 0.6F;
            event.<fr.pandoramc.mob.Rat>registerEntityRenderer(e.type.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context, e.id, e.pelages, ombre));
            event.<fr.pandoramc.mob.Rat>registerEntityRenderer(e.typeMutant.get(), context -> new fr.pandoramc.mob.client.RatRenderer(context,
                    e.mutant.id(), e.mutant.pelages(), ombre));
        }
        for (fr.pandoramc.mob.Gibier.Espece e : fr.pandoramc.mob.Gibier.Espece.values()) {
            event.<fr.pandoramc.mob.Rat>registerEntityRenderer(fr.pandoramc.mob.Gibier.type(e), context ->
                    new fr.pandoramc.mob.client.RatRenderer(context, e.id, fr.pandoramc.mob.Gibier.couleurs(e), e.ombre()));
        }
        event.registerBlockEntityRenderer(ContentDoors.DOOR.get(), DoorRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.content.Digicodes.PORTE.get(), fr.pandoramc.content.client.PorteBlindeeRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.trappe.Trappes.TYPE.get(), fr.pandoramc.trappe.client.TrappeRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.epave.Epaves.TYPE.get(), fr.pandoramc.epave.client.EpaveRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.labo.Labo.MACHINE.get(), fr.pandoramc.labo.client.LaboRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.ambiance.Ambiance.TYPE.get(), fr.pandoramc.ambiance.client.AmbianceRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.agriculture.Agriculture.FUITE.get(), fr.pandoramc.agriculture.client.FlaqueRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.agriculture.Agriculture.MATERIEL.get(), fr.pandoramc.agriculture.client.TuyauxRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.eau.Eau.MACHINE.get(), fr.pandoramc.eau.client.EauRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.agriculture.Agriculture.GREFFE.get(), fr.pandoramc.agriculture.client.GreffeRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.cuisine.Cuisine.GRILL.get(), fr.pandoramc.cuisine.client.GrillRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.cuisine.Cuisine.POT.get(), fr.pandoramc.cuisine.client.PotRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.plateau.Plateaux.TYPE.get(), fr.pandoramc.plateau.client.PlateauRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.casino.Casino.TYPE.get(), fr.pandoramc.casino.client.CasinoRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.blason.Drapeaux.TYPE.get(), fr.pandoramc.blason.client.DrapeauRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.tableau.Tableaux.TABLEAU.get(), fr.pandoramc.tableau.client.TableauRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.immobilier.SonnetteBlockEntity.TYPE.get(), fr.pandoramc.immobilier.client.SonnetteRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.catalogue.Catalogues.CATALOGUE.get(), fr.pandoramc.catalogue.client.CatalogueRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.tente.Tentes.TENTE.get(), fr.pandoramc.tente.client.TenteRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.comptes.Ledgers.LEDGER.get(), fr.pandoramc.comptes.client.LedgerRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.laptop.Laptop.BLOCK_ENTITY.get(), fr.pandoramc.laptop.client.LaptopRenderer::new);
        event.registerBlockEntityRenderer(fr.pandoramc.computer.Computers.BLOCK_ENTITY.get(), fr.pandoramc.computer.client.ComputerRenderer::new);
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        PandoraMC.LOGGER.info("PandoraMC : client prêt");
    }
}
