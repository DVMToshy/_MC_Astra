#version 330 compatibility
#include "/lib/plein_f.glsl"
#include "/lib/lumiere.glsl"
uniform sampler2D colortex0, colortex5, depthtex0;
/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 c;
void main() {
    vec3 col = texture(colortex0, uv).rgb;
    float z = texture(depthtex0, uv).r;
    vec3 v = versVue(uv, z), p = versJoueur(v), d = normalize(p); float dist = length(v);
    vec2 px = 2.0 / vec2(viewWidth, viewHeight);
    if (z >= 0.56) {
        vec4 s = vec4(0.0); float som = 0.0;
        for (int x = -2; x <= 2; x++) for (int y = -2; y <= 2; y++) {
            vec2 q = uv + vec2(x, y) * px;
            float zz = -versVue(q, texture(depthtex0, q).r).z;
            float w = (z >= 1.0 ? step(far * 1.2, zz + far * 0.5) : exp(-abs(zz + v.z) / (0.04 * dist + 0.2))) + 1e-4;
            s += texture(colortex5, q) * w; som += w;
        }
        s /= som;
        float dehors = smoothstep(0.0, 0.6, float(eyeBrightnessSmooth.y) / 240.0);
#ifdef DISTANT_HORIZONS
        // le lointain bleuit et palit avec la distance, puis se fond dans le ciel tout au bout
        float zl = texture(dhDepthTex0, uv).r;
        if (z < 1.0 || zl < 1.0) {
            vec3 q = z < 1.0 ? p : versJoueur(versVueLoin(uv, zl));
            float loin = max(length(q) - far * 0.5, 0.0);
            float voile = 0.00030 * pBrume.x + rainStrength * mix(0.0030, mix(0.0045, 0.040, pNeige.w), pNeige.x);
            float b = max(1.0 - exp(-loin * voile), smoothstep(float(dhRenderDistance) * 0.75, float(dhRenderDistance) * 0.98, length(q.xz)));
            if (b > 0.0) col = mix(col, ciel(vec3(d.x, max(d.y, 0.0), d.z), S, L) * dehors, b);
        }
#else
        if (z < 1.0) {   // le bout du monde charge se fond dans le ciel
            float b = smoothstep(far * 0.62, far * 0.98, length(p.xz));
            if (b > 0.0) col = mix(col, ciel(vec3(d.x, max(d.y, 0.0), d.z), S, L) * dehors, b);
        }
#endif
        if (isEyeInWater == 0) col = col * s.a + s.rgb;
    }
    float eq = float(eyeBrightnessSmooth.y) / 240.0;
    if (isEyeInWater == 1) { vec3 T = exp(-vec3(0.22, 0.075, 0.065) * min(dist, 80.0)); col = col * T + (1.0 - T.g) * vec3(0.012, 0.055, 0.075) * (cA * 1.5 + cS * 0.35) * eq; }
    if (isEyeInWater == 2) col = mix(vec3(1.6, 0.35, 0.03), col, exp(-dist * 1.6));
    if (isEyeInWater == 3) col = mix(cA * 0.6, col, exp(-dist * 0.9));
    col *= mix(1.0, exp(-dist * 0.55), max(blindness, darknessFactor * 0.8));
    c = vec4(max(col, 0.0), 1.0);
}
