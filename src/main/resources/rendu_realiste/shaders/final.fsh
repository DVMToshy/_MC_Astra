#version 330 compatibility
#include "/lib/plein_f.glsl"
uniform sampler2D colortex0, colortex6;
layout(location = 0) out vec4 c;
vec3 film(vec3 x) {   // reponse d'une pellicule (Hable/ACES)
    const mat3 A = mat3(0.59719, 0.07600, 0.02840, 0.35458, 0.90834, 0.13383, 0.04823, 0.01566, 0.83777);
    const mat3 B = mat3(1.60475, -0.10208, -0.00327, -0.53108, 1.10813, -0.07276, -0.07367, -0.00605, 1.07602);
    x = A * x; x = (x * (x + 0.0245786) - 0.000090537) / (x * (0.983729 * x + 0.4329510) + 0.238081);
    return sat(B * x);
}
void main() {
    vec3 col = texture(colortex0, uv).rgb, b = texture(colortex6, uv).rgb;
    float jour = smoothstep(-0.12, 0.22, S.y), dehors = float(eyeBrightnessSmooth.y) / 240.0;
    col = mix(col, b, mix(0.13, 0.05, jour * dehors));
    // l'oeil s'habitue : il s'ouvre la nuit et sous terre
    float expo = mix(7.5, mix(0.095, 0.46, smoothstep(0.03, 0.42, S.y)), jour);
    expo = mix(5.0, expo, smoothstep(0.0, 0.5, dehors));
    col *= expo;
    col = pow(max(col, 0.0), vec3(0.92));   // eclaircit les coins sombres
    // dans le noir on voit moins les couleurs, un peu bleute
    float g = luma(col), sombre = (1.0 - smoothstep(0.0, 0.16, g)) * (1.0 - jour * dehors);
    col = mix(col, g * vec3(0.78, 0.95, 1.25), sombre * 0.55);
    col = film(col * 1.25);
    col = pow(col, vec3(1.0 / 2.2));
    col = mix(vec3(luma(col)), col, pLumiere.z);
    col = sat((col - 0.4) * pLumiere.w * 0.88 + 0.42);
    vec2 q = uv - 0.5; col *= 1.0 - dot(q, q) * 0.38;
    col += (ign(gl_FragCoord.xy + float(frameCounter % 64) * 5.6) - 0.5) / 160.0;
    c = vec4(col, 1.0);
}
