package com.custom.icam

import android.opengl.GLES20
import jp.co.cyberagent.android.gpuimage.filter.GPUImageFilter

class IphoneToneFilter(private var styleIndex: Int = 0) :
    GPUImageFilter(NO_FILTER_VERTEX_SHADER, IPHONE15_SMART_HDR5_SHADER) {

    private var styleLocation: Int = 0

    override fun onInit() {
        super.onInit()
        styleLocation = GLES20.glGetUniformLocation(program, "uStyle")
    }

    override fun onInitialized() {
        super.onInitialized()
        setStyle(styleIndex)
    }

    fun setStyle(style: Int) {
        styleIndex = style
        setInteger(styleLocation, styleIndex)
    }

    companion object {
        // 0 = Standard, 1 = Rich Contrast, 2 = Vibrant, 3 = Warm, 4 = Cool
        private const val IPHONE15_SMART_HDR5_SHADER = """
            precision highp float;
            varying highp vec2 textureCoordinate;
            uniform sampler2D inputImageTexture;
            uniform int uStyle;

            // Deteksi area warna kulit agar tetap realistis & tidak berubah artifisial
            float detectSkinMask(vec3 rgb) {
                float maxC = max(rgb.r, max(rgb.g, rgb.b));
                float minC = min(rgb.r, min(rgb.g, rgb.b));
                float diff = maxC - minC;
                float rDominant = smoothstep(0.02, 0.14, rgb.r - rgb.g);
                float gAboveB = smoothstep(0.0, 0.10, rgb.g - rgb.b);
                float notTooSat = 1.0 - smoothstep(0.35, 0.65, diff);
                float notDark = smoothstep(0.12, 0.30, rgb.r);
                return clamp(rDominant * gAboveB * notTooSat * notDark, 0.0, 1.0);
            }

            void main() {
                vec4 tex = texture2D(inputImageTexture, textureCoordinate);
                vec3 c = tex.rgb;
                float skinMask = detectSkinMask(c);

                // 1. Smart HDR 5 Tone Mapping: jaga detail highlight & shadow tanpa oversaturasi
                float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
                float shadowLift = smoothstep(0.45, 0.04, luma) * 0.12;
                float highlightCompress = smoothstep(0.62, 1.0, luma) * 0.10;
                c = c + shadowLift * (1.0 - c) - highlightCompress * c;
                c = clamp(c, 0.0, 1.0);

                // 2. White Balance iPhone 15: netral saat terang, sedikit hangat saat indoor/low-light
                float lowLightFactor = smoothstep(0.55, 0.15, luma);
                float baseWarmth = mix(0.012, 0.042, lowLightFactor);
                c.r = clamp(c.r + baseWarmth * (1.0 - c.r) * 0.65, 0.0, 1.0);
                c.g = clamp(c.g + baseWarmth * (1.0 - c.g) * 0.25, 0.0, 1.0);
                c.b = clamp(c.b - baseWarmth * c.b * 0.55, 0.0, 1.0);

                // 3. Kontras natural seimbang (gradasi halus pada wajah/kulit)
                vec3 sCurve = c * c * (3.0 - 2.0 * c);
                float contrastWeight = mix(0.24, 0.12, skinMask);
                float styleSat = 1.06;
                float styleWarm = 0.0;

                // 4. Photographic Styles (tanpa merusak warna kulit)
                if (uStyle == 1) { // Rich Contrast
                    contrastWeight = mix(0.42, 0.20, skinMask);
                    c -= smoothstep(0.25, 0.0, luma) * 0.045 * c;
                } else if (uStyle == 2) { // Vibrant
                    styleSat = mix(1.22, 1.05, skinMask);
                } else if (uStyle == 3) { // Warm
                    styleWarm = mix(0.055, 0.018, skinMask);
                } else if (uStyle == 4) { // Cool
                    styleWarm = mix(-0.050, -0.012, skinMask);
                }

                c = mix(c, sCurve, contrastWeight);
                c.r = clamp(c.r + styleWarm * (1.0 - c.r), 0.0, 1.0);
                c.b = clamp(c.b - styleWarm * (1.0 - c.b), 0.0, 1.0);

                // 5. Vibrance terkendali (warna akurat & tidak mencolok berlebihan)
                float newLuma = dot(c, vec3(0.299, 0.587, 0.114));
                float maxCh = max(c.r, max(c.g, c.b));
                float minCh = min(c.r, min(c.g, c.b));
                float nonSkinVibrance = 1.0 + 0.08 * (1.0 - (maxCh - minCh));
                float finalSat = mix(styleSat * nonSkinVibrance, 1.02, skinMask);
                c = mix(vec3(newLuma), c, finalSat);

                gl_FragColor = vec4(clamp(c, 0.0, 1.0), tex.a);
            }
        """
    }
}
