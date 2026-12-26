uniform mat4 shadowModelView, shadowProjection, shadowProjectionInverse;
uniform sampler2D shadowtex0;
uniform sampler2DShadow shadowtex1;
const bool shadowHardwareFiltering1 = true;
float deformation(vec2 p) { return length(p) * 0.88 + 0.12; }
vec3 deforme(vec3 p) { return vec3(p.xy / deformation(p.xy), p.z * 0.25); }
vec3 versOmbre(vec3 joueur) {
    vec4 p = shadowProjection * (shadowModelView * vec4(joueur, 1.0));
    return p.xyz;
}
float ombreSimple(vec3 joueur) {
    vec3 p = versOmbre(joueur);
    if (max(abs(p.x), abs(p.y)) > 0.97) return 1.0;
    p = deforme(p) * 0.5 + 0.5;
    return texture(shadowtex1, vec3(p.xy, p.z - 0.0002));
}
/** Ombre a contour net pres de l'objet, floue plus loin. */
float ombreDouce(vec3 joueur, vec3 n, float ndl, float grain) {
    float dist = length(joueur);
    float bord = smoothstep(shadowDistance * 0.8, shadowDistance * 0.97, dist);
    if (bord >= 1.0) return 1.0;
    vec3 clip = versOmbre(joueur);
    float def = deformation(clip.xy);
    float texel = 2.0 * shadowDistance / float(shadowMapResolution) * def;   // taille d'un point d'ombre, en blocs
    clip = versOmbre(joueur + n * texel * (1.1 + 1.6 * (1.0 - ndl)) + n * 0.012);
    float biais = 0.00006;
    float base = 0.5 / shadowDistance;   // un bloc, en coordonnees d'ombre
    float angle = grain * 2.0 * PI, somme = 0.0, nb = 0.0;
    float zr = clip.z * 0.25 * 0.5 + 0.5;
    for (int i = 0; i < 6; i++) {
        float r = sqrt((float(i) + 0.5) / 6.0), a = angle + float(i) * 2.399963;
        vec2 q = clip.xy + vec2(cos(a), sin(a)) * r * base * 2.0 * 0.9;
        float z = textureLod(shadowtex0, q / deformation(q) * 0.5 + 0.5, 0.0).r;
        if (z < zr - biais) { somme += z; nb += 1.0; }
    }
    float flou = 0.03;
    if (nb > 0.0) {
        float ecart = (zr - somme / nb) * 2.0 / 0.25 * abs(shadowProjectionInverse[2][2]);   // blocs entre l'objet et son ombre
        flou = clamp(ecart * 0.022, 0.025, 0.55);
    }
    flou = max(flou, texel * 0.8) * 2.0 * base;
    float s = 0.0;
    for (int i = 0; i < 14; i++) {
        float r = sqrt((float(i) + 0.5) / 14.0), a = angle + float(i) * 2.399963;
        vec2 q = clip.xy + vec2(cos(a), sin(a)) * r * flou;
        s += texture(shadowtex1, vec3(q / deformation(q) * 0.5 + 0.5, zr - biais));
    }
    return mix(s / 14.0, 1.0, bord);
}
