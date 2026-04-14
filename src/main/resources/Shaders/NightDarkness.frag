uniform sampler2D m_Texture;
uniform float m_DayFactor;
uniform float m_AspectRatio;
uniform int m_NumLights;
uniform float m_LightData[24];

in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec4 color = texture(m_Texture, texCoord);

    float dayF = clamp(m_DayFactor, 0.0, 1.0);
    // Darkness: 0=day (no darkening), 0.90=night (very dark)
    float darkAmount = pow(1.0 - dayF, 2.0) * 0.90;

    // Torch glow contributions from nearby houses
    float torchGlow = 0.0;
    for (int i = 0; i < 8; i++) {
        if (i >= m_NumLights) break;
        float lx = m_LightData[i * 3 + 0];
        float ly = m_LightData[i * 3 + 1];
        float lr = m_LightData[i * 3 + 2];
        vec2 delta = texCoord - vec2(lx, ly);
        delta.x *= m_AspectRatio;
        float dist = length(delta);
        if (dist < lr) {
            float a = 1.0 - dist / lr;
            torchGlow += a * a * a;
        }
    }
    torchGlow = clamp(torchGlow, 0.0, 1.0);

    // Reduce darkness near torches
    float effectiveDark = darkAmount * (1.0 - torchGlow * 0.88);

    // Night tint: deep blue
    vec3 nightTint = vec3(0.01, 0.01, 0.05);
    vec3 result = mix(color.rgb, nightTint, effectiveDark);

    // Add warm orange glow near torches (only at night)
    if (torchGlow > 0.0 && darkAmount > 0.1) {
        vec3 warm = result * vec3(1.9, 1.15, 0.35);
        result = mix(result, warm, torchGlow * darkAmount * 0.65);
    }

    fragColor = vec4(result, color.a);
}
