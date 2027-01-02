#version 330 compatibility
#include "/lib/plein_f.glsl"
#include "/lib/ombre.glsl"
uniform sampler2D depthtex0;
uniform vec4 pLampe0, pLampe1, pLampe2, pLampe3, pLampe4, pLampe5, pLampe6, pLampe7, pLampe8, pLampe9;
uniform vec4 pFaisceau0, pFaisceau1, pFaisceau2, pVers0, pVers1, pVers2;
/* RENDERTARGETS: 5 */
layout(location = 0) out vec4 c;

uniform mat4 pSol0, pSol1, pSol2, pSol3;   // hauteur du sol : 8 x 8 points, un tous les 8 blocs
uniform vec4 pSolCoin;

float hauteur(int x, int z) {
    x = clamp(x, 0, 7); z = clamp(z, 0, 7);
    int i = x & 3, j = z & 3;
    if (x < 4) return z < 4 ? pSol0[i][j] : pSol1[i][j];
    return z < 4 ? pSol2[i][j] : pSol3[i][j];
}
/** Hauteur du sol sous ce point, par rapport a l'oeil : la brume suit les pentes. */
float solSous(vec2 q) {
    vec2 g = clamp((q - pSolCoin.xy) / 8.0, vec2(0.0), vec2(6.999)), i = floor(g), f = smoothstep(0.0, 1.0, g - i);
    int x = int(i.x), z = int(i.y);
    return mix(mix(hauteur(x, z), hauteur(x + 1, z), f.x), mix(hauteur(x, z + 1), hauteur(x + 1, z + 1), f.x), f.y);
}
/** Brume au point q (par rapport a l'oeil) : un tapis dechire qui rampe au sol, et au-dessus des bancs plus legers. */
float densite(vec3 q, float force) {
    float H = max(pBrume.y, 1.0), h = q.y - solSous(q.xz);
    if (h > H * 5.0) return force * 0.02;
    vec3 w = q + cameraPosition;
    float t = frameTimeCounter * pBrume.w;
    vec3 v = vec3(w.x + t * 0.55, h * 1.3 - t * 0.08, w.z + t * 0.25);
    float grand = bruit3(v * 0.035), moyen = bruit3(v * vec3(0.11, 0.16, 0.11) + 11.0);
    vec3 tord = v * vec3(0.26, 0.36, 0.26) + vec3(moyen * 2.4, 0.0, grand * 3.0);
    float fin = bruit3(tord) * 0.65 + bruit3(tord * 2.3) * 0.35;
    float haut = max(h, 0.0) / H;
    // tapis : tres dense sur un ou deux blocs, son dessus ondule
    float bosse = grand * 0.35 + moyen * 0.40 + fin * 0.35;
    float tapis = smoothstep(0.0, 0.26, bosse - 0.40 - haut * 0.42) * 4.2;
    float bancs = exp(-haut * 1.1) * smoothstep(0.38, 0.68, grand * 0.5 + moyen * 0.3 + fin * 0.2) * 1.7;
    float uni = exp(-haut);
    return force * (mix(uni * 1.2, tapis + bancs + uni * 0.12, pBrume.z) + 0.05);
}
/** Halo d'une lampe : la brume renvoie sa lumiere, serre autour d'elle. */
float halo(vec4 l, vec3 d, float dist) {
    if (l.w <= 0.0) return 0.0;
    float t0 = dot(l.xyz, d), h = sqrt(max(dot(l.xyz, l.xyz) - t0 * t0, 0.0));
    return l.w * (exp(-h * 1.5) + 0.22 * exp(-h * 0.5)) * smoothstep(-0.8, 1.2, t0) * smoothstep(-1.6, 0.6, dist - t0);
}
float faisceau(vec3 q, vec4 f, vec4 v) {
    if (f.w <= 0.0) return 0.0;
    vec3 r = q - f.xyz; float a = dot(r, v.xyz);
    if (a <= 0.0 || a > f.w) return 0.0;
    float ecart = length(r - v.xyz * a) / (0.05 + a * 0.24);
    return v.w * smoothstep(1.0, 0.25, ecart) / (0.6 + a * a * 0.09) * smoothstep(f.w, f.w * 0.6, a);
}
void main() {
    float z = texture(depthtex0, uv).r;
    if (z < 0.56) { c = vec4(0.0, 0.0, 0.0, 1.0); return; }
    vec3 p = versJoueur(versVue(uv, z)), d = normalize(p);
    float dist = z >= 1.0 ? far * 1.1 : length(p);
#ifdef DISTANT_HORIZONS
    // brume calculee pres du joueur seulement ; le voile du lointain est dans composite1
    float zl = texture(dhDepthTex0, uv).r;
    if (z >= 1.0 && zl < 1.0) dist = min(dist, length(versVueLoin(uv, zl)));
#endif
    float dehors = smoothstep(0.0, 0.7, float(eyeBrightnessSmooth.y) / 240.0);
    float aube = smoothstep(0.42, 0.0, abs(S.y - 0.02)), nuit = smoothstep(0.02, -0.2, S.y), jour = smoothstep(0.1, 0.45, S.y);
    float force = 0.0022 * jour * pBrumeHeures.y + 0.0130 * aube * (1.0 - 0.6 * nuit) * pBrumeHeures.x + 0.0300 * nuit * pBrumeHeures.z;
    force = (force * mix(0.3, 1.0, dehors) + 0.003 * (1.0 - dehors)) * pBrume.x;
    float voile = rainStrength * mix(0.0045, mix(0.0065, 0.040, pNeige.w), pNeige.x);   // pluie et neige bouchent la vue
    float mu = dot(d, D), g = 0.56;
    float ph = 0.0796 * (1.0 - g * g) / pow(1.0 + g * g - 2.0 * g * mu, 1.5) + 0.035;
    vec3 lA = vec3(0.0);
    if (dehors > 0.0) lA = mix(vec3(1.0), vec3(0.93, 0.98, 1.10), jour) * mix(cA * 0.20, ciel(normalize(vec3(d.x, 0.06, d.z)), S, L) * 0.75, 0.55) * dehors * (1.0 + 1.6 * nuit);
    const int N = VOLUME_PAS;
    float T = 1.0, av = 0.0, j = ign(gl_FragCoord.xy), pres = 0.0; vec3 som = vec3(0.0);
    for (int i = 0; i < N; i++) {
        float f = (float(i) + 1.0) / float(N), a = dist * f * f, dt = a - av;
        vec3 q = d * (av + dt * j); av = a;
        vec3 w = q + cameraPosition;
        // La brume reste autour du joueur : au loin elle s'allege, surtout en plein jour, sinon on ne voit rien apres 100 blocs.
        float den = densite(q, force) * (1.0 - mix(0.65, 0.92, jour) * smoothstep(mix(32.0, 16.0, jour), mix(120.0, 64.0, jour), length(q))) + voile;
        float o = length(q) < shadowDistance ? ombreSimple(q) : dehors;
        vec3 l = lA;
        if (o > 0.0) l += cS * ombreNuages(w, D) * o * ph * 1.8 * pLumiere.x;
        float fx = faisceau(q, pFaisceau0, pVers0) + faisceau(q, pFaisceau1, pVers1) + faisceau(q, pFaisceau2, pVers2);
        l += vec3(1.0, 0.84, 0.62) * fx * 0.30 * pBrumeHeures.w;
        float te = exp(-den * dt);
        som += T * l * (1.0 - te); T *= te;
        if (length(q) < 24.0) pres = max(pres, den - voile * 0.7);
    }
    som *= pBrumeTeinte.rgb;
    // les lampes et les feux allument la brume autour d'eux
    float hl = halo(pLampe0, d, dist) + halo(pLampe1, d, dist) + halo(pLampe2, d, dist) + halo(pLampe3, d, dist) + halo(pLampe4, d, dist)
             + halo(pLampe5, d, dist) + halo(pLampe6, d, dist) + halo(pLampe7, d, dist) + halo(pLampe8, d, dist) + halo(pLampe9, d, dist);
    som += vec3(1.0, 0.55, 0.23) * hl * (1.0 - exp(-(pres * 3.0 + force * 2.0) * 3.0)) * 0.30 * pBrumeHeures.w * pLumiere.y * (1.0 - 0.85 * jour);
    c = vec4(som, T);
}
