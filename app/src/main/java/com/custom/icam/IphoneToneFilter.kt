package com.custom.icam

import android.opengl.GLES20
import jp.co.cyberagent.android.gpuimage.filter.GPUImageFilter

class IphoneToneFilter(private var styleIndex: Int = 0) :
    GPUImageFilter(NO_FILTER_VERTEX_SHADER, POCO_M7_PRO_TO_IPHONE_SHADER) {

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
        // 0 = Standard (iPhone Natural), 1 = Rich Contrast, 2 = Vibrant, 3 = Warm, 4 = Cool
        private const val POCO_M7_PRO_TO_IPHONE_SHADER = """
            precision highp float;
            varying highp vec2 textureCoordinate;
            uniform sampler2D inputImageTexture;
            uniform int uStyle;

            vec3 toLinear(vec3 srgb) {
                return pow(max(srgb, vec3(0.0)), vec3(2.2));
            }

            vec3 toSRGB(vec3 lin) {
                return pow(max(lin, vec3(0.0)), vec3(1.0 / 2.2));
            }

            // Proteksi warna kulit agar tetap creamy & sehat khas iPhone
            float detectSkinMask(vec3 rgb) {
                float maxC = max(rgb.r, max(rgb.g, rgb.b));
                float minC = min(rgb.r, min(rgb.g, rgb.b));
                float diff = maxC - minC;
                float rDominant = smoothstep(0.02, 0.14, rgb.r - rgb.g);
                float gAboveB = smoothstep(0.0, 0.10, rgb.g - rgb.b);
                float notTooSat = 1.0 - smoothstep(0.35, 0.65, diff);
                float notDark = smoothstep(0.10, 0.28, rgb.r);
                return clamp(rDominant * gAboveB * notTooSat * notDark, 0.0, 1.0);
            }

            void main() {
                vec4 tex = texture2D(inputImageTexture, textureCoordinate);
                vec3 srgb = tex.rgb;
                float skinMask = detectSkinMask(srgb);

                // Masuk ke Linear Space
                vec3 c = toLinear(srgb);

                // 1. Koreksi Sensor Sony IMX882 (POCO M7 Pro 5G):
                // POCO cenderung punya sedikit magenta cast & cool tint di midtone.
                // Kita netralkan magenta (+1.5% hijau) dan beri kehangatan khas Apple.
                float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
                float lowLight = smoothstep(0.45, 0.04, luma);

                float baseWarm = mix(0.048, 0.095, lowLight);
                float styleWarm = 0.0;
                if (uStyle == 3) { // Warm
                    styleWarm = mix(0.11, 0.04, skinMask);
                } else if (uStyle == 4) { // Cool
                    styleWarm = mix(-0.10, -0.03, skinMask);
                }

                float totalWarm = baseWarm + styleWarm;
                c.r *= (1.0 + totalWarm);
                c.g *= (1.0 + 0.015 + totalWarm * 0.22); // Buang tint ungu/magenta khas sensor Sony POCO
                c.b *= (1.0 - totalWarm * 0.88);

                // 2. Smart HDR Tone Mapping (Angkat shadow gelap f/1.5 POCO tanpa bikin abu-abu)
                float newLumaLin = dot(c, vec3(0.2126, 0.7152, 0.0722));
                float shadowLift = smoothstep(0.28, 0.008, newLumaLin) * 0.055;
                float highlightRollOff = smoothstep(0.40, 1.0, newLumaLin) * 0.16;
                float targetLuma = newLumaLin + shadowLift * (1.0 - newLumaLin) - highlightRollOff * newLumaLin;
                c *= (targetLuma / max(newLumaLin, 0.0001));

                // Kembali ke sRGB untuk Color Grading presisi
                c = toSRGB(clamp(c, 0.0, 1.0));

                // 3. Kurva Kontras & Photographic Styles
                vec3 sCurve = c * c * (3.0 - 2.0 * c);
                // POCO butuh sedikit dorongan kontras di midtone agar berdimensi seperti iPhone
                float contrastWeight = mix(0.24, 0.11, skinMask);
                float styleSat = 1.0;

                if (uStyle == 1) { // Rich Contrast
                    contrastWeight = mix(0.42, 0.19, skinMask);
                    float lum = dot(c, vec3(0.2126, 0.7152, 0.0722));
                    c -= smoothstep(0.26, 0.0, lum) * 0.055 * c;
                } else if (uStyle == 2) { // Vibrant
                    styleSat = mix(1.15, 1.03, skinMask);
                }

                c = mix(c, sCurve, contrastWeight);

                // 4. Apple Color Science (Pemetaan Warna Langit, Daun, & Merah)
                float lumFinal = dot(c, vec3(0.2126, 0.7152, 0.0722));
                float maxCh = max(c.r, max(c.g, c.b));
                float minCh = min(c.r, min(c.g, c.b));
                float sat = maxCh - minCh;

                // Redam warna yang terlalu pekat (merah/oranye POCO) agar tidak clipping
                float softRollOff = mix(1.0, 0.90, smoothstep(0.48, 0.88, sat));
                float finalSat = mix(styleSat * softRollOff, 1.01, skinMask);
                c = mix(vec3(lumFinal), c, finalSat);

                // Geser hijau daun POCO (cool green) ke olive-warm khas iPhone
                float greenMask = smoothstep(0.04, 0.22, c.g - max(c.r, c.b));
                c.r += greenMask * 0.030;
                c.b -= greenMask * 0.018;

                // Geser biru langit POCO (deep blue) ke clean sky-blue khas iPhone
                float blueMask = smoothstep(0.06, 0.28, c.b - max(c.r, c.g));
                c.g += blueMask * 0.022;
                c.r -= blueMask * 0.010;

                // Haluskan warna kulit ke tone golden-peach khas Apple
                c.r += skinMask * 0.012;
                c.g += skinMask * 0.006;

                gl_FragColor = vec4(clamp(c, 0.0, 1.0), tex.a);
            }
        """
    }
    }
    
