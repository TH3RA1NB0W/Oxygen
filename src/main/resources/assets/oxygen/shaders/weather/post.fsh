#version 120

// No-shader weather post-process: wet ground SSR reflections, puddles, ripples and rainy fog.
// Inputs are the captured world color + depth textures from WeatherPostProcessor.

uniform sampler2D sceneColor;
uniform sampler2D sceneDepth;
uniform vec2 resolution;
uniform mat4 projection;
uniform mat4 invProjection;
uniform mat4 modelView;
uniform mat4 invModelView;
uniform vec3 cameraPos;
uniform vec3 fogColor;
uniform float wetness;
uniform float reflectionStrength;
uniform float fogDensity;
uniform float fogHeight;
uniform float fogBaseY;
uniform float time;

varying vec2 vUv;

float hash12(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
}

float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm2(vec2 p) {
    return valueNoise(p) * 0.62
        + valueNoise(p * 2.03 + vec2(13.7, 4.1)) * 0.28
        + valueNoise(p * 4.11 + vec2(7.3, 19.9)) * 0.10;
}

vec3 viewPosFromDepth(vec2 uv, float depth) {
    vec4 ndc = vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    vec4 v = invProjection * ndc;
    return v.xyz / max(v.w, 0.00001);
}

// Wispy 3D-ish noise for the ground mist: smooth world-XZ noise with only a slight vertical curl.
// Frequencies stay low and the highest octave is gone on purpose: high-frequency detail aliases along
// the low step count and makes the layer shimmer while the camera moves.
float mistNoise(vec3 p, float drift) {
    vec2 q = p.xz + vec2(drift * 0.24, drift * 0.11);
    float a = valueNoise(q * 0.40 + vec2(p.y * 0.35, 0.0));
    float b = valueNoise(q * 0.95 + vec2(13.1, -7.7) + vec2(p.y * 0.45, p.y * 0.18));
    return a * 0.68 + b * 0.32;
}

vec3 worldPosFromView(vec3 vp) {
    return cameraPos + (invModelView * vec4(vp, 1.0)).xyz;
}

// Height change over horizontal distance between two neighbouring pixels. Horizontal ground gives
// ~0, vertical walls / foliage billboards / curved entities give >= 1, so a pixel can be classified
// as "up-facing ground" from world coordinates instead of a noisy depth-reconstructed normal.
float surfaceSlope(vec3 a, vec3 b) {
    vec2 h = b.xz - a.xz;
    return abs(b.y - a.y) / max(length(h), 0.0001);
}

void main() {
    vec2 uv = vUv;
    float rawDepth = texture2D(sceneDepth, uv).r;
    vec4 scene = texture2D(sceneColor, uv);
    vec3 viewPos = viewPosFromDepth(uv, rawDepth);
    // The captured modelview is the feet-relative camera matrix (rotation + eye-height offset), so
    // the modelview origin maps to the eye offset from the player's feet. cameraPos is the feet
    // position; adding that offset gives the real eye position the projection was built from.
    // Using cameraPos.y directly put the mist slab ~1.6 blocks off the eye and showed the fog above
    // the crosshair instead of on the ground.
    vec3 eyePos = cameraPos + (invModelView * vec4(0.0, 0.0, 0.0, 1.0)).xyz;
    vec3 upView = normalize((modelView * vec4(0.0, 1.0, 0.0, 0.0)).xyz);
    vec3 color = scene.rgb;
    float viewDist = length(viewPos);
    vec2 texel = 1.0 / resolution;

    if (rawDepth < 0.9999 && viewDist > 0.02) {
        vec2 uvL = uv - vec2(texel.x, 0.0);
        vec2 uvR = uv + vec2(texel.x, 0.0);
        vec2 uvD = uv - vec2(0.0, texel.y);
        vec2 uvU = uv + vec2(0.0, texel.y);
        float dL = texture2D(sceneDepth, uvL).r;
        float dR = texture2D(sceneDepth, uvR).r;
        float dD = texture2D(sceneDepth, uvD).r;
        float dU = texture2D(sceneDepth, uvU).r;

        vec3 pL = viewPosFromDepth(uvL, dL);
        vec3 pR = viewPosFromDepth(uvR, dR);
        vec3 pD = viewPosFromDepth(uvD, dD);
        vec3 pU = viewPosFromDepth(uvU, dU);

        vec3 wc = worldPosFromView(viewPos);
        float far = 100.0;
        float sL = dL >= 0.9999 ? far : surfaceSlope(wc, worldPosFromView(pL));
        float sR = dR >= 0.9999 ? far : surfaceSlope(wc, worldPosFromView(pR));
        float sD = dD >= 0.9999 ? far : surfaceSlope(wc, worldPosFromView(pD));
        float sU = dU >= 0.9999 ? far : surfaceSlope(wc, worldPosFromView(pU));

        // Pick the flatter side per axis: a ground pixel next to a wall, step, water edge, grass blade
        // or block seam keeps its wet state from the flat neighbour, so no bright outline appears.
        // Non-ground surfaces (walls, foliage, particles, armor) still fail on the other axis.
        float slope = max(min(sL, sR), min(sD, sU));
        float ground = 1.0 - smoothstep(0.22, 0.5, slope);

        if (ground > 0.002 && wetness > 0.004 && reflectionStrength > 0.004) {
            vec2 worldXZ = wc.xz;

            float n = fbm2(worldXZ * 0.28);
            float n2 = fbm2(worldXZ * 0.83 + vec2(17.3, -9.1));
            float pattern = n * 0.72 + n2 * 0.28;
            float puddle = smoothstep(0.44 - wetness * 0.22, 0.66 - wetness * 0.18, pattern);

            float wet = clamp(wetness * 1.3, 0.0, 1.0);
            float wetAmount = wet * ground * (0.52 + 0.48 * puddle);
            wetAmount *= smoothstep(0.08, 0.65, viewDist);
            wetAmount *= 1.0 - smoothstep(36.0, 68.0, viewDist);

            if (wetAmount > 0.002) {
                float t = time;
                float rp1 = sin(worldXZ.x * 3.3 + t * 3.2 + sin(worldXZ.y * 2.7 - t * 2.1));
                float rp2 = sin(worldXZ.y * 4.1 - t * 3.7 + sin(worldXZ.x * 3.4 + t * 2.6));
                vec3 jitterWorld = vec3(rp1, 0.0, rp2) * (0.05 * (0.25 + 0.75 * puddle));
                vec3 jitterView = (modelView * vec4(jitterWorld, 0.0)).xyz;
                vec3 reflNormal = normalize(upView + jitterView);
                vec3 reflDir = reflect(normalize(viewPos), reflNormal);

                vec3 rayPos = viewPos + upView * 0.05;
                float stepLen = 0.3 + viewDist * 0.009;
                float hit = 0.0;
                vec2 hitUV = vec2(0.0);

                for (int i = 0; i < 22; i++) {
                    if (hit < 0.5) {
                        rayPos += reflDir * stepLen;
                        vec4 clip = projection * vec4(rayPos, 1.0);
                        if (clip.w > 0.0001) {
                            vec2 suv = clip.xy / clip.w * 0.5 + 0.5;
                            if (suv.x > 0.003 && suv.x < 0.997 && suv.y > 0.003 && suv.y < 0.997) {
                                float sd = texture2D(sceneDepth, suv).r;
                                if (sd < 0.9999) {
                                    vec3 sp = viewPosFromDepth(suv, sd);
                                    float rayDepth = -rayPos.z;
                                    float sceneDepth = -sp.z;
                                    float diff = rayDepth - sceneDepth;
                                    if (diff > 0.018 && diff < stepLen * 2.8) {
                                        hit = 1.0;
                                        hitUV = suv;
                                    }
                                }
                            }
                        }
                    }
                }

                vec3 reflColor = fogColor * 0.86;
                if (hit > 0.5) {
                    float blur = mix(0.0045, 0.0012, puddle);
                    vec3 rc = texture2D(sceneColor, hitUV).rgb * 0.5;
                    rc += texture2D(sceneColor, clamp(hitUV + vec2(blur, 0.0), vec2(0.001), vec2(0.999))).rgb * 0.25;
                    rc += texture2D(sceneColor, clamp(hitUV - vec2(blur, 0.0), vec2(0.001), vec2(0.999))).rgb * 0.25;
                    reflColor = mix(reflColor, rc, hit);
                }
                reflColor *= vec3(0.80, 0.89, 1.0);

                vec3 viewDir = normalize(-viewPos);
                float ndv = clamp(dot(upView, viewDir), 0.0, 1.0);
                float fres = 0.04 + 0.96 * pow(1.0 - ndv, 4.0);
                float reflMix = clamp(wetAmount * (0.26 + 0.56 * fres) * reflectionStrength, 0.0, 0.88);

                color *= mix(1.0, 0.54, wetAmount);
                color = mix(color, reflColor, reflMix);
            }
        }
    }

    // Ground mist (dry-ice style): a world-space slab resting on the local ground, evaluated along the
    // view ray. The vertical density profile pow(1-h, 1.6) is integrated analytically over the in-slab
    // segment, and the wisp noise is averaged at three fixed world positions along that segment, so the
    // layer keeps a volumetric read (rays pass through fog in front of surfaces, grazing rays collect
    // more, wisps vary with depth) while every input is a smooth, bounded function of the camera: no
    // ray-step aliasing, no per-pixel depth jitter, no opaque sheet.
    if (fogDensity > 0.001 && fogHeight > 0.1) {
        if (rawDepth < 0.9999 && viewDist > 0.05) {
            vec3 endWorld = worldPosFromView(viewPos);
            vec3 rayDir = normalize((invModelView * vec4(normalize(viewPos), 0.0)).xyz);
            // Anchor to the local surface when it sits below the reference ground (valleys, water,
            // lower terrain); the +0.05 bias keeps block tops (y = integer +/- depth error) stable.
            float baseY = min(fogBaseY, floor(endWorld.y + 0.05));
            float topY = baseY + fogHeight;

            float s0 = 0.0;
            float s1 = viewDist;
            float dirY = rayDir.y;
            if (abs(dirY) < 0.0001) {
                if (eyePos.y < baseY || eyePos.y > topY) {
                    s1 = 0.0;
                }
            } else {
                float ta = (baseY - eyePos.y) / dirY;
                float tb = (topY - eyePos.y) / dirY;
                s0 = max(0.0, min(ta, tb));
                s1 = min(viewDist, max(ta, tb));
            }

            if (s1 > s0) {
                float y0 = eyePos.y + dirY * s0;
                float y1 = eyePos.y + dirY * s1;
                float ua = clamp((topY - y0) / fogHeight, 0.0, 1.0);
                float ub = clamp((topY - y1) / fogHeight, 0.0, 1.0);
                float slope = dirY / fogHeight;
                float pathLen;
                if (abs(slope) > 0.001) {
                    // integral of pow(u, 1.6) ds along the ray, u linear in s
                    pathLen = (pow(ua, 2.6) - pow(ub, 2.6)) / (2.6 * slope);
                } else {
                    pathLen = (s1 - s0) * pow((ua + ub) * 0.5, 1.6);
                }
                pathLen = clamp(pathLen, 0.0, 5.0);

                vec3 pA = eyePos + rayDir * mix(s0, s1, 0.2);
                vec3 pB = eyePos + rayDir * mix(s0, s1, 0.5);
                vec3 pC = eyePos + rayDir * mix(s0, s1, 0.8);
                float n = mistNoise(pA, time) * 0.30
                        + mistNoise(pB, time) * 0.40
                        + mistNoise(pC, time) * 0.30;
                float patch = smoothstep(0.40 - 0.10 * wetness, 0.78 - 0.08 * wetness, n);

                float distFade = 1.0 - smoothstep(26.0, 56.0, viewDist);
                float opticalDepth = pathLen * patch * distFade * fogDensity * 0.42;
                float mist = 1.0 - exp(-max(opticalDepth, 0.0));
                mist = clamp(mist, 0.0, 0.68);
                vec3 mistColor = mix(fogColor, vec3(0.82, 0.88, 0.96), 0.42);
                color = mix(color, mistColor, mist);
            }
        }
    }

    gl_FragColor = vec4(color, 1.0);
}
