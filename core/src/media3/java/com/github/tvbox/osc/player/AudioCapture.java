package com.github.tvbox.osc.player;

import android.util.Log;

import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.AudioProcessor.AudioFormat;
import androidx.media3.common.audio.AudioProcessor.StreamMetadata;
import androidx.media3.common.audio.BaseAudioProcessor;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Transparent Media3 audio processor used by the optional speech subtitle feature.
 * It never changes playback audio; it only forwards a copy of decoded PCM for ASR.
 */
public final class AudioCapture {
    private static final String TAG = "AudioCapture";
    private static volatile Listener listener;
    private static final AtomicLong PROCESSORS = new AtomicLong();
    private static final AtomicLong PCM_BATCHES = new AtomicLong();

    private AudioCapture() {}

    public interface Listener {
        void onPcm(
                byte[] data,
                int sampleRate,
                int channelCount,
                int encoding,
                long startPositionUs,
                long endPositionUs);

        default void onDiscontinuity(long positionUs) {}
    }

    public static void setListener(Listener value) {
        listener = value;
        PCM_BATCHES.set(0L);
    }

    public static void clearListener(Listener value) {
        if (listener == value) listener = null;
    }

    public static long processorCount() {
        return PROCESSORS.get();
    }

    public static long pcmBatchCount() {
        return PCM_BATCHES.get();
    }

    /** One processor must be created per player/audio sink; listener is shared. */
    public static AudioProcessor createProcessor() {
        PROCESSORS.incrementAndGet();
        return new CaptureProcessor();
    }

    private static final class CaptureProcessor extends BaseAudioProcessor {
        private long streamPositionUs;
        private long capturedFrames;

        @Override
        protected AudioFormat onConfigure(AudioFormat inputAudioFormat) {
            capturedFrames = 0;
            return inputAudioFormat;
        }

        @Override
        protected void onFlush(StreamMetadata streamMetadata) {
            streamPositionUs = streamMetadata.positionOffsetUs;
            capturedFrames = 0;
            Listener current = listener;
            if (current != null) {
                try {
                    current.onDiscontinuity(streamPositionUs);
                } catch (Throwable error) {
                    Log.w(TAG, "speech listener discontinuity failed", error);
                }
            }
        }

        @Override
        protected void onReset() {
            streamPositionUs = 0;
            capturedFrames = 0;
        }

        @Override
        public void queueInput(ByteBuffer inputBuffer) {
            int size = inputBuffer.remaining();
            if (size <= 0) {
                inputBuffer.position(inputBuffer.limit());
                return;
            }
            AudioFormat format = inputAudioFormat;
            int bytesPerFrame = format == null ? -1 : format.bytesPerFrame;
            int frames = bytesPerFrame > 0 ? size / bytesPerFrame : 0;
            long startUs = positionFor(capturedFrames, format);
            long endUs = positionFor(capturedFrames + frames, format);
            capturedFrames += frames;

            Listener current = listener;
            if (current != null && frames > 0) {
                PCM_BATCHES.incrementAndGet();
                byte[] copy = new byte[size];
                inputBuffer.duplicate().get(copy);
                try {
                    current.onPcm(
                            copy,
                            format.sampleRate,
                            format.channelCount,
                            format.encoding,
                            startUs,
                            endUs);
                } catch (Throwable error) {
                    Log.w(TAG, "speech listener pcm failed", error);
                }
            }

            // Pass the original PCM through unchanged. We still keep a copy in the
            // BaseAudioProcessor output buffer because the sink owns the input buffer.
            ByteBuffer output = replaceOutputBuffer(size);
            output.put(inputBuffer);
            output.flip();
        }

        private long positionFor(long frames, AudioFormat format) {
            if (format == null || format.sampleRate <= 0) return streamPositionUs;
            return streamPositionUs + frames * 1_000_000L / format.sampleRate;
        }
    }
}
