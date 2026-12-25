#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 ModeleMat;
uniform mat4 LampeMat;
uniform mat4 HautMat;

out vec2 uv;
out vec4 teinte;
out vec3 lieu;
out vec3 local;
out vec3 normale;
out vec4 dansLampe;
out vec4 dansHaut;

void main() {
    vec4 p = ModeleMat * vec4(Position, 1.0);
    lieu = p.xyz;
    local = Position;
    normale = mat3(ModeleMat) * Normal;
    uv = UV0;
    teinte = Color;
    dansLampe = LampeMat * p;
    dansHaut = HautMat * p;
    gl_Position = ProjMat * ModelViewMat * p;
}
