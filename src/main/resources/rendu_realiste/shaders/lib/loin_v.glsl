// Paysage lointain (Distant Horizons)
#include "/lib/commun.glsl"
out vec2 lum; out vec4 teinte; out vec3 joueur; flat out vec3 nor; flat out int mat;
#ifdef EAU
flat out vec3 S, L, D, cS, cA, cSol;
#include "/lib/jour.glsl"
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
    lireJour();
#endif
}
