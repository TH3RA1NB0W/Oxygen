#version 120
// OxygenGraphics unified 2D vertex shader (GLSL 120, GL 2.1 baseline).
// Positions are in virtual canvas units (1920x1080 canvas); uPxPerUnit maps them to framebuffer pixels.

attribute vec2 aPos;
attribute vec2 aLocal;
attribute vec2 aHalf;
attribute vec4 aShape;   // x=radius, y=paramA (stroke width / blur), z=paramB (unused), w=mode
attribute vec2 aUv;
attribute vec4 aColor;
attribute vec4 aColor2;

uniform vec2 uViewport;    // framebuffer size in pixels
uniform vec2 uOriginPx;    // framebuffer pixel position of virtual (0,0)
uniform float uPxPerUnit;  // framebuffer pixels per virtual unit

varying vec2 vLocal;
varying vec2 vHalf;
varying vec4 vShape;
varying vec2 vUv;
varying vec4 vColor;
varying vec4 vColor2;

void main() {
    vec2 px = aPos * uPxPerUnit + uOriginPx;
    vec2 ndc = vec2(px.x / uViewport.x * 2.0 - 1.0, 1.0 - px.y / uViewport.y * 2.0);
    gl_Position = vec4(ndc, 0.0, 1.0);
    vLocal = aLocal;
    vHalf = aHalf;
    vShape = aShape;
    vUv = aUv;
    vColor = aColor;
    vColor2 = aColor2;
}
