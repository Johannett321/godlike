in vec4 inPosition;
out vec2 texCoord;

void main() {
    texCoord    = inPosition.xy;
    gl_Position = vec4(inPosition.xy * 2.0 - 1.0, 0.0, 1.0);
}
