#include "/lib/reglages.glsl"
uniform mat4 gbufferModelViewInverse;
in vec4 mc_Entity; in vec4 at_midBlock;
out vec2 uv, lum; out vec4 teinte; flat out vec3 nor; flat out float mat, emis;
vec2 sat2(vec2 l) { return clamp((l - 1.0 / 32.0) * 32.0 / 30.0, 0.0, 1.0); }
void main() {
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    lum = sat2((gl_TextureMatrix[1] * gl_MultiTexCoord1).xy);
    teinte = gl_Color;
    nor = normalize(mat3(gbufferModelViewInverse) * (gl_NormalMatrix * gl_Normal));
    mat = 0.0; emis = 0.0;
#ifdef TERRAIN
    if (abs(mc_Entity.x - 10001.0) < 0.5) mat = 1.0;
    if (abs(mc_Entity.x - 10002.0) < 0.5) { mat = 2.0; nor = vec3(0.0, 1.0, 0.0); }
    emis = clamp(at_midBlock.w / 15.0, 0.0, 1.0);
#endif
    gl_Position = ftransform();
}
