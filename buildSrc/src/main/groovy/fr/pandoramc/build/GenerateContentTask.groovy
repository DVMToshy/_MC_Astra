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
 *   content/items/<id>.json + <id>.png   -> un item "pandoramc:<id>"
 *
 * Le format est décrit dans content/README.md.
 */
@CacheableTask
abstract class GenerateContentTask extends DefaultTask {

    static final List<String> TYPES = ['simple', 'food', 'sword', 'pickaxe', 'axe', 'shovel', 'hoe']
    static final List<String> TOOL_TYPES = ['sword', 'pickaxe', 'axe', 'shovel', 'hoe']
    static final List<String> MINING_LEVELS = ['wood', 'stone', 'iron', 'diamond', 'netherite']
    static final String ID = /[a-z0-9_]{1,40}/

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

        if (errors) {
            throw new GradleException("Le contenu PandoraMC contient des erreurs :\n - " + errors.join('\n - '))
        }

        write(new File(out, 'fr/pandoramc/content/tabs.json'), tabs)
        write(new File(out, 'fr/pandoramc/content/items.json'), index)
        logger.lifecycle("PandoraMC : ${index.size()} item(s) dans ${tabs.size()} dossier(s).")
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
                    handheld   : data.handheld == true]

        if (!(type in TOOL_TYPES)) item.stack = number(data.stack, 64, 1, 99, true, "${where} : \"stack\"")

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
                         expiryDays  : number(f.expiryDays, 3, 0, 3650, false, "${where} : \"food.expiryDays\" (jours de jeu)"),
                         effects     : effects]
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
