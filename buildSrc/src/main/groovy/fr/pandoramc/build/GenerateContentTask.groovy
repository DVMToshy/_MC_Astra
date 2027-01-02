package fr.pandoramc.build

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

import javax.imageio.ImageIO
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Lit le dossier content/ (rempli par la plateforme ou à la main) et produit
 * ce que Minecraft attend : textures, modèles, et deux index lus par le mod.
 *
 *   content/tabs.json                    -> les dossiers (onglets de l'inventaire créatif)
 *   content/items/<id>.json + <id>.png   -> un item "pandoramc:<id>" (image plate)
 *   content/items/<id>.json + <id>.bbmodel -> un item en 3D (modèle Blockbench)
 *   content/blocks/<id>.json + <id>.bbmodel -> un bloc "pandoramc:<id>" (modèle Blockbench)
 *   content/loot.json                    -> les catégories de loot proposées
 *   content/outfits/<id>.json + <id>.bbmodel -> une tenue (items à porter : tête, haut, bas, chaussures)
 *
 * Le format est décrit dans content/README.md.
 */
@CacheableTask
abstract class GenerateContentTask extends DefaultTask {

    static final List<String> TYPES = ['simple', 'food', 'sword', 'pickaxe', 'axe', 'shovel', 'hoe']
    static final List<String> SONS_LUMIERE = ['bouton', 'flamme', 'fusee', 'baton', 'bocal']
    static final List<String> TOOL_TYPES = ['sword', 'pickaxe', 'axe', 'shovel', 'hoe']
    /** Cases d'équipement de l'inventaire RP (en plus de l'armure). */
    static final List<String> EQUIPMENTS = ['cagoule', 'collier', 'gilet', 'sac', 'montre']
    static final List<String> RESERVES = ['soins', 'munitions', 'chargeurs']
    static final List<String> MINING_LEVELS = ['wood', 'stone', 'iron', 'diamond', 'netherite']
    static final String ID = /[a-z0-9_]{1,40}/
    static final List<String> SOUNDS = ['wood', 'stone', 'metal', 'wool', 'glass', 'grass', 'fungus']

    /** Mouvements possibles des particules d'une plante. */
    static final List<String> PARTICLES = ['monte', 'tombe', 'flotte', 'jet', 'goutte']
    /** Dossiers de crafts des tables (voir fr.pandoramc.atelier.Atelier.Dossier). */
    static final List<String> ATELIERS = ['fortune', 'munitions', 'menuisier', 'couture', 'pharmacie', 'electronique', 'mecanicien', 'forge', 'demontage']
    private static final List LABO = ['sechoir', 'broyeur', 'cuve', 'presse', 'alambic']

    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    abstract DirectoryProperty getContentDir()

    @Input
    abstract Property<String> getModId()

    @OutputDirectory
    abstract DirectoryProperty getOutputDir()

    protected List<String> errors = []

    @TaskAction
    void generate() {
        errors = []
        String modId = getModId().get()
        File out = getOutputDir().get().asFile
        out.deleteDir()
        out.mkdirs()
        File content = getContentDir().get().asFile

        // ---- Dossiers (onglets créatifs) ----
        List<Map> tabs = []
        File tabsFile = new File(content, 'tabs.json')
        if (tabsFile.isFile()) {
            def data = parse(tabsFile, 'content/tabs.json')
            if (data != null && !(data instanceof List)) {
                errors << 'content/tabs.json : le fichier doit contenir une liste [ ... ].'
            } else {
                (data ?: []).eachWithIndex { tab, i ->
                    String where = "content/tabs.json (dossier n°${i + 1})"
                    if (!(tab instanceof Map) || !(tab.id instanceof String) || !(tab.id ==~ ID)) {
                        errors << "${where} : \"id\" invalide (seulement a-z, 0-9 et _)."
                        return
                    }
                    if (tabs.any { it.id == tab.id }) {
                        errors << "${where} : l'id \"${tab.id}\" est en double."
                        return
                    }
                    String name = tab.name instanceof String ? tab.name.trim() : ''
                    tabs << [id: tab.id, name: name ?: tab.id]
                }
            }
        }
        if (!tabs) tabs << [id: 'pandoramc', name: 'PandoraMC']
        Set<String> tabIds = tabs.collect { it.id as String } as Set
        String defaultTab = tabs[0].id

        // ---- Catégories de loot ----
        List<Map> loot = []
        File lootFile = new File(content, 'loot.json')
        if (lootFile.isFile()) {
            def data = parse(lootFile, 'content/loot.json')
            (data instanceof List ? data : []).eachWithIndex { cat, i ->
                if (!(cat instanceof Map) || !(cat.id instanceof String) || !(cat.id ==~ ID) || loot.any { it.id == cat.id }) {
                    errors << "content/loot.json (catégorie n°${i + 1}) : \"id\" invalide ou en double (seulement a-z, 0-9 et _)."
                    return
                }
                loot << [id: cat.id, name: cat.name instanceof String && cat.name.trim() ? cat.name.trim() : cat.id]
            }
        }
        lootIds = loot.collect { it.id as String } as Set

        // ---- Items ----
        File itemsDir = new File(content, 'items')
        List<Map> index = []
        File[] jsonFiles = itemsDir.isDirectory() ? itemsDir.listFiles({ File f -> f.name.endsWith('.json') } as FileFilter) : new File[0]
        jsonFiles.sort { it.name }.each { File json ->
            String id = json.name[0..<-'.json'.length()]
            String where = "content/items/${json.name}"
            if (!(id ==~ ID)) {
                errors << "${where} : le nom du fichier doit contenir seulement a-z, 0-9 et _ (40 caractères max)."
                return
            }
            def data = parse(json, where)
            if (data == null) return
            if (!(data instanceof Map)) {
                errors << "${where} : le fichier doit contenir un objet { ... }."
                return
            }
            Map item = readItem(id, data as Map, where, tabIds, defaultTab)
            File bbmodel = new File(itemsDir, "${id}.bbmodel")
            if (bbmodel.isFile()) {
                // keepDisplay : garder l'affichage réglé dans Blockbench (armes) au lieu du cadrage automatique.
                BbModel model = readModel(bbmodel, "content/items/${id}.bbmodel", false, (data as Map).keepDisplay == true)
                if (model == null || item == null) return
                writeTextures(model, out, modId, 'item', id)
                Map itemModel = model.model("${modId}:item/${id}", null) as Map
                // translucide : verre à travers lequel on voit (sinon chaque pixel est plein ou vide).
                if ((data as Map).translucide == true) itemModel.render_type = 'minecraft:translucent'
                // motifs : un modèle de plus par motif, <id>_<motif>.bbmodel (pastilles pressées, choisi par la propriété « motif »).
                List motifs = (data as Map).motifs instanceof List ? (data as Map).motifs as List : []
                motifs.eachWithIndex { motif, int i ->
                    String autre = "${id}_${motif}"
                    BbModel m = readModel(new File(itemsDir, "${autre}.bbmodel"), "content/items/${autre}.bbmodel", false, false)
                    if (m == null) return
                    writeTextures(m, out, modId, 'item', autre)
                    write(new File(out, "assets/${modId}/models/item/${autre}.json"), m.model("${modId}:item/${autre}", null))
                    itemModel.overrides = (itemModel.overrides ?: []) + [[predicate: [("${modId}:motif".toString()): i + 1], model: "${modId}:item/${autre}".toString()]]
                }
                if (item.lumiere) {
                    // Lumière portable : le modèle allumé, <id>_allume.bbmodel, choisi par la propriété « allume ».
                    String autre = "${id}_allume"
                    BbModel m = readModel(new File(itemsDir, "${autre}.bbmodel"), "content/items/${autre}.bbmodel", false, (data as Map).keepDisplay == true)
                    if (m == null) return
                    writeTextures(m, out, modId, 'item', autre)
                    write(new File(out, "assets/${modId}/models/item/${autre}.json"), m.model("${modId}:item/${autre}", null))
                    itemModel.overrides = (itemModel.overrides ?: []) + [[predicate: [("${modId}:allume".toString()): 1], model: "${modId}:item/${autre}".toString()]]
                }
                write(new File(out, "assets/${modId}/models/item/${id}.json"), itemModel)
                item.model = true
                index << item
                return
            }
            File png = new File(itemsDir, "${id}.png")
            if (!checkImage(png, "content/items/${id}.png") || item == null) return

            File texture = new File(out, "assets/${modId}/textures/item/${id}.png")
            texture.parentFile.mkdirs()
            Files.copy(png.toPath(), texture.toPath(), StandardCopyOption.REPLACE_EXISTING)
            boolean handheld = item.type in TOOL_TYPES || item.handheld
            write(new File(out, "assets/${modId}/models/item/${id}.json"), [
                    parent  : handheld ? 'minecraft:item/handheld' : 'minecraft:item/generated',
                    textures: [layer0: "${modId}:item/${id}".toString()]
            ])
            index << item
        }

        // ---- Blocs ----
        File blocksDir = new File(content, 'blocks')
        List<Map> blocks = []
        File[] blockFiles = blocksDir.isDirectory() ? blocksDir.listFiles({ File f -> f.name.endsWith('.json') } as FileFilter) : new File[0]
        Set<String> itemIds = index.collect { it.id as String } as Set
        // Cuisson au grill : l'item cuit doit exister (item de content/items, ou id Minecraft avec « : »).
        index.each { Map it ->
            String res = it.cuisson?.resultat
            if (res && !res.contains(':') && !(res in itemIds)) {
                errors << "content/items/${it.id}.json : \"cuisson.resultat\" : l'item « ${res} » n'existe pas dans content/items."
            }
        }
        // Blocs qui s'ouvrent (coffre-fort...) : "ouvert" dans le bloc fermé = l'identifiant du bloc ouvert.
        // Clic droit = la porte (groupe « porte » du modèle) pivote, et le bloc passe de l'un à l'autre.
        // "code": true -> il faut taper un code (pavé numérique) pour l'ouvrir.
        Map<String, String> openOf = [:]
        Set<String> withCode = [] as Set
        Set<String> noStorage = [] as Set
        Set<String> locked = [] as Set
        Set<String> enigmes = [] as Set
        blockFiles.each { File json ->
            try {
                def d = new JsonSlurper().parse(json, 'UTF-8')
                if (d instanceof Map && d.ouvert instanceof String && (d.ouvert as String).trim()) {
                    openOf[json.name[0..<-'.json'.length()]] = (d.ouvert as String).trim()
                    if (d.code == true) withCode << json.name[0..<-'.json'.length()]
                    // "rangement": false -> la porte s'ouvre et se ferme, mais on ne peut rien y ranger.
                    if (d.rangement == false) noStorage << json.name[0..<-'.json'.length()]
                    // "verrouille": true -> clic droit sans effet (coffre délabré, bloqué) : la porte ne s'ouvre pas.
                    if (d.verrouille == true) locked << json.name[0..<-'.json'.length()]
                    // "enigme": true -> coffre énigme : code écrit sur un cadre photo relié, loot réglé dans Systèmes › Loot.
                    if (d.enigme == true) enigmes << json.name[0..<-'.json'.length()]
                }
            } catch (Exception ignored) {}   // l'erreur sera signalée plus bas
        }
        Map<String, String> closedOf = openOf.collectEntries { k, v -> [v, k] }
        Map<String, BbModel> doorModels = [:]
        blockFiles.sort { it.name }.each { File json ->
            String id = json.name[0..<-'.json'.length()]
            String where = "content/blocks/${json.name}"
            if (!(id ==~ ID)) {
                errors << "${where} : le nom du fichier doit contenir seulement a-z, 0-9 et _ (40 caractères max)."
                return
            }
            if (id in itemIds) {
                errors << "${where} : un item s'appelle déjà « ${id} » (un bloc et un item ne peuvent pas avoir le même identifiant)."
                return
            }
            def data = parse(json, where)
            if (data == null) return
            if (!(data instanceof Map)) {
                errors << "${where} : le fichier doit contenir un objet { ... }."
                return
            }
            Map block = readBlock(id, data as Map, where, tabIds, defaultTab)
            File bbmodel = new File(blocksDir, "${id}.bbmodel")
            if (!bbmodel.isFile()) {
                errors << "content/blocks/${id}.bbmodel : modèle Blockbench introuvable."
                return
            }
            boolean opening = id in openOf || id in closedOf
            // Bloc de plus de 32 px de haut (casier...) : deux blocs, voir BbModel.tall. Pas pour les blocs qui s'ouvrent.
            BbModel model = readModel(bbmodel, "content/blocks/${id}.bbmodel", true, true, !opening)
            if (model == null || block == null) return

            if (opening && model.doorPivot == null) {
                errors << "content/blocks/${id}.bbmodel : pour s'ouvrir, le modèle doit avoir un groupe « porte » (les cubes qui pivotent, avec l'origine du groupe sur la charnière) ou un groupe « tiroir » (les cubes qui glissent)."
                return
            }

            if (model.libre && !block.echelle) {
                errors << "content/blocks/${id}.bbmodel : \"rotations_libres\" demande \"echelle\" dans le .json."
                return
            }
            writeTextures(model, out, modId, 'block', id)
            if (opening) {
                // La porte est dessinée à part (elle pivote) : le modèle du bloc n'a que le reste, l'item garde tout.
                doorModels[id] = model
                write(new File(out, "assets/${modId}/models/block/${id}.json"), model.bodyModel("${modId}:block/${id}", 'minecraft:block/block'))
                write(new File(out, "assets/${modId}/models/block/porte/${id}.json"), model.doorModel("${modId}:block/${id}"))
                Map itemModel = model.model("${modId}:block/${id}", 'minecraft:block/block')
                if (model.max[1] > 16.01) {
                    // Coffre de deux blocs de haut : réduit dans l'inventaire et en main pour tenir dans une case.
                    itemModel.display = [gui                 : [rotation: [30, 225, 0], translation: [0, -3, 0], scale: [0.4, 0.4, 0.4]],
                                         ground              : [rotation: [0, 0, 0], translation: [0, 2, 0], scale: [0.2, 0.2, 0.2]],
                                         fixed               : [rotation: [0, 0, 0], translation: [0, -4, 0], scale: [0.35, 0.35, 0.35]],
                                         thirdperson_righthand: [rotation: [75, 45, 0], translation: [0, 1, 0], scale: [0.25, 0.25, 0.25]],
                                         firstperson_righthand: [rotation: [0, 45, 0], translation: [0, -2, 0], scale: [0.25, 0.25, 0.25]],
                                         firstperson_lefthand : [rotation: [0, 225, 0], translation: [0, -2, 0], scale: [0.25, 0.25, 0.25]]]
                }
                write(new File(out, "assets/${modId}/models/item/${id}.json"), itemModel)
            } else if (block.labo) {
                // Machine du labo : ses pièces mobiles sont des modèles à part (dessinées par LaboRenderer), l'item garde tout sauf ses options.
                List options = (data.options instanceof List ? data.options as List : []).findAll { it in model.mobiles.keySet() }
                write(new File(out, "assets/${modId}/models/block/${id}.json"), model.modelWithoutMobiles(model.mobiles.keySet(), "${modId}:block/${id}", 'minecraft:block/block'))
                model.mobiles.keySet().each { String nom ->
                    write(new File(out, "assets/${modId}/models/block/mobile/${id}_${nom}.json"), model.mobileModel(nom, "${modId}:block/${id}"))
                }
                write(new File(out, "assets/${modId}/models/item/${id}.json"), model.modelWithoutMobiles(options, "${modId}:block/${id}", 'minecraft:block/block'))
                block.mobiles = model.mobiles.collectEntries { String nom, Map m -> [nom, m.pivot] }
            } else if (block.ambiance) {
                // Bloc animé (tables de craft, forges) : ses pièces mobiles sont des modèles à part (dessinées par AmbianceRenderer), l'item garde tout.
                Map pieces = (block.ambiance as Map).mobiles as Map
                Set<String> groupes = model.mobiles.keySet()
                if (model.tall || block.echelle) errors << "content/blocks/${id}.json : \"ambiance\" : pas pour un bloc agrandi ni un modèle de plus de 32 px de haut."
                if (pieces.keySet() != groupes) errors << "content/blocks/${id}.json : \"ambiance.mobiles\" (${pieces.keySet().join(', ')}) ne correspond pas aux groupes « mobile_... » du modèle (${groupes.join(', ')})."
                write(new File(out, "assets/${modId}/models/block/${id}.json"), model.modelWithoutMobiles(groupes, "${modId}:block/${id}", 'minecraft:block/block'))
                groupes.each { String nom ->
                    write(new File(out, "assets/${modId}/models/block/mobile/${id}_${nom}.json"), model.mobileModel(nom, "${modId}:block/${id}"))
                    if (pieces[nom]) (pieces[nom] as Map).pivot = model.mobiles[nom].pivot
                }
                write(new File(out, "assets/${modId}/models/item/${id}.json"), model.model("${modId}:block/${id}", 'minecraft:block/block'))
            } else if (block.ouvrants) {
                // Épave : chaque pièce qui s'ouvre (groupe « mobile_<pièce> ») est un modèle à part, l'item garde tout.
                Map pieces = block.ouvrants as Map
                Set<String> groupes = model.mobiles.keySet()
                if (!block.echelle) errors << "content/blocks/${id}.json : \"ouvrants\" demande aussi \"echelle\"."
                if (pieces.keySet() != groupes) errors << "content/blocks/${id}.json : \"ouvrants\" (${pieces.keySet().join(', ')}) ne correspond pas aux groupes « mobile_... » du modèle (${groupes.join(', ')})."
                write(new File(out, "assets/${modId}/models/block/${id}.json"), model.modelWithoutMobiles(groupes, "${modId}:block/${id}", 'minecraft:block/block'))
                groupes.each { String nom ->
                    write(new File(out, "assets/${modId}/models/block/mobile/${id}_${nom}.json"), model.mobileModel(nom, "${modId}:block/${id}"))
                    if (pieces[nom]) (pieces[nom] as Map).pivot = model.mobiles[nom].pivot
                }
                write(new File(out, "assets/${modId}/models/item/${id}.json"), model.model("${modId}:block/${id}", 'minecraft:block/block'))
            } else if (block.casino) {
                // Table de casino : la roue ou le rotor (groupe « mobile_... ») tourne, dessiné par CasinoRenderer. L'item garde tout.
                if (!block.echelle) errors << "content/blocks/${id}.json : \"casino\" demande aussi \"echelle\"."
                Set<String> groupes = model.mobiles.keySet()
                write(new File(out, "assets/${modId}/models/block/${id}.json"), model.modelWithoutMobiles(groupes, "${modId}:block/${id}", 'minecraft:block/block'))
                groupes.each { String nom ->
                    write(new File(out, "assets/${modId}/models/block/mobile/${id}_${nom}.json"), model.mobileModel(nom, "${modId}:block/${id}"))
                }
                write(new File(out, "assets/${modId}/models/item/${id}.json"), model.model("${modId}:block/${id}", 'minecraft:block/block'))
            } else if (model.tall) {
                // Le bloc du haut dessine tout le modèle ; le bloc du bas n'affiche rien. L'item garde le modèle recentré.
                write(new File(out, "assets/${modId}/models/block/${id}.json"), model.model("${modId}:block/${id}", 'minecraft:block/block'))
                write(new File(out, "assets/${modId}/models/block/${id}_bas.json"), [textures: [particle: "${modId}:block/${id}_0".toString()]])
                BbModel centered = readModel(bbmodel, "content/blocks/${id}.bbmodel", true, true, false)
                if (centered != null) write(new File(out, "assets/${modId}/models/item/${id}.json"), centered.model("${modId}:block/${id}", 'minecraft:block/block'))
            } else {
                write(new File(out, "assets/${modId}/models/block/${id}.json"), model.model("${modId}:block/${id}", 'minecraft:block/block'))
                File itemFile = new File(blocksDir, "${id}_objet.bbmodel")
                BbModel held = itemFile.isFile() ? readModel(itemFile, "content/blocks/${itemFile.name}", false, true) : null
                if (held != null) {
                    // <id>_objet.bbmodel : autre modèle dans l'inventaire et en main (livre fermé, posé ouvert).
                    writeTextures(held, out, modId, 'item', "${id}_objet")
                    write(new File(out, "assets/${modId}/models/item/${id}.json"), held.model("${modId}:item/${id}_objet", null))
                } else {
                    write(new File(out, "assets/${modId}/models/item/${id}.json"), [parent: "${modId}:block/${id}".toString()])
                }
            }
            if (block.surfaces) {
                // Champignon, plante : posable au sol, au mur et au plafond.
                writeSurfaces(model, block, bbmodel, out, modId, id)
                blocks << block
                return
            }
            Map variants = [:]
            if (block.materiel || block.eau) {
                // Matériel de culture, machine à eau : <id>_eteinte.bbmodel = modèle à l'arrêt, s'il change.
                File arret = new File(bbmodel.parentFile, "${id}_eteinte.bbmodel")
                BbModel off = arret.isFile() ? readModel(arret, "content/blocks/${arret.name}", true, true, false) : null
                if (off != null) {
                    writeTextures(off, out, modId, 'block', "${id}_eteinte")
                    write(new File(out, "assets/${modId}/models/block/${id}_eteinte.json"), off.model("${modId}:block/${id}_eteinte", 'minecraft:block/block'))
                }
                ['north': 0, 'east': 90, 'south': 180, 'west': 270].each { facing, y ->
                    [true, false].each { lit ->
                        Map v = [model: "${modId}:block/${id}${!lit && off != null ? '_eteinte' : ''}".toString()]
                        if (y) v.y = y
                        variants["facing=${facing},lit=${lit}".toString()] = v
                    }
                }
            } else ['north': 0, 'east': 90, 'south': 180, 'west': 270].each { facing, y ->
                (model.tall ? [true, false] : [null]).each { haut ->
                    Map v = [model: "${modId}:block/${id}${haut == false ? '_bas' : ''}".toString()]
                    if (y) v.y = y
                    variants["facing=${facing}${haut == null ? '' : ",haut=${haut}"}".toString()] = v
                }
            }
            if (block.cadre) variants = cadreVariants(bbmodel, out, modId, id)
            if (block.drapeau) variants = drapeauVariants(bbmodel, out, modId, id)
            if (block.digicode) variants = digicodeVariants(bbmodel, out, modId, id)
            if (block.porte) variants = porteVariants(model, bbmodel, out, modId, id)
            if (block.trappe) variants = trappeVariants(model, out, modId, id)
            write(new File(out, "assets/${modId}/blockstates/${id}.json"), [variants: variants])
            write(new File(out, "data/${modId}/loot_table/blocks/${id}.json"), [
                    type  : 'minecraft:block',
                    pools : [[rolls     : 1,
                              // Un bloc ouvert redonne le bloc fermé quand on le casse.
                              // Générateur allumé / en panne : redonne le générateur éteint.
                              entries   : [[type: 'minecraft:item', name: "${modId}:${closedOf[id] ?: (block.allume ? block.bascule : block.generateur ? block.generateur.eteint : block.composants ? block.composants.arret : (block.imprimante ? block.imprimante.vide : (block.carburant?.ferme ?: id)))}".toString()]],
                              // Bloc haut : seul le bloc du bas redonne l'item.
                              conditions: [[condition: 'minecraft:survives_explosion']] + (model.tall ? [[
                                      condition: 'minecraft:block_state_property', block: "${modId}:${id}".toString(),
                                      properties: [haut: 'false']]] : block.porte ? [[
                                      condition: 'minecraft:block_state_property', block: "${modId}:${id}".toString(),
                                      properties: [half: 'lower']]] : [])]],
                    random_sequence: "${modId}:blocks/${id}".toString()])
            // Forme pour les collisions et le contour de sélection : limitée à un bloc.
            block.shape = (0..2).collect { Math.max(0d, Math.min(16d, model.min[it])) } + (0..2).collect { Math.max(0d, Math.min(16d, model.max[it])) }
            if ((0..2).any { block.shape[it + 3] - block.shape[it] < 0.5 }) block.shape = [0d, 0d, 0d, 16d, 16d, 16d]
            // Hitbox précise : suit les cubes du modèle (forme en L, pieds de table...) au lieu d'une seule boîte.
            // Elle suit aussi ce qui dépasse sur les côtés (plan de travail sur 1,5 bloc...) et jusqu'à un bloc au-dessus.
            // (Bloc agrandi ou large : calculée plus bas, case par case.)
            boolean geant = block.echelle || data.morceaux == true
            block.boxes = geant ? null : model.hitboxes(0d, opening && model.max[1] > 16.01 ? 16 : 32)
            if (!block.boxes) block.boxes = [block.shape]
            if (opening && model.max[1] > 16.01) {
                // Coffre qui s'ouvre et fait deux blocs de haut (modèle de 0 à 32 px) : un bloc invisible au-dessus porte la hitbox du haut.
                block.boxesHaut = model.hitboxes(-16d) ?: [[0d, 0d, 0d, 16d, 16d, 16d]]
            }
            if (geant) {
                // Bloc agrandi, ou large ("morceaux": true, taille normale) : la hitbox suit le modèle agrandi (autour du milieu du bloc, posé au sol), dans la limite de -16..32 px.
                if (opening || model.tall) errors << "content/blocks/${id}.json : \"echelle\" (ou \"morceaux\") : pas pour un bloc qui s'ouvre (porte) ni un modèle de plus de 32 px de haut."
                double k = (block.echelle ?: 1) as double
                def sx = { int i, def v -> i == 1 ? (v as double) * k : 8 + ((v as double) - 8) * k }
                model.elements.each { Map el ->
                    el.from = (0..2).collect { sx(it, el.from[it]) }
                    el.to = (0..2).collect { sx(it, el.to[it]) }
                    if (el.rotation) (el.rotation as Map).origin = (0..2).collect { sx(it, (el.rotation as Map).origin[it]) }
                }
                // Hitbox sur mesure, case par case : le bloc posé garde sa case, les autres cases deviennent des morceaux
                // invisibles (GiantPartBlock, 3 blocs de chaque côté, 3 au-dessus au plus).
                GiantHitbox giant = new GiantHitbox(model.solidElements())
                block.boxes = giant.main ?: [[0d, 0d, 0d, 16d, 2d, 16d]]
                // Case entièrement pleine : Minecraft éclairerait tout le modèle avec les blocs voisins (dessous des formes tout noir).
                if (giant.main == [[0d, 0d, 0d, 16d, 16d, 16d]]) block.boxes = [[0d, 0d, 0d, 16d, 15.9d, 16d]]
                block.parties = giant.parties
                if (block.ouvrants) {
                    // Hitbox à part pour la caisse et pour chaque pièce, fermée et ouverte (pivot en pixels du modèle, pas agrandi).
                    block.caisse = GiantHitbox.cases(model.solidElements(null), null)
                    (block.ouvrants as Map).each { String nom, Map o ->
                        if (!model.mobiles[nom]) return
                        List<Map> cubes = model.solidElements(nom)
                        o.ferme = GiantHitbox.cases(cubes, null)
                        o.ouvert = GiantHitbox.cases(cubes, [axis: o.axe, angle: o.angle, origin: (0..2).collect { sx(it, o.pivot[it]) }])
                    }
                }
            }
            if (model.tall) {
                // boxes = bloc du bas, boxesHaut = bloc du haut (le modèle est posé de -16 à 32 dans le bloc du haut).
                block.tall = true
                if (block.carburant)
                    errors << "content/blocks/${id}.bbmodel : plus de 32 px de haut : une source de carburant doit tenir dans 32 px (pour plus grand : \"echelle\")."
                block.boxesHaut = block.boxes
                block.boxes = model.hitboxes(16d) ?: [[0d, 0d, 0d, 16d, 16d, 16d]]
                if (!block.boxesHaut) block.boxesHaut = [[0d, 0d, 0d, 16d, 1d, 16d]]
            }
            blocks << block
        }

        // Relie chaque bloc fermé à son bloc ouvert (angles et charnière de la porte pour l'animation).
        Set<String> blockIds = blockFiles.collect { it.name[0..<-'.json'.length()] } as Set
        blocks.findAll { it.amenager }.each { Map tente ->
            (tente.amenager as List).collectMany { ((it as Map).accepte ?: []) as List }.unique().each {
                if (!(it as String).contains(':') && !(it in blockIds)) errors << "content/blocks/${tente.id}.json : \"amenager\" : le bloc « ${it} » n'existe pas dans content/blocks.".toString()
            }
        }
        openOf.each { String closed, String open ->
            String where = "content/blocks/${closed}.json"
            if (open == closed || !(open in blockIds)) {
                errors << "${where} : \"ouvert\" : le bloc « ${open} » n'existe pas dans content/blocks."
                return
            }
            if (open in openOf) {
                errors << "${where} : \"ouvert\" : le bloc ouvert « ${open} » ne peut pas lui-même avoir \"ouvert\"."
                return
            }
            if (closedOf[open] != closed) {
                errors << "${where} : \"ouvert\" : le bloc « ${open} » est déjà le bloc ouvert de « ${closedOf[open]} »."
                return
            }
            Map c = blocks.find { it.id == closed }, o = blocks.find { it.id == open }
            BbModel mc = doorModels[closed], mo = doorModels[open]
            if (c == null || o == null || mc == null || mo == null) return   // erreur déjà signalée
            boolean enigme = closed in enigmes
            boolean code = enigme || closed in withCode
            boolean storage = !(closed in noStorage)
            boolean isLocked = closed in locked
            if (mc.drawer != mo.drawer) {
                errors << "${where} : les blocs fermé et ouvert doivent avoir tous les deux un groupe « tiroir », ou tous les deux un groupe « porte »."
                return
            }
            if (mc.drawer) {
                // Tiroir : il glisse de l'origine du groupe « tiroir » du bloc fermé à celle du bloc ouvert.
                // "angle" = 0 (fermé) ou 1 (ouvert), "slide" = le déplacement complet, en pixels.
                List slide = (0..2).collect { (mo.doorPivot[it] - mc.doorPivot[it]) as double }
                c.door = [open: false, partner: open, model: "${modId}:block/porte/${closed}".toString(),
                          pivot: mc.doorPivot as List, angle: 0d, partnerAngle: 1d, slide: slide, code: code, storage: storage, locked: isLocked, enigme: enigme]
                o.door = [open: true, partner: closed, model: "${modId}:block/porte/${open}".toString(),
                          pivot: mo.doorPivot as List, angle: 1d, partnerAngle: 0d, slide: slide, code: code, storage: storage, locked: isLocked, enigme: enigme]
                return
            }
            c.door = [open: false, partner: open, model: "${modId}:block/porte/${closed}".toString(),
                      pivot: mc.doorPivot as List, angle: mc.doorAngle, partnerAngle: mo.doorAngle, code: code, storage: storage, locked: isLocked, enigme: enigme]
            o.door = [open: true, partner: closed, model: "${modId}:block/porte/${open}".toString(),
                      pivot: mo.doorPivot as List, angle: mo.doorAngle, partnerAngle: mc.doorAngle, code: code, storage: storage, locked: isLocked, enigme: enigme]
        }

        // Échanges "poser" / "retirer" et états du générateur : le bloc cible doit exister.
        blocks.each { Map b ->
            (b.generateur as Map)?.each { k, String target ->
                if (!blocks.any { it.id == target }) errors << "content/blocks/${b.id}.json : \"generateur.${k}\" : le bloc « ${target} » n'existe pas."
            }
            (b.composants as Map)?.each { k, String target ->
                if (!blocks.any { it.id == target }) errors << "content/blocks/${b.id}.json : \"composants.${k}\" : le bloc « ${target} » n'existe pas."
            }
            ['ferme', 'ouvert'].each { String k ->
                String target = (b.carburant as Map)?.get(k)
                if (target && !blocks.any { it.id == target }) errors << "content/blocks/${b.id}.json : \"carburant.${k}\" : le bloc « ${target} » n'existe pas."
            }
            (b.imprimante as Map)?.each { k, String target ->
                if (!blocks.any { it.id == target }) errors << "content/blocks/${b.id}.json : \"imprimante.${k}\" : le bloc « ${target} » n'existe pas."
            }
            if (b.bascule && !blocks.any { it.id == b.bascule }) errors << "content/blocks/${b.id}.json : \"bascule\" : le bloc « ${b.bascule} » n'existe pas."
            ['poser', 'retirer'].each { String k ->
                (b[k] as List)?.each { Map m ->
                    String target = m.bloc
                    if (!blocks.any { it.id == target }) errors << "content/blocks/${b.id}.json : \"${k}.bloc\" : le bloc « ${target} » n'existe pas."
                }
            }
        }

        // ---- Tenues (portées dans les emplacements d'armure) ----
        List<Map> outfits = generateOutfits(content, out, modId, tabIds, defaultTab, itemIds + (blocks.collect { it.id as String } as Set))

        // ---- Plats en cuisson : content/cuisson/<plat>_marmite|_poele.bbmodel = le contenu seul, dessiné dans la marmite ou la poêle ----
        List<String> cuisson = []
        File cuissonDir = new File(content, 'cuisson')
        File[] cuissonFiles = cuissonDir.isDirectory() ? cuissonDir.listFiles({ File f -> f.name.endsWith('.bbmodel') } as FileFilter) : new File[0]
        cuissonFiles.sort { it.name }.each { File f ->
            String id = f.name[0..<-'.bbmodel'.length()]
            if (!(id ==~ /[a-z0-9_]{1,60}/)) {
                errors << "content/cuisson/${f.name} : le nom doit contenir seulement a-z, 0-9 et _."
                return
            }
            BbModel model = readModel(f, "content/cuisson/${f.name}", true, true, false)
            if (model == null) return
            writeTextures(model, out, modId, 'block', "cuisson/${id}")
            write(new File(out, "assets/${modId}/models/cuisson/${id}.json"), model.model("${modId}:block/cuisson/${id}", null))
            cuisson << id
        }

        // ---- Plantes cultivées : content/cultures/<plante>_<étape>_<état>.bbmodel, dessinées dans les bacs (voir fr.pandoramc.agriculture) ----
        List<String> cultures = []
        File culturesDir = new File(content, 'cultures')
        File[] culturesFiles = culturesDir.isDirectory() ? culturesDir.listFiles({ File f -> f.name.endsWith('.bbmodel') } as FileFilter) : new File[0]
        culturesFiles.sort { it.name }.each { File f ->
            String id = f.name[0..<-'.bbmodel'.length()]
            BbModel model = readModel(f, "content/cultures/${f.name}", true, true, false)
            if (model == null) return
            writeTextures(model, out, modId, 'block', "culture/${id}")
            write(new File(out, "assets/${modId}/models/culture/${id}.json"), model.model("${modId}:block/culture/${id}", 'minecraft:block/block'))
            cultures << id
        }

        Map cadres = readCadres(content, out, modId)
        if (!cadres.modeles && blocks.any { it.cadre }) errors << 'content/cadres : aucun modèle de cadre photo.'

        if (errors) {
            throw new GradleException("Le contenu PandoraMC contient des erreurs :\n - " + errors.join('\n - '))
        }

        write(new File(out, 'fr/pandoramc/content/tabs.json'), tabs)
        write(new File(out, 'fr/pandoramc/content/items.json'), index)
        write(new File(out, 'fr/pandoramc/content/blocks.json'), blocks)
        write(new File(out, 'fr/pandoramc/content/loot.json'), loot)
        write(new File(out, 'fr/pandoramc/content/outfits.json'), outfits)
        write(new File(out, 'fr/pandoramc/content/cuisson.json'), cuisson)
        write(new File(out, 'fr/pandoramc/content/cultures.json'), cultures)
        write(new File(out, 'fr/pandoramc/content/cadres.json'), cadres)
        logger.lifecycle("PandoraMC : ${index.size()} item(s), ${blocks.size()} bloc(s) et ${outfits.size()} tenue(s) dans ${tabs.size()} dossier(s).")
    }

    /** Suffixe de l'id et nom par défaut de chaque pièce d'une tenue. */
    static final Map<String, List<String>> OUTFIT_PIECES = [
            head : ['tete', 'couvre-chef'], chest: ['haut', 'haut'],
            legs : ['bas', 'bas'], feet: ['chaussures', 'chaussures']]

    /**
     * content/outfits/<id>.json + <id>.bbmodel -> une tenue découpée en pièces (tête, haut, bas, chaussures),
     * chacune étant un item "pandoramc:<id>_<pièce>" qu'on met dans l'emplacement d'armure correspondant.
     */
    protected List<Map> generateOutfits(File content, File out, String modId, Set<String> tabIds, String defaultTab, Set<String> taken) {
        File dir = new File(content, 'outfits')
        List<Map> outfits = []
        File[] files = dir.isDirectory() ? dir.listFiles({ File f -> f.name.endsWith('.json') } as FileFilter) : new File[0]
        String outfitTab = 'tenues' in tabIds ? 'tenues' : defaultTab
        files.sort { it.name }.each { File json ->
            String id = json.name[0..<-'.json'.length()]
            String where = "content/outfits/${json.name}"
            if (!(id ==~ /[a-z0-9_]{1,28}/)) {
                errors << "${where} : le nom du fichier doit contenir seulement a-z, 0-9 et _ (28 caractères max)."
                return
            }
            def data = parse(json, where)
            if (data == null) return
            if (!(data instanceof Map)) {
                errors << "${where} : le fichier doit contenir un objet { ... }."
                return
            }
            Map d = data as Map
            int before = errors.size()
            String name = d.name instanceof String ? (d.name as String).trim() : ''
            if (!name) errors << "${where} : \"name\" (le nom affiché) est obligatoire."
            String tab = d.tab ?: outfitTab
            if (!(tab in tabIds)) errors << "${where} : le dossier \"${tab}\" n'existe pas dans content/tabs.json."
            double[] origin = null
            if (d.origin != null) {
                if (d.origin instanceof List && (d.origin as List).size() == 3 && (d.origin as List).every { it instanceof Number }) {
                    origin = (d.origin as List).collect { (it as Number).doubleValue() } as double[]
                } else errors << "${where} : \"origin\" doit être [x, y, z]."
            }
            Map names = d.pieces instanceof Map ? d.pieces as Map : [:]
            // "equipement" : accessoire porté dans une case d'équipement (gilet pare-balles, collier...), une seule pièce.
            String equip = d.equipement instanceof String ? d.equipement as String : null
            if (equip != null && !(equip in EQUIPMENTS)) {
                errors << "${where} : \"equipement\" doit être ${EQUIPMENTS.join(', ')}."
            }
            // Un sac porté ouvre des places dans l'inventaire, comme les sacs de content/items.
            def places = equip == 'sac' ? number(d.places, 2, 0, 8, true, "${where} : \"places\" (places du sac)") : null
            // Emplacements réservés à une sorte d'items : {"type": "soins", "places": 2}.
            Map reserve = null
            if (d.reserve != null) {
                Map r = d.reserve instanceof Map ? d.reserve as Map : [:]
                if (!(equip in ['sac', 'collier', 'gilet']) || !(r.type in RESERVES)) {
                    errors << "${where} : \"reserve\" va sur un sac, un collier ou un gilet, avec \"type\" : ${RESERVES.join(', ')}."
                } else {
                    reserve = [type: r.type, places: number(r.places, 1, 1, 2, true, "${where} : \"places\" de \"reserve\"")]
                }
            }
            // Protection : un nombre, ou un nombre par pièce ({"chest": 1, "legs": 0.5}) ; sinon la toute petite armure d'un vêtement.
            Map armures = [:]
            Outfit.SLOTS.each { slot ->
                def valeur = d.armure instanceof Map ? (d.armure as Map)[slot] : d.armure
                armures[slot] = number(valeur, equip ? 0 : ARMURE_VETEMENT[slot], 0, 20, false, "${where} : \"armure\"")
            }
            def pareBalles = number(d.pare_balles, 0, 0, 90, true, "${where} : \"pare_balles\" (en %)")
            // "matiere" : de quoi la pièce est faite, donc ce qu'elle arrête le mieux ; "protection" : des % imposés, par type de dégâts.
            String matiere = d.matiere ?: 'tissu'
            if (!(matiere in MATIERES.keySet())) errors << "${where} : \"matiere\" doit être ${MATIERES.keySet().join(', ')}."
            Map imposes = d.protection instanceof Map ? d.protection as Map : [:]
            imposes.each { type, valeur ->
                if (!(type in DEGATS)) errors << "${where} : \"protection\" ne connaît que ${DEGATS.join(', ')}."
                else number(valeur, 0, 0, 95, true, "${where} : \"protection.${type}\" (en %)")
            }
            if (errors.size() != before) return
            String forced = d.piece instanceof String ? d.piece as String : (equip ? 'chest' : null)
            if (forced != null && !(forced in Outfit.SLOTS)) errors << "${where} : \"piece\" doit être head, chest, legs ou feet."
            File bbmodel = new File(dir, "${id}.bbmodel")
            if (!bbmodel.isFile()) {
                errors << "content/outfits/${id}.bbmodel : modèle Blockbench introuvable."
                return
            }
            def model = parse(bbmodel, "content/outfits/${id}.bbmodel")
            if (model == null || errors.size() != before) return
            Outfit outfit
            try {
                outfit = Outfit.read(model as Map, origin, forced, d.normales == 'modele')
                outfit.notes.unique().each { logger.lifecycle("content/outfits/${id}.bbmodel : ${it}") }
            } catch (Exception e) {
                errors << "content/outfits/${id}.bbmodel : ${e.message ?: e.toString()}"
                logger.info("Erreur de conversion", e)
                return
            }

            List<String> textures = []
            outfit.textures.eachWithIndex { byte[] png, int i ->
                File f = new File(out, "assets/${modId}/textures/outfit/${id}_${i}.png")
                f.parentFile.mkdirs()
                f.bytes = png
                textures << "${modId}:textures/outfit/${id}_${i}.png".toString()
            }
            Map geometry = [textures: textures, pieces: [:]]
            List<Map> pieces = []
            boolean single = outfit.pieces.size() == 1
            Outfit.SLOTS.each { slot ->
                if (!outfit.pieces.containsKey(slot)) return
                String item = forced ? id : "${id}_${OUTFIT_PIECES[slot][0]}".toString()
                if (item in taken) {
                    errors << "${where} : l'item « ${item} » existe déjà."
                    return
                }
                taken << item
                String pieceName = names[slot] instanceof String && (names[slot] as String).trim() ? (names[slot] as String).trim()
                        : (single ? name : "${name} (${OUTFIT_PIECES[slot][1]})".toString())
                geometry.pieces[slot] = [bounds: outfit.bounds(slot) as List, bones: outfit.pieces[slot]]
                Map piece = [slot: slot, item: item, name: pieceName, covers: equip ? [] : outfit.covers(slot),
                             protection: protection(slot, equip, armures[slot] as double, matiere, pareBalles as int, imposes),
                             dossier: dossier(slot, equip, armures[slot] as double, matiere, pareBalles as int)]
                if (equip) piece.equipement = equip
                if (places != null) piece.places = places
                if (reserve != null) piece.reserve = reserve
                pieces << piece
                write(new File(out, "assets/${modId}/models/item/${item}.json"), [
                        parent : 'minecraft:builtin/entity',
                        display: [
                                thirdperson_righthand: [rotation: [10, -45, 0], translation: [0, 2, 1], scale: [0.45, 0.45, 0.45]],
                                thirdperson_lefthand : [rotation: [10, -45, 0], translation: [0, 2, 1], scale: [0.45, 0.45, 0.45]],
                                firstperson_righthand: [rotation: [0, -30, 0], translation: [1, 2, 0], scale: [0.5, 0.5, 0.5]],
                                firstperson_lefthand : [rotation: [0, -30, 0], translation: [1, 2, 0], scale: [0.5, 0.5, 0.5]],
                                ground               : [translation: [0, 2, 0], scale: [0.4, 0.4, 0.4]],
                                head                 : [scale: [0.8, 0.8, 0.8]],
                                gui                  : [rotation: [15, -25, 0], scale: [1, 1, 1]],
                                fixed                : [scale: [1, 1, 1]]]])
            }
            // Compact (sans indentation) : la géométrie compte des milliers de faces.
            File geo = new File(out, "assets/${modId}/outfits/${id}.json")
            geo.parentFile.mkdirs()
            geo.setText(JsonOutput.toJson(geometry), 'UTF-8')
            outfits << [id: id, name: name, tab: tab,
                        description: d.description instanceof String ? d.description : '',
                        pieces: pieces]
        }
        return outfits
    }

    /** Points d'armure d'un vêtement qui n'a pas "armure" dans son fichier. */
    static final Map<String, Number> ARMURE_VETEMENT = [head: 0.25, chest: 0.5, legs: 0.5, feet: 0.25]

    /** Types de dégâts arrêtés par les vêtements (voir outfit/Degat.java). */
    static final List<String> DEGATS = ['balle', 'tranchant', 'contondant', 'morsure', 'griffure', 'chute']

    /** Ce que chaque matière arrête, en % par point d'armure : tranchant, contondant, morsure, griffure. */
    static final Map<String, List<Integer>> MATIERES = [
            tissu     : [6, 3, 6, 8],
            cuir      : [14, 6, 16, 18],
            rembourre : [8, 14, 14, 12],
            blindage  : [12, 8, 12, 13],
            pareballes: [8, 5, 8, 9],
            casque    : [9, 9, 10, 10]]

    /** Une pièce qui couvre peu (tête, pieds, mains) a moins de points d'armure qu'un haut pour la même solidité. */
    static double solidite(String slot, String equip, double armure) {
        if (equip in ['cagoule', 'montre'] || (!equip && slot in ['head', 'feet'])) return armure * 2
        return !equip && slot == 'legs' ? armure * 1.3 : armure
    }

    static Map protection(String slot, String equip, double armure, String matiere, int pareBalles, Map imposes) {
        double q = solidite(slot, equip, armure)
        List<Integer> coups = MATIERES[matiere]
        int chute = equip ? 0 : slot == 'feet' ? Math.round(q * 8) as int : slot == 'legs' ? Math.round(q * (matiere == 'rembourre' ? 6 : 3)) as int : 0
        List valeurs = [pareBalles] + coups.collect { Math.min(90, Math.round(q * it) as int) } + [Math.min(90, chute)]
        Map out = [armure: armure]
        DEGATS.eachWithIndex { type, i -> out[type] = imposes.containsKey(type) ? imposes[type] : valeurs[i] }
        return out
    }

    /** Dossier de départ de la pièce dans Systèmes › Vêtements (voir outfit/Tenues.java). */
    static String dossier(String slot, String equip, double armure, String matiere, int pareBalles) {
        if (equip == 'gilet') return pareBalles >= 20 ? 'gilets_balles' : matiere == 'blindage' ? 'armures' : 'gilets'
        if (equip) return [sac: 'sacs', collier: 'colliers', cagoule: 'cagoules', montre: 'gants'][equip]
        if (matiere == 'casque') return 'casques'
        if (matiere in ['blindage', 'pareballes']) return 'armures'
        if (slot == 'feet') return 'chaussures'
        if (slot == 'head') return 'chapeaux'
        return matiere == 'rembourre' ? 'rembourres' : matiere == 'cuir' ? 'cuirs' : slot == 'chest' ? 'hauts' : 'bas'
    }

    static final List<String> FORMATS_PHOTO = ['paysage', 'portrait', 'carre']
    /** Autres supports d'un code d'énigme ("indice") : images dans content/photos/<support>, modèles content/cadres/indice_<support>_<mur|pose>. */
    static final List<String> SUPPORTS_INDICE = ['postit', 'note', 'ardoise', 'graffiti']

    /**
     * Cadres photo tirés au hasard à la pose (voir fr.pandoramc.cadre) :
     * content/photos/<format>/<photo>.png et content/cadres/<style>_<format>_<mur|pose>.bbmodel.
     * Dans un modèle de cadre, la 2e texture est la photo d'exemple : le jeu la remplace par la photo tirée.
     */
    protected Map readCadres(File content, File out, String modId) {
        Map photos = [:], modeles = [:]
        (FORMATS_PHOTO + SUPPORTS_INDICE).each { String format ->
            List<String> noms = []
            File dir = new File(content, "photos/${format}")
            File[] images = dir.isDirectory() ? dir.listFiles({ File f -> f.name.toLowerCase().endsWith('.png') } as FileFilter) : new File[0]
            images.sort { it.name }.each { File f ->
                String nom = f.name[0..<-4]
                if (!(nom ==~ /[a-z0-9_]+/) || !f.name.endsWith('.png')) {
                    errors << "content/photos/${format}/${f.name} : le nom doit être en minuscules, sans espace ni accent (ex. ma_photo.png).".toString()
                    return
                }
                File image = new File(out, "assets/${modId}/textures/block/cadre/photo/${format}/${nom}.png")
                image.parentFile.mkdirs()
                image.bytes = f.bytes
                noms << nom
            }
            photos[format] = noms
        }
        File dir = new File(content, 'cadres')
        File[] fichiers = dir.isDirectory() ? dir.listFiles({ File f -> f.name.endsWith('.bbmodel') } as FileFilter) : new File[0]
        fichiers.sort { it.name }.each { File f ->
            String id = f.name[0..<-'.bbmodel'.length()]
            def nom = id =~ /^([a-z0-9]+)_([a-z]+)_(mur|pose)$/
            if (!nom.matches() || !((nom.group(1) == 'indice' ? SUPPORTS_INDICE : FORMATS_PHOTO).contains(nom.group(2)))) {
                errors << "content/cadres/${f.name} : le nom doit être <style>_<paysage|portrait|carre>_<mur|pose>.bbmodel.".toString()
                return
            }
            String style = nom.group(1), format = nom.group(2), pose = nom.group(3)
            // Le jeu y met une autre photo : la texture garde sa taille.
            BbModel model = readModel(f, "content/cadres/${f.name}", true, true, false, false)
            if (model == null) return
            if (model.textures.size() != 2) {
                errors << "content/cadres/${f.name} : il faut 2 textures, le cadre puis la photo d'exemple.".toString()
                return
            }
            if (!new File(dir, "${style}_${format}_${pose == 'mur' ? 'pose' : 'mur'}.bbmodel").isFile()) {
                errors << "content/cadres/${style}_${format} : il faut les deux modèles, _mur et _pose.".toString()
            }
            if (!photos[format]) errors << "content/photos/${format} : il faut au moins une photo pour ${f.name}.".toString()
            writeTextures(model, out, modId, 'block', "cadre/${id}")
            write(new File(out, "assets/${modId}/models/block/cadre/${id}.json"), model.model("${modId}:block/cadre/${id}", 'minecraft:block/block'))
            modeles[id] = boitesCadre(model, pose == 'mur')
        }
        return [photos: photos, modeles: modeles]
    }

    /**
     * Contour d'un cadre : [x1, y1, z1, x2, y2, z2, angle, y du pivot, z du pivot], penché autour de l'axe x.
     * Au mur : une boîte droite. Debout : le cadre penché, puis sa béquille.
     */
    protected static List<List<Double>> boitesCadre(BbModel model, boolean mur) {
        Closure boite = { List<Map> cubes, Map rot ->
            (0..2).collect { int i -> cubes.collect { it.from[i] as double }.min() } + (0..2).collect { int i -> cubes.collect { it.to[i] as double }.max() } +
                    [rot ? rot.angle as double : 0d, rot ? rot.origin[1] as double : 0d, rot ? rot.origin[2] as double : 0d]
        }
        if (mur) return [boite(model.elements, null)]
        // À plat (post-it, note, peinture au sol) : une boîte assez haute pour qu'on puisse la viser.
        if (!model.elements.any { it.rotation?.axis == 'x' }) {
            List<Double> plat = boite(model.elements, null) as List<Double>
            plat[4] = Math.max(plat[4], 1d)
            return [plat]
        }
        return model.elements.findAll { it.rotation?.axis == 'x' }.groupBy { [it.rotation.angle, it.rotation.origin[1], it.rotation.origin[2]] }
                .values().collect { List<Map> cubes -> boite(cubes, cubes[0].rotation as Map) }
    }

    /**
     * Bloc cadre photo ("cadre") : <id>.bbmodel sert de modèle de base (particules), <id>_mur.bbmodel d'objet en main et dans
     * l'inventaire. Une fois posé, le jeu dessine un des modèles de content/cadres (voir readCadres), tourné comme il faut.
     */
    protected Map cadreVariants(File bbmodel, File out, String modId, String id) {
        File wallFile = new File(bbmodel.parentFile, "${id}_mur.bbmodel")
        BbModel wall = wallFile.isFile() ? readModel(wallFile, "content/blocks/${wallFile.name}", true) : null
        if (wall == null) {
            errors << "content/blocks/${id}.json : \"cadre\" demande aussi ${id}_mur.bbmodel (l'objet dans l'inventaire).".toString()
            return [:]
        }
        writeTextures(wall, out, modId, 'block', "${id}_mur")
        write(new File(out, "assets/${modId}/models/block/${id}_mur.json"), wall.model("${modId}:block/${id}_mur", 'minecraft:block/block'))
        // Dans l'inventaire et en main : le cadre du mur vu de face, on voit la photo.
        write(new File(out, "assets/${modId}/models/item/${id}.json"), [parent: "${modId}:block/${id}_mur".toString(), display: [
                gui                  : [rotation: [12, 202, 0], translation: [0, 0, 0], scale: [0.95, 0.95, 0.95]],
                ground               : [rotation: [0, 0, 0], translation: [0, 3, -2.8], scale: [0.4, 0.4, 0.4]],
                fixed                : [rotation: [0, 0, 0], translation: [0, 0, -6], scale: [0.95, 0.95, 0.95]],
                thirdperson_righthand: [rotation: [75, 0, 0], translation: [0, 5, 1], scale: [0.45, 0.45, 0.45]],
                thirdperson_lefthand : [rotation: [75, 0, 0], translation: [0, 5, 1], scale: [0.45, 0.45, 0.45]],
                firstperson_righthand: [rotation: [0, 190, 0], translation: [0, 3, 3], scale: [0.45, 0.45, 0.45]],
                firstperson_lefthand : [rotation: [0, 170, 0], translation: [0, 3, 3], scale: [0.45, 0.45, 0.45]]]])
        return ['': [model: "${modId}:block/${id}".toString()]]
    }

    /**
     * Drapeau de faction ("drapeau") : le jeu dessine lui-même <id> (pied et bas du mât), <id>_milieu (un bloc de mât, répété selon la taille),
     * <id>_haut (haut du mât), <id>_anneau (attache de la toile), <id>_mur (barre accrochée au mur) et la toile (voir fr.pandoramc.blason).
     */
    protected Map drapeauVariants(File bbmodel, File out, String modId, String id) {
        ['milieu', 'haut', 'anneau', 'mur'].each { String partie ->
            File f = new File(bbmodel.parentFile, "${id}_${partie}.bbmodel")
            BbModel m = f.isFile() ? readModel(f, "content/blocks/${f.name}", true) : null
            if (m == null) {
                errors << "content/blocks/${id}.json : \"drapeau\" demande aussi ${id}_${partie}.bbmodel.".toString()
                return
            }
            writeTextures(m, out, modId, 'block', "${id}_${partie}")
            write(new File(out, "assets/${modId}/models/block/${id}_${partie}.json"), m.model("${modId}:block/${id}_${partie}", 'minecraft:block/block'))
        }
        return ['': [model: "${modId}:block/${id}".toString()]]
    }

    /** Modèle voisin <id>_<suffixe>.bbmodel d'un bloc, avec ses textures, ou null (erreur notée). */
    protected BbModel voisin(File bbmodel, File out, String modId, String id, String suffixe) {
        File f = new File(bbmodel.parentFile, "${id}_${suffixe}.bbmodel")
        BbModel m = f.isFile() ? readModel(f, "content/blocks/${f.name}", true, true, false) : null
        if (m == null) errors << "content/blocks/${id}.json demande aussi ${id}_${suffixe}.bbmodel.".toString()
        else writeTextures(m, out, modId, 'block', "${id}_${suffixe}")
        return m
    }

    /** Digicode : un modèle par état (en attente, porte ouverte, code refusé), tourné selon le mur. */
    protected Map digicodeVariants(File bbmodel, File out, String modId, String id) {
        List noms = [id] + ['ouvert', 'refus'].collect { String s ->
            BbModel m = voisin(bbmodel, out, modId, id, s)
            if (m != null) write(new File(out, "assets/${modId}/models/block/${id}_${s}.json"), m.model("${modId}:block/${id}_${s}", 'minecraft:block/block'))
            return "${id}_${s}".toString()
        }
        Map variants = [:]
        ['north': 0, 'east': 90, 'south': 180, 'west': 270].each { facing, y ->
            noms.eachWithIndex { nom, int etat ->
                Map v = [model: "${modId}:block/${nom}".toString()]
                if (y) v.y = y
                variants["facing=${facing},etat=${etat}".toString()] = v
            }
        }
        return variants
    }

    /** Trappe encastrée : le bloc n'affiche rien (seulement ses particules), le jeu dessine le cadre et ses pièces mobiles (TrappeRenderer). */
    protected Map trappeVariants(BbModel model, File out, String modId, String id) {
        String textures = "${modId}:block/${id}"
        write(new File(out, "assets/${modId}/models/block/mobile/${id}_cadre.json"), model.modelWithoutMobiles(model.mobiles.keySet(), textures, null))
        model.mobiles.keySet().each { String nom ->
            write(new File(out, "assets/${modId}/models/block/mobile/${id}_${nom}.json"), model.mobileModel(nom, textures))
        }
        write(new File(out, "assets/${modId}/models/block/${id}.json"), [textures: [particle: "${textures}_0".toString()]])
        // Dans l'inventaire et en main : fermée, sans ses vérins, réduite pour tenir dans une case.
        Map item = model.modelWithoutMobiles(model.mobiles.keySet().findAll { it.startsWith('verin') }, textures, 'minecraft:block/block')
        item.display = [gui                  : [rotation: [42, 215, 0], translation: [-0.5, 2, 0], scale: [0.36, 0.36, 0.36]],
                        ground               : [rotation: [0, 0, 0], translation: [0, 2, 0], scale: [0.2, 0.2, 0.2]],
                        fixed                : [rotation: [90, 0, 0], translation: [-4, -4, -2], scale: [0.45, 0.45, 0.45]],
                        thirdperson_righthand: [rotation: [75, 45, 0], translation: [0, 1, 0], scale: [0.2, 0.2, 0.2]],
                        firstperson_righthand: [rotation: [20, 30, 0], translation: [0, 0, -3], scale: [0.2, 0.2, 0.2]],
                        firstperson_lefthand : [rotation: [20, -30, 0], translation: [0, 0, -3], scale: [0.2, 0.2, 0.2]]]
        write(new File(out, "assets/${modId}/models/item/${id}.json"), item)
        return ['': [model: "${modId}:block/${id}".toString()]]
    }

    /** Porte blindée : le bloc n'affiche rien (seulement ses particules), le jeu dessine le battant qui pivote (PorteBlindeeRenderer). */
    protected Map porteVariants(BbModel gauche, File bbmodel, File out, String modId, String id) {
        BbModel droite = voisin(bbmodel, out, modId, id, 'droite')
        write(new File(out, "assets/${modId}/models/block/porte/${id}.json"), gauche.model("${modId}:block/${id}", null))
        if (droite != null) write(new File(out, "assets/${modId}/models/block/porte/${id}_droite.json"), droite.model("${modId}:block/${id}_droite", null))
        write(new File(out, "assets/${modId}/models/block/${id}.json"), [textures: [particle: "${modId}:block/${id}_0".toString()]])
        // Dans l'inventaire et en main : vue de dehors, réduite pour tenir dans une case.
        Map item = gauche.model("${modId}:block/${id}", 'minecraft:block/block')
        item.display = [gui                  : [rotation: [8, 28, 0], translation: [-1.5, -4, 0], scale: [0.48, 0.48, 0.48]],
                        ground               : [rotation: [0, 0, 0], translation: [0, 1, 0], scale: [0.2, 0.2, 0.2]],
                        fixed                : [rotation: [0, 180, 0], translation: [0, -4, 0], scale: [0.45, 0.45, 0.45]],
                        thirdperson_righthand: [rotation: [75, 45, 0], translation: [0, 1, 0], scale: [0.25, 0.25, 0.25]],
                        firstperson_righthand: [rotation: [0, 20, 0], translation: [1, -1, -4], scale: [0.22, 0.22, 0.22]],
                        firstperson_lefthand : [rotation: [0, -20, 0], translation: [1, -1, -4], scale: [0.22, 0.22, 0.22]]]
        write(new File(out, "assets/${modId}/models/item/${id}.json"), item)
        return ['': [model: "${modId}:block/${id}".toString()]]
    }

    /** Cubes d'un champignon ou d'une plante qui restent dans le sol quand on le cueille (nom Blockbench). */
    private static final java.util.regex.Pattern FLORE_BASE = ~/(terre|mousse|herbe|feuille_morte|racine|souche|eclat)/

    /**
     * Bloc posable sur toutes les surfaces ("surfaces") : états facing + face (floor, wall, ceiling), le modèle est tourné
     * pour que sa base touche la surface. "plafond" = modèle qui pend (lianes) : au mur il garde le haut en haut,
     * avec le modèle <id>_mur.bbmodel (appuyé contre z = 16) s'il existe.
     */
    protected void writeSurfaces(BbModel model, Map block, File bbmodel, File out, String modId, String id) {
        boolean hangs = block.surfaces == 'plafond'
        String wallModel = "${modId}:block/${id}"
        BbModel wall = null
        File wallFile = new File(bbmodel.parentFile, "${id}_mur.bbmodel")
        if (hangs && wallFile.isFile()) {
            wall = readModel(wallFile, "content/blocks/${wallFile.name}", true)
            if (wall == null) return
            writeTextures(wall, out, modId, 'block', "${id}_mur")
            wallModel = "${modId}:block/${id}_mur"
            write(new File(out, "assets/${modId}/models/block/${id}_mur.json"), wall.model(wallModel, 'minecraft:block/block'))
        }
        // Racines (<id>_racines.bbmodel) et plante sans sa base : ce qui reste après la cueillette, et ce qui repousse dessus.
        def split = { BbModel full, String name ->
            write(new File(out, "assets/${modId}/models/block/${name}_haut.json"), full.modelWithout(FLORE_BASE, "${modId}:block/${name}", 'minecraft:block/block'))
            File f = new File(bbmodel.parentFile, "${name}_racines.bbmodel")
            BbModel roots = f.isFile() ? readModel(f, "content/blocks/${f.name}", true) : null
            if (roots == null) {
                errors << "content/blocks/${name} : il manque ${name}_racines.bbmodel (les racines qui restent dans le sol)."
                return
            }
            writeTextures(roots, out, modId, 'block', "${name}_racines")
            write(new File(out, "assets/${modId}/models/block/${name}_racines.json"), roots.model("${modId}:block/${name}_racines", 'minecraft:block/block'))
        }
        split(model, id)
        if (wall) split(wall, "${id}_mur")
        // Plante entière : ni terre ni racines visibles (demande d'Ethan). La souche et la touffe des lianes font partie de la plante.
        if (!hangs && !block.collision) {
            write(new File(out, "assets/${modId}/models/block/${id}.json"), model.modelWithoutOnGround(FLORE_BASE, "${modId}:block/${id}", 'minecraft:block/block'))
        }
        Map variants = [:]
        ['north': 0, 'east': 90, 'south': 180, 'west': 270].each { facing, y ->
            ['floor', 'wall', 'ceiling'].each { String face ->
                int x = face == 'wall' ? (hangs ? 0 : 270) : ((face == 'ceiling') != hangs ? 180 : 0)
                int ry = x ? (y + 180) % 360 : y
                Map v = [model: face == 'wall' ? wallModel : "${modId}:block/${id}".toString()]
                if (x) v.x = x
                if (ry) v.y = ry
                String key = "face=${face},facing=${facing}"
                variants["${key},cueillie=false,age=8".toString()] = v
                variants["${key},cueillie=true".toString()] = v + [model: "${v.model}_racines".toString()]
                // Âges 1 à 7 : le client ajoute les racines et met la plante à la bonne taille (voir PousseModel).
                (0..7).each { int age ->
                    variants["${key},cueillie=false,age=${age}".toString()] = v + [model: "${v.model}_${age ? 'haut' : 'racines'}".toString()]
                }
            }
        }
        write(new File(out, "assets/${modId}/blockstates/${id}.json"), [variants: variants])
        write(new File(out, "data/${modId}/loot_table/blocks/${id}.json"), [
                type : 'minecraft:block',
                pools: [[rolls: 1, entries: [[type: 'minecraft:item', name: "${modId}:${id}".toString()]],
                         conditions: [[condition: 'minecraft:survives_explosion']]]],
                random_sequence: "${modId}:blocks/${id}".toString()])
        // Une seule boîte, limitée au bloc : c'est plus simple à viser qu'un contour de feuilles.
        def box = { BbModel m -> (0..2).collect { Math.max(0d, Math.min(15d, m.min[it])) } + (0..2).collect { Math.max(1d, Math.min(16d, m.max[it])) } }
        block.shape = box(model)
        block.boxes = [block.shape]
        block.shapeMur = box(wall ?: model)
        // Inventaire : modèle entier, centré dans la case.
        double[] dims = (0..2).collect { model.max[it] - model.min[it] } as double[]
        double s = Math.min(15d / BbModel.guiExtent(dims), 1.2d)
        double up = Math.max(-80d, Math.min(80d, (8 - (model.min[1] + model.max[1]) / 2) * s * Math.cos(Math.toRadians(30))))
        double fit = Math.min(1d, 16d / dims.max())
        def scaled = { double k -> [Math.round(k * fit * 10000d) / 10000d] * 3 }
        write(new File(out, "assets/${modId}/models/item/${id}.json"), [parent: "${modId}:block/${id}".toString(), display: [
                gui                  : [rotation: [30, 225, 0], translation: [0, Math.round(up * 100d) / 100d, 0], scale: [Math.round(s * 10000d) / 10000d] * 3],
                ground               : [rotation: [0, 0, 0], translation: [0, 3, 0], scale: scaled(0.35)],
                fixed                : [rotation: [0, 0, 0], translation: [0, 0, 0], scale: scaled(0.6)],
                thirdperson_righthand: [rotation: [75, 45, 0], translation: [0, 2.5, 0], scale: scaled(0.45)],
                thirdperson_lefthand : [rotation: [75, 45, 0], translation: [0, 2.5, 0], scale: scaled(0.45)],
                firstperson_righthand: [rotation: [0, 45, 0], translation: [0, 3, 0], scale: scaled(0.5)],
                firstperson_lefthand : [rotation: [0, 225, 0], translation: [0, 3, 0], scale: scaled(0.5)]]])
    }

    protected Set<String> lootIds = [] as Set

    protected String readLoot(def value, String where) {
        if (value == null || value == '') return ''
        if (!(value instanceof String) || !(value in lootIds)) {
            errors << "${where} : \"loot\" doit être une catégorie de content/loot.json (${lootIds.join(', ') ?: 'aucune définie'})."
            return ''
        }
        return value
    }

    /** Bloc animé : pièces mobiles (groupes « mobile_<nom> » du modèle), particules et sons. Points en pixels du modèle ; valeurs par défaut écrites ici. */
    protected Map readAmbiance(Map data, String where) {
        def liste = { def v, int taille, List defaut, String quoi ->
            if (v == null && defaut != null) return defaut
            if (v instanceof List && (v as List).size() == taille && (v as List).every { it instanceof Number }) return v
            errors << "${where} : \"ambiance.${quoi}\" doit être une liste de ${taille} nombres (pixels du modèle).".toString()
            return [0] * taille
        }
        def id = { def v, String quoi ->
            if (v instanceof String && v ==~ /[a-z0-9_.-]+:[a-z0-9_.\/-]+/) return v
            errors << "${where} : \"ambiance.${quoi}\" doit être un identifiant comme minecraft:flame.".toString()
            return 'minecraft:flame'
        }
        Map mobiles = [:]
        (data.mobiles instanceof Map ? data.mobiles as Map : [:]).each { def nom, def v ->
            Map m = v instanceof Map ? v as Map : [:]
            String ou = "${where} : \"ambiance.mobiles.${nom}"
            if (!(m.mouvement in ['balance', 'tourne', 'levier', 'glisse'])) errors << "${ou}.mouvement\" doit être balance, tourne, levier ou glisse.".toString()
            if (!(m.axe in ['x', 'y', 'z'])) errors << "${ou}.axe\" doit être x, y ou z.".toString()
            mobiles[nom] = [mouvement: m.mouvement, axe: m.axe, amplitude: number(m.amplitude, 0, -180, 180, false, "${ou}.amplitude\""),
                            periode  : number(m.periode, 3, 0.05, 60, false, "${ou}.periode\" (secondes)") * (m.inverse == true ? -1 : 1), proche: m.proche == true]
        }
        return [devant    : liste(data.devant, 3, [8, 0, -10], 'devant'),
                mobiles   : mobiles,
                particules: (data.particules instanceof List ? data.particules as List : []).collect { def v ->
                    Map m = v instanceof Map ? v as Map : [:]
                    [type  : id(m.type, 'particules.type'), point: liste(m.point, 3, null, 'particules.point'), etendue: liste(m.etendue, 2, [0, 0], 'particules.etendue'),
                     montee: number(m.montee, 0, -1, 1, false, "${where} : \"ambiance.particules.montee\""),
                     delai : number(m.delai, 10, 1, 1200, true, "${where} : \"ambiance.particules.delai\" (ticks)"), proche: m.proche == true]
                },
                sons      : (data.sons instanceof List ? data.sons as List : []).collect { def v ->
                    Map m = v instanceof Map ? v as Map : [:]
                    [son   : id(m.son, 'sons.son'), point: liste(m.point, 3, [8, 8, 8], 'sons.point'),
                     volume: number(m.volume, 0.5, 0, 2, false, "${where} : \"ambiance.sons.volume\""), ton: number(m.ton, 1, 0.5, 2, false, "${where} : \"ambiance.sons.ton\""),
                     delai : number(m.delai, 20, 1, 1200, true, "${where} : \"ambiance.sons.delai\" (ticks)"), rythme: m.rythme == true, proche: m.proche == true]
                }]
    }

    protected Map readBlock(String id, Map data, String where, Set<String> tabIds, String defaultTab) {
        int before = errors.size()
        String name = data.name instanceof String ? (data.name as String).trim() : ''
        if (!name) errors << "${where} : \"name\" (le nom affiché) est obligatoire."
        String tab = data.tab ?: defaultTab
        if (!(tab in tabIds)) errors << "${where} : le dossier \"${tab}\" n'existe pas dans content/tabs.json."
        String sound = data.sound ?: 'wood'
        if (!(sound in SOUNDS)) errors << "${where} : \"sound\" doit être ${SOUNDS.join(', ')}."
        Map block = [id         : id, name: name,
                     description: data.description instanceof String ? data.description : '',
                     tab        : tab, sound: sound,
                     loot       : readLoot(data.loot, where),
                     hardness   : number(data.hardness, 1.5, 0, 50, false, "${where} : \"hardness\" (solidité)"),
                     light      : number(data.light, 0, 0, 15, true, "${where} : \"light\" (lumière)"),
                     collision  : data.collision != false,
                     // Feu (feu de camp...) : petites flammes et fumée qui s'échappent du bloc.
                     flammes    : data.flammes == true,
                     // Hauteur (en pixels) d'où sortent les flammes et la fumée (brasero) ; 0 = au sol.
                     flammesHauteur: data.flammesHauteur == null ? 0 : number(data.flammesHauteur, 0, 0, 32, false, "${where} : \"flammesHauteur\""),
                     // Vapeur (marmite sur le feu) : hauteur en pixels d'où elle sort, 0 = aucune.
                     vapeur     : data.vapeur == null ? 0 : number(data.vapeur, 0, 0, 32, false, "${where} : \"vapeur\" (hauteur de la vapeur)")]
        if (data.ambiance != null) block.ambiance = readAmbiance(data.ambiance instanceof Map ? data.ambiance as Map : [:], where)
        // Dossier de crafts ouvert au clic droit (tables de craft, forges) ; recettes dans F6 › Systèmes › Craft.
        if (data.atelier != null) {
            if (!(data.atelier in ATELIERS)) errors << "${where} : \"atelier\" doit être ${ATELIERS.join(', ')}.".toString()
            if (data.ambiance == null) errors << "${where} : \"atelier\" demande aussi \"ambiance\".".toString()
            block.atelier = data.atelier
            // Niveau de la table, pour celles qui en ont plusieurs (désassemblage) ; 1 par défaut.
            if (data.niveau != null) {
                if (!(data.niveau in [1, 2])) errors << "${where} : \"niveau\" doit être 1 ou 2.".toString()
                block.niveau = data.niveau
            }
        }
        // Champignons, plantes : se posent au sol, au mur et au plafond. "sol" = le modèle pousse depuis le bas, "plafond" = il pend du haut.
        if (data.surfaces != null) {
            if (data.surfaces in ['sol', 'plafond']) block.surfaces = data.surfaces
            else errors << "${where} : \"surfaces\" doit être sol ou plafond (l'endroit où le modèle est accroché)."
        }
        if (data.toxique == true) {
            if (!data.surfaces) errors << "${where} : \"toxique\" demande aussi \"surfaces\"."
            block.toxique = true
        }
        // Buissons : pas de cadre quand on les vise, et seul le milieu se vise (on peut frapper ou cliquer au travers des bords).
        if (data.contour == false) {
            if (!data.surfaces) errors << "${where} : \"contour\" demande aussi \"surfaces\"."
            block.contour = false
        }
        // Particules colorées (spores, pollen, braises...) des blocs avec "surfaces". Zone de départ en pixels du modèle.
        if (data.particules != null) {
            Map q = data.particules instanceof Map ? data.particules as Map : [:]
            List zone = q.zone instanceof List && (q.zone as List).size() == 6 ? q.zone as List : [4, 4, 4, 12, 12, 12]
            if (!data.surfaces) errors << "${where} : \"particules\" demande aussi \"surfaces\"."
            if (!(q.mouvement in PARTICLES)) errors << "${where} : \"particules.mouvement\" doit être ${PARTICLES.join(', ')}."
            if (!(q.couleur ==~ /#[0-9A-Fa-f]{6}/)) errors << "${where} : \"particules.couleur\" doit être une couleur comme #3FD8FF."
            block.particules = [mouvement: q.mouvement, couleur: q.couleur,
                                nombre   : number(q.nombre, 10, 1, 60, true, "${where} : \"particules.nombre\""),
                                taille   : number(q.taille, 0.4, 0.1, 4, false, "${where} : \"particules.taille\" (pixels)"),
                                zone     : zone.collect { number(it, 8, -16, 32, false, "${where} : \"particules.zone\" (x1, y1, z1, x2, y2, z2 en pixels)") }]
        }
        // Échelle (draisine, cuve...) : le modèle est agrandi en jeu au-delà de la taille max d'un modèle (3 blocs).
        if (data.echelle != null) {
            double e = number(data.echelle, 1, 1, 4, false, "${where} : \"echelle\" (1 = taille du modèle, 2 = deux fois plus grand)")
            if (e > 1.001) block.echelle = e
        }
        // Épave : pièces qui s'ouvrent au clic droit (capot, coffre, portières), groupes « mobile_<pièce> » du modèle.
        if (data.ouvrants instanceof Map) {
            block.ouvrants = (data.ouvrants as Map).collectEntries { def nom, def v ->
                Map o = v instanceof Map ? v as Map : [:]
                String ou = "${where} : \"ouvrants.${nom}"
                if (!(nom ==~ /[a-z0-9_]+/)) errors << "${ou}\" : nom en minuscules, chiffres et _ seulement.".toString()
                if (!(o.axe in ['x', 'y', 'z'])) errors << "${ou}.axe\" doit être x, y ou z.".toString()
                if (!(o.son in ['capot', 'porte'])) errors << "${ou}.son\" doit être capot ou porte.".toString()
                [nom.toString(), [axe: o.axe, angle: number(o.angle, 60, -170, 170, false, "${ou}.angle\""), son: o.son, main: o.main != false]]
            }
            if ((block.ouvrants as Map).size() > 24) errors << "${where} : \"ouvrants\" : 24 pièces au plus.".toString()
        }
        // Points et zones ci-dessous : en pixels du modèle dans le JSON, agrandis comme lui ("echelle") pour le jeu.
        double ech = (block.echelle ?: 1) as double
        def points = { def liste, int taille, String quoi ->
            if (!(liste instanceof List) || (liste as List).isEmpty() || (liste as List).any { !(it instanceof List) || it.size() != taille || it.any { v -> !(v instanceof Number) } }) {
                errors << "${where} : \"${quoi}\" doit être une liste de ${taille} nombres par ligne (pixels du modèle).".toString()
                return []
            }
            (liste as List).collect { List p -> (0..<taille).collect { int i -> i % 3 == 1 ? (p[i] as double) * ech : 8 + ((p[i] as double) - 8) * ech } }
        }
        // Gouttes d'eau qui tombent (filtre à eau) : points [x, y, z].
        if (data.gouttes != null) block.gouttes = points(data.gouttes, 3, 'gouttes')
        // Barricade à pieux : blesse quand on touche le modèle dans une des zones [x1, y1, z1, x2, y2, z2].
        if (data.piquants != null) {
            Map q = data.piquants instanceof Map ? data.piquants as Map : [:]
            block.piquants = [degats: number(q.degats, 2, 0.5, 20, false, "${where} : \"piquants.degats\" (2 = un coeur)"), zones: points(q.zones, 6, 'piquants.zones')]
        }
        // Chaise ou lit : x, y, z = dessus de l'assise, ou haut de la tête sur le matelas ("allonge": true).
        if (data.siege != null) {
            Map q = data.siege instanceof Map ? data.siege as Map : [:]
            List p = points([[q.x, q.y, q.z]], 3, 'siege')
            if (p) block.siege = [x: p[0][0], y: p[0][1], z: p[0][2], allonge: q.allonge == true] + (q.tete ? [quarts: ['gauche', 'arriere', 'droite'].indexOf(q.tete) + 1] : [:])
            // Plusieurs places (canapé, banc, lit double) : les autres places, un joueur par place.
            if (q.places != null && p) {
                (block.siege as Map).places = points((q.places as List).collect { def a -> a instanceof List && (a as List).size() == 4 ? (a as List)[0..2] : a }, 3, 'siege.places').withIndex().collect { List a, int i ->
                    List o = (q.places as List)[i] as List
                    [x: a[0], y: a[1], z: a[2]] + (o.size() == 4 ? [quarts: (o[3] as int) & 3] : [:])
                }
            }
        }
        // Tente : emplacements où le joueur installe ses meubles (pixels de la tente déjà agrandie, tournée vers le nord).
        // poses = place exacte par meuble [x, z, tour], calculée par camp/places.py.
        if (data.amenager != null) {
            block.amenager = (data.amenager instanceof List ? data.amenager as List : []).collect { def e ->
                Map q = e instanceof Map ? e as Map : [:]
                if (!q.nom || !(q.type in ['lit', 'sol', 'lampe']) || !(q.boite instanceof List) || (q.boite as List).size() != 3 || !(q.accepte instanceof List))
                    errors << "${where} : \"amenager\" : chaque emplacement a un nom, un type (lit, sol, lampe), une boite [l, h, L] et une liste accepte."
                [nom: q.nom, type: q.type, x: q.x ?: 0, y: q.y ?: 0, z: q.z ?: 0, tour: q.tour ?: 0, boite: q.boite, accepte: q.accepte] + (q.poses ? [poses: q.poses] : [:])
            }
            if (!block.amenager) errors << "${where} : \"amenager\" doit être une liste d'emplacements."
        }
        // Petit objet (lampe de chevet, globe...) : posé sur un meuble plus bas qu'un bloc, il descend jusqu'à son plateau.
        if (data.pose == true) block.pose = true
        // Lampe, poêle : clic droit = allumé / éteint. "bascule" = l'autre bloc ; "allume": true sur le bloc allumé
        // (pas dans le créatif, redonne le bloc éteint quand on le casse).
        if (data.bascule != null) {
            if (!(data.bascule ==~ /[a-z0-9_]+/)) errors << "${where} : \"bascule\" doit être l'identifiant d'un bloc."
            block.bascule = data.bascule.toString()
            if (data.allume == true) block.allume = true
        }
        // Échange : clic droit avec un item (marmite) = le bloc devient un autre bloc ("poser"),
        // clic droit main vide = on reprend l'item et le bloc redevient l'autre ("retirer").
        // "poser" peut être une liste (plusieurs items : marmite ou poêle) ; toujours écrit en liste.
        ['poser', 'retirer'].each { String k ->
            if (data[k] == null) return
            List list = data[k] instanceof List ? data[k] as List : [data[k]]
            if (k == 'retirer' && list.size() != 1) errors << "${where} : \"retirer\" : un seul item."
            List out = []
            list.each { def entry ->
                Map m = entry instanceof Map ? entry as Map : [:]
                String item = m.item instanceof String ? (m.item as String).trim() : ''
                String bloc = m.bloc instanceof String ? (m.bloc as String).trim() : ''
                if (!(item ==~ /([a-z0-9_.-]+:)?[a-z0-9_.\/-]+/) || !(bloc ==~ /[a-z0-9_]+/)) {
                    errors << "${where} : \"${k}\" doit avoir \"item\" et \"bloc\" (identifiants)."
                } else {
                    out << [item: item, bloc: bloc]
                }
            }
            if (out) block[k] = out
        }
        // Labo (parcours des champignons lumineux) : machine avec son mini-jeu, voir fr.pandoramc.labo.
        if (data.labo != null) {
            if (data.labo in LABO) block.labo = data.labo
            else errors << "${where} : \"labo\" doit être ${LABO.join(', ')}."
        }
        // Bac de culture : emplacements des plants (pixels, modèle tourné vers le nord) et taille des légumes / champignons (0 = refusés).
        if (data.bac != null) {
            Map b = data.bac instanceof Map ? data.bac as Map : [:]
            List places = b.places instanceof List ? b.places as List : []
            if (!places || places.size() > 64 || places.any { !(it instanceof List) || (it as List).size() != 3 }) errors << "${where} : \"bac.places\" : liste de 1 à 64 points [x, y, z]."
            block.bac = [places     : places.collect { (it as List).collect { v -> number(v, 8, -48, 64, false, "${where} : \"bac.places\"") } },
                         legumes    : number(b.legumes, 1, 0, 4, false, "${where} : \"bac.legumes\""),
                         champignons: number(b.champignons, 1, 0, 4, false, "${where} : \"bac.champignons\"")]
        }
        // Lampe de culture (voir agriculture.Materiel : l'id du bloc dit laquelle).
        if (data.materiel == true) block.materiel = true
        // Récupérateur ou traitement de l'eau (voir eau.Machine).
        if (data.eau == true) block.eau = true
        // Tuyau d'arrosage posé par les joueurs.
        if (data.tuyau == true) block.tuyau = true
        // Bloc qui garde des doses d'engrais (voir agriculture.Engrais).
        if (data.engrais == true) block.engrais = true
        // Table de greffe des OGM.
        if (data.greffe == true) block.greffe = true
        // Table sur laquelle on remplit les sachets de champignons séchés.
        if (data.ensachage == true) block.ensachage = true
        if (data.contenant != null) {
            // Marmite / poêle sur un feu : on y ajoute des ingrédients au clic droit (pixels, modèle tourné vers le nord).
            Map c = data.contenant instanceof Map ? data.contenant as Map : [:]
            List centre = c.centre instanceof List && (c.centre as List).size() == 2 ? c.centre as List : [8, 8]
            block.contenant = [centre : centre.collect { number(it, 8, -8, 24, false, "${where} : \"contenant.centre\" (x, z en pixels)") },
                               hauteur: number(c.hauteur, 8, 0, 32, false, "${where} : \"contenant.hauteur\""),
                               rayon  : number(c.rayon, 4, 0.5, 16, false, "${where} : \"contenant.rayon\""),
                               places : number(c.places, 4, 1, 12, true, "${where} : \"contenant.places\""),
                               liquide: c.liquide == true,
                               planche: c.planche == true]
        }
        if (data.grill != null) {
            // Grill : on pose dessus les items à cuire (voir "cuisson" des items). Pixels, modèle tourné vers le nord.
            Map g = data.grill instanceof Map ? data.grill as Map : [:]
            List zone = g.zone instanceof List && (g.zone as List).size() == 4 ? g.zone as List : [1, 1, 15, 15]
            block.grill = [hauteur: number(g.hauteur, 16, 0, 32, false, "${where} : \"grill.hauteur\" (hauteur de la grille en pixels)"),
                           zone   : zone.collect { number(it, 0, -8, 24, false, "${where} : \"grill.zone\" (x1, z1, x2, z2 en pixels)") },
                           places : number(g.places, 1, 1, 6, true, "${where} : \"grill.places\"")]
        }
        // Tableau d'affichage (bloc haut) : on y punaise des feuilles au clic droit.
        if (data.affiches == true) block.affiches = true
        // Livre de comptes : le marchand y écrit une ligne après les ventes (encre dessinée par le jeu).
        if (data.comptes == true) block.comptes = true
        // Jeu de plateau à deux joueurs : les pièces sont dessinées par le jeu, le modèle n'est que le plateau.
        if (data.plateau != null) {
            if (data.plateau in ['echecs', 'dames']) block.plateau = data.plateau
            else errors << "${where} : \"plateau\" doit être \"echecs\" ou \"dames\".".toString()
        }
        // Table de casino : la fiche du tapis est dans src/main/resources/fr/pandoramc/casino.
        if (data.casino != null) {
            if (data.casino in ['roulette', 'blackjack', 'poker', 'baccarat', 'craps', 'grande_roue']) block.casino = data.casino
            else errors << "${where} : \"casino\" : jeu inconnu (roulette, blackjack, poker, baccarat, craps, grande_roue).".toString()
        }
        // Catalogue de troc : un joueur y présente ses articles, tout le monde le parcourt une fois posé.
        if (data.catalogue == true) block.catalogue = true
        // Catalogue immobilier : biens à louer ou à céder, avec des photos prises en jeu (F6 › Systèmes › Immobilier).
        if (data.catalogue_immobilier == true) block.catalogue_immobilier = true
        // Sonnette de logement : posée sur un mur, elle porte le nom du bien du catalogue immobilier.
        if (data.sonnette == true) block.sonnette = true
        // Digicode au mur : le code ouvre la porte reliée (porte en fer ou "porte"). Demande <id>_ouvert et <id>_refus.bbmodel.
        if (data.digicode == true) block.digicode = true
        // Porte blindée de deux blocs, ouverte par un digicode. <id>.bbmodel = charnière à gauche, <id>_droite.bbmodel = à droite.
        if (data.porte == true) block.porte = true
        // Trappe de 2 x 2 blocs encastrée dans le sol (modèle de 0 à 32 px, y = 16 au ras du sol), ouverte par son volant.
        if (data.trappe == true) block.trappe = true
        if (data.interieur != null) {
            if (data.porte != true || data.interieur != 'ferme') errors << "content/blocks/${id}.json : \"interieur\" vaut \"ferme\", avec \"porte\": true.".toString()
            else block.interieur = 'ferme'
        }
        // Cadre photo : accroché au mur ou debout sur un bloc ; photo, cadre et taille tirés au hasard à la pose.
        if (data.cadre == true) block.cadre = true
        // Drapeau de faction : sur un mât ou contre un mur, au blason de la faction de celui qui le pose.
        if (data.drapeau == true) block.drapeau = true
        // Cadre vide : style du cadre (content/cadres) ; on y met une photo prise avec l'appareil instantané.
        if (data.cadre == true && data.cadre_vide) block.cadre_vide = data.cadre_vide.toString()
        // Support d'un code d'énigme : postit, note, ardoise ou graffiti (images au hasard dans content/photos/<support>).
        if (data.cadre == true && data.indice) {
            if (!SUPPORTS_INDICE.contains(data.indice.toString())) errors << "${data.name} : \"indice\" doit être ${SUPPORTS_INDICE.join(', ')}.".toString()
            block.indice = data.indice.toString()
        }
        // Établi d'armes : clic droit = atelier d'armurier (plans d'armes TaCZ, voir fr.pandoramc.armes.Armurerie).
        // { x, y, z } = où l'arme en cours de montage est posée sur le modèle, en pixels.
        if (data.armurier) {
            Map a = data.armurier instanceof Map ? data.armurier as Map : [:]
            block.armurier = [x: number(a.x, 8, -16, 32, false, "${where} : \"armurier.x\""),
                              y: number(a.y, 16, 0, 32, false, "${where} : \"armurier.y\""),
                              z: number(a.z, 6, 0, 16, false, "${where} : \"armurier.z\"")]
        }
        if (data.generateur != null) {
            // Groupe électrogène : trois blocs (éteint, allumé, en panne) ; clic droit allume / éteint, panne au hasard.
            Map g = data.generateur instanceof Map ? data.generateur as Map : [:]
            Map etats = [:]
            ['eteint', 'allume', 'panne'].each { String k ->
                String v = g[k] instanceof String ? (g[k] as String).trim() : ''
                if (v ==~ /[a-z0-9_]+/) etats[k] = v
                else errors << "${where} : \"generateur.${k}\" : identifiant du bloc ${k}."
            }
            if (etats.size() == 3 && !(id in etats.values())) errors << "${where} : \"generateur\" : ce bloc doit être l'un des trois états."
            if (etats.size() == 3) block.generateur = etats
        }
        if (data.composants != null) {
            // Machine à composants : deux blocs (à l'arrêt, en marche) ; clic droit = fabriquer les pièces des armes (voir fr.pandoramc.armes.Usinage).
            Map g = data.composants instanceof Map ? data.composants as Map : [:]
            Map etats = [:]
            ['arret', 'marche'].each { String k ->
                String v = g[k] instanceof String ? (g[k] as String).trim() : ''
                if (v ==~ /[a-z0-9_]+/) etats[k] = v
                else errors << "${where} : \"composants.${k}\" : identifiant du bloc ${k}."
            }
            if (etats.size() == 2 && !(id in etats.values())) errors << "${where} : \"composants\" : ce bloc doit être l'un des deux états."
            if (etats.size() == 2) block.composants = etats
        }
        if (data.carburant != null) {
            // Source de carburant (draisine, cuve, jerrican posé) : on y remplit un jerrican vide (mini-jeu de pompage),
            // la réserve remonte lentement. "ferme" / "ouvert" = bloc trappe fermée / ouverte (facultatif),
            // "outil" = item à tenir pour pomper, "ramasser" = clic droit main vide : on prend cet item et le bloc disparaît.
            Map c = data.carburant instanceof Map ? data.carburant as Map : [:]
            Map carb = [reserve : number(c.reserve, 40, 0, 10000, true, "${where} : \"carburant.reserve\" (litres)"),
                        recharge: number(c.recharge, 10, 0, 1000, false, "${where} : \"carburant.recharge\" (litres par heure)")]
            ['ferme', 'ouvert', 'outil', 'ramasser'].each { String k ->
                if (c[k] == null) return
                String v = c[k] instanceof String ? (c[k] as String).trim() : ''
                if (v ==~ /[a-z0-9_]+/) carb[k] = v
                else errors << "${where} : \"carburant.${k}\" : identifiant."
            }
            if (carb.ouvert && !carb.ferme) errors << "${where} : \"carburant.ouvert\" demande aussi \"carburant.ferme\"."
            if (carb.ferme && !(id in [carb.ferme, carb.ouvert])) errors << "${where} : \"carburant\" : ce bloc doit être le bloc fermé ou ouvert."
            block.carburant = carb
        }
        if (data.imprimante != null) {
            // Imprimante : trois blocs (vide, avec papier, en train d'imprimer) ; clic droit = interface papier / impressions.
            Map g = data.imprimante instanceof Map ? data.imprimante as Map : [:]
            Map etats = [:]
            ['vide', 'papier', 'impression'].each { String k ->
                String v = g[k] instanceof String ? (g[k] as String).trim() : ''
                if (v ==~ /[a-z0-9_]+/) etats[k] = v
                else errors << "${where} : \"imprimante.${k}\" : identifiant du bloc ${k}."
            }
            if (etats.size() == 3 && !(id in etats.values())) errors << "${where} : \"imprimante\" : ce bloc doit être l'un des trois états."
            if (etats.size() == 3) block.imprimante = etats
        }
        return errors.size() == before ? block : null
    }

    protected BbModel readModel(File file, String where, boolean block, boolean keepDisplay = true, boolean allowTall = false, boolean recadrer = true) {
        def data = parse(file, where)
        if (data == null) return null
        try {
            BbModel model = BbModel.read(data as Map, block, keepDisplay, allowTall, recadrer)
            model.notes.unique().each { logger.lifecycle("${where} : ${it}") }
            return model
        } catch (Exception e) {
            errors << "${where} : ${e.message}"
            return null
        }
    }

    protected static void writeTextures(BbModel model, File out, String modId, String kind, String id) {
        model.textures.eachWithIndex { byte[] png, int i ->
            File f = new File(out, "assets/${modId}/textures/${kind}/${id}_${i}.png")
            f.parentFile.mkdirs()
            f.bytes = png
            Map anim = i < model.animations.size() ? model.animations[i] : null
            if (anim) new File(f.path + '.mcmeta').text = JsonOutput.toJson([animation: anim])
        }
    }

    protected Map readItem(String id, Map data, String where, Set<String> tabIds, String defaultTab) {
        int before = errors.size()
        String name = data.name instanceof String ? (data.name as String).trim() : ''
        if (!name) errors << "${where} : \"name\" (le nom affiché) est obligatoire."
        String tab = data.tab ?: defaultTab
        if (!(tab in tabIds)) errors << "${where} : le dossier \"${tab}\" n'existe pas dans content/tabs.json."
        String type = data.type ?: 'simple'
        if (!(type in TYPES)) errors << "${where} : \"type\" doit être ${TYPES.join(', ')}."

        Map item = [id         : id, name: name,
                    description: data.description instanceof String ? data.description : '',
                    tab        : tab, type: type,
                    fireproof  : data.fireproof == true,
                    handheld   : data.handheld == true,
                    loot       : readLoot(data.loot, where)]

        if (!(type in TOOL_TYPES)) item.stack = number(data.stack, 64, 1, 99, true, "${where} : \"stack\"")

        if (data.equipement != null) {
            // Item à mettre dans une case d'équipement (un seul par case) ; un sac donne des places en plus.
            if (!(data.equipement in EQUIPMENTS)) {
                errors << "${where} : \"equipement\" doit être ${EQUIPMENTS.join(', ')}."
            } else if (type != 'simple') {
                errors << "${where} : seul un item simple peut aller dans une case d'équipement."
            } else {
                item.equipement = data.equipement
                item.stack = 1
                if (data.equipement == 'sac') item.places = number(data.places, 2, 0, 8, true, "${where} : \"places\" (places du sac)")
            }
        }

        if (type == 'food') {
            Map f = data.food instanceof Map ? data.food as Map : [:]
            List effects = []
            (f.effects instanceof List ? f.effects as List : []).eachWithIndex { e, i ->
                String w = "${where} : effet n°${i + 1}"
                if (!(e instanceof Map) || !(e.effect instanceof String) || !(e.effect ==~ /[a-z0-9_.-]+:[a-z0-9_.\/-]+/)) {
                    errors << "${w} : \"effect\" doit ressembler à minecraft:speed."
                    return
                }
                effects << [effect  : e.effect,
                            duration: number(e.duration, 10, 1, 3600, true, "${w} : \"duration\" (secondes)"),
                            level   : number(e.level, 1, 1, 10, true, "${w} : \"level\""),
                            chance  : number(e.chance, 100, 0, 100, false, "${w} : \"chance\" (%)")]
            }
            item.food = [nutrition   : number(f.nutrition, 4, 0, 20, true, "${where} : \"food.nutrition\""),
                         saturation  : number(f.saturation, 0.6, 0, 5, false, "${where} : \"food.saturation\""),
                         alwaysEdible: f.alwaysEdible == true,
                         fast        : f.fast == true,
                         drink       : f.drink == true,
                         thirst      : number(f.thirst, f.drink == true ? 4 : 0, 0, 20, true, "${where} : \"food.thirst\" (soif rendue)"),
                         expiryDays  : number(f.expiryDays, 3, 0, 3650, false, "${where} : \"food.expiryDays\" (jours de jeu)"),
                         effects     : effects]
        }

        if (data.lumiere != null) {
            // Lumière portable qu'on allume et éteint au clic droit (voir fr.pandoramc.lumiere).
            Map l = data.lumiere instanceof Map ? data.lumiere as Map : [:]
            String son = l.son ?: 'bouton'
            if (type != 'simple') errors << "${where} : seul un item simple peut éclairer."
            if (!(son in SONS_LUMIERE)) errors << "${where} : \"lumiere.son\" doit être ${SONS_LUMIERE.join(', ')}."
            item.lumiere = [force   : number(l.force, 14, 1, 15, true, "${where} : \"lumiere.force\""),
                            rayon   : number(l.rayon, 8, 1, 15, false, "${where} : \"lumiere.rayon\" (blocs)"),
                            faisceau: number(l.faisceau, 0, 0, 48, false, "${where} : \"lumiere.faisceau\" (blocs)"),
                            flamme  : l.flamme == true,
                            tete    : l.tete == true,
                            son     : son,
                            duree   : number(l.duree, 0, 0, 1440, false, "${where} : \"lumiere.duree\" (minutes)"),
                            recharge: l.recharge ?: '',
                            jetable : l.jetable == true,
                            definitif: l.definitif == true,
                            manivelle: l.manivelle == true]
            if (!(item.lumiere.recharge ==~ /(([a-z0-9_.-]+:)?[a-z0-9_.\/-]+)?/)) errors << "${where} : \"lumiere.recharge\" doit être l'identifiant d'un item."
            item.stack = 1
        }

        if (data.cuisson != null) {
            // Se cuit sur un grill : devient l'item "resultat" au bout de "duree" secondes.
            Map c = data.cuisson instanceof Map ? data.cuisson as Map : [:]
            String res = c.resultat instanceof String ? (c.resultat as String).trim() : ''
            if (!(res ==~ /([a-z0-9_.-]+:)?[a-z0-9_.\/-]+/)) errors << "${where} : \"cuisson.resultat\" (l'item cuit) est obligatoire."
            item.cuisson = [resultat: res, duree: number(c.duree, 20, 1, 600, false, "${where} : \"cuisson.duree\" (secondes)")]
        }

        if (type in TOOL_TYPES) {
            Map t = data.tool instanceof Map ? data.tool as Map : [:]
            String level = t.miningLevel ?: 'iron'
            if (!(level in MINING_LEVELS)) errors << "${where} : \"tool.miningLevel\" doit être ${MINING_LEVELS.join(', ')}."
            boolean sword = type == 'sword'
            item.tool = [durability    : number(t.durability, 250, 1, 100000, true, "${where} : \"tool.durability\""),
                         damage        : number(t.damage, sword ? 6 : 4, 1, 1000, sword, "${where} : \"tool.damage\""),
                         attackSpeed   : number(t.attackSpeed, sword ? 1.6 : 1.0, 0.1, 20, false, "${where} : \"tool.attackSpeed\""),
                         miningSpeed   : number(t.miningSpeed, 6, 0, 100, false, "${where} : \"tool.miningSpeed\""),
                         miningLevel   : level,
                         enchantability: number(t.enchantability, 14, 0, 50, true, "${where} : \"tool.enchantability\"")]
        }
        return errors.size() == before ? item : null
    }

    protected def number(def value, def fallback, def min, def max, boolean integer, String label) {
        if (value == null) return fallback
        boolean ok = value instanceof Number && value >= min && value <= max &&
                (!integer || (value as double) == Math.floor(value as double))
        if (!ok) {
            errors << "${label} doit être un nombre${integer ? ' entier' : ''} entre ${min} et ${max}."
            return fallback
        }
        if (integer) return Integer.valueOf((value as Number).intValue())
        return Double.valueOf((value as Number).doubleValue())
    }

    protected def parse(File file, String where) {
        try {
            return new JsonSlurper().parse(file, 'UTF-8')
        } catch (Exception e) {
            errors << "${where} : JSON invalide (${e.message})."
            return null
        }
    }

    protected boolean checkImage(File png, String where) {
        if (!png.isFile()) {
            errors << "${where} : image introuvable."
            return false
        }
        def image = null
        try { image = ImageIO.read(png) } catch (Exception ignored) { }
        if (image == null) {
            errors << "${where} : ce n'est pas une image PNG lisible."
            return false
        }
        if (image.width != image.height || image.width > 512) {
            errors << "${where} : l'image doit être carrée et faire 512 px maximum (elle fait ${image.width}x${image.height})."
            return false
        }
        return true
    }

    protected static void write(File file, def data) {
        file.parentFile.mkdirs()
        file.setText(JsonOutput.prettyPrint(JsonOutput.toJson(data)), 'UTF-8')
    }
}
