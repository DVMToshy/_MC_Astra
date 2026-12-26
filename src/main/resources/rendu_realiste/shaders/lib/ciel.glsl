// Vraie atmosphere : la lumiere du soleil est diffusee par l'air (bleu), les poussieres (halo) et l'ozone (crepuscule).
const float R_SOL = 6371e3, R_AIR = 6451e3;
const vec3 B_AIR = vec3(5.8e-6, 13.5e-6, 33.1e-6), B_OZONE = vec3(0.65e-6, 1.88e-6, 0.085e-6) * 1.6;
const float B_BRUME = 3.2e-6;

vec3 traverse(float h, float mu) {
    float m = max(mu, -0.045);
    float masse = 1.0 / (max(m, 0.0) + 0.15 * pow(93.885 - degrees(acos(m)), -1.253));
    float creux = -sqrt(2.0 * max(h, 0.0) / R_SOL);
    float vu = smoothstep(creux - 0.05, creux + 0.012, mu);
    return exp(-(B_AIR * 8000.0 * exp(-h / 8000.0) + B_BRUME * 1.1 * 1200.0 * exp(-h / 1200.0) + B_OZONE * 9000.0 * exp(-max(h - 20000.0, 0.0) / 8000.0)) * masse) * vu;
}
vec3 atmosphere(vec3 d, vec3 s) {
    d.y = max(d.y, 0.004); d = normalize(d);
    vec3 o = vec3(0.0, R_SOL + 300.0, 0.0);
    float b = dot(o, d), t = -b + sqrt(b * b - dot(o, o) + R_AIR * R_AIR);
    float mu = dot(d, s), pr = 0.0597 * (1.0 + mu * mu);
    float g = 0.76, pm = 0.0796 * (1.0 - g * g) / pow(1.0 + g * g - 2.0 * g * mu, 1.5);
    vec3 col = vec3(0.0), od = vec3(0.0);
    float avant = 0.0;
    for (int i = 0; i < 12; i++) {
        float f = (float(i) + 1.0) / 12.0, a = t * f * f, dt = a - avant;
        vec3 p = o + d * (avant + dt * 0.5);
        avant = a;
        float r = length(p), h = r - R_SOL;
        float dr = exp(-h / 8000.0), dm = exp(-h / 1200.0), dz = max(0.0, 1.0 - abs(h - 25000.0) / 15000.0);
        vec3 ext = (B_AIR * dr + B_BRUME * 1.1 * dm + B_OZONE * dz) * dt;
        vec3 T = exp(-(od + ext * 0.5));
        od += ext;
        vec3 L = traverse(h, dot(p, s) / r);
        col += T * dt * (L * (B_AIR * dr * pr + B_BRUME * dm * pm) + traverse(h, max(s.y, 0.0) * 0.5 + 0.25) * smoothstep(-0.16, 0.12, s.y) * B_AIR * dr * vec3(0.024, 0.026, 0.034));
    }
    return col * 22.0;
}
vec3 couleurSoleil(vec3 s) { return traverse(0.0, s.y) * 9.0 * smoothstep(-0.02, 0.05, s.y); }
vec3 couleurLune(vec3 l) {
    float phase = 1.0 - abs(float(moonPhase) - 4.0) / 4.0;   // 0 = pleine lune
    return vec3(0.34, 0.50, 0.80) * 0.10 * mix(1.0, 0.35, phase) * smoothstep(-0.02, 0.12, l.y) * NUIT;
}
const vec3 NUIT_CIEL = vec3(0.0036, 0.0064, 0.0135);
vec3 cielNuit(vec3 d, vec3 s, vec3 l) {
    float n = smoothstep(0.05, -0.2, s.y);
    float h = pow(1.0 - max(d.y, 0.0), 4.0);
    float halo = pow(max(dot(d, l), 0.0), 24.0) * 0.6 + pow(max(dot(d, l), 0.0), 4.0) * 0.22;
    return n * NUIT * (NUIT_CIEL * (0.42 + 0.9 * h) + couleurLune(l) * (halo * 0.22));
}
/** Ciel sans astres ni nuages : sert aussi de couleur a la brume et aux reflets. */
vec3 ciel(vec3 d, vec3 s, vec3 l) {
    vec3 c = atmosphere(d, s) + cielNuit(d, s, l);
    float g = luma(c);
    float neige = pNeige.x * (1.0 - 0.35 * pNeige.w);
    return mix(c, vec3(0.90, 0.96, 1.06) * g * mix(0.42, mix(0.74, 1.35, smoothstep(0.15, 0.6, s.y)), neige), rainStrength * 0.94);
}
vec3 etoiles(vec3 d, vec3 s) {
    float n = smoothstep(-0.05, -0.22, s.y) * (1.0 - rainStrength);
    if (n <= 0.0 || d.y < 0.0) return vec3(0.0);
    // le ciel tourne avec l'heure
    float a = float(worldTime) / 24000.0 * 2.0 * PI, c = cos(a), si = sin(a);
    vec3 q = vec3(c * d.x + si * d.y, -si * d.x + c * d.y, d.z);
    vec3 r = vec3(0.0);
    for (int k = 0; k < 2; k++) {
        float e = k == 0 ? 95.0 : 210.0;
        vec3 p = q * e, i = floor(p);
        vec4 h = fract(sin(vec4(dot(i, vec3(127.1, 311.7, 74.7)), dot(i, vec3(269.5, 183.3, 246.1)), dot(i, vec3(113.5, 271.9, 124.6)), dot(i, vec3(57.3, 91.7, 213.1)))) * 43758.5453);
        vec3 pos = i + 0.25 + 0.5 * h.xyz;
        float dist = length(p - normalize(pos) * e);
        float seuil = k == 0 ? 0.972 : 0.955;
        float force = h.w > seuil ? pow((h.w - seuil) / (1.0 - seuil), 4.0) * 2.6 + 0.10 : 0.0;
        float scint = 0.8 + 0.2 * sin(frameTimeCounter * (2.0 + 4.0 * h.x) + h.y * 40.0);
        r += force * scint * smoothstep(k == 0 ? 0.17 : 0.3, 0.0, dist) * mix(vec3(1.0, 0.82, 0.66), vec3(0.72, 0.84, 1.0), h.z) * (k == 0 ? 0.5 : 0.2);
    }
    // voie lactee
    vec3 axe = normalize(vec3(0.35, 0.45, 0.82));
    float b = dot(q, axe), bande = exp(-b * b * 16.0);
    float f = bruit3(q * 5.0) * 0.5 + bruit3(q * 11.0) * 0.3 + bruit3(q * 24.0) * 0.2;
    float sombre = smoothstep(0.42, 0.7, bruit3(q * 7.0 + 9.0) * 0.6 + bruit3(q * 17.0) * 0.4) * exp(-b * b * 90.0);
    r += bande * f * f * (1.0 - 0.85 * sombre) * vec3(0.62, 0.68, 0.95) * 0.05;
    return r * n * smoothstep(0.0, 0.25, d.y) * NUIT * pCiel.y;
}
vec3 astres(vec3 d, vec3 s, vec3 l) {
    vec3 c = vec3(0.0);
    float a = dot(d, s);
    c += traverse(0.0, s.y) * smoothstep(0.99965, 0.99985, a) * 160.0;
    float b = dot(d, l);
    if (b > 0.995 && l.y > -0.1) {
        vec3 x = normalize(cross(l, vec3(0.0, 0.0, 1.0))), y = cross(l, x);
        vec2 p = vec2(dot(d, x), dot(d, y)) / 0.032;
        float r2 = dot(p, p);
        if (r2 < 1.0) {
            vec3 n = vec3(p, sqrt(1.0 - r2));
            float ph = float(moonPhase) / 8.0 * 2.0 * PI;
            float jour = smoothstep(-0.03, 0.2, dot(n, vec3(sin(ph), 0.0, cos(ph))));
            float mers = smoothstep(0.3, 0.66, bruit3(n * 2.1 + 3.0) * 0.65 + bruit3(n * 5.0) * 0.35);
            float crat = bruit3(n * 13.0) * 0.6 + bruit3(n * 29.0) * 0.4;
            c += vec3(1.0, 0.97, 0.9) * (jour * mix(0.55, 1.05, mers) * (0.75 + 0.4 * crat) * 0.95 + 0.012) * smoothstep(1.0, 0.93, r2) * NUIT * smoothstep(-0.06, 0.05, l.y) * mix(1.0, 0.25, smoothstep(-0.1, 0.1, s.y));
        }
    }
    return c * (1.0 - rainStrength);
}

// ---------------------------------------------------------------- nuages
const float N_BAS = 210.0, N_HAUT = 330.0;
float couverture(vec2 p) {
    vec2 v = p * 0.0024 + frameTimeCounter * vec2(0.006, 0.002);
    float n = bruit2(v) * 0.55 + bruit2(v * 2.1 + 7.3) * 0.28 + bruit2(v * 4.3 + 1.7) * 0.17;
    float grand = bruit2(v * 0.23 + 40.0);
    return smoothstep(0.0, 0.3, n - mix(0.62 - 0.2 * grand - 0.26 * (pCiel.x - 1.0), 0.16, rainStrength));
}
float nuage(vec3 p, bool fin) {
    float h = (p.y - N_BAS) / (N_HAUT - N_BAS);
    if (h < 0.0 || h > 1.0) return 0.0;
    float c = couverture(p.xz);
    if (c <= 0.0) return 0.0;
    float d = c * smoothstep(0.0, 0.12, h) - smoothstep(0.15, 1.0, h) * (1.25 - 0.45 * c);
    if (d <= 0.0 && !fin) return 0.0;
    vec3 q = p * 0.021 + vec3(frameTimeCounter * 0.03, 0.0, 0.0);
    float e = bruit3(q) * 0.6;
    if (fin) e += bruit3(q * 2.7) * 0.28 + bruit3(q * 6.1) * 0.12; else e += 0.2;
    return sat((d - e * 0.62 * (1.0 - 0.35 * rainStrength)) * 2.6);
}
/** Ombre des nuages au sol. */
float ombreNuages(vec3 monde, vec3 dir) {
#ifdef NUAGES
    vec2 p = monde.xz + dir.xz / max(dir.y, 0.12) * (N_BAS + 30.0 - monde.y);
    return 1.0 - 0.72 * smoothstep(0.35, 1.0, couverture(p)) * (1.0 - rainStrength);
#else
    return 1.0;
#endif
}
