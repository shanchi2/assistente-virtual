package br.com.aurora;

import android.app.*;
import android.content.Intent;
import android.media.*;
import android.os.*;
import android.speech.tts.*;
import java.io.*;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

public final class VoiceService extends Service {
    private static final Locale PORTUGUESE = new Locale("pt", "BR");
    private static final String WAITING = "Ouvindo “Oi, Clô”…";

    // The Portuguese model lacks “Clô”. Use a close pronunciation and keep bare greetings as distractors.
    private static final String WAKE_PHRASES = "[\"oi flor\",\"olá flor\",\"oi\",\"olá\",\"[unk]\"]";
    private static final String COMMAND_PHRASES = "[\"que horas são\",\"qual é a hora\","
        + "\"que dia é hoje\",\"qual é a data de hoje\",\"data de hoje\",\"quem é você\",\"qual é seu nome\",\"[unk]\"]";
    static volatile Online.Answer lastAnswer;
    static volatile String lastQuestion = "";
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private Online online;
    private boolean answering;
    static volatile boolean active;
    static volatile String status = "Escuta desativada.";
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private volatile boolean paused;
    private volatile boolean voiceReady;
    private volatile long commandUntil;
    private PowerManager.WakeLock wakeLock;
    private TextToSpeech voice;
    private ToneGenerator tone;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && "stop".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) {
            if ("ask".equals(intent == null ? null : intent.getAction())) {
                String question = intent.getStringExtra("question");
                if (!active || paused || commandUntil != 0) {
                    android.widget.Toast.makeText(this, "Aguarde a Clô voltar à escuta.", android.widget.Toast.LENGTH_SHORT).show();
                } else if (question != null && !question.trim().isEmpty()) {
                    paused = true;
                    answerQuestion(question.trim());
                }
            }
            return START_NOT_STICKY;
        }

        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("voice", "Escuta da Clô", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, VoiceService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        startForeground(1, new Notification.Builder(this, "voice")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Clô ativa")
            .setContentText("O microfone está em uso.")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Desativar", stop).build())
            .build());

        running = true;
        online = new Online(this);
        status = "Carregando reconhecimento de voz…";
        wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Aurora:Voice");
        wakeLock.acquire();
        tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 55);
        voice = new TextToSpeech(this, result -> main.post(() -> {
            if (!running || result != TextToSpeech.SUCCESS) return;
            if (voice.getVoices() == null) return;
            for (Voice candidate : voice.getVoices()) {
                if (PORTUGUESE.equals(candidate.getLocale()) && !candidate.isNetworkConnectionRequired()
                        && !candidate.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                        && voice.setVoice(candidate) == TextToSpeech.SUCCESS) {
                    voiceReady = true;
                    break;
                }
            }
        }));
        voice.setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        voice.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) {}
            @Override public void onDone(String id) { main.postDelayed(() -> finishSpeaking(id), 300); }
            @Override public void onError(String id) { main.post(() -> finishSpeaking(id)); }
        });
        new Thread(this::listen, "Aurora microphone").start();
        return START_NOT_STICKY;
    }

    private void listen() {
        AudioRecord microphone = null;
        try (Model model = new Model(prepareModel().getAbsolutePath());
             Recognizer wake = new Recognizer(model, 16000, WAKE_PHRASES);
             Recognizer command = new Recognizer(model, 16000);
             Recognizer local = new Recognizer(model, 16000, COMMAND_PHRASES)) {
            if (!running) return;
            int minimum = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minimum <= 0) throw new IOException("Formato de áudio indisponível");
            microphone = new AudioRecord(MediaRecorder.AudioSource.MIC, 16000,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum, 6400));
            AudioManager audio = getSystemService(AudioManager.class);
            for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC && microphone.setPreferredDevice(device)) break;
            }
            microphone.startRecording();
            if (!running) return;
            status = WAITING;
            active = true;
            short[] samples = new short[1600];
            while (running) {
                boolean discard = paused;
                int count = microphone.read(samples, 0, samples.length);
                if (count < 0) throw new IOException("Falha na leitura do microfone");
                if (discard || paused || count == 0 || !running) continue;
                long deadline = commandUntil;
                if (deadline != 0 && SystemClock.elapsedRealtime() > deadline) {
                    commandUntil = 0;
                    command.reset();
                    local.reset();
                    status = WAITING;
                }
                Recognizer recognizer = commandUntil == 0 ? wake : command;
                boolean localEnd = recognizer == command && local.acceptWaveForm(samples, count);
                boolean end = recognizer.acceptWaveForm(samples, count);
                String localHeard = localEnd ? new JSONObject(local.getResult()).optString("text") : "";
                if (end || (!localHeard.isEmpty() && localAnswer(localHeard) != null
                        && new JSONObject(command.getPartialResult()).optString("partial").isEmpty())) {
                    String heard = end ? new JSONObject(recognizer.getResult()).optString("text") : "";
                    if (heard.isEmpty() && localAnswer(localHeard) != null) heard = localHeard;
                    if (!heard.isEmpty()) {
                        handle(heard);
                        if (paused) {
                            recognizer.reset();
                            if (recognizer == command) local.reset();
                        }
                    }
                }
            }
        } catch (Exception | LinkageError failure) {
            android.util.Log.e("Aurora", "Falha na escuta", failure);
            main.post(() -> {
                if (!running) return;
                status = "Falha na escuta. Verifique a permissão do microfone e tente novamente.";
                stopSelf();
            });
        } finally {
            if (microphone != null) microphone.release();
        }
    }

    private void handle(String heard) {
        String normalized = Normalizer.normalize(heard, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "").toLowerCase(PORTUGUESE).trim();
        if (commandUntil == 0 && normalized.matches("(?:\\[unk\\] )*(oi|ola) flor")) {
            paused = true;
            main.post(() -> {
                if (!running) return;
                tone.startTone(ToneGenerator.TONE_PROP_BEEP, 160);
                status = "Pode falar.";
                main.postDelayed(() -> {
                    commandUntil = SystemClock.elapsedRealtime() + 15000;
                    paused = false;
                }, 260);
            });
        } else if (commandUntil != 0) {
            commandUntil = 0;
            paused = true;
            main.post(() -> answerQuestion(heard));
        }
    }

    private void answerQuestion(String question) {
        if (!running || answering) return;
        answering = true;
        String transcript = question.replace("[unk]", "").trim();
        lastQuestion = transcript;
        lastAnswer = null;
        String local = localAnswer(question);
        if (local != null) {
            showAndSpeak(new Online.Answer(local));
            return;
        }
        if (transcript.isEmpty()) {
            showAndSpeak(new Online.Answer("Não consegui entender. Você pode repetir ou digitar a pergunta."));
            return;
        }
        status = "Consultando a internet…";
        network.execute(() -> {
            Online.Answer result;
            try {
                result = online.ask(transcript);
            } catch (SecurityException denied) {
                result = new Online.Answer("O servidor recusou o token. Confira a configuração da IA.");
            } catch (Exception failure) {
                android.util.Log.w("Aurora", "Consulta falhou: " + failure.getClass().getSimpleName());
                result = new Online.Answer("Não consegui concluir a consulta. Confira a conexão e tente novamente.");
            }
            Online.Answer answer = result;
            main.post(() -> showAndSpeak(answer));
        });
    }

    private void showAndSpeak(Online.Answer answer) {
        if (!running) return;
        lastAnswer = answer;
        speak(answer.text);
    }

    private String localAnswer(String question) {
        String command = Normalizer.normalize(question, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .toLowerCase(PORTUGUESE).replace("[unk]", "").replaceAll("[?.!]+$", "").trim();
        LocalDateTime now = LocalDateTime.now();
        if (command.matches("que horas (sao|e)|qual e a hora|que horas")) {
            int hour = now.getHour();
            int minute = now.getMinute();
            return (hour == 1 ? "É uma hora" : "São " + hour + " horas")
                + (minute == 0 ? "." : " e " + minute + (minute == 1 ? " minuto." : " minutos."));
        }
        if (command.matches("que dia e hoje|qual e a data de hoje|data de hoje")) {
            return "Hoje é " + now.format(DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", PORTUGUESE)) + ".";
        }
        if (command.matches("quem e voce|qual e (o )?seu nome")) {
            return "Eu sou a Clô, atendente virtual da CoisaPet.";
        }
        return null;
    }

    private String utterance;
    private void speak(String answer) {
        if (!running) return;
        status = answer;
        utterance = Long.toString(SystemClock.elapsedRealtime());
        String id = utterance;
        if (!voiceReady || voice.speak(answer, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
            status = answer + " Voz indisponível. Verifique a voz em português nas configurações.";
            main.postDelayed(() -> finishSpeaking(id), 5000);
        } else {
            main.postDelayed(() -> {
                if (id.equals(utterance)) voice.stop();
                finishSpeaking(id);
            }, 45000);
        }
    }

    private void finishSpeaking(String id) {
        if (!running || !id.equals(utterance)) return;
        utterance = null;
        answering = false;
        status = WAITING;
        paused = false;
    }

    private File prepareModel() throws IOException {
        File root = new File(getFilesDir(), "model");
        File model = new File(root, "vosk-model-small-pt-0.3");
        synchronized (VoiceService.class) {
            if (new File(root, "ready").isFile()) return model;
            String prefix = root.getCanonicalPath() + File.separator;
            try (ZipInputStream input = new ZipInputStream(getAssets().open("model.zip"))) {
                ZipEntry entry;
                while ((entry = input.getNextEntry()) != null) {
                    if (!running) throw new InterruptedIOException();
                    File path = new File(root, entry.getName());
                    if (!path.getCanonicalPath().startsWith(prefix)) throw new IOException("Caminho inválido");
                    if (entry.isDirectory()) {
                        path.mkdirs();
                    } else {
                        path.getParentFile().mkdirs();
                        try (OutputStream output = new FileOutputStream(path)) {
                            byte[] buffer = new byte[65536];
                            int count;
                            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                        }
                    }
                    input.closeEntry();
                }
            }
            if (!new File(root, "ready").createNewFile()) throw new IOException("Modelo indisponível");
            return model;
        }
    }

    @Override public void onDestroy() {
        running = false;
        active = false;
        network.shutdownNow();
        main.removeCallbacksAndMessages(null);
        if (voice != null) voice.shutdown();
        if (tone != null) tone.release();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (!status.startsWith("Falha")) status = "Escuta desativada.";
        super.onDestroy();
    }
}
