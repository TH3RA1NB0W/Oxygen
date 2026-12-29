#version 120

uniform sampler2D uCurves;
uniform sampler2D uBands;
uniform sampler2D uAtlas;
uniform vec2 uCurveTexSize;
uniform vec2 uBandTexSize;
uniform float uGlowRadius; // device px, > 0 only for glow passes (mode 2)

const int MAX_ITEMS = 256;
const float DATA_WIDTH = 4096.0;

varying vec2 vLocal;
varying vec4 vInfo; // x = band header index, y = mode (0 analytic, 1 cache atlas), z/w = tangent extent
varying vec4 vColor;
varying vec2 vUv;

vec4 fetchCurve(float index) {
    float ix = mod(index, DATA_WIDTH);
    float iy = floor(index / DATA_WIDTH);
    return texture2D(uCurves, (vec2(ix, iy) + 0.5) / uCurveTexSize);
}

vec4 fetchBand(float index) {
    float ix = mod(index, DATA_WIDTH);
    float iy = floor(index / DATA_WIDTH);
    return texture2D(uBands, (vec2(ix, iy) + 0.5) / uBandTexSize);
}

float bandEntry(vec4 texel, int index) {
    if (index == 0) return texel.x;
    if (index == 1) return texel.y;
    if (index == 2) return texel.z;
    return texel.w;
}

// Root validity mask from sign pattern of (p0, p1c, p2). Corresponds to Slug's root code:
// x = root t1 (downward crossing), y = root t2 (upward crossing).
vec2 rootMask(vec3 v) {
    float s0 = 1.0 - step(0.0, v.x);
    float s1 = 1.0 - step(0.0, v.y);
    float s2 = 1.0 - step(0.0, v.z);
    float r1 = max(s0 * s2 * (1.0 - s1), (1.0 - s0) * max(s1, s2));
    float r2 = max(s1 * (1.0 - s2), s0 * (1.0 - s1));
    return vec2(r1, r2);
}

// Horizontal ray (y = p.y) quadratic roots -> x offsets relative to pixel.
vec2 solveHoriz(vec4 p12, vec2 p3) {
    vec2 a = p12.xy - p12.zw * 2.0 + p3;
    vec2 b = p12.xy - p12.zw;
    float d = sqrt(max(b.y * b.y - a.y * p12.y, 0.0));
    float t1;
    float t2;
    if (abs(a.y) < 1.0 / 65536.0) {
        t1 = p12.y * (0.5 / b.y);
        t2 = t1;
    } else {
        t1 = (b.y - d) / a.y;
        t2 = (b.y + d) / a.y;
    }
    return vec2(
        (a.x * t1 - b.x * 2.0) * t1 + p12.x,
        (a.x * t2 - b.x * 2.0) * t2 + p12.x
    );
}

// Vertical ray (x = p.x) quadratic roots -> y offsets relative to pixel.
vec2 solveVert(vec4 p12, vec2 p3) {
    vec2 a = p12.xy - p12.zw * 2.0 + p3;
    vec2 b = p12.xy - p12.zw;
    float d = sqrt(max(b.x * b.x - a.x * p12.x, 0.0));
    float t1;
    float t2;
    if (abs(a.x) < 1.0 / 65536.0) {
        t1 = p12.x * (0.5 / b.x);
        t2 = t1;
    } else {
        t1 = (b.x - d) / a.x;
        t2 = (b.x + d) / a.x;
    }
    return vec2(
        (a.y * t1 - b.y * 2.0) * t1 + p12.y,
        (a.y * t2 - b.y * 2.0) * t2 + p12.y
    );
}

// Dual-ray weighted coverage (Slug reference algorithm, rewritten for GLSL 120):
// horizontal and vertical signed coverages are combined with a near-edge weight so thin
// features keep coverage in both directions; result is in [0,1].
float coverageAt(vec2 p, float headerIndex, vec2 pixelsPerEm) {
    vec4 header = fetchBand(headerIndex);
    float bandCountXF = header.x;
    float bandCountYF = header.y;
    int bandCountX = int(bandCountXF + 0.5);
    int bandCountY = int(bandCountYF + 0.5);
    if (bandCountX <= 0 || bandCountY <= 0) {
        return 0.0;
    }
    int curveBase = int(header.z + 0.5);
    float metaBase = headerIndex + 1.0;
    float listBase = metaBase + float(bandCountX + bandCountY);
    float by = clamp(floor(p.y * bandCountYF), 0.0, bandCountYF - 1.0);
    float bx = clamp(floor(p.x * bandCountXF), 0.0, bandCountXF - 1.0);

    float xcov = 0.0;
    float xwgt = 0.0;
    vec4 hmeta = fetchBand(metaBase + by);
    int hStart = int(hmeta.x + 0.5);
    int hCount = int(hmeta.y + 0.5);
    for (int i = 0; i < MAX_ITEMS; i++) {
        if (i >= hCount) {
            break;
        }
        float fi = float(i);
        float texelSlot = floor(fi * 0.25);
        vec4 entryTexel = fetchBand(listBase + float(hStart) + texelSlot);
        float entry = bandEntry(entryTexel, int(fi - texelSlot * 4.0));
        int curveLoc = curveBase + int(entry + 0.5);
        vec4 curveA = fetchCurve(float(curveLoc));
        vec4 curveB = fetchCurve(float(curveLoc + 1));
        vec4 p12 = curveA - vec4(p.x, p.y, p.x, p.y);
        vec2 p3 = curveB.xy - p;
        if (max(max(p12.x, p12.z), p3.x) * pixelsPerEm.x < -0.5) {
            break;
        }
        vec2 mask = rootMask(vec3(p12.y, p12.w, p3.y));
        if (mask.x > 0.5 || mask.y > 0.5) {
            vec2 r = solveHoriz(p12, p3) * pixelsPerEm.x;
            if (mask.x > 0.5) {
                xcov += clamp(r.x + 0.5, 0.0, 1.0);
                xwgt = max(xwgt, clamp(1.0 - abs(r.x) * 2.0, 0.0, 1.0));
            }
            if (mask.y > 0.5) {
                xcov -= clamp(r.y + 0.5, 0.0, 1.0);
                xwgt = max(xwgt, clamp(1.0 - abs(r.y) * 2.0, 0.0, 1.0));
            }
        }
    }

    float ycov = 0.0;
    float ywgt = 0.0;
    vec4 vmeta = fetchBand(metaBase + bandCountYF + bx);
    int vStart = int(vmeta.x + 0.5);
    int vCount = int(vmeta.y + 0.5);
    for (int i = 0; i < MAX_ITEMS; i++) {
        if (i >= vCount) {
            break;
        }
        float fi = float(i);
        float texelSlot = floor(fi * 0.25);
        vec4 entryTexel = fetchBand(listBase + float(vStart) + texelSlot);
        float entry = bandEntry(entryTexel, int(fi - texelSlot * 4.0));
        int curveLoc = curveBase + int(entry + 0.5);
        vec4 curveA = fetchCurve(float(curveLoc));
        vec4 curveB = fetchCurve(float(curveLoc + 1));
        vec4 p12 = curveA - vec4(p.x, p.y, p.x, p.y);
        vec2 p3 = curveB.xy - p;
        if (max(max(p12.y, p12.w), p3.y) * pixelsPerEm.y < -0.5) {
            break;
        }
        vec2 mask = rootMask(vec3(p12.x, p12.z, p3.x));
        if (mask.x > 0.5 || mask.y > 0.5) {
            vec2 r = solveVert(p12, p3) * pixelsPerEm.y;
            if (mask.x > 0.5) {
                ycov -= clamp(r.x + 0.5, 0.0, 1.0);
                ywgt = max(ywgt, clamp(1.0 - abs(r.x) * 2.0, 0.0, 1.0));
            }
            if (mask.y > 0.5) {
                ycov += clamp(r.y + 0.5, 0.0, 1.0);
                ywgt = max(ywgt, clamp(1.0 - abs(r.y) * 2.0, 0.0, 1.0));
            }
        }
    }

    float coverage = max(
        abs(xcov * xwgt + ycov * ywgt) / max(xwgt + ywgt, 1.0 / 65536.0),
        min(abs(xcov), abs(ycov))
    );
    return clamp(coverage, 0.0, 1.0);
}

float analytic() {
    vec2 p = vLocal;
    vec2 emsPerPixel = max(fwidth(p), vec2(1e-8));
    vec2 pixelsPerEm = vec2(1.0) / emsPerPixel;
    return coverageAt(p, vInfo.x, pixelsPerEm);
}

// Outer-glow pass (Epsilon-Edit BlurText analogue): 9x9 Gaussian sampling of the glyph coverage
// around the fragment, then pow/scale so the halo falls off softly. uGlowRadius is in device px.
float glowCoverage() {
    vec2 p = vLocal;
    vec2 ddx = dFdx(p);
    vec2 ddy = dFdy(p);
    vec2 emsPerPixel = max(fwidth(p), vec2(1e-8));
    vec2 pixelsPerEm = vec2(1.0) / emsPerPixel;
    float radius = max(uGlowRadius, 0.001);
    float sigma = max(radius * 0.65, 0.5);
    float sampleRadius = max(radius * 1.1, 1.0);
    float total = 0.0;
    float weightTotal = 0.0;
    for (int y = -4; y <= 4; y++) {
        for (int x = -4; x <= 4; x++) {
            vec2 offset = ddx * (float(x) * sampleRadius * 0.25) + ddy * (float(y) * sampleRadius * 0.25);
            float distanceSquared = float(x * x + y * y) * sampleRadius * sampleRadius * 0.0625;
            float weight = exp(-distanceSquared / (2.0 * sigma * sigma));
            total += coverageAt(p + offset, vInfo.x, pixelsPerEm) * weight;
            weightTotal += weight;
        }
    }
    float blurred = total / max(weightTotal, 0.0001);
    return pow(clamp(blurred, 0.0, 1.0), 1.35) * 0.78;
}

void main() {
    float coverage;
    if (vInfo.y > 1.5) {
        coverage = glowCoverage();
    } else if (vInfo.y > 0.5) {
        coverage = texture2D(uAtlas, vUv).r;
    } else {
        coverage = analytic();
    }
    if (coverage <= 0.0) {
        discard;
    }
    gl_FragColor = vec4(vColor.rgb, vColor.a * coverage);
}
