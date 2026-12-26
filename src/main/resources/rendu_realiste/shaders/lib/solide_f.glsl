#include "/lib/commun.glsl"
uniform sampler2D gtexture;
uniform vec4 entityColor;
uniform float alphaTestRef;
in vec2 uv, lum; in vec4 teinte; flat in vec3 nor; flat in float mat, emis;
/* RENDERTARGETS: 0,1,2 */
layout(location = 0) out vec4 c0; layout(location = 1) out vec4 c1; layout(location = 2) out vec4 c2;
void main() {
#ifdef SANS_TEXTURE
    vec4 a = teinte;
#else
    vec4 a = texture(gtexture, uv);
    #ifdef TERRAIN
    a.rgb *= teinte.rgb;
    #else
    a *= teinte;
    #endif
#endif
    if (a.a < max(alphaTestRef, 0.05)) discard;
    float ao = 1.0, e = 0.0, l = luma(a.rgb), mx = max(a.r, max(a.g, a.b));
#ifdef TERRAIN
    ao = teinte.a;
    if (emis > 0.0) e = emis * smoothstep(0.78, 0.98, mx) * (emis > 0.75 ? 1.0 : 0.6);
#else
    a.rgb = mix(a.rgb, entityColor.rgb, entityColor.a);
    if (lum.x > 0.985) e = smoothstep(0.62, 0.95, l) * 0.8;
#endif
#ifdef BRILLE
    e = 1.0;
#endif
    vec3 k = lineaire(a.rgb);
#ifdef TERRAIN
    // herbe et feuilles de Minecraft : un vert trop vif pour une vraie lumiere
    float vert = sat((k.g - max(k.r, k.b)) / max(k.g, 0.001) * 1.6);
    k = mix(k, luma(k) * vec3(1.06, 1.02, 0.72), vert * 0.42) * (1.0 - 0.12 * vert);
#endif
    c0 = vec4(k, 1.0);
#ifdef TERRAIN
    float genre = mat < 0.5 ? 3.0 : mat;
#else
    float genre = 0.0;
#endif
    c1 = vec4(octa(nor), genre / 255.0, e);
    c2 = vec4(lum, ao, 1.0);
}
