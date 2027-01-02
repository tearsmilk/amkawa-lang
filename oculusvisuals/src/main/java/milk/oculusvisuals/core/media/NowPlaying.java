package milk.oculusvisuals.core.media;

import milk.oculusvisuals.OculusVisuals;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Что сейчас играет на компьютере. Опрос в фоновом потоке, игра не ждёт:
 * macOS — Spotify и «Музыка» через osascript (при первом запуске macOS спросит разрешение управлять плеером);
 * Windows — системные медиа-сессии (любой плеер и браузер) через постоянно живущий PowerShell;
 * Linux — playerctl, если установлен.
 */
public final class NowPlaying {
    public record Track(String title, String artist, String source, boolean playing) {
        public String line() { return artist.isBlank() ? title : title + " — " + artist; }
    }

    private static volatile Track current;
    private static volatile long updated;
    private static Thread worker;
    private static volatile boolean running;
    private static Process winProcess;

    private NowPlaying() {}

    public static Track current() {
        Track t = current;
        // данные протухли (плеер закрыли, опрос упал) — считаем, что ничего не играет
        return t != null && System.currentTimeMillis() - updated < 8000 ? t : null;
    }

    public static synchronized void start() {
        if (running) return;
        running = true;
        worker = new Thread(NowPlaying::loop, "OculusVisuals-NowPlaying");
        worker.setDaemon(true);
        worker.start();
    }

    public static synchronized void stop() {
        running = false;
        if (worker != null) worker.interrupt();
        worker = null;
        if (winProcess != null) winProcess.destroy();
        winProcess = null;
        current = null;
    }

    private static void loop() {
        String os = System.getProperty("os.name", "").toLowerCase();
        try {
            if (os.contains("win")) windowsLoop();
            else while (running) {
                Track t = os.contains("mac") ? mac() : linux();
                current = t;
                updated = System.currentTimeMillis();
                Thread.sleep(1500);
            }
        } catch (InterruptedException ignored) {
        } catch (Exception e) {
            OculusVisuals.LOGGER.warn("NowPlaying: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------ macOS
    private static final String[][] MAC_PLAYERS = {
            {"Spotify", "/Applications/Spotify.app"},
            {"Music", "/System/Applications/Music.app"},
    };

    private static Track mac() {
        Track paused = null;
        for (String[] p : MAC_PLAYERS) {
            if (!new File(p[1]).exists() && !new File(System.getProperty("user.home") + p[1]).exists()) continue;
            String script = "if application \"" + p[0] + "\" is running then\n"
                    + " tell application \"" + p[0] + "\"\n"
                    + "  set st to (player state as text)\n"
                    + "  if st is \"playing\" or st is \"paused\" then return st & tab & (name of current track) & tab & (artist of current track)\n"
                    + " end tell\n"
                    + "end if\n"
                    + "return \"\"";
            String out = run(new String[]{"osascript", "-e", script}, 2);
            if (out == null || out.isBlank()) continue;
            String[] f = out.strip().split("\t", -1);
            if (f.length < 3) continue;
            Track t = new Track(f[1], f[2], p[0], f[0].equals("playing"));
            if (t.playing()) return t;
            if (paused == null) paused = t;
        }
        return paused;
    }

    // ------------------------------------------------------------------ Linux
    private static Track linux() {
        String out = run(new String[]{"playerctl", "metadata", "--format", "{{status}}\t{{title}}\t{{artist}}\t{{playerName}}"}, 2);
        if (out == null || out.isBlank()) return null;
        String[] f = out.strip().split("\t", -1);
        if (f.length < 4 || f[1].isBlank()) return null;
        return new Track(f[1], f[2], f[3], f[0].equalsIgnoreCase("Playing"));
    }

    // ------------------------------------------------------------------ Windows
    private static final String WIN_SCRIPT = String.join("\n",
            "$ErrorActionPreference = 'SilentlyContinue'",
            "[Console]::OutputEncoding = [Text.Encoding]::UTF8",
            "Add-Type -AssemblyName System.Runtime.WindowsRuntime",
            "$asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | ? { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]",
            "function Await($op, $t) { $task = $asTask.MakeGenericMethod($t).Invoke($null, @($op)); $task.Wait(-1) | Out-Null; $task.Result }",
            "[Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager,Windows.Media.Control,ContentType=WindowsRuntime] | Out-Null",
            "$mgr = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])",
            "while ($true) {",
            "  $s = $mgr.GetCurrentSession()",
            "  if ($s) {",
            "    $p = Await ($s.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])",
            "    $st = $s.GetPlaybackInfo().PlaybackStatus",
            "    Write-Output (\"$st`t$($p.Title)`t$($p.Artist)`t$($s.SourceAppUserModelId)\")",
            "  } else { Write-Output '' }",
            "  Start-Sleep -Milliseconds 1500",
            "}");

    private static void windowsLoop() throws Exception {
        ProcessBuilder pb = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", "-");
        pb.redirectErrorStream(true);
        winProcess = pb.start();
        winProcess.getOutputStream().write(WIN_SCRIPT.getBytes(StandardCharsets.UTF_8));
        winProcess.getOutputStream().close();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(winProcess.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while (running && (line = r.readLine()) != null) {
                String[] f = line.split("\t", -1);
                if (f.length >= 4 && !f[1].isBlank()) {
                    String app = f[3].replaceAll(".*[\\\\!]", "").replace(".exe", "");
                    current = new Track(f[1], f[2], app, f[0].equalsIgnoreCase("Playing"));
                } else {
                    current = null;
                }
                updated = System.currentTimeMillis();
            }
        } finally {
            winProcess.destroy();
        }
    }

    private static String run(String[] cmd, int timeoutSeconds) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(false).start();
            if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            return new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
