#version 120

attribute vec2 aPos;
attribute vec2 aLocal;
attribute vec4 aInfo; // x = band header index, y = mode (0 analytic, 1 cache atlas, 2 analytic glow), z/w = local-x/y tangent extent in GUI units
attribute vec4 aColor;
attribute vec2 aUv;

uniform mat4 uMvp;
uniform vec2 uScreenSize;
uniform float uGlowRadius; // device px, > 0 only for glow passes (mode 2)

varying vec2 vLocal;
varying vec4 vInfo;
varying vec4 vColor;
varying vec2 vUv;

void main() {
    vec4 clip = uMvp * vec4(aPos, 0.0, 1.0);
    vec2 local = aLocal;
    if ((aInfo.y < 0.5 || aInfo.y > 1.5) && (aInfo.z != 0.0 || aInfo.w != 0.0)) {
        // Dynamic half-device-pixel expansion for the analytic path: maps the 0.5px AA footprint
        // of glyph edges into local coordinates for any MVP (axis-aligned, scaled, rotated, perspective).
        // Glow passes (mode 2) expand the quad by the blur footprint instead so the halo has pixels.
        vec4 cx = uMvp * vec4(aInfo.z, 0.0, 0.0, 0.0);
        vec4 cy = uMvp * vec4(0.0, -aInfo.w, 0.0, 0.0);
        float cw = abs(clip.w) < 1e-6 ? 1.0 : clip.w;
        vec2 ndc = clip.xy / cw;
        vec2 sx = uScreenSize * 0.5 * (cx.xy - ndc * cx.w) / cw;
        vec2 sy = uScreenSize * 0.5 * (cy.xy - ndc * cy.w) / cw;
        float det = abs(sx.x * sy.y - sx.y * sy.x);
        if (det > 1e-12) {
            float pad = aInfo.y > 1.5 ? (uGlowRadius * 1.1 + 1.5) : 0.5;
            vec2 dir = aLocal * 2.0 - 1.0;
            vec2 dq = dir * vec2(pad * length(sy) / det, pad * length(sx) / det);
            vec2 pos = aPos + vec2(aInfo.z * dq.x, -aInfo.w * dq.y);
            local = aLocal + dq;
            clip = uMvp * vec4(pos, 0.0, 1.0);
        }
    }
    gl_Position = clip;
    vLocal = local;
    vInfo = aInfo;
    vColor = aColor;
    vUv = aUv;
}
