#include "/lib/commun.glsl"
#include "/lib/ciel.glsl"
#include "/lib/ombre.glsl"
#include "/lib/lumiere.glsl"
uniform sampler2D gtexture, depthtex1;
uniform float alphaTestRef;
uniform vec4 entityColor;
in vec2 uv, lum; in vec4 teinte; in vec3 joueur; flat in vec3 nor, S, L, D, cS, cA, cSol; flat in float eau;
/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 c;
float vague(vec2 p) {
    float t = frameTimeCounter;
    return bruit2(p * 0.55 + vec2(t * 0.5, t * 0.22)) * 0.55 + bruit2(p * 1.25 + vec2(-t * 0.45, t * 0.6)) * 0.3 + bruit2(p * 2.9 + vec2(t * 0.8, -t * 0.7)) * 0.15;
}
void main() {
    vec4 a = texture(gtexture, uv) * vec4(teinte.rgb, 1.0);
#ifndef EAU
    a.a *= teinte.a;
#endif
    if (a.a < max(alphaTestRef, 0.004)) discard;
#ifdef ENTITE
    float brille = lum.x > 0.985 ? smoothstep(0.62, 0.95, luma(a.rgb)) * 0.8 : 0.0;
    a.rgb = mix(a.rgb, entityColor.rgb, entityColor.a);   // rouge quand on est blesse
#endif
    a.rgb = lineaire(a.rgb);
    vec3 n = nor; float ao = 1.0;
#ifdef PARTICULE
    float nl = 0.6; n = vec3(0.0, 1.0, 0.0);
#else
    float nl = max(dot(n, D), 0.0);
#endif
    float o = nl > 0.0 ? ombreSimple(joueur + n * 0.06) * smoothstep(0.0, 0.12, lum.y) : 0.0;
    vec3 l = cS * o * nl + lumiereCiel(lum.y, n, cA, cSol) + lumiereBloc(lum.x) + 0.001;
    vec3 vers = normalize(joueur);
#ifdef EAU
    if (eau > 0.5) {
        vec2 q = joueur.xz + cameraPosition.xz;
        if (n.y > 0.5) {
            float e = 0.12, h = vague(q), att = 0.34 / (1.0 + length(joueur) * 0.025);
            n = normalize(vec3((h - vague(q + vec2(e, 0.0))) / e * att, 1.0, (h - vague(q + vec2(0.0, e))) / e * att));
        }
        float z = texture(depthtex1, gl_FragCoord.xy / vec2(viewWidth, viewHeight)).r;
        float prof = max(length(versVue(gl_FragCoord.xy / vec2(viewWidth, viewHeight), z)) - length(joueur), 0.0);
        float T = exp(-prof * 0.24);
        vec3 fond = vec3(0.012, 0.050, 0.052) * (cS * max(D.y, 0.0) * 0.5 * mix(0.4, 1.0, o) + cA * lum.y * lum.y + lumiereBloc(lum.x) * 1.5) * 1.5;
        float f = 0.02 + 0.98 * pow(1.0 - max(dot(-vers, n), 0.0), 5.0);
        if (isEyeInWater == 1) f *= 0.2;
        vec3 r = reflect(vers, n); r.y = abs(r.y);
        vec3 ref = ciel(r, S, L) * lum.y * lum.y;
        // reflet de ce qui est visible a l'ecran
        vec3 vp = (gbufferModelView * vec4(joueur, 1.0)).xyz, vd = mat3(gbufferModelView) * r;
        float al = 1.0 - (1.0 - T) - 0.0, reflet = f;
        vec3 h2 = normalize(D - vers);
        vec3 eclat = cS * o * pow(max(dot(n, h2), 0.0), 420.0) * 9.0;
        float alpha = 1.0 - T * (1.0 - reflet);
        c = vec4((fond * (1.0 - T) * (1.0 - reflet) + ref * reflet + eclat) / max(alpha, 0.02), alpha);
        return;
    }
    float f = 0.04 + 0.6 * pow(1.0 - abs(dot(-vers, n)), 5.0);
    c = vec4(mix(a.rgb * l, ciel(reflect(vers, n), S, L) * lum.y * lum.y, f), mix(a.a, 1.0, f));
    return;
#endif
#ifdef PLUIE
    if (pNeige.x > 0.5) {
        c = vec4(vec3(0.95, 0.97, 1.0) * (cA * 1.35 + cS * 0.4 + lumiereBloc(lum.x) * 2.4 + 0.012), a.a * (1.0 - 0.6 * (1.0 - teinte.a)));
        return;
    }
    c = vec4((cA * 0.5 + 0.02 * cS + lumiereBloc(lum.x) * 0.6) * 1.1, a.a * 0.28); return;
#endif
#ifdef ENTITE
    c = vec4(a.rgb * l + a.rgb * brille * 3.4 * vec3(1.0, 0.72, 0.42), a.a); return;
#endif
    float e = lum.x > 0.985 ? smoothstep(0.35, 0.8, max(a.r, a.g)) : 0.0;
    c = vec4(a.rgb * l + a.rgb * e * 2.6, a.a);
}
