// Paysage lointain (Distant Horizons)
#include "/lib/commun.glsl"
out vec2 lum; out vec4 teinte; out vec3 joueur; flat out vec3 nor; flat out int mat;
#ifdef EAU
#include "/lib/ciel.glsl"
flat out vec3 S, L, D, cS, cA, cSol;
#endif
void main() {
    lum = clamp((gl_MultiTexCoord1.xy - 1.0 / 32.0) * 16.0 / 15.0, 0.0, 1.0);
    teinte = gl_Color;
    nor = gl_Normal;
    mat = dhMaterialId;
    vec4 v = gl_ModelViewMatrix * gl_Vertex;
    joueur = versJoueur(v.xyz);
    gl_Position = gl_ProjectionMatrix * v;
#ifdef EAU
    S = normalize(mat3(gbufferModelViewInverse) * sunPosition); L = -S;
    D = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    cS = (S.y > 0.0 ? couleurSoleil(S) : couleurLune(L)) * (1.0 - 0.985 * rainStrength);
    cA = (ciel(vec3(0.0, 1.0, 0.0), S, L) * 1.4 + ciel(normalize(vec3(-S.x, 0.35, -S.z)), S, L) * 1.6) * 0.72;
    cSol = cA * 0.45;
#endif
}
