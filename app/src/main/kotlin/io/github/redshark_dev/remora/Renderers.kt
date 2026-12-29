package io.github.redshark_dev.remora

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

/** Creating a decoder blocks the player for about 50 ms: the one for the picture is created while the first bytes are on their way, the one for the sound after the first picture. */
@OptIn(UnstableApi::class)
class Renderers(context: Context) : DefaultRenderersFactory(context) {
    private var pictureDue = false

    override fun buildVideoRenderers(
        context: Context,
        mode: Int,
        selector: MediaCodecSelector,
        fallback: Boolean,
        handler: Handler,
        listener: VideoRendererEventListener,
        joiningMs: Long,
        out: ArrayList<Renderer>,
    ) {
        val builder = MediaCodecVideoRenderer.Builder(context)
            .setCodecAdapterFactory(codecAdapterFactory)
            .setMediaCodecSelector(selector)
            .setAllowedJoiningTimeMs(joiningMs)
            .setEnableDecoderFallback(fallback)
            .setEventHandler(handler)
            .setEventListener(listener)
            .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
        out += object : MediaCodecVideoRenderer(builder) {
            /** The first picture shows without waiting for the clock, which may wait for the sound. */
            private var starting = false
            private var fresh = false

            override fun onEnabled(joining: Boolean, mayRenderStartOfStream: Boolean) {
                super.onEnabled(joining, mayRenderStartOfStream)
                starting = mayRenderStartOfStream
                fresh = true
            }

            override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
                val format = streamFormats.first()
                // Only these need nothing from the stream itself to set up the decoder.
                if (fresh && codec == null && (format.sampleMimeType == MimeTypes.VIDEO_VP9 || format.sampleMimeType == MimeTypes.VIDEO_AV1)) {
                    onInputFormatChanged(FormatHolder().also { it.format = format })
                }
                fresh = false
                super.render(positionUs, elapsedRealtimeUs)
            }

            override fun onCodecInitialized(name: String, configuration: MediaCodecAdapter.Configuration, atMs: Long, tookMs: Long) {
                super.onCodecInitialized(name, configuration, atMs, tookMs)
                pictureDue = starting
            }

            override fun onProcessedOutputBuffer(presentationTimeUs: Long) {
                super.onProcessedOutputBuffer(presentationTimeUs)
                starting = false
                pictureDue = false
            }

            override fun onCodecReleased(name: String) {
                super.onCodecReleased(name)
                pictureDue = false
            }

            override fun onDisabled() {
                super.onDisabled()
                pictureDue = false
            }
        }
    }

    override fun buildAudioRenderers(
        context: Context,
        mode: Int,
        selector: MediaCodecSelector,
        fallback: Boolean,
        sink: AudioSink,
        handler: Handler,
        listener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        out += object : MediaCodecAudioRenderer(context, codecAdapterFactory, selector, fallback, handler, listener, sink) {
            override fun shouldInitCodec(info: MediaCodecInfo) = !pictureDue
        }
    }
}
