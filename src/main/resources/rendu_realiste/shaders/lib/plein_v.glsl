#include "/lib/commun.glsl"
#include "/lib/ciel.glsl"
out vec2 uv; flat out vec3 S, L, D, cS, cA, cSol;
void main() {
    gl_Position = ftransform(); uv = gl_MultiTexCoord0.xy;
    S = normalize(mat3(gbufferModelViewInverse) * sunPosition); L = -S;
    D = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    float couvert = 1.0 - 0.985 * rainStrength;
    cS = (S.y > 0.0 ? couleurSoleil(S) : couleurLune(L)) * couvert;
    vec3 h = ciel(vec3(0.0, 1.0, 0.0), S, L), a = ciel(normalize(vec3(S.x, 0.35, S.z)), S, L), b = ciel(normalize(vec3(-S.x, 0.35, -S.z)), S, L);
    cA = (h * 1.4 + a * 0.6 + b) * 0.72;
    cA = mix(cA, vec3(luma(cA)), 0.25);
    cSol = cA * mix(0.45, 0.8, pNeige.y) + cS * max(D.y, 0.0) * vec3(0.06, 0.052, 0.04);
}
