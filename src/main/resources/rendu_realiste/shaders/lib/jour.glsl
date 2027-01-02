// Lumiere du moment, preparee par prepare.fsh.
uniform sampler2D colortex7;
void lireJour() {
    S = normalize(mat3(gbufferModelViewInverse) * sunPosition); L = -S;
    D = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    cS = texelFetch(colortex7, ivec2(0, 0), 0).rgb;
    cA = texelFetch(colortex7, ivec2(1, 0), 0).rgb;
    cSol = cA * 0.45;
}
