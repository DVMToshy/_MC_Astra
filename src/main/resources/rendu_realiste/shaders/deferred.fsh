#version 330 compatibility
#include "/lib/plein_f.glsl"
uniform sampler2D depthtex0;
/* RENDERTARGETS: 4 */
layout(location = 0) out vec4 c;
// Nuages en volume, a demi-definition.
void main() {
    c = vec4(0.0, 0.0, 0.0, 1.0);
#ifdef NUAGES
    vec3 d = dirMonde(versVue(uv, 1.0));
    if (d.y < 0.015 || cameraPosition.y > N_BAS || texture(depthtex0, uv).r < 1.0 && textureOffset(depthtex0, uv, ivec2(2)).r < 1.0 && textureOffset(depthtex0, uv, ivec2(-2)).r < 1.0) return;
#ifdef DISTANT_HORIZONS
    if (texture(dhDepthTex0, uv).r < 1.0 && textureOffset(dhDepthTex0, uv, ivec2(2)).r < 1.0 && textureOffset(dhDepthTex0, uv, ivec2(-2)).r < 1.0) return;
#endif
    float a = (N_BAS - cameraPosition.y) / d.y, b = (N_HAUT - cameraPosition.y) / d.y;
    float loin = smoothstep(4200.0, 1200.0, a);
    if (loin <= 0.0) return;
    b = min(b, a + 900.0);
    const int N = 18;
    float dt = (b - a) / float(N), t = a + dt * ign(gl_FragCoord.xy);
    float mu = dot(d, D), g1 = 0.72, g2 = -0.2;
    float phase = mix((1.0 - g2 * g2) / pow(1.0 + g2 * g2 - 2.0 * g2 * mu, 1.5), (1.0 - g1 * g1) / pow(1.0 + g1 * g1 - 2.0 * g1 * mu, 1.5), 0.45) * 0.0796;
    vec3 som = vec3(0.0); float T = 1.0;
    for (int i = 0; i < N && T > 0.03; i++, t += dt) {
        vec3 p = cameraPosition + d * t;
        float den = nuage(p, true);
        if (den <= 0.0) continue;
        float o = 0.0, pas = 9.0;
        for (int k = 0; k < 4; k++) { p += D * pas; o += nuage(p, false) * pas; pas *= 1.7; }
        float h = sat((cameraPosition.y + d.y * t - N_BAS) / (N_HAUT - N_BAS));
        float ext = den * 0.05;
        float lum = (exp(-o * 0.05) + 0.42 * exp(-o * 0.012)) * (1.0 - 0.5 * exp(-den * 5.0));
        vec3 l = cS * lum * phase * 3.4 + cA * (0.26 + 0.5 * h);
        float te = exp(-ext * dt);
        som += T * l * (1.0 - te);
        T *= te;
    }
    c = vec4(som * loin, mix(1.0, T, loin));
#endif
}
