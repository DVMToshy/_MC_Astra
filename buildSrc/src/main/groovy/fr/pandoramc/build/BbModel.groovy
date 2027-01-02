package fr.pandoramc.build

/**
 * Convertit un modèle Blockbench (.bbmodel) en modèle JSON Minecraft.
 *
 * Minecraft impose des règles que Blockbench n'impose pas toujours :
 *  - les cubes doivent rester entre -16 et 32 (3 blocs) : sinon on recentre et on réduit le modèle,
 *    puis on agrandit l'affichage d'autant ;
 *  - une rotation par cube, sur un seul axe, de -45, -22.5, 0, 22.5 ou 45 degrés : on arrondit à la plus proche
 *    (sauf avec "rotations_libres": true dans le .bbmodel, voir {@link #libre}) ;
 *  - pas de "mesh" (formes libres) : ils sont ignorés.
 * Les textures, enregistrées dans le .bbmodel, sont extraites en PNG.
 */
class BbModel {
    static final List<String> FACES = ['north', 'east', 'south', 'west', 'up', 'down']
    static final List<Double> ANGLES = [-45d, -22.5d, 0d, 22.5d, 45d]
    static final List<String> DISPLAY_SLOTS = ['thirdperson_righthand', 'thirdperson_lefthand', 'firstperson_righthand',
                                               'firstperson_lefthand', 'ground', 'gui', 'head', 'fixed']

    /** Le modèle Minecraft (sans les noms de textures, voir {@link #model}). */
    List<Map> elements = []
    /** Nom Blockbench de chaque cube de {@link #elements}. */
    List<String> names = []
    /** Les textures PNG, dans l'ordre des indices #0, #1... */
    List<byte[]> textures = []
    /** Pour chaque texture : null, ou l'animation (images empilées en hauteur) à écrire dans le .png.mcmeta. */
    List<Map> animations = []
    /** Boîte englobante après conversion, en pixels de bloc (0..16 = un bloc). */
    double[] min = new double[3], max = new double[3]
    Map display
    /** « rotations_libres » dans le .bbmodel : les cubes tournent dans tous les sens (statues). Seulement pour un bloc agrandi. */
    boolean libre
    /** Enlever les bords inutilisés des textures (non pour un modèle dont le jeu remplace une texture par une autre). */
    boolean recadrer = true
    /** Remarques (cubes ignorés, rotations arrondies...) à afficher dans le build. */
    List<String> notes = []
    /**
     * Porte : les cubes du groupe « porte » (dossier dans Blockbench), qui pivotent autour de l'origine du groupe.
     * doorIndices = leurs positions dans elements ; doorPivot = null si le modèle n'a pas de groupe « porte ».
     */
    List<Integer> doorIndices = []
    double[] doorPivot
    /**
     * Pièces mobiles (groupes « mobile_<nom> ») : dessinées à part par le jeu, qui les fait tourner ou glisser autour de
     * l'origine du groupe. nom -> [indices: positions dans elements, pivot: origine en pixels].
     */
    Map<String, Map> mobiles = [:]
    /** Angle (autour de Y) de la porte dans ce modèle : 0 si fermée, l'angle d'ouverture sinon. */
    double doorAngle = 0
    /**
     * Bloc haut (plus de 32 px, jusqu'à 48) : il occupe deux blocs. Le modèle est posé de -16 à 32 et dessiné
     * par le bloc du haut ; le bloc du bas n'affiche rien (seulement sa hitbox).
     */
    boolean tall = false
    /** Tiroir (groupe « tiroir » au lieu de « porte ») : il glisse au lieu de pivoter ; doorPivot = origine du groupe. */
    boolean drawer = false

    /**
     * Hitbox qui suit les cubes du modèle : on remplit une grille de 16 x 16 x 16 pixels avec les cubes
     * (tournés si besoin), puis on regroupe les pixels pleins en le moins de boîtes possible.
     * Résultat en pixels de bloc (x1, y1, z1, x2, y2, z2), modèle tourné vers le nord, limité à un bloc.
     */
    List<List<Double>> hitboxes() { hitboxes(0d, 32) }

    /** Cubes où on se cogne : tous, sauf ceux nommés « souple_... » (tissu d'une tente, tapis de sol) qu'on traverse. */
    List<Map> solidElements() {
        List<Map> solid = (0..<elements.size()).findAll { !names[it].startsWith('souple_') }.collect { elements[it] }
        return solid ?: elements
    }

    /** Les cubes solides d'une pièce mobile, ou de tout le reste (nom = null). */
    List<Map> solidElements(String nom) {
        Set<Integer> choix = (nom ? mobiles[nom].indices : mobiles.values().collectMany { it.indices as List }) as Set
        return (0..<elements.size()).findAll { (it in choix) == (nom != null) && !names[it].startsWith('souple_') }.collect { elements[it] }
    }

    List<List<Double>> hitboxes(double dy) { hitboxes(dy, 16) }

    /**
     * dy : décalage vertical des cubes (16 = la partie du modèle qui est dans le bloc du dessous, pour un bloc haut).
     * maxY : hauteur max de la hitbox en pixels (16 = un bloc, 32 = déborde jusqu'à un bloc au-dessus).
     * Sur les côtés, la hitbox suit tout le modèle, même la partie qui dépasse sur les blocs voisins (-16 à 32 px).
     */
    List<List<Double>> hitboxes(double dy, int maxY) {
        final int O = 16, N = 48               // x et z : de -16 à 32 px, rangés de 0 à 47
        final int H = maxY                     // y : de 0 à maxY px
        boolean[][][] full = new boolean[N][H][N]
        // Les cubes sans ombrage (flammes, lueurs) sont décoratifs : on ne s'y cogne pas.
        List<Map> all = solidElements()
        List<Map> solid = all.findAll { it.shade != false }
        (solid ?: all).each { Map el ->
            List<double[]> corners = []
            for (int c = 0; c < 8; c++) {
                corners << ([(c & 1) ? el.to[0] : el.from[0], ((c & 2) ? el.to[1] : el.from[1]) + dy, (c & 4) ? el.to[2] : el.from[2]] as double[])
            }
            Map rot = el.rotation as Map
            if (rot) {
                int axis = ['x', 'y', 'z'].indexOf(rot.axis)
                double a = Math.toRadians(rot.angle as double)
                double[] o = (rot.origin as List).collect { it as double } as double[]
                o[1] += dy
                int u = (axis + 1) % 3, v = (axis + 2) % 3
                corners.each { double[] p ->
                    double du = p[u] - o[u], dv = p[v] - o[v]
                    p[u] = o[u] + du * Math.cos(a) - dv * Math.sin(a)
                    p[v] = o[v] + du * Math.sin(a) + dv * Math.cos(a)
                }
            }
            int[] lo = new int[3], hi = new int[3]
            for (int i = 0; i < 3; i++) {
                int off = i == 1 ? 0 : O, size = i == 1 ? H : N
                double mn = corners.collect { it[i] }.min() + off, mx = corners.collect { it[i] }.max() + off
                if (mx <= 0 || mn >= size) return   // hors de la zone
                lo[i] = Math.max(0, (int) Math.floor(mn + 0.01))
                hi[i] = Math.min(size - 1, (int) Math.ceil(mx - 0.01) - 1)
                if (hi[i] < lo[i]) hi[i] = lo[i] = Math.max(0, Math.min(size - 1, (int) Math.floor(mn)))   // cube plat
            }
            // Pixel plein si un de ses 27 points de test est dans le cube (cube tourné : on le teste dans son repère,
            // pas sa boîte englobante, qui déborde beaucoup à 45°). Un cube plat compte comme épais d'un demi-pixel.
            double[] f = new double[3], t = new double[3]
            for (int i = 0; i < 3; i++) {
                f[i] = Math.min(el.from[i] as double, el.to[i] as double) + (i == 1 ? dy : 0)
                t[i] = Math.max(el.from[i] as double, el.to[i] as double) + (i == 1 ? dy : 0)
                if (t[i] - f[i] < 0.5) { double m = (f[i] + t[i]) / 2; f[i] = m - 0.25; t[i] = m + 0.25 }
            }
            int ax = -1
            double ca = 1, sa = 0
            double[] org = [0, 0, 0] as double[]
            if (rot) {
                ax = ['x', 'y', 'z'].indexOf(rot.axis)
                double a = Math.toRadians(rot.angle as double)
                ca = Math.cos(a); sa = Math.sin(a)
                org = (rot.origin as List).collect { it as double } as double[]
                org[1] += dy
            }
            double[] SAMPLE = [1 / 6d, 0.5d, 5 / 6d] as double[]
            double[] p = new double[3]
            for (int x = lo[0]; x <= hi[0]; x++) for (int y = lo[1]; y <= hi[1]; y++) for (int z = lo[2]; z <= hi[2]; z++) {
                boolean hit = false
                for (int i = 0; i < 27 && !hit; i++) {
                    p[0] = x - O + SAMPLE[i % 3]; p[1] = y + SAMPLE[i.intdiv(3) % 3]; p[2] = z - O + SAMPLE[i.intdiv(9)]
                    if (ax >= 0) {   // rotation inverse autour de l'origine du cube
                        int u = (ax + 1) % 3, v = (ax + 2) % 3
                        double du = p[u] - org[u], dv = p[v] - org[v]
                        p[u] = org[u] + du * ca + dv * sa
                        p[v] = org[v] - du * sa + dv * ca
                    }
                    hit = p[0] >= f[0] - 0.01 && p[0] <= t[0] + 0.01 && p[1] >= f[1] - 0.01 && p[1] <= t[1] + 0.01 && p[2] >= f[2] - 0.01 && p[2] <= t[2] + 0.01
                }
                if (hit) full[x][y][z] = true
            }
        }
        // Regroupement glouton : on étire chaque boîte en x, puis en z, puis en y.
        List<List<Double>> boxes = []
        for (int y = 0; y < H; y++) for (int z = 0; z < N; z++) for (int x = 0; x < N; x++) {
            if (!full[x][y][z]) continue
            int x2 = x
            while (x2 + 1 < N && full[x2 + 1][y][z]) x2++
            int z2 = z
            while (z2 + 1 < N && (x..x2).every { full[it][y][z2 + 1] }) z2++
            int y2 = y
            while (y2 + 1 < H && (x..x2).every { xx -> (z..z2).every { zz -> full[xx][y2 + 1][zz] } }) y2++
            for (int a = x; a <= x2; a++) for (int b = y; b <= y2; b++) for (int c = z; c <= z2; c++) full[a][b][c] = false
            boxes << ([x - O, y, z - O, x2 + 1 - O, y2 + 1, z2 + 1 - O].collect { it as double })
        }
        return boxes
    }

    static BbModel read(Map data, boolean block) { read(data, block, true) }

    /**
     * @param keepDisplay false pour un item : on ignore l'affichage réglé dans Blockbench, le modèle est recentré
     *                    et l'affichage (inventaire, main, sol, cadre) est recalculé pour bien le voir.
     */
    static BbModel read(Map data, boolean block, boolean keepDisplay) { read(data, block, keepDisplay, false) }

    /** allowTall : un bloc de 32 à 48 px de haut devient un bloc haut (deux blocs), voir {@link #tall}. */
    static BbModel read(Map data, boolean block, boolean keepDisplay, boolean allowTall, boolean recadrer = true) {
        BbModel m = new BbModel()
        m.recadrer = recadrer
        m.tall = allowTall
        m.libre = data.rotations_libres == true
        m.convert(data, block, keepDisplay)
        return m
    }

    private void convert(Map data, boolean block, boolean keepDisplay) {
        Map meta = data.meta instanceof Map ? data.meta as Map : [:]
        Map resolution = data.resolution instanceof Map ? data.resolution as Map : [:]
        double resW = num(resolution.width, 16), resH = num(resolution.height, 16)

        // ---- Textures ----
        List texList = data.textures instanceof List ? data.textures as List : []
        List<double[]> uvSize = []
        texList.each { t ->
            Map tex = t as Map
            String src = tex.source instanceof String ? tex.source : ''
            int comma = src.indexOf(',')
            if (!src.startsWith('data:image/png') || comma < 0) throw new IllegalArgumentException(
                    "la texture « ${tex.name} » n'est pas enregistrée dans le fichier (dans Blockbench : clic droit sur la texture > « Intégrer au projet », puis réenregistre).")
            textures << Base64.mimeDecoder.decode(src.substring(comma + 1))
            double uvW = num(tex.uv_width, resW), uvH = num(tex.uv_height, resH)
            uvSize << ([uvW, uvH] as double[])
            // Texture animée (Blockbench) : plusieurs images de même taille empilées en hauteur.
            double w = num(tex.width, 0), h = num(tex.height, 0)
            double frameH = w * uvH / uvW
            int frames = frameH > 0 ? (int) Math.round(h / frameH) : 1
            if (frames > 1 && Math.abs(frames * frameH - h) < 0.5) {
                Map anim = [frametime: Math.max(1, num(tex.frame_time, 1) as int)]
                if (tex.frame_interpolate == true) anim.interpolate = true
                animations << anim
            } else {
                animations << null
            }
        }
        if (!textures) throw new IllegalArgumentException('le modèle n\'a aucune texture.')

        // ---- Groupe « porte » (facultatif) ----
        Map groupsByUuid = [:]
        if (data.groups instanceof List) (data.groups as List).each { g -> if (g instanceof Map && g.uuid) groupsByUuid[g.uuid] = g }
        Set<String> doorUuids = [] as Set
        List doorOrigin = null
        Map<String, String> mobileUuids = [:]
        Map<String, List> mobileOrigins = [:]
        Closure walk
        walk = { def node, boolean inDoor, String mobile ->
            if (node instanceof String) {
                if (inDoor) doorUuids << node
                if (mobile) mobileUuids[node] = mobile
                return
            }
            if (!(node instanceof Map)) return
            Map g = node as Map
            Map info = g.name ? g : (groupsByUuid[g.uuid] ?: g) as Map
            String gname = info.name instanceof String ? (info.name as String).trim().toLowerCase() : ''
            boolean isDoor = inDoor || gname == 'porte' || gname == 'tiroir'
            if (isDoor && !inDoor) {
                doorOrigin = info.origin instanceof List ? info.origin as List : [8, 8, 8]
                drawer = gname == 'tiroir'
            }
            if (!mobile && gname.startsWith('mobile_')) {
                mobile = gname.substring(7)
                mobileOrigins[mobile] = info.origin instanceof List ? info.origin as List : [8, 8, 8]
            }
            (g.children instanceof List ? g.children as List : []).each { walk(it, isDoor, mobile) }
        }
        (data.outliner instanceof List ? data.outliner as List : []).each { walk(it, false, null) }

        // ---- Cubes ----
        List raw = (data.elements instanceof List ? data.elements as List : []).findAll { e ->
            Map el = e as Map
            if ((el.type ?: 'cube') != 'cube') { notes << "forme libre (mesh) « ${el.name} » ignorée"; return false }
            return el.from instanceof List && el.to instanceof List && el.export != false && el.visibility != false
        }
        if (!raw) throw new IllegalArgumentException('aucun cube exportable (les formes libres « mesh » ne sont pas possibles dans Minecraft).')

        double[] lo = [Double.MAX_VALUE] * 3 as double[], hi = [-Double.MAX_VALUE] * 3 as double[]
        raw.each { e ->
            for (int i = 0; i < 3; i++) {
                double a = num(e.from[i], 0), b = num(e.to[i], 0)
                lo[i] = Math.min(lo[i], Math.min(a, b)); hi[i] = Math.max(hi[i], Math.max(a, b))
            }
        }

        // Placement : les modèles "free" sont centrés sur 0, ceux "java_block" sur 8.
        boolean javaBlock = (meta.model_format ?: 'free') == 'java_block'
        double ext = (0..2).collect { hi[it] - lo[it] }.max()
        double scale = ext > 48 ? 48d / ext : 1d
        boolean inRange = (0..2).every { lo[it] >= -16 && hi[it] <= 32 }
        Map srcDisplay = keepDisplay && data.display instanceof Map && !(data.display as Map).isEmpty() ? data.display as Map : null
        double[] offset = new double[3]
        // Bloc haut : posé au sol, mais dessiné depuis le bloc du dessus (de -16 à 32).
        double height = hi[1] - lo[1]
        tall = tall && block && javaBlock && height > 32 && height <= 48 && [0, 2].every { lo[it] >= -16 && hi[it] <= 32 }
        if (tall) {
            offset = [0, -16 - lo[1], 0] as double[]
        } else if (javaBlock && inRange && (block || srcDisplay)) {
            offset = [0, 0, 0] as double[]
        } else {
            // Bloc : centré et posé au sol. Item sans affichage prévu : centré, pour être bien cadré en main et dans l'inventaire.
            for (int i = 0; i < 3; i++) {
                double size = (hi[i] - lo[i]) * scale
                double start = (block && i == 1 && size <= 32) ? 0 : 8 - size / 2
                offset[i] = start - lo[i] * scale
            }
            if (scale < 1) notes << "modèle trop grand (${fmt(ext)} px) : réduit à ${Math.round(scale * 100)} % puis agrandi à l'affichage"
        }
        def place = { int axis, def v -> clamp(num(v, 0) * scale + offset[axis], -16, 32) }

        for (int i = 0; i < 3; i++) { min[i] = lo[i] * scale + offset[i]; max[i] = hi[i] * scale + offset[i] }
        if (doorOrigin != null) doorPivot = (0..2).collect { place(it, doorOrigin[it]) } as double[]
        mobileOrigins.each { String nom, List o -> mobiles[nom] = [indices: [], pivot: (0..2).collect { place(it, o[it]) }] }
        Set<Double> doorAngles = [] as Set

        raw.each { e ->
            Map el = e as Map
            List<Double> from = (0..2).collect { place(it, Math.min(num(el.from[it], 0), num(el.to[it], 0))) }
            List<Double> to = (0..2).collect { place(it, Math.max(num(el.from[it], 0), num(el.to[it], 0))) }
            Map out = [from: from, to: to]
            if (el.shade == false) out.shade = false   // pas d'ombrage (flammes, lumières)
            // Cube lumineux (« Light Emission » dans Blockbench) : il reste éclairé même dans le noir.
            int glow = Math.max(0, Math.min(15, num(el.light_emission, 0) as int))
            if (glow > 0) out.neoforge_data = [block_light: glow, sky_light: glow, ambient_occlusion: false]

            List rot = el.rotation instanceof List ? el.rotation as List : [0, 0, 0]
            int axis = (0..2).max { Math.abs(num(rot[it], 0)) }
            double angle = num(rot[axis], 0)
            if (libre && el.rotation instanceof List && (0..2).any { Math.abs(num(rot[it], 0)) > 1e-6 }) {
                List origin = el.origin instanceof List ? el.origin as List : [8, 8, 8]
                out.rotation = [origin: (0..2).collect { place(it, origin[it]) }, m: matrice(rot)]
            } else if (Math.abs(angle) > 1e-6) {
                double snapped = ANGLES.min { Math.abs(it - angle) }
                if (Math.abs(snapped - angle) > 0.01 || (0..2).count { it != axis && Math.abs(num(rot[it], 0)) > 1e-6 } > 0) {
                    notes << "rotation de « ${el.name} » arrondie à ${fmt(snapped)}°"
                }
                if (snapped != 0d) {
                    List origin = el.origin instanceof List ? el.origin as List : [8, 8, 8]
                    out.rotation = [origin: (0..2).collect { place(it, origin[it]) }, axis: ['x', 'y', 'z'][axis],
                                    angle : snapped]
                    if (el.rescale == true) out.rotation.rescale = true
                }
            }

            Map faces = [:]
            Map srcFaces = el.faces instanceof Map ? el.faces as Map : [:]
            FACES.each { name ->
                Map f = srcFaces[name] instanceof Map ? srcFaces[name] as Map : null
                if (f == null || f.texture == null || f.texture == false) return
                int t = f.texture instanceof Number ? (f.texture as Number).intValue() : -1
                if (t < 0 || t >= textures.size()) return
                List uv = f.uv instanceof List ? f.uv as List : [0, 0, 0, 0]
                double kx = 16d / uvSize[t][0], ky = 16d / uvSize[t][1]
                Map face = [uv: [r(num(uv[0], 0) * kx), r(num(uv[1], 0) * ky), r(num(uv[2], 0) * kx), r(num(uv[3], 0) * ky)].collect { clamp(it, 0, 16) },
                            texture: "#${t}".toString()]
                int frot = num(f.rotation, 0) as int
                if (frot in [90, 180, 270]) face.rotation = frot
                if (f.tint != null && f.tint instanceof Number && (f.tint as Number).intValue() >= 0) face.tintindex = (f.tint as Number).intValue()
                faces[name] = face
            }
            if (!faces) return
            out.faces = faces
            if (doorPivot != null && el.uuid in doorUuids) {
                // Rotation de toute la porte autour de son axe (charnière) : c'est l'angle d'ouverture.
                Map rotation = out.rotation as Map
                boolean swing = rotation && rotation.axis == 'y' && (0..2).every { Math.abs((rotation.origin[it] as double) - doorPivot[it]) < 0.01 }
                doorAngles << (swing ? rotation.angle as double : 0d)
                doorIndices << elements.size()
            }
            String mobile = mobileUuids[el.uuid]
            if (mobile) (mobiles[mobile].indices as List) << elements.size()
            elements << out
            names << (el.name ?: '').toString()
        }
        if (doorAngles.size() > 1) throw new IllegalArgumentException('les cubes du groupe « porte » doivent tous avoir la même rotation (autour de Y, depuis l\'origine du groupe).')
        if (doorAngles) doorAngle = doorAngles.first()
        if (doorPivot != null && !doorIndices) doorPivot = null
        if (!elements) throw new IllegalArgumentException('aucun cube n\'a de face texturée.')
        if (recadrer) Recadrage.appliquer(elements, textures, animations)

        double[] size = (0..2).collect { (hi[it] - lo[it]) * scale } as double[]
        display = buildDisplay(srcDisplay, scale, block, size)
    }

    /** L'affichage (main, inventaire, sol...) : celui de Blockbench s'il existe, sinon un affichage ajusté à la taille du modèle. */
    private static Map buildDisplay(Map source, double scale, boolean block, double[] dims) {
        double k = 1d / scale
        Map out = [:]
        if (source) {
            DISPLAY_SLOTS.each { slot ->
                Map d = source[slot] instanceof Map ? source[slot] as Map : null
                if (!d) return
                Map t = [:]
                if (d.rotation instanceof List) t.rotation = (d.rotation as List).collect { r(num(it, 0)) }
                if (d.translation instanceof List) t.translation = (d.translation as List).collect { clamp(r(num(it, 0)), -80, 80) }
                List s = d.scale instanceof List ? d.scale as List : [1, 1, 1]
                t.scale = s.collect { clamp(r(num(it, 1) * k), 0, 4) }
                out[slot] = t
            }
            double big = dims.max()
            if (out && block && big > 16) {
                // Bloc de plus d'un bloc : réduit dans l'inventaire pour tenir dans sa case.
                Map gui = (out.gui ?: [rotation: [30, 225, 0], translation: [0, 0, 0]]) as Map
                gui.scale = sc(0.625, 16d / big)
                out.gui = gui
            }
            if (out) return out
        }
        double size = Math.max(dims.max(), 1d)
        if (block && size <= 16) return null   // l'affichage standard des blocs convient
        // Ajusté pour qu'un petit objet ne soit pas minuscule et qu'un grand ne déborde pas.
        double fit = Math.min(16d / size, 2.5d)
        boolean tall = !block && dims[1] >= 3 * Math.max(dims[0], dims[2])
        if (tall) {
            // Long et fin (arme, outil, bâton) : tenu comme une épée, en diagonale dans l'inventaire.
            double f = Math.min(22d / size, 2.5d)
            return [gui                  : [rotation: [0, 0, -45], translation: [0, 0, 0], scale: sc(0.62, f)],
                    ground               : [rotation: [0, 0, 0], translation: [0, 2, 0], scale: sc(0.4, f)],
                    fixed                : [rotation: [0, 0, -45], translation: [0, 0, 0], scale: sc(0.6, f)],
                    thirdperson_righthand: [rotation: [0, -90, 10], translation: [0, 4, 0.5], scale: sc(0.85 * 0.6, f)],
                    thirdperson_lefthand : [rotation: [0, 90, -10], translation: [0, 4, 0.5], scale: sc(0.85 * 0.6, f)],
                    firstperson_righthand: [rotation: [0, -90, -20], translation: [1.13, 3.2, 1.13], scale: sc(0.68 * 0.6, f)],
                    firstperson_lefthand : [rotation: [0, 90, 20], translation: [1.13, 3.2, 1.13], scale: sc(0.68 * 0.6, f)]]
        }
        if (block) {
            return [gui                  : [rotation: [30, 225, 0], translation: [0, 0, 0], scale: sc(0.625, fit)],
                    ground               : [rotation: [0, 0, 0], translation: [0, 3, 0], scale: sc(0.25, fit)],
                    fixed                : [rotation: [0, 0, 0], translation: [0, 0, 0], scale: sc(0.5, fit)],
                    thirdperson_righthand: [rotation: [75, 45, 0], translation: [0, 2.5, 0], scale: sc(0.375, fit)],
                    thirdperson_lefthand : [rotation: [75, 45, 0], translation: [0, 2.5, 0], scale: sc(0.375, fit)],
                    firstperson_righthand: [rotation: [0, 45, 0], translation: [0, 0, 0], scale: sc(0.4, fit)],
                    firstperson_lefthand : [rotation: [0, 225, 0], translation: [0, 0, 0], scale: sc(0.4, fit)]]
        }
        // Item 3D : dans l'inventaire, vue en 3/4 comme un bloc, agrandi pour remplir la case (15 px sur 16)
        // d'après sa taille réelle à l'écran ; en main, taille proche d'un objet tenu (ni minuscule ni énorme).
        double guiScale = Math.min(15d / guiExtent(dims), 4d)
        double hand = Math.max(0.6d, Math.min(12d / size, 2.2d))
        return [gui                  : [rotation: [30, 225, 0], translation: [0, 0, 0], scale: [r(guiScale)] * 3],
                ground               : [rotation: [0, 0, 0], translation: [0, 3, 0], scale: sc(0.25, hand)],
                fixed                : [rotation: [0, 0, 0], translation: [0, 0, 0], scale: [r(Math.min(12d / size, 2.5d) * 0.75d)] * 3],
                head                 : [rotation: [0, 0, 0], translation: [0, 0, 0], scale: sc(0.6, hand)],
                thirdperson_righthand: [rotation: [75, 45, 0], translation: [0, 2.5, 0], scale: sc(0.375, hand)],
                thirdperson_lefthand : [rotation: [75, 45, 0], translation: [0, 2.5, 0], scale: sc(0.375, hand)],
                firstperson_righthand: [rotation: [0, 45, 0], translation: [0, 1, 0], scale: sc(0.4, hand)],
                firstperson_lefthand : [rotation: [0, 225, 0], translation: [0, 1, 0], scale: sc(0.4, hand)]]
    }

    /** Taille à l'écran (en pixels de bloc) d'une boîte de dimensions dims vue avec la rotation d'inventaire [30, 225, 0]. */
    static double guiExtent(double[] dims) {
        double ry = Math.toRadians(225), rx = Math.toRadians(30)
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE
        for (int i = 0; i < 8; i++) {
            double x = ((i & 1) ? 0.5d : -0.5d) * dims[0], y = ((i & 2) ? 0.5d : -0.5d) * dims[1], z = ((i & 4) ? 0.5d : -0.5d) * dims[2]
            double x1 = x * Math.cos(ry) + z * Math.sin(ry), z1 = -x * Math.sin(ry) + z * Math.cos(ry)
            double y2 = y * Math.cos(rx) - z1 * Math.sin(rx)
            minX = Math.min(minX, x1); maxX = Math.max(maxX, x1); minY = Math.min(minY, y2); maxY = Math.max(maxY, y2)
        }
        return Math.max(Math.max(maxX - minX, maxY - minY), 1d)
    }

    private static List<Double> sc(double base, double f) { [clamp(r(base * f), 0, 4)] * 3 }

    /** Le modèle JSON Minecraft, avec les textures nommées "<prefixe>_<n>". */
    Map model(String texturePrefix, String parent) {
        return modelOf(elements, texturePrefix, parent, true)
    }

    /** Le modèle sans certains cubes (ceux dont le nom Blockbench commence comme {@code sans}). */
    Map modelWithout(java.util.regex.Pattern sans, String texturePrefix, String parent) {
        return modelOf((0..<elements.size()).findAll { !sans.matcher(names[it]).lookingAt() }.collect { elements[it] }, texturePrefix, parent, false)
    }

    /** Comme {@link #modelWithout}, reposé au sol (y = 0). */
    Map modelWithoutOnGround(java.util.regex.Pattern sans, String texturePrefix, String parent) {
        List<Map> els = (0..<elements.size()).findAll { !sans.matcher(names[it]).lookingAt() }.collect { elements[it] }
        double low = els.collect { Map e -> Math.min(e.from[1] as double, e.to[1] as double) }.min()
        def down = { List p -> [p[0], r((p[1] as double) - low), p[2]] }
        return modelOf(els.collect { Map e ->
            Map c = new LinkedHashMap(e)
            c.from = down(e.from as List)
            c.to = down(e.to as List)
            if (e.rotation) c.rotation = new LinkedHashMap(e.rotation as Map) + [origin: down((e.rotation as Map).origin as List)]
            return c
        }, texturePrefix, parent, true)
    }

    /** Le modèle sans la porte (la porte est dessinée à part pour pouvoir pivoter). */
    Map bodyModel(String texturePrefix, String parent) {
        return modelOf((0..<elements.size()).findAll { !(it in doorIndices) }.collect { elements[it] }, texturePrefix, parent, true)
    }

    /** Le modèle sans ces pièces mobiles. */
    Map modelWithoutMobiles(Collection<String> noms, String texturePrefix, String parent) {
        Set<Integer> sans = noms.collectMany { mobiles[it].indices as List } as Set
        return modelOf((0..<elements.size()).findAll { !(it in sans) }.collect { elements[it] }, texturePrefix, parent, true)
    }

    /** Une pièce mobile seule. */
    Map mobileModel(String nom, String texturePrefix) {
        return modelOf((mobiles[nom].indices as List).collect { int i -> elements[i] }, texturePrefix, null, false)
    }

    /** La porte seule, fermée (sans sa rotation d'ouverture). */
    Map doorModel(String texturePrefix) {
        List<Map> door = doorIndices.collect { int i ->
            Map e = new LinkedHashMap(elements[i])
            Map rotation = e.rotation as Map
            if (rotation && rotation.axis == 'y' && (0..2).every { Math.abs((rotation.origin[it] as double) - doorPivot[it]) < 0.01 }) e.remove('rotation')
            return e
        }
        return modelOf(door, texturePrefix, null, false)
    }

    /** Rotation Blockbench (x, puis y, puis z, en degrés) : matrice 3 x 3, ligne par ligne. */
    private static List<Double> matrice(List rot) {
        double a = Math.toRadians(num(rot[0], 0)), b = Math.toRadians(num(rot[1], 0)), c = Math.toRadians(num(rot[2], 0))
        double ca = Math.cos(a), sa = Math.sin(a), cb = Math.cos(b), sb = Math.sin(b), cc = Math.cos(c), sc = Math.sin(c)
        return [cc * cb, cc * sb * sa - sc * ca, cc * sb * ca + sc * sa,
                sc * cb, sc * sb * sa + cc * ca, sc * sb * ca - cc * sa,
                -sb, cb * sa, cb * ca]
    }

    /**
     * Rotations libres : Minecraft n'accepte qu'un axe et des pas de 22,5° par cube. On range donc les cubes par rotation,
     * chaque paquet devient un morceau (neoforge:composite) droit, que NeoForge tourne en entier.
     */
    private Map modelLibre(List<Map> els, String texturePrefix, String parent, boolean withDisplay) {
        Map m = modelOf(els.findAll { !(it.rotation as Map)?.m }, texturePrefix, parent, withDisplay)
        Map fixe = [textures: m.textures, render_type: m.render_type, ambientocclusion: false, elements: m.remove('elements')]
        Map enfants = fixe.elements ? [fixe: fixe] : [:]
        els.findAll { (it.rotation as Map)?.m }.groupBy { Map e -> ((e.rotation as Map).m as List).collect { r(it as double) } }.values().eachWithIndex { List<Map> paquet, int n ->
            List<Double> q = (paquet[0].rotation as Map).m as List<Double>
            // Centre du paquet : le morceau est dessiné autour de (8, 8, 8), puis tourné et remis à sa place.
            List<Double> centre = (0..2).collect { int i -> (paquet.sum { ((it.rotation as Map).origin as List)[i] as double } as double) / paquet.size() }
            List<Map> cubes = paquet.collect { Map e ->
                List o = (e.rotation as Map).origin as List
                List<Double> w = (0..2).collect { (o[it] as double) - centre[it] }
                List<Double> d = (0..2).collect { int i -> 8 - (o[i] as double) + (0..2).sum { int k -> q[3 * k + i] * w[k] } as double }
                Map c = new LinkedHashMap(e)
                c.remove('rotation')
                c.from = (0..2).collect { r((e.from[it] as double) + d[it]) }
                c.to = (0..2).collect { r((e.to[it] as double) + d[it]) }
                return c
            }
            List<Double> pos = (0..2).collect { int i -> r((centre[i] - (0..2).sum { int k -> q[3 * i + k] * 8 }) / 16 as double) }
            enfants["m${n}".toString()] = [textures: m.textures, render_type: m.render_type, ambientocclusion: false, elements: cubes,
                                           transform: [origin: 'corner', translation: pos, rotation: quaternion(q)]]
        }
        m.loader = 'neoforge:composite'
        m.ambientocclusion = false
        m.children = enfants
        return m
    }

    private static List<Double> quaternion(List<Double> m) {
        double[] v = [1 + m[0] - m[4] - m[8], 1 - m[0] + m[4] - m[8], 1 - m[0] - m[4] + m[8], 1 + m[0] + m[4] + m[8]] as double[]
        int k = (0..3).max { v[it] }
        List<Double> q = k == 3 ? [m[7] - m[5], m[2] - m[6], m[3] - m[1], v[3]]
                : k == 0 ? [v[0], m[1] + m[3], m[2] + m[6], m[7] - m[5]]
                : k == 1 ? [m[1] + m[3], v[1], m[5] + m[7], m[2] - m[6]]
                : [m[2] + m[6], m[5] + m[7], v[2], m[3] - m[1]]
        double n = Math.sqrt(q.sum { it * it } as double)
        return q.collect { Math.round(it / n * 1000000d) / 1000000d }
    }

    private Map modelOf(List<Map> els, String texturePrefix, String parent, boolean withDisplay) {
        if (els.any { (it.rotation as Map)?.m }) return modelLibre(els, texturePrefix, parent, withDisplay)
        Map tex = [particle: "${texturePrefix}_0".toString()]
        textures.eachWithIndex { byte[] b, int i -> tex["${i}".toString()] = "${texturePrefix}_${i}".toString() }
        Map m = [:]
        if (parent) m.parent = parent
        m.render_type = 'minecraft:cutout'
        m.textures = tex
        m.elements = els
        // Cubes qui dépassent du bloc : l'ombrage doux (AO) de Minecraft extrapole la lumière hors du bloc
        // et peut rendre des faces entières noires. On le coupe pour ces modèles.
        if (els.any { Map e -> (0..2).any { (e.from[it] as double) < 0 || (e.to[it] as double) > 16 } }) m.ambientocclusion = false
        if (withDisplay && display) m.display = display
        return m
    }

    private static double num(def v, double fallback) {
        if (v instanceof Number) return (v as Number).doubleValue()
        if (v instanceof String) { try { return Double.parseDouble(v as String) } catch (Exception ignored) {} }
        return fallback
    }

    private static double clamp(double v, double lo, double hi) { Math.max(lo, Math.min(hi, v)) }

    private static double r(double v) { Math.round(v * 10000d) / 10000d }

    private static String fmt(double v) { (Math.round(v * 10) / 10d).toString() }
}
