#version 330 compatibility
#include "/lib/reglages.glsl"
out vec2 uv; out vec4 teinte;
void main() {
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy; teinte = gl_Color;
    gl_Position = ftransform();
    gl_Position.xy /= length(gl_Position.xy) * 0.88 + 0.12;
    gl_Position.z *= 0.25;
}
