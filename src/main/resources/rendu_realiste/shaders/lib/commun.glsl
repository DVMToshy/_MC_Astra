#include "/lib/reglages.glsl"
#define PI 3.14159265
#define sat(x) clamp(x, 0.0, 1.0)
uniform sampler2D noisetex;
uniform mat4 gbufferModelView, gbufferModelViewInverse, gbufferProjection, gbufferProjectionInverse;
uniform vec3 cameraPosition, sunPosition, moonPosition, shadowLightPosition;
uniform float viewWidth, viewHeight, far, near, frameTimeCounter, rainStrength, blindness, darknessFactor, nightVision;
uniform int worldTime, moonPhase, isEyeInWater, frameCounter;
uniform ivec2 eyeBrightnessSmooth;

// Donnes par le mod (RenduClient.viser) : reglages de F6 > Ambiance.
uniform vec4 pBrume;        // epaisseur, hauteur en blocs, nappes, vitesse
uniform vec4 pBrumeHeures;  // matin et soir, jour, nuit, halos
uniform vec4 pBrumeTeinte;  // couleur
uniform vec4 pNeige;        // il neige, sol couvert, vent, tempete
uniform vec4 pCiel;         // nuages, etoiles, clarte de la nuit, ombres
uniform vec4 pLumiere;      // rayons, feux, couleurs, contraste
#define NUIT pCiel.z

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
vec3 lineaire(vec3 c) { return pow(c, vec3(2.2)); }
float ign(vec2 p) { return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715)))); }

vec2 octa(vec3 n) {
    n /= abs(n.x) + abs(n.y) + abs(n.z);
    vec2 p = n.z >= 0.0 ? n.xy : (1.0 - abs(n.yx)) * vec2(n.x >= 0.0 ? 1.0 : -1.0, n.y >= 0.0 ? 1.0 : -1.0);
    return p * 0.5 + 0.5;
}
vec3 deocta(vec2 e) {
    e = e * 2.0 - 1.0;
    vec3 n = vec3(e, 1.0 - abs(e.x) - abs(e.y));
    if (n.z < 0.0) n.xy = (1.0 - abs(n.yx)) * vec2(n.x >= 0.0 ? 1.0 : -1.0, n.y >= 0.0 ? 1.0 : -1.0);
    return normalize(n);
}
vec3 versVue(vec2 uv, float z) {
    vec4 p = gbufferProjectionInverse * vec4(vec3(uv, z) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}
#ifdef DISTANT_HORIZONS
// Le paysage lointain (Distant Horizons) a sa propre profondeur.
uniform sampler2D dhDepthTex0, dhDepthTex1;
uniform mat4 dhProjectionInverse;
uniform int dhRenderDistance;
vec3 versVueLoin(vec2 uv, float z) {
    vec4 p = dhProjectionInverse * vec4(vec3(uv, z) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}
/** Le paysage lointain s'efface la ou les vrais blocs sont charges. */
bool cachePres(vec3 joueur, float grain) {
    return length(joueur.xz) < far - 40.0 + 16.0 * grain;
}
#endif
/** Repere du monde, centre sur le joueur. */
vec3 versJoueur(vec3 vue) { return (gbufferModelViewInverse * vec4(vue, 1.0)).xyz; }
vec3 dirMonde(vec3 vue) { return normalize(mat3(gbufferModelViewInverse) * vue); }

float bruit2(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return textureLod(noisetex, (i + f + 0.5) / 256.0, 0.0).r;
}
float bruit3(vec3 p) {
    float z = floor(p.z), f = fract(p.z);
    f = f * f * (3.0 - 2.0 * f);
    return mix(bruit2(p.xy + z * vec2(37.0, 17.0)), bruit2(p.xy + (z + 1.0) * vec2(37.0, 17.0)), f);
}
