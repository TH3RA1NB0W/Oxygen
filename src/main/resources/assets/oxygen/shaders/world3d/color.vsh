#version 120

// Vertex shader for the deferred 3D overlay pass (WorldRenderer3D, post-OptiFine shaderpack).
// Vertices are camera-relative (worldPos - viewerPos); uProj/uModelView are the matrices captured
// at Render3DEvent time, so the fixed-function matrix stack is never touched.

attribute vec3 aPos;
attribute vec4 aColor;

uniform mat4 uProj;
uniform mat4 uModelView;

varying vec4 vColor;

void main() {
    vec4 eye = uModelView * vec4(aPos, 1.0);
    gl_Position = uProj * eye;
    vColor = aColor;
}
