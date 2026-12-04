package br.com.aurora;

import android.app.*;
import android.content.Intent;
import android.media.*;
import android.os.*;
import android.speech.tts.*;
import java.io.*;
import java.text.Normalizer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Comparator;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;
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
        + "\"que dia é hoje\",\"qual é a data de hoje\",\"data de hoje\",\"quem é você\",\"qual é seu nome\","
        + "\"pause a rádio\",\"retome a rádio\",\"aumente o volume\",\"abaixe o volume\","
        + "\"abre a rádio\",\"toca a rádio\",\"tocar rádio\",\"liga a rádio\",\"próxima estação\",\"próxima rádio\","
        + "\"teste de som\",\"toca o teste de som\",\"agenda de hoje\",\"minha agenda\","
        + "\"leia minha agenda\",\"ler minha agenda\",\"lê minha agenda\",\"mostra minha agenda\","
        + "\"qual é meu próximo compromisso\",\"próximo compromisso\",\"[unk]\"]";
    // Restrict sound-alike correction to a standalone sports scheduling question.
    private static final Pattern NFL_SCHEDULE = Pattern.compile(
        "^(?:(?:hoje|amanhã)\\s+)?(?:(?:tem|terá|vai ter|haverá|há)\\s+)?"
        + "(?:algum\\s+)?jogos?\\s+d[ae]\\s+(?:nfl|n\\s+f\\s+l|ene\\s+efe\\s+ele|fé|fe)"
        + "(?:\\s+(?:hoje|amanhã|esta noite|hoje à noite))[?.!]*$",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern NFL_NAME = Pattern.compile(
        "(?iu)(\\bjogos?\\s+d[ae]\\s+)(?:nfl|n\\s+f\\s+l|ene\\s+efe\\s+ele|fé|fe)(?![\\p{L}])");

    static String correctSpokenQuestion(String question) {
        String text = question.replace("[unk]", "").trim().replaceAll("\\s+", " ");
        if (!NFL_SCHEDULE.matcher(text).matches()) return question;
        return NFL_NAME.matcher(text).replaceFirst("$1NFL");
    }

    static volatile Online.Answer lastAnswer;
    static volatile String lastQuestion = "";
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private Online online;
    private boolean answering;
    static volatile boolean active;
    static volatile boolean listeningToQuestion;
    static volatile float microphoneLevel;
    private AudioFocusRequest audioFocus;
    static volatile String status = "Escuta desativada.";
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private volatile boolean paused;
    private volatile boolean voiceReady;
    private volatile long commandUntil;
    private PowerManager.WakeLock wakeLock;
    private TextToSpeech voice;
    private ToneGenerator tone;
    private MediaPlayer player;
    private File speechFile;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && "stop".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) {
            String action = intent == null ? null : intent.getAction();
            if ("ask".equals(action) || "listen_once".equals(action)) {
                String question = intent.getStringExtra("question");
                if (!active || paused || commandUntil != 0) {
                    android.widget.Toast.makeText(this, "Aguarde a Clô voltar à escuta.", android.widget.Toast.LENGTH_SHORT).show();
                } else if ("listen_once".equals(action)) {
                    beginQuestion();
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
        tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 95);
        audioFocus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener(change -> {}, main).build();
        voice = new TextToSpeech(this, result -> main.post(() -> {
            if (!running || result != TextToSpeech.SUCCESS) return;
            if (voice.getVoices() == null) return;
            java.util.ArrayList<Voice> installed = new java.util.ArrayList<>(voice.getVoices());
            installed.sort(Comparator.comparingInt(Voice::getQuality).reversed()
                .thenComparingInt(Voice::getLatency).thenComparing(Voice::getName));
            for (Voice candidate : installed) {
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
            local.setWords(true);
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
            short[] samples = new short[320];
            VoiceEndpoint endpoint = new VoiceEndpoint();
            StringBuilder segments = new StringBuilder();
            String localFallback = "";
            boolean localCertain = false;
            ByteBuffer capture = ByteBuffer.allocate(44 + 15 * 16000 * 2).order(ByteOrder.LITTLE_ENDIAN);
            capture.position(44);
            boolean recordQuestion = false;
            boolean capturing = false;
            int partialCheck = 0;
            String lastPartial = "";
            float ambientLevel = 0.0025f;

            while (running) {
                boolean discard = paused;
                int count = microphone.read(samples, 0, samples.length);
                if (count < 0) throw new IOException("Falha na leitura do microfone");
                if (discard || paused || count == 0 || !running) continue;
                float rms = rms(samples, count);
                long deadline = commandUntil;
                if (deadline == 0) {
                    ambientLevel += (rms - ambientLevel) * (rms < ambientLevel ? 0.12f : 0.009f);
                    if (wake.acceptWaveForm(samples, count)) {
                        handleWake(text(wake.getResult()));
                        if (paused) wake.reset();
                    }
                    continue;
                }
                if (!capturing) {
                    capturing = true;
                    capture.position(44);
                    recordQuestion = online.enabled("cloud_transcription");
                    endpoint.reset(ambientLevel);
                    segments.setLength(0);
                    localFallback = "";
                    localCertain = false;
                    partialCheck = 0;
                    lastPartial = "";
                }

                if (recordQuestion) {
                    for (int index = 0; index < count && capture.remaining() >= 2; index++) capture.putShort(samples[index]);
                }
                microphoneLevel = Math.min(1, rms * 7);
                endpoint.add(rms, count);
                if (local.acceptWaveForm(samples, count)) {
                    JSONObject result = new JSONObject(local.getResult());
                    String heard = result.optString("text").trim();
                    if (isLocalCommand(heard)) {
                        localFallback = heard;
                        localCertain = firmLocal(result);
                    }
                }
                boolean end = command.acceptWaveForm(samples, count);
                if (end) {
                    lastPartial = "";
                    String completed = text(command.getResult());
                    if (!completed.isEmpty()) {
                        appendSegment(segments, completed);
                        endpoint.recognizedEnd();
                    }
                } else if (++partialCheck >= 5) {
                    partialCheck = 0;
                    String partial = new JSONObject(command.getPartialResult()).optString("partial");
                    if (!partial.isEmpty() && !partial.equals(lastPartial)) endpoint.recognizedContinuation();
                    lastPartial = partial;
                }
                boolean timedOut = SystemClock.elapsedRealtime() >= deadline;
                if (!(endpoint.ended() || endpoint.startTimedOut() || timedOut)) continue;

                if (!end) appendSegment(segments, text(command.getFinalResult()));
                JSONObject tail = new JSONObject(local.getFinalResult());
                String localTail = tail.optString("text").trim();
                if (isLocalCommand(localTail)) {
                    localFallback = localTail;
                    localCertain = firmLocal(tail);
                }
                String heard = preferLocal(segments.toString(), localFallback, localCertain);
                if (!heard.isEmpty() || endpoint.hasSpeech()) {
                    finishCapture(heard, recordQuestion ? wav(capture) : null);
                } else {
                    commandUntil = 0;
                    listeningToQuestion = false;
                    microphoneLevel = 0;
                    status = WAITING;
                    main.post(this::releaseFocus);
                }
                capturing = false;
                command.reset();
                local.reset();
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

    private static float rms(short[] samples, int length) {
        double squares = 0;
        for (int i = 0; i < length; i++) {
            double value = samples[i] / 32768.0;
            squares += value * value;
        }
        return (float) Math.sqrt(squares / length);
    }

    private static String text(String result) throws org.json.JSONException {
        return new JSONObject(result).optString("text").trim();
    }

    private static void appendSegment(StringBuilder buffer, String text) {
        if (text.isEmpty()) return;
        if (buffer.length() > 0) buffer.append(' ');
        buffer.append(text);
    }

    private void handleWake(String heard) {
        String normalized = Normalizer.normalize(heard, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "").toLowerCase(PORTUGUESE).trim();
        if (commandUntil == 0 && normalized.matches("(?:\\[unk\\] )*(oi|ola) flor")) {
            paused = true;
            main.post(this::beginQuestion);
        }
    }

    private void beginQuestion() {
        if (!running) return;
        paused = true;
        RadioService.duck(true);
        getSystemService(AudioManager.class).requestAudioFocus(audioFocus);
        listeningToQuestion = true;
        microphoneLevel = 0;
        tone.startTone(ToneGenerator.TONE_PROP_ACK, 105);
        status = "Preparando o microfone…";
        main.postDelayed(() -> {
            commandUntil = SystemClock.elapsedRealtime() + 15000;
            status = "Pode falar.";
            paused = false;
        }, 115);
    }

    private void finishCapture(String localText, byte[] recording) {
        String corrected = correctSpokenQuestion(localText);
        boolean nflSchedule = NFL_SCHEDULE.matcher(corrected).matches();
        RadioStations.Command radio = RadioStations.parse(corrected);
        boolean mediaCommand = radio != null && radio.action != RadioStations.Action.TUNE || Agenda.asked(corrected);
        listeningToQuestion = false;
        microphoneLevel = 0;
        commandUntil = 0;
        paused = true;
        main.post(() -> {
            if (!running) return;
            if (recording == null || nflSchedule || mediaCommand) {
                answerQuestion(corrected);
                return;
            }
            status = "Entendendo sua pergunta…";
            network.execute(() -> {
                String transcript = localText;
                try {
                    String improved = online.transcribe(recording);
                    if (!improved.isEmpty()) transcript = improved;
                } catch (Exception failure) {
                    android.util.Log.w("Aurora", "Transcrição remota indisponível");
                }
                String resolved = correctSpokenQuestion(transcript);
                main.post(() -> answerQuestion(resolved));
            });
        });
    }

    private static byte[] wav(ByteBuffer buffer) {
        int end = buffer.position();
        int data = end - 44;
        buffer.position(0);
        buffer.putInt(0x46464952).putInt(data + 36).putInt(0x45564157);
        buffer.putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) 1);
        buffer.putInt(16000).putInt(32000).putShort((short) 2).putShort((short) 16);
        buffer.putInt(0x61746164).putInt(data);
        return java.util.Arrays.copyOf(buffer.array(), end);
    }

    private void answerQuestion(String question) {
        if (!running || answering) return;
        answering = true;
        String transcript = question.replace("[unk]", "").trim();
        lastQuestion = transcript;
        lastAnswer = null;
        if (handleRadio(transcript)) return;
        if (Agenda.asked(transcript)) {
            answerAgenda(transcript);
            return;
        }
        String local = localAnswer(question);
        if (local != null) {
            showAndSpeak(new Online.Answer(local));
            return;
        }
        if (transcript.isEmpty()) {
            showAndSpeak(new Online.Answer("Não consegui entender. Pode repetir a pergunta?"));
            return;
        }
        status = "Consultando a internet…";
        network.execute(() -> {
            Online.Answer result;
            try {
                result = online.ask(transcript);
            } catch (SecurityException denied) {
                result = new Online.Answer("O servidor recusou o token. Confira a configuração da IA.");
            } catch (Online.ServerException failure) {
                result = new Online.Answer(failure.getMessage());
            } catch (Exception failure) {
                android.util.Log.w("Aurora", "Consulta falhou: " + failure.getClass().getSimpleName());
                result = new Online.Answer("Não consegui concluir a consulta. Confira a conexão e tente novamente.");
            }
            Online.Answer answer = result;
            main.post(() -> showAndSpeak(answer));
        });
    }

    private boolean isLocalCommand(String text) {
        String command = text.replace("[unk]", "").trim();
        return localAnswer(text) != null || RadioStations.parse(command) != null || Agenda.asked(command);
    }

    private static boolean firmLocal(JSONObject result) {
        org.json.JSONArray words = result.optJSONArray("result");
        if (words == null || words.length() < 3) return false;
        for (int i = 0; i < words.length(); i++) {
            JSONObject word = words.optJSONObject(i);
            if (word == null || word.optDouble("conf", 0) < 0.85) return false;
        }
        return true;
    }

    private String preferLocal(String open, String local, boolean localCertain) {
        String unrestricted = open.replace("[unk]", "").trim();
        if (local.isEmpty() || isLocalCommand(unrestricted)) return unrestricted;
        if (unrestricted.isEmpty()) return local;
        String words = RadioStations.normalized(unrestricted);
        if (localCertain && words.split(" ").length < 3 && (Agenda.asked(local)
                || RadioStations.parse(local) != null)) return local;
        if (Agenda.asked(local) && words.matches(".*\\b(minha agenda|agenda de hoje|meu compromisso)\\b.*")) return local;
        if (RadioStations.parse(local) != null && words.matches(".*\\b(toca|toque|tocar|liga|ligue) (?:a )?(?:radio|teste)\\b.*")) return local;
        return unrestricted;
    }

    private boolean handleRadio(String transcript) {
        RadioStations.Command command = RadioStations.parse(transcript);
        if (command == null) return false;
        boolean demo = command.action == RadioStations.Action.TUNE && command.station == null
            && RadioStations.saved(this).isEmpty();
        String hint = RadioService.command(this, command);
        if (hint.isEmpty()) {
            lastAnswer = new Online.Answer(demo ? "Teste de som. Para escutar ao vivo, adicione uma estação no cartão Rádio."
                : "Controle de rádio enviado.");
            resumeListening();
        } else {
            showAndSpeak(new Online.Answer(hint));
        }
        return true;
    }

    private void answerAgenda(String transcript) {
        if (!Agenda.allowed(this)) {
            showLocal(new Online.Answer("Autorize a leitura no cartão Agenda."));
            return;
        }
        status = "Lendo a agenda…";
        network.execute(() -> {
            String reply;
            try {
                boolean today = RadioStations.normalized(transcript).contains("hoje");
                if (!Agenda.hasCalendars(this)) reply = "Não encontrei um calendário sincronizado. Abra o Google Agenda no tablet e confira sua conta.";
                else {
                    java.util.List<Agenda.Entry> entries = Agenda.upcoming(this, today);
                    reply = Agenda.spoken(entries, today, RadioStations.normalized(transcript).contains("proximo compromisso"));
                }
            } catch (RuntimeException failure) {
                reply = "Não consegui ler a agenda do Android.";
            }
            Online.Answer result = new Online.Answer(reply);
            main.post(() -> showLocal(result));
        });
    }

    private void showLocal(Online.Answer answer) {
        if (!running) return;
        lastAnswer = answer;
        speak(answer.text);
    }

    private void showAndSpeak(Online.Answer answer) {
        if (!running) return;
        lastAnswer = answer;
        if (!online.enabled("cloud_voice") || answer.text.length() > 1600) {
            speak(answer.text);
            return;
        }
        status = "Preparando a voz…";
        network.execute(() -> {
            byte[] audio = null;
            try {
                audio = online.synthesize(answer.text);
            } catch (Exception failure) {
                android.util.Log.w("Aurora", "Voz neural indisponível");
            }
            byte[] result = audio;
            main.post(() -> {
                if (!running) return;
                if (result == null || result.length == 0) speak(answer.text);
                else playSpeech(result, answer.text);
            });
        });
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

    private void playSpeech(byte[] audio, String answer) {
        try {
            speechFile = File.createTempFile("clo-voice-", ".mp3", getCacheDir());
            try (FileOutputStream output = new FileOutputStream(speechFile)) { output.write(audio); }
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            try (FileInputStream input = new FileInputStream(speechFile)) {
                player.setDataSource(input.getFD());
            }
            player.setOnPreparedListener(media -> {
                if (running && media == player) {
                    status = "Respondendo…";
                    media.start();
                }
            });
            player.setOnErrorListener((media, what, extra) -> {
                if (media == player) {
                    clearPlayer();
                    speak(answer);
                }
                return true;
            });
            player.setOnCompletionListener(media -> {
                if (media != player) return;
                clearPlayer();
                main.postDelayed(this::resumeListening, 300);
            });
            MediaPlayer prepared = player;
            main.postDelayed(() -> {
                if (player == prepared) {
                    clearPlayer();
                    resumeListening();
                }
            }, 90000);
            player.prepareAsync();
        } catch (IOException | RuntimeException failure) {
            clearPlayer();
            speak(answer);
        }
    }

    private void clearPlayer() {
        if (player != null) {
            player.release();
            player = null;
        }
        if (speechFile != null) {
            speechFile.delete();
            speechFile = null;
        }
    }

    private String utterance;
    private void speak(String answer) {
        if (!running) return;
        status = "Respondendo…";
        int style = Online.preferences(this).getInt("voice_style", 0);
        if (voiceReady) {
            voice.setPitch(style == 2 ? 0.82f : style == 1 ? 1.0f : 0.92f);
            voice.setSpeechRate(style == 1 ? 1.0f : 0.93f);
        }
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
        resumeListening();
    }

    private void resumeListening() {
        if (!running) return;
        answering = false;
        releaseFocus();
        status = WAITING;
        paused = false;
    }

    private void releaseFocus() {
        if (audioFocus != null) getSystemService(AudioManager.class).abandonAudioFocusRequest(audioFocus);
        RadioService.duck(false);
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
        listeningToQuestion = false;
        microphoneLevel = 0;
        releaseFocus();
        network.shutdownNow();
        clearPlayer();
        main.removeCallbacksAndMessages(null);
        if (voice != null) voice.shutdown();
        if (tone != null) tone.release();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (!status.startsWith("Falha")) status = "Escuta desativada.";
        super.onDestroy();
    }
}
