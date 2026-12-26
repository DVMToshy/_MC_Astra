#version 330 compatibility
uniform sampler2D gtexture;
in vec2 uv; in vec4 teinte;
layout(location = 0) out vec4 c;
void main() { c = texture(gtexture, uv) * teinte; if (c.a < 0.3) discard; }
