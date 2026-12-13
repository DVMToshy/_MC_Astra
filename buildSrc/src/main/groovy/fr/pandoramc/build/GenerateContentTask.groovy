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
 * Lit le dossier content/ (rempli à la main ou par la plateforme) et produit
 * les fichiers que Minecraft attend : textures, modèles, et un index lu par le mod.
 *
 * content/items/<id>.json  +  content/items/<id>.png   =>   un objet "pandoramc:<id>"
 */
@CacheableTask
abstract class GenerateContentTask extends DefaultTask {

    static final List<String> RARITIES = ['common', 'uncommon', 'rare', 'epic']

    @InputDirectory
    @PathSensitive(PathSensitivity.RELATIVE)
    abstract DirectoryProperty getContentDir()

    @Input
    abstract Property<String> getModId()

    @OutputDirectory
    abstract DirectoryProperty getOutputDir()

    @TaskAction
    void generate() {
        String modId = getModId().get()
        File out = getOutputDir().get().asFile
        out.deleteDir()
        out.mkdirs()

        File itemsDir = new File(getContentDir().get().asFile, 'items')
        List<String> errors = []
        List<Map> index = []

        File[] jsonFiles = itemsDir.isDirectory() ? itemsDir.listFiles({ File f -> f.name.endsWith('.json') } as FileFilter) : new File[0]
        jsonFiles.sort { it.name }.each { File json ->
            String id = json.name[0..<-'.json'.length()]
            String where = "content/items/${json.name}"
            if (!(id ==~ /[a-z0-9_]{1,40}/)) {
                errors << "${where} : le nom du fichier doit contenir seulement a-z, 0-9 et _ (40 caractères max)."
                return
            }
            def data
            try {
                data = new JsonSlurper().parse(json, 'UTF-8')
            } catch (Exception e) {
                errors << "${where} : JSON invalide (${e.message})."
                return
            }
            if (!(data instanceof Map)) {
                errors << "${where} : le fichier doit contenir un objet { ... }."
                return
            }
            String name = data.name instanceof String ? data.name.trim() : ''
            if (!name) errors << "${where} : \"name\" (le nom affiché) est obligatoire."
            String description = data.description instanceof String ? data.description : ''
            String rarity = data.rarity ?: 'common'
            if (!(rarity in RARITIES)) errors << "${where} : \"rarity\" doit être ${RARITIES.join(', ')}."
            def stack = data.stack == null ? 64 : data.stack
            if (!(stack instanceof Integer) || stack < 1 || stack > 99) errors << "${where} : \"stack\" doit être un nombre entre 1 et 99."
            boolean handheld = data.handheld == true

            File png = new File(itemsDir, "${id}.png")
            if (!png.isFile()) {
                errors << "${where} : l'image content/items/${id}.png est introuvable."
                return
            }
            def image = null
            try { image = ImageIO.read(png) } catch (Exception ignored) { }
            if (image == null) {
                errors << "content/items/${id}.png : ce n'est pas une image PNG lisible."
                return
            }
            if (image.width != image.height || image.width > 512) {
                errors << "content/items/${id}.png : l'image doit être carrée et faire 512 px maximum (elle fait ${image.width}x${image.height})."
                return
            }

            File texture = new File(out, "assets/${modId}/textures/item/${id}.png")
            texture.parentFile.mkdirs()
            Files.copy(png.toPath(), texture.toPath(), StandardCopyOption.REPLACE_EXISTING)

            File model = new File(out, "assets/${modId}/models/item/${id}.json")
            model.parentFile.mkdirs()
            model.setText(JsonOutput.prettyPrint(JsonOutput.toJson([
                    parent  : handheld ? 'minecraft:item/handheld' : 'minecraft:item/generated',
                    textures: [layer0: "${modId}:item/${id}".toString()]
            ])), 'UTF-8')

            index << [id: id, name: name, description: description, rarity: rarity, stack: stack]
        }

        if (errors) {
            throw new GradleException("Le contenu PandoraMC contient des erreurs :\n - " + errors.join('\n - '))
        }

        File indexFile = new File(out, 'fr/pandoramc/content/items.json')
        indexFile.parentFile.mkdirs()
        indexFile.setText(JsonOutput.prettyPrint(JsonOutput.toJson(index)), 'UTF-8')
        logger.lifecycle("PandoraMC : ${index.size()} objet(s) de contenu généré(s).")
    }
}
