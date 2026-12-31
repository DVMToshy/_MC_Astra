#version 330 compatibility
#include "/lib/commun.glsl"
in vec2 lum; in vec4 teinte; in vec3 joueur; flat in vec3 nor; flat in int mat;
/* RENDERTARGETS: 0,1,2 */
layout(location = 0) out vec4 c0; layout(location = 1) out vec4 c1; layout(location = 2) out vec4 c2;
void main() {
#ifdef DISTANT_HORIZONS
    if (cachePres(joueur, ign(gl_FragCoord.xy))) discard;
#endif
    vec3 k = lineaire(teinte.rgb);
    // meme vert que les blocs proches (solide_f.glsl)
    float vert = sat((k.g - max(k.r, k.b)) / max(k.g, 0.001) * 1.6);
    k = mix(k, luma(k) * vec3(1.06, 1.02, 0.72), vert * 0.42) * (1.0 - 0.12 * vert);
    // un peu de grain par bloc, sinon le lointain parait en plastique
    vec3 b = floor(joueur + cameraPosition - nor * 0.5);
    float g = fract(sin(dot(b, vec3(12.9898, 78.233, 37.719))) * 43758.5453);
    k *= 1.0 + (g - 0.5) * 0.22 * exp(-length(joueur) / 500.0);
    c0 = vec4(k, 1.0);
    float e = mat == DH_BLOCK_LAVA || mat == DH_BLOCK_ILLUMINATED ? 0.6 * smoothstep(0.5, 0.9, max(teinte.r, teinte.g)) : 0.0;
    // 4 = eau : les textures de Harlan ont une eau opaque, elle arrive ici et non dans dh_water (voir deferred1)
    c1 = vec4(octa(nor), (mat == DH_BLOCK_LEAVES ? 1.0 : mat == DH_BLOCK_WATER ? 4.0 : 3.0) / 255.0, e);
    c2 = vec4(lum, 1.0, 1.0);
}
