package com.ai2sheet.app.ui.page

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ai2sheet.app.audio.CaptureProfile
import com.ai2sheet.app.score.ScoreEditor
import com.ai2sheet.app.score.ScoreModel
import com.ai2sheet.app.score.TabFretboard
import java.io.File

/**
 * 分轨模式：4 个模式一律显示、一律可跑、不按机型/下载状态隐藏、不弹下载框（权重全内置）。
 * 四个分轨模式已全部接线（直接扒谱 / 2 轨 / 4 轨 / 6 轨），不留点不动的假按钮、不给「待接线」提示。
 */
enum class StemMode(val label: String, val wired: Boolean, val note: String) {
    DIRECT("直接扒谱", true, "单轨直接出谱"),
    TWO_STEMS("人声伴奏 2 轨", true, "1 件可转谱轨出 MIDI + 人声轨结构分析"),
    FOUR_STEMS("四轨分离", true, "可转谱轨出 MIDI + 鼓轨节奏型 + 人声轨结构分析"),
    SIX_STEMS("六轨分离", true, "六源实验性：可转谱轨出 MIDI + 鼓轨节奏型 + 人声轨结构分析；吉他勉强可用、钢琴串音伪影多"),
}

sealed interface TranscribeState {
    data object Idle : TranscribeState
    data class Working(val stage: String) : TranscribeState
    data class Ready(
        val score: ScoreModel,
        val noteCount: Int,
        val durationSec: Float,
        val musicXml: File,
        val sourceDesc: String,
        val fileName: String,
    ) : TranscribeState

    data class Failed(val message: String) : TranscribeState
}

/**
 * 跨页共享的移调编辑会话（谱面页 / 编辑页共用同一份）。
 *
 * - origin = 识别出的原始谱（弹窗「原调」标记与「估计，可手改」都取自它）；
 * - current = 当前谱面（可能已移调）。一次 apply 产出的新 ScoreModel 同时携带
 *   平移后的音符 midi 与目标 <fifths>，MusicXML / MIDI / VexFlow / 播放全部从
 *   同一份 current 派生，因此不存在「只改显示层」的中间态。
 * - 会话在应用级单例里，切页（AnimatedContent dispose）不会丢移调结果。
 */
class ScoreSession(initial: ScoreModel) {
    val editor = ScoreEditor(initial)
    var current: ScoreModel by mutableStateOf(initial)
        private set
    val origin: ScoreModel get() = editor.origin
    val canUndo get() = editor.canUndo
    val canRedo get() = editor.canRedo

    fun apply(fifths: Int, tonicPc: Int, minor: Boolean): ScoreModel {
        val next = editor.applyFromOrigin(fifths, tonicPc, minor)
        current = next
        return next
    }

    fun reset(): ScoreModel {
        val next = editor.reset()
        current = next
        return next
    }

    fun undo(): ScoreModel? {
        val next = editor.undo() ?: return null
        current = next
        return next
    }

    fun redo(): ScoreModel? {
        val next = editor.redo() ?: return null
        current = next
        return next
    }

    /**
     * 第8步：guitar 轨 TAB 弦品从 current 音高实时重算（不缓存旧弦品）。
     * 因 current 在 apply/reset/undo/redo 时整体替换，TAB 与谱面、MIDI 三处天然同步；
     * 移调后自动按新调重算，重置回初始弦品，撤销/重做也跟着 current 走。
     */
    fun currentTabFretting(): List<TabFretboard.Fretting> =
        TabFretboard.finger(current.notes.map { it.midi })
}

/**
 * 跨页共享的转谱会话（扒谱页产生结果，谱面页与编辑页消费）。
 * 只是一个 application 级的内存态，不落库、不联网。
 */
object TranscribeSession {
    var state: TranscribeState by mutableStateOf(TranscribeState.Idle)
    var capture: CaptureProfile? by mutableStateOf(null)
    /** 系统内录的真实授权/抓流状态，回显在扒谱页副标题（非写死文案）。 */
    var captureNote: String by mutableStateOf("")
    /** 当前分轨模式：4 个模式一律可选，未接线的给出真实标注（不假报可用）。 */
    var stemMode: StemMode by mutableStateOf(StemMode.DIRECT)

    /** 跨页共享移调会话：出谱后创建，重新扒谱时按原始谱引用重建。 */
    var scoreSession: ScoreSession? by mutableStateOf(null)
        private set

    /** 幂等取会话：同一份原始谱引用复用，切页不丢；重新出谱（新 score 对象）才重建。 */
    fun ensureSession(score: ScoreModel): ScoreSession {
        val cur = scoreSession
        if (cur != null && cur.origin === score) return cur
        val created = ScoreSession(score)
        scoreSession = created
        return created
    }

    fun reset() {
        state = TranscribeState.Idle
        scoreSession = null
    }
}
