#version 330 compatibility
#include "/lib/commun.glsl"
#include "/lib/ciel.glsl"
/*
const int colortex7Format = RGBA32F;
*/
/* RENDERTARGETS: 7 */
layout(location = 0) out vec4 c;
// Lumiere du soleil (ou de la lune) et du ciel, calculee une seule fois par image : l'eau, la pluie, les joueurs et les particules la lisent (lib/jour.glsl).
void main() {
    vec3 S = normalize(mat3(gbufferModelViewInverse) * sunPosition), L = -S;
    c = vec4(gl_FragCoord.x < 1.0
        ? (S.y > 0.0 ? couleurSoleil(S) : couleurLune(L)) * (1.0 - 0.985 * rainStrength)
        : (ciel(vec3(0.0, 1.0, 0.0), S, L) * 1.4 + ciel(normalize(vec3(-S.x, 0.35, -S.z)), S, L) * 1.6) * 0.72, 1.0);
}
