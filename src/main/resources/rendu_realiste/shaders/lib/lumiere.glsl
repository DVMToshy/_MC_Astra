/** Lumiere des torches et lampes : chaude, forte tout pres, qui s'eteint vite. */
vec3 lumiereBloc(float b) {
    float f = pow(b, 2.6) * 0.85 + pow(b, 9.0) * 1.1;
    return mix(vec3(1.0, 0.47, 0.17), vec3(1.0, 0.72, 0.42), pow(b, 3.0)) * f * 0.62 * pLumiere.y;
}
/** Lumiere du ciel recue de partout. */
vec3 lumiereCiel(float c, vec3 n, vec3 ambiant, vec3 sol) {
    float f = c * c * (0.35 + 0.65 * c);
    vec3 c1 = mix(sol, ambiant, n.y * 0.4 + 0.6);
    c1 = mix(c1, vec3(luma(c1)), 0.4);   // sinon les visages a l'ombre sont gris bleu
    return 1.6 * f * c1;   // assez pour que les ombres ne soient pas noires
}
