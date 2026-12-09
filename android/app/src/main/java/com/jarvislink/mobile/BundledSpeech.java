package com.jarvislink.mobile;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Local-only mic turn: PCM goes directly from AudioRecord into Vosk and is never saved. */
final class BundledSpeech {
    interface Listener {
        void ready();
        void result(String words);
        void error(String reason);
        void timeout();
    }

    private static final String[] MODEL_NAMES = {"vosk-model-small-en-in-0.4", "vosk-model-small-en-us-0.15"};
    private static final int RATE = 16000, WINDOW_MS = 12500;
    private static final int MAX_ENTRIES = 500;
    private static final long MAX_UNPACKED_BYTES = 250L * 1024 * 1024;
    private final Context app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final AtomicInteger generation = new AtomicInteger();
    private final AtomicBoolean closed = new AtomicBoolean();
    // Accessed only by work executor.
    private Model model;

    BundledSpeech(Context context) { app = context.getApplicationContext(); }

    void start(Listener listener) {
        if (closed.get()) return;
        final int id = generation.incrementAndGet();
        try { work.execute(() -> record(id, listener)); }
        catch (RejectedExecutionException ignored) { }
    }

    void stop() { generation.incrementAndGet(); }

    void close() {
        if (!closed.compareAndSet(false, true)) return;
        stop();
        work.execute(() -> {
            if (model != null) {
                try { model.close(); } catch (RuntimeException | LinkageError ignored) { }
                model = null;
            }
        });
        work.shutdown();
    }

    private boolean live(int id) { return !closed.get() && generation.get() == id; }

    private void deliver(int id, Runnable task) {
        if (live(id)) ui.post(() -> { if (live(id)) task.run(); });
    }

    @SuppressLint("MissingPermission")
    private void record(int id, Listener listener) {
        if (!live(id)) return;
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            deliver(id, () -> listener.error("Microphone permission is off. Allow it in Android Settings."));
            return;
        }
        AudioRecord mic = null;
        String recognized = null, failure = null;
        try {
            if (model == null) model = new Model(modelPath().getAbsolutePath());
            if (!live(id)) return;
            try (Recognizer recognizer = new Recognizer(model, (float) RATE)) {
                if (!live(id)) return;
                mic = openMic();
                if (!live(id)) return;
                deliver(id, listener::ready);
                short[] audio = new short[1600];
                long deadline = SystemClock.elapsedRealtime() + WINDOW_MS;
                while (live(id) && SystemClock.elapsedRealtime() < deadline) {
                    int n = mic.read(audio, 0, audio.length, AudioRecord.READ_NON_BLOCKING);
                    if (n < 0) throw new IOException("Microphone input failed. Check access or close another app using it.");
                    if (n == 0) {
                        SystemClock.sleep(12);
                        continue;
                    }
                    if (recognizer.acceptWaveForm(audio, n)) {
                        String words = transcript(recognizer.getResult());
                        if (!words.isEmpty()) { recognized = words; break; }
                    }
                }
                if (live(id) && recognized == null) recognized = transcript(recognizer.getFinalResult());
            }
        } catch (SecurityException e) {
            failure = "Microphone access was blocked. Check the app's permission and Android's microphone switch.";
        } catch (IOException e) {
            failure = e instanceof ModelAssetsException
                    ? "Couldn't prepare the bundled English speech model. Reinstall the updated APK."
                    : "Couldn't start offline voice. Check microphone access and whether another app is using it.";
        } catch (Exception | LinkageError e) {
            failure = "Offline voice could not start on this phone. Check the microphone switch or use text chat.";
        } finally {
            release(mic);
        }
        if (!live(id)) return;
        if (failure != null) {
            final String detail = failure;
            deliver(id, () -> listener.error(detail));
        } else if (recognized != null && !recognized.isEmpty()) {
            final String words = recognized;
            deliver(id, () -> listener.result(words));
        } else {
            deliver(id, listener::timeout);
        }
    }

    private static String transcript(String json) {
        try { return new JSONObject(json).optString("text", "").trim(); }
        catch (Exception ignored) { return ""; }
    }

    @SuppressLint("MissingPermission")
    private static AudioRecord openMic() throws IOException {
        int minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minimum <= 0) throw new IOException("Unsupported microphone format.");
        for (int source : new int[]{MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC}) {
            AudioRecord candidate = null;
            boolean success = false;
            try {
                candidate = new AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum * 2, 6400));
                if (candidate.getState() != AudioRecord.STATE_INITIALIZED) continue;
                candidate.startRecording();
                if (candidate.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) continue;
                success = true;
                return candidate;
            } catch (IllegalStateException | IllegalArgumentException ignored) {
                // Try the ordinary audio source if the recognition-tuned one is unavailable.
            } finally {
                if (!success) release(candidate);
            }
        }
        throw new IOException("Microphone start failed.");
    }

    private static void release(AudioRecord mic) {
        if (mic == null) return;
        try {
            if (mic.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) mic.stop();
        } catch (RuntimeException ignored) { }
        try { mic.release(); } catch (RuntimeException ignored) { }
    }

    private static class ModelAssetsException extends IOException {
        ModelAssetsException(Throwable cause) { super(cause); }
    }

    private static File findModel(File directory) {
        for (String name : MODEL_NAMES) {
            File candidate = new File(directory, name);
            if (new File(candidate, "am/final.mdl").isFile() &&
                    new File(candidate, "conf/model.conf").isFile()) return candidate;
        }
        return null;
    }

    private synchronized File modelPath() throws ModelAssetsException {
        File base = new File(app.getNoBackupFilesDir(), "jarvis-voice");
        File staging = null;
        try {
            if (!base.isDirectory() && !base.mkdirs() && !base.isDirectory())
                throw new IOException("Cannot create the private model directory.");
            File found = findModel(base);
            if (found != null) return found;
            staging = Files.createTempDirectory(base.toPath(), "extract-").toFile();
            String rootPrefix = staging.getCanonicalPath() + File.separator;
            long unpacked = 0;
            int entries = 0;
            try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(app.getAssets().open("voice-model.zip")))) {
                byte[] buffer = new byte[32 * 1024];
                for (ZipEntry e; (e = zip.getNextEntry()) != null; zip.closeEntry()) {
                    if (++entries > MAX_ENTRIES) throw new IOException("Too many model entries.");
                    String key = e.getName();
                    String[] pieces = key.split("/", -1);
                    if (pieces.length == 0 || !supported(pieces[0]) || key.indexOf('\\') >= 0 ||
                            key.indexOf(':') >= 0 || key.indexOf(0) >= 0 || key.length() > 300)
                        throw new IOException("Unexpected model archive path.");
                    for (int p = 0; p < pieces.length; p++)
                        if (pieces[p].equals(".") || pieces[p].equals("..") ||
                                (pieces[p].isEmpty() && !(e.isDirectory() && p == pieces.length - 1)))
                            throw new IOException("Unsafe model archive path.");
                    File target = new File(staging, key).getCanonicalFile();
                    if (!target.getPath().startsWith(rootPrefix)) throw new IOException("Unsafe model archive path.");
                    if (e.isDirectory()) {
                        if (!target.isDirectory() && !target.mkdirs()) throw new IOException("Cannot create model subdirectory.");
                        continue;
                    }
                    File parent = target.getParentFile();
                    if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create model subdirectory.");
                    if (!target.createNewFile()) throw new IOException("Duplicate model file.");
                    try (FileOutputStream file = new FileOutputStream(target)) {
                        for (int n; (n = zip.read(buffer)) >= 0;) {
                            unpacked += n;
                            if (unpacked > MAX_UNPACKED_BYTES) throw new IOException("Model archive exceeds size budget.");
                            if (n > 0) file.write(buffer, 0, n);
                        }
                    }
                }
            }
            File candidate = findModel(staging);
            if (candidate == null) throw new IOException("Bundled model is incomplete.");
            File destination = new File(base, candidate.getName());
            try { Files.move(candidate.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE); }
            catch (IOException e) {
                File concurrent = findModel(base);
                if (concurrent != null) return concurrent;
                throw e;
            }
            return destination;
        } catch (IOException | RuntimeException e) { throw new ModelAssetsException(e); }
        finally { if (staging != null) removeStaging(staging); }
    }

    private static boolean supported(String name) {
        for (String allowed : MODEL_NAMES) if (allowed.equals(name)) return true;
        return false;
    }

    private static void removeStaging(File file) {
        File[] inside = file.listFiles();
        if (inside != null) for (File child : inside) removeStaging(child);
        try { Files.deleteIfExists(file.toPath()); } catch (IOException ignored) { }
    }
}
