package com.ai2sheet.app.audio

/**
 * htdemucs_6s 六源分轨链（StemSplitio parity-verified fp16 权重）的纯 JVM 可判定部分。
 * 复用 HTDemucsConfig 的 44100 / 7.8s 窗 / 伪立体声 / 重叠相加 / guard / 鼓轨节奏型，
 * 只定义六源特有的 mix→stems 规格、6 轨顺序、实验性口径与 6 轨后处理分流。
 *
 * 实证规格（README/S tensors）：输入 mix[1,2,343980]、输出 stems[1,6,2,343980]，44100Hz 7.8s 窗。
 *
 * 官方口径（规则源 3.3，如实标、不美化）：
 * - 6 源是实验性模型：吉他源勉强可用、钢琴源 bleeding 与伪影多；
 * - 禁宣称「6 源更干净 / 分离质量随轨数提升 / 轨间音量原样」；
 * - 禁 --shifts、禁 -j、two-stems 不省内存、输出 rescale 会改轨间音量——与第 6 步同一套口径；
 * - 峰值内存与耗时给进度 + 发热提示，不装秒出。
 */
object SixStemConfig {
    const val SAMPLE_RATE = 44100
    const val SEGMENT_SAMPLES = 343_980      // 7.8s @44100
    const val INPUT_CHANNELS = 2             // mix[1,2,343980]
    const val TRACK_COUNT = 6                // stems[1,6,2,343980]
    const val OVERLAP_HOP = 245_700

    /** 6 轨固定顺序（与 htdemucs_6s 输出张量一致）。 */
    const val STEM_DRUMS = "drums"
    const val STEM_BASS = "bass"
    const val STEM_OTHER = "other"
    const val STEM_VOCALS = "vocals"
    const val STEM_GUITAR = "guitar"
    const val STEM_PIANO = "piano"
    val STEMS = listOf(STEM_DRUMS, STEM_BASS, STEM_OTHER, STEM_VOCALS, STEM_GUITAR, STEM_PIANO)

    /** 输入/输出张量名（实证：mix / stems）。 */
    const val INPUT_NAME = "mix"
    const val OUTPUT_NAME = "stems"

    /** 实验性口径如实标。 */
    const val EXPERIMENTAL_NOTE = "六源分离为实验性模型：吉他源勉强可用，钢琴源存在串音(bleeding)与伪影，结果仅供参考"
    const val QUALITY_CLAIM_BANNED = "不得宣称 6 源更干净 / 分离质量随轨数提升 / 轨间音量原样"
    const val RESCALE_NOTE = HTDemucsConfig.RESCALE_NOTE
    const val PEAK_MEM_NOTE = "6 源峰值内存更高，长歌可能发热；60 秒片段约 20.9 秒量级，请耐心等待（实验性模型）"
    const val SHIFTS_DISABLED = true
    const val PARALLEL_J_DISABLED = true
    const val TWO_STEMS_SAVES_MEMORY = false

    /** 复用同源实现，不重写、不写死 22050。 */
    fun toPseudoStereo(mono: FloatArray): FloatArray = SpleeterConfig.toPseudoStereo(mono)
    fun toMono(stereo: FloatArray): FloatArray = SpleeterConfig.toMono(stereo)
    fun guard(stereo: FloatArray, sampleRate: Int = SAMPLE_RATE): String? = HTDemucsConfig.guard(stereo, sampleRate)
    fun overlapAdd(segments: List<FloatArray>, totalFrames: Int, hop: Int = OVERLAP_HOP): FloatArray =
        HTDemucsConfig.overlapAdd(segments, totalFrames, hop)
    fun segmentCount(totalSamplesPerChannel: Int): Int = HTDemucsConfig.segmentCount(totalSamplesPerChannel)
    fun drumPattern(mono: FloatArray, sampleRate: Int = SAMPLE_RATE): String = HTDemucsConfig.drumPattern(mono, sampleRate)

    /**
     * 后处理分流（3.5）：bass / other / guitar / piano 可转谱轨逐轨喂 Basic Pitch；
     * drums 走 onset + 频段分类 → 节奏型映射；vocals 不转器乐 MIDI，只做段落/进入点分析。
     * 界面口径「可转谱轨出 MIDI + 鼓轨节奏型 + 人声轨结构分析」，禁止承诺 6 轨→6 份 MIDI。
     */
    const val POSTPROC_LABEL = "可转谱轨出 MIDI + 鼓轨节奏型 + 人声轨结构分析"
    fun transcribableStems(): List<String> = listOf(STEM_BASS, STEM_OTHER, STEM_GUITAR, STEM_PIANO)
    fun rhythmStems(): List<String> = listOf(STEM_DRUMS)
    fun analysisOnlyStems(): List<String> = listOf(STEM_VOCALS)
}
