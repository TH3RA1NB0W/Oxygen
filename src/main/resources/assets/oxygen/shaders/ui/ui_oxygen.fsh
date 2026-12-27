#version 120
// OxygenGraphics unified 2D fragment shader (GLSL 120, GL 2.1 baseline).
// One program draws rounded-rect fills, strokes, soft shadows, gradients and rounded textures
// using signed distance fields so all primitives can share a single vertex batch.

uniform sampler2D uTexture;
uniform int uUseTexture;
uniform float uAA;          // virtual units per framebuffer pixel (antialias width)

// Segmented outer glow: union SDF of up to 32 rectangles, analytic sigmoid falloff (no FBO).
#define MAX_SEGMENTS 32
uniform int uSegCount;
uniform float uSegBlur;
uniform vec4 uSegRects[MAX_SEGMENTS];   // x, y, w, h in virtual canvas units
uniform vec4 uSegColors[MAX_SEGMENTS];  // linear-ish RGBA, per segment

varying vec2 vLocal;
varying vec2 vHalf;
varying vec4 vShape;
varying vec2 vUv;
varying vec4 vColor;
varying vec4 vColor2;

// Epsilon's logistic falloff: tighter and dimmer than a Gaussian CDF (at r/2 coverage is
// 0.018 vs 0.159), keeping the outer glow subtle.
float axisStep(float t, float range) {
    return 1.0 / (1.0 + exp(4.0 * t / range));
}

void main() {
    float mode = vShape.w;
    float coverage;
    vec4 color = vColor;

    if (mode > 4.5) {
        // vLocal carries virtual canvas coordinates for this quad; segments share the same space.
        int count = uSegCount > MAX_SEGMENTS ? MAX_SEGMENTS : (uSegCount < 0 ? 0 : uSegCount);
        float blur = max(uSegBlur, 0.01);
        float dist = 1e20;
        float covered = 0.0;
        vec4 segColor = vColor;
        for (int i = 0; i < MAX_SEGMENTS; i++) {
            if (i >= count) break;
            vec4 rect = uSegRects[i];
            vec2 halfSize = max(rect.zw * 0.5, vec2(0.0));
            vec2 q = abs(vLocal - (rect.xy + halfSize)) - halfSize;
            float sd = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0);
            if (sd < dist) {
                dist = sd;
                segColor = uSegColors[i];
            }
            float gx = axisStep(rect.x - vLocal.x, blur)
                     * axisStep(vLocal.x - rect.x - max(rect.z, 0.0), blur);
            float gy = axisStep(rect.y - vLocal.y, blur)
                     * axisStep(vLocal.y - rect.y - max(rect.w, 0.0), blur);
            covered += gx * gy;
        }
        // Strictly outside the union of row rects (Epsilon's formula); the dist=0 boundary is
        // hidden by drawing the row backgrounds after the glow.
        coverage = clamp(covered, 0.0, 1.0) * step(0.0, dist);
        color = vec4(segColor.rgb, segColor.a * vColor.a);
        if (coverage <= 0.001) discard;
    } else {
    float radius = clamp(vShape.x, 0.0, min(vHalf.x, vHalf.y));
    vec2 q = abs(vLocal) - (vHalf - vec2(radius));
    float dist = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;

    if (mode < 0.5) {
        coverage = clamp(0.5 - dist / uAA, 0.0, 1.0);
    } else if (mode < 1.5) {
        float width = max(vShape.y, uAA);
        float band = abs(dist + width * 0.5) - width * 0.5;
        coverage = clamp(0.5 - band / uAA, 0.0, 1.0);
    } else if (mode < 2.5) {
        float soft = max(vShape.y, uAA);
        float c = clamp(0.5 - dist / soft, 0.0, 1.0);
        coverage = c * c;
    } else if (mode < 3.5) {
        float t = clamp(vLocal.x / max(vHalf.x, 0.0001) * 0.5 + 0.5, 0.0, 1.0);
        color = mix(vColor, vColor2, t);
        coverage = clamp(0.5 - dist / uAA, 0.0, 1.0);
    } else {
        float t = clamp(vLocal.y / max(vHalf.y, 0.0001) * 0.5 + 0.5, 0.0, 1.0);
        color = mix(vColor, vColor2, t);
        coverage = clamp(0.5 - dist / uAA, 0.0, 1.0);
    }
    }

    if (uUseTexture == 1) {
        color *= texture2D(uTexture, vUv);
    }

    gl_FragColor = vec4(color.rgb, color.a * coverage);
}
