package fr.pandoramc;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import fr.pandoramc.content.ContentItems;
import fr.pandoramc.food.Expiry;
import fr.pandoramc.station.MerchantRespawns;
import fr.pandoramc.station.StationRegistry;
import fr.pandoramc.sync.GameDataSync;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Classe principale du mod PandoraMC.
 * C'est le premier code exécuté quand Minecraft charge le mod (côté client ET serveur).
 */
@Mod(PandoraMC.MODID)
public class PandoraMC {
    /** Identifiant unique du mod. Doit correspondre à mod_id dans gradle.properties. */
    public static final String MODID = "pandoramc";
    public static final Logger LOGGER = LogUtils.getLogger();

    // Registres vides, prêts à recevoir les futurs blocs, objets et onglets créatifs du serveur RP.
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);

    private final ModContainer modContainer;

    public PandoraMC(IEventBus modEventBus, ModContainer modContainer) {
        this.modContainer = modContainer;
        modEventBus.addListener(this::commonSetup);

        // Armes modernes : le mod TaCZ, téléchargé s'il manque.
        fr.pandoramc.armes.Tacz.ensureInstalled();

        // Objets créés depuis la plateforme (dossier content/).
        ContentItems.register();

        // Stations (machines) et PNJ marchands configurables en jeu.
        StationRegistry.register(modEventBus);

        // Argent des joueurs (en poche et en banque).
        fr.pandoramc.money.Money.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.money.Money.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.money.MoneyCommand.class);

        // Grades du staff (menu F6).
        fr.pandoramc.staff.Staff.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.staff.Staff.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.staff.GradeCommand.class);

        // Inventaire RP : 2 rangées, places du sac, cases d'équipement (cagoule, collier, gilet, sac, montre).
        fr.pandoramc.inventory.Equipment.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.inventory.Equipment.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.inventory.FullGear.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.inventory.EquipSync.class);
        modEventBus.addListener(fr.pandoramc.inventory.EquipSync::register);
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.ArmesPortees.class);
        modEventBus.addListener(fr.pandoramc.armes.ArmesPortees::register);
        NeoForge.EVENT_BUS.register(fr.pandoramc.outfit.Protection.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.outfit.Tenues.class);
        modEventBus.addListener(fr.pandoramc.outfit.Tenues::register);

        // Péremption des aliments.
        Expiry.register(modEventBus);
        NeoForge.EVENT_BUS.register(Expiry.class);
        // Système Nourriture : réglages en jeu (péremption par défaut, frigo) et rangement des frigos.
        modEventBus.addListener(fr.pandoramc.food.FoodSettings::register);
        modEventBus.addListener(fr.pandoramc.cuisine.Qte::register);
        // Groupe électrogène : mini-jeu de réparation au tournevis.
        modEventBus.addListener(fr.pandoramc.generateur.Reparation::register);
        modEventBus.addListener(fr.pandoramc.carburant.Pompage::register);
        // Siphon : du réservoir d'une épave à un jerrican posé.
        fr.pandoramc.carburant.Siphon.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.carburant.Siphon.class);
        // HIGH : avant la fouille (LootNetwork), pour qu'un bloc à la fois fouillable et à carburant montre son niveau.
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGH, fr.pandoramc.carburant.Pompage::onRightClick);
        NeoForge.EVENT_BUS.register(fr.pandoramc.food.FoodSettings.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.food.Fridges.class);
        // Système PNJ › Marchands : péremption ralentie dans le coffre de vente.
        NeoForge.EVENT_BUS.register(fr.pandoramc.station.MerchantSettings.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.station.NpcDirectory.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.imprimante.Printers.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.generateur.Carburant.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.generateur.Protection.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.food.Frozen.class);
        // Carnet de recettes : recettes réglées en jeu, pages tirées au hasard, page lâchée sur le carnet.
        fr.pandoramc.carnet.Carnet.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.carnet.Carnet.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.carnet.Recipes.class);

        // Soif : barre au-dessus de la faim, remplie en buvant.
        fr.pandoramc.thirst.Thirst.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.thirst.Thirst.class);

        // Dépendance à la viande humaine : nausée, accoutumance, manque.
        fr.pandoramc.dependance.Dependance.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.dependance.Dependance.class);

        // PC portable (s'ouvre, s'allume, écran jour/nuit et heure du jeu).
        fr.pandoramc.laptop.Laptop.register(modEventBus);
        // Autres ordinateurs : portables en coloris, VEKTA, PC fixes anciens et récents.
        fr.pandoramc.computer.Computers.register(modEventBus);

        // Personnage RP des joueurs : /creer personnage, skin créé visible par tous.
        fr.pandoramc.personnage.Personnage.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.personnage.Personnage.class);
        // Profil du joueur (F7) : fiche d'identité ; compétences et quêtes en affichage seulement.
        fr.pandoramc.profil.Profil.register(modEventBus);
        // Blessures visibles sur le skin : bleus, coupures et balles à l'endroit touché.
        fr.pandoramc.blessures.Blessures.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.blessures.Blessures.class);
        // Coma à la place de la mort.
        fr.pandoramc.coma.Coma.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.coma.Coma.class);
        // Système Médical : objets de soin, saignement et leurs réglages.
        modEventBus.addListener(fr.pandoramc.blessures.Soins::register);
        NeoForge.EVENT_BUS.register(fr.pandoramc.blessures.Soins.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.blessures.Actes.class);
        // Défibrillateur posé : réanimer un joueur dans le coma.
        fr.pandoramc.defibrillateur.Defibrillateur.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.defibrillateur.Defibrillateur.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.blessures.Garrots.class);
        BLOCKS.register(modEventBus);
        fr.pandoramc.flore.Flore.PARTICLES.register(modEventBus);
        modEventBus.addListener(fr.pandoramc.flore.Cueillette::register);
        modEventBus.addListener(fr.pandoramc.flore.FloreReglages::register);
        NeoForge.EVENT_BUS.register(fr.pandoramc.flore.FloreReglages.class);

        // Ambiance réglable dans F6 : météo, brume, neige, ciel, lumière.
        modEventBus.addListener(fr.pandoramc.rendu.RenduReglages::register);
        modEventBus.addListener(fr.pandoramc.carte.PackHarlan::register);
        modEventBus.addListener(fr.pandoramc.carte.PackHarlan::taches);
        modEventBus.addListener(fr.pandoramc.carte.Teleportation::register);
        modEventBus.addListener(fr.pandoramc.carte.PositionsJoueurs::register);
        NeoForge.EVENT_BUS.register(fr.pandoramc.rendu.RenduReglages.class);
        // Départs des nouveaux joueurs : lieux posés par le staff (F6 › Systèmes › Spawn), choix à la création du personnage.
        modEventBus.addListener(fr.pandoramc.depart.Departs::register);
        NeoForge.EVENT_BUS.register(fr.pandoramc.depart.Departs.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.flore.Cueillette.class);
        fr.pandoramc.content.ContentDoors.BLOCK_ENTITIES.register(modEventBus);
        fr.pandoramc.epave.Epaves.register(modEventBus);
        fr.pandoramc.assise.Assises.register(modEventBus);
        fr.pandoramc.content.ContentDoors.MENUS.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.content.ContentDoors.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.content.Enigmes.class);
        // Digicodes et porte blindée.
        fr.pandoramc.content.Digicodes.BLOCK_ENTITIES.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.content.Digicodes.class);
        // Trappe de bunker cachée dans le sol.
        fr.pandoramc.trappe.Trappes.BLOCK_ENTITIES.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.trappe.Trappes.class);
        // Agriculture : bacs, semences, arrosage (F6 › Systèmes › Agriculture).
        fr.pandoramc.agriculture.Agriculture.register(modEventBus);
        // Eau : récupérateurs, traitements, bouteilles (F6 › Systèmes › Eau).
        fr.pandoramc.eau.Eau.register(modEventBus);
        // Impacts de balles qui restent (F6 › Systèmes › Armes).
        fr.pandoramc.armes.Impacts.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.Impacts.class);
        // Arc à poulies et ses flèches.
        fr.pandoramc.armes.Arc.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.Arc.class);
        fr.pandoramc.armes.Arbalete.register(modEventBus);
        fr.pandoramc.armes.Javelot.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.Javelot.class);
        // Pêche : cannes, lignes, poissons, records (F6 › Systèmes › Pêche).
        fr.pandoramc.peche.Peche.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.peche.Peche.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.Melee.class);
        // Labo : machines, mini-jeux et hallucinations du parcours des champignons lumineux.
        fr.pandoramc.labo.Labo.register(modEventBus);
        // Livres tutoriels (guide_<nom>).
        modEventBus.addListener(fr.pandoramc.guide.Guides::register);
        NeoForge.EVENT_BUS.register(fr.pandoramc.labo.Labo.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.labo.LaboReglages.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.labo.Drogues.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.labo.Trip.class);

        // Cuisine interactive : aliments posés sur un grill qui cuisent sous nos yeux.
        fr.pandoramc.cuisine.Cuisine.BLOCK_ENTITIES.register(modEventBus);
        fr.pandoramc.cuisine.Cuisine.ATTACHMENTS.register(modEventBus);
        fr.pandoramc.cuisine.Sons.SONS.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.cuisine.Cuisine.class);
        // Écrire / dessiner sur les feuilles avec un crayon ou un stylo.
        fr.pandoramc.ecriture.Ecriture.register(modEventBus);
        // Tableaux d'affichage : feuilles punaisées au clic droit.
        fr.pandoramc.tableau.Tableaux.BLOCK_ENTITIES.register(modEventBus);
        // Livres de comptes : le marchand y écrit après les ventes.
        fr.pandoramc.comptes.Ledgers.BLOCK_ENTITIES.register(modEventBus);
        fr.pandoramc.ambiance.Ambiance.BLOCK_ENTITIES.register(modEventBus);
        // Jeux de plateau à deux : échecs et dames.
        fr.pandoramc.plateau.Plateaux.register(modEventBus);
        // Tables de casino : jetons, clé, roulette, blackjack, poker…
        fr.pandoramc.casino.Casino.register(modEventBus);
        fr.pandoramc.cadre.Cadres.register(modEventBus);
        // Drapeaux de faction : blason fait sur le PC administration.
        fr.pandoramc.blason.Drapeaux.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.blason.Drapeaux.class);
        // Appareil photo instantané : photos prises en jeu, à mettre dans un cadre vide.
        fr.pandoramc.polaroid.Polaroid.register(modEventBus);
        fr.pandoramc.tente.Tentes.BLOCK_ENTITIES.register(modEventBus);
        // Lampes, torches, bâtons lumineux : allumés au clic droit, ils éclairent autour de celui qui les porte.
        fr.pandoramc.lumiere.LumiereItem.register(modEventBus);
        // Catalogues de troc : articles présentés par un joueur, lus par tous une fois le livre posé.
        fr.pandoramc.catalogue.Catalogues.register(modEventBus);
        // Catalogue immobilier : biens, agents, photos prises en jeu (F6 › Systèmes › Immobilier).
        modEventBus.addListener(fr.pandoramc.immobilier.ImmobilierNetwork::register);
        modEventBus.addListener(fr.pandoramc.immobilier.ImmobilierPc::register);
        fr.pandoramc.immobilier.ImmobilierBlockEntity.BLOCK_ENTITIES.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.immobilier.ImmobilierNetwork.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.immobilier.Metre.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.immobilier.Logement.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.immobilier.Expulsions.class);
        modEventBus.addListener(fr.pandoramc.tableau.Tableaux::register);
        // Pavé numérique des blocs à code (coffre-fort).
        modEventBus.addListener(fr.pandoramc.content.Keypad::register);
        modEventBus.addListener(fr.pandoramc.laptop.LaptopNetwork::register);
        modEventBus.addListener(fr.pandoramc.laptop.Embauche::register);
        modEventBus.addListener(fr.pandoramc.content.SafeAdmin::register);
        // Menu Systèmes › Items : modifier les items de la plateforme en jeu, sans redémarrer.
        modEventBus.addListener(fr.pandoramc.content.ItemEditsNetwork::register);
        modEventBus.addListener(fr.pandoramc.content.ItemEditsNetwork::onCommonSetup);
        NeoForge.EVENT_BUS.register(fr.pandoramc.content.ItemEditsNetwork.class);
        // Système Loot : catégories créées en jeu, fouille au clic droit, coffre aux cases éparpillées.
        fr.pandoramc.loot.LootNetwork.MENUS.register(modEventBus);
        fr.pandoramc.food.Fridges.MENUS.register(modEventBus);
        fr.pandoramc.imprimante.Printers.MENUS.register(modEventBus);
        fr.pandoramc.generateur.Carburant.MENUS.register(modEventBus);
        modEventBus.addListener(fr.pandoramc.loot.LootNetwork::register);
        NeoForge.EVENT_BUS.register(fr.pandoramc.loot.LootNetwork.class);
        // Système Mob : monstres du mod (Fossoyeur) et leurs réglages faits en jeu.
        fr.pandoramc.mob.Mobs.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.MobNetwork.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.Apparitions.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.Migration.class);
        // Butin des mobs (à la mort / au dépeçage) et cadavres qu'on dépèce au couteau.
        modEventBus.addListener(fr.pandoramc.mob.Butin::register);
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.Butin.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.Corps.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.Qualite.class);
        fr.pandoramc.mob.Portage.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.mob.Portage.class);
        // Adoption : apprivoiser, élever et faire se reproduire les animaux du mod.
        modEventBus.addListener(fr.pandoramc.mob.Adoption::register);
        // Atelier d'armurier : crafts d'armes TaCZ (établi d'armes, plans, pièces avec un état).
        fr.pandoramc.armes.Armurerie.register(modEventBus);
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.Armurerie.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.Montage.class);
        // Machine à composants : fabrique les pièces des armes (recettes dans F6 › Systèmes › Craft › Craft Composant).
        modEventBus.addListener(fr.pandoramc.armes.Composants::registerPayloads);
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.Composants.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.armes.Usinage.class);
        // Tables de craft et forges : un dossier de recettes par table (F6 › Systèmes › Craft).
        modEventBus.addListener(fr.pandoramc.atelier.Atelier::registerPayloads);
        NeoForge.EVENT_BUS.register(fr.pandoramc.atelier.Atelier.class);
        // Bases : chaque générateur alimente les terminaux proches ; appli Gestion (PNJ marchands, ventes, caisse).
        modEventBus.addListener((net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) ->
                fr.pandoramc.generateur.Ressources.registerPayloads(event.registrar("1")));
        modEventBus.addListener((net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) ->
                fr.pandoramc.generateur.BaseAdmin.registerPayloads(event.registrar("1")));
        modEventBus.addListener((net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) ->
                fr.pandoramc.generateur.Comptes.registerPayloads(event.registrar("1")));
        modEventBus.addListener((net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) ->
                fr.pandoramc.generateur.Carburant.registerPayloads(event.registrar("1")));
        // Aménagement des tentes.
        modEventBus.addListener((net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) ->
                fr.pandoramc.tente.Tentes.registerPayloads(event.registrar("1")));
        // Livre de comptes ouvert en grand, avec toutes ses pages.
        modEventBus.addListener((net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) ->
                fr.pandoramc.comptes.Ledgers.registerPayloads(event.registrar("1")));
        // Documents des terminaux (quêtes, annonces) imprimés sur la vieille imprimante, cartouches d'encre.
        fr.pandoramc.document.Documents.register(modEventBus);
        ITEMS.register(modEventBus);
        CREATIVE_MODE_TABS.register(modEventBus);

        // Écoute les événements du jeu (ex. démarrage du serveur) définis dans cette classe.
        NeoForge.EVENT_BUS.register(this);
        // Synchronisation des stations et PNJ avec la plateforme (via GitHub).
        NeoForge.EVENT_BUS.register(GameDataSync.class);
        NeoForge.EVENT_BUS.register(MerchantRespawns.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.station.MerchantTargets.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.station.MerchantDanger.class);
        NeoForge.EVENT_BUS.register(fr.pandoramc.polaroid.Polaroid.class);

        // Fichier de configuration : config/pandoramc-common.toml
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        LOGGER.info("PandoraMC chargé (version {})", modContainer.getModInfo().getVersion());
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        LOGGER.info("PandoraMC : démarrage du serveur. {}", Config.WELCOME_MESSAGE.get());
    }
}
