package com.github.tvbox.osc.mobile.ui.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.github.tvbox.osc.player.AudioCapture
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioCaptureTest {
    @Test
    fun passesThroughPcmAndNotifiesListener() {
        val processor = AudioCapture.createProcessor()
        val format = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        assertEquals(format, processor.configure(format))
        processor.flush()

        var receivedSize = 0
        var receivedStart = -1L
        var receivedEnd = -1L
        val listener = object : AudioCapture.Listener {
            override fun onPcm(
                data: ByteArray,
                sampleRate: Int,
                channelCount: Int,
                encoding: Int,
                startPositionUs: Long,
                endPositionUs: Long,
            ) {
                receivedSize = data.size
                receivedStart = startPositionUs
                receivedEnd = endPositionUs
            }
        }
        AudioCapture.setListener(listener)
        try {
            assertTrue(AudioCapture.processorCount() > 0)
            val input = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder())
            input.putShort(1000)
            input.putShort(1000)
            input.putShort(-1000)
            input.putShort(-1000)
            input.flip()
            processor.queueInput(input)
            assertTrue(AudioCapture.pcmBatchCount() > 0)
            assertTrue(receivedSize > 0)
            assertEquals(0L, receivedStart)
            val output = processor.getOutput()
            assertEquals(8, output.remaining())
        } finally {
            AudioCapture.clearListener(listener)
        }
    }
}
