package io.legado.app.ui.book.read.page.effect

/**
 * 其余特效的 AGSL 遮罩着色器。
 *
 * 思路统一：每个特效只描述「新页在某个像素露出的比例 effectMask」，
 * 由 [PRELUDE] + 各自的 mask 函数 + [POSTLUDE] 拼成完整着色器。
 * 边界附近统一叠一层 uTint 着色，保证翻页过程有色、且颜色可配置。
 */
object GpuMaskShaders {

    private const val PRELUDE = """
        uniform float2 uSize;
        uniform float uProgress;
        uniform float uForward;
        uniform float uOriginY;
        uniform float3 uPaperColor;
        uniform float4 uTint;
        uniform shader uOutgoing;
        uniform shader uIncoming;

        float hash21(float2 p) {
            p = fract(p * float2(123.34, 456.21));
            p += dot(p, p + 45.32);
            return fract(p.x * p.y);
        }

        float noise2(float2 p) {
            float2 i = floor(p);
            float2 f = fract(p);
            f = f * f * (3.0 - 2.0 * f);
            return mix(mix(hash21(i), hash21(i + float2(1.0, 0.0)), f.x),
                       mix(hash21(i + float2(0.0, 1.0)), hash21(i + float2(1.0)), f.x), f.y);
        }

        float leftMask(float x, float edge, float soft) {
            return 1.0 - smoothstep(edge - soft, edge + soft, x);
        }
    """

    private const val POSTLUDE = """
        half4 main(float2 fragCoord) {
            float2 uv = fragCoord / uSize;
            float x = mix(1.0 - uv.x, uv.x, uForward);
            float m = clamp(effectMask(uv, x, uProgress), 0.0, 1.0);
            float2 suv = clamp(uv, float2(0.001), float2(0.999)) * uSize;
            half4 oldPage = uOutgoing.eval(suv);
            half4 newPage = uIncoming.eval(suv);
            half4 outp = mix(oldPage, newPage, half(m));
            float env = sin(uProgress * 3.14159265);
            // 边界着色：只在「正在翻开的那条缝」附近上色
            float edge = smoothstep(0.02, 0.10, m) * smoothstep(0.98, 0.90, m);
            outp.rgb = mix(outp.rgb, uTint.rgb, half(edge * 0.55 * uTint.a * env));
            return outp;
        }
    """

    private fun shader(maskBody: String): String =
        PRELUDE + "\nfloat effectMask(float2 uv, float x, float p) {\n" + maskBody + "\n}\n" + POSTLUDE

    /** 5 百叶窗 */
    val BLINDS: String = shader(
        """
        float bars = 12.0;
        float i = floor(uv.y * bars);
        float local = clamp(p * 1.25 - i * 0.05, 0.0, 1.0);
        float f = fract(uv.y * bars);
        return 1.0 - smoothstep(local - 0.03, local + 0.03, f);
        """
    )

    /** 6 卷边阴影 */
    val CURL: String = shader(
        """
        float edge = p * 1.15 - 0.05;
        return leftMask(x, edge, 0.03);
        """
    )

    /** 7 纸纹灼边 */
    val BURN: String = shader(
        """
        float edge = p * 1.10;
        float jitter = (noise2(float2(uv.y * 38.0, 3.0)) - 0.5) * 0.06;
        return leftMask(x, edge + jitter, 0.025);
        """
    )

    /** 8 雨滴滑落 */
    val RAIN: String = shader(
        """
        float m = 0.0;
        for (int gy = 0; gy < 6; gy++) {
            for (int gx = 0; gx < 4; gx++) {
                float2 cell = float2(float(gx), float(gy));
                float h = hash21(cell * 1.7);
                float cx = (float(gx) + hash21(cell + 3.1)) / 4.0;
                float cy = (float(gy) + hash21(cell + 7.7)) / 6.0;
                float local = clamp(p * (0.8 + h) - hash21(cell + 1.3) * 0.4, 0.0, 1.0);
                float2 d = float2((uv.x - cx) * 6.0, (uv.y - cy) * 2.0);
                float r = local * 0.55;
                m = max(m, 1.0 - smoothstep(r - 0.15, r + 0.15, length(d)));
            }
        }
        return m;
        """
    )

    /** 9 点阵扩散 */
    val DOTS: String = shader(
        """
        float m = 0.0;
        for (int gy = 0; gy < 9; gy++) {
            for (int gx = 0; gx < 6; gx++) {
                float2 c = (float2(float(gx), float(gy)) + 0.5) / float2(6.0, 9.0);
                float delay = (float(gx) / 6.0) * 0.5 + (float(gy) / 9.0) * 0.3;
                float local = clamp((p - delay) / 0.35, 0.0, 1.0);
                float d = length((uv - c) * float2(6.0, 9.0));
                m = max(m, 1.0 - smoothstep(0.75 * local - 0.12, 0.75 * local + 0.12, d));
            }
        }
        return m;
        """
    )

    /** 10 直线擦除 */
    val WIPE: String = shader(
        """
        return leftMask(x, p, 0.004);
        """
    )

    /** 12 撕纸 */
    val TEAR: String = shader(
        """
        float jitter = (noise2(float2(uv.y * 22.0, 11.0)) - 0.5) * 0.10
                     + (fract(uv.y * 30.0) - 0.5) * 0.012;
        return leftMask(x, p * 1.10 + jitter, 0.006);
        """
    )

    /** 13 胶片 */
    val FILM: String = shader(
        """
        float frames = 8.0;
        float i = floor(uv.y * frames);
        float local = clamp(p * 1.30 - i * 0.05, 0.0, 1.0);
        float f = fract(uv.y * frames);
        float m = 1.0 - smoothstep(local - 0.03, local + 0.03, f);
        if (uv.x < 0.03 || uv.x > 0.97) {
            if (fract(uv.y * 16.0) < 0.45) m = 0.0;
        }
        return m;
        """
    )

    /** 14 沙漏 */
    val HOURGLASS: String = shader(
        """
        float halfw = 0.5 - 0.45 * p + 0.05;
        float t = abs(uv.y - 0.5) * 2.0;
        float width = halfw * (0.15 + 0.85 * t);
        return 1.0 - smoothstep(width - 0.01, width + 0.01, abs(uv.x - 0.5));
        """
    )

    /** 15 雪花 */
    val SNOW: String = shader(
        """
        float m = 0.0;
        for (int gy = 0; gy < 6; gy++) {
            for (int gx = 0; gx < 6; gx++) {
                float2 cell = float2(float(gx), float(gy));
                float2 c = (cell + float2(hash21(cell), hash21(cell + 5.5))) / 6.0;
                float local = clamp(p * 1.4 - hash21(cell + 2.2) * 0.35, 0.0, 1.0);
                float r = 0.035 * local;
                m = max(m, 1.0 - smoothstep(r * 0.55, r, length(uv - c)));
            }
        }
        return m;
        """
    )

    /** 16 竖百叶 */
    val VBLINDS: String = shader(
        """
        float bars = 9.0;
        float i = floor(uv.x * bars);
        float local = clamp(p * 1.25 - i * 0.06, 0.0, 1.0);
        float f = fract(uv.x * bars);
        return 1.0 - smoothstep(local - 0.03, local + 0.03, f);
        """
    )

    /** 17 波纹 */
    val RIPPLE: String = shader(
        """
        float edge = p * 1.10 + sin(uv.y * 20.0 + p * 8.0) * 0.05;
        return leftMask(x, edge, 0.02);
        """
    )

    /** 19 光晕 */
    val GLOW: String = shader(
        """
        float aspect = uSize.x / uSize.y;
        float d = length((uv - 0.5) * float2(1.0, aspect));
        float r = (0.15 + p * 1.10) * 0.90;
        return 1.0 - smoothstep(r - 0.08, r + 0.08, d);
        """
    )

    /** 20 圆擦 */
    val CIRCLE: String = shader(
        """
        float aspect = uSize.x / uSize.y;
        float c = mix(0.75, 0.25, uForward);
        float d = length((uv - float2(c, 0.5)) * float2(1.0, aspect));
        float r = p * 1.30;
        return 1.0 - smoothstep(r - 0.05, r + 0.05, d);
        """
    )

    /** 21 卷轴 */
    val SCROLL: String = shader(
        """
        return leftMask(x, p * 1.08, 0.02);
        """
    )

    /** 22 碎玻璃 */
    val SHATTER: String = shader(
        """
        float m = 0.0;
        for (int gy = 0; gy < 4; gy++) {
            for (int gx = 0; gx < 4; gx++) {
                float2 cell = float2(float(gx), float(gy));
                float2 c = (cell + float2(hash21(cell + 1.1), hash21(cell + 3.3))) / 4.0;
                float local = clamp((p - hash21(cell + 9.1) * 0.5) / 0.5, 0.0, 1.0);
                float r = (0.10 + hash21(cell + 4.4) * 0.10) * local;
                m = max(m, 1.0 - smoothstep(r - 0.03, r + 0.03, length(uv - c)));
            }
        }
        return m;
        """
    )

    /** 23 扫描线 */
    val SCANLINE: String = shader(
        """
        float base = p * 1.10;
        float m = 1.0 - smoothstep(base - 0.01, base + 0.01, uv.y);
        float band = smoothstep(base - 0.35, base, uv.y) * (1.0 - step(base, uv.y));
        float line = step(fract(uv.y * 30.0), 0.30) * band;
        return m * (1.0 - line * 0.35);
        """
    )

    /** 1 淡入淡出：整页按进度交叉淡化 */
    val FADE: String = """
        uniform float2 uSize;
        uniform float uProgress;
        uniform float uForward;
        uniform float uOriginY;
        uniform float3 uPaperColor;
        uniform float4 uTint;
        uniform shader uOutgoing;
        uniform shader uIncoming;

        half4 main(float2 fragCoord) {
            float2 uv = fragCoord / uSize;
            float2 suv = clamp(uv, float2(0.001), float2(0.999)) * uSize;
            half4 oldPage = uOutgoing.eval(suv);
            half4 newPage = uIncoming.eval(suv);
            float p = clamp(uProgress, 0.0, 1.0);
            half4 outp = mix(oldPage, newPage, half(p));
            float env = sin(p * 3.14159265);
            outp.rgb = mix(outp.rgb, uTint.rgb, half(env * 0.18 * uTint.a));
            return outp;
        }
    """.trimIndent()

    /** 11 缩放推进：新页从 82% 放大到 100% */
    val ZOOM: String = """
        uniform float2 uSize;
        uniform float uProgress;
        uniform float uForward;
        uniform float uOriginY;
        uniform float3 uPaperColor;
        uniform float4 uTint;
        uniform shader uOutgoing;
        uniform shader uIncoming;

        half4 main(float2 fragCoord) {
            float2 uv = fragCoord / uSize;
            float p = clamp(uProgress, 0.0, 1.0);
            float2 suv0 = clamp(uv, float2(0.001), float2(0.999)) * uSize;
            half4 oldPage = uOutgoing.eval(suv0);
            float scale = mix(0.82, 1.0, p);
            float2 nuv = (uv - 0.5) / scale + 0.5;
            half4 newPage = uIncoming.eval(clamp(nuv, float2(0.001), float2(0.999)) * uSize);
            float alpha = clamp(p * 1.4, 0.0, 1.0);
            half4 outp = mix(oldPage, newPage, half(alpha));
            float env = sin(p * 3.14159265);
            float rim = smoothstep(0.0, 0.06, abs(uv.x - 0.5) * 2.0);
            outp.rgb = mix(outp.rgb, uTint.rgb, half((1.0 - rim) * 0.25 * uTint.a * env));
            return outp;
        }
    """.trimIndent()

    /** 18 翻牌：沿水平轴翻转，一半旧页一半新页 */
    val FLIP: String = """
        uniform float2 uSize;
        uniform float uProgress;
        uniform float uForward;
        uniform float uOriginY;
        uniform float3 uPaperColor;
        uniform float4 uTint;
        uniform shader uOutgoing;
        uniform shader uIncoming;

        half4 main(float2 fragCoord) {
            float2 uv = fragCoord / uSize;
            float p = clamp(uProgress, 0.0, 1.0);
            float sy = max(abs(cos(p * 3.14159265)), 0.02);
            float2 suv = float2(uv.x, (uv.y - 0.5) / sy + 0.5);
            suv = clamp(suv, float2(0.001), float2(0.999)) * uSize;
            half4 front = uOutgoing.eval(suv);
            half4 back = uIncoming.eval(suv);
            half4 outp = p < 0.5 ? front : back;
            float env = sin(p * 3.14159265);
            // 翻到立起来那一刻，整页压暗并叠色，卡片感更明显
            float dim = (1.0 - sy) * 0.55;
            outp.rgb = mix(outp.rgb, uTint.rgb, half(dim * uTint.a));
            outp.rgb *= half(1.0 - (1.0 - sy) * 0.25 * env * 0.0);
            return outp;
        }
    """.trimIndent()
}
