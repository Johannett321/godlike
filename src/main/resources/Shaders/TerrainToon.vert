uniform mat4 g_WorldViewProjectionMatrix;
uniform mat3 g_NormalMatrix;
uniform float m_HeightScale;

in vec3 inPosition;
in vec3 inNormal;

out float vHeight;
out vec3  vNormal;

void main() {
    gl_Position = g_WorldViewProjectionMatrix * vec4(inPosition, 1.0);
    vHeight     = inPosition.y / m_HeightScale;
    vNormal     = normalize(g_NormalMatrix * inNormal);
}
