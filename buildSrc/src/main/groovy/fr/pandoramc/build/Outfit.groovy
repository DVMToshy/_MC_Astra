package fr.pandoramc.build

import javax.imageio.ImageIO
import java.awt.RenderingHints
import java.awt.image.BufferedImage

/**
 * Convertit une tenue Blockbench (.bbmodel, format libre, avec des "mesh") en géométrie portée par le joueur.
 *
 * Les tenues sont modélisées autour d'un Steve (groupe "steve", ignoré) : chaque cube ou mesh est rattaché
 * à la partie du corps la plus proche (tête, torse, bras, jambes) pour suivre ses mouvements en jeu, puis rangé
 * dans un emplacement d'armure :
 *   tête -> head, torse + bras -> chest, jambes -> legs, chaussures (bas des jambes) -> feet.
 *
 * Les coordonnées produites sont celles des modèles de Minecraft (pixels, y vers le bas),
 * relatives au pivot de chaque partie du corps : le mod n'a plus qu'à suivre la pose du joueur.
 */
class Outfit {
    static final List<String> SLOTS = ['head', 'chest', 'legs', 'feet']
    /** Pivots des parties du modèle de joueur de Minecraft (en pixels). */
    static final Map<String, double[]> PIVOTS = [
            head     : [0, 0, 0] as double[], body: [0, 0, 0] as double[],
            right_arm: [-5, 2, 0] as double[], left_arm: [5, 2, 0] as double[],
            right_leg: [-1.9, 12, 0] as double[], left_leg: [1.9, 12, 0] as double[]]
    /** Centre de chaque partie, relatif à son pivot : sert à orienter les faces vers l'extérieur. */
    static final Map<String, double[]> CENTERS = [
            head     : [0, -4, 0] as double[], body: [0, 6, 0] as double[],
            right_arm: [-1, 4, 0] as double[], left_arm: [1, 4, 0] as double[],
            right_leg: [0, 6, 0] as double[], left_leg: [0, 6, 0] as double[]]
    static final Map<String, Double> HEIGHTS = [head: 8d, body: 12d, right_arm: 12d, left_arm: 12d, right_leg: 12d, left_leg: 12d]
    static final int MAX_TEXTURE = 512

    /** Textures PNG (réduites à 512 px max), dans l'ordre des indices du modèle. */
    List<byte[]> textures = []
    /** slot -> partie du corps -> faces. Une face = [texture, puis 4 × (x, y, z, u, v), puis normale (x, y, z)]. */
    Map<String, Map<String, List<List<Number>>>> pieces = [:]
    List<String> notes = []

    private List<double[]> uvSize = []
    /** Toute la tenue dans un seul emplacement (head, chest, legs ou feet), ou null pour découper. */
    String forcedSlot
    /** true : on garde le sens des faces du modèle (ordre des sommets) pour l'éclairage, au lieu de les tourner à l'opposé du centre de la partie du corps. */
    boolean modelNormals

    /**
     * @param origin point du sol, au centre des pieds du Steve, dans les coordonnées Blockbench ;
     *               null = trouvé à partir du groupe "steve" (ou centré sur la tenue s'il n'y en a pas).
     */
    static Outfit read(Map data, double[] origin, String forcedSlot = null, boolean modelNormals = false) {
        Outfit o = new Outfit()
        o.forcedSlot = forcedSlot
        o.modelNormals = modelNormals
        o.convert(data, origin)
        return o
    }

    // ------------------------------------------------------------------ conversion

    private static class Elem {
        String name
        List<Map> faces = []   // [tex: int, pts: List<double[]> (bb monde), uv: List<double[]> (0..1)]
        double[] lo = [Double.MAX_VALUE] * 3 as double[], hi = [-Double.MAX_VALUE] * 3 as double[]
        String bone
        String slot
        /** Partie du corps imposée par un groupe « os_<partie> » (ex. os_right_arm), sinon null. */
        String forcedBone

        void grow(double[] p) { for (int i = 0; i < 3; i++) { lo[i] = Math.min(lo[i], p[i]); hi[i] = Math.max(hi[i], p[i]) } }
        double c(int i) { (lo[i] + hi[i]) / 2 }
    }

    private void convert(Map data, double[] originArg) {
        Map resolution = data.resolution instanceof Map ? data.resolution as Map : [:]
        double resW = num(resolution.width, 16), resH = num(resolution.height, 16)

        List texList = data.textures instanceof List ? data.textures as List : []
        texList.each { t ->
            Map tex = t as Map
            String src = tex.source instanceof String ? tex.source : ''
            int comma = src.indexOf(',')
            if (!src.startsWith('data:image/png') || comma < 0) throw new IllegalArgumentException(
                    "la texture « ${tex.name} » n'est pas enregistrée dans le fichier (dans Blockbench : clic droit sur la texture > « Intégrer au projet », puis réenregistre).")
            textures << shrink(Base64.mimeDecoder.decode(src.substring(comma + 1)))
            uvSize << ([num(tex.uv_width, resW), num(tex.uv_height, resH)] as double[])
        }
        if (!textures) throw new IllegalArgumentException('le modèle n\'a aucune texture.')

        Map<String, Map> byUuid = [:]
        (data.elements instanceof List ? data.elements as List : []).each { e -> byUuid[(e as Map).uuid as String] = e as Map }

        // Parcours des groupes : on applique leurs rotations, on met de côté le Steve de référence.
        List<Elem> elems = []
        double[][] steve = null
        Set<String> seen = [] as Set
        def walk
        walk = { List children, List<Map> chain, boolean inSteve ->
            children.each { c ->
                if (c instanceof Map) {
                    Map g = c as Map
                    boolean st = inSteve || ((g.name ?: '') as String).toLowerCase().startsWith('steve')
                    walk(g.children instanceof List ? g.children as List : [], chain + [g], st)
                } else {
                    Map el = byUuid[c as String]
                    if (el == null) return
                    seen << (c as String)
                    if (inSteve) {
                        if ((el.type ?: 'cube') == 'cube' && el.name == 'body' && el.from instanceof List) {
                            steve = [(el.from as List).collect { num(it, 0) } as double[], (el.to as List).collect { num(it, 0) } as double[]] as double[][]
                        }
                        return
                    }
                    Elem out = element(el, chain)
                    if (out != null) {
                        String g = chain ? ((chain[-1].name ?: '') as String) : ''
                        if (g.startsWith('os_') && PIVOTS.containsKey(g.substring(3))) out.forcedBone = g.substring(3)
                        elems << out
                    }
                }
            }
        }
        walk(data.outliner instanceof List ? data.outliner as List : [], [], false)
        // Éléments hors de tout groupe (outliner incomplet).
        byUuid.each { uuid, el -> if (!(uuid in seen)) { Elem out = element(el, []); if (out != null) elems << out } }
        if (!elems) throw new IllegalArgumentException('aucune face texturée (les faces sans texture et les éléments cachés sont ignorés).')

        // ---- Repère : le sol au centre des pieds du Steve ----
        double[] origin = originArg
        if (origin == null && steve != null) {
            // Le torse du Steve fait 12 px de haut et commence 12 px au-dessus du sol.
            origin = [(steve[0][0] + steve[1][0]) / 2, steve[0][1] - 12, (steve[0][2] + steve[1][2]) / 2] as double[]
        }
        if (origin == null) {
            double[] lo = [Double.MAX_VALUE] * 3 as double[], hi = [-Double.MAX_VALUE] * 3 as double[]
            elems.each { e -> for (int i = 0; i < 3; i++) { lo[i] = Math.min(lo[i], e.lo[i]); hi[i] = Math.max(hi[i], e.hi[i]) } }
            origin = [(lo[0] + hi[0]) / 2, -0.5, (lo[2] + hi[2]) / 2] as double[]
            notes << "pas de Steve de référence : tenue centrée sur (${fmt(origin[0])}, ${fmt(origin[1])}, ${fmt(origin[2])})"
        }

        // ---- Partie du corps de chaque élément (d'après son centre) ----
        elems.each { e ->
            e.lo = [e.lo[0] - origin[0], e.lo[1] - origin[1], e.lo[2] - origin[2]] as double[]
            e.hi = [e.hi[0] - origin[0], e.hi[1] - origin[1], e.hi[2] - origin[2]] as double[]
            double x = e.c(0), y = e.c(1)
            // Dans Blockbench, le bras droit du joueur est du côté des x positifs.
            // Sous la taille, ce qui est à cheval sur les deux jambes (bas d'une robe, couture centrale) reste au torse.
            if (y >= 24) e.bone = 'head'
            else if (y >= 12 && Math.abs(x) > 4) e.bone = x > 0 ? 'right_arm' : 'left_arm'
            else if (y >= 12 || Math.abs(x) < 0.5) e.bone = 'body'
            else e.bone = x > 0 ? 'right_leg' : 'left_leg'
            if (e.forcedBone) e.bone = e.forcedBone
            e.slot = e.bone == 'head' ? 'head' : (e.bone.endsWith('_leg') ? 'legs' : 'chest')
        }
        if (forcedSlot) elems.each { it.slot = forcedSlot }
        // Chaussures : ce qui reste près du sol, sauf si c'est le bas d'un pantalon (contenu dans un élément plus grand).
        List<Elem> legs = elems.findAll { it.slot == 'legs' }
        legs.each { e ->
            if (forcedSlot || e.hi[1] >= 4) return
            boolean inside = legs.any { o -> o != e && o.hi[1] >= 4 && (0..2).every { i -> e.lo[i] >= o.lo[i] - 0.5 && e.hi[i] <= o.hi[i] + 0.5 } }
            if (!inside) e.slot = 'feet'
        }

        // ---- Faces en coordonnées Minecraft, relatives au pivot de la partie du corps ----
        elems.each { e ->
            double[] pivot = PIVOTS[e.bone], center = CENTERS[e.bone]
            Map<String, List<List<Number>>> bones = pieces.computeIfAbsent(e.slot) { [:] }
            List<List<Number>> list = bones.computeIfAbsent(e.bone) { [] }
            e.faces.each { f ->
                List<double[]> pts = (f.pts as List<double[]>).collect { p ->
                    [-(p[0] - origin[0]) - pivot[0], 24 - (p[1] - origin[1]) - pivot[1], (p[2] - origin[2]) - pivot[2]] as double[]
                }
                List<double[]> uv = f.uv as List<double[]>
                List<Integer> order = sortPolygon(pts)
                if (order == null) return
                double[] n = newell(order.collect { pts[it] })
                double[] mid = [0, 0, 0] as double[]
                order.each { i -> for (int k = 0; k < 3; k++) mid[k] += pts[i][k] / order.size() }
                // Faces tournées vers l'extérieur de la partie du corps (pour l'éclairage).
                boolean flip = (0..2).sum { k -> n[k] * (mid[k] - center[k]) } < 0
                if (modelNormals) {
                    // Sens du modèle : sans ça, le dessus d'une chaussure (sous le centre de la jambe) est éclairé comme un dessous.
                    double[] n0 = newell(pts)
                    double s = ((0..2).sum { k -> n[k] * n0[k] } as double) * (f.cube ? -1 : 1)
                    if (Math.abs(s) > 1e-9) flip = s < 0
                }
                if (flip) { n = n.collect { -it } as double[]; order = order.reverse() }
                if (order.size() == 3) order = order + [order[2]]
                List<Number> face = [f.tex as int]
                order.each { i -> face.addAll([r(pts[i][0]), r(pts[i][1]), r(pts[i][2]), r(uv[i][0], 5), r(uv[i][1], 5)]) }
                face.addAll([r(n[0], 3), r(n[1], 3), r(n[2], 3)])
                list << face
            }
        }
        pieces = pieces.findAll { slot, bones -> bones.values().any { !it.isEmpty() } }
        if (!pieces) throw new IllegalArgumentException('aucune face exploitable.')
    }

    /** Un cube ou un mesh, en coordonnées Blockbench "monde" (rotations comprises). */
    private Elem element(Map el, List<Map> chain) {
        if (el.visibility == false || el.export == false) return null
        String type = el.type ?: 'cube'
        Elem out = new Elem(name: el.name as String)
        double[] origin = vec(el.origin, [0, 0, 0])
        double[] rot = vec(el.rotation, [0, 0, 0])
        Closure<double[]> toWorld = { double[] p ->
            double[] q = add(origin, rotate(sub(p, origin), rot))
            for (int i = chain.size() - 1; i >= 0; i--) {
                Map g = chain[i]
                double[] go = vec(g.origin, [0, 0, 0])
                q = add(go, rotate(sub(q, go), vec(g.rotation, [0, 0, 0])))
            }
            return q
        }
        Map srcFaces = el.faces instanceof Map ? el.faces as Map : [:]
        if (type == 'mesh') {
            Map verts = el.vertices instanceof Map ? el.vertices as Map : [:]
            srcFaces.each { key, fv ->
                Map f = fv as Map
                int t = f.texture instanceof Number ? (f.texture as Number).intValue() : -1
                if (t < 0 || t >= textures.size()) return
                List keys = f.vertices instanceof List ? f.vertices as List : []
                if (keys.size() < 3 || keys.size() > 4) return
                Map uvs = f.uv instanceof Map ? f.uv as Map : [:]
                List<double[]> pts = [], uv = []
                for (def k : keys) {
                    if (!(verts[k] instanceof List)) return
                    double[] local = vec(verts[k], [0, 0, 0])
                    pts << toWorld(add(origin, local))
                    double[] u = vec(uvs[k], [0, 0])
                    uv << ([u[0] / uvSize[t][0], u[1] / uvSize[t][1]] as double[])
                }
                out.faces << [tex: t, pts: pts, uv: uv]
                pts.each { out.grow(it) }
            }
        } else if (type == 'cube' && el.from instanceof List && el.to instanceof List) {
            double inf = num(el.inflate, 0)
            double[] a = vec(el.from, [0, 0, 0]), b = vec(el.to, [0, 0, 0])
            double[] lo = (0..2).collect { Math.min(a[it], b[it]) - inf } as double[]
            double[] hi = (0..2).collect { Math.max(a[it], b[it]) + inf } as double[]
            // Coins de chaque face dans l'ordre haut-gauche, haut-droite, bas-droite, bas-gauche (vue de face).
            Map<String, List<List<Double>>> corners = [
                    north: [[hi[0], hi[1], lo[2]], [lo[0], hi[1], lo[2]], [lo[0], lo[1], lo[2]], [hi[0], lo[1], lo[2]]],
                    south: [[lo[0], hi[1], hi[2]], [hi[0], hi[1], hi[2]], [hi[0], lo[1], hi[2]], [lo[0], lo[1], hi[2]]],
                    east : [[hi[0], hi[1], hi[2]], [hi[0], hi[1], lo[2]], [hi[0], lo[1], lo[2]], [hi[0], lo[1], hi[2]]],
                    west : [[lo[0], hi[1], lo[2]], [lo[0], hi[1], hi[2]], [lo[0], lo[1], hi[2]], [lo[0], lo[1], lo[2]]],
                    up   : [[lo[0], hi[1], lo[2]], [hi[0], hi[1], lo[2]], [hi[0], hi[1], hi[2]], [lo[0], hi[1], hi[2]]],
                    down : [[lo[0], lo[1], hi[2]], [hi[0], lo[1], hi[2]], [hi[0], lo[1], lo[2]], [lo[0], lo[1], lo[2]]]]
            corners.each { name, cs ->
                Map f = srcFaces[name] instanceof Map ? srcFaces[name] as Map : null
                if (f == null) return
                int t = f.texture instanceof Number ? (f.texture as Number).intValue() : -1
                if (t < 0 || t >= textures.size()) return
                double[] uv = vec(f.uv, [0, 0, 0, 0])
                List<double[]> uvc = [[uv[0], uv[1]], [uv[2], uv[1]], [uv[2], uv[3]], [uv[0], uv[3]]].collect {
                    [it[0] / uvSize[t][0], it[1] / uvSize[t][1]] as double[]
                }
                int k = ((num(f.rotation, 0) as int) / 90) as int
                List<double[]> uvr = (0..3).collect { uvc[Math.floorMod(it - k, 4)] }
                List<double[]> pts = cs.collect { toWorld(it as double[]) }
                out.faces << [tex: t, pts: pts, uv: uvr, cube: true]
                pts.each { out.grow(it) }
            }
        }
        return out.faces ? out : null
    }

    // ------------------------------------------------------------------ géométrie

    /** Rotation Blockbench (degrés, ordre ZYX de three.js : X d'abord, puis Y, puis Z). */
    static double[] rotate(double[] v, double[] deg) {
        double x = v[0], y = v[1], z = v[2]
        double ax = Math.toRadians(deg[0]), ay = Math.toRadians(deg[1]), az = Math.toRadians(deg[2])
        if (ax != 0) { double c = Math.cos(ax), s = Math.sin(ax); double ny = y * c - z * s, nz = y * s + z * c; y = ny; z = nz }
        if (ay != 0) { double c = Math.cos(ay), s = Math.sin(ay); double nx = x * c + z * s, nz = -x * s + z * c; x = nx; z = nz }
        if (az != 0) { double c = Math.cos(az), s = Math.sin(az); double nx = x * c - y * s, ny = x * s + y * c; x = nx; y = ny }
        return [x, y, z] as double[]
    }

    /** Ordre des sommets autour du centre de la face (Blockbench ne les range pas toujours dans l'ordre). */
    static List<Integer> sortPolygon(List<double[]> pts) {
        if (pts.size() == 3) return [0, 1, 2]
        double[] n = null
        for (int i = 0; i < 4 && n == null; i++) {
            double[] c = cross(sub(pts[(i + 1) % 4], pts[i]), sub(pts[(i + 2) % 4], pts[i]))
            if (len(c) > 1e-9) n = c
        }
        if (n == null) return null
        double[] mid = [0, 0, 0] as double[]
        pts.each { p -> for (int k = 0; k < 3; k++) mid[k] += p[k] / 4 }
        double[] ax = sub(pts[0], mid)
        if (len(ax) < 1e-9) ax = sub(pts[1], mid)
        double[] ay = cross(n, ax)
        return (0..3).toList().sort { i ->
            double[] d = sub(pts[i], mid)
            Math.atan2(dot(d, ay), dot(d, ax))
        }
    }

    static double[] newell(List<double[]> pts) {
        double[] n = [0, 0, 0] as double[]
        for (int i = 0; i < pts.size(); i++) {
            double[] a = pts[i], b = pts[(i + 1) % pts.size()]
            n[0] += (a[1] - b[1]) * (a[2] + b[2]); n[1] += (a[2] - b[2]) * (a[0] + b[0]); n[2] += (a[0] - b[0]) * (a[1] + b[1])
        }
        double l = len(n)
        return l < 1e-12 ? [0, -1, 0] as double[] : [n[0] / l, n[1] / l, n[2] / l] as double[]
    }

    static double[] add(double[] a, double[] b) { [a[0] + b[0], a[1] + b[1], a[2] + b[2]] as double[] }
    static double[] sub(double[] a, double[] b) { [a[0] - b[0], a[1] - b[1], a[2] - b[2]] as double[] }
    static double dot(double[] a, double[] b) { a[0] * b[0] + a[1] * b[1] + a[2] * b[2] }
    static double len(double[] a) { Math.sqrt(dot(a, a)) }
    static double[] cross(double[] a, double[] b) { [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]] as double[] }

    // ------------------------------------------------------------------ sorties

    /** Boîte englobante d'une pièce, posée sur le modèle au repos (pixels Minecraft). */
    double[] bounds(String slot) {
        double[] lo = [Double.MAX_VALUE] * 3 as double[], hi = [-Double.MAX_VALUE] * 3 as double[]
        pieces[slot].each { bone, faces ->
            double[] p = PIVOTS[bone]
            faces.each { f -> for (int v = 0; v < 4; v++) for (int k = 0; k < 3; k++) {
                double x = (f[1 + v * 5 + k] as double) + p[k]
                lo[k] = Math.min(lo[k], x); hi[k] = Math.max(hi[k], x)
            } }
        }
        return (lo as List) + (hi as List) as double[]
    }

    /** Parties du corps assez couvertes (au moins un tiers de leur hauteur, ex. manches courtes) pour cacher la 2e couche du skin dessous. */
    List<String> covers(String slot) {
        pieces[slot].findAll { bone, faces ->
            if (!faces) return false
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE
            faces.each { f -> for (int v = 0; v < 4; v++) { double y = f[2 + v * 5] as double; lo = Math.min(lo, y); hi = Math.max(hi, y) } }
            return hi - lo >= HEIGHTS[bone] / 3 - 0.01
        }.keySet().toList()
    }

    private static byte[] shrink(byte[] png) {
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(png))
        if (img == null) throw new IllegalArgumentException('une texture n\'est pas une image PNG lisible.')
        int big = Math.max(img.width, img.height)
        if (big <= MAX_TEXTURE) return png
        double k = MAX_TEXTURE / (double) big
        int w = Math.max(1, (int) Math.round(img.width * k)), h = Math.max(1, (int) Math.round(img.height * k))
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        def g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(img, 0, 0, w, h, null)
        g.dispose()
        ByteArrayOutputStream bytes = new ByteArrayOutputStream()
        ImageIO.write(out, 'png', bytes)
        return bytes.toByteArray()
    }

    private static double[] vec(def v, List<Number> fallback) {
        List src = v instanceof List ? v as List : fallback
        return (0..<fallback.size()).collect { i -> num(i < src.size() ? src[i] : null, fallback[i] as double) } as double[]
    }

    private static double num(def v, double fallback) { v instanceof Number ? (v as Number).doubleValue() : fallback }

    private static Number r(double v, int digits = 4) { new BigDecimal(v).setScale(digits, BigDecimal.ROUND_HALF_UP).stripTrailingZeros() }

    private static String fmt(double v) { new BigDecimal(v).setScale(2, BigDecimal.ROUND_HALF_UP).stripTrailingZeros().toPlainString() }
}
