#include "/lib/commun.glsl"
#include "/lib/ciel.glsl"
in vec4 mc_Entity;
out vec2 uv, lum; out vec4 teinte; out vec3 joueur; flat out vec3 nor, S, L, D, cS, cA, cSol; flat out float eau;
void main() {
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    lum = clamp(((gl_TextureMatrix[1] * gl_MultiTexCoord1).xy - 1.0 / 32.0) * 32.0 / 30.0, 0.0, 1.0);
    teinte = gl_Color;
    nor = normalize(mat3(gbufferModelViewInverse) * (gl_NormalMatrix * gl_Normal));
    eau = abs(mc_Entity.x - 10010.0) < 0.5 ? 1.0 : 0.0;
    vec4 v = gl_ModelViewMatrix * gl_Vertex; joueur = versJoueur(v.xyz);
    gl_Position = gl_ProjectionMatrix * v;
    S = normalize(mat3(gbufferModelViewInverse) * sunPosition); L = -S;
    D = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    cS = (S.y > 0.0 ? couleurSoleil(S) : couleurLune(L)) * (1.0 - 0.985 * rainStrength);
    cA = (ciel(vec3(0.0, 1.0, 0.0), S, L) * 1.4 + ciel(normalize(vec3(-S.x, 0.35, -S.z)), S, L) * 1.6) * 0.72;
    cSol = cA * 0.45;
}
