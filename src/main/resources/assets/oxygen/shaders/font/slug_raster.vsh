#version 120

attribute vec2 aPixelPos;

uniform vec2 uSlot;
uniform vec2 uAtlasSize;

varying vec2 vCellPos;

void main() {
    vCellPos = aPixelPos - uSlot;
    vec2 ndc = (aPixelPos / uAtlasSize) * 2.0 - 1.0;
    gl_Position = vec4(ndc, 0.0, 1.0);
}
