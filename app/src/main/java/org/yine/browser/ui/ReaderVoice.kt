package org.yine.browser.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.*
import org.yine.browser.data.Article
import java.util.Locale

/** Created on the first tap only. Select installed, non-network voices, never request a voice download. */
internal class ReaderVoice(private val context: Context, private val article: Article,
                           private val notify: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var synth: TextToSpeech? = null
    private var generation = 0
    private var ready = false
    private var disposed = false
    var active by mutableStateOf(false)
        private set
    var at by mutableIntStateOf(-1)
        private set
    var speed by mutableFloatStateOf(1f)
        private set

    fun rate(value: Float) {
        speed = value
        if (ready && active) start(at)
    }

    private fun offline(): Boolean {
        val player = synth ?: return false
        val language = Locale.forLanguageTag(article.language).language.ifBlank {
            if (article.paragraphs.first().any { it in '\u4e00'..'\u9fff' }) "zh" else Locale.getDefault().language
        }
        val voice = player.voices.orEmpty().filter {
            !it.isNetworkConnectionRequired && it.locale.language == language &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        }.maxByOrNull { it.quality } ?: return false
        return player.setVoice(voice) == TextToSpeech.SUCCESS
    }

    private fun failure() {
        pause()
        ready = false
        synth?.shutdown()
        synth = null
        notify("未找到可用的离线语音，请先在系统中安装相应语言的语音包")
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit
        override fun onDone(utteranceId: String?) {
            main.post {
                if (!active || disposed || utteranceId != "$generation/$at") return@post
                if (at >= article.paragraphs.lastIndex) { pause(); at = -1 }
                else { at++; speak() }
            }
        }
        @Deprecated("Required by the Android speech interface")
        override fun onError(utteranceId: String?) {
            main.post { if (active && !disposed && utteranceId == "$generation/$at") failure() }
        }
    }

    private fun speak() {
        if (!active || disposed || !ready) return
        val engine = synth ?: return
        engine.setSpeechRate(speed)
        if (engine.speak(article.paragraphs[at],TextToSpeech.QUEUE_FLUSH,null,"$generation/$at") != TextToSpeech.SUCCESS) failure()
    }

    fun start(index: Int) {
        if (disposed) return
        generation++
        at = index.coerceIn(0,article.paragraphs.lastIndex)
        active = true
        if (ready) { speak(); return }
        if (synth != null) return
        runCatching {
            synth = TextToSpeech(context.applicationContext) { status ->
                main.post {
                    if (disposed) return@post
                    if (status != TextToSpeech.SUCCESS || !runCatching { offline() }.getOrDefault(false)) {
                        failure()
                        return@post
                    }
                    synth?.setOnUtteranceProgressListener(listener)
                    ready = true
                    speak()
                }
            }
        }.onFailure { failure() }
    }
    fun pause() { generation++; active = false; synth?.stop() }
    fun dispose() { disposed = true; pause(); synth?.shutdown(); synth=null }
}
