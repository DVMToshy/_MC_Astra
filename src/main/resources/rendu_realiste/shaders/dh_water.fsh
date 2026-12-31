#version 330 compatibility
#include "/lib/commun.glsl"
#include "/lib/ciel.glsl"
#include "/lib/lumiere.glsl"
uniform sampler2D depthtex1;
in vec2 lum; in vec4 teinte; in vec3 joueur; flat in vec3 nor, S, L, D, cS, cA, cSol; flat in int mat;
/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 c;
void main() {
    vec2 e = gl_FragCoord.xy / vec2(viewWidth, viewHeight);
    float prof = 30.0;
#ifdef DISTANT_HORIZONS
    // derriere un vrai bloc, ou la ou la vraie eau est deja dessinee
    if (texture(depthtex1, e).r < 1.0 || cachePres(joueur, ign(gl_FragCoord.xy))) discard;
    prof = max(length(versVueLoin(e, texture(dhDepthTex1, e).r)) - length(joueur), 0.0);
#endif
    vec3 vers = normalize(joueur), n = nor;
    float nl = max(dot(n, D), 0.0);
    if (mat != DH_BLOCK_WATER) {
        vec3 l = cS * nl * smoothstep(0.0, 0.12, lum.y) + lumiereCiel(lum.y, n, cA, cSol) + lumiereBloc(lum.x);
        c = vec4(lineaire(teinte.rgb) * l, teinte.a);
        return;
    }
    // la meme eau que de pres (clair_f.glsl), sans les vagues
    float T = exp(-prof * 0.24), f = 0.02 + 0.98 * pow(1.0 - max(dot(-vers, n), 0.0), 5.0);
    vec3 fond = vec3(0.012, 0.050, 0.052) * (cS * max(D.y, 0.0) * 0.5 + cA * lum.y * lum.y) * 1.5;
    vec3 r = reflect(vers, n); r.y = abs(r.y);
    float alpha = 1.0 - T * (1.0 - f);
    c = vec4((fond * (1.0 - T) * (1.0 - f) + ciel(r, S, L) * lum.y * lum.y * f) / max(alpha, 0.02), alpha);
}
