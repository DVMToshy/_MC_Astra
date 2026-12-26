#version 330 compatibility
uniform sampler2D colortex0; uniform float viewWidth, viewHeight;
const bool colortex0MipmapEnabled = true;
in vec2 uv;
/* RENDERTARGETS: 6 */
layout(location = 0) out vec4 c;
void main() {
    vec3 s = vec3(0.0); float som = 0.0;
    for (int m = 2; m <= 7; m++) {
        vec2 px = exp2(float(m)) / vec2(viewWidth, viewHeight); vec3 a = vec3(0.0);
        for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++)
            a += min(textureLod(colortex0, uv + vec2(x, y) * px, float(m)).rgb, 12.0) * float((2 - abs(x)) * (2 - abs(y))) / 16.0;
        float w = 1.0 / (1.0 + 0.35 * float(m - 2)); s += a * w; som += w;
    }
    c = vec4(s / som, 1.0);
}
