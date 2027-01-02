#version 330 compatibility
#include "/lib/plein_f.glsl"
#include "/lib/ombre.glsl"
#include "/lib/lumiere.glsl"
uniform sampler2D colortex0, colortex1, colortex2, colortex4, depthtex0;
/*
const int colortex0Format = RGBA16F;
const int colortex1Format = RGBA8;
const int colortex2Format = RGBA8;
const int colortex4Format = RGBA16F;
const int colortex5Format = RGBA16F;
const int colortex6Format = RGBA16F;
const float eyeBrightnessHalflife = 6.0;
const float ambientOcclusionLevel = 1.0;
*/
/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 c;
float recoins(vec3 v, vec3 n, float g) {
    float o = 0.0;
    for (int i = 0; i < 10; i++) {
        float r = (float(i) + g) / 10.0, a = float(i) * 2.399963 + g * 6.2832;
        float y = 1.0 - (float(i) + 0.5) / 10.0;
        vec3 q = normalize(vec3(cos(a) * sqrt(1.0 - y * y), sin(a) * sqrt(1.0 - y * y), y) + n * 1.01);
        if (dot(q, n) < 0.0) q = -q;
        vec3 p = v + q * mix(0.08, 0.95, r * r) + n * 0.03;
        vec4 e = gbufferProjection * vec4(p, 1.0); e.xyz = e.xyz / e.w * 0.5 + 0.5;
        if (e.x < 0.0 || e.y < 0.0 || e.x > 1.0 || e.y > 1.0) continue;
        float z = versVue(e.xy, textureLod(depthtex0, e.xy, 0.0).r).z;
        o += step(p.z + 0.02, z) * smoothstep(1.6, 0.4, abs(v.z - z));
    }
    return 1.0 - o / 10.0;
}
void main() {
    float z = texture(depthtex0, uv).r;
    bool loin = false;
#ifdef DISTANT_HORIZONS
    float zl = texture(dhDepthTex0, uv).r;
    loin = z >= 1.0 && zl < 1.0;
#endif
    if (z >= 1.0 && !loin) {
        vec3 d = dirMonde(versVue(uv, 1.0));
        vec3 col = ciel(d, S, L);
        vec4 n = vec4(0.0, 0.0, 0.0, 1.0);
#ifdef NUAGES
        n = vec4(0.0); vec2 px = 2.0 / vec2(viewWidth, viewHeight);
        for (int x = -1; x <= 2; x++) for (int y = -1; y <= 2; y++) n += texture(colortex4, uv + (vec2(x, y) - 0.5) * px);
        n /= 16.0;
#endif
        if (d.y > -0.02) col += (astres(d, S, L) + etoiles(d, S)) * n.a * n.a;
        c = vec4(col * n.a + n.rgb, 1.0);
        return;
    }
    bool main_ = z < 0.56;
    if (main_) z = ((z * 2.0 - 1.0) / MC_HAND_DEPTH) * 0.5 + 0.5;
    vec4 g1 = texture(colortex1, uv), g2 = texture(colortex2, uv);
    vec3 alb = texture(colortex0, uv).rgb, n = deocta(g1.xy), v = versVue(uv, z);
#ifdef DISTANT_HORIZONS
    if (loin) v = versVueLoin(uv, zl);
#endif
    vec3 p = versJoueur(v);
    int mat = int(g1.z * 255.0 + 0.5);
#ifdef DISTANT_HORIZONS
    if (mat == 4) {   // eau lointaine opaque : la meme couleur que dh_water, sans le fond
        vec3 vers = normalize(p), r = reflect(vers, n); r.y = abs(r.y);
        float f = 0.02 + 0.98 * pow(1.0 - max(dot(-vers, n), 0.0), 5.0), jour = g2.y * g2.y;
        vec3 fond = vec3(0.012, 0.050, 0.052) * (cS * max(D.y, 0.0) * 0.5 + cA * jour) * 1.5;
        c = vec4(mix(fond, ciel(r, S, L) * jour, f), 1.0);
        return;
    }
#endif
    // 1 = feuilles, 2 = herbe et fleurs, 3 = autres blocs, 0 = joueurs, creatures, objets
    bool dur = mat == 0 || mat == 3;
    float neige = 0.0;
    if (pNeige.y > 0.001 && mat > 0 && !main_) {
        vec3 w = p + cameraPosition;
        float tache = bruit3(w * vec3(0.55, 1.4, 0.55)) * 0.6 + bruit3(w * vec3(1.9, 3.0, 1.9)) * 0.25 + bruit3(w * 6.5) * 0.15;
        float dehors = smoothstep(0.72, 0.95, g2.y);
        float dessus = mat == 2 ? 0.62 : smoothstep(0.3, 0.75, n.y);
        float cote = n.y > -0.2 ? (mat == 1 ? 0.42 : 0.10) : 0.0;   // un peu de givre sur les cotes
        neige = smoothstep(0.0, 0.22, max(dessus, cote) * pNeige.y * 1.35 * dehors - tache * mix(1.0, 0.62, pNeige.y));
        float grainN = bruit3(w * 14.0);
        alb = mix(alb, vec3(0.80, 0.86, 0.94) * (0.93 + 0.07 * grainN), neige);
        if (dessus > 0.5 && mat != 2) {
            vec2 q = w.xz * 1.1; float e = 0.35, h = bruit2(q);
            n = normalize(n + neige * 0.22 * vec3(h - bruit2(q + vec2(e, 0.0)), 0.0, h - bruit2(q + vec2(0.0, e))));
        }
    }
    float grain = ign(gl_FragCoord.xy), nl = dot(n, D);
    float o = 0.0, face = max(nl, 0.0);
    if (mat == 1) face = max(face * 0.75 + 0.25, 0.0); else if (mat == 2) face = 0.35 + 0.65 * face;
    if (face > 0.0 && luma(cS) > 1e-5) {
        o = main_ ? ombreSimple(p + D * 0.3) : ombreDouce(p, dur ? n : D, face, grain);
        // hors de portee des ombres, une grotte reste noire
        o *= mix(1.0, smoothstep(0.55, 0.95, g2.y), smoothstep(shadowDistance * 0.55, shadowDistance * 0.9, length(p)));
        o = mix(1.0, o, pCiel.w);
        if (o > 0.0) o *= smoothstep(0.0, 0.12, g2.y + 0.02) * ombreNuages(p + cameraPosition, D);
    }
    // feuilles et herbes laissent passer le soleil quand on regarde vers lui
    float passe = !dur ? (1.0 - neige) * pow(max(dot(normalize(p), D), 0.0), 5.0) * 1.3 : 0.0;
    float ao = g2.z * g2.z;
    if (!main_ && !loin) ao *= mix(1.0, recoins(v, normalize(mat3(gbufferModelView) * n), grain), dur ? 1.0 : 0.35);
    vec3 lum = cS * o * (face + passe) + (lumiereCiel(g2.y, n, cA, cSol) + vec3(0.0011, 0.0013, 0.0018) * (1.0 + 90.0 * nightVision)) * ao;
    lum += lumiereBloc(g2.x) * mix(ao, 1.0, g2.x * 0.5);
    c = vec4(alb * lum + alb * vec3(1.0, 0.72, 0.42) * g1.w * 3.4, 1.0);
}
