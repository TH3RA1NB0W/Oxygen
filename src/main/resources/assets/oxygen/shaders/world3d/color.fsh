#version 120

// Flat vertex-colored fragment shader for the deferred 3D overlay pass.
// Colors bypass the shaderpack's gbuffers/tonemapping/glow chain on purpose.

varying vec4 vColor;

void main() {
    gl_FragColor = vColor;
}
