package dev.t1m3.qplayer.kmp.audio;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class FfmpegPcmSourceTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test(timeout = 10_000)
    public void preservesFirstAndLastPcmAndSeeksInUnicodeAiff() throws IOException {
        int rate = 8_000;
        ByteBuffer expected = ByteBuffer.allocate(2 * rate * Short.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer aiff = ByteBuffer.allocate(54 + expected.capacity());
        aiff.putInt(0x464f524d).putInt(aiff.capacity() - 8).putInt(0x41494646); // FORM AIFF
        aiff.putInt(0x434f4d4d).putInt(18).putShort((short) 1).putInt(rate * 2).putShort((short) 16);
        aiff.putShort((short) 0x400b).putLong(0xfa00000000000000L); // 8000 Hz, IEEE extended
        aiff.putInt(0x53534e44).putInt(expected.capacity() + 8).putLong(0); // SSND
        for (int i = 0; i < rate * 2; i++) {
            short sample = (short) (i * 347 - 12_345);
            aiff.putShort(sample);
            expected.putShort(sample);
        }
        // Exercise standard, not modified JNI UTF-8, plus probing without an audio extension.
        Path path = fixture("tone-\u00e9-\ud83c\udfb5.blob", aiff.array());
        try (PcmSource source = new FfmpegPcmSource(path.toString())) {
            assertEquals(rate, source.sampleRate());
            assertEquals(1, source.channels());
            assertEquals(2_000, source.durationMs());

            byte[] actual = new byte[expected.capacity()];
            assertEquals(0, source.read(actual, 0, 0));
            assertEquals(1, source.read(actual, 0, 1));
            readExactly(source, actual, 1, actual.length - 1);
            assertArrayEquals(expected.array(), actual);
            assertEquals(-1, source.read(actual, 0, 500));
            assertEquals(-1, source.read(actual, 0, 500));

            assertEquals(777, source.seek(777));
            readExactly(source, actual, 7, 64);
            for (int i = 0; i < 64; i++) assertEquals(expected.get(777 * 16 + i), actual[7 + i]);
            assertEquals(2_000, source.seek(Long.MAX_VALUE));
            assertEquals(-1, source.read(actual, 0, 500));
            assertEquals(0, source.seek(-1));
            assertEquals(1, source.read(actual, 0, 1));
            assertEquals(expected.get(0), actual[0]);

            source.close();
            assertThrows(IOException.class, () -> source.read(actual, 0, 500));
        }
    }

    @Test(timeout = 10_000)
    public void downmixesSurroundCenterAndKeepsStereoOrder() throws IOException {
        int dataSize = 24;
        ByteBuffer wave = ByteBuffer.allocate(68 + dataSize).order(ByteOrder.LITTLE_ENDIAN);
        fourCC(wave, "RIFF").putInt(wave.capacity() - 8);
        fourCC(wave, "WAVE");
        fourCC(wave, "fmt ").putInt(40).putShort((short) 0xfffe).putShort((short) 6);
        wave.putInt(48_000).putInt(48_000 * 12).putShort((short) 12).putShort((short) 16);
        wave.putShort((short) 22).putShort((short) 16).putInt(0x3f); // 5.1 channel mask
        wave.putInt(1).putShort((short) 0).putShort((short) 0x0010).putLong(0x719b3800aa000080L); // PCM GUID
        fourCC(wave, "data").putInt(dataSize);
        wave.putShort((short) 0).putShort((short) 0).putShort((short) 12_000); // Only center
        wave.putShort((short) 0).putShort((short) 0).putShort((short) 0);
        wave.putShort((short) 12_000).putShort((short) -12_000); // Front left, front right
        wave.putLong(0);
        try (PcmSource source = new FfmpegPcmSource(fixture("surround.wav", wave.array()).toString())) {
            assertEquals(48_000, source.sampleRate());
            assertEquals(2, source.channels());
            byte[] pcm = new byte[8];
            readExactly(source, pcm, 0, pcm.length);
            ByteBuffer samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
            assertTrue(samples.getShort(0) > 0);
            assertEquals(samples.getShort(0), samples.getShort(2));
            assertTrue(samples.getShort(4) > 0);
            assertTrue(Math.abs(samples.getShort(4) + samples.getShort(6)) <= 1);
            assertEquals(-1, source.read(pcm, 0, pcm.length));
        }
    }

    @Test(timeout = 10_000)
    public void drainsAacAndSeeksToTheRequestedToneWithVideoFirst() throws IOException {
        Path path = fixture("video-audio.mp4", videoAudioFixture());
        try (PcmSource source = new FfmpegPcmSource(path.toString())) {
            assertEquals(48_000, source.sampleRate());
            assertEquals(2, source.channels());
            assertEquals(2_400, source.durationMs());
            byte[] block = new byte[8_192];
            int total = 0;
            for (int n; (n = source.read(block, 0, block.length)) != -1; ) {
                assertTrue(n > 0 && n % 4 == 0);
                total += n;
            }
            assertTrue(total >= 48_000 * 4 * 2.38 && total <= 48_000 * 4 * 2.44);
            assertEquals(1_150, source.seek(1_150));
            byte[] pcm = new byte[48_000 * 4 / 5]; // 200 ms of stereo
            readExactly(source, pcm, 0, pcm.length);
            ByteBuffer samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
            int cycles = 0;
            for (int i = 4; i < pcm.length; i += 4) {
                if (samples.getShort(i - 4) <= 0 && samples.getShort(i) > 0) cycles++;
            }
            assertTrue("expected a 880 Hz tone, cycles=" + cycles, cycles >= 174 && cycles <= 178);
            long end = source.seek(Long.MAX_VALUE);
            assertTrue(end >= 2_380 && end <= 2_440);
            assertEquals(-1, source.read(block, 0, block.length));
        }
    }

    @Test(timeout = 10_000)
    public void rejectsVideoOnlyAndRemoteInputs() throws IOException {
        byte[] mp4 = videoAudioFixture();
        ByteBuffer boxes = ByteBuffer.wrap(mp4);
        int moov = findBox(boxes, 0, mp4.length, 0x6d6f6f76); // moov
        int end = moov + boxes.getInt(moov);
        int video = findBox(boxes, moov + 8, end, 0x7472616b); // trak
        int audio = findBox(boxes, video + boxes.getInt(video), end, 0x7472616b);
        boxes.putInt(audio + 4, 0x66726565); // free: leave video and file offsets intact
        String path = fixture("video-only.mp4", mp4).toString();
        assertThrows(IOException.class, () -> new FfmpegPcmSource(path));
        assertThrows(IOException.class, () -> new FfmpegPcmSource("http://127.0.0.1:1/audio.wav"));
    }

    private Path fixture(String name, byte[] bytes) throws IOException {
        return Files.write(folder.getRoot().toPath().resolve(name), bytes);
    }

    private static byte[] videoAudioFixture() throws IOException {
        try (InputStream input = FfmpegPcmSourceTest.class.getResourceAsStream("/audio/video-audio.mp4")) {
            assertNotNull(input);
            return input.readAllBytes();
        }
    }

    private static void readExactly(PcmSource source, byte[] pcm, int off, int size) throws IOException {
        while (size > 0) {
            int n = source.read(pcm, off, size);
            assertTrue("unexpected end of PCM", n > 0 && n <= size);
            off += n;
            size -= n;
        }
    }

    private static ByteBuffer fourCC(ByteBuffer out, String tag) {
        for (int i = 0; i < 4; i++) out.put((byte) tag.charAt(i));
        return out;
    }

    private static int findBox(ByteBuffer data, int start, int end, int type) {
        for (int i = start; i <= end - 8; ) {
            int size = data.getInt(i);
            assertTrue(size >= 8 && size <= end - i);
            if (data.getInt(i + 4) == type) return i;
            i += size;
        }
        throw new AssertionError("missing MP4 box " + Integer.toHexString(type));
    }
}
