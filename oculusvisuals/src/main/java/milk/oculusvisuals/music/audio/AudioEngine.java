package milk.oculusvisuals.music.audio;

import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.music.model.MusicError;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Свой аудиодвижок музыки — отдельно от звуков игры: декодирование и вывод в одном фоновом потоке через
 * javax.sound (SourceDataLine), собственная громкость с плавными переходами, буферизация, переподключение,
 * перемотка. Игровой поток никогда не ждёт сеть или декодер.
 */
public final class AudioEngine {
    public enum State { IDLE, BUFFERING, PLAYING, PAUSED, ENDED, ERROR }

    private record Request(long gen, String url, double startSec, double durationHint) {}

    private final Object lock = new Object();
    private final Thread thread;
    private Request pending;
    private volatile long generation;
    private volatile State state = State.IDLE;
    private volatile boolean paused;
    private volatile double seekTo = -1;
    private volatile float volume = 0.7f;
    private volatile boolean muted;
    private volatile boolean fades = true;
    private volatile double positionSec, durationSec;
    private volatile MusicError error;
    private final Spectrum spectrum = new Spectrum();
    private volatile Consumer<AudioEngine> onEnded = e -> {};
    private volatile Consumer<MusicError> onError = e -> {};

    private SourceDataLine line;
    private AudioFormat lineFormat;
    private float gain;   // текущая громкость с учётом плавности (только поток движка)

    public AudioEngine() {
        thread = new Thread(this::run, "OculusVisuals-Audio");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY + 1);
        thread.start();
    }

    // --- команды (из любого потока, мгновенно) ---------------------------------------------------------
    public void play(String url, double startSec, double durationHint) {
        synchronized (lock) {
            long gen = ++generation;
            pending = new Request(gen, url, Math.max(0, startSec), durationHint);
            paused = false;
            seekTo = -1;
            error = null;
            state = State.BUFFERING;
            positionSec = startSec;
            durationSec = durationHint;
            lock.notifyAll();
        }
    }

    public void stop() {
        synchronized (lock) {
            generation++;
            pending = null;
            state = State.IDLE;
            positionSec = 0;
            lock.notifyAll();
        }
    }

    public void pause() { if (state == State.PLAYING || state == State.BUFFERING) { paused = true; state = State.PAUSED; } }
    public void resume() { if (state == State.PAUSED) { paused = false; state = State.PLAYING; } }
    public void seek(double sec) { seekTo = Math.max(0, sec); positionSec = seekTo; }
    public void setVolume(float v) { volume = Math.max(0, Math.min(1, v)); }
    public void setMuted(boolean m) { muted = m; }
    public void setFades(boolean f) { fades = f; }
    public void onEnded(Consumer<AudioEngine> c) { onEnded = c; }
    public void onError(Consumer<MusicError> c) { onError = c; }

    public State state() { return state; }
    public double position() { return positionSec; }
    public double duration() { return durationSec; }
    public MusicError error() { return error; }
    public Spectrum spectrum() { return spectrum; }

    // --- поток движка ---------------------------------------------------------------------------------
    private void run() {
        while (true) {
            Request r;
            synchronized (lock) {
                while (pending == null) {
                    closeLine();
                    try { lock.wait(); } catch (InterruptedException e) { return; }
                }
                r = pending;
                pending = null;
            }
            try {
                playRequest(r);
            } catch (Throwable t) {
                if (r.gen == generation) {
                    MusicError e = t instanceof MusicError.Failure f ? f.error
                            : t instanceof ResilientStream.HttpStatusException h ? (h.code == 401 ? MusicError.AUTH_REQUIRED : h.code == 403 || h.code == 451 ? MusicError.RESTRICTED : MusicError.UNAVAILABLE)
                            : t instanceof java.net.UnknownHostException || t instanceof java.net.ConnectException ? MusicError.OFFLINE
                            : MusicError.PLAYBACK;
                    OculusVisuals.LOGGER.warn("Музыка: {}", t.toString());
                    error = e;
                    state = State.ERROR;
                    onError.accept(e);
                }
            }
        }
    }

    private InputStream openSource(String url, long from, ResilientStream[] holder) throws IOException {
        if (url.startsWith("file:")) {
            InputStream in = Files.newInputStream(Path.of(URI.create(url)));
            if (from > 0) in.skipNBytes(from);
            return in;
        }
        ResilientStream rs = new ResilientStream(url, from);
        holder[0] = rs;
        return rs;
    }

    private void playRequest(Request r) throws Exception {
        ResilientStream[] holder = new ResilientStream[1];
        double base = r.startSec;
        long byteStart = 0;
        Decoders.PcmDecoder dec = null;
        long contentLength = -1;
        boolean firstOpen = true;
        short[] buf = new short[4608];
        byte[] out = new byte[buf.length * 2];
        gain = fades ? 0 : target();

        try {
            while (r.gen == generation) {
                // (пере)открытие источника: старт, перемотка
                if (dec == null) {
                    BufferedInputStream in = new BufferedInputStream(openSource(r.url, byteStart, holder), 1 << 16);
                    if (holder[0] != null && holder[0].length() > 0) contentLength = holder[0].length() + (holder[0].supportsRange() ? 0 : 0);
                    Decoders.Format f = Decoders.sniff(in);
                    if (f == Decoders.Format.UNKNOWN && firstOpen) f = guess(r.url, holder[0]);
                    if (!firstOpen && f == Decoders.Format.UNKNOWN) f = Decoders.Format.MP3;   // середина MP3-потока
                    dec = switch (f) {
                        case MP3 -> new Decoders.Mp3(in);
                        case WAV -> new Decoders.Wav(in);
                        case OGG -> new Decoders.Ogg(in);
                        default -> { in.close(); throw MusicError.FORMAT.fail(String.valueOf(f)); }
                    };
                    if (durationSec <= 0) {
                        if (dec instanceof Decoders.Ogg ogg) durationSec = ogg.lengthSeconds();
                        else if (dec.bitrate() > 0 && contentLength > 0) durationSec = contentLength * 8.0 / dec.bitrate();
                    }
                    ensureLine(dec.sampleRate(), dec.channels());
                    // первая перемотка (продолжение после перезапуска)
                    if (firstOpen && base > 0 && !(dec instanceof Decoders.Ogg)) {
                        firstOpen = false;
                        long target = byteOffset(base, contentLength, dec);
                        if (target > 0 && holder[0] != null) { dec.close(); dec = null; byteStart = target; continue; }
                    } else if (firstOpen && base > 0) {
                        dec.seek(base);
                    }
                    firstOpen = false;
                    framesAtBase = line.getLongFramePosition();
                }
                double seek = seekTo;
                if (seek >= 0) {
                    seekTo = -1;
                    line.flush();
                    base = seek;
                    framesAtBase = line.getLongFramePosition();
                    if (!dec.seek(seek)) {
                        long target = byteOffset(seek, contentLength, dec);
                        dec.close();
                        dec = null;
                        if (target < 0) { // без длины перемотка потока невозможна — с начала
                            byteStart = 0;
                            base = 0;
                        } else byteStart = target;
                        continue;
                    }
                    continue;
                }
                if (paused) {
                    if (line.isRunning()) line.stop();
                    Thread.sleep(25);
                    continue;
                }
                if (!line.isRunning()) line.start();
                int n = dec.read(buf);
                if (n < 0) break;
                if (n == 0) continue;
                if (state == State.BUFFERING) state = State.PLAYING;
                applyGain(buf, n, dec.channels(), dec.sampleRate());
                spectrum.push(buf, n, dec.channels());
                for (int i = 0; i < n; i++) { out[i * 2] = (byte) buf[i]; out[i * 2 + 1] = (byte) (buf[i] >> 8); }
                line.write(out, 0, n * 2);
                positionSec = base + (line.getLongFramePosition() - framesAtBase) / (double) dec.sampleRate();
            }
            if (r.gen == generation) {
                line.drain();
                state = State.ENDED;
                onEnded.accept(this);
            } else if (fades && line != null && line.isOpen()) {
                line.flush();   // новый трек: без хвоста старого
            }
        } finally {
            if (dec != null) try { dec.close(); } catch (IOException ignored) {}
        }
    }

    private long framesAtBase;

    private static Decoders.Format guess(String url, ResilientStream rs) {
        String ct = rs == null || rs.contentType == null ? "" : rs.contentType.toLowerCase();
        String u = url.toLowerCase();
        if (ct.contains("mpeg") || ct.contains("mp3") || u.contains(".mp3") || u.contains("/stream")) return Decoders.Format.MP3;
        if (ct.contains("ogg") || u.contains(".ogg")) return Decoders.Format.OGG;
        if (ct.contains("wav") || u.contains(".wav")) return Decoders.Format.WAV;
        if (ct.contains("aac") || ct.contains("mp4")) return Decoders.Format.AAC;
        return Decoders.Format.UNKNOWN;
    }

    private long byteOffset(double sec, long contentLength, Decoders.PcmDecoder dec) {
        if (dec.bitrate() > 0) return (long) (sec * dec.bitrate() / 8.0);
        if (contentLength > 0 && durationSec > 0) return (long) (contentLength * Math.min(0.999, sec / durationSec));
        return -1;
    }

    private float target() {
        float v = muted ? 0 : volume;
        return v * v;   // громкость на слух — квадратичная
    }

    /** Громкость плавно идёт к цели (~0,35 с), без щелчков при паузе, смене трека и регулировке. */
    private void applyGain(short[] buf, int n, int channels, int rate) {
        float t = target();
        float step = fades ? 1f / (rate * 0.35f) : 1f;
        for (int i = 0; i < n; i += channels) {
            if (gain < t) gain = Math.min(t, gain + step);
            else if (gain > t) gain = Math.max(t, gain - step);
            for (int c = 0; c < channels && i + c < n; c++) {
                int s = Math.round(buf[i + c] * gain);
                buf[i + c] = (short) Math.max(-32768, Math.min(32767, s));
            }
        }
    }

    private void ensureLine(int rate, int channels) throws Exception {
        AudioFormat f = new AudioFormat(rate, 16, channels, true, false);
        if (line != null && line.isOpen() && lineFormat != null && lineFormat.matches(f)) return;
        closeLine();
        line = AudioSystem.getSourceDataLine(f);
        line.open(f, rate * channels * 2 / 4);   // ~0,25 с буфер устройства
        lineFormat = f;
    }

    private void closeLine() {
        if (line != null) {
            try { line.stop(); line.flush(); line.close(); } catch (Exception ignored) {}
        }
        line = null;
        lineFormat = null;
    }
}
