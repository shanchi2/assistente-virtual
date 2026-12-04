package br.com.aurora;

/** Finds the end of a spoken question in 20 millisecond microphone frames. */
final class VoiceEndpoint {
    private static final int SAMPLE_RATE = 16_000;
    private static final int START_SAMPLES = SAMPLE_RATE * 6;
    private static final int SILENCE_SAMPLES = SAMPLE_RATE * 7 / 10;
    private static final int MIN_VOICE_SAMPLES = SAMPLE_RATE / 10;
    private float noiseFloor = 0.0025f;
    private int elapsedSamples;
    private int voiceSamples;
    private int quietSamples;

    void reset() {
        noiseFloor = 0.0025f;
        elapsedSamples = voiceSamples = quietSamples = 0;
    }

    void add(float rms, int samples) {
        elapsedSamples += samples;
        if (rms >= Math.max(0.006f, noiseFloor * 2.8f)) {
            voiceSamples += samples;
            quietSamples = 0;
        } else {
            quietSamples += samples;
            if (!hasSpeech()) noiseFloor += (rms - noiseFloor) * 0.12f;
        }
    }

    boolean hasSpeech() { return voiceSamples >= MIN_VOICE_SAMPLES; }
    boolean ended() { return hasSpeech() && quietSamples >= SILENCE_SAMPLES; }
    boolean startTimedOut() { return !hasSpeech() && elapsedSamples >= START_SAMPLES; }
}
