uniform mat4 g_WorldViewProjectionMatrix;
uniform mat3 g_NormalMatrix;
uniform float m_HeightScale;

in vec3 inPosition;
in vec3 inNormal;

out float vHeight;
out vec3  vNormal;
out vec2  vRiverUV;

void main() {
    gl_Position = g_WorldViewProjectionMatrix * vec4(inPosition, 1.0);
    vHeight     = inPosition.y / m_HeightScale;
    vNormal     = normalize(g_NormalMatrix * inNormal);
    // Map world XZ [-64, +64] → UV [0, 1] for the 129-tile map
    vRiverUV    = (inPosition.xz + 64.0) / 128.0;
}
