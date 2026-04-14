in vec4 inPosition;
out vec2 texCoord;

void main() {
    // inPosition.xy is [0,1] — map to UV and to full-screen NDC [-1,1]
    texCoord   = inPosition.xy;
    gl_Position = vec4(inPosition.xy * 2.0 - 1.0, 0.0, 1.0);
}
