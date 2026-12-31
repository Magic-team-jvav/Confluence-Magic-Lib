#version 150

uniform sampler2D PortalSampler;
uniform vec3 PortalColor;
uniform float PortalUnpaired;

in float portalRadius;

out vec4 fragColor;

void main() {
    // 门内画面是整屏渲染到离屏纹理的，所以直接用当前像素的屏幕坐标采样它。
    vec2 screenSize = vec2(textureSize(PortalSampler, 0));
    vec2 uv = gl_FragCoord.xy / screenSize;
    vec3 viewColor = texture(PortalSampler, uv).rgb;
    // 没有配对门时，门内直接输出黑色。
    viewColor = mix(viewColor, vec3(0.0), PortalUnpaired);
    // UV0.x 在门中心为 0、椭圆边缘为 1，用它在门边缘画一圈门颜色。
    float rim = smoothstep(0.86, 0.96, portalRadius);
    fragColor = vec4(mix(viewColor, PortalColor, rim), 1.0);
}
