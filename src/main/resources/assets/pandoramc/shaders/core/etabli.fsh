#version 150

// Lumière des mini-jeux des tables : une lampe chaude avec ombres douces, un ciel froid, l'ombre des creux et le relief tiré de la texture.
uniform sampler2D Sampler0; // couleurs
uniform sampler2D Sampler1; // profondeur vue de la lampe
uniform sampler2D Sampler2; // profondeur vue du dessus
uniform sampler2D Sampler3; // découpe de la pièce (r) et travail déjà fait (g)
uniform sampler2D Sampler4; // matière brute

uniform float Passe;     // 1 : seulement la profondeur, pour les ombres
uniform vec4 Teinte;     // la transparence : 1 pour tout sauf le verre et les liquides
uniform vec4 Matiere;    // brillance, métal, relief, codes de matière dans la transparence
uniform vec4 Chaleur;    // lueur propre
uniform vec4 Cadre;      // place de la découpe : x, z, 1 / largeur, 1 / profondeur
uniform vec4 Coupe;      // 1 : garde le dedans, 2 : garde le dehors, 3 et 4 : garde la gauche ou la droite ; brut : 1 entier, 2 là où ce n'est pas travaillé ; seuil ; échelle du brut
uniform vec4 Lampe;      // place et portée
uniform vec4 LampeCouleur;
uniform vec4 Ciel;
uniform vec4 Feu;        // un feu ou un métal chaud : place et force
uniform vec4 Oeil;

in vec2 uv;
in vec4 teinte;
in vec3 lieu;
in vec3 local;
in vec3 normale;
in vec4 dansLampe;
in vec4 dansHaut;

out vec4 fragColor;

const vec2 GRAINS[12] = vec2[](vec2(-0.33, -0.41), vec2(-0.84, 0.07), vec2(-0.70, 0.46), vec2(-0.20, 0.62), vec2(0.96, -0.19), vec2(0.47, -0.48),
    vec2(0.52, 0.77), vec2(0.19, -0.89), vec2(0.51, 0.06), vec2(0.90, 0.41), vec2(-0.32, -0.93), vec2(-0.79, -0.60));

float hasard(vec2 p) {
    return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));
}

float ombre(vec3 n, vec3 l, mat2 tour) {
    vec3 p = dansLampe.xyz / dansLampe.w * 0.5 + 0.5;
    if (p.x < 0.0 || p.y < 0.0 || p.x > 1.0 || p.y > 1.0) return 1.0;
    float biais = 0.0010 + 0.0030 * (1.0 - max(0.0, dot(n, l)));
    // plus ce qui cache est loin, plus le bord de l'ombre est flou
    float cache = 0.0, nombre = 0.0;
    for (int i = 0; i < 12; i++) {
        float d = texture(Sampler1, p.xy + tour * GRAINS[i] * 0.014).r;
        if (d < p.z - biais) {
            cache += d;
            nombre += 1.0;
        }
    }
    if (nombre < 0.5) return 1.0;
    float flou = clamp((p.z - cache / nombre) * 0.16, 0.0011, 0.014), s = 0.0;
    for (int i = 0; i < 12; i++) {
        s += step(p.z - biais, texture(Sampler1, p.xy + tour * GRAINS[i] * flou).r);
        s += step(p.z - biais, texture(Sampler1, p.xy + tour * GRAINS[i].yx * flou * 0.55).r);
    }
    return s / 24.0;
}

/** Ce qui se trouve juste au-dessus et autour cache le ciel. */
float creux(mat2 tour) {
    vec3 p = dansHaut.xyz * 0.5 + 0.5;
    if (p.x < 0.0 || p.y < 0.0 || p.x > 1.0 || p.y > 1.0) return 1.0;
    float o = 0.0;
    for (int i = 0; i < 12; i++) {
        vec2 e = tour * GRAINS[i];
        // hauteur en unités du monde : la vue du dessus couvre 60 unités
        float h = (p.z - texture(Sampler2, p.xy + e * 0.030).r) * 60.0;
        o += clamp((h - 0.08) / (0.4 + 2.6 * length(e)), 0.0, 1.0) * clamp(1.6 - h * 0.09, 0.0, 1.0);
    }
    return 1.0 - 0.78 * o / 12.0;
}

/** Ce que reflète un métal : le noir de l'atelier, la lampe et une fenêtre froide. */
vec3 reflet(vec3 r, float flou) {
    vec3 versLampe = normalize(Lampe.xyz);
    vec3 c = mix(vec3(0.10, 0.075, 0.055), vec3(0.16, 0.19, 0.23), smoothstep(-0.3, 0.9, r.y));
    c += LampeCouleur.rgb * 0.55 * pow(max(0.0, dot(r, versLampe)), mix(24.0, 5.0, flou));
    float f = smoothstep(0.55, 0.80, dot(r, normalize(vec3(-0.45, 0.62, 0.64))));
    return c + Ciel.rgb * 0.85 * f;
}

vec3 brut(vec3 n) {
    vec3 a = abs(n);
    vec2 q = a.y > a.x && a.y > a.z ? local.xz : a.x > a.z ? local.zy : local.xy;
    return texture(Sampler4, q * Coupe.w).rgb;
}

void main() {
    vec4 c = texture(Sampler0, uv) * teinte;
    float code = Matiere.w > 0.5 ? c.a : 1.0;
    vec3 n = normalize(normale);
    if (dot(n, Oeil.xyz - lieu) < 0.0) n = -n;
    float fait = 1.0;
    if (Coupe.x > 2.5) {
        if (Coupe.x < 3.5 ? local.x > Cadre.x : local.x <= Cadre.x) discard;
    } else if (Coupe.x > 0.5 || Coupe.y > 1.5) {
        vec4 m = texture(Sampler3, (local.xz - Cadre.xy) * Cadre.zw);
        // le travail avance pixel par pixel
        vec2 pixel = (floor(local.xz * 4.0) + 0.5) / 4.0;
        m.g = step(0.08 + 0.84 * hasard(pixel * 37.0), texture(Sampler3, (pixel - Cadre.xy) * Cadre.zw).g);
        if (Coupe.x > 0.5 && (Coupe.x < 1.5 ? m.r < Coupe.z : m.r >= Coupe.z)) discard;
        fait = m.g;
    }
    if (c.a < 0.4) discard;
    if (Passe > 0.5) {
        fragColor = vec4(1.0);
        return;
    }
    float brillance = Matiere.x, metal = Matiere.y, lueur = 0.0;
    if (Matiere.w > 0.5) {
        // codes posés par les générateurs : lumineux, verre ou laque, métal, mat
        if (code < 0.75) lueur = 1.0;
        else if (code < 0.85) brillance = max(brillance, 0.75);
        else if (code < 0.95) {
            brillance = max(brillance, 0.55);
            metal = max(metal, 0.75);
        }
    }
    if (Coupe.y > 0.5) {
        vec3 b = brut(n);
        float k = Coupe.y > 1.5 ? 1.0 - fait : 1.0;
        c.rgb = mix(c.rgb, b, k);
        brillance *= 1.0 - 0.6 * k;
    }
    c.rgb *= Teinte.rgb;

    // relief : la texture claire dépasse, la sombre s'enfonce
    vec3 dx = dFdx(lieu), dy = dFdy(lieu);
    float h = dot(c.rgb, vec3(0.33)) * Matiere.z * 0.35;
    float hx = clamp(dFdx(h), -0.05, 0.05), hy = clamp(dFdy(h), -0.05, 0.05);
    vec3 r1 = cross(dy, n), r2 = cross(n, dx);
    float det = dot(dx, r1);
    vec3 pente = sign(det) * (hx * r1 + hy * r2);
    vec3 nb = normalize(abs(det) * n - pente);

    float a = 6.2831853 * hasard(gl_FragCoord.xy);
    mat2 tour = mat2(cos(a), sin(a), -sin(a), cos(a));
    vec3 l = Lampe.xyz - lieu, v = normalize(Oeil.xyz - lieu);
    float loin = length(l);
    l /= loin;
    float eclaire = max(0.0, dot(nb, l)) * LampeCouleur.a / (1.0 + loin * loin / (Lampe.w * Lampe.w));
    if (eclaire > 0.0) eclaire *= ombre(n, l, tour);
    float ao = creux(tour);

    vec3 albedo = pow(c.rgb, vec3(2.2));
    vec3 ambiance = mix(vec3(0.115, 0.085, 0.062), Ciel.rgb * Ciel.a, 0.5 + 0.5 * nb.y) * ao;
    // une fenêtre au fond à gauche, sans ombre nette
    ambiance += Ciel.rgb * 0.20 * max(0.0, dot(nb, normalize(vec3(-0.45, 0.55, -0.55)))) * ao;
    vec3 lum = LampeCouleur.rgb * eclaire;
    if (Feu.w > 0.0) {
        vec3 f = Feu.xyz - lieu;
        float q = length(f);
        lum += vec3(1.0, 0.40, 0.11) * Feu.w * max(0.0, 0.65 * dot(nb, f / q) + 0.35) * ao / (1.0 + q * q * 0.016);
    }
    vec3 couleur = albedo * (1.0 - 0.72 * metal) * (lum * 1.15 + ambiance);

    // reflets
    vec3 demi = normalize(l + v);
    float nv = max(0.02, dot(nb, v)), frange = pow(1.0 - nv, 5.0);
    vec3 f0 = mix(vec3(0.045), albedo * 1.15, metal);
    vec3 fr = f0 + (1.0 - f0) * frange * brillance;
    float dur = mix(6.0, 130.0, brillance * brillance);
    couleur += fr * lum * pow(max(0.0, dot(nb, demi)), dur) * (dur + 8.0) * 0.045 * step(0.01, brillance);
    couleur += fr * reflet(reflect(-v, nb), 1.0 - brillance) * brillance * mix(0.35, 1.0, metal) * mix(ao, 1.0, 0.3) * (1.0 + metal * 1.1);

    couleur = mix(couleur, albedo * 1.9, lueur);
    couleur += Chaleur.rgb * Chaleur.a * (0.42 + 0.58 * pow(nv, 1.5)) * (0.45 + 2.6 * dot(c.rgb, vec3(0.33)));

    // image : contraste doux, blancs qui ne brûlent pas
    couleur *= 1.25;
    couleur = couleur * (2.51 * couleur + 0.03) / (couleur * (2.43 * couleur + 0.59) + 0.14);
    // le verre se voit surtout à ses bords et à ses reflets
    float eclat = dot(lum * pow(max(0.0, dot(nb, demi)), dur), vec3(0.4));
    float alpha = Teinte.a > 0.99 ? 1.0 : clamp(Teinte.a + pow(1.0 - nv, 2.5) * 0.55 + eclat * brillance, 0.0, 1.0);
    fragColor = vec4(pow(clamp(couleur, 0.0, 1.0), vec3(1.0 / 2.2)), alpha);
}
