#version 150

uniform sampler2D DiffuseSampler;

in vec2 texCoord;
in vec2 oneTexel;

uniform vec2 InSize;
// Secondes, puis force de chaque effet (0 à 1), voir fr.pandoramc.labo.client.Hallucinations
uniform float Temps;
uniform float Lueur;
uniform float Arc;
uniform float Onde;
uniform float Braise;
uniform float Geant;
uniform float Sombre;
uniform float Fantome;

out vec4 fragColor;

vec3 teinte(vec3 c, float a) {
    // Rotation des couleurs autour du gris
    const vec3 k = vec3(0.57735);
    float co = cos(a);
    return c * co + cross(k, c) * sin(a) + k * dot(k, c) * (1.0 - co);
}

void main() {
    vec2 uv = texCoord;
    vec2 d = uv - 0.5;
    float r = length(d);

    // Le décor ondule (plus vers le bas : le sol)
    float sol = 0.35 + 0.65 * smoothstep(0.65, 0.05, uv.y);
    uv.x += Onde * sol * 0.011 * sin(uv.y * 13.0 + Temps * 1.3);
    uv.y += Onde * sol * 0.014 * sin(uv.x * 9.0 + Temps * 1.7);
    // Tout gonfle ou rapetisse au milieu de l'écran
    float loupe = Geant * 0.22 * sin(Temps * 0.45);
    uv = 0.5 + (uv - 0.5) * (1.0 + loupe * (0.5 - r));
    // Le mauvais trip serre la vue à chaque battement de cœur
    float t = fract(Temps * 1.15);
    float coeur = exp(-t * 9.0) + 0.6 * exp(-abs(t - 0.22) * 14.0);
    uv = 0.5 + (uv - 0.5) * (1.0 - Sombre * 0.025 * coeur);
    uv = clamp(uv, oneTexel, 1.0 - oneTexel);

    // Couleurs dédoublées
    float ecart = (Arc * 0.0025 + Fantome * 0.0045 * (0.6 + 0.4 * sin(Temps * 0.9)) + Sombre * 0.003 * coeur) * (0.3 + r * 1.6);
    vec3 c = vec3(texture(DiffuseSampler, uv + d * ecart * 2.0).r, texture(DiffuseSampler, uv).g, texture(DiffuseSampler, uv - d * ecart * 2.0).b);

    // Halo autour de ce qui brille
    float halo = Lueur * 0.8 + Braise * 0.45 + Fantome * 0.3;
    if (halo > 0.01) {
        vec3 h = vec3(0.0);
        for (int i = 0; i < 16; i++) {
            float a = float(i) * 2.39996;
            vec2 o = vec2(cos(a), sin(a)) * sqrt(float(i) + 0.5) * 0.0065;
            o.x *= InSize.y / InSize.x;
            vec3 e = texture(DiffuseSampler, clamp(uv + o, 0.0, 1.0)).rgb;
            h += e * smoothstep(0.55, 1.0, max(e.r, max(e.g, e.b)));
        }
        // Mélange « écran » : ce qui est déjà clair (le ciel) ne devient pas blanc
        c += (1.0 - clamp(c, 0.0, 1.0)) * h / 16.0 * halo * (0.75 + 0.15 * sin(Temps * 1.4));
    }

    float gris = dot(c, vec3(0.3, 0.59, 0.11));
    c = mix(vec3(gris), c, 1.0 + Lueur * 0.75 + Arc * 0.5 - Fantome * 0.45 - Sombre * 0.55);
    // Les couleurs défilent lentement, en vagues qui partent du centre
    if (Arc > 0.01) c = mix(c, teinte(c, Temps * 0.55 + r * 2.5), Arc * 0.85);
    c = mix(c, c * vec3(1.12, 0.90, 0.66) + vec3(0.05, 0.012, 0.0), Braise * 0.8);
    c = mix(c, c * vec3(0.80, 0.98, 1.10), Fantome * 0.7);
    c = mix(c, c * vec3(0.72, 0.62, 0.60), Sombre * 0.8);
    c *= 1.0 - Sombre * smoothstep(0.25, 0.80, r + 0.10 * coeur) * 0.92;
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
