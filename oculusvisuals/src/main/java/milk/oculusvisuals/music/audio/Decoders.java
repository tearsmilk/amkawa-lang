package milk.oculusvisuals.music.audio;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.BitstreamException;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.stb.STBVorbisInfo;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

/** Декодеры в 16-битный PCM: MP3 (JLayer), WAV (javax.sound), OGG Vorbis (stb_vorbis из LWJGL Minecraft). */
final class Decoders {
    private Decoders() {}

    interface PcmDecoder extends Closeable {
        int sampleRate();
        int channels();
        /** Заполняет буфер чередующимися сэмплами; -1 — конец. */
        int read(short[] buf) throws IOException;
        /** Перемотка без переоткрытия (только если умеет). */
        default boolean seek(double seconds) { return false; }
        /** Битрейт (бит/с), если известен, — для оценки длительности и перемотки потока. */
        default int bitrate() { return 0; }
    }

    enum Format { MP3, WAV, OGG, AAC, UNKNOWN }

    static Format sniff(BufferedInputStream in) throws IOException {
        in.mark(16);
        byte[] h = in.readNBytes(12);
        in.reset();
        if (h.length < 4) return Format.UNKNOWN;
        if (h[0] == 'O' && h[1] == 'g' && h[2] == 'g' && h[3] == 'S') return Format.OGG;
        if (h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F') return Format.WAV;
        if (h[0] == 'I' && h[1] == 'D' && h[2] == '3') return Format.MP3;
        if (h.length >= 8 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') return Format.AAC;
        if ((h[0] & 0xFF) == 0xFF && (h[1] & 0xF6) == 0xF0) return Format.AAC;   // ADTS
        if ((h[0] & 0xFF) == 0xFF && (h[1] & 0xE0) == 0xE0) return Format.MP3;
        return Format.UNKNOWN;
    }

    // ------------------------------------------------------------------ MP3
    static final class Mp3 implements PcmDecoder {
        private final Bitstream bs;
        private final Decoder dec = new Decoder();
        private final InputStream src;
        private short[] pending;
        private int pendingLen, rate, channels, bitrate;

        Mp3(InputStream in) throws IOException {
            src = in;
            bs = new Bitstream(in);
            if (!decodeNext()) throw new IOException("пустой MP3");
        }

        private boolean decodeNext() throws IOException {
            try {
                for (int skipped = 0; skipped < 64; skipped++) {
                    Header h = bs.readFrame();
                    if (h == null) return false;
                    try {
                        SampleBuffer out = (SampleBuffer) dec.decodeFrame(h, bs);
                        if (bitrate == 0) bitrate = h.bitrate();
                        rate = dec.getOutputFrequency();
                        channels = dec.getOutputChannels();
                        pending = out.getBuffer();
                        pendingLen = out.getBufferLength();
                        return true;
                    } catch (Exception broken) {
                        // битый кадр после перемотки или обрыва — пропускаем
                    } finally {
                        bs.closeFrame();
                    }
                }
                return false;
            } catch (BitstreamException e) {
                throw new IOException(e);
            }
        }

        @Override public int sampleRate() { return rate; }
        @Override public int channels() { return channels; }
        @Override public int bitrate() { return bitrate; }

        @Override
        public int read(short[] buf) throws IOException {
            if (pending == null && !decodeNext()) return -1;
            int n = Math.min(buf.length, pendingLen);
            System.arraycopy(pending, 0, buf, 0, n);
            pending = null;
            return n;
        }

        @Override
        public void close() throws IOException {
            try { bs.close(); } catch (BitstreamException ignored) {}
            src.close();
        }
    }

    // ------------------------------------------------------------------ WAV
    static final class Wav implements PcmDecoder {
        private final AudioInputStream in;
        private final AudioFormat fmt;
        private byte[] bytes = new byte[0];

        Wav(InputStream raw) throws IOException {
            try {
                AudioInputStream src = AudioSystem.getAudioInputStream(raw);
                AudioFormat f = src.getFormat();
                AudioFormat target = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, f.getSampleRate(), 16, f.getChannels(), f.getChannels() * 2, f.getSampleRate(), false);
                in = AudioSystem.getAudioInputStream(target, src);
                fmt = target;
            } catch (Exception e) {
                throw new IOException("WAV: " + e.getMessage(), e);
            }
        }

        @Override public int sampleRate() { return Math.round(fmt.getSampleRate()); }
        @Override public int channels() { return fmt.getChannels(); }

        @Override
        public int read(short[] buf) throws IOException {
            if (bytes.length < buf.length * 2) bytes = new byte[buf.length * 2];
            int n = in.readNBytes(bytes, 0, buf.length * 2);
            if (n <= 0) return -1;
            int samples = n / 2;
            for (int i = 0; i < samples; i++) buf[i] = (short) ((bytes[i * 2] & 0xFF) | (bytes[i * 2 + 1] << 8));
            return samples;
        }

        @Override public void close() throws IOException { in.close(); }
    }

    // ------------------------------------------------------------------ OGG
    /** stb_vorbis работает с памятью: файл держится в нативном буфере (не больше 48 МБ), освобождается в close. */
    static final class Ogg implements PcmDecoder {
        private static final int MAX = 48 << 20;
        private ByteBuffer data;
        private long handle;
        private final int rate, channels;

        Ogg(InputStream in) throws IOException {
            byte[] all = in.readNBytes(MAX + 1);
            in.close();
            if (all.length > MAX) throw new IOException("OGG больше 48 МБ");
            data = MemoryUtil.memAlloc(all.length);
            data.put(all).flip();
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer err = stack.mallocInt(1);
                handle = STBVorbis.stb_vorbis_open_memory(data, err, null);
                if (handle == 0) { MemoryUtil.memFree(data); data = null; throw new IOException("OGG: ошибка " + err.get(0)); }
                STBVorbisInfo info = STBVorbisInfo.malloc(stack);
                STBVorbis.stb_vorbis_get_info(handle, info);
                rate = info.sample_rate();
                channels = info.channels();
            }
        }

        double lengthSeconds() { return handle == 0 ? 0 : STBVorbis.stb_vorbis_stream_length_in_seconds(handle); }

        @Override public int sampleRate() { return rate; }
        @Override public int channels() { return channels; }

        @Override
        public int read(short[] buf) {
            if (handle == 0) return -1;
            ShortBuffer sb = MemoryUtil.memAllocShort(buf.length);
            try {
                int frames = STBVorbis.stb_vorbis_get_samples_short_interleaved(handle, channels, sb);
                if (frames <= 0) return -1;
                int n = frames * channels;
                sb.get(buf, 0, n);
                return n;
            } finally {
                MemoryUtil.memFree(sb);
            }
        }

        @Override
        public boolean seek(double seconds) {
            return handle != 0 && STBVorbis.stb_vorbis_seek(handle, Math.max(0, (int) (seconds * rate)));
        }

        @Override
        public void close() {
            if (handle != 0) STBVorbis.stb_vorbis_close(handle);
            handle = 0;
            if (data != null) MemoryUtil.memFree(data);
            data = null;
        }
    }
}
